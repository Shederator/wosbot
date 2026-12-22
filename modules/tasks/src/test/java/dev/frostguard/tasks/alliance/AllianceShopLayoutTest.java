package dev.frostguard.tasks.alliance;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;

class AllianceShopLayoutTest {
    @Test
    void exposesNamedControlsAndExplicitCardRowsAndColumns() {
        var layout = AllianceShopLayout.STANDARD;

        assertEquals(12, layout.cardPositions().size());
        assertEquals(new AllianceShopLayout.CardPosition(10, 4, 1), layout.cardPositions().get(9));
        assertEquals(new AllianceShopLayout.CardPosition(12, 4, 3), layout.cardPositions().get(11));
        assertEquals(330, layout.purchaseDialog().confirmButton().topLeft().getX());
        assertEquals(815, layout.purchaseDialog().confirmButton().topLeft().getY());
        assertEquals(397, layout.purchaseDialog().addQuantityButton().topLeft().getX());
    }

    @Test
    void derivesCardRegionsFromNamedGridPositionAndExpertOffset() {
        var layout = AllianceShopLayout.STANDARD;

        var ordinaryPrice = layout.cardArea(1, AllianceShopLayout.CardArea.PRICE, false, 0);
        var expertPrice = layout.cardArea(1, AllianceShopLayout.CardArea.PRICE, true, 0);
        var scrolledPrice = layout.cardArea(1, AllianceShopLayout.CardArea.PRICE, true, 100);

        assertEquals(81, ordinaryPrice.topLeft().getX());
        assertEquals(397, ordinaryPrice.topLeft().getY());
        assertEquals(518, expertPrice.topLeft().getY());
        assertEquals(418, scrolledPrice.topLeft().getY());
    }
}
