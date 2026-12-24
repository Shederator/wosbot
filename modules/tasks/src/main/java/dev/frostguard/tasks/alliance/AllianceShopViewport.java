package dev.frostguard.tasks.alliance;

import java.awt.image.BufferedImage;

final class AllianceShopViewport {
    private static final int WIDTH = 720;
    private static final int HEIGHT = 1280;
    private static final int COLOR_DISTANCE = 36;
    private static final int MAX_OFFSET = 400;

    private AllianceShopViewport() {}

    static int scrollOffset(BufferedImage before, BufferedImage after) {
        if (before == null || after == null || before.getWidth() != WIDTH || before.getHeight() != HEIGHT
                || after.getWidth() != WIDTH || after.getHeight() != HEIGHT) {
            return -1;
        }
        int bestOffset = 0;
        int bestMatches = -1;
        int stationary = 0;
        int total = 0;
        for (int offset = 0; offset <= MAX_OFFSET; offset++) {
            int matches = 0;
            int samples = 0;
            for (int y = 630; y < 830; y += 8) {
                for (int x = 45; x < 675; x += 8) {
                    if (distance(before.getRGB(x, y), after.getRGB(x, y - offset)) < COLOR_DISTANCE) matches++;
                    samples++;
                }
            }
            if (offset == 0) { stationary = matches; total = samples; }
            if (matches > bestMatches) { bestMatches = matches; bestOffset = offset; }
        }
        return bestOffset > 0 && bestMatches >= total * 0.70 && bestMatches - stationary >= total * 0.20
                ? bestOffset : -1;
    }

    private static int distance(int a, int b) {
        return Math.abs(((a >> 16) & 255) - ((b >> 16) & 255))
                + Math.abs(((a >> 8) & 255) - ((b >> 8) & 255))
                + Math.abs((a & 255) - (b & 255));
    }
}
