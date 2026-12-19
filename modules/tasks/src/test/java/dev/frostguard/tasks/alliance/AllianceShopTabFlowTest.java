package dev.frostguard.tasks.alliance;

import dev.frostguard.api.configs.AllianceShopItemEnum;
import dev.frostguard.api.configs.AllianceShopItemEnum.Availability;
import dev.frostguard.api.configs.TpDailyTaskEnum;
import dev.frostguard.api.domain.AccountDescriptor;
import org.junit.jupiter.api.Test;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class AllianceShopTabFlowTest {
    @Test
    void scansBothTabsBeforeBuyingInAscendingPriceOrder() {
        var routine = new TabRoutine();
        routine.handlePriorityItem(AllianceShopItemEnum.VIP_XP_100);
        assertEquals(List.of("scan WEEKLY", "scan DAILY", "buy DAILY 1", "buy WEEKLY 1", "buy DAILY 6"), routine.actions);
    }

    @Test
    void unknownOutcomeClearsOldFutureScheduleForBoundedFailureRetry() {
        var routine = new TabRoutine();
        routine.reschedule(LocalDateTime.now().plusDays(1));
        IllegalStateException failure = routine.unknownOutcome("unconfirmed tab");
        assertEquals("unconfirmed tab", failure.getMessage());
        assertTrue(routine.isRecurring());
        assertTrue(routine.getScheduled().isAfter(LocalDateTime.now().plusMinutes(4)));
        assertTrue(routine.getScheduled().isBefore(LocalDateTime.now().plusMinutes(6)));
    }

    private static class TabRoutine extends AllianceShopRoutine {
        final List<String> actions = new ArrayList<>();
        TabRoutine() {
            super(new AccountDescriptor(1L, "Test", "1", true, 1L, 30L), TpDailyTaskEnum.ALLIANCE_SHOP);
        }
        @Override List<AllianceShopOfferPlanner.Offer> scanItemOffers(AllianceShopItemEnum item, Availability tab) {
            actions.add("scan " + tab);
            return tab == Availability.WEEKLY
                    ? List.of(new AllianceShopOfferPlanner.Offer(tab, 1, 5000, 1))
                    : List.of(new AllianceShopOfferPlanner.Offer(tab, 6, 6030, 1),
                            new AllianceShopOfferPlanner.Offer(tab, 1, 1330, 1));
        }
        @Override void purchaseObservedOffer(AllianceShopItemEnum item, AllianceShopOfferPlanner.Offer offer) {
            actions.add("buy " + offer.tab() + " " + offer.position());
        }
    }
}
