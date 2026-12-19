package dev.frostguard.tasks.alliance;

import dev.frostguard.api.configs.AllianceShopItemEnum;
import dev.frostguard.api.configs.AllianceShopItemEnum.Availability;
import dev.frostguard.api.configs.TpDailyTaskEnum;
import dev.frostguard.api.configs.TemplatesEnum;
import dev.frostguard.api.domain.AccountDescriptor;
import dev.frostguard.api.domain.RawImageData;
import dev.frostguard.api.domain.PointData;
import dev.frostguard.vision.match.OpenCvPatternLocator;
import org.junit.jupiter.api.BeforeAll;
import dev.frostguard.engine.diagnostics.DiagnosticSnapshotStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import javax.imageio.ImageIO;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class AllianceShopSafetyTest {
    @TempDir Path workspace;

    @BeforeAll
    static void loadOpenCv() throws java.io.IOException {
        try { OpenCvPatternLocator.loadNativeLibrary(); } catch (UnsatisfiedLinkError ignored) { }
    }

    @Test
    void unaffordableOffersDoNotBlockOtherTabsOrLowerPriorities() throws Exception {
        var routine = new UnaffordableRoutine();
        setInteger(routine, "currentCoins", 500);
        setInteger(routine, "minCoins", 100);
        routine.handlePriorityItem(AllianceShopItemEnum.VIP_XP_100);
        routine.handlePriorityItem(AllianceShopItemEnum.VIP_XP_10);
        assertEquals(List.of(Availability.WEEKLY, Availability.DAILY, Availability.WEEKLY, Availability.DAILY), routine.scanned);
        assertEquals(500, integer(routine, "currentCoins"));
    }

    @Test
    void continuesToCheaperLowerPriorityAfterUnaffordableItem() throws Exception {
        var routine = new LowerPriorityRoutine();
        setInteger(routine, "currentCoins", 500);
        setInteger(routine, "minCoins", 100);
        routine.handlePriorityItem(AllianceShopItemEnum.VIP_XP_100);
        routine.handlePriorityItem(AllianceShopItemEnum.VIP_XP_10);
        assertEquals(2, routine.eligibleLowerPriorityOffers);
        assertEquals(500, integer(routine, "currentCoins"));
    }

    @Test
    void scanFailureRetainsCaptureAndSchedulesBoundedRetryWithoutPurchase() throws Exception {
        var routine = new ErrorRoutine(workspace);
        LocalDateTime before = LocalDateTime.now();
        routine.reschedule(before.plusDays(1));
        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> routine.handlePriorityItem(AllianceShopItemEnum.VIP_XP_100));
        assertTrue(routine.isRecurring());
        assertTrue(routine.getScheduled().isAfter(before.plusMinutes(4)));
        assertTrue(routine.getScheduled().isBefore(LocalDateTime.now().plusMinutes(6)));
        assertFalse(routine.purchaseAttempted);
        String message = failure.getMessage();
        int start = message.indexOf("logs/snapshot/allianceshop/");
        assertTrue(start >= 0, message);
        Path snapshot = workspace.resolve(message.substring(start));
        assertTrue(Files.isRegularFile(snapshot), snapshot.toString());
        var saved = ImageIO.read(snapshot.toFile());
        assertNotNull(saved);
        assertEquals(720, saved.getWidth());
        assertEquals(1280, saved.getHeight());
    }

    @Test
    void soldOutMarkerSkipsTheFixedChestWithoutNeedingItsAvailableImage() {
        var routine = new SoldOutRoutine();
        assertTrue(routine.scanItemOffers(AllianceShopItemEnum.PET_CHEST, Availability.WEEKLY).isEmpty());
        assertEquals(0, routine.purchaseAttempts);
    }

    @Test
    void unmatchedFixedSlotsRetryWithoutAttemptingPurchase() throws Exception {
        var routine = new FixedSlotRoutine(workspace);
        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> routine.handlePriorityItem(AllianceShopItemEnum.PET_FOOD));
        assertTrue(failure.getMessage().contains("could not confirm Pet Food at either the expert or legacy position"));
        assertFalse(routine.purchaseAttempted);
        assertTrue(routine.getScheduled().isAfter(LocalDateTime.now().plusMinutes(4)));
        assertTrue(routine.getScheduled().isBefore(LocalDateTime.now().plusMinutes(6)));
        int start = failure.getMessage().indexOf("logs/snapshot/allianceshop/");
        assertTrue(start >= 0, failure.getMessage());
        assertNotNull(ImageIO.read(workspace.resolve(failure.getMessage().substring(start)).toFile()));
    }

    private static void setInteger(AllianceShopRoutine routine, String name, int value) throws Exception {
        var field = AllianceShopRoutine.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(routine, value);
    }

    private static int integer(AllianceShopRoutine routine, String name) throws Exception {
        var field = AllianceShopRoutine.class.getDeclaredField(name);
        field.setAccessible(true);
        return (int) field.get(routine);
    }

    private static class UnaffordableRoutine extends AllianceShopRoutine {
        final List<Availability> scanned = new ArrayList<>();
        UnaffordableRoutine() {
            super(new AccountDescriptor(1L, "Test", "1", true, 1L, 30L), TpDailyTaskEnum.ALLIANCE_SHOP);
        }
        @Override List<AllianceShopOfferPlanner.Offer> scanItemOffers(AllianceShopItemEnum item, Availability tab) {
            scanned.add(tab);
            return List.of(new AllianceShopOfferPlanner.Offer(tab, 1, 1000, 1));
        }
        @Override void switchToTabFlow(Availability tab) { fail("Unaffordable offers must not be opened"); }
    }

    private static class LowerPriorityRoutine extends AllianceShopRoutine {
        int eligibleLowerPriorityOffers;
        LowerPriorityRoutine() {
            super(new AccountDescriptor(3L, "Test", "1", true, 1L, 30L), TpDailyTaskEnum.ALLIANCE_SHOP);
        }
        @Override List<AllianceShopOfferPlanner.Offer> scanItemOffers(AllianceShopItemEnum item, Availability tab) {
            return List.of(new AllianceShopOfferPlanner.Offer(tab, 1,
                    item == AllianceShopItemEnum.VIP_XP_100 ? 1000 : 200, 1));
        }
        @Override void purchaseObservedOffer(AllianceShopItemEnum item, AllianceShopOfferPlanner.Offer offer) {
            if (item == AllianceShopItemEnum.VIP_XP_100) {
                super.purchaseObservedOffer(item, offer);
            } else {
                eligibleLowerPriorityOffers++;
            }
        }
        @Override void switchToTabFlow(Availability tab) { fail("Unaffordable offers must not be opened"); }
    }

    private static class SoldOutRoutine extends AllianceShopRoutine {
        int purchaseAttempts;
        SoldOutRoutine() {
            super(new AccountDescriptor(6L, "Test", "1", true, 1L, 30L), TpDailyTaskEnum.ALLIANCE_SHOP);
        }
        @Override void switchToTabFlow(Availability tab) { }
        @Override boolean matchesItemAt(AllianceShopItemEnum item, Availability tab, int position) {
            return match(position, TemplatesEnum.ALLIANCE_SHOP_PET_CHEST.getTemplate());
        }
        @Override boolean isSoldOutAt(AllianceShopItemEnum item, int position) {
            return match(position, TemplatesEnum.ALLIANCE_SHOP_SOLD_OUT.getTemplate());
        }
        @Override void purchaseObservedOffer(AllianceShopItemEnum item, AllianceShopOfferPlanner.Offer offer) {
            purchaseAttempts++;
        }
        private boolean match(int position, String template) {
            try (var stream = getClass().getResourceAsStream("/alliance/shop-week.png")) {
                int x = 27 + ((position - 1) % 3) * 220;
                int y = 313 + ((position - 1) / 3) * 285;
                return OpenCvPatternLocator.locatePattern(java.util.Objects.requireNonNull(stream).readAllBytes(),
                        template, new PointData(x, y), new PointData(x + 215, y + 266), 90).isFound();
            } catch (java.io.IOException failure) {
                throw new java.io.UncheckedIOException(failure);
            }
        }
    }

    private static class FixedSlotRoutine extends AllianceShopRoutine {
        final ErrorRoutine diagnostic;
        boolean purchaseAttempted;
        FixedSlotRoutine(Path workspace) {
            super(new AccountDescriptor(5L, "Test", "1", true, 1L, 30L), TpDailyTaskEnum.ALLIANCE_SHOP);
            diagnostic = new ErrorRoutine(workspace);
        }
        @Override void switchToTabFlow(Availability tab) { }
        @Override boolean matchesItemAt(AllianceShopItemEnum item, Availability tab, int position) {
            try (var stream = getClass().getResourceAsStream("/alliance/shop-today.png")) {
                int x = 27 + ((position - 1) % 3) * 220;
                int y = 313 + ((position - 1) / 3) * 285;
                return OpenCvPatternLocator.locatePattern(java.util.Objects.requireNonNull(stream).readAllBytes(),
                        "/templates/alliance/shop/petFood.png", new PointData(x, y), new PointData(x + 215, y + 266), 90).isFound();
            } catch (java.io.IOException failure) {
                throw new java.io.UncheckedIOException(failure);
            }
        }
        @Override boolean isSoldOutAt(AllianceShopItemEnum item, int position) {
            try (var stream = getClass().getResourceAsStream("/alliance/shop-today.png")) {
                int x = 27 + ((position - 1) % 3) * 220;
                int y = 313 + ((position - 1) / 3) * 285;
                return OpenCvPatternLocator.locatePattern(java.util.Objects.requireNonNull(stream).readAllBytes(),
                        "/templates/alliance/shopSoldOut.png", new PointData(x, y), new PointData(x + 215, y + 266), 90).isFound();
            } catch (java.io.IOException failure) {
                throw new java.io.UncheckedIOException(failure);
            }
        }
        @Override RawImageData captureShopDiagnosticFrame() { return diagnostic.captureShopDiagnosticFrame(); }
        @Override DiagnosticSnapshotStore shopSnapshotStore() { return diagnostic.shopSnapshotStore(); }
        @Override void purchaseObservedOffer(AllianceShopItemEnum item, AllianceShopOfferPlanner.Offer offer) {
            purchaseAttempted = true;
        }
    }

    private static class ErrorRoutine extends AllianceShopRoutine {
        final Path workspace;
        boolean purchaseAttempted;
        ErrorRoutine(Path workspace) {
            super(new AccountDescriptor(2L, "Test", "1", true, 1L, 30L), TpDailyTaskEnum.ALLIANCE_SHOP);
            this.workspace = workspace;
        }
        @Override List<AllianceShopOfferPlanner.Offer> scanItemOffers(AllianceShopItemEnum item, Availability tab) {
            throw new IllegalStateException("synthetic scan failure");
        }
        @Override void purchaseObservedOffer(AllianceShopItemEnum item, AllianceShopOfferPlanner.Offer offer) {
            purchaseAttempted = true;
        }
        @Override RawImageData captureShopDiagnosticFrame() {
            try (var stream = getClass().getResourceAsStream("/alliance/shop-today.png")) {
                var image = ImageIO.read(java.util.Objects.requireNonNull(stream));
                byte[] pixels = new byte[image.getWidth() * image.getHeight() * 4];
                for (int y = 0; y < image.getHeight(); y++) {
                    for (int x = 0; x < image.getWidth(); x++) {
                        int rgb = image.getRGB(x, y);
                        int offset = (y * image.getWidth() + x) * 4;
                        pixels[offset] = (byte) (rgb >> 16);
                        pixels[offset + 1] = (byte) (rgb >> 8);
                        pixels[offset + 2] = (byte) rgb;
                        pixels[offset + 3] = (byte) 255;
                    }
                }
                RawImageData frame = new RawImageData() { @Override public boolean isValid() { return false; } };
                frame.setFrameBytes(pixels);
                frame.setScanlineWidth(image.getWidth());
                frame.setScanlineCount(image.getHeight());
                frame.setColorDepth(32);
                assertFalse(frame.isValid());
                return frame;
            } catch (java.io.IOException failure) {
                throw new java.io.UncheckedIOException(failure);
            }
        }
        @Override DiagnosticSnapshotStore shopSnapshotStore() { return new DiagnosticSnapshotStore(workspace); }
    }
}
