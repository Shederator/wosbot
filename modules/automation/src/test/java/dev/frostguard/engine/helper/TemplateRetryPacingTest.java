package dev.frostguard.engine.helper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.frostguard.api.configs.TemplatesEnum;
import dev.frostguard.api.domain.AccountDescriptor;
import dev.frostguard.api.domain.ImageSearchResultData;
import dev.frostguard.engine.nav.SearchConfigConstants;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Runs the shared template retry loops on a simulated clock with a fixed cost per search. */
class TemplateRetryPacingTest {

    private static final AccountDescriptor PROFILE =
            new AccountDescriptor(999L, "Synthetic search", "review", true, 0L, 0L);

    @Test
    void fastCaptureStillGivesALateElementTimeToAppear() {
        assertTrue(new Scenario(20, 1_300).locatePattern(
                TemplatesEnum.MAIL_MENU, SearchConfigConstants.SINGLE_WITH_RETRIES).isFound());
    }

    @Test
    void fastMultiMatchSearchIsPacedToo() {
        assertEquals(1, new Scenario(20, 1_300).locateAllPatterns(
                TemplatesEnum.MAIL_MENU, SearchConfigConstants.SINGLE_WITH_RETRIES).size());
    }

    @Test
    void slowCaptureKeepsTheConfiguredPause() {
        Scenario scenario = new Scenario(600, Long.MAX_VALUE);

        assertFalse(scenario.locatePattern(
                TemplatesEnum.MAIL_MENU, SearchConfigConstants.SINGLE_WITH_RETRIES).isFound());
        assertEquals(List.of(200L, 200L), scenario.pauses);
    }

    @Test
    void visibleElementAndSingleCheckNeverPause() {
        Scenario visible = new Scenario(20, 0);
        Scenario singleCheck = new Scenario(20, Long.MAX_VALUE);

        assertTrue(visible.locatePattern(
                TemplatesEnum.MAIL_MENU, SearchConfigConstants.SINGLE_WITH_RETRIES).isFound());
        assertFalse(singleCheck.locatePattern(
                TemplatesEnum.MAIL_MENU, SearchConfigConstants.DEFAULT_SINGLE).isFound());
        assertEquals(List.of(), visible.pauses);
        assertEquals(List.of(), singleCheck.pauses);
    }

    private static final class Scenario extends TemplateSearchHelper {
        private final List<Long> pauses = new ArrayList<>();
        private final long searchMillis;
        private final long visibleAt;
        private long now;

        private Scenario(long searchMillis, long visibleAt) {
            super(null, "review", PROFILE);
            this.searchMillis = searchMillis;
            this.visibleAt = visibleAt;
        }

        @Override
        ImageSearchResultData doSearch(TemplatesEnum template, SearchConfig config) {
            boolean visible = now >= visibleAt;
            now += searchMillis;
            return visible ? ImageSearchResultData.hit(360, 640, 99.0, 80, 40) : ImageSearchResultData.miss();
        }

        @Override
        List<ImageSearchResultData> doMulti(TemplatesEnum template, SearchConfig config) {
            ImageSearchResultData hit = doSearch(template, config);
            return hit.isFound() ? List.of(hit) : List.of();
        }

        @Override
        void pause(long millis) {
            pauses.add(millis);
            now += millis;
        }

        @Override
        long monotonicMillis() {
            return now;
        }
    }
}
