package dev.frostguard.engine.helper;

import java.awt.Color;
import java.awt.image.BufferedImage;

import dev.frostguard.api.domain.AreaData;
import dev.frostguard.api.domain.PointData;
import dev.frostguard.vision.color.PixelStats;

/**
 * Tells whether a creature or resource tab of the world search panel is the open one.
 *
 * <p>The game draws a white bracket around each corner of the open tab. The strip scrolls, so the
 * corners are measured from the tab's own icon.
 */
public final class SearchTabSelection {

    // Live 720x1280 frames: 283-316 bright grey pixels per corner of the open tab, 46 at most on another
    // tab. The brightness limit leaves room for a dimmed screen (252-280 at 80 % brightness).
    private static final int BRIGHT_MIN = 175;
    private static final int GREY_SPREAD_MAX = 30;
    private static final int BRACKET_PIXELS_MIN = 150;
    private static final int CORNER_SIZE = 25;
    private static final int LEFT_OFFSET = -78;
    private static final int RIGHT_OFFSET = 54;
    private static final int TOP_OFFSET = -56;
    private static final int BOTTOM_OFFSET = 44;

    private SearchTabSelection() {
    }

    public static boolean isSelected(BufferedImage frame, PointData iconCentre) {
        return hasBracket(frame, iconCentre, LEFT_OFFSET, TOP_OFFSET)
                && hasBracket(frame, iconCentre, RIGHT_OFFSET, TOP_OFFSET)
                && hasBracket(frame, iconCentre, LEFT_OFFSET, BOTTOM_OFFSET)
                && hasBracket(frame, iconCentre, RIGHT_OFFSET, BOTTOM_OFFSET);
    }

    private static boolean hasBracket(BufferedImage frame, PointData iconCentre, int offsetX, int offsetY) {
        int x = iconCentre.getX() + offsetX;
        int y = iconCentre.getY() + offsetY;
        return PixelStats.count(frame, AreaData.of(x, y, x + CORNER_SIZE, y + CORNER_SIZE),
                SearchTabSelection::isBrightGrey) >= BRACKET_PIXELS_MIN;
    }

    private static boolean isBrightGrey(int rgb) {
        Color color = new Color(rgb);
        int darkest = Math.min(color.getRed(), Math.min(color.getGreen(), color.getBlue()));
        int brightest = Math.max(color.getRed(), Math.max(color.getGreen(), color.getBlue()));
        return darkest >= BRIGHT_MIN && brightest - darkest <= GREY_SPREAD_MAX;
    }
}
