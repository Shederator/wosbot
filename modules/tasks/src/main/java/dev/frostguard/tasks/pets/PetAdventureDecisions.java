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
    /** Longer than any adventure; a larger read is treated as an OCR error. */
    static final Duration MAX_ADVENTURE_REMAINING = Duration.ofHours(12);

    /** "Remaining attempts today: N" banner at the top of the map. */
    static final AreaData ATTEMPTS_BANNER_AREA = new AreaData(new PointData(150, 112), new PointData(570, 155));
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
     * Next visit after the earliest running adventure finishes, or the fallback when no
     * countdown was read.
     */
    static LocalDateTime nextCompletionCheck(LocalDateTime now, List<Duration> remaining, Duration fallback) {
        Duration earliest = null;
        if (remaining != null) {
            for (Duration candidate : remaining) {
                if (candidate == null || candidate.isNegative() || candidate.compareTo(MAX_ADVENTURE_REMAINING) > 0) {
                    continue;
                }
                if (earliest == null || candidate.compareTo(earliest) < 0) {
                    earliest = candidate;
                }
            }
        }
        if (earliest == null) {
            return fallback == null ? null : now.plus(fallback);
        }
        Duration wait = earliest.plus(COMPLETION_MARGIN);
        return now.plus(wait.compareTo(MIN_COMPLETION_RECHECK) < 0 ? MIN_COMPLETION_RECHECK : wait);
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
     * With no attempts left, return only to claim: just after the earliest running
     * adventure, or at the game reset when that is sooner or nothing is running.
     */
    static LocalDateTime nextVisitWithoutAttempts(LocalDateTime now, List<Duration> remaining,
            LocalDateTime gameReset) {
        LocalDateTime completion = nextCompletionCheck(now, remaining, null);
        return completion == null || completion.isAfter(gameReset) ? gameReset : completion;
    }
}
