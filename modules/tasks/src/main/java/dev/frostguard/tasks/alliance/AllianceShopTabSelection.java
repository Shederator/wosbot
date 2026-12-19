package dev.frostguard.tasks.alliance;

import java.awt.image.BufferedImage;

final class AllianceShopTabSelection {
    private static final int WIDTH = 720;
    private static final int HEIGHT = 1280;
    private static final int TODAY_SAMPLE_X = 80;
    private static final int WEEK_SAMPLE_X = 430;
    private static final int SAMPLE_TOP = 1215;
    private static final int SAMPLE_BOTTOM = 1230;
    private static final int SAMPLE_STEP = 5;
    private static final int SAMPLE_WIDTH = 15;
    private static final int MIN_MATCHES = 14;
    private static final int MIN_RED = 195;
    private static final int MIN_GREEN_BLUE = 210;
    private static final int MAX_RED_GREEN_DIFFERENCE = 35;

    private AllianceShopTabSelection() {}

    static boolean selected(BufferedImage image, boolean today) {
        if (image == null || image.getWidth() != WIDTH || image.getHeight() != HEIGHT) {
            return false;
        }
        int x = today ? TODAY_SAMPLE_X : WEEK_SAMPLE_X;
        int matches = 0;
        // Sample away from text and rounded borders; selected tabs are pale blue, inactive tabs darker blue.
        for (int y = SAMPLE_TOP; y <= SAMPLE_BOTTOM; y += SAMPLE_STEP) {
            for (int dx = 0; dx <= SAMPLE_WIDTH; dx += SAMPLE_STEP) {
                int rgb = image.getRGB(x + dx, y);
                int r = (rgb >> 16) & 255;
                int g = (rgb >> 8) & 255;
                int b = rgb & 255;
                if (r >= MIN_RED && g >= MIN_GREEN_BLUE && b >= MIN_GREEN_BLUE
                        && Math.abs(r - g) <= MAX_RED_GREEN_DIFFERENCE) {
                    matches++;
                }
            }
        }
        return matches >= MIN_MATCHES;
    }
}
