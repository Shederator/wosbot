package dev.frostguard.tasks.pets;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.regex.Pattern;

import dev.frostguard.api.domain.AreaData;
import dev.frostguard.api.domain.ImageSearchResultData;
import dev.frostguard.api.domain.PointData;

/**
 * Pure decisions for Pet Adventure map pins and the start overlay.
 *
 * <p>An idle pin is a coloured chest without a countdown. An occupied pin
 * still matches the red/purple/blue rim crops, but it has a dark timer
 * pill under the marker. After Start, the accepted screen is the overlay
 * whose subtitle is {@code In Adventure}.</p>
 */
final class PetAdventureDecisions {

    static final double TEMPLATE_THRESHOLD = 90.0;

    /** Orange clock on the occupied-pin pill; second pin can sit a bit below 90. */
    static final double TIMER_THRESHOLD = 80.0;

    /** Horizontal slack from the chest centre to its countdown pill. */
    static final int TIMER_MAX_DX = 90;

    /** Countdown sits under the pin, not on the chest art. */
    static final int TIMER_MIN_DY = 40;

    static final int TIMER_MAX_DY = 200;

    /** White "HH:MM:SS" text to the right of the pill clock, relative to the clock's hit centre. */
    static final int PILL_TEXT_MIN_DX = 12;
    static final int PILL_TEXT_MAX_DX = 130;
    static final int PILL_TEXT_HALF_HEIGHT = 16;

    /** Arrive just after the earliest adventure finishes so its chest is claimable. */
    static final Duration COMPLETION_MARGIN = Duration.ofSeconds(30);
    static final Duration MIN_COMPLETION_RECHECK = Duration.ofMinutes(1);
    /** Longer than any adventure; a larger read is an OCR error and counts as unreadable. */
    static final Duration MAX_ADVENTURE_REMAINING = Duration.ofHours(12);

    /** "Remaining attempts today: N" banner at the top of the map. */
    static final AreaData ATTEMPTS_BANNER_AREA = new AreaData(new PointData(150, 112), new PointData(570, 155));
    private static final Pattern PIN_CLOCK = Pattern.compile("(\\d{2}):([0-5]\\d):([0-5]\\d)");
    private static final Pattern ATTEMPTS_BANNER = Pattern.compile("today\\s*:?\\s*(\\d{1,2})\\s*$");

    private PetAdventureDecisions() {
    }

    static boolean inAdventureOverlay(ImageSearchResultData overlay) {
        return overlay != null && overlay.isFound();
    }

    static boolean occupiedByTimer(PointData chest, List<ImageSearchResultData> timers) {
        if (chest == null || timers == null) {
            return false;
        }
        for (ImageSearchResultData timer : timers) {
            if (timer == null || !timer.isFound()) {
                continue;
            }
            int dx = Math.abs(timer.getHitX() - chest.getX());
            int dy = timer.getHitY() - chest.getY();
            if (dx <= TIMER_MAX_DX && dy >= TIMER_MIN_DY && dy <= TIMER_MAX_DY) {
                return true;
            }
        }
        return false;
    }

    static AreaData pillTextArea(ImageSearchResultData timer) {
        return new AreaData(
                new PointData(timer.getHitX() + PILL_TEXT_MIN_DX, timer.getHitY() - PILL_TEXT_HALF_HEIGHT),
                new PointData(Math.min(719, timer.getHitX() + PILL_TEXT_MAX_DX),
                        timer.getHitY() + PILL_TEXT_HALF_HEIGHT));
    }

    /**
     * Remaining time from a running pin's pill, or null unless it is a whole {@code HH:MM:SS}
     * clock within the adventure limit. Live pins keep that format below one hour, so a shorter
     * text is a partial read, not a short countdown.
     */
    static Duration pinCountdown(String text) {
        var match = text == null ? null : PIN_CLOCK.matcher(text.trim());
        if (match == null || !match.matches()) {
            return null;
        }
        Duration remaining = Duration.ofHours(Integer.parseInt(match.group(1)))
                .plusMinutes(Integer.parseInt(match.group(2)))
                .plusSeconds(Integer.parseInt(match.group(3)));
        return remaining.compareTo(MAX_ADVENTURE_REMAINING) > 0 ? null : remaining;
    }

    /**
     * Next visit after the earliest running adventure finishes. An unreadable running pin may
     * finish before the readable ones, so it bounds the wait by the fallback.
     */
    static NextVisit nextCompletionCheck(LocalDateTime now, RunningAdventures running, Duration fallback) {
        LocalDateTime fallbackAt = now.plus(fallback);
        String fallbackName = fallback.toHours() + "-hour fallback";
        if (running.total() == 0) {
            return new NextVisit(fallbackAt, "no running adventure found; " + fallbackName);
        }
        String unreadable = running.unreadable() + " of " + running.total() + " running countdowns unreadable";
        Duration earliest = running.remaining().stream().min(Duration::compareTo).orElse(null);
        if (earliest == null) {
            return new NextVisit(fallbackAt, unreadable + "; " + fallbackName);
        }
        Duration wait = earliest.plus(COMPLETION_MARGIN);
        LocalDateTime completion = now.plus(
                wait.compareTo(MIN_COMPLETION_RECHECK) < 0 ? MIN_COMPLETION_RECHECK : wait);
        if (running.unreadable() > 0 && completion.isAfter(fallbackAt)) {
            return new NextVisit(fallbackAt, unreadable + "; " + fallbackName);
        }
        return new NextVisit(completion, "earliest running countdown " + clock(earliest)
                + (running.unreadable() > 0 ? "; " + unreadable : ""));
    }

    private static String clock(Duration value) {
        return String.format("%02d:%02d:%02d", value.toHours(), value.toMinutesPart(), value.toSecondsPart());
    }

    /** Remaining attempts from the map banner, or null unless the count follows "today". */
    static Integer remainingAttempts(String bannerText) {
        if (bannerText == null) {
            return null;
        }
        var match = ATTEMPTS_BANNER.matcher(bannerText.trim());
        return match.find() ? Integer.valueOf(match.group(1)) : null;
    }

    /**
     * With no attempts left, return only to claim: at the completion check while anything is
     * running, or at the game reset when that is sooner or nothing is running.
     */
    static NextVisit nextVisitWithoutAttempts(LocalDateTime now, RunningAdventures running,
            Duration fallback, LocalDateTime gameReset) {
        if (running.total() == 0) {
            return new NextVisit(gameReset, "no running adventure found; game reset");
        }
        NextVisit completion = nextCompletionCheck(now, running, fallback);
        return completion.at().isAfter(gameReset)
                ? new NextVisit(gameReset, "game reset, sooner than the completion check")
                : completion;
    }

    /** Countdowns read from the running pins, and how many running pins could not be read. */
    record RunningAdventures(List<Duration> remaining, int unreadable) {
        int total() {
            return remaining.size() + unreadable;
        }

        /** Counts pins seen running earlier in the visit but missing from this read as unreadable. */
        RunningAdventures withAtLeast(int seenRunning) {
            return new RunningAdventures(remaining, Math.max(unreadable, seenRunning - remaining.size()));
        }
    }

    /** A chosen visit time with the reason it was chosen. */
    record NextVisit(LocalDateTime at, String basis) {
    }
}
