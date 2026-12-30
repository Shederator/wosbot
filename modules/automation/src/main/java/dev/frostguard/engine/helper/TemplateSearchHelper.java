package dev.frostguard.engine.helper;

import dev.frostguard.api.configs.TemplatesEnum;
import dev.frostguard.api.configs.TpMessageSeverityEnum;
import dev.frostguard.api.domain.AreaData;
import dev.frostguard.api.domain.ImageSearchResultData;
import dev.frostguard.api.domain.PointData;
import dev.frostguard.api.domain.AccountDescriptor;
import dev.frostguard.api.domain.RawImageData;
import dev.frostguard.engine.emulator.EmulatorController;
import dev.frostguard.engine.service.LoggingService;
import dev.frostguard.vision.convert.ImageConverter;
import dev.frostguard.vision.logging.ProfileContextLogger;

import java.awt.image.BufferedImage;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.function.BiPredicate;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * Retry-aware template matcher that delegates to the emulator's
 * image-search subsystem.  Supports colour and grayscale matching,
 * single and multi-result modes, and optional preemption hooks.
 */
public class TemplateSearchHelper {

    private static final String TAG = "TemplateSearchHelper";

    /** Time between the starts of two settle checks; a slow capture already covers most of it. */
    private static final long SETTLE_CHECK_INTERVAL_MS = 250;
    /** A moving control travels further than the tolerance in this time; a still one is confirmed sooner. */
    private static final long CONFIRM_CHECK_INTERVAL_MS = 120;
    private static final long MIN_SETTLE_CHECK_PAUSE_MS = 50;
    private static final int SETTLE_TOLERANCE_PX = 3;
    private static final int MAX_LATE_SETTLE_FRAMES = 2;

    private final EmulatorController emu;
    private final String device;
    private final ProfileContextLogger log;
    private final String accountName;
    private final AccountDescriptor profile;
    private final LoggingService logs;
    private int missCount;

    private Runnable preemptionHook = () -> {};

    public TemplateSearchHelper(EmulatorController emuManager, String emulatorNumber,
                                AccountDescriptor profile) {
        this.emu         = emuManager;
        this.device      = emulatorNumber;
        this.log         = new ProfileContextLogger(TemplateSearchHelper.class, profile);
        this.accountName = profile.getName();
        this.profile     = profile;
        this.logs        = LoggingService.obtain();
    }

    public int getFailedSearches() { return missCount; }

    public void setPreemptionCheck(Runnable check) {
        this.preemptionHook = Objects.requireNonNull(check, "preemptionCheck");
    }

    // ── single-match (colour) ────────────────────────────────────────

    public ImageSearchResultData locatePattern(TemplatesEnum tpl, SearchConfig cfg) {
        return retrySearch(tpl, cfg, false, false);
    }

    // ── single-match (greyscale) ─────────────────────────────────────

    public ImageSearchResultData locatePatternMono(TemplatesEnum tpl, SearchConfig cfg) {
        return retrySearch(tpl, cfg, true, false);
    }

    public ImageSearchResultData locatePatternMultiScale(TemplatesEnum tpl, SearchConfig cfg) {
        return retrySearch(tpl, cfg, false, true);
    }

    // ── multi-match (colour) ─────────────────────────────────────────

    public List<ImageSearchResultData> locateAllPatterns(TemplatesEnum tpl, SearchConfig cfg) {
        return retryMultiSearch(tpl, cfg, false);
    }

    // ── multi-match (greyscale) ──────────────────────────────────────

    public List<ImageSearchResultData> locateAllPatternsMono(TemplatesEnum tpl, SearchConfig cfg) {
        return retryMultiSearch(tpl, cfg, true);
    }

    // ── retry loops ──────────────────────────────────────────────────

    private ImageSearchResultData retrySearch(TemplatesEnum tpl, SearchConfig cfg,
                                              boolean mono, boolean multiScale) {
        ImageSearchResultData last = null;
        for (int a = 1; a <= cfg.getMaxAttempts(); a++) {
            preemptionHook.run();
            last = multiScale ? doSearchMultiScale(tpl, cfg) : mono ? doSearchGrey(tpl, cfg) : doSearch(tpl, cfg);
            if (last != null && last.isFound()) {
                dbg(tpl.name() + (multiScale ? " (multi-scale)" : "") + " found @ attempt " + a);
                return last;
            }
            if (a < cfg.getMaxAttempts()) sleepWithPreemption(cfg.getDelayBetweenAttempts());
        }
        dbg(tpl.name() + (multiScale ? " (multi-scale)" : "") + " not found after " + cfg.getMaxAttempts() + " attempts");
        return last;
    }

    private List<ImageSearchResultData> retryMultiSearch(TemplatesEnum tpl, SearchConfig cfg,
                                                         boolean mono) {
        List<ImageSearchResultData> last = null;
        for (int a = 1; a <= cfg.getMaxAttempts(); a++) {
            preemptionHook.run();
            last = mono ? doMultiGrey(tpl, cfg) : doMulti(tpl, cfg);
            if (last != null && !last.isEmpty()) {
                dbg(tpl.name() + ": " + last.size() + " matches");
                return last;
            }
            if (a < cfg.getMaxAttempts()) sleepWithPreemption(cfg.getDelayBetweenAttempts());
        }
        dbg(tpl.name() + " multi not found after " + cfg.getMaxAttempts() + " attempts");
        return last;
    }

    // ── settled-screen wait ──────────────────────────────────────────

    /**
     * Waits until one of the targets stands still, checking all of them on each fresh frame. The
     * first target listed wins when several are visible. The wait is bounded by time, so it gives
     * the game the same chance with every capture backend.
     *
     * <p>A control can match while its dialog is still sliding in, where a tap would miss it. It
     * therefore counts only after two frames, a short pause apart, show it at the same position.
     *
     * @return the settled target, or an unsettled result describing the last frame at the timeout
     */
    public ScreenMatch awaitSettled(long timeoutMillis, ScreenTarget... targets) {
        long startedAt = monotonicMillis();
        ScreenMatch previous = ScreenMatch.NONE;
        int lateFrames = 0;
        while (true) {
            preemptionHook.run();
            long checkStartedAt = monotonicMillis();
            ScreenMatch current = firstVisible(captureFrame(), targets);
            long checkedAt = monotonicMillis();
            long elapsed = checkedAt - startedAt;
            if (current.hit().isFound() && current.standsWhere(previous)) {
                dbg(current.template().name() + " settled after " + elapsed + " ms");
                return new ScreenMatch(current.target(), current.hit(), true);
            }
            // A target seen just before the timeout still gets its confirming frame.
            if (elapsed >= timeoutMillis
                    && (!current.hit().isFound() || ++lateFrames > MAX_LATE_SETTLE_FRAMES)) {
                dbg(describe(targets) + " not found after " + elapsed + " ms");
                return current;
            }
            previous = current;
            pauseUntilNextCheck(current.hit().isFound(), checkedAt - checkStartedAt);
        }
    }

    private ScreenMatch firstVisible(RawImageData frame, ScreenTarget... targets) {
        for (ScreenTarget target : targets) {
            ImageSearchResultData hit = matchOnFrame(frame, target);
            if (hit != null && hit.isFound() && target.holdsOn(frame, hit)) {
                return target.isLeaving()
                        ? new ScreenMatch(target, ImageSearchResultData.miss(), false)
                        : new ScreenMatch(target, hit, false);
            }
        }
        return ScreenMatch.NONE;
    }

    /** Waits for a condition that only colours can tell, on two consecutive frames. */
    boolean awaitFrame(long timeoutMillis, Predicate<BufferedImage> condition) {
        long startedAt = monotonicMillis();
        boolean seenBefore = false;
        while (true) {
            preemptionHook.run();
            long checkStartedAt = monotonicMillis();
            boolean seen = condition.test(ImageConverter.toBufferedImage(captureFrame()));
            if (seen && seenBefore) {
                return true;
            }
            long checkedAt = monotonicMillis();
            if (!seen && checkedAt - startedAt >= timeoutMillis) {
                return false;
            }
            seenBefore = seen;
            pauseUntilNextCheck(seen, checkedAt - checkStartedAt);
        }
    }

    private void pauseUntilNextCheck(boolean isConfirming, long checkMillis) {
        long interval = isConfirming ? CONFIRM_CHECK_INTERVAL_MS : SETTLE_CHECK_INTERVAL_MS;
        sleepWithPreemption(Math.max(MIN_SETTLE_CHECK_PAUSE_MS, interval - checkMillis));
    }

    private static String describe(ScreenTarget... targets) {
        return Arrays.stream(targets).map(target -> target.template().name())
                .collect(Collectors.joining("/"));
    }

    RawImageData captureFrame() {
        return emu.captureScreen(device);
    }

    ImageSearchResultData matchOnFrame(RawImageData frame, ScreenTarget target) {
        if (target.area() == null) {
            return emu.locatePattern(device, frame, target.template(), target.threshold());
        }
        return emu.locatePattern(device, frame, target.template(),
                target.area().topLeft(), target.area().bottomRight(), target.threshold());
    }

    /** One control that {@link #awaitSettled} looks for, by default on the whole screen. */
    public record ScreenTarget(TemplatesEnum template, AreaData area, int threshold, boolean isLeaving,
                               BiPredicate<BufferedImage, PointData> condition) {
        public static ScreenTarget of(TemplatesEnum template) {
            return new ScreenTarget(template, null, 90, false, null);
        }

        public static ScreenTarget within(TemplatesEnum template, AreaData area, int threshold) {
            return new ScreenTarget(template, area, threshold, false, null);
        }

        /** Marks the screen being left: while it is visible, targets listed after it do not count. */
        public ScreenTarget leaving() {
            return new ScreenTarget(template, area, threshold, true, condition);
        }

        /** Counts the control only while this also holds for the same frame and the control's centre. */
        public ScreenTarget provided(BiPredicate<BufferedImage, PointData> required) {
            return new ScreenTarget(template, area, threshold, isLeaving, required);
        }

        private boolean holdsOn(RawImageData frame, ImageSearchResultData hit) {
            return condition == null || condition.test(ImageConverter.toBufferedImage(frame), hit.getPoint());
        }
    }

    /** Result of {@link #awaitSettled}. An unsettled match is evidence for logs, never for a tap. */
    public record ScreenMatch(ScreenTarget target, ImageSearchResultData hit, boolean isSettled) {
        static final ScreenMatch NONE = new ScreenMatch(null, ImageSearchResultData.miss(), false);

        private boolean standsWhere(ScreenMatch previous) {
            return previous.hit().isFound() && Objects.equals(previous.target(), target)
                    && Math.abs(previous.hit().getPoint().getX() - hit.getPoint().getX()) <= SETTLE_TOLERANCE_PX
                    && Math.abs(previous.hit().getPoint().getY() - hit.getPoint().getY()) <= SETTLE_TOLERANCE_PX;
        }

        public TemplatesEnum template() {
            return target == null ? null : target.template();
        }

        public boolean shows(TemplatesEnum expected) {
            return isSettled && template() == expected;
        }

        /** Tells targets apart that share a template but differ in their condition. */
        public boolean meets(ScreenTarget expected) {
            return isSettled && expected.equals(target);
        }

        public boolean lastSaw(TemplatesEnum expected) {
            return template() == expected;
        }
    }

    // ── single-shot delegates ────────────────────────────────────────

    private ImageSearchResultData doSearch(TemplatesEnum tpl, SearchConfig c) {
        if (c.hasArea())        return emu.locatePattern(device, tpl, c.getArea().topLeft(), c.getArea().bottomRight(), c.getThreshold());
        if (c.hasCoordinates()) return emu.locatePattern(device, tpl, c.getStartPoint(), c.getEndPoint(), c.getThreshold());
        return emu.locatePattern(device, tpl, c.getThreshold());
    }

    private ImageSearchResultData doSearchGrey(TemplatesEnum tpl, SearchConfig c) {
        if (c.hasArea())        return emu.locatePatternMono(device, tpl, c.getArea().topLeft(), c.getArea().bottomRight(), c.getThreshold());
        if (c.hasCoordinates()) return emu.locatePatternMono(device, tpl, c.getStartPoint(), c.getEndPoint(), c.getThreshold());
        return emu.locatePatternMono(device, tpl, c.getThreshold());
    }

    private ImageSearchResultData doSearchMultiScale(TemplatesEnum tpl, SearchConfig c) {
        if (c.hasArea())        return emu.locatePatternMultiScale(device, tpl, c.getArea().topLeft(), c.getArea().bottomRight(), c.getThreshold());
        if (c.hasCoordinates()) return emu.locatePatternMultiScale(device, tpl, c.getStartPoint(), c.getEndPoint(), c.getThreshold());
        return emu.locatePatternMultiScale(device, tpl, c.getThreshold());
    }

    private List<ImageSearchResultData> doMulti(TemplatesEnum tpl, SearchConfig c) {
        if (c.hasArea())        return emu.locateAllPatterns(device, tpl, c.getArea().topLeft(), c.getArea().bottomRight(), c.getThreshold(), c.getMaxResults());
        if (c.hasCoordinates()) return emu.locateAllPatterns(device, tpl, c.getStartPoint(), c.getEndPoint(), c.getThreshold(), c.getMaxResults());
        return emu.locateAllPatterns(device, tpl, c.getThreshold(), c.getMaxResults());
    }

    private List<ImageSearchResultData> doMultiGrey(TemplatesEnum tpl, SearchConfig c) {
        if (c.hasArea())        return emu.locateAllPatternsMono(device, tpl, c.getArea().topLeft(), c.getArea().bottomRight(), c.getThreshold(), c.getMaxResults());
        if (c.hasCoordinates()) return emu.locateAllPatternsMono(device, tpl, c.getStartPoint(), c.getEndPoint(), c.getThreshold(), c.getMaxResults());
        return emu.locateAllPatternsMono(device, tpl, c.getThreshold(), c.getMaxResults());
    }

    // ── sleep / preemption ───────────────────────────────────────────

    private void sleepWithPreemption(long ms) {
        preemptionHook.run();
        try { pause(ms); }
        catch (InterruptedException e) {
            warn("Sleep interrupted");
            Thread.currentThread().interrupt();
            preemptionHook.run();
            throw new java.util.concurrent.CancellationException("Template search interrupted");
        }
    }

    void pause(long ms) throws InterruptedException {
        Thread.sleep(ms);
    }

    long monotonicMillis() {
        return System.nanoTime() / 1_000_000L;
    }

    // ── SearchConfig ─────────────────────────────────────────────────

    public static class SearchConfig {
        private final int maxAttempts;
        private final long delayBetweenAttempts;
        private final int threshold;
        private final int maxResults;
        private final PointData startPoint;
        private final PointData endPoint;
        private final AreaData area;

        private SearchConfig(Builder b) {
            this.maxAttempts = b.maxAttempts;
            this.delayBetweenAttempts = b.delay;
            this.threshold = b.threshold;
            this.maxResults = b.maxResults;
            this.startPoint = b.sp;
            this.endPoint = b.ep;
            this.area = b.area;
        }

        public static Builder builder() { return new Builder(); }

        public static class Builder {
            private int maxAttempts = 1;
            private long delay = 300;
            private int threshold = 90;
            private int maxResults = 1;
            private PointData sp, ep;
            private AreaData area;

            public Builder withMaxAttempts(int v) { this.maxAttempts = v; return this; }
            public Builder withDelay(long v)      { this.delay = v; return this; }
            public Builder withThreshold(int v)   { this.threshold = v; return this; }
            public Builder withMaxResults(int v)  { this.maxResults = v; return this; }
            public Builder withArea(AreaData a)   { this.area = a; sp = ep = null; return this; }
            public Builder withCoordinates(PointData s, PointData e) { sp = s; ep = e; area = null; return this; }
            public SearchConfig build() { return new SearchConfig(this); }
        }

        public int getMaxAttempts()          { return maxAttempts; }
        public long getDelayBetweenAttempts(){ return delayBetweenAttempts; }
        public int getThreshold()            { return threshold; }
        public int getMaxResults()           { return maxResults; }
        public PointData getStartPoint()     { return startPoint; }
        public PointData getEndPoint()       { return endPoint; }
        public AreaData getArea()            { return area; }
        public boolean hasCoordinates()      { return startPoint != null && endPoint != null; }
        public boolean hasArea()             { return area != null; }
    }

    // ── logging bridge ───────────────────────────────────────────────

    private void dbg(String msg) {
        String full = accountName + " - " + msg;
        log.debug(full);
        logs.emit(TpMessageSeverityEnum.DEBUG, TAG, accountName, msg);
        if (msg.contains("not found after")) missCount++;
    }

    private void warn(String msg) {
        String full = accountName + " - " + msg;
        log.warn(full);
        logs.emit(TpMessageSeverityEnum.WARNING, TAG, accountName, msg);
    }
}
