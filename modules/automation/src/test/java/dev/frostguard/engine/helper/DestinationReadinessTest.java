package dev.frostguard.engine.helper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.frostguard.api.configs.TemplatesEnum;
import dev.frostguard.api.domain.AccountDescriptor;
import dev.frostguard.api.domain.ImageSearchResultData;
import dev.frostguard.engine.helper.NavigationHelper.BuildingDestination;
import dev.frostguard.engine.schedule.LaunchPoint;
import org.junit.jupiter.api.Test;

/** Runs the Intel and Farm confirmations on a simulated clock with near-instant captures. */
class DestinationReadinessTest {

    private static final AccountDescriptor PROFILE =
            new AccountDescriptor(999L, "Synthetic readiness", "review", true, 0L, 0L);

    @Test
    void oneShortcutTapWaitsForASlowIntelMap() {
        Scenario scenario = new Scenario();
        scenario.intelVisibleAfterTap = 4_200;

        assertTrue(scenario.openIntelFromWilderness());
        assertEquals(1, scenario.intelTaps);
    }

    @Test
    void intelMapThatNeverOpensStaysBounded() {
        Scenario scenario = new Scenario();
        scenario.intelVisibleAfterTap = Long.MAX_VALUE;

        assertFalse(scenario.openIntelFromWilderness());
        assertEquals(3, scenario.intelTaps);
        assertTrue(scenario.now <= 25_000, "took " + scenario.now + " ms");
    }

    @Test
    void farmEntryThatAppearsLateIsStillConfirmed() {
        Scenario scenario = new Scenario();
        scenario.farmVisibleAt = 2_000;

        assertTrue(scenario.navigateToBuilding(BuildingDestination.FARM));
    }

    @Test
    void farmSwipeThatCameBeforeTheListIsRepeated() {
        Scenario scenario = new Scenario();
        scenario.farmVisibleAt = Long.MAX_VALUE;
        scenario.listOpenAt = 1_200;

        assertTrue(scenario.navigateToBuilding(BuildingDestination.FARM));
    }

    @Test
    void missingFarmEntryStaysBoundedAndClosesTheListOnce() {
        Scenario scenario = new Scenario();
        scenario.farmVisibleAt = Long.MAX_VALUE;
        scenario.listOpenAt = Long.MAX_VALUE;

        assertFalse(scenario.navigateToBuilding(BuildingDestination.FARM));
        assertEquals(1, scenario.backs);
        assertTrue(scenario.now <= 6_000, "took " + scenario.now + " ms");
    }

    private static final class Scenario extends NavigationHelper {
        private static final long CAPTURE_MILLIS = 20;

        private long now;
        private long intelVisibleAfterTap;
        private long intelTappedAt = -1;
        private int intelTaps;
        private long farmVisibleAt;
        private long listOpenAt = Long.MAX_VALUE;
        private boolean scrolled;
        private int backs;

        private Scenario() {
            super(null, "review", PROFILE);
        }

        @Override
        public void ensureCorrectScreenLocation(LaunchPoint target) {
        }

        @Override
        ImageSearchResultData locateIntelShortcut() {
            now += CAPTURE_MILLIS;
            return ImageSearchResultData.hit(663, 862, 99, 44, 44);
        }

        @Override
        void tapIntelShortcut(ImageSearchResultData button) {
            intelTaps++;
            intelTappedAt = now;
        }

        @Override
        boolean isIntelTemplateVisible(TemplatesEnum template) {
            now += CAPTURE_MILLIS;
            return intelTappedAt >= 0 && now - intelTappedAt >= intelVisibleAfterTap;
        }

        @Override
        boolean waitForIntelTransition(long milliseconds) {
            now += milliseconds;
            return true;
        }

        @Override
        void swipeToFarmEntry() {
            scrolled |= now >= listOpenAt;
        }

        @Override
        boolean isFarmEntryVisible() {
            now += CAPTURE_MILLIS;
            return scrolled || now >= farmVisibleAt;
        }

        @Override
        void waitForBuildingTransition() {
            now += 500;
        }

        @Override
        void pressBackFromSurvivorStatus() {
            backs++;
        }

        @Override
        void tapSurvivorStatusEntry() {
        }

        @Override
        void tapBuildingEntry(BuildingDestination destination) {
        }

        @Override
        void tapBuildingGo(BuildingDestination destination) {
        }

        @Override
        void tapBuildingUnfocusArea(BuildingDestination destination) {
        }

        @Override
        long monotonicMillis() {
            return now;
        }
    }
}
