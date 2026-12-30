package dev.frostguard.engine.helper;

import java.awt.Color;
import java.awt.image.BufferedImage;

import dev.frostguard.engine.nav.RallyFlagCoordinates;
import dev.frostguard.vision.color.PixelStats;

/** Classifies one visible formation tile before Frostguard interacts with it. */
final class FormationSlotStateClassifier {

    // Live frames: 249-254 pixels on a badge, none on any other tile.
    private static final int HEROES_OUT_ORANGE_PIXELS_MIN = 100;

    // Real 720x1280 frames measured 595-616 white pixels for saved flags and 86 for an empty slot.
    static final int SAVED_SLOT_WHITE_PIXELS_MIN = 300;

    private FormationSlotStateClassifier() {
    }

    static State classify(boolean padlocked, int whitePixels) {
        if (padlocked) {
            return State.LOCKED;
        }
        return whitePixels >= SAVED_SLOT_WHITE_PIXELS_MIN ? State.SAVED : State.EMPTY_OR_MISSING;
    }

    /** The game badges a formation whose heroes are marching; selecting it leaves their places empty. */
    static boolean heroesAreOut(BufferedImage frame, int flagNumber) {
        return PixelStats.count(frame, RallyFlagCoordinates.heroesOutBadgeForFlag(flagNumber),
                FormationSlotStateClassifier::isBadgeOrange) >= HEROES_OUT_ORANGE_PIXELS_MIN;
    }

    // Compared by colour ratio, so a dimmed screen keeps it. The gold of a selected tile is more yellow.
    private static boolean isBadgeOrange(int rgb) {
        Color color = new Color(rgb);
        int red = color.getRed();
        return red >= 170 && color.getGreen() * 100 >= red * 52 && color.getGreen() * 100 <= red * 66
                && color.getBlue() * 100 <= red * 20;
    }

    enum State {
        SAVED,
        LOCKED,
        EMPTY_OR_MISSING
    }
}
