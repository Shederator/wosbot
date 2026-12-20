package dev.frostguard.tasks.alliance;

import dev.frostguard.api.configs.AllianceShopItemEnum;
import dev.frostguard.api.configs.AllianceShopItemEnum.Availability;
import dev.frostguard.api.configs.TpDailyTaskEnum;
import dev.frostguard.api.domain.AccountDescriptor;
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

        InventoryScannerRoutine() {
            super(new AccountDescriptor(3L, "Test", "1", true, 1L, 30L), TpDailyTaskEnum.ALLIANCE_SHOP);
        }

        @Override void switchToTabFlow(Availability tab) {
            tabEntries++;
        }

        @Override void scrollTodayToLastRow() {
            todayScrolls++;
        }

        @Override boolean matchesItemAt(AllianceShopItemEnum item, Availability tab, int position) {
            return (item == AllianceShopItemEnum.VIP_XP_100 && position == 10)
                    || (item == AllianceShopItemEnum.VIP_XP_10 && position == 2);
        }

        @Override boolean hasSoldOut(dev.frostguard.api.domain.AreaData area, AllianceShopItemEnum item) {
            return false;
        }

        @Override PriceCheck validateItemPriceFlow(int position, AllianceShopItemEnum item) {
            return new PriceCheck(BuyResult.PURCHASED, item == AllianceShopItemEnum.VIP_XP_100 ? 3000 : 300, 5);
        }
    }

    private static void setInteger(AllianceShopRoutine routine, String name, int value) throws Exception {
        var field = AllianceShopRoutine.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(routine, value);
    }
}
