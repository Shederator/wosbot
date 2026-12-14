package dev.frostguard.engine.helper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.frostguard.api.configs.TemplatesEnum;
import dev.frostguard.api.domain.AccountDescriptor;
import dev.frostguard.api.domain.ImageSearchResultData;
import dev.frostguard.engine.error.HomeNotFoundException;
import dev.frostguard.engine.input.TapInteractionService;
import dev.frostguard.engine.schedule.LaunchPoint;
import org.junit.jupiter.api.Test;

/** Runs the city/world switch on a simulated clock while the game shows its cloud transition. */
class SceneChangeReadinessTest {

    private static final AccountDescriptor PROFILE =
            new AccountDescriptor(999L, "Synthetic scene change", "review", true, 0L, 0L);

    @Test
    void cloudsOnTheWayToTheWorldNeverReceiveBack() {
        Scenario scenario = new Scenario(TemplatesEnum.GAME_HOME_FURNACE, TemplatesEnum.GAME_HOME_WORLD, 4_500);

        scenario.navigation.ensureCorrectScreenLocation(LaunchPoint.WORLD);

        assertEquals(1, scenario.taps);
        assertEquals(0, scenario.backs, "Back during the transition opens the quit-game dialog");
    }

    @Test
    void cloudsOnTheWayToTheCityNeverReceiveBack() {
        Scenario scenario = new Scenario(TemplatesEnum.GAME_HOME_WORLD, TemplatesEnum.GAME_HOME_FURNACE, 4_500);

        scenario.navigation.ensureCorrectScreenLocation(LaunchPoint.HOME);

        assertEquals(1, scenario.taps);
        assertEquals(0, scenario.backs, "Back during the transition opens the quit-game dialog");
    }

    @Test
    void aSceneThatNeverArrivesStillEndsInBoundedRecovery() {
        Scenario scenario =
                new Scenario(TemplatesEnum.GAME_HOME_FURNACE, TemplatesEnum.GAME_HOME_WORLD, Long.MAX_VALUE);

        assertThrows(HomeNotFoundException.class,
                () -> scenario.navigation.ensureCorrectScreenLocation(LaunchPoint.WORLD));

        assertEquals(1, scenario.taps);
        assertEquals(9, scenario.backs);
    }

    private static final class Scenario {
        private final NavigationHelper navigation;
        private long now;
        private long tappedAt = -1;
        private int taps;
        private int backs;

        private Scenario(TemplatesEnum origin, TemplatesEnum destination, long transitionMillis) {
            TemplateSearchHelper searcher = new TemplateSearchHelper(null, "review", PROFILE) {
                @Override
                ImageSearchResultData doSearch(TemplatesEnum template, SearchConfig config) {
                    now += 20;
                    boolean visible = tappedAt < 0 ? template == origin
                            : template == destination && now - tappedAt >= transitionMillis;
                    return visible ? ImageSearchResultData.hit(650, 1210, 99.0, 80, 80)
                            : ImageSearchResultData.miss();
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
            TapInteractionService recordingTaps = new TapInteractionService(target -> {
                taps++;
                tappedAt = now;
            }, null, millis -> { });
            navigation = new NavigationHelper(null, "review", PROFILE, recordingTaps, searcher) {
                @Override
                void interruptibleWait(long millis) {
                    now += millis;
                }

                @Override
                void pressBack() {
                    backs++;
                }
            };
        }
    }
}
