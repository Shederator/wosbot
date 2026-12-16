package dev.frostguard.tasks.economy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import dev.frostguard.api.configs.TemplatesEnum;
import dev.frostguard.api.configs.TpDailyTaskEnum;
import dev.frostguard.api.domain.AccountDescriptor;
import dev.frostguard.api.domain.AreaData;
import dev.frostguard.api.domain.ImageSearchResultData;
import dev.frostguard.api.domain.PointData;
import dev.frostguard.api.runtime.WorkspacePaths;

/**
 * Drives the production {@code collectChest} action against a simulated city: the reward overlay animates in
 * after the chest tap, ignores close taps until it is visible, and hides the city anchor while it is open.
 */
class StorehouseChestCollectionTest {

    private static final StorehouseBubbleDetector.Candidate CHEST = new StorehouseBubbleDetector.Candidate(
            AreaData.of(100, 520, 140, 560), new PointData(120, 540), 0, 0, 0, 40, 40,
            StorehouseBubbleDetector.Kind.CHEST, true, "");

    @BeforeAll
    static void createTestWorkspace() throws IOException {
        Files.createDirectories(WorkspacePaths.current().root());
    }

    @Test
    void lateOverlayIsClosedOnlyOnceVisibleAndCollectionIsConfirmedByTheBubble() {
        CitySimulation city = new CitySimulation(1_800, Bubble.GONE_ONCE_OVERLAY_CLOSED);

        StorehouseVisitFlow.CollectionState state = city.collectChest();

        assertEquals(StorehouseVisitFlow.CollectionState.CONFIRMED, state);
        assertEquals(1, city.closeTaps.size(), "one close tap, not a blind early one");
        assertTrue(city.closeTaps.get(0) >= 1_800, "close tap at " + city.closeTaps.get(0) + " ms preceded the overlay");
        assertTrue(city.overlayClosed);
        assertEquals(0, city.failureSnapshots);
    }

    @Test
    void overlayThatIgnoresEveryCloseTapLeavesTheCollectionUnknown() {
        CitySimulation city = new CitySimulation(1_800, Bubble.GONE_ONCE_OVERLAY_CLOSED);
        city.closeTapsWork = false;

        StorehouseVisitFlow.CollectionState state = city.collectChest();

        assertEquals(StorehouseVisitFlow.CollectionState.UNKNOWN, state);
        assertEquals(2, city.closeTaps.size(), "close taps stay bounded");
        assertEquals(1, city.failureSnapshots);
    }

    @Test
    void bubbleStillOnTheCityAfterTheOverlayClosesIsUnconfirmed() {
        CitySimulation city = new CitySimulation(1_800, Bubble.STILL_PRESENT);

        StorehouseVisitFlow.CollectionState state = city.collectChest();

        assertEquals(StorehouseVisitFlow.CollectionState.UNCONFIRMED, state);
        assertEquals(1, city.closeTaps.size());
        assertEquals(1, city.failureSnapshots);
    }

    @Test
    void unreadableCityAfterTheOverlayClosesStaysUnknown() {
        CitySimulation city = new CitySimulation(1_800, Bubble.UNREADABLE);

        StorehouseVisitFlow.CollectionState state = city.collectChest();

        assertEquals(StorehouseVisitFlow.CollectionState.UNKNOWN, state);
        assertEquals(1, city.failureSnapshots);
    }

    @Test
    void neverTapsTheCityWhenTheOverlayDoesNotAppear() {
        CitySimulation city = new CitySimulation(-1, Bubble.GONE_ONCE_OVERLAY_CLOSED);

        StorehouseVisitFlow.CollectionState state = city.collectChest();

        assertEquals(StorehouseVisitFlow.CollectionState.CONFIRMED, state);
        assertEquals(0, city.closeTaps.size());
    }

    private enum Bubble {
        GONE_ONCE_OVERLAY_CLOSED,
        STILL_PRESENT,
        UNREADABLE
    }

    private static final class CitySimulation extends StorehouseChestRoutine {
        private final long overlayDelayMillis;
        private final Bubble bubble;
        private final List<Long> closeTaps = new ArrayList<>();
        private long nowMillis;
        private long overlayAppearsAt = -1;
        private boolean closeTapsWork = true;
        private boolean overlayClosed;
        private int failureSnapshots;

        private CitySimulation(long overlayDelayMillis, Bubble bubble) {
            super(new AccountDescriptor(1L, "Test", "1", true, 1L, 30L), TpDailyTaskEnum.STOREHOUSE_CHEST);
            this.overlayDelayMillis = overlayDelayMillis;
            this.bubble = bubble;
        }

        private StorehouseVisitFlow.CollectionState collectChest() {
            return new StorehouseActions().collectChest(CHEST);
        }

        private boolean overlayVisible() {
            return overlayAppearsAt >= 0 && nowMillis >= overlayAppearsAt && !overlayClosed;
        }

        @Override
        public void tapInside(PointData corner1, PointData corner2) {
            if (overlayDelayMillis >= 0) {
                overlayAppearsAt = nowMillis + overlayDelayMillis;
            }
        }

        @Override
        public void tapInside(AreaData area) {
            if (!area.equals(StorehouseChestRoutine.CHEST_REWARD_OVERLAY_CLOSE_AREA)) {
                return;
            }
            closeTaps.add(nowMillis);
            if (overlayVisible() && closeTapsWork) {
                overlayClosed = true;
            }
        }

        @Override
        ImageSearchResultData locateDialogTemplate(TemplatesEnum template, AreaData area, int threshold) {
            if (template == TemplatesEnum.STOREHOUSE_CHEST_REWARD_NEXT_CHEST && overlayVisible()) {
                return ImageSearchResultData.hit(360, 1075, 99);
            }
            return ImageSearchResultData.miss();
        }

        @Override
        StorehouseVisitFlow.Observation<StorehouseBubbleDetector.Candidate> observeBubble(
                StorehouseBubbleDetector.Kind kind, AreaData area) {
            if (overlayVisible() || bubble == Bubble.UNREADABLE) {
                // The city anchor is hidden behind the overlay, so the scan cannot decide.
                return StorehouseVisitFlow.Observation.unknown();
            }
            return bubble == Bubble.STILL_PRESENT
                    ? StorehouseVisitFlow.Observation.found(CHEST)
                    : StorehouseVisitFlow.Observation.absent();
        }

        @Override
        AreaData expandedArea(AreaData area, int margin) {
            return area;
        }

        @Override
        void captureInterfaceFailure(String situation) {
            failureSnapshots++;
        }

        @Override
        long currentNanoTime() {
            return nowMillis * 1_000_000L;
        }

        @Override
        protected void sleepTask(long millis) {
            nowMillis += millis;
        }
    }
}
