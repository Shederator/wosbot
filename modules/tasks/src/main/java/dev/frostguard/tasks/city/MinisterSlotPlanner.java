package dev.frostguard.tasks.city;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads and chooses Minister of Education appointment slots.
 *
 * <p>The appointment screen lists fixed 30-minute UTC windows such as {@code 13:30-14:00}. Rows carry no date;
 * the list starts at the current window and continues past midnight under a new date header. The Quick Apply
 * popup and the reservation summary repeat the same range, the popup with a {@code yyyy/MM/dd} date.</p>
 */
final class MinisterSlotPlanner {

    static final Duration SLOT_LENGTH = Duration.ofMinutes(30);

    // The buff only speeds up training started while appointed, so a slot is still worth taking when the queues free
    // up shortly after it begins.
    static final Duration READY_GRACE = Duration.ofMinutes(10);

    // Free queues sit idle until the slot starts. +75% speed saves at least a fifth of a batch even on accounts
    // with +200% existing speed, which is hours on a full batch, so an hour of waiting is always repaid.
    static final Duration MAX_IDLE_WAIT = Duration.ofHours(1);

    private static final Pattern RANGE = Pattern.compile(
            "(\\d{1,2})\\s*[:.]?\\s*(\\d{2})\\s*[-~]+\\s*(\\d{1,2})\\s*[:.]?\\s*(\\d{2})");

    private static final Pattern DATE = Pattern.compile("(\\d{4})\\s*/\\s*(\\d{1,2})\\s*/\\s*(\\d{1,2})");

    private static final Pattern DATED_RANGE = Pattern.compile(DATE.pattern() + "\\s*" + RANGE.pattern());

    private MinisterSlotPlanner() {
    }

    record Slot(Instant start, boolean free) {
        Instant end() {
            return start.plus(SLOT_LENGTH);
        }
    }

    /**
     * Returns the start of a slot range read by OCR. Rejects ranges that are not one aligned 30-minute window,
     * which also rejects most misreads such as a dropped digit.
     */
    static Optional<LocalTime> parseStart(String text) {
        if (text == null) {
            return Optional.empty();
        }
        Matcher matcher = RANGE.matcher(text);
        while (matcher.find()) {
            Optional<LocalTime> start = alignedWindowStart(matcher, 1);
            if (start.isPresent()) {
                return start;
            }
        }
        return Optional.empty();
    }

    /**
     * Resolves a slot start to an instant. A dated range is taken as written; an undated row is the next
     * occurrence of that UTC time that has not already ended.
     */
    static Optional<Instant> resolve(String text, Instant now) {
        if (text == null) {
            return Optional.empty();
        }
        Matcher dated = DATED_RANGE.matcher(text);
        if (dated.find()) {
            Optional<LocalTime> start = alignedWindowStart(dated, 4);
            if (start.isPresent()) {
                try {
                    LocalDate date = LocalDate.of(
                            Integer.parseInt(dated.group(1)),
                            Integer.parseInt(dated.group(2)),
                            Integer.parseInt(dated.group(3)));
                    return Optional.of(date.atTime(start.get()).toInstant(ZoneOffset.UTC));
                } catch (java.time.DateTimeException ignored) {
                    // Fall back to the undated reading below.
                }
            }
        }
        return parseStart(text).map(start -> nextOccurrence(start, now));
    }

    static Instant nextOccurrence(LocalTime start, Instant now) {
        LocalDate today = now.atOffset(ZoneOffset.UTC).toLocalDate();
        Instant candidate = today.atTime(start).toInstant(ZoneOffset.UTC);
        if (!candidate.plus(SLOT_LENGTH).isAfter(now)) {
            candidate = candidate.plus(Duration.ofDays(1));
        }
        return candidate;
    }

    /**
     * True when the queues are free to use the slot and would not sit idle longer than {@link #MAX_IDLE_WAIT}
     * waiting for it.
     */
    static boolean fits(Instant slotStart, Instant readyAt) {
        return !slotStart.plus(READY_GRACE).isBefore(readyAt)
                && !slotStart.isAfter(readyAt.plus(MAX_IDLE_WAIT));
    }

    /** The earliest free slot that the queues can use without waiting too long. */
    static Optional<Slot> choose(List<Slot> slots, Instant readyAt) {
        return slots.stream()
                .filter(Slot::free)
                .filter(slot -> fits(slot.start(), readyAt))
                .min(Comparator.comparing(Slot::start));
    }

    /** OCR of the occupant column reads "None" for a slot nobody holds; an avatar yields no letters. */
    static boolean isFreeOccupant(String text) {
        if (text == null) {
            return false;
        }
        String letters = text.toLowerCase().replaceAll("[^a-z]", "");
        return letters.contains("none");
    }

    /** True when the Quick Apply popup shows device-local times instead of UTC. */
    static boolean showsLocalTime(String text) {
        return text != null && text.toLowerCase().contains("local");
    }

    private static Optional<LocalTime> alignedWindowStart(Matcher matcher, int firstGroup) {
        int startHour = Integer.parseInt(matcher.group(firstGroup));
        int startMinute = Integer.parseInt(matcher.group(firstGroup + 1));
        int endHour = Integer.parseInt(matcher.group(firstGroup + 2));
        int endMinute = Integer.parseInt(matcher.group(firstGroup + 3));
        if (startHour > 23 || endHour > 23 || (startMinute != 0 && startMinute != 30)
                || (endMinute != 0 && endMinute != 30)) {
            return Optional.empty();
        }
        LocalTime start = LocalTime.of(startHour, startMinute);
        if (!start.plus(SLOT_LENGTH).equals(LocalTime.of(endHour, endMinute))) {
            return Optional.empty();
        }
        return Optional.of(start);
    }
}
