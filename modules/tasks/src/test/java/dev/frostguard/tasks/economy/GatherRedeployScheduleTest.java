package dev.frostguard.tasks.economy;

import static org.junit.jupiter.api.Assertions.assertFalse;

import java.io.IOException;
import java.nio.file.Files;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import dev.frostguard.api.configs.TpDailyTaskEnum;
import dev.frostguard.api.domain.AccountDescriptor;
import dev.frostguard.api.domain.MarchActivityType;
import dev.frostguard.api.domain.MarchCountdownKind;
import dev.frostguard.api.domain.MarchMovementPhase;
import dev.frostguard.api.domain.MarchSlotAvailability;
import dev.frostguard.api.domain.MarchSlotState;
import dev.frostguard.api.domain.MarchSlotStatus;
import dev.frostguard.api.runtime.WorkspacePaths;
import dev.frostguard.engine.helper.MarchHelper;

/** Drives the routine's own queue read and finalization, and checks the time it schedules. */
class GatherRedeployScheduleTest {

    @BeforeAll
    static void createTestWorkspace() throws IOException {
        Files.createDirectories(WorkspacePaths.current().root());
    }

    @Test
    void waitsForTheStartOfRunMarchWhenTheEndOfRunReadFails() {
        TestRoutine routine = new TestRoutine(List.of(gathering(Duration.ofHours(2))), List.of());

        // Two hours of work, five minutes for the walk home, two minutes of margin.
        routine.finishRun(0, true).assertScheduledIn(Duration.ofMinutes(127));
    }

    @Test
    void boundsTheWaitWhenThisRunDeployedAMarch() {
        TestRoutine routine = new TestRoutine(List.of(gathering(Duration.ofHours(2))), List.of());

        routine.finishRun(1, true).assertScheduledIn(Duration.ofMinutes(15));
    }

    @Test
    void takesAnEarlierNonGatherReturnOverALaterGatherTimer() {
        TestRoutine routine = new TestRoutine(
                List.of(gathering(Duration.ofHours(2)), returningFromRally(Duration.ofMinutes(5))), List.of());

        routine.finishRun(0, true).assertScheduledIn(Duration.ofMinutes(7));
    }

    @Test
    void ignoresIdleSlotsAndFallsBackToTheUnknownRetry() {
        TestRoutine routine = new TestRoutine(List.of(MarchSlotState.of(1, MarchSlotStatus.IDLE)), List.of());

        routine.finishRun(0, true).assertScheduledIn(Duration.ofMinutes(15));
    }

    @Test
    void retriesInFiveMinutesWhenNoTimeIsKnownAndTroopsAreNotExhausted() {
        TestRoutine routine = new TestRoutine(List.of(), List.of());

        routine.finishRun(0, false).assertScheduledIn(Duration.ofMinutes(5));
    }

    @Test
    void doesNotRerunImmediatelyWhenTheStartOfRunTimerHasElapsed() {
        TestRoutine routine = new TestRoutine(List.of(), List.of());
        GatherRoutine.GatherMarchSnapshot elapsed = new GatherRoutine.GatherMarchSnapshot(
                List.of(), List.of(), 1, 0, null, null, LocalDateTime.now().minusMinutes(10));

        routine.finalizeAt(elapsed, 0, true).assertScheduledIn(Duration.ofMinutes(5));
    }

    @Test
    void prefersTheFreshEndOfRunRead() {
        TestRoutine routine = new TestRoutine(
                List.of(gathering(Duration.ofHours(2))), List.of(returning(Duration.ofMinutes(40))));

        routine.finishRun(1, true).assertScheduledIn(Duration.ofMinutes(42));
    }

    private static MarchSlotState gathering(Duration remaining) {
        return new MarchSlotState(1, MarchSlotStatus.GATHERING, remaining);
    }

    private static MarchSlotState returning(Duration remaining) {
        return new MarchSlotState(2, MarchSlotStatus.RETURNING, remaining);
    }

    private static MarchSlotState returningFromRally(Duration remaining) {
        return new MarchSlotState(2, MarchSlotStatus.RETURNING, MarchSlotAvailability.OCCUPIED,
                MarchActivityType.RALLY, MarchMovementPhase.RETURNING, null, remaining,
                MarchCountdownKind.RETURN, null);
    }

    private static final class TestRoutine extends GatherRoutine {

        private final Deque<List<MarchSlotState>> reads = new ArrayDeque<>();
        private LocalDateTime before;
        private LocalDateTime after;

        private TestRoutine(List<MarchSlotState> startOfRun, List<MarchSlotState> endOfRun) {
            super(new AccountDescriptor(1L, "test", "1", true, 1L, 30L), TpDailyTaskEnum.GATHER_RESOURCES);
            reads.add(startOfRun);
            reads.add(endOfRun);
            marchHelper = new MarchHelper(null, "1", null, getProfile()) {
                @Override
                public List<MarchSlotState> readMarchQueueSinglePass() {
                    return reads.remove();
                }
            };
        }

        private TestRoutine finishRun(int deployed, boolean noTroops) {
            return finalizeAt(readGatherMarchSnapshot(), deployed, noTroops);
        }

        private TestRoutine finalizeAt(GatherRoutine.GatherMarchSnapshot startOfRun, int deployed, boolean noTroops) {
            before = LocalDateTime.now();
            finalizeReschedule(new GatherRoutine.GatherFillResult(deployed, 0, 0, 0, noTroops, 0), startOfRun);
            after = LocalDateTime.now();
            return this;
        }

        private void assertScheduledIn(Duration expected) {
            // The queue is read just before finalization, so allow a few seconds either way.
            LocalDateTime earliest = before.plus(expected).minusSeconds(5);
            LocalDateTime latest = after.plus(expected).plusSeconds(5);
            assertFalse(getScheduled().isBefore(earliest) || getScheduled().isAfter(latest),
                    () -> "scheduled " + getScheduled() + ", expected about " + expected + " from " + before);
        }
    }
}
