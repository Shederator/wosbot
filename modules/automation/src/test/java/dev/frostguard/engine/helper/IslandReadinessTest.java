package dev.frostguard.engine.helper;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.frostguard.api.configs.TemplatesEnum;
import dev.frostguard.api.domain.AccountDescriptor;
import dev.frostguard.api.domain.ImageSearchResultData;
import dev.frostguard.engine.input.TapInteractionService;
import dev.frostguard.engine.nav.SidebarDestination;
import dev.frostguard.engine.schedule.LaunchPoint;
import org.junit.jupiter.api.Test;

/** Opens Life Essence on a simulated clock while the game shows its cloud transition. */
class IslandReadinessTest {

    private static final AccountDescriptor PROFILE =
            new AccountDescriptor(999L, "Synthetic island", "review", true, 0L, 0L);

    @Test
    void reportsTheIslandOnlyAfterItsButtonsAndBuildingsHadTimeToAppear() {
        Scenario scenario = new Scenario(3_000);

        assertTrue(scenario.navigation.navigateToSidebarDestination(SidebarDestination.LIFE_ESSENCE));
        assertTrue(scenario.now >= 8_000, "reported ready after " + scenario.now + " ms");
    }

    @Test
    void anIslandThatNeverLoadsIsAFailedNavigationAndNotAnEmptyIsland() {
        Scenario scenario = new Scenario(Long.MAX_VALUE);

        assertFalse(scenario.navigation.navigateToSidebarDestination(SidebarDestination.LIFE_ESSENCE));
        assertTrue(scenario.now <= 10_000, "gave up after " + scenario.now + " ms");
    }

    private static final class Scenario {
        private final NavigationHelper navigation;
        private long now;

        private Scenario(long islandReadyAt) {
            TemplateSearchHelper searcher = new TemplateSearchHelper(null, "review", PROFILE) {
                @Override
                ImageSearchResultData doSearch(TemplatesEnum template, SearchConfig config) {
                    now += 20;
                    return template == TemplatesEnum.GAME_HOME_WORLD && now >= islandReadyAt
                            ? ImageSearchResultData.hit(650, 1210, 99.8, 80, 80) : ImageSearchResultData.miss();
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
            TapInteractionService taps = new TapInteractionService(target -> { }, null, millis -> { });
            navigation = new NavigationHelper(null, "review", PROFILE, taps, searcher) {
                @Override
                public void ensureCorrectScreenLocation(LaunchPoint target) {
                }

                @Override
                boolean navigateToDirectSidebarDestination(SidebarDestination destination) {
                    return true;
                }

                @Override
                void interruptibleWait(long millis) {
                    now += millis;
                }
            };
        }
    }
}
