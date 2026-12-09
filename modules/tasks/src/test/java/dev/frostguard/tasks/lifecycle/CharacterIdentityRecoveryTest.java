package dev.frostguard.tasks.lifecycle;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayDeque;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import dev.frostguard.engine.helper.CharacterSwitchHelper.MatchStatus;

/**
 * 2026-12-05 live: a Craftsman's Treasure offer opened about ten seconds after a character
 * reload, after the settle wait. Chief Profile never opened and the profile paused.
 */
class CharacterIdentityRecoveryTest {

    @Test
    void unreadableIdentityGetsOneRecoveryAndOneMoreRead() {
        ArrayDeque<MatchStatus> reads = new ArrayDeque<>(List.of(MatchStatus.UNKNOWN, MatchStatus.MATCH));
        AtomicInteger recoveries = new AtomicInteger();

        MatchStatus status = InitializeRoutine.inspectWithOneRecovery(reads::poll, () -> {
            recoveries.incrementAndGet();
            return true;
        });

        assertEquals(MatchStatus.MATCH, status);
        assertEquals(1, recoveries.get());
    }

    @Test
    void stillUnreadableAfterRecoveryStaysUnknown() {
        ArrayDeque<MatchStatus> reads = new ArrayDeque<>(List.of(MatchStatus.UNKNOWN, MatchStatus.UNKNOWN));
        AtomicInteger recoveries = new AtomicInteger();

        MatchStatus status = InitializeRoutine.inspectWithOneRecovery(reads::poll, () -> {
            recoveries.incrementAndGet();
            return true;
        });

        assertEquals(MatchStatus.UNKNOWN, status);
        assertEquals(1, recoveries.get(), "Only one recovery per identity check");
    }

    @Test
    void failedHomeRecoveryDoesNotReadAgain() {
        AtomicInteger reads = new AtomicInteger();

        MatchStatus status = InitializeRoutine.inspectWithOneRecovery(() -> {
            reads.incrementAndGet();
            return MatchStatus.UNKNOWN;
        }, () -> false);

        assertEquals(MatchStatus.UNKNOWN, status);
        assertEquals(1, reads.get());
    }

    @Test
    void verifiedMatchOrMismatchIsNeverRetried() {
        AtomicInteger recoveries = new AtomicInteger();

        assertEquals(MatchStatus.MATCH, InitializeRoutine.inspectWithOneRecovery(
                () -> MatchStatus.MATCH, () -> recoveries.incrementAndGet() > 0));
        assertEquals(MatchStatus.MISMATCH, InitializeRoutine.inspectWithOneRecovery(
                () -> MatchStatus.MISMATCH, () -> recoveries.incrementAndGet() > 0));
        assertEquals(0, recoveries.get());
    }
}
