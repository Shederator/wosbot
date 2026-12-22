package dev.frostguard.tasks.alliance;

import dev.frostguard.api.configs.AllianceShopItemEnum;
import dev.frostguard.api.configs.TemplatesEnum;
import dev.frostguard.api.configs.TpDailyTaskEnum;
import dev.frostguard.api.domain.AccountDescriptor;
import dev.frostguard.api.domain.PointData;
import dev.frostguard.api.domain.RawImageData;
import dev.frostguard.vision.match.OpenCvPatternLocator;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.List;
import java.util.ArrayList;
import dev.frostguard.api.domain.PriorityItemData;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AllianceShopSavedFrameInventoryTest {
    @BeforeAll
    static void loadOpenCv() throws IOException {
        try {
            OpenCvPatternLocator.loadNativeLibrary();
        } catch (UnsatisfiedLinkError ignored) {
            // Another frame test may have loaded OpenCV already.
        }
    }

    @Test
    void inventoriesSoldOutAndAvailableVipOffersFromSavedTodayFrames() throws IOException {
        RawImageData top = fixture("shop-today-vip-inventory.png");
        RawImageData bottom = fixture("shop-today-vip-inventory-scrolled.png");
        AtomicInteger nextFrame = new AtomicInteger();
        Supplier<RawImageData> frames = () -> nextFrame.getAndIncrement() == 0 ? top : bottom;
        var routine = new SavedFrameRoutine(frames);
        setField(routine, "expertUnlocked", true);
        setField(routine, "minDiscountPercent", 0);

        AllianceShopTabInventory inventory = routine.scanConfiguredOffersForTab(
                List.of(AllianceShopItemEnum.VIP_XP_10), Map.of(AllianceShopItemEnum.VIP_XP_10, 0),
                AllianceShopItemEnum.Availability.DAILY);

        assertEquals(AllianceShopTabInventory.State.SOLD_OUT, inventory.card(3).state());
        assertEquals(AllianceShopItemEnum.VIP_XP_10, inventory.card(3).item());
        assertEquals(AllianceShopTabInventory.State.AVAILABLE, inventory.card(7).state());
        assertEquals(600, inventory.card(7).price());
        assertEquals(5, inventory.card(7).quantity());
        for (int position = 1; position <= 12; position++) {
            if (position != 3 && position != 7) {
                assertEquals(AllianceShopTabInventory.State.UNRECOGNIZED, inventory.card(position).state(),
                        "unexpected VIP match at card " + position);
                assertNull(inventory.card(position).item());
            }
        }
        assertEquals(2, nextFrame.get());
    }

    @Test
    void attemptsSavedTodayOffersInConfiguredPriorityAndPriceOrder() throws IOException {
        RawImageData top = fixture("shop-today-vip-inventory.png");
        RawImageData bottom = fixture("shop-today-vip-inventory-scrolled.png");
        AtomicInteger nextFrame = new AtomicInteger();
        var routine = new SavedFrameRoutine(() -> nextFrame.getAndIncrement() == 0 ? top : bottom);
        setField(routine, "expertUnlocked", true);
        setField(routine, "minDiscountPercent", 0);
        routine.todayOnly = true;

        routine.handlePurchases(List.of(
                new PriorityItemData("ADVANCED_TELEPORT", 1, true),
                new PriorityItemData("VIP_XP_10", 2, true),
                new PriorityItemData("MARCH_RECALL", 3, true)));

        assertEquals(AllianceShopTabInventory.State.SOLD_OUT, routine.inventory.card(3).state());
        assertEquals(AllianceShopItemEnum.VIP_XP_10, routine.inventory.card(3).item());
        assertEquals(List.of(
                new Attempt(AllianceShopItemEnum.ADVANCED_TELEPORT, 12, 65_000, 1),
                new Attempt(AllianceShopItemEnum.ADVANCED_TELEPORT, 10, 117_000, 1),
                new Attempt(AllianceShopItemEnum.VIP_XP_10, 7, 600, 5),
                new Attempt(AllianceShopItemEnum.MARCH_RECALL, 11, 23_400, 1)), routine.attempts);
        assertEquals(5, routine.inventory.card(7).quantity());
        assertEquals(2, nextFrame.get());
    }

    private record Attempt(AllianceShopItemEnum item, int position, int price, int quantity) { }

    @Test
    void readsPriceAndQuantityOnShiftedSavedTodayFrame() throws IOException {
        RawImageData frame = fixture("shop-today-shifted.png");
        var routine = new SavedFrameRoutine(() -> frame);
        setField(routine, "expertUnlocked", true);
        setField(routine, "minDiscountPercent", 0);
        setField(routine, "inventoryFrame", frame);

        AllianceShopRoutine.PriceCheck check = routine.validateItemPriceFlow(9, AllianceShopItemEnum.VIP_XP_100);

        assertEquals(6_030, check.getPrice());
        assertEquals(5, check.getAvailableQuantity());
    }

    @Test
    void unreadablePriceOnSavedFrameIsReportedAsUnknown() throws IOException {
        RawImageData top = fixture("shop-today-vip-inventory.png");
        var routine = new SavedFrameRoutine(() -> top);
        setField(routine, "expertUnlocked", true);
        setField(routine, "inventoryFrame", blankFrame());

        AllianceShopRoutine.PriceCheck result = routine.validateItemPriceFlow(1, AllianceShopItemEnum.VIP_XP_10);

        assertEquals(AllianceShopRoutine.BuyResult.ERROR, result.getOutcome());
    }

    @Test
    void parsesPricesWhenOcrIncludesGroupingPunctuation() {
        assertEquals(1_980, AllianceShopRoutine.parseItemPriceLabel("1,980 |"));
    }

    private static RawImageData fixture(String name) throws IOException {
        try (var stream = AllianceShopSavedFrameInventoryTest.class.getResourceAsStream("/alliance/" + name)) {
            return rawFrame(ImageIO.read(Objects.requireNonNull(stream, name)));
        }
    }

    private static RawImageData blankFrame() {
        return rawFrame(new BufferedImage(720, 1280, BufferedImage.TYPE_INT_RGB));
    }

    private static RawImageData rawFrame(BufferedImage image) {
        byte[] rgba = new byte[image.getWidth() * image.getHeight() * 4];
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                int argb = image.getRGB(x, y);
                int offset = (y * image.getWidth() + x) * 4;
                rgba[offset] = (byte) (argb >>> 16);
                rgba[offset + 1] = (byte) (argb >>> 8);
                rgba[offset + 2] = (byte) argb;
                rgba[offset + 3] = (byte) (argb >>> 24);
            }
        }
        return RawImageData.capture(rgba, image.getWidth(), image.getHeight(), 32);
    }

    private static final class SavedFrameRoutine extends AllianceShopRoutine {
        RawImageData topFrame;
        boolean todayOnly;
        AllianceShopTabInventory inventory;
        List<Attempt> attempts = new ArrayList<>();

        SavedFrameRoutine(Supplier<RawImageData> frames) {
            super(new AccountDescriptor(71L, "Test", "1", true, 1L, 30L), TpDailyTaskEnum.ALLIANCE_SHOP,
                    frames);
        }

        @Override AllianceShopTabInventory scanConfiguredOffersForTab(List<AllianceShopItemEnum> items,
                Map<AllianceShopItemEnum, Integer> priorities, AllianceShopItemEnum.Availability tab) {
            if (todayOnly && tab == AllianceShopItemEnum.Availability.WEEKLY) {
                return new AllianceShopTabInventory(tab, 0);
            }
            inventory = super.scanConfiguredOffersForTab(items, priorities, tab);
            return inventory;
        }

        @Override void purchaseObservedOffer(AllianceShopItemEnum item, AllianceShopOffer offer) {
            attempts.add(new Attempt(item, offer.position(), offer.price(), offer.quantity()));
        }

        @Override void switchToTabFlow(AllianceShopItemEnum.Availability tab) {
            try {
                var field = AllianceShopRoutine.class.getDeclaredField("selectedTabFrame");
                field.setAccessible(true);
                topFrame = captureShopFrame();
                field.set(this, topFrame);
            } catch (ReflectiveOperationException failure) {
                throw new IllegalStateException(failure);
            }
        }

        @Override RawImageData scrollTodayToLastRow() {
            RawImageData bottom = captureShopFrame();
            int offset = AllianceShopViewport.scrollOffset(
                    dev.frostguard.vision.convert.ImageConverter.toBufferedImage(topFrame),
                    dev.frostguard.vision.convert.ImageConverter.toBufferedImage(bottom));
            assertTrue(offset > 0);
            setField(this, "gridScrollOffset", offset);
            return bottom;
        }

        @Override boolean matchesTemplateInFrame(RawImageData frame, TemplatesEnum template,
                dev.frostguard.api.domain.AreaData area) {
            return OpenCvPatternLocator.locatePattern(frame, template.getTemplate(), area.topLeft(),
                    area.bottomRight(), 90).isFound()
                    || OpenCvPatternLocator.locatePatternMono(frame, template.getTemplate(), area.topLeft(),
                            area.bottomRight(), 85).isFound();
        }

    }

    private static void setField(AllianceShopRoutine routine, String name, Object value) {
        try {
            var field = AllianceShopRoutine.class.getDeclaredField(name);
            field.setAccessible(true);
            field.set(routine, value);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException(failure);
        }
    }
}
