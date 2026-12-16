package dev.frostguard.tasks.economy;

import java.time.Duration;
import java.util.Objects;
import java.util.function.LongSupplier;

/**
 * Dismisses the Storehouse chest reward overlay only while it is verified on screen.
 * The overlay animates in, so a close tap sent too early is ignored; a repeated tap
 * is allowed only after a fresh frame still shows the overlay, never on the city.
 */
final class StorehouseChestRewardFlow {

    interface Actions {
        boolean isOverlayVisible();

        void tapClose();

        void waitForNextPoll();
    }

    enum Outcome {
        /** The overlay was seen and then disappeared after a close tap. */
        CLOSED,
        /** The overlay never appeared; no close tap was sent. */
        NEVER_SHOWN,
        /** The overlay remained after every allowed close tap. */
        STILL_OPEN
    }

    private StorehouseChestRewardFlow() {
    }

    static Outcome dismiss(Actions actions, Duration appearTimeout, Duration closeTimeout,
            int maxCloseTaps, LongSupplier nanoTime) {
        Objects.requireNonNull(actions, "actions");
        Objects.requireNonNull(appearTimeout, "appearTimeout");
        Objects.requireNonNull(closeTimeout, "closeTimeout");
        Objects.requireNonNull(nanoTime, "nanoTime");

        if (!awaitOverlay(actions, true, appearTimeout, nanoTime)) {
            return Outcome.NEVER_SHOWN;
        }
        for (int tap = 0; tap < maxCloseTaps; tap++) {
            actions.tapClose();
            if (awaitOverlay(actions, false, closeTimeout, nanoTime)) {
                return Outcome.CLOSED;
            }
        }
        return Outcome.STILL_OPEN;
    }

    private static boolean awaitOverlay(Actions actions, boolean visible, Duration timeout,
            LongSupplier nanoTime) {
        long deadline = nanoTime.getAsLong() + timeout.toNanos();
        while (true) {
            if (actions.isOverlayVisible() == visible) {
                return true;
            }
            if (nanoTime.getAsLong() >= deadline) {
                return false;
            }
            actions.waitForNextPoll();
        }
    }
}
