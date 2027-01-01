package dev.frostguard.tasks.combat;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import dev.frostguard.api.domain.MarchActivityType;
import dev.frostguard.api.domain.MarchCountdownKind;
import dev.frostguard.api.domain.MarchMovementPhase;
import dev.frostguard.api.domain.MarchSlotAvailability;
import dev.frostguard.api.domain.MarchSlotState;

/**
 * A confirmed Polar Terror rally that may still hold a march.
 *
 * <p>The game moves March Queue rows up when an earlier march comes home, so a rally is recognized by
 * its timing and never by its row. A row that could be ours counts as ours.
 *
 * @param marchNumber which configured march (and flag) this rally uses
 * @param travel one-way travel time, or null when it could not be read
 * @param isOneTroop the only troop usually falls in the fight, which frees the march without a way back
 * @param nextLook when the March Queue is worth reading for this rally
 */
record PolarRally(int marchNumber, LocalDateTime launchedAt, Duration setTime, Duration travel,
                  boolean isOneTroop, LocalDateTime nextLook) {

    private static final Duration UNKNOWN_TRAVEL_HOLD = Duration.ofMinutes(10);
    // Six of six timed 3-minute rallies were full and left 75 to 80 s after Deploy.
    private static final Duration FILLS_UP_WITHIN = Duration.ofSeconds(75);
    private static final Duration MARGIN = Duration.ofSeconds(5);
    // The launch is recorded a few seconds after Deploy, once World is confirmed.
    private static final Duration LAUNCH_TOLERANCE = Duration.ofSeconds(10);
    // Live marches took exactly the travel time shown next to Deploy.
    private static final Duration TRAVEL_TOLERANCE = Duration.ofSeconds(3);
    private static final Duration ROW_APPEARS_WITHIN = Duration.ofSeconds(30);
    private static final Duration MIN_LOOK_PAUSE = Duration.ofSeconds(30);

    static PolarRally launched(int marchNumber, LocalDateTime launchedAt, Duration setTime, Duration travel,
                               boolean isOneTroop) {
        PolarRally rally = new PolarRally(marchNumber, launchedAt, setTime, travel, isOneTroop, null);
        // A full rally leaves at once, whatever its set time.
        Duration untilDeparture = setTime.compareTo(FILLS_UP_WITHIN) < 0 ? setTime : FILLS_UP_WITHIN;
        return rally.lookingAt(travel == null
                ? rally.latestRelease()
                : launchedAt.plus(untilDeparture).plus(rally.travelUntilFree()).plus(MARGIN));
    }

    /** The march is free by then even if the rally waited its full set time and came back. */
    LocalDateTime latestRelease() {
        return travel == null
                ? launchedAt.plus(UNKNOWN_TRAVEL_HOLD)
                : launchedAt.plus(setTime).plus(travel).plus(travel).plus(MARGIN);
    }

    /** The rallies that still hold a march according to this queue reading, with their next look. */
    static List<PolarRally> stillOut(List<PolarRally> rallies, List<MarchSlotState> queue, LocalDateTime now) {
        if (queue.isEmpty() || queue.stream().anyMatch(row -> row.availability() == MarchSlotAvailability.UNKNOWN)) {
            return rallies.stream()
                    .map(rally -> rally.nextLook.isAfter(now) ? rally : rally.lookingAt(rally.latestRelease()))
                    .toList();
        }

        List<MarchSlotState> unclaimed = new ArrayList<>(queue);
        // Only a waiting rally names its launch, so those rows are handed out first.
        unclaimed.sort(Comparator.comparing(row -> row.countdownKind() != MarchCountdownKind.RALLY_START));
        List<PolarRally> open = new ArrayList<>(rallies);
        open.sort(Comparator.comparing(PolarRally::shortestTravelFirst));

        List<PolarRally> out = new ArrayList<>();
        for (MarchSlotState row : unclaimed) {
            open.stream().filter(rally -> rally.couldBe(row, now)).findFirst().ifPresent(rally -> {
                open.remove(rally);
                out.add(rally.lookingAt(rally.nextLookFor(row, now)));
            });
        }
        open.stream().filter(rally -> rally.launchedAt.plus(ROW_APPEARS_WITHIN).isAfter(now)).forEach(out::add);
        out.sort(Comparator.comparing(PolarRally::marchNumber));
        return out;
    }

    private boolean couldBe(MarchSlotState row, LocalDateTime now) {
        if (row.availability() != MarchSlotAvailability.OCCUPIED
                || row.movementPhase() == MarchMovementPhase.STATIONED
                || row.activityType() == MarchActivityType.GATHER) {
            return false;
        }
        if (row.countdown() == null || travel == null) {
            return true;
        }
        boolean startsLikeOurs = Duration.between(now, launchedAt.plus(setTime)).minus(row.countdown()).abs()
                .compareTo(LAUNCH_TOLERANCE) <= 0;
        boolean travelsLikeOurs = row.countdown().compareTo(travel.plus(TRAVEL_TOLERANCE)) <= 0;
        return switch (row.countdownKind()) {
            case RALLY_START -> startsLikeOurs;
            case ARRIVAL, RETURN -> travelsLikeOurs;
            default -> startsLikeOurs || travelsLikeOurs;
        };
    }

    private LocalDateTime nextLookFor(MarchSlotState row, LocalDateTime now) {
        LocalDateTime look = latestRelease();
        if (row.countdown() != null && travel != null) {
            look = switch (row.countdownKind()) {
                case RALLY_START -> now.plus(row.countdown().dividedBy(2)).plus(travelUntilFree()).plus(MARGIN);
                case ARRIVAL -> now.plus(row.countdown()).plus(isOneTroop ? Duration.ZERO : travel).plus(MARGIN);
                case RETURN -> now.plus(row.countdown()).plus(MARGIN);
                default -> look;
            };
        }
        LocalDateTime latest = latestRelease();
        LocalDateTime earliest = now.plus(MIN_LOOK_PAUSE);
        look = look.isAfter(latest) ? latest : look;
        return look.isBefore(earliest) ? earliest : look;
    }

    private Duration travelUntilFree() {
        return isOneTroop ? travel : travel.multipliedBy(2);
    }

    private Duration shortestTravelFirst() {
        return travel == null ? UNKNOWN_TRAVEL_HOLD : travel;
    }

    private PolarRally lookingAt(LocalDateTime look) {
        return new PolarRally(marchNumber, launchedAt, setTime, travel, isOneTroop, look);
    }
}
