package dev.frostguard.tasks.alliance;

import dev.frostguard.api.configs.AllianceShopItemEnum;
import dev.frostguard.api.configs.AllianceShopItemEnum.Availability;
import dev.frostguard.api.configs.TemplatesEnum;
import dev.frostguard.api.configs.TpDailyTaskEnum;
import dev.frostguard.api.domain.AccountDescriptor;
import dev.frostguard.api.domain.RawImageData;
import org.junit.jupiter.api.Test;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class AllianceShopTabFlowTest {
    @Test
    void inventoriesAndFinishesTodayBeforeInventoryAndPurchasesOnWeek() throws Exception {
        var routine = new ConfiguredVisitRoutine();
        setInteger(routine, "currentCoins", 10_000);
        setInteger(routine, "minCoins", 0);

        routine.handlePurchases(List.of(
                new dev.frostguard.api.domain.PriorityItemData("VIP_XP_100", 1, true),
                new dev.frostguard.api.domain.PriorityItemData("VIP_XP_10", 2, true)));

        assertEquals(List.of(
                "scan DAILY [VIP_XP_100, VIP_XP_10]",
                "buy VIP_XP_100 DAILY 10",
                "buy VIP_XP_10 DAILY 2",
                "scan WEEKLY [VIP_XP_100, VIP_XP_10]",
                "buy VIP_XP_100 WEEKLY 1",
                "buy VIP_XP_10 WEEKLY 2"), routine.actions);
    }

    @Test
    void todayInventoryScansTopAndBottomWithOneTabEntryAndOneScroll() {
        var routine = new InventoryScannerRoutine();
        var inventory = routine.scanConfiguredOffersForTab(
                List.of(AllianceShopItemEnum.VIP_XP_100, AllianceShopItemEnum.VIP_XP_10),
                Map.of(AllianceShopItemEnum.VIP_XP_100, 0, AllianceShopItemEnum.VIP_XP_10, 1), Availability.DAILY);

        assertEquals(1, routine.tabEntries);
        assertEquals(1, routine.todayScrolls);
        assertEquals(4, inventory.card(10).line());
        assertEquals(1, inventory.card(10).column());
        assertEquals(0, inventory.card(10).priority());
        assertEquals(AllianceShopTabInventory.State.AVAILABLE, inventory.card(10).state());
        assertEquals(AllianceShopItemEnum.VIP_XP_10, inventory.card(2).item());
        assertTrue(routine.framesSeen.stream().filter(frame -> frame.position() <= 9)
                .allMatch(frame -> frame.image() == routine.topFrame));
        assertTrue(routine.framesSeen.stream().filter(frame -> frame.position() > 9)
                .allMatch(frame -> frame.image() == routine.bottomFrame));
        assertEquals(0, routine.captureCalls);
    }

    @Test
    void weeklyInventoryUsesOneFrameForAllCardAnalysis() {
        var routine = new InventoryScannerRoutine();
        routine.scanConfiguredOffersForTab(
                List.of(AllianceShopItemEnum.VIP_XP_100, AllianceShopItemEnum.VIP_XP_10),
                Map.of(AllianceShopItemEnum.VIP_XP_100, 0, AllianceShopItemEnum.VIP_XP_10, 1), Availability.WEEKLY);

        assertEquals(1, routine.tabEntries);
        assertEquals(0, routine.todayScrolls);
        assertTrue(routine.framesSeen.stream().allMatch(frame -> frame.image() == routine.topFrame));
        assertEquals(0, routine.captureCalls);
    }

    @Test
    void unknownVipCardDoesNotBlockAnotherVipCardInTheSameTab() {
        var routine = new UncertainVipCardRoutine();
        AllianceShopTabInventory inventory = routine.scanConfiguredOffersForTab(
                List.of(AllianceShopItemEnum.VIP_XP_10), Map.of(AllianceShopItemEnum.VIP_XP_10, 0),
                Availability.DAILY);

        assertEquals(AllianceShopTabInventory.State.UNKNOWN, inventory.card(3).state());
        assertEquals(AllianceShopTabInventory.State.AVAILABLE, inventory.card(7).state());
        assertEquals(7, inventory.purchaseCandidates().get(0).position());
        assertEquals(1, inventory.failureCount());
    }

    @Test
    void detectingUnknownOutcomeDoesNotRescheduleInsideTheVisit() {
        var routine = new ConfiguredVisitRoutine();
        LocalDateTime prior = LocalDateTime.now().plusDays(1);
        routine.reschedule(prior);
        IllegalStateException failure = routine.unknownOutcome("unconfirmed tab");
        assertEquals("unconfirmed tab", failure.getMessage());
        assertEquals(prior, routine.getScheduled());
    }

    @Test
    void failedWeekInventoryKeepsTodaysConfirmedWorkAndStillRetriesTheVisit() {
        var routine = new ConfiguredVisitRoutine() {
            @Override AllianceShopTabInventory scanConfiguredOffersForTab(
                    List<AllianceShopItemEnum> items, Map<AllianceShopItemEnum, Integer> priorities, Availability tab) {
                actions.add("scan " + tab + " " + items.stream().map(Enum::name).toList());
                if (tab == Availability.WEEKLY) throw unknownOutcome("weekly navigation failed");
                var inventory = new AllianceShopTabInventory(tab, 12);
                inventory.observe(1, AllianceShopItemEnum.VIP_XP_100, priorities.get(AllianceShopItemEnum.VIP_XP_100),
                        AllianceShopTabInventory.State.AVAILABLE, 100, 1);
                return inventory;
            }
        };
        assertThrows(IllegalStateException.class, () -> routine.handlePurchases(List.of(
                new dev.frostguard.api.domain.PriorityItemData("VIP_XP_100", 1, true))));
        assertEquals(List.of("scan DAILY [VIP_XP_100]", "buy VIP_XP_100 DAILY 1", "scan WEEKLY [VIP_XP_100]"),
                routine.actions);
    }

    private static class ConfiguredVisitRoutine extends AllianceShopRoutine {
        final List<String> actions = new ArrayList<>();

        ConfiguredVisitRoutine() {
            super(new AccountDescriptor(2L, "Test", "1", true, 1L, 30L), TpDailyTaskEnum.ALLIANCE_SHOP);
        }

        @Override AllianceShopTabInventory scanConfiguredOffersForTab(
                List<AllianceShopItemEnum> items, Map<AllianceShopItemEnum, Integer> priorities, Availability tab) {
            actions.add("scan " + tab + " " + items.stream().map(Enum::name).toList());
            var inventory = new AllianceShopTabInventory(tab,
                    tab == Availability.DAILY ? 12 : 9);
            if (tab == Availability.WEEKLY) {
                inventory.observe(1, AllianceShopItemEnum.VIP_XP_100, priorities.get(AllianceShopItemEnum.VIP_XP_100),
                        AllianceShopTabInventory.State.AVAILABLE, 3500, 1);
                inventory.observe(2, AllianceShopItemEnum.VIP_XP_10, priorities.get(AllianceShopItemEnum.VIP_XP_10),
                        AllianceShopTabInventory.State.AVAILABLE, 250, 1);
            } else {
                inventory.observe(10, AllianceShopItemEnum.VIP_XP_100, priorities.get(AllianceShopItemEnum.VIP_XP_100),
                        AllianceShopTabInventory.State.AVAILABLE, 3000, 1);
                inventory.observe(2, AllianceShopItemEnum.VIP_XP_10, priorities.get(AllianceShopItemEnum.VIP_XP_10),
                        AllianceShopTabInventory.State.AVAILABLE, 200, 1);
            }
            return inventory;
        }

        @Override void purchaseObservedOffer(AllianceShopItemEnum item, AllianceShopOffer offer) {
            actions.add("buy " + item.name() + " " + offer.tab() + " " + offer.position());
        }
    }

    private static class InventoryScannerRoutine extends AllianceShopRoutine {
        int tabEntries;
        int todayScrolls;
        int captureCalls;
        final RawImageData topFrame = frame(1);
        final RawImageData bottomFrame = frame(2);
        final List<ObservedFrame> framesSeen = new ArrayList<>();

        InventoryScannerRoutine() {
            super(new AccountDescriptor(3L, "Test", "1", true, 1L, 30L), TpDailyTaskEnum.ALLIANCE_SHOP);
        }

        @Override void switchToTabFlow(Availability tab) {
            tabEntries++;
            setReference(this, "selectedTabFrame", topFrame);
        }

        @Override RawImageData scrollTodayToLastRow() {
            todayScrolls++;
            return bottomFrame;
        }

        @Override boolean matchesTemplateInFrame(RawImageData frame, TemplatesEnum template,
                dev.frostguard.api.domain.AreaData area) {
            int position = cardPosition(area);
            assertSame(frame, reference(this, "inventoryFrame"));
            framesSeen.add(new ObservedFrame(position, frame));
            return (template == TemplatesEnum.ALLIANCE_SHOP_100_VIP_XP && position == 10)
                    || (template == TemplatesEnum.ALLIANCE_SHOP_10_VIP_XP && position == 2);
        }

        @Override RawImageData captureShopFrame() {
            captureCalls++;
            return frame(3);
        }

        @Override PriceCheck validateItemPriceFlow(int position, AllianceShopItemEnum item) {
            return new PriceCheck(BuyResult.PURCHASED, item == AllianceShopItemEnum.VIP_XP_100 ? 3000 : 300, 5);
        }

        private int cardPosition(dev.frostguard.api.domain.AreaData area) {
            int column = (area.topLeft().getX() - 27) / 220 + 1;
            int row = (area.topLeft().getY() - 192) / 285 + 1;
            return (row - 1) * 3 + column;
        }
    }

    private static final class UncertainVipCardRoutine extends AllianceShopRoutine {
        private final RawImageData frame = frame(3);

        UncertainVipCardRoutine() {
            super(new AccountDescriptor(4L, "Test", "1", true, 1L, 30L), TpDailyTaskEnum.ALLIANCE_SHOP);
        }

        @Override void switchToTabFlow(Availability tab) {
            setReference(this, "selectedTabFrame", frame);
        }

        @Override RawImageData scrollTodayToLastRow() {
            return frame;
        }

        @Override boolean matchesTemplateInFrame(RawImageData image, TemplatesEnum template,
                dev.frostguard.api.domain.AreaData area) {
            int position = (area.topLeft().getY() - 192) / 285 * 3
                    + (area.topLeft().getX() - 27) / 220 + 1;
            if (position == 3) throw new IllegalStateException("synthetic item recognition failure");
            return template == TemplatesEnum.ALLIANCE_SHOP_10_VIP_XP && position == 7;
        }

        @Override PriceCheck validateItemPriceFlow(int position, AllianceShopItemEnum item) {
            return new PriceCheck(BuyResult.PURCHASED, 600, 5);
        }
    }

    private record ObservedFrame(int position, RawImageData image) { }

    private static RawImageData frame(int value) {
        return RawImageData.capture(new byte[] {(byte) value, 0, 0, 0}, 1, 1, 32);
    }

    private static void setReference(AllianceShopRoutine routine, String fieldName, Object value) {
        try {
            var field = AllianceShopRoutine.class.getDeclaredField(fieldName);
            field.setAccessible(true);
            field.set(routine, value);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException(failure);
        }
    }

    private static RawImageData reference(AllianceShopRoutine routine, String fieldName) {
        try {
            var field = AllianceShopRoutine.class.getDeclaredField(fieldName);
            field.setAccessible(true);
            return (RawImageData) field.get(routine);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException(failure);
        }
    }

    private static void setInteger(AllianceShopRoutine routine, String name, int value) throws Exception {
        var field = AllianceShopRoutine.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(routine, value);
    }
}
