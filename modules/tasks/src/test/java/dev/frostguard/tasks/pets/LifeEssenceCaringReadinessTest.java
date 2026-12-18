package dev.frostguard.tasks.pets;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class LifeEssenceCaringReadinessTest {

    @Test
    void theIslandListGetsTimeToFillInBeforeTheDayIsWrittenOff() {
        long waited = LifeEssenceCaringRoutine.CARING_AVAILABLE_SEARCH.getMinSearchMillis();

        assertTrue(waited >= 5_000, "a miss is final after " + waited + " ms");
    }
}
