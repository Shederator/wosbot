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
        assertEquals(before.plusDays(1), routine.getScheduled());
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
        int start = failure.getMessage().indexOf("logs/snapshot/allianceshop/");
        assertTrue(start >= 0, failure.getMessage());
        assertNotNull(ImageIO.read(workspace.resolve(failure.getMessage().substring(start)).toFile()));
    }

    @Test
    void soldOutOnAnotherCandidateDoesNotConfirmTheRequestedItem() throws Exception {
        var routine = new FixedSlotRoutine(workspace) {
            @Override boolean matchesItemAt(AllianceShopItemEnum item, Availability tab, int position) { return false; }
            @Override boolean isSoldOutAt(AllianceShopItemEnum item, int position) { return position == 2; }
        };
        var expert = AllianceShopRoutine.class.getDeclaredField("expertUnlocked");
        expert.setAccessible(true);
        expert.setBoolean(routine, true);
        assertThrows(IllegalStateException.class,
                () -> routine.handlePriorityItem(AllianceShopItemEnum.PET_FOOD));
        assertFalse(routine.purchaseAttempted);
    }

    @Test
    void disabledShopDoesNotExecuteAQueuedRetry() {
        var profile = new AccountDescriptor(7L, "Test", "1", true, 1L, 30L);
        profile.setConfig(dev.frostguard.api.configs.ConfigurationKeyEnum.ALLIANCE_SHOP_ENABLED_BOOL, false);
        var routine = new AllianceShopRoutine(profile, TpDailyTaskEnum.ALLIANCE_SHOP);
        routine.setRecurring(true);
        assertThrows(dev.frostguard.engine.error.TaskVisitIncompleteException.class, routine::execute);
        assertFalse(routine.isRecurring());
        assertNull(routine.getScheduled());
    }

    @Test
    void failedVisitsRetryThenDeferAfterFourFailures() {
        var profile = new AccountDescriptor(8L, "Test", "1", true, 1L, 30L);
        profile.setConfig(dev.frostguard.api.configs.ConfigurationKeyEnum.ALLIANCE_SHOP_ENABLED_BOOL, true);
        var routine = new ErrorRoutine(workspace) {
            int openings;
            @Override boolean reachShopAndReadCoins() { openings++; return false; }
            @Override List<dev.frostguard.api.domain.PriorityItemData> hydrateEnabledPriorities() {
                return List.of(new dev.frostguard.api.domain.PriorityItemData("VIP_XP_100", 1, true));
            }
        };
        routine.setProfile(profile);
        for (int attempt = 0; attempt < 4; attempt++) {
            assertThrows(IllegalStateException.class, routine::execute);
            assertTrue(routine.isRecurring());
            if (attempt < 3) {
                assertTrue(routine.getScheduled().isAfter(LocalDateTime.now().plusMinutes(4)));
                assertTrue(routine.getScheduled().isBefore(LocalDateTime.now().plusMinutes(6)));
            } else {
                assertEquals(dev.frostguard.vision.convert.GameTimeUtils.dailyResetTime().plusMinutes(1), routine.getScheduled());
            }
        }
        assertFalse(routine.purchaseAttempted);
        LocalDateTime deferred = routine.getScheduled();
        assertThrows(IllegalStateException.class, routine::execute);
        assertEquals(4, routine.openings);
        assertEquals(deferred, routine.getScheduled());
    }

    @Test
    void failedItemDoesNotPreventTheProductionLoopCheckingLaterPriorities() throws Exception {
        var routine = new ErrorRoutine(workspace) {
            final List<AllianceShopItemEnum> seen = new ArrayList<>();
            @Override void handlePriorityItem(AllianceShopItemEnum item) {
                seen.add(item);
                if (item == AllianceShopItemEnum.VIP_XP_100) throw unknownOutcome("weekly unavailable");
            }
        };
        setInteger(routine, "currentCoins", 500);
        setInteger(routine, "minCoins", 100);
        var priorities = List.of(new dev.frostguard.api.domain.PriorityItemData("VIP_XP_100", 1, true),
                new dev.frostguard.api.domain.PriorityItemData("VIP_XP_10", 2, true));
        assertThrows(IllegalStateException.class, () -> routine.handlePurchases(priorities));
        assertEquals(List.of(AllianceShopItemEnum.VIP_XP_100, AllianceShopItemEnum.VIP_XP_10), routine.seen);
    }

    @Test
    void exceptionDuringPurchaseStopsRemainingOffersAndRetainsDiagnostic() {
        var routine = new ErrorRoutine(workspace) {
            int attempts;
            @Override List<AllianceShopOfferPlanner.Offer> scanItemOffers(AllianceShopItemEnum item, Availability tab) {
                return List.of(new AllianceShopOfferPlanner.Offer(tab, 1, 100, 1));
            }
            @Override void purchaseObservedOffer(AllianceShopItemEnum item, AllianceShopOfferPlanner.Offer offer) {
                attempts++;
                performPurchaseSafely(item, offer.price(), offer.quantity(), 1, offer.position());
            }
            @Override boolean performPurchase(AllianceShopItemEnum item, int price, int available, int quantity, int position) {
                throw new IllegalStateException("balance read failed after confirmation");
            }
        };
        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> routine.handlePriorityItem(AllianceShopItemEnum.VIP_XP_100));
        assertTrue(failure.getMessage().contains("logs/snapshot/allianceshop/"));
        assertEquals(1, routine.attempts);
    }

    @Test
    void exhaustedShopSchedulesAfterResetAndIgnoresEarlyRetrigger() throws Exception {
        var profile = new AccountDescriptor(9L, "Test", "1", true, 1L, 30L);
        profile.setConfig(dev.frostguard.api.configs.ConfigurationKeyEnum.ALLIANCE_SHOP_ENABLED_BOOL, true);
        var routine = new ErrorRoutine(workspace) {
            int openings;
            @Override boolean reachShopAndReadCoins() { openings++; return true; }
            @Override void detectExpertUnlockFlow() { }
            @Override List<dev.frostguard.api.domain.PriorityItemData> hydrateEnabledPriorities() {
                return List.of(new dev.frostguard.api.domain.PriorityItemData("VIP_XP_100", 1, true));
            }
            @Override List<AllianceShopOfferPlanner.Offer> scanItemOffers(AllianceShopItemEnum item, Availability tab) {
                return List.of();
            }
        };
        routine.setProfile(profile);
        setInteger(routine, "currentCoins", 1000000);
        assertDoesNotThrow(routine::execute);
        LocalDateTime reset = dev.frostguard.vision.convert.GameTimeUtils.dailyResetTime().plusMinutes(1);
        assertEquals(reset, routine.getScheduled());
        assertTrue(routine.isRecurring());
        assertThrows(IllegalStateException.class, routine::execute);
        assertEquals(1, routine.openings);
        assertEquals(reset, routine.getScheduled());
    }

    @Test
    void unaffordableOffersWaitForAllianceTechWithoutClaimingExhaustion() throws Exception {
        var profile = new AccountDescriptor(10L, "Test", "1", true, 1L, 30L);
        profile.setConfig(dev.frostguard.api.configs.ConfigurationKeyEnum.ALLIANCE_SHOP_ENABLED_BOOL, true);
        var routine = new AllianceShopRoutine(profile, TpDailyTaskEnum.ALLIANCE_SHOP) {
            int attempts;
            @Override boolean reachShopAndReadCoins() { return true; }
            @Override void detectExpertUnlockFlow() { }
            @Override List<dev.frostguard.api.domain.PriorityItemData> hydrateEnabledPriorities() {
                return List.of(new dev.frostguard.api.domain.PriorityItemData("VIP_XP_100", 1, true));
            }
            @Override List<AllianceShopOfferPlanner.Offer> scanItemOffers(AllianceShopItemEnum item, Availability tab) {
                return List.of(new AllianceShopOfferPlanner.Offer(tab, 1, 1000, 1));
            }
            @Override boolean performPurchase(AllianceShopItemEnum item, int price, int available, int quantity, int position) {
                attempts++;
                return true;
            }
        };
        routine.setProfile(profile);
        setInteger(routine, "currentCoins", 500);
        assertThrows(dev.frostguard.engine.error.TaskVisitIncompleteException.class, routine::execute);
        assertFalse(routine.isRecurring());
        assertTrue(routine.getScheduled().isAfter(LocalDateTime.now()));
        assertEquals(0, routine.attempts);
    }

    @Test
    void productionPriorityLoopBuysCheaperItemAfterUnaffordableOne() throws Exception {
        var profile = new AccountDescriptor(11L, "Test", "1", true, 1L, 30L);
        var routine = new AllianceShopRoutine(profile, TpDailyTaskEnum.ALLIANCE_SHOP) {
            int purchases;
            @Override List<AllianceShopOfferPlanner.Offer> scanItemOffers(AllianceShopItemEnum item, Availability tab) {
                return List.of(new AllianceShopOfferPlanner.Offer(tab, 1,
                        item == AllianceShopItemEnum.VIP_XP_100 ? 1000 : 200, 1));
            }
            @Override void switchToTabFlow(Availability tab) { }
            @Override boolean matchesItemAt(AllianceShopItemEnum item, Availability tab, int position) { return true; }
            @Override boolean hasSoldOut(dev.frostguard.api.domain.AreaData area, AllianceShopItemEnum item) { return false; }
            @Override PriceCheck validateItemPriceFlow(int position, AllianceShopItemEnum item) {
                return new PriceCheck(BuyResult.PURCHASED, 200, 1);
            }
            @Override boolean performPurchase(AllianceShopItemEnum item, int price, int available, int quantity, int position) {
                try {
                    purchases++;
                    setInteger(this, "currentCoins", integer(this, "currentCoins") - price * quantity);
                    return true;
                } catch (Exception failure) {
                    throw new IllegalStateException(failure);
                }
            }
        };
        setInteger(routine, "currentCoins", 500);
        setInteger(routine, "minCoins", 100);
        routine.handlePurchases(List.of(new dev.frostguard.api.domain.PriorityItemData("VIP_XP_100", 1, true),
                new dev.frostguard.api.domain.PriorityItemData("VIP_XP_10", 2, true)));
        assertEquals(2, routine.purchases);
        assertEquals(100, integer(routine, "currentCoins"));
    }

    @Test
    void noEnabledItemsKeepsTheShopInactiveWithoutOpeningIt() throws Exception {
        var profile = new AccountDescriptor(12L, "Test", "1", true, 1L, 30L);
        profile.setConfig(dev.frostguard.api.configs.ConfigurationKeyEnum.ALLIANCE_SHOP_ENABLED_BOOL, true);
        var routine = new AllianceShopRoutine(profile, TpDailyTaskEnum.ALLIANCE_SHOP) {
            int openings;
            @Override boolean reachShopAndReadCoins() { openings++; return true; }
            @Override List<dev.frostguard.api.domain.PriorityItemData> hydrateEnabledPriorities() { return List.of(); }
        };
        setInteger(routine, "currentCoins", 1000000);
        routine.setRecurring(true);
        assertThrows(dev.frostguard.engine.error.TaskVisitIncompleteException.class, routine::execute);
        assertEquals(0, routine.openings);
        assertFalse(routine.isRecurring());
        assertNull(routine.getScheduled());
    }

    @Test
    void partialVisitsWithConfirmedPurchasesDoNotConsumeFailedVisitBudget() throws Exception {
        var profile = new AccountDescriptor(13L, "Test", "1", true, 1L, 30L);
        profile.setConfig(dev.frostguard.api.configs.ConfigurationKeyEnum.ALLIANCE_SHOP_ENABLED_BOOL, true);
        var diagnostic = new ErrorRoutine(workspace);
        var routine = new AllianceShopRoutine(profile, TpDailyTaskEnum.ALLIANCE_SHOP) {
            int purchases;
            @Override boolean reachShopAndReadCoins() { return true; }
            @Override void detectExpertUnlockFlow() { }
            @Override List<dev.frostguard.api.domain.PriorityItemData> hydrateEnabledPriorities() {
                return List.of(new dev.frostguard.api.domain.PriorityItemData("VIP_XP_100", 1, true),
                        new dev.frostguard.api.domain.PriorityItemData("VIP_XP_10", 2, true));
            }
            @Override List<AllianceShopOfferPlanner.Offer> scanItemOffers(AllianceShopItemEnum item, Availability tab) {
                if (item == AllianceShopItemEnum.VIP_XP_10) throw new IllegalStateException("synthetic scan error");
                return tab == Availability.WEEKLY ? List.of(new AllianceShopOfferPlanner.Offer(tab, 1, 200, 1)) : List.of();
            }
            @Override void switchToTabFlow(Availability tab) { }
            @Override boolean matchesItemAt(AllianceShopItemEnum item, Availability tab, int position) { return true; }
            @Override boolean hasSoldOut(dev.frostguard.api.domain.AreaData area, AllianceShopItemEnum item) { return false; }
            @Override PriceCheck validateItemPriceFlow(int position, AllianceShopItemEnum item) {
                return new PriceCheck(BuyResult.PURCHASED, 200, 1);
            }
            @Override boolean performPurchase(AllianceShopItemEnum item, int price, int available, int quantity, int position) {
                purchases++;
                return true;
            }
            @Override RawImageData captureShopDiagnosticFrame() { return diagnostic.captureShopDiagnosticFrame(); }
            @Override DiagnosticSnapshotStore shopSnapshotStore() { return diagnostic.shopSnapshotStore(); }
        };
        for (int visit = 0; visit < 5; visit++) {
            setInteger(routine, "currentCoins", 500);
            assertThrows(dev.frostguard.engine.error.TaskVisitIncompleteException.class, routine::execute);
            assertTrue(routine.getScheduled().isAfter(LocalDateTime.now().plusMinutes(4)));
            assertTrue(routine.getScheduled().isBefore(LocalDateTime.now().plusMinutes(6)));
        }
        assertEquals(5, routine.purchases);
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
        @Override int confirmedSoldOutPosition(AllianceShopItemEnum item) { return 4; }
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
