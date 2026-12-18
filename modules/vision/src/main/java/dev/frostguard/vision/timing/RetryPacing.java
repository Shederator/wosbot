package dev.frostguard.vision.timing;

/**
 * Keeps screen-read retries tied to time instead of capture speed.
 *
 * <p>Retry counts across the routines were chosen with ADB screencap, where one capture took
 * roughly half a second. A backend that captures in milliseconds would otherwise use up the same
 * number of attempts before the game has drawn the screen.
 */
public final class RetryPacing {

    /** Shortest time one failed attempt may take before the configured pause starts. */
    public static final long MIN_ATTEMPT_MILLIS = 500;

    private RetryPacing() {
    }

    /** Returns the pause before the next attempt; slower attempts keep the configured pause. */
    public static long pauseAfter(long attemptMillis, long configuredPauseMillis) {
        return configuredPauseMillis + Math.max(0, MIN_ATTEMPT_MILLIS - attemptMillis);
    }
}
