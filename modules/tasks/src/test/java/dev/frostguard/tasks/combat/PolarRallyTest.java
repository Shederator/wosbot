package dev.frostguard.tasks.combat;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.Test;

import dev.frostguard.api.domain.MarchActivityType;
import dev.frostguard.api.domain.MarchCountdownKind;
import dev.frostguard.api.domain.MarchMovementPhase;
import dev.frostguard.api.domain.MarchSlotAvailability;
import dev.frostguard.api.domain.MarchSlotState;
import dev.frostguard.api.domain.MarchSlotStatus;

/** Timings follow the live rallies of 30 December 2026: 3 min set time, departure after about 75 s. */
class PolarRallyTest {

    private static final LocalDateTime LAUNCH = LocalDateTime.of(2026, 12, 30, 5, 56, 4);
    private static final PolarRally FIRST = PolarRally.launched(1, LAUNCH, seconds(180), seconds(20), false);
    private static final PolarRally SECOND =
            PolarRally.launched(2, LAUNCH.plusSeconds(12), seconds(180), seconds(52), false);

    @Test
    void firstLookExpectsARallyThatFillsEarly() {
        assertEquals(LAUNCH.plusSeconds(75 + 40 + 5), FIRST.nextLook());
        assertEquals(LAUNCH.plusSeconds(75 + 20 + 5),
                PolarRally.launched(1, LAUNCH, seconds(180), seconds(20), true).nextLook());
        assertEquals(LAUNCH.plusSeconds(60 + 40 + 5),
                PolarRally.launched(1, LAUNCH, seconds(60), seconds(20), false).nextLook());
    }

    @Test
    void unreadableTravelTimeHoldsTheMarchForTenMinutes() {
        PolarRally rally = PolarRally.launched(1, LAUNCH, seconds(180), null, false);

        assertEquals(LAUNCH.plusMinutes(10), rally.nextLook());
        assertEquals(LAUNCH.plusMinutes(10), rally.latestRelease());
    }

    @Test
    void emptyQueueMeansTheRallyIsHomeEarly() {
        assertEquals(List.of(), PolarRally.stillOut(List.of(FIRST), queue(), LAUNCH.plusSeconds(130)));
    }

    @Test
    void rowThatMovedUpStillBelongsToTheSecondRally() {
        LocalDateTime now = LAUNCH.plusSeconds(118);

        List<PolarRally> out = PolarRally.stillOut(List.of(FIRST, SECOND), queue(attack(24)), now);

        assertEquals(List.of(2), marchNumbers(out));
        assertEquals(now.plusSeconds(24 + 52 + 5), out.get(0).nextLook());
    }

    @Test
    void returningMarchIsLookedForWhenItArrives() {
        LocalDateTime now = LAUNCH.plusSeconds(100);

        List<PolarRally> out = PolarRally.stillOut(List.of(SECOND), queue(returning(49)), now);

        assertEquals(now.plusSeconds(49 + 5), out.get(0).nextLook());
    }

    @Test
    void waitingRallyIsRecognizedByItsOwnStartTime() {
        LocalDateTime now = LAUNCH.plusSeconds(130);

        assertEquals(List.of(1), marchNumbers(PolarRally.stillOut(List.of(FIRST), queue(rally(50)), now)));
        assertEquals(List.of(), PolarRally.stillOut(List.of(FIRST), queue(rally(170)), now),
                "a rally that starts two minutes later was joined, not launched here");
    }

    @Test
    void gatheringStationedAndDistantMarchesAreNotTakenForTheRally() {
        LocalDateTime now = LAUNCH.plusSeconds(130);
        List<MarchSlotState> others = queue(
                new MarchSlotState(1, MarchSlotStatus.GATHERING, seconds(15)),
                MarchSlotState.of(2, MarchSlotStatus.STATIONED), returning(300));

        assertEquals(List.of(), PolarRally.stillOut(List.of(FIRST), others, now));
    }

    /** Read live at 10:03:05 UTC: the kind of these countdowns was unreadable, the times were right. */
    @Test
    void countdownOfUnknownKindBelongsToARallyThatTravelsThatLong() {
        LocalDateTime launch = LocalDateTime.of(2026, 12, 30, 4, 59, 24);
        List<PolarRally> rallies = List.of(
                PolarRally.launched(1, launch, seconds(180), seconds(26), true),
                PolarRally.launched(2, launch.plusSeconds(8), seconds(180), seconds(80), true),
                PolarRally.launched(3, launch.plusSeconds(15), seconds(180), seconds(81), true));

        List<PolarRally> out = PolarRally.stillOut(
                rallies, queue(busyFor(44), busyFor(55)), launch.plusSeconds(221));

        assertEquals(List.of(2, 3), marchNumbers(out));
    }

    @Test
    void countdownOfUnknownKindMayBeTheStartOfTheRally() {
        assertEquals(List.of(1),
                marchNumbers(PolarRally.stillOut(List.of(FIRST), queue(busyFor(80)), LAUNCH.plusSeconds(100))));
    }

    @Test
    void unreadableQueueKeepsTheRallyOut() {
        LocalDateTime now = LAUNCH.plusSeconds(140);
        MarchSlotState unknown = new MarchSlotState(1, MarchSlotStatus.BUSY_UNKNOWN, MarchSlotAvailability.UNKNOWN,
                MarchActivityType.UNKNOWN, MarchMovementPhase.UNKNOWN, null, null, MarchCountdownKind.NONE, null);

        for (List<MarchSlotState> unreadable : List.of(List.<MarchSlotState>of(), List.of(unknown))) {
            List<PolarRally> out = PolarRally.stillOut(List.of(FIRST), unreadable, now);
            assertEquals(List.of(1), marchNumbers(out));
            assertEquals(FIRST.latestRelease(), out.get(0).nextLook());
        }
    }

    @Test
    void justLaunchedRallyIsKeptBeforeItsRowAppears() {
        assertEquals(List.of(FIRST), PolarRally.stillOut(List.of(FIRST), queue(), LAUNCH.plusSeconds(3)));
    }

    @Test
    void looksNeverPassTheLatestReleaseOrComeSoonerThanThirtySeconds() {
        LocalDateTime now = LAUNCH.plusSeconds(135);

        assertEquals(now.plusSeconds(30),
                PolarRally.stillOut(List.of(FIRST), queue(returning(3)), now).get(0).nextLook());
        assertEquals(FIRST.latestRelease(),
                PolarRally.stillOut(List.of(FIRST), queue(busyWithoutCountdown()), now).get(0).nextLook());
    }

    private static List<Integer> marchNumbers(List<PolarRally> rallies) {
        return rallies.stream().map(PolarRally::marchNumber).toList();
    }

    private static List<MarchSlotState> queue(MarchSlotState... busy) {
        List<MarchSlotState> rows = new java.util.ArrayList<>(List.of(busy));
        while (rows.size() < 6) {
            rows.add(MarchSlotState.of(rows.size() + 1, MarchSlotStatus.IDLE));
        }
        return rows;
    }

    private static MarchSlotState rally(long seconds) {
        return busy(MarchActivityType.RALLY, MarchMovementPhase.PREPARING, seconds, MarchCountdownKind.RALLY_START);
    }

    private static MarchSlotState attack(long seconds) {
        return busy(MarchActivityType.ATTACK, MarchMovementPhase.OUTBOUND, seconds, MarchCountdownKind.ARRIVAL);
    }

    private static MarchSlotState returning(long seconds) {
        return busy(MarchActivityType.UNKNOWN, MarchMovementPhase.RETURNING, seconds, MarchCountdownKind.RETURN);
    }

    private static MarchSlotState busyFor(long seconds) {
        return busy(MarchActivityType.UNKNOWN, MarchMovementPhase.UNKNOWN, seconds, MarchCountdownKind.UNKNOWN);
    }

    private static MarchSlotState busyWithoutCountdown() {
        return new MarchSlotState(1, MarchSlotStatus.BUSY_UNKNOWN, MarchSlotAvailability.OCCUPIED,
                MarchActivityType.UNKNOWN, MarchMovementPhase.UNKNOWN, null, null, MarchCountdownKind.NONE, null);
    }

    private static MarchSlotState busy(MarchActivityType activity, MarchMovementPhase phase, long seconds,
                                       MarchCountdownKind kind) {
        return new MarchSlotState(1, MarchSlotStatus.BUSY_UNKNOWN, MarchSlotAvailability.OCCUPIED,
                activity, phase, null, seconds(seconds), kind, null);
    }

    private static Duration seconds(long seconds) {
        return Duration.ofSeconds(seconds);
    }
}
