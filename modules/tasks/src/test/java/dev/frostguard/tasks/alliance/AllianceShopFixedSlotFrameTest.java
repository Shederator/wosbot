package dev.frostguard.tasks.alliance;

import dev.frostguard.api.configs.AllianceShopItemEnum;
import dev.frostguard.api.configs.TemplatesEnum;
import dev.frostguard.api.domain.PointData;
import dev.frostguard.vision.match.OpenCvPatternLocator;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Objects;
import static org.junit.jupiter.api.Assertions.*;

class AllianceShopFixedSlotFrameTest {
    private record Case(AllianceShopItemEnum item, TemplatesEnum template, int expertSlot) {}
    private static final Case[] CASES = {
            new Case(AllianceShopItemEnum.MYTHIC_HERO_SHARDS, TemplatesEnum.ALLIANCE_SHOP_MYTHIC_SHARD, 2),
            new Case(AllianceShopItemEnum.PET_FOOD, TemplatesEnum.ALLIANCE_SHOP_PET_FOOD, 3),
            new Case(AllianceShopItemEnum.PET_CHEST, TemplatesEnum.ALLIANCE_SHOP_PET_CHEST, 4),
            new Case(AllianceShopItemEnum.TRANSFER_PASS, TemplatesEnum.ALLIANCE_SHOP_TRANSFER_PASS, 5)
    };

    @BeforeAll
    static void loadOpenCv() throws IOException {
        try { OpenCvPatternLocator.loadNativeLibrary(); } catch (UnsatisfiedLinkError ignored) { }
    }

    @Test
    void expertPositionsMatchTheirOwnCardsInSavedFrame() throws IOException {
        byte[] frame = resource("/alliance/shop-week.png");
        for (Case item : CASES) {
            if (item.item() == AllianceShopItemEnum.PET_CHEST) {
                assertEquals(4, AllianceShopFixedSlot.find(item.item(), position -> soldOut(frame, position)));
            } else {
                assertEquals(item.expertSlot(), AllianceShopFixedSlot.find(item.item(), position -> matches(frame, item, position)), item.item().name());
                assertFalse(matches(frame, item, item.expertSlot() - 1), item.item().name());
            }
        }
    }

    @Test
    void distinguishesSoldOutAndAvailableChestInSavedFrames() throws IOException {
        var topLeft = new PointData(x(4), y(4));
        var bottomRight = new PointData(x(4) + 215, y(4) + 266);
        String soldOut = TemplatesEnum.ALLIANCE_SHOP_SOLD_OUT.getTemplate();
        assertTrue(OpenCvPatternLocator.locatePattern(resource("/alliance/shop-week.png"), soldOut, topLeft, bottomRight, 90).isFound());
        assertFalse(OpenCvPatternLocator.locatePattern(resource("/alliance/shop-week-available.png"), soldOut, topLeft, bottomRight, 90).isFound());
    }

    @Test
    void availableWeeklyFrameRecognizesAllFourFixedCards() throws IOException {
        byte[] frame = resource("/alliance/shop-week-available.png");
        for (Case item : CASES) {
            assertEquals(item.expertSlot(), AllianceShopFixedSlot.find(item.item(), position -> matches(frame, item, position)), item.item().name());
            assertFalse(matches(frame, item, item.expertSlot() - 1), item.item().name());
        }
    }

    @Test
    void fallsBackToLegacyPositionWhenExpertPositionDoesNotMatch() throws IOException {
        for (Case item : CASES) {
            assertLegacyFallback("/alliance/shop-week-available.png", item);
        }
    }

    private void assertLegacyFallback(String fixture, Case item) throws IOException {
        BufferedImage frame = ImageIO.read(Objects.requireNonNull(getClass().getResourceAsStream(fixture)));
        int expertX = x(item.expertSlot()), expertY = y(item.expertSlot());
        int legacyX = x(item.expertSlot() - 1), legacyY = y(item.expertSlot() - 1);
        BufferedImage card = frame.getSubimage(expertX, expertY, 215, 266);
        BufferedImage copy = new BufferedImage(215, 266, BufferedImage.TYPE_INT_RGB);
        var graphics = copy.createGraphics();
        graphics.drawImage(card, 0, 0, null);
        graphics.dispose();
        graphics = frame.createGraphics();
        graphics.setColor(Color.BLACK);
        graphics.fillRect(expertX, expertY, 215, 266);
        graphics.drawImage(copy, legacyX, legacyY, null);
        graphics.dispose();
        var output = new ByteArrayOutputStream();
        ImageIO.write(frame, "png", output);
        byte[] bytes = output.toByteArray();
        assertEquals(item.expertSlot() - 1,
                AllianceShopFixedSlot.find(item.item(), position -> matches(bytes, item, position)), item.item().name());
    }

    @Test
    void rejectsBothPositionsOnUnrelatedFrame() throws IOException {
        byte[] frame = resource("/alliance/shop-today.png");
        for (Case item : CASES) {
            assertEquals(-1, AllianceShopFixedSlot.find(item.item(), position -> matches(frame, item, position)), item.item().name());
        }
    }

    private static boolean matches(byte[] frame, Case item, int position) {
        var topLeft = new PointData(x(position), y(position));
        var bottomRight = new PointData(x(position) + 215, y(position) + 266);
        String template = item.template().getTemplate();
        return OpenCvPatternLocator.locatePattern(frame, template, topLeft, bottomRight, 90).isFound();
    }

    private static boolean soldOut(byte[] frame, int position) {
        return OpenCvPatternLocator.locatePattern(frame, TemplatesEnum.ALLIANCE_SHOP_SOLD_OUT.getTemplate(),
                new PointData(x(position), y(position)), new PointData(x(position) + 215, y(position) + 266), 90).isFound();
    }

    private static int x(int position) { return 27 + ((position - 1) % 3) * 220; }
    private static int y(int position) { return 313 + ((position - 1) / 3) * 285; }
    private static byte[] resource(String path) throws IOException {
        try (var stream = AllianceShopFixedSlotFrameTest.class.getResourceAsStream(path)) {
            return Objects.requireNonNull(stream).readAllBytes();
        }
    }
}
