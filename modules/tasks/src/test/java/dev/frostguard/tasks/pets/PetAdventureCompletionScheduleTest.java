package dev.frostguard.tasks.pets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import dev.frostguard.api.configs.TemplatesEnum;
import dev.frostguard.api.configs.TpDailyTaskEnum;
import dev.frostguard.api.domain.AccountDescriptor;
import dev.frostguard.api.domain.ImageSearchResultData;
import dev.frostguard.api.domain.PointData;
import dev.frostguard.api.runtime.WorkspacePaths;
import dev.frostguard.engine.helper.TemplateSearchHelper;
import dev.frostguard.vision.ocr.ResilientOcrExecutor;

/** Drives raw pin text through the production read, the decision, and the final reschedule. */
class PetAdventureCompletionScheduleTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 5, 10, 0);
    private static final LocalDateTime RESET = NOW.plusHours(14);
    private static final LocalDateTime FALLBACK = NOW.plusHours(2);

    @BeforeAll
    static void createTestWorkspace() throws IOException {
        Files.createDirectories(WorkspacePaths.current().root());
    }

    @Test
    void visitsJustAfterTheEarliestRunningAdventureInsteadOfAFixedTwoHours() {
        assertCompletionVisit(NOW.plusHours(2).plusMinutes(50).plusSeconds(49 + 30), false,
                "04:59:58", "02:50:49");
    }

    @Test
    void usesTheFallbackWhenNothingIsRunning() {
        assertCompletionVisit(FALLBACK, true);
    }

    @Test
    void neverSchedulesInThePast() {
        assertCompletionVisit(NOW.plusMinutes(1), false, "00:00:00");
    }

    @Test
    void usesTheFallbackWhenEveryRunningCountdownIsUnreadable() {
        assertCompletionVisit(FALLBACK, true, "", "2:5");
    }

    @Test
    void boundsALaterReadCountdownByTheFallbackWhenAnotherPinIsUnreadable() {
        assertCompletionVisit(FALLBACK, true, "04:59:58", "");
    }

    @Test
    void keepsAReadCountdownSoonerThanTheFallbackWhenAnotherPinIsUnreadable() {
        TestRoutine routine = new TestRoutine("00:55:07", "");

        routine.rescheduleForChestCompletion();

        assertEquals(List.of(NOW.plusMinutes(55).plusSeconds(7 + 30)), routine.scheduledTimes);
        assertTrue(routine.lastInfo().contains("1 of 2 running countdowns unreadable"), routine.lastInfo());
        assertFalse(routine.lastInfo().contains("fallback"), routine.lastInfo());
    }

    // Live map pins keep HH:MM:SS below one hour, so anything shorter is a partial read.
    @ParameterizedTest
    @ValueSource(strings = {"9", "49", "50:49", "2:50:49", "025049", "02:50:4", "02:50:490", "02:75:49", "81:22:40"})
    void doesNotTreatAPartialOrImplausibleReadAsACountdown(String pinText) {
        assertNull(PetAdventureDecisions.pinCountdown(pinText));
        assertCompletionVisit(FALLBACK, true, pinText);
    }

    @Test
    void readsTheFullPinClockBelowOneHour() {
        assertEquals(Duration.parse("PT11M33S"), PetAdventureDecisions.pinCountdown("00:11:33"));
        assertEquals(Duration.parse("PT2H50M49S"), PetAdventureDecisions.pinCountdown(" 02:50:49\n"));
        assertNull(PetAdventureDecisions.pinCountdown(null));
    }

    @Test
    void withoutAttemptsStillReturnsToClaimTheEarliestRunningAdventure() {
        assertVisitWithoutAttempts(NOW.plusHours(4).plusSeconds(30), RESET, "04:00:00", "05:00:00");
    }

    @Test
    void withoutAttemptsWaitsForTheResetOnlyWhenNothingRunsOrItIsSooner() {
        LocalDateTime soonReset = NOW.plusHours(3);

        assertVisitWithoutAttempts(soonReset, soonReset);
        assertVisitWithoutAttempts(soonReset, soonReset, "04:00:00");
    }

    @Test
    void withoutAttemptsDoesNotWaitForTheResetWhenARunningCountdownIsUnreadable() {
        assertVisitWithoutAttempts(FALLBACK, RESET, "");
        assertVisitWithoutAttempts(FALLBACK, RESET, "04:00:00", "9");
        assertVisitWithoutAttempts(NOW.plusHours(1), NOW.plusHours(1), "");
    }

    // Live 2026-12-10: two pins were running before the tap, none were visible after leaving the
    // no-attempts message, and the visit waited for the game reset.
    @Test
    void noAttemptsMessageKeepsThePinsSeenOnTheMapWhenTheyAreNotVisibleAfterwards() {
        TestRoutine routine = new TestRoutine("03:07:54", "03:08:05");
        routine.mapVisibleAfterNoAttempts = false;

        routine.startAvailableChests();

        assertEquals(List.of(FALLBACK), routine.scheduledTimes);
        assertTrue(routine.lastInfo().contains("2 of 2 running countdowns unreadable"), routine.lastInfo());
    }

    @Test
    void noAttemptsMessageUsesTheCountdownsWhenTheMapIsVisibleAfterwards() {
        TestRoutine routine = new TestRoutine("03:07:54", "04:08:05");

        routine.startAvailableChests();

        assertEquals(List.of(NOW.plusHours(3).plusMinutes(8).plusSeconds(24)), routine.scheduledTimes);
    }

    @Test
    void noAttemptsMessageWaitsForTheResetWhenNoPinWasRunning() {
        TestRoutine routine = new TestRoutine();

        routine.startAvailableChests();

        assertEquals(List.of(RESET), routine.scheduledTimes);
    }

    @Test
    void attemptsBannerParserNeedsTheCountAfterToday() {
        assertEquals(0, PetAdventureDecisions.remainingAttempts("Remaining attemts today: 0"));
        assertEquals(12, PetAdventureDecisions.remainingAttempts("Remaining attempts today:12"));
        assertEquals(null, PetAdventureDecisions.remainingAttempts("Remaining attempts today: O"));
        assertEquals(null, PetAdventureDecisions.remainingAttempts("ee"));
        assertEquals(null, PetAdventureDecisions.remainingAttempts(null));
    }

    private static void assertCompletionVisit(LocalDateTime expected, boolean fallback, String... pins) {
        TestRoutine routine = new TestRoutine(pins);

        routine.rescheduleForChestCompletion();

        assertEquals(List.of(expected), routine.scheduledTimes);
        assertEquals(fallback, routine.lastInfo().contains("fallback"), routine.lastInfo());
    }

    private static void assertVisitWithoutAttempts(LocalDateTime expected, LocalDateTime reset, String... pins) {
        TestRoutine routine = new TestRoutine(pins);
        routine.reset = reset;

        routine.rescheduleWithoutAttempts(0);

        assertEquals(List.of(expected), routine.scheduledTimes);
        assertEquals(expected.equals(reset), routine.lastInfo().contains("game reset"), routine.lastInfo());
        assertEquals(expected.equals(FALLBACK), routine.lastInfo().contains("fallback"), routine.lastInfo());
    }

    private static final class TestRoutine extends PetAdventureChestRoutine {
        private static final AccountDescriptor PROFILE = new AccountDescriptor(
                999L, "Synthetic Pet Adventure", "review", true, 0L, 0L);

        private final List<LocalDateTime> scheduledTimes = new ArrayList<>();
        private final List<String> infoMessages = new ArrayList<>();
        private LocalDateTime reset = RESET;
        private boolean mapVisibleAfterNoAttempts = true;
        private boolean noAttemptsShown;

        private TestRoutine(String... pins) {
            super(PROFILE, TpDailyTaskEnum.PET_ADVENTURE);
            List<ImageSearchResultData> timers = new ArrayList<>();
            for (int pin = 0; pin < pins.length; pin++) {
                timers.add(new ImageSearchResultData(true, new PointData(100, 200 + pin * 100), 95.0));
            }
            this.templateSearchHelper = new TemplateSearchHelper(emuManager, EMULATOR_NUMBER, profile) {
                @Override
                public List<ImageSearchResultData> locateAllPatterns(TemplatesEnum template, SearchConfig config) {
                    if (template == TemplatesEnum.PETS_CHEST_ADVENTURE_TIMER) {
                        return noAttemptsShown && !mapVisibleAfterNoAttempts ? List.of() : timers;
                    }
                    return template == TemplatesEnum.PETS_CHEST_RED
                            ? List.of(ImageSearchResultData.hit(600, 900, 95)) : List.of();
                }

                @Override
                public ImageSearchResultData locatePattern(TemplatesEnum template, SearchConfig config) {
                    if (template == TemplatesEnum.PETS_CHEST_ATTEMPT) {
                        noAttemptsShown = true;
                    }
                    return template == TemplatesEnum.PETS_CHEST_SELECT || template == TemplatesEnum.PETS_CHEST_ATTEMPT
                            ? ImageSearchResultData.hit(360, 1000, 95) : ImageSearchResultData.miss();
                }
            };
            this.durationHelper = new ResilientOcrExecutor<>((settings, topLeft, bottomRight) -> {
                int pin = (topLeft.getY() + PetAdventureDecisions.PILL_TEXT_HALF_HEIGHT - 200) / 100;
                return pins[pin];
            });
        }

        private String lastInfo() {
            return infoMessages.getLast();
        }

        @Override
        LocalDateTime now() {
            return NOW;
        }

        @Override
        LocalDateTime gameReset() {
            return reset;
        }

        @Override
        public boolean tapInside(ImageSearchResultData result) {
            return true;
        }

        @Override
        public void tapInside(PointData corner1, PointData corner2) {
            // No emulator in this test.
        }

        @Override
        public void pressBack() {
            // No emulator in this test.
        }

        @Override
        protected void sleepTask(long millis) {
            // No animation to wait for.
        }

        @Override
        public void reschedule(LocalDateTime time) {
            scheduledTimes.add(time);
        }

        @Override
        public void logInfo(String message) {
            infoMessages.add(message);
        }
    }
}
