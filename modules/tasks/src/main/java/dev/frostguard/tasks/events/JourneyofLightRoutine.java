package dev.frostguard.tasks.events;

import dev.frostguard.engine.helper.NavigationHelper.DealsTarget;
import dev.frostguard.vision.convert.GameTimeUtils;
import dev.frostguard.vision.ocr.ResilientOcrExecutor;
import dev.frostguard.api.configs.TemplatesEnum;
import dev.frostguard.api.configs.TpDailyTaskEnum;
import dev.frostguard.api.domain.ImageSearchResultData;
import dev.frostguard.api.domain.PointData;
import dev.frostguard.api.domain.AccountDescriptor;
import dev.frostguard.api.domain.OcrSettingsData;
import dev.frostguard.api.domain.RawImageData;
import dev.frostguard.engine.diagnostics.DiagnosticSnapshotStore;
import dev.frostguard.engine.schedule.DelayedTask;
import dev.frostguard.engine.nav.SearchConfigConstants;
import dev.frostguard.tasks.diagnostics.TaskDiagnosticSnapshots;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class JourneyofLightRoutine extends DelayedTask {

    private static final PointData EVENT_STATUS_TOP_LEFT = new PointData(35, 275);
    private static final PointData EVENT_STATUS_BOTTOM_RIGHT = new PointData(685, 405);
    private static final PointData EVENT_QUEUES_TOP_LEFT = new PointData(200, 1025);
    private static final PointData EVENT_QUEUES_BOTTOM_RIGHT = new PointData(690, 1100);
    private static final PointData[][] EVENT_SLOTS = {
            {new PointData(38, 1025), new PointData(192, 1115)},
            {new PointData(201, 1025), new PointData(355, 1115)},
            {new PointData(364, 1025), new PointData(518, 1115)},
            {new PointData(528, 1025), new PointData(681, 1115)}
    };
    private static final int EVENT_STATUS_ATTEMPTS = 3;
    private static final long EVENT_STATUS_RETRY_DELAY_MS = 250L;
    private int consecutiveNavigationFailures;
    private int incompleteQueueAttempts;
    private final LocalDateTime[] knownQueueEnds = new LocalDateTime[4];

    ResilientOcrExecutor<LocalDateTime> textHelper;

    public JourneyofLightRoutine(AccountDescriptor profile, TpDailyTaskEnum tpTask) {
        super(profile, tpTask);
    }

    @Override
    protected void execute() {

        this.textHelper = new ResilientOcrExecutor<>(provider);

        if (!navigationHelper.navigateToDeals(DealsTarget.JOURNEY_OF_LIGHT)) {
            scheduleNavigationRetry("Journey of Light screen was not verified", "event-navigation");
            return;
        }

        // Check if the event has ended
        JourneyOfLightEventStatus eventStatus = readEventStatus();
        if (eventStatus == JourneyOfLightEventStatus.UNKNOWN) {
            scheduleNavigationRetry("event status OCR remained unknown after retries", "event-status");
            return;
        }
        consecutiveNavigationFailures = 0;
        if (eventStatus == JourneyOfLightEventStatus.ENDED) {
            logInfo("Journey of Light event has ended. Rescheduling to next reset.");
            reschedule(GameTimeUtils.dailyResetTime());
            return;
        }

        claimCompletedExpeditions();

        scanAndScheduleQueues();

        sleepTask(200);
        checkAndClaimFreeWatches();
        for (int i = 0; i < 3; i++) {
            sleepTask(500);
            pressBack();
        }
    }

    void claimCompletedExpeditions() {
        // A claimed reward replaces its expedition; do not retain its previous deadline.
        for (int i = 0; i < EVENT_SLOTS.length; i++) {
            PointData left = EVENT_SLOTS[i][0];
            PointData right = EVENT_SLOTS[i][1];
            String text = readStatusText(new PointData(left.getX() + 14, 1078),
                    new PointData(right.getX() - 5, 1115), OcrSettingsData.forTextBlock());
            invalidateClaimedSlot(i, text);
        }
        tapInside(new PointData(50, 1150), new PointData(290, 1230), 5, 200);

    }

    void invalidateClaimedSlot(int index, String text) {
        if (classifySlot(text) == SlotState.CLAIMABLE) knownQueueEnds[index] = null;
    }

    LocalDateTime now() { return LocalDateTime.now(); }
    LocalDateTime dailyReset() { return GameTimeUtils.dailyResetTime(); }
    RawImageData captureQueueFrame() { return emuManager.captureScreen(EMULATOR_NUMBER); }
    DiagnosticSnapshotStore diagnosticSnapshotStore() { return DiagnosticSnapshotStore.forCurrentWorkspace(); }

    void scanAndScheduleQueues() {
        // fetch remaining time for all 4
        List<LocalDateTime> queueTimes = new ArrayList<>();

        PointData[][] queues = {
                { new PointData(58, 1034), new PointData(170, 1061) },
                { new PointData(230, 1034), new PointData(342, 1061) },
                { new PointData(393, 1034), new PointData(505, 1061) },
                { new PointData(556, 1034), new PointData(668, 1061) },
        };

        OcrSettingsData configs = OcrSettingsData.assembler()
                .textLayout(OcrSettingsData.TextLayout.SINGLE_LINE)

                .charWhitelist("0123456789:")
                .build();

        boolean incomplete = false;
        int available = 0;
        for (int queueIndex = 0; queueIndex < queues.length; queueIndex++) {
            PointData[] queue = queues[queueIndex];
            String slotText = readStatusText(EVENT_SLOTS[queueIndex][0], EVENT_SLOTS[queueIndex][1], OcrSettingsData.forTextBlock())
                    .toLowerCase(Locale.ROOT);
            SlotState slotState = classifySlot(slotText);
            if (slotState == SlotState.UNKNOWN) {
                OcrSettingsData sparse = OcrSettingsData.assembler()
                        .textLayout(OcrSettingsData.TextLayout.SPARSE).build();
                slotState = classifySlot(readStatusText(EVENT_SLOTS[queueIndex][0], EVENT_SLOTS[queueIndex][1], sparse));
            }
            if (slotState == SlotState.AVAILABLE) {
                knownQueueEnds[queueIndex] = null;
                available++;
            } else if (slotState == SlotState.CLAIMABLE) {
                knownQueueEnds[queueIndex] = null;
                incomplete = true;
            } else {
                LocalDateTime end = textHelper.attemptRecognition(queue[0], queue[1], 3, 200L, configs,
                        GameTimeUtils::isAcceptedFormat,
                        text -> now().plus(GameTimeUtils.parseDuration(text)));
                if (end == null) {
                    incomplete = true;
                    logDebug("Journey of Light queue " + (queueIndex + 1) + " timer was unreadable.");
                } else {
                    knownQueueEnds[queueIndex] = end;
                    logInfo("Journey of Light queue " + (queueIndex + 1) + " completes in "
                            + GameTimeUtils.formatCountdown(end));
                }
            }
        }
        LocalDateTime now = now();
        for (int i = 0; i < knownQueueEnds.length; i++) {
            if (knownQueueEnds[i] != null && !knownQueueEnds[i].isAfter(now)) knownQueueEnds[i] = null;
            queueTimes.add(knownQueueEnds[i]);
        }
        LocalDateTime earliest = queueTimes.stream().filter(java.util.Objects::nonNull)
                .min(LocalDateTime::compareTo).orElse(null);
        LocalDateTime next;
        if (incomplete || earliest == null) {
            incompleteQueueAttempts++;
            next = incompleteQueueNext(now, earliest, dailyReset(), incompleteQueueAttempts);
            if (incompleteQueueAttempts >= 3) {
                incompleteQueueAttempts = 0;
                java.util.Arrays.fill(knownQueueEnds, null);
            }
            String snapshot = TaskDiagnosticSnapshots.capture(this::captureQueueFrame, "journeyoflight", "queue-timer", diagnosticSnapshotStore());
            logWarning("Journey of Light queue scan incomplete; available=" + available + "; next check "
                    + next.format(DATETIME_FORMATTER) + "; " + snapshot + ".");
        } else {
            incompleteQueueAttempts = 0;
            next = earliest;
            java.util.Arrays.fill(knownQueueEnds, null);
            logInfo("Journey of Light queue scan complete; available=" + available + "; next check "
                    + next.format(DATETIME_FORMATTER) + ".");
        }
        reschedule(next);

    }

    private JourneyOfLightEventStatus readEventStatus() {
        OcrSettingsData settings = OcrSettingsData.forTextBlock();
        JourneyOfLightEventStatus status = JourneyOfLightEventStatus.UNKNOWN;
        for (int attempt = 0; attempt < EVENT_STATUS_ATTEMPTS && status == JourneyOfLightEventStatus.UNKNOWN; attempt++) {
            String statusText = readStatusText(EVENT_STATUS_TOP_LEFT, EVENT_STATUS_BOTTOM_RIGHT, settings);
            status = JourneyOfLightEventStatus.classify(statusText, null);
            if (status == JourneyOfLightEventStatus.UNKNOWN) {
                String queueText = readStatusText(EVENT_QUEUES_TOP_LEFT, EVENT_QUEUES_BOTTOM_RIGHT, settings);
                status = JourneyOfLightEventStatus.classify(statusText, queueText);
                for (int slot = 0; slot < EVENT_SLOTS.length && status == JourneyOfLightEventStatus.UNKNOWN; slot++) {
                    String slotText = readStatusText(EVENT_SLOTS[slot][0], EVENT_SLOTS[slot][1], settings);
                    if (JourneyOfLightEventStatus.classify(statusText, slotText) == JourneyOfLightEventStatus.ACTIVE) {
                        status = JourneyOfLightEventStatus.ACTIVE;
                    }
                }
            }
            if (status == JourneyOfLightEventStatus.UNKNOWN && attempt + 1 < EVENT_STATUS_ATTEMPTS) {
                sleepTask(EVENT_STATUS_RETRY_DELAY_MS);
            }
        }
        return status;
    }

    private String readStatusText(PointData topLeft, PointData bottomRight, OcrSettingsData settings) {
        String text = stringHelper.attemptRecognition(topLeft, bottomRight, 1, EVENT_STATUS_RETRY_DELAY_MS,
                settings, value -> value != null && !value.isBlank(), String::trim);
        return text == null ? "" : text;
    }

    private void scheduleNavigationRetry(String reason, String type) {
        consecutiveNavigationFailures++;
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime retryAt = JourneyOfLightRetryPolicy.retryAt(
                now, GameTimeUtils.dailyResetTime(), consecutiveNavigationFailures);
        String snapshot = TaskDiagnosticSnapshots.capture(emuManager, EMULATOR_NUMBER, "journeyoflight", type);
        if (consecutiveNavigationFailures >= JourneyOfLightRetryPolicy.MAX_CONSECUTIVE_FAILURES) {
            logWarning("Journey of Light state is unknown after " + consecutiveNavigationFailures
                    + " consecutive failures: " + reason + "; retrying at next reset "
                    + retryAt.format(DATETIME_FORMATTER) + "; " + snapshot + ".");
            consecutiveNavigationFailures = 0;
        } else {
            logWarning("Journey of Light state is unknown after " + consecutiveNavigationFailures
                    + " consecutive failure(s): " + reason + "; retrying at "
                    + retryAt.format(DATETIME_FORMATTER) + "; " + snapshot + ".");
        }
        reschedule(retryAt);
    }

    enum SlotState { AVAILABLE, CLAIMABLE, UNKNOWN }

    static SlotState classifySlot(String text) {
        String normalized = text == null ? "" : text.toLowerCase(Locale.ROOT);
        if (normalized.contains("employ") && normalized.contains("expedition")) return SlotState.AVAILABLE;
        if (normalized.contains("claim")) return SlotState.CLAIMABLE;
        return SlotState.UNKNOWN;
    }

    static LocalDateTime incompleteQueueNext(LocalDateTime now, LocalDateTime earliest,
            LocalDateTime reset, int attempts) {
        if (attempts >= 3) return earliest != null && earliest.isAfter(now) ? earliest : reset;
        LocalDateTime retry = now.plusMinutes(5);
        return earliest != null && earliest.isAfter(now) && earliest.isBefore(retry) ? earliest : retry;
    }

    private void checkAndClaimFreeWatches() {
        ImageSearchResultData result = templateSearchHelper.locatePattern(
                TemplatesEnum.JOURNEY_OF_LIGHT_FREE_WATCHES, SearchConfigConstants.DEFAULT_SINGLE);

        if (!result.isFound()) {
            logInfo("No free watches found, skipping claim.");
            return;
        }

        tapInside(result);
        sleepTask(500);

        ImageSearchResultData freeWatch = templateSearchHelper.locatePattern(
                TemplatesEnum.JOURNEY_OF_LIGHT_CLAIM_WATCHES, SearchConfigConstants.DEFAULT_SINGLE);

        if (!freeWatch.isFound()) {
            logInfo("No free watches found, skipping claim.");
            return;
        }

        tapInside(freeWatch);
    }
}
