package dev.frostguard.tasks.alliance;

import dev.frostguard.api.configs.AllianceShopItemEnum;
import dev.frostguard.api.configs.AllianceShopItemEnum.Availability;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;

class AllianceShopTabInventoryTest {
    @Test
    void recordsGridCoordinatesAndOrdersAvailableCardsByPriorityThenPrice() {
        var inventory = new AllianceShopTabInventory(Availability.DAILY, 12);
        inventory.observe(10, AllianceShopItemEnum.VIP_XP_100, 0,
                AllianceShopTabInventory.State.AVAILABLE, 3300, 5);
        inventory.observe(2, AllianceShopItemEnum.VIP_XP_10, 1,
                AllianceShopTabInventory.State.AVAILABLE, 600, 5);
        inventory.observe(7, AllianceShopItemEnum.VIP_XP_100, 0,
                AllianceShopTabInventory.State.AVAILABLE, 3000, 5);
        inventory.observe(9, AllianceShopItemEnum.VIP_XP_100, 0,
                AllianceShopTabInventory.State.SOLD_OUT, 0, 0);

        assertEquals(4, inventory.card(10).line());
        assertEquals(1, inventory.card(10).column());
        assertEquals(AllianceShopItemEnum.VIP_XP_100, inventory.purchaseCandidates().get(0).item());
        assertEquals(7, inventory.purchaseCandidates().get(0).position());
        assertEquals(10, inventory.purchaseCandidates().get(1).position());
        assertEquals(2, inventory.purchaseCandidates().get(2).position());
    }

    @Test
    void confirmedPurchaseChangesOnlyThatCardToPurchased() {
        var inventory = new AllianceShopTabInventory(Availability.DAILY, 12);
        inventory.observe(5, AllianceShopItemEnum.VIP_XP_10, 0,
                AllianceShopTabInventory.State.AVAILABLE, 330, 5);

        inventory.setState(5, AllianceShopTabInventory.State.PURCHASED);

        assertEquals(AllianceShopTabInventory.State.PURCHASED, inventory.card(5).state());
        assertEquals(0, inventory.purchaseCandidates().size());
        assertEquals(AllianceShopTabInventory.State.UNRECOGNIZED, inventory.card(4).state());
    }
}
