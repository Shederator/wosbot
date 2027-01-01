package dev.frostguard.engine.helper;

import java.awt.image.BufferedImage;
import java.util.Optional;
import java.util.function.Function;

import dev.frostguard.api.domain.AreaData;
import dev.frostguard.api.domain.ImageSearchResultData;
import dev.frostguard.api.domain.PointData;
import dev.frostguard.engine.nav.CommonGameAreas;
import dev.frostguard.vision.color.GameColors;
import dev.frostguard.vision.color.PixelStats;

/**
 * Finds the stamina item among the rows of the "Obtain more" dialog.
 *
 * <p>Accounts have a different number of rows above it: a Storehouse supply with its own green button
 * and a pet skill. The row below it sells the same item for gems.
 */
final class StaminaDialogRows {

    // Row 0 is the first row; the item areas are measured on row 1.
    private static final int ROWS_ABOVE_MEASURED = 1;
    private static final int ROWS_TO_CHECK = 4;
    private static final int ROW_HEIGHT = 142;
    // On live frames the can shows about 280 orange pixels, the green button about 8,700.
    private static final int MIN_CAN_PIXELS = 100;
    private static final int MIN_GREEN_PIXELS = 4_000;
    private static final int STILL_TOLERANCE_PX = 1;

    record ItemRow(ImageSearchResultData useButton, AreaData itemCount) {
        boolean standsWhere(ItemRow other) {
            PointData here = useButton.getPoint();
            PointData there = other.useButton().getPoint();
            return Math.abs(here.getX() - there.getX()) <= STILL_TOLERANCE_PX
                    && Math.abs(here.getY() - there.getY()) <= STILL_TOLERANCE_PX;
        }
    }

    private StaminaDialogRows() { }

    /** @param useButtonIn looks for the Use label inside one area of the same frame */
    static Optional<ItemRow> findItemRow(BufferedImage frame, Function<AreaData, ImageSearchResultData> useButtonIn) {
        for (int row = 0; row < ROWS_TO_CHECK; row++) {
            if (!isItemRow(frame, row)) {
                continue;
            }
            int down = (row - ROWS_ABOVE_MEASURED) * ROW_HEIGHT;
            ImageSearchResultData useButton =
                    useButtonIn.apply(moved(CommonGameAreas.STAMINA_DIALOG_USE_BUTTON, down));
            if (useButton.isFound()) {
                return Optional.of(new ItemRow(useButton,
                        moved(CommonGameAreas.STAMINA_DIALOG_ITEM_COUNT, down)));
            }
        }
        return Optional.empty();
    }

    /** The gem offer shows the same can, but its button is orange. */
    private static boolean isItemRow(BufferedImage frame, int row) {
        int down = (row - ROWS_ABOVE_MEASURED) * ROW_HEIGHT;
        return PixelStats.count(frame, moved(CommonGameAreas.STAMINA_DIALOG_ITEM_ICON, down),
                GameColors::isActionOrange) >= MIN_CAN_PIXELS
                && PixelStats.count(frame, moved(CommonGameAreas.STAMINA_DIALOG_USE_BUTTON, down),
                        GameColors::isVividGreen) >= MIN_GREEN_PIXELS;
    }

    private static AreaData moved(AreaData area, int down) {
        return new AreaData(
                new PointData(area.topLeft().getX(), area.topLeft().getY() + down),
                new PointData(area.bottomRight().getX(), area.bottomRight().getY() + down));
    }
}
