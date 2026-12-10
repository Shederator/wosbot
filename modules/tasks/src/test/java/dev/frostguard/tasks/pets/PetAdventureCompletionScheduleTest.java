package dev.frostguard.tasks.pets;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

class PetAdventureCompletionScheduleTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 5, 10, 0);
    private static final Duration FALLBACK = Duration.ofHours(2);

    @Test
    void visitsJustAfterTheEarliestRunningAdventureInsteadOfAFixedTwoHours() {
        LocalDateTime next = PetAdventureDecisions.nextCompletionCheck(NOW,
                List.of(Duration.parse("PT4H59M58S"), Duration.parse("PT2H50M49S")), FALLBACK);

        assertEquals(NOW.plusHours(2).plusMinutes(50).plusSeconds(49 + 30), next);
    }

    @Test
    void usesTheFallbackWhenNoCountdownWasRead() {
        assertEquals(NOW.plus(FALLBACK), PetAdventureDecisions.nextCompletionCheck(NOW, List.of(), FALLBACK));
        assertEquals(NOW.plus(FALLBACK), PetAdventureDecisions.nextCompletionCheck(NOW, null, FALLBACK));
    }

    @Test
    void ignoresImplausibleReadsAndNeverSchedulesInThePast() {
        assertEquals(NOW.plus(FALLBACK), PetAdventureDecisions.nextCompletionCheck(NOW,
                Arrays.asList(null, Duration.ofHours(81), Duration.ofSeconds(-5)), FALLBACK));
        assertEquals(NOW.plusMinutes(1), PetAdventureDecisions.nextCompletionCheck(NOW,
                List.of(Duration.ZERO), FALLBACK));
    }

    @Test
    void withoutAttemptsStillReturnsToClaimTheEarliestRunningAdventure() {
        LocalDateTime reset = NOW.plusHours(14);

        assertEquals(NOW.plusHours(4).plusSeconds(30), PetAdventureDecisions.nextVisitWithoutAttempts(
                NOW, List.of(Duration.ofHours(4), Duration.ofHours(5)), reset));
    }

    @Test
    void withoutAttemptsWaitsForTheResetWhenNothingRunsOrItIsSooner() {
        LocalDateTime reset = NOW.plusHours(3);

        assertEquals(reset, PetAdventureDecisions.nextVisitWithoutAttempts(NOW, List.of(), reset));
        assertEquals(reset, PetAdventureDecisions.nextVisitWithoutAttempts(
                NOW, List.of(Duration.ofHours(4)), reset));
    }

    @Test
    void attemptsBannerParserNeedsTheCountAfterToday() {
        assertEquals(0, PetAdventureDecisions.remainingAttempts("Remaining attemts today: 0"));
        assertEquals(12, PetAdventureDecisions.remainingAttempts("Remaining attempts today:12"));
        assertEquals(null, PetAdventureDecisions.remainingAttempts("Remaining attempts today: O"));
        assertEquals(null, PetAdventureDecisions.remainingAttempts("ee"));
        assertEquals(null, PetAdventureDecisions.remainingAttempts(null));
    }
}
