package dev.frostguard.tasks.alliance;

import dev.frostguard.api.configs.AllianceShopItemEnum.Availability;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AllianceShopOfferPlannerTest {
    @Test
    void ordersOffersByPriceAndDeduplicatesOverlappingViews() {
        var first = new AllianceShopOfferPlanner.Offer(Availability.DAILY, 6, 6030, 5);
        var overlap = new AllianceShopOfferPlanner.Offer(Availability.DAILY, 6, 6030, 5);
        var discounted = new AllianceShopOfferPlanner.Offer(Availability.DAILY, 1, 1330, 5);
        var weekly = new AllianceShopOfferPlanner.Offer(Availability.WEEKLY, 1, 5000, 1);
        assertEquals(List.of(discounted, weekly, first),
                AllianceShopOfferPlanner.prioritize(List.of(first, overlap, discounted, weekly)));
    }
    @Test
    void rejectsConflictingObservationsOfTheSameCard() {
        var first = new AllianceShopOfferPlanner.Offer(Availability.DAILY, 6, 6030, 5);
        var changed = new AllianceShopOfferPlanner.Offer(Availability.DAILY, 6, 1330, 5);
        assertThrows(IllegalStateException.class, () -> AllianceShopOfferPlanner.prioritize(List.of(first, changed)));
    }

}
