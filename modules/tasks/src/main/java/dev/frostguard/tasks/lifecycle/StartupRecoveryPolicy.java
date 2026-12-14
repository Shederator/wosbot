package dev.frostguard.tasks.lifecycle;

import java.time.Duration;

final class StartupRecoveryPolicy {

    static final int MAX_UNKNOWN_BLOCKER_BACK_ATTEMPTS = 1;
    static final int MIN_HOME_SCREEN_CHECKS = 10;
    static final Duration MIN_HOME_SCREEN_WAIT = Duration.ofMinutes(2);
    static final int MAX_EMULATOR_BOOT_ATTEMPTS = 3;
    static final Duration EMULATOR_BOOT_FAILURE_COOLDOWN = Duration.ofMinutes(15);
    static final Duration UNKNOWN_BLOCKER_COOLDOWN = Duration.ofMinutes(15);
    static final Duration PLAY_STORE_REDIRECT_COOLDOWN = Duration.ofHours(1);
    static final Duration UPDATE_FOLLOW_UP_COOLDOWN = Duration.ofMinutes(15);

    private StartupRecoveryPolicy() {
    }

    /**
     * Both limits must be used up before recovery input. Checks alone end too early with a fast
     * capture backend, because the game needs the same time to load however fast it is observed.
     * Once the game has loaded, a missing home screen is a blocker and needs no loading time.
     */
    static boolean homeScreenWaitExhausted(int checks, Duration waited, boolean gameLoaded) {
        return checks >= MIN_HOME_SCREEN_CHECKS
                && (gameLoaded || waited.compareTo(MIN_HOME_SCREEN_WAIT) >= 0);
    }

    static UnknownBlockerAction forUnknownBlocker(boolean gameForeground, int completedBackAttempts) {
        return gameForeground && completedBackAttempts < MAX_UNKNOWN_BLOCKER_BACK_ATTEMPTS
                ? UnknownBlockerAction.TRY_GAME_BACK
                : UnknownBlockerAction.COOLDOWN_AND_RELEASE_SLOT;
    }

    enum UnknownBlockerAction {
        TRY_GAME_BACK,
        COOLDOWN_AND_RELEASE_SLOT
    }
}
