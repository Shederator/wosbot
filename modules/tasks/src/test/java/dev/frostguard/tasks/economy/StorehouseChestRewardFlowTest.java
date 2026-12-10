package dev.frostguard.tasks.economy;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.Test;

class StorehouseChestRewardFlowTest {

    private static final Duration APPEAR = Duration.ofSeconds(3);
    private static final Duration CLOSE = Duration.ofMillis(1_500);

    @Test
    void waitsForTheAnimatedOverlayBeforeSendingTheCloseTap() {
        ScriptedActions actions = new ScriptedActions(false, false, true, false);

        StorehouseChestRewardFlow.Outcome outcome = dismiss(actions);

        assertEquals(StorehouseChestRewardFlow.Outcome.CLOSED, outcome);
        assertEquals(1, actions.closeTaps);
        assertEquals(3, actions.tapAfterCheck, "close tap must follow the first frame that shows the overlay");
    }

    @Test
    void repeatsTheCloseTapOnlyWhileAFreshFrameStillShowsTheOverlay() {
        // Visible, then still visible through the first close window, then gone after the second tap.
        ScriptedActions actions = new ScriptedActions(true, true, true, true, true, true, true, true, false);

        StorehouseChestRewardFlow.Outcome outcome = dismiss(actions);

        assertEquals(StorehouseChestRewardFlow.Outcome.CLOSED, outcome);
        assertEquals(2, actions.closeTaps);
    }

    @Test
    void neverTapsTheCityWhenTheOverlayDoesNotAppear() {
        ScriptedActions actions = new ScriptedActions(false);

        StorehouseChestRewardFlow.Outcome outcome = dismiss(actions);

        assertEquals(StorehouseChestRewardFlow.Outcome.NEVER_SHOWN, outcome);
        assertEquals(0, actions.closeTaps);
    }

    @Test
    void reportsStillOpenAfterTheBoundedCloseTaps() {
        ScriptedActions actions = new ScriptedActions(true);

        StorehouseChestRewardFlow.Outcome outcome = dismiss(actions);

        assertEquals(StorehouseChestRewardFlow.Outcome.STILL_OPEN, outcome);
        assertEquals(2, actions.closeTaps);
    }

    private static StorehouseChestRewardFlow.Outcome dismiss(ScriptedActions actions) {
        return StorehouseChestRewardFlow.dismiss(actions, APPEAR, CLOSE, 2, actions.clock::get);
    }

    /** Replays overlay observations; the last one repeats. Each poll advances the clock 250 ms. */
    private static final class ScriptedActions implements StorehouseChestRewardFlow.Actions {
        private final Deque<Boolean> overlay = new ArrayDeque<>();
        private final AtomicLong clock = new AtomicLong();
        private boolean last;
        private int checks;
        private int closeTaps;
        private int tapAfterCheck = -1;

        ScriptedActions(Boolean... observations) {
            overlay.addAll(java.util.List.of(observations));
        }

        @Override
        public boolean isOverlayVisible() {
            checks++;
            if (!overlay.isEmpty()) {
                last = overlay.removeFirst();
            }
            return last;
        }

        @Override
        public void tapClose() {
            closeTaps++;
            if (tapAfterCheck < 0) {
                tapAfterCheck = checks;
            }
        }

        @Override
        public void waitForNextPoll() {
            clock.addAndGet(Duration.ofMillis(250).toNanos());
        }
    }
}
