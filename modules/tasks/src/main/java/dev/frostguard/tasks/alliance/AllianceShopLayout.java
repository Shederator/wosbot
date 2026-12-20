package dev.frostguard.tasks.alliance;

import dev.frostguard.api.domain.AreaData;
import dev.frostguard.api.domain.PointData;
import java.util.List;

/** Named coordinates and grid positions for the standard Alliance Shop screen. */
final class AllianceShopLayout {
    static final AllianceShopLayout STANDARD = new AllianceShopLayout(
            new ShopNavigation(
                    region(493, 1187, 561, 1240),
                    region(580, 30, 670, 50),
                    region(272, 257, 443, 285),
                    region(270, 30, 280, 80),
                    new Tab(region(150, 1233, 290, 1263), region(150, 1220, 290, 1270)),
                    new Tab(region(450, 1233, 590, 1263), region(450, 1220, 590, 1270))),
            new PurchaseDialog(
                    region(596, 690, 626, 717),
                    region(397, 691, 425, 716),
                    region(330, 815, 420, 840)),
            new ScrollGesture(new PointData(360, 1050), new PointData(360, 623), 500, 500),
            new CardGrid(
                    List.of(
                            new CardPosition(1, 1, 1), new CardPosition(2, 1, 2), new CardPosition(3, 1, 3),
                            new CardPosition(4, 2, 1), new CardPosition(5, 2, 2), new CardPosition(6, 2, 3),
                            new CardPosition(7, 3, 1), new CardPosition(8, 3, 2), new CardPosition(9, 3, 3),
                            new CardPosition(10, 4, 1), new CardPosition(11, 4, 2), new CardPosition(12, 4, 3)),
                    27, 192, 215, 266, 5, 19, 121, 9,
                    new CardField(0, 0, 215, 266),
                    new CardField(54, 210, 158, 48),
                    new CardField(65, 165, 100, 35), 1207));

    private final ShopNavigation navigation;
    private final PurchaseDialog purchaseDialog;
    private final ScrollGesture scrollGesture;
    private final CardGrid cards;

    private AllianceShopLayout(
            ShopNavigation navigation,
            PurchaseDialog purchaseDialog,
            ScrollGesture scrollGesture,
            CardGrid cards) {
        this.navigation = navigation;
        this.purchaseDialog = purchaseDialog;
        this.scrollGesture = scrollGesture;
        this.cards = cards;
    }

    ShopNavigation navigation() { return navigation; }
    PurchaseDialog purchaseDialog() { return purchaseDialog; }
    ScrollGesture scrollGesture() { return scrollGesture; }
    List<CardPosition> cardPositions() { return cards.positions(); }
    int visibleCardCount() { return cards.visibleCount(); }
    int dailyCardCount() { return cards.positions().size(); }
    int lastRowBottomLimit() { return cards.lastRowBottomLimit(); }
    AreaData cardArea(int number, CardArea area, boolean expertUnlocked, int scrollOffset) {
        CardPosition position = cards.position(number);
        CardField field = switch (area) {
            case ITEM -> cards.item();
            case PRICE -> cards.price();
            case QUANTITY -> cards.quantity();
        };
        return cards.area(position, field, expertUnlocked, scrollOffset);
    }

    enum CardArea { ITEM, PRICE, QUANTITY }

    record Region(PointData topLeft, PointData bottomRight) {
        AreaData asArea() { return new AreaData(topLeft, bottomRight); }
    }

    record Tab(Region touchArea, Region labelArea) { }

    record ShopNavigation(
            Region allianceButton,
            Region shopDetailsButton,
            Region coinBalance,
            Region closeButton,
            Tab todayTab,
            Tab weekTab) { }

    record PurchaseDialog(Region maxQuantityButton, Region addQuantityButton, Region confirmButton) { }

    record ScrollGesture(PointData top, PointData bottom, int durationMs, int settleMs) { }

    record CardPosition(int number, int row, int column) { }

    private record CardField(int x, int y, int width, int height) { }

    private record CardGrid(
            List<CardPosition> positions,
            int left,
            int top,
            int width,
            int height,
            int horizontalGap,
            int verticalGap,
            int expertOffset,
            int visibleCount,
            CardField item,
            CardField price,
            CardField quantity,
            int lastRowBottomLimit) {
        private CardGrid {
            positions = List.copyOf(positions);
        }

        CardPosition position(int number) {
            if (number < 1 || number > positions.size()) {
                throw new IllegalArgumentException("Card number must be between 1 and " + positions.size());
            }
            return positions.stream()
                    .filter(position -> position.number() == number)
                    .findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("No Alliance Shop card position " + number));
        }

        AreaData area(CardPosition position, CardField field, boolean expertUnlocked, int scrollOffset) {
            int cardX = left + (position.column() - 1) * (width + horizontalGap);
            int cardY = top + (position.row() - 1) * (height + verticalGap)
                    + (expertUnlocked ? expertOffset : 0) - scrollOffset;
            PointData topLeft = new PointData(cardX + field.x(), cardY + field.y());
            PointData bottomRight = new PointData(topLeft.getX() + field.width(), topLeft.getY() + field.height());
            return new AreaData(topLeft, bottomRight);
        }
    }

    private static Region region(int x1, int y1, int x2, int y2) {
        return new Region(new PointData(x1, y1), new PointData(x2, y2));
    }
}
