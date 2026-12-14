package dev.frostguard.engine.helper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.frostguard.api.configs.TemplatesEnum;
import dev.frostguard.api.domain.AccountDescriptor;
import dev.frostguard.api.domain.ImageSearchResultData;
import dev.frostguard.engine.input.TapInteractionService;
import org.junit.jupiter.api.Test;

/**
 * Runs the production alliance navigation and search loop on a simulated clock, so the
 * cost of one capture decides how quickly the retry attempts are used up.
 */
class AllianceMenuReadinessTest {

    private static final AccountDescriptor PROFILE =
            new AccountDescriptor(999L, "Synthetic alliance navigation", "review", true, 0L, 0L);

    @Test
    void fastCaptureWaitsForTheAllianceScreenToBeDrawn() {
        Scenario scenario = new Scenario(60, 2_000);

        assertTrue(scenario.openTechMenu());
        assertEquals(2, scenario.taps, "Alliance button, then the detected menu entry");
    }

    @Test
    void missingEntryStopsAfterABoundedWaitWithoutTappingIt() {
        Scenario scenario = new Scenario(60, Long.MAX_VALUE);

        assertFalse(scenario.openTechMenu());
        assertEquals(1, scenario.taps);
        assertTrue(scenario.now >= 3_000 && scenario.now <= 4_000, "waited " + scenario.now + " ms");
    }

    @Test
    void slowCaptureKeepsItsThreeAttempts() {
        Scenario scenario = new Scenario(2_500, Long.MAX_VALUE);

        assertFalse(scenario.openTechMenu());
        assertEquals(3, scenario.searches);
    }

    private static final class Scenario {
        private final long captureMillis;
        private final long screenReadyAt;
        private long now;
        private int searches;
        private int taps;

        private Scenario(long captureMillis, long screenReadyAt) {
            this.captureMillis = captureMillis;
            this.screenReadyAt = screenReadyAt;
        }

        private boolean openTechMenu() {
            TemplateSearchHelper searcher = new TemplateSearchHelper(null, "review", PROFILE) {
                @Override
                ImageSearchResultData doSearch(TemplatesEnum template, SearchConfig config) {
                    assertEquals(TemplatesEnum.ALLIANCE_TECH_BUTTON, template);
                    boolean drawn = now >= screenReadyAt;
                    searches++;
                    now += captureMillis;
                    return drawn ? ImageSearchResultData.hit(360, 640, 99.0, 80, 40) : ImageSearchResultData.miss();
                }

                @Override
                void pause(long millis) {
                    now += millis;
                }

                @Override
                long monotonicMillis() {
                    return now;
                }
            };
            TapInteractionService recordingTaps =
                    new TapInteractionService(target -> taps++, null, millis -> { });
            return new NavigationHelper(null, "review", PROFILE, recordingTaps, searcher)
                    .navigateToAllianceMenu(NavigationHelper.AllianceMenu.TECH);
        }
    }
}
