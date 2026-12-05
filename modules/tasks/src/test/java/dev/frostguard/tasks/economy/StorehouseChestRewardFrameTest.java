package dev.frostguard.tasks.economy;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.util.Objects;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import dev.frostguard.api.configs.TemplatesEnum;
import dev.frostguard.api.domain.ImageSearchResultData;
import dev.frostguard.vision.match.OpenCvPatternLocator;

/**
 * Live 2026-12-05 frames where the single early close tap left the chest reward
 * overlay open, so the city anchor was missing during the bubble check.
 */
class StorehouseChestRewardFrameTest {

    private static final double MATCH_THRESHOLD = 88;

    @BeforeAll
    static void loadOpenCv() throws IOException {
        try {
            OpenCvPatternLocator.loadNativeLibrary();
        } catch (UnsatisfiedLinkError ignored) {
            // Another frame test may already have loaded the native library in this JVM.
        }
    }

    @Test
    void recognisesTheChestRewardOverlayWithDifferentCountdowns() throws IOException {
        for (String name : new String[]{"chest-reward-overlay.png", "chest-reward-overlay-repeat.png"}) {
            assertTrue(overlayVisible(name), name);
        }
    }

    @Test
    void doesNotReportTheOverlayOnTheCityOrTheStaminaDialog() throws IOException {
        for (String name : new String[]{"city-can-visible.png", "stamina-reward-claim-visible.png"}) {
            assertFalse(overlayVisible(name), name);
        }
    }

    private boolean overlayVisible(String name) throws IOException {
        ImageSearchResultData result = OpenCvPatternLocator.locatePattern(
                encoded(name), TemplatesEnum.STOREHOUSE_CHEST_REWARD_NEXT_CHEST,
                StorehouseChestRoutine.CHEST_REWARD_NEXT_CHEST_AREA.topLeft(),
                StorehouseChestRoutine.CHEST_REWARD_NEXT_CHEST_AREA.bottomRight(),
                MATCH_THRESHOLD);
        return result != null && result.isFound();
    }

    private byte[] encoded(String name) throws IOException {
        try (InputStream stream = getClass().getResourceAsStream("/storehouse/" + name)) {
            return Objects.requireNonNull(stream, "Missing Storehouse frame: " + name).readAllBytes();
        }
    }
}
