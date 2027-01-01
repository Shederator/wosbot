package dev.frostguard.tasks.city;

import dev.frostguard.api.configs.TemplatesEnum;
import dev.frostguard.api.configs.TpDailyTaskEnum;
import dev.frostguard.api.domain.*;
import dev.frostguard.engine.nav.SearchConfigConstants;
import dev.frostguard.engine.helper.NavigationHelper;
import dev.frostguard.engine.helper.TemplateSearchHelper;
import dev.frostguard.engine.nav.CommonGameAreas;
import dev.frostguard.engine.nav.CommonOCRSettings;
import dev.frostguard.engine.schedule.DelayedTask;
import dev.frostguard.engine.schedule.LaunchPoint;
import dev.frostguard.engine.service.ConfigService;
import dev.frostguard.engine.service.TaskManagementService;
import dev.frostguard.vision.convert.GameTimeUtils;
import dev.frostguard.vision.ocr.ResilientOcrExecutor;
import java.time.*;
import java.util.*;
import java.util.List;
import java.util.stream.Stream;
import static dev.frostguard.api.configs.ConfigurationKeyEnum.*;
import static dev.frostguard.api.configs.TemplatesEnum.*;
import static dev.frostguard.engine.nav.LeftMenuTextSettings.*;

public class TrainingRoutine extends DelayedTask {

private static final AreaData INFANTRY_AREA_VALUE = new AreaData(
            new PointData(161, 563),
            new PointData(289, 588));

private static final AreaData LANCER_AREA_VALUE = new AreaData(
            new PointData(161, 636),
            new PointData(289, 664));

private static final AreaData MARKSMAN_AREA_VALUE = new AreaData(
            new PointData(161, 708),
            new PointData(289, 739));

private static final PointData TRAINING_CAMP_TAP_MIN_VALUE = new PointData(310, 650);

private static final PointData TRAINING_CAMP_TAP_MAX_VALUE = new PointData(450, 730);

private static final PointData TRAIN_TIME_STARTED_TOP_LEFT_MS = new PointData(434, 998);

private static final PointData TRAIN_TIME_STARTED_BOTTOM_RIGHT_MS = new PointData(584, 1028);

private static final PointData PROMOTION_TIME_TOP_LEFT_MS = new PointData(398, 897);

private static final PointData PROMOTION_TIME_BOTTOM_RIGHT_MS = new PointData(642, 935);

private static final PointData POPUP_DISMISS_MIN_VALUE = new PointData(1, 0);

private static final PointData POPUP_DISMISS_MAX_VALUE = new PointData(720, 0);

private static final PointData TROOP_LIST_LEFT_VALUE = new PointData(73, 785);

private static final PointData TROOP_LIST_RIGHT_VALUE = new PointData(690, 785);

private static final PointData TROOP_SCROLL_START_VALUE = new PointData(530, 773);

private static final PointData TROOP_SCROLL_END_VALUE = new PointData(490, 773);

private static final PointData PROMOTION_CONFIRM_POINT_VALUE = new PointData(523, 900);

private static final int MAX_QUEUE_STATUS_RETRIES_LIMIT = 3;

private static final int MAX_TEMPLATE_SEARCH_ATTEMPTS_LIMIT = 3;

private static final int SOON_READY_THRESHOLD_MINUTES_VALUE = 3;

private static final int UPGRADING_RESCHEDULE_MINUTES_VALUE = 10;

private static final int TRAINING_BUTTON_RETRY_MINUTES_VALUE = 5;

private static final int MAX_SLOT_LIST_PAGES_LIMIT = 10;

// Undated slot rows are resolved to their next occurrence, which is only unambiguous well inside one day.
private static final Duration SLOT_LIST_HORIZON_VALUE = Duration.ofHours(20);

private static final int SLOT_LIST_SWIPE_DURATION_MS = 900;

private List<AreaData> queuesToCheck;

private List<TroopTypeShape> enabledTroopTypes;

private boolean trainInfantry;

private boolean trainLancer;

private boolean trainMarksman;

private boolean prioritizePromotion;

private boolean ministryAppointmentEnabled;

private TroopTypeShape troopTypeBeingTrained;

private boolean isPromotionTraining;

private LocalDateTime promotionCompletionTime;

private LocalDateTime appointmentTime;

private final ResilientOcrExecutor<LocalDateTime> trainingTimeHelper;

public TrainingRoutine(AccountDescriptor profile, TpDailyTaskEnum tpTask) {
        super(profile, tpTask);
        this.trainingTimeHelper = new ResilientOcrExecutor<>(provider);
    }

protected void loadConfiguration() {
        this.trainInfantry = profile.getConfig(TRAIN_INFANTRY_BOOL, Boolean.class);
        this.trainLancer = profile.getConfig(TRAIN_LANCER_BOOL, Boolean.class);
        this.trainMarksman = profile.getConfig(TRAIN_MARKSMAN_BOOL, Boolean.class);
        this.prioritizePromotion = profile.getConfig(TRAIN_PRIORITIZE_PROMOTION_BOOL, Boolean.class);
        this.ministryAppointmentEnabled = profile.getConfig(TRAIN_MINISTRY_APPOINTMENT_BOOL, Boolean.class);

        Long appointmentTimestamp = profile.getConfig(TRAIN_MINISTRY_APPOINTMENT_TIME_LONG, Long.class);
        if (appointmentTimestamp != null && appointmentTimestamp > 0) {
            this.appointmentTime = LocalDateTime.ofInstant(
                    Instant.ofEpochMilli(appointmentTimestamp),
                    ZoneId.systemDefault());
        } else {
            this.appointmentTime = LocalDateTime.MIN;
        }

        logInfo(routineLogTrainingLine(String.format(
                "Configuration loaded - Infantry: %s, Lancer: %s, Marksman: %s, Promotion Priority: %s, Ministry: %s",
                trainInfantry, trainLancer, trainMarksman, prioritizePromotion, ministryAppointmentEnabled)));
    }

@Override
    protected void execute() {

        loadConfiguration();
        buildQueuesListFlow();

        if (queuesToCheck.isEmpty()) {
            manageNoQueuesSelected();
            return;
        }

        List<QueueSlot> analyzedQueues = inspectAllQueues();

        enabledTroopTypes.stream()
                .map(type -> Map.entry(type, reservationUntil(type)))
                .filter(entry -> entry.getValue().isPresent())
                .forEach(entry -> logInfo(routineLogTrainingLine(
                        "Skipping " + entry.getKey() + " training while reserved for construction; next check at "
                                + entry.getValue().orElseThrow().format(DATETIME_FORMATTER))));

        if (manageSoonReadyQueue(analyzedQueues))
            return;

        List<QueueSlot> readyQueues = filterReadyQueuesFlow(analyzedQueues);

        if (readyQueues.isEmpty()) {
            if (manageAllTrainingQueues(analyzedQueues))
                return;
            if (manageUpgradingQueues(analyzedQueues))
                return;
            manageNoReadyQueues();
            return;
        }

        refreshMinistryAppointmentIfNeeded(latestBusyCompletion(analyzedQueues));
        if (waitForAppointment()) {
            return;
        }


        List<LocalDateTime> allCompletionTimes = new ArrayList<>();


        allCompletionTimes.addAll(extractExistingCompletionTimesFlow(analyzedQueues));


        List<LocalDateTime> newCompletionTimes = trainAllReadyQueuesFlow(readyQueues);

        logInfo(routineLogTrainingLine("Verifying final queue states via sidebar."));
        navigationHelper.ensureCorrectScreenLocation(LaunchPoint.HOME);
        List<QueueSlot> verifiedQueues = inspectAllQueues();
        allCompletionTimes.clear();
        allCompletionTimes.addAll(extractExistingCompletionTimesFlow(verifiedQueues));

        deferToEarliestCompletion(allCompletionTimes);
    }

@Override
    public boolean provideDailyMissionProgress() {
        return true;
    }

@Override
    protected LaunchPoint getRequiredStartLocation() {
        return LaunchPoint.HOME;
    }

private enum TroopTypeShape {
        INFANTRY,
        LANCER,
        MARKSMAN
    }

private enum QueueMood {
        IDLE,
        TRAINING,
        COMPLETE,
        UPGRADING,
        UNKNOWN
    }

private record QueueSlot(TroopTypeShape type, QueueMood status, LocalDateTime readyAt) {
    }

private void refreshMinistryAppointmentIfNeeded(LocalDateTime readyAt) {
        if (!ministryAppointmentEnabled) {
            return;
        }

        LocalDateTime now = LocalDateTime.now();
        if (appointmentTime != null && now.isBefore(appointmentTime.plus(MinisterSlotPlanner.SLOT_LENGTH))) {
            logInfo(routineLogTrainingLine("Education Minister slot already held from "
                    + appointmentTime.format(DATETIME_FORMATTER) + ". No new application."));
            return;
        }

        logInfo(routineLogTrainingLine("No upcoming Education Minister slot. Applying for one usable from "
                + readyAt.format(DATETIME_FORMATTER) + "."));
        Optional<LocalDateTime> reserved = reserveEducationMinisterSlot(readyAt);
        navigationHelper.ensureCorrectScreenLocation(LaunchPoint.HOME);

        if (reserved.isEmpty()) {
            logWarning(routineLogTrainingLine("No Education Minister slot reserved. Training without a slot limit."));
            return;
        }

        appointmentTime = reserved.get();
        persistAppointmentTimeFlow();
        logInfo(routineLogTrainingLine("Education Minister slot starts at " + appointmentTime.format(DATETIME_FORMATTER) + "."));
    }

private LocalDateTime latestBusyCompletion(List<QueueSlot> queues) {
        LocalDateTime now = LocalDateTime.now();
        return extractExistingCompletionTimesFlow(queues).stream()
                .filter(now::isBefore)
                .max(LocalDateTime::compareTo)
                .orElse(now);
    }

private boolean waitForAppointment() {
        if (!ministryAppointmentEnabled || appointmentTime == null || !LocalDateTime.now().isBefore(appointmentTime)) {
            return false;
        }
        // The bonus applies to batches started inside the window, so free queues wait instead of starting
        // a batch at normal speed.
        logInfo(routineLogTrainingLine("Education Minister slot starts in "
                + formatDurationFlow(Duration.between(LocalDateTime.now(), appointmentTime))
                + ". Leaving free queues idle until then."));
        reschedule(appointmentTime);
        return true;
    }

private Optional<LocalDateTime> reserveEducationMinisterSlot(LocalDateTime readyAt) {
        if (!openEducationMinisterDialog()) {
            return Optional.empty();
        }

        Instant now = Instant.now();
        if (locateMinisterTarget(MINISTER_RELIEVE_BUTTON, CommonGameAreas.MINISTER_RELIEVE_SEARCH).isFound()) {
            // Nobody registered for the windows since our slot, so the seat stays with this account until the
            // next registered slot starts. Training now still gets the bonus.
            String until = nextRegisteredSlot(now).map(Instant::toString).orElse("no later registration seen");
            logInfo(routineLogTrainingLine("This account is still the Education Minister (next holder: " + until
                    + "). Training now."));
            return Optional.of(LocalDateTime.now());
        }

        Optional<Instant> held = readReservedSlot(now);
        if (held.isPresent()) {
            logInfo(routineLogTrainingLine("This account already holds an Education Minister slot."));
            return held.map(this::toLocalTime);
        }

        Instant ready = readyAt.atZone(ZoneId.systemDefault()).toInstant();
        Optional<Instant> applied = applyWithQuickApply(ready, now);
        if (applied.isEmpty()) {
            applied = applyFromSlotList(ready, now);
        }
        if (applied.isEmpty()) {
            return Optional.empty();
        }

        Optional<Instant> confirmed = readReservedSlot(Instant.now());
        if (confirmed.isEmpty()) {
            logWarning(routineLogTrainingLine("Applied for the slot at " + applied.get()
                    + " but the reservation summary was not readable. Assuming the application stands."));
            return applied.map(this::toLocalTime);
        }
        if (!confirmed.get().equals(applied.get())) {
            logWarning(routineLogTrainingLine("Applied for " + applied.get() + " but the game reserved "
                    + confirmed.get() + ". Using the reserved slot."));
        }
        return confirmed.map(this::toLocalTime);
    }

private boolean openEducationMinisterDialog() {
        if (navigationHelper.openEventMenu(NavigationHelper.EventMenu.CASTLE_BATTLE)
                != NavigationHelper.EventMenuOpenResult.REACHED) {
            logWarning(routineLogTrainingLine("Castle Battle event tab not reached."));
            return false;
        }

        ImageSearchResultData appointment = locateMinisterTarget(
                CASTLE_BATTLE_APPOINTMENT_BUTTON, CommonGameAreas.CASTLE_BATTLE_APPOINTMENT_SEARCH);
        if (!appointment.isFound()) {
            logWarning(routineLogTrainingLine("Appointment button not visible on Castle Battle."));
            return false;
        }
        tapInside(appointment);
        sleepTask(1500);

        ImageSearchResultData education = locateMinisterTarget(
                MINISTER_EDUCATION_CARD_TITLE, CommonGameAreas.MINISTER_CARD_GRID_SEARCH);
        if (!education.isFound()) {
            logWarning(routineLogTrainingLine("Minister of Education card not visible on the Appointment screen."));
            return false;
        }
        tapInside(education);
        sleepTask(1500);
        return true;
    }

private Optional<Instant> readReservedSlot(Instant now) {
        String summary = stringHelper.attemptRecognition(
                CommonGameAreas.MINISTER_RESERVED_SUMMARY,
                2,
                200L,
                CommonOCRSettings.MINISTER_SLOT_TEXT_SETTINGS,
                text -> text.toLowerCase().contains("reserved") && MinisterSlotPlanner.parseStart(text).isPresent(),
                text -> text);
        return MinisterSlotPlanner.resolve(summary, now);
    }

private Optional<Instant> applyWithQuickApply(Instant ready, Instant now) {
        ImageSearchResultData quickApply = locateMinisterTarget(
                MINISTER_QUICK_APPLY_BUTTON, CommonGameAreas.MINISTER_QUICK_APPLY_SEARCH);
        if (!quickApply.isFound()) {
            logInfo(routineLogTrainingLine("Quick Apply is not offered. Searching the slot list."));
            return Optional.empty();
        }
        tapInside(quickApply);
        sleepTask(1200);

        String line = readQuickApplySlotLine();
        if (MinisterSlotPlanner.showsLocalTime(line)) {
            tapInside(CommonGameAreas.MINISTER_QUICK_APPLY_LOCAL_TOGGLE);
            sleepTask(800);
            line = readQuickApplySlotLine();
        }
        Optional<Instant> offered = MinisterSlotPlanner.showsLocalTime(line)
                ? Optional.empty()
                : MinisterSlotPlanner.resolve(line, now);
        if (offered.isEmpty()) {
            logWarning(routineLogTrainingLine("Could not read the Quick Apply slot from '" + line + "'."));
            tapInside(CommonGameAreas.MINISTER_QUICK_APPLY_CANCEL);
            sleepTask(800);
            return Optional.empty();
        }
        if (!MinisterSlotPlanner.fits(offered.get(), ready)) {
            logInfo(routineLogTrainingLine("Quick Apply offers " + offered.get() + ", which does not fit queues free at "
                    + ready + ". Searching the slot list."));
            tapInside(CommonGameAreas.MINISTER_QUICK_APPLY_CANCEL);
            sleepTask(800);
            return Optional.empty();
        }

        ImageSearchResultData confirm = locateMinisterTarget(
                MINISTER_QUICK_APPLY_CONFIRM_BUTTON, CommonGameAreas.MINISTER_QUICK_APPLY_CONFIRM_SEARCH);
        if (!confirm.isFound()) {
            logWarning(routineLogTrainingLine("Quick Apply Confirm button not visible."));
            tapInside(CommonGameAreas.MINISTER_QUICK_APPLY_CANCEL);
            sleepTask(800);
            return Optional.empty();
        }
        tapInside(confirm);
        sleepTask(2000);
        logInfo(routineLogTrainingLine("Applied with Quick Apply for the slot at " + offered.get() + "."));
        return offered;
    }

private String readQuickApplySlotLine() {
        return stringHelper.attemptRecognition(
                CommonGameAreas.MINISTER_QUICK_APPLY_SLOT_LINE,
                3,
                300L,
                CommonOCRSettings.MINISTER_SLOT_TEXT_SETTINGS,
                text -> MinisterSlotPlanner.parseStart(text).isPresent(),
                text -> text);
    }

private Optional<Instant> applyFromSlotList(Instant ready, Instant now) {
        AreaData list = CommonGameAreas.MINISTER_SLOT_LIST;
        Set<Instant> seen = new HashSet<>();

        for (int page = 0; page < MAX_SLOT_LIST_PAGES_LIMIT; page++) {
            List<ImageSearchResultData> applyButtons = new ArrayList<>(templateSearchHelper.locateAllPatterns(
                    MINISTER_SLOT_APPLY_BUTTON,
                    TemplateSearchHelper.SearchConfig.builder()
                            .withMaxAttempts(2)
                            .withDelay(300L)
                            .withThreshold(90)
                            .withMaxResults(8)
                            .withArea(list)
                            .build()));
            applyButtons.sort(Comparator.comparingInt(ImageSearchResultData::getHitY));

            int newRows = 0;
            for (ImageSearchResultData button : applyButtons) {
                Optional<Instant> start = readSlotRowStart(button.getHitY(), now);
                if (start.isEmpty() || !seen.add(start.get())) {
                    continue;
                }
                newRows++;
                if (start.get().isAfter(ready.plus(MinisterSlotPlanner.MAX_IDLE_WAIT))
                        || start.get().isAfter(now.plus(SLOT_LIST_HORIZON_VALUE))) {
                    logInfo(routineLogTrainingLine("No free Education Minister slot starts within "
                            + MinisterSlotPlanner.MAX_IDLE_WAIT.toMinutes() + " minutes of " + ready
                            + ". Training without the bonus."));
                    return Optional.empty();
                }
                boolean free = isSlotRowFree(button.getHitY());
                logDebug(routineLogTrainingLine("Slot " + start.get() + (free ? " is free." : " is held.")));
                if (free && MinisterSlotPlanner.fits(start.get(), ready)) {
                    return applyToListedSlot(button, start.get());
                }
            }

            if (newRows == 0 && page > 0) {
                break;
            }
            swipe(CommonGameAreas.MINISTER_SLOT_LIST_SWIPE.bottomRight(),
                    CommonGameAreas.MINISTER_SLOT_LIST_SWIPE.topLeft(),
                    SLOT_LIST_SWIPE_DURATION_MS);
            sleepTask(1000);
        }

        logWarning(routineLogTrainingLine("No free Education Minister slot found from " + ready + "."));
        return Optional.empty();
    }

private Optional<Instant> nextRegisteredSlot(Instant now) {
        List<ImageSearchResultData> applyButtons = new ArrayList<>(templateSearchHelper.locateAllPatterns(
                MINISTER_SLOT_APPLY_BUTTON,
                TemplateSearchHelper.SearchConfig.builder()
                        .withMaxAttempts(1)
                        .withThreshold(90)
                        .withMaxResults(8)
                        .withArea(CommonGameAreas.MINISTER_SLOT_LIST)
                        .build()));
        applyButtons.sort(Comparator.comparingInt(ImageSearchResultData::getHitY));
        for (ImageSearchResultData button : applyButtons) {
            Optional<Instant> start = readSlotRowStart(button.getHitY(), now);
            if (start.isPresent() && start.get().isAfter(now) && !isSlotRowFree(button.getHitY())) {
                return start;
            }
        }
        return Optional.empty();
    }

private Optional<Instant> readSlotRowStart(int rowCenterY, Instant now) {
        String text = stringHelper.attemptRecognition(
                new PointData(CommonGameAreas.MINISTER_SLOT_TIME_X_START, rowCenterY - CommonGameAreas.MINISTER_SLOT_ROW_HALF_HEIGHT),
                new PointData(CommonGameAreas.MINISTER_SLOT_TIME_X_END, rowCenterY + CommonGameAreas.MINISTER_SLOT_ROW_HALF_HEIGHT),
                2,
                150L,
                CommonOCRSettings.MINISTER_SLOT_TEXT_SETTINGS,
                candidate -> MinisterSlotPlanner.parseStart(candidate).isPresent(),
                candidate -> candidate);
        return MinisterSlotPlanner.resolve(text, now);
    }

private boolean isSlotRowFree(int rowCenterY) {
        String occupant = stringHelper.attemptRecognition(
                new PointData(CommonGameAreas.MINISTER_SLOT_OCCUPANT_X_START, rowCenterY - CommonGameAreas.MINISTER_SLOT_ROW_HALF_HEIGHT),
                new PointData(CommonGameAreas.MINISTER_SLOT_OCCUPANT_X_END, rowCenterY + CommonGameAreas.MINISTER_SLOT_ROW_HALF_HEIGHT),
                2,
                150L,
                CommonOCRSettings.MINISTER_SLOT_OCCUPANT_SETTINGS,
                MinisterSlotPlanner::isFreeOccupant,
                candidate -> candidate);
        return MinisterSlotPlanner.isFreeOccupant(occupant);
    }

private Optional<Instant> applyToListedSlot(ImageSearchResultData rowApply, Instant start) {
        tapInside(rowApply);
        sleepTask(1500);

        ImageSearchResultData apply = locateMinisterTarget(
                MINISTER_SLOT_DETAIL_APPLY_BUTTON, CommonGameAreas.MINISTER_SLOT_DETAIL_APPLY_SEARCH);
        if (!apply.isFound()) {
            logWarning(routineLogTrainingLine("Apply button not visible on the slot detail for " + start + "."));
            tapInside(CommonGameAreas.MINISTER_SLOT_DETAIL_CLOSE);
            sleepTask(800);
            return Optional.empty();
        }
        tapInside(apply);
        sleepTask(1500);

        ImageSearchResultData confirm = locateMinisterTarget(
                MINISTER_QUICK_APPLY_CONFIRM_BUTTON, CommonGameAreas.MINISTER_QUICK_APPLY_CONFIRM_SEARCH);
        if (confirm.isFound()) {
            tapInside(confirm);
            sleepTask(1500);
        }
        tapInside(CommonGameAreas.MINISTER_SLOT_DETAIL_CLOSE);
        sleepTask(1000);
        logInfo(routineLogTrainingLine("Applied from the slot list for the slot at " + start + "."));
        return Optional.of(start);
    }

private ImageSearchResultData locateMinisterTarget(TemplatesEnum template, AreaData area) {
        return templateSearchHelper.locatePattern(template,
                TemplateSearchHelper.SearchConfig.builder()
                        .withMaxAttempts(3)
                        .withDelay(300L)
                        .withThreshold(90)
                        .withArea(area)
                        .build());
    }

private LocalDateTime toLocalTime(Instant instant) {
        return LocalDateTime.ofInstant(instant, ZoneId.systemDefault());
    }

private List<LocalDateTime> extractExistingCompletionTimesFlow(List<QueueSlot> queues) {
        return queues.stream()
                .filter(q -> q.status() == QueueMood.TRAINING)
                .filter(q -> !isReservedForConstruction(q.type()))
                .map(QueueSlot::readyAt)
                .filter(Objects::nonNull)
                .toList();
    }

private void capturePromotionCompletionTimeFlow() {
        try {
            Duration promotionDuration = durationHelper.attemptRecognition(
                    PROMOTION_TIME_TOP_LEFT_MS,
                    PROMOTION_TIME_BOTTOM_RIGHT_MS,
                    3,
                    200L,
                    OcrSettingsData.assembler()
                            .charWhitelist("0123456789")
                            .build(),
                    GameTimeUtils::isAcceptedFormat,
                    GameTimeUtils::parseDuration);

            if (promotionDuration != null) {
                promotionCompletionTime = LocalDateTime.now().plus(promotionDuration);
                logInfo(routineLogTrainingLine("Promotion will complete at: " + promotionCompletionTime.format(DATETIME_FORMATTER)));
                return;
            }

            logWarning(routineLogTrainingLine("Could not read promotion completion time."));
        } catch (Exception e) {
            logError(routineLogTrainingLine("Error extracting promotion completion time: " + e.getMessage()));
        }
    }

private LocalDateTime extractTrainingCompletionTimeFlow() {
        try {
            if (isPromotionTraining) {
                isPromotionTraining = false;
                if (promotionCompletionTime != null) {
                    LocalDateTime completion = promotionCompletionTime;
                    promotionCompletionTime = null;
                    return completion;
                }
                logWarning(routineLogTrainingLine("Promotion completion time unavailable, falling back to normal timer."));
            }
            Duration trainingDuration = durationHelper.attemptRecognition(
                    TRAIN_TIME_STARTED_TOP_LEFT_MS,
                    TRAIN_TIME_STARTED_BOTTOM_RIGHT_MS,
                    3,
                    200L,
                    OcrSettingsData.assembler()
                            .charWhitelist("0123456789")
                            .build(),
                    GameTimeUtils::isAcceptedFormat,
                    GameTimeUtils::parseDuration);

            if (trainingDuration != null) {
                LocalDateTime completionTime = LocalDateTime.now().plus(trainingDuration);
                logInfo(routineLogTrainingLine("Training will complete at: " + completionTime.format(DATETIME_FORMATTER)));
                return completionTime;
            }
        } catch (Exception e) {
            logError(routineLogTrainingLine("Error extracting training completion time: " + e.getMessage()));
        }

        return null;
    }

private boolean performPromotionPriorityTraining(QueueSlot queue) {
        logInfo(routineLogTrainingLine("Executing promotion-priority training for " + queue.type().name()));

        int maxLevel = selectHighestUnlockedTroopLevel(queue.type());

        if (maxLevel == -1) {
            logWarning(routineLogTrainingLine("No unlocked troop level confirmed. Skipping training."));
            return false;
        }

        logInfo(routineLogTrainingLine("Maximum unlocked troop level: " + maxLevel));
        resetTroopListToStartFlow();

        boolean promotionExecuted = attemptTroopPromotionsFlow(queue.type(), maxLevel);

        if (promotionExecuted) {
            logInfo(routineLogTrainingLine("Promotion executed finished cleanly."));
            return true;
        } else {
            logInfo(routineLogTrainingLine("Zero promotable troops detected. Reselecting highest unlocked level for normal training."));
            int selectedLevel = selectHighestUnlockedTroopLevel(queue.type());
            if (selectedLevel == -1) {
                logWarning(routineLogTrainingLine("Could not reselect an unlocked troop level. Skipping normal training."));
                return false;
            }
            logInfo(routineLogTrainingLine("Reselected level " + selectedLevel + " for normal training."));
            pressTrainButton();
            return true;
        }
    }

private int extractLevelFromTemplateNameFlow(String templateName) {
        try {
            String levelStr = templateName.replaceAll("[^0-9]", "");

            if (levelStr.isEmpty()) {
                return -1;
            }

            return Integer.parseInt(levelStr);
        } catch (NumberFormatException e) {
            logError(routineLogTrainingLine("Could not extract level from: " + templateName), e);
            return -1;
        }
    }

private boolean attemptSingleTroopPromotionFlow(TemplatesEnum template) {
        logDebug(routineLogTrainingLine("Attempting promotion for: " + template.name()));

        ImageSearchResultData troop = templateSearchHelper.locatePattern(
                template,
                SearchConfigConstants.DEFAULT_SINGLE);

        if (!troop.isFound()) {
            // The next tier can be just beyond the current five-card viewport. Advancing the list without
            // retrying that same tier skipped the first promotable card on the newly visible page.
            logDebug(routineLogTrainingLine("Template not visible before scroll: " + template.name()
                    + ". Advancing troop list and retrying the same level."));
            scrollToNextTroopTypeFlow();
            troop = templateSearchHelper.locatePattern(
                    template,
                    SearchConfigConstants.STRICT_MATCHING);
        }

        if (troop.isFound()) {
            tapInside(troop);
            sleepTask(300);


            emuManager.captureScreen(EMULATOR_NUMBER);
            ImageSearchResultData promoteButton = templateSearchHelper.locatePattern(
                    TRAINING_TROOP_PROMOTE,
                    SearchConfigConstants.DEFAULT_SINGLE);

            if (promoteButton.isFound()) {
                return performPromotion(template, promoteButton);
            } else {
                logDebug(routineLogTrainingLine("Promotion not available for: " + template.name()));
            }
        } else {
            logDebug(routineLogTrainingLine("Template not detected after scroll retry: " + template.name()));
        }

        return false;
    }

private LocalDateTime manageTrainingButtonNotFound(QueueSlot queue) {
        logWarning(routineLogTrainingLine("Training button not detected for " + queue.type().name() +
                ". Will retry in " + TRAINING_BUTTON_RETRY_MINUTES_VALUE + " minutes."));


        return null;
    }

private List<Integer> retryUnknownQueuesOnceFlow(
            List<QueueSlot> results,
            List<Integer> unknownIndices) {

        List<Integer> stillUnknown = new ArrayList<>();

        for (int queueIndex : unknownIndices) {
            TroopTypeShape troopType = enabledTroopTypes.get(queueIndex);
            AreaData queueArea = queuesToCheck.get(queueIndex);

            logDebug(routineLogTrainingLine("Retrying queue: " + troopType.name()));

            QueueSlot newInfo = inspectQueueState(queueArea, troopType);

            if (newInfo.status() != QueueMood.UNKNOWN) {
                logInfo(routineLogTrainingLine("Queue " + troopType.name() + " resolved to: " + newInfo.status()));
                results.set(queueIndex, newInfo);
            } else {
                stillUnknown.add(queueIndex);
            }
        }

        return stillUnknown;
    }

private void persistAppointmentTimeFlow() {
        long timestamp = appointmentTime.atZone(ZoneId.systemDefault())
                .toInstant()
                .toEpochMilli();

        ConfigService.obtain().writeAccountSetting(
                profile,
                TRAIN_MINISTRY_APPOINTMENT_TIME_LONG,
                String.valueOf(timestamp));
    }

private boolean attemptTroopPromotionsFlow(TroopTypeShape troopType, int maxLevel) {
        List<TemplatesEnum> templates = resolveTroopsTemplates(troopType);
        logInfo(routineLogTrainingLine("Scanning for promotable troops (levels < " + maxLevel + ")"));

        for (int i = templates.size() - 1; i >= 0; i--) {
            TemplatesEnum template = templates.get(i);
            int templateLevel = extractLevelFromTemplateNameFlow(template.name());

            if (templateLevel > 0 && templateLevel < maxLevel) {
                if (attemptSingleTroopPromotionFlow(template)) {
                    return true;
                }
            }
        }

        logInfo(routineLogTrainingLine("Zero promotable troops detected."));
        return false;
    }

private void scrollToNextTroopTypeFlow() {
        swipe(TROOP_SCROLL_START_VALUE, TROOP_SCROLL_END_VALUE);
        sleepTask(200);

        emuManager.captureScreen(EMULATOR_NUMBER);
    }

private void resetTroopListToStartFlow() {
        logDebug(routineLogTrainingLine("Resetting troop list to the start."));
        swipe(TROOP_LIST_LEFT_VALUE, TROOP_LIST_RIGHT_VALUE);
        swipe(TROOP_LIST_LEFT_VALUE, TROOP_LIST_RIGHT_VALUE);
        sleepTask(200);

    }

private List<Integer> locateUnknownQueueIndices(List<QueueSlot> results) {
        List<Integer> indices = new ArrayList<>();
        for (int i = 0; i < results.size(); i++) {
            if (results.get(i).status() == QueueMood.UNKNOWN) {
                indices.add(i);
            }
        }
        return indices;
    }

private void deferToEarliestCompletion(List<LocalDateTime> completionTimes) {
        List<LocalDateTime> candidates = new ArrayList<>(completionTimes);
        earliestReservationCheck().ifPresent(candidates::add);
        if (ministryAppointmentEnabled && appointmentTime != null && appointmentTime.isAfter(LocalDateTime.now())) {
            candidates.add(appointmentTime);
        }

        if (candidates.isEmpty()) {
            logInfo(routineLogTrainingLine("Zero completion times extracted. Planning next run retry soon."));
            reschedule(LocalDateTime.now().plusMinutes(TRAINING_BUTTON_RETRY_MINUTES_VALUE));
            return;
        }

        LocalDateTime earliest = candidates.stream()
                .filter(Objects::nonNull)
                .min(LocalDateTime::compareTo)
                .orElse(LocalDateTime.now().plusMinutes(TRAINING_BUTTON_RETRY_MINUTES_VALUE));


        logInfo(routineLogTrainingLine("Planning next run to earliest completion: " + earliest.format(DATETIME_FORMATTER)));
        reschedule(earliest);
    }

    private List<LocalDateTime> trainAllReadyQueuesFlow(List<QueueSlot> readyQueues) {
        List<LocalDateTime> completionTimes = new ArrayList<>();
        if (readyQueues.isEmpty()) return completionTimes;

        boolean inTrainingInterface = false;

        for (QueueSlot queue : readyQueues) {
            troopTypeBeingTrained = queue.type();
            boolean trainingStartedSuccessfully = false;

            if (!inTrainingInterface) {
                navigationHelper.ensureCorrectScreenLocation(LaunchPoint.HOME);
                marchHelper.openLeftMenuCitySection(true);
                AreaData areaToTap = resolvePipelineArea(queue.type());
                tapInside(areaToTap.topLeft(), areaToTap.bottomRight(), 1, 500);
                tapInside(TRAINING_CAMP_TAP_MIN_VALUE, TRAINING_CAMP_TAP_MAX_VALUE, 10, 100);
                if (openUpTrainingInterface()) {
                    inTrainingInterface = true;
                }
            } else {
                logInfo(routineLogTrainingLine("Switching to tab: " + queue.type().name()));
                switchTrainingTab(queue.type());
                sleepTask(500); // UI transition delay
            }

            if (inTrainingInterface) {
                promotionCompletionTime = null;
                isPromotionTraining = false;

                if (performTrainingForQueue(queue)) {
                    trainingStartedSuccessfully = true;
                    LocalDateTime completionTime = extractTrainingCompletionTimeFlow();
                    if (completionTime != null) {
                        completionTimes.add(completionTime);
                    }
                }
            }

            if (!trainingStartedSuccessfully) {
                logWarning(routineLogTrainingLine("Multi-tab flow failed for " + queue.type().name() + ". Falling back to single queue flow."));
                
                // Reset state by forcing a menu close (which acts as a generic back/reset in many cases)
                marchHelper.closeLeftMenu();
                for (int i = 0; i < 3; i++) {
                    dismissPopupsFlow();
                }
                
                inTrainingInterface = false;

                LocalDateTime fallbackTime = trainSingleQueueFlow(queue);
                if (fallbackTime != null) {
                    completionTimes.add(fallbackTime);
                }
            }
        }

        return completionTimes;
    }

    private void switchTrainingTab(TroopTypeShape type) {
        switch (type) {
            case INFANTRY -> tapNear(new dev.frostguard.api.domain.PointData(120, 1213));
            case LANCER -> tapNear(new dev.frostguard.api.domain.PointData(360, 1213));
            case MARKSMAN -> tapNear(new dev.frostguard.api.domain.PointData(600, 1213));
        }
    }

    private boolean performTrainingForQueue(QueueSlot queue) {
        return performMaximumTraining(queue);
    }

private void resetTroopListToEndFlow() {
        logDebug(routineLogTrainingLine("Resetting troop list to the end."));
        swipe(TROOP_LIST_RIGHT_VALUE, TROOP_LIST_LEFT_VALUE);
        swipe(TROOP_LIST_RIGHT_VALUE, TROOP_LIST_LEFT_VALUE);
        sleepTask(200);

    }

private boolean openUpTrainingInterface() {
        ImageSearchResultData trainingButton = templateSearchHelper.locatePattern(
                BUILDING_BUTTON_TRAIN,
                SearchConfigConstants.DEFAULT_SINGLE);

        if (!trainingButton.isFound()) {
            return false;
        }

        tapInside(trainingButton.getPoint(), trainingButton.getPoint(), 1, 1000);
        return true;
    }

private boolean manageAllTrainingQueues(List<QueueSlot> queues) {
        boolean allTraining = queues.stream()
                .allMatch(q -> q.status() == QueueMood.TRAINING || isReservedForConstruction(q.type()));

        if (!allTraining) {
            return false;
        }

        Optional<LocalDateTime> nextReadyTime = queues.stream()
                .filter(q -> !isReservedForConstruction(q.type()))
                .map(QueueSlot::readyAt)
                .filter(Objects::nonNull)
                .min(LocalDateTime::compareTo);

        Optional<LocalDateTime> reservationRelease = earliestReservationCheck();
        if (reservationRelease.isPresent()
                && (nextReadyTime.isEmpty() || reservationRelease.get().isBefore(nextReadyTime.get()))) {
            nextReadyTime = reservationRelease;
        }

        if (nextReadyTime.isPresent()) {
            logInfo(routineLogTrainingLine("All queues TRAINING. Planning next run to earliest completion: " +
                    nextReadyTime.get().format(DATETIME_FORMATTER)));

            reschedule(nextReadyTime.get());
            marchHelper.closeLeftMenu();
            refreshMinistryAppointmentIfNeeded(latestBusyCompletion(queues));
            return true;
        } else {
            logWarning(routineLogTrainingLine("All queues TRAINING but couldn't determine next ready time. Continuing."));
            return false;
        }
    }

private void logUnresolvedQueuesFlow(List<Integer> unknownIndices) {
        if (!unknownIndices.isEmpty()) {
            logWarning(routineLogTrainingLine("After " + MAX_QUEUE_STATUS_RETRIES_LIMIT + " retries, " +
                    unknownIndices.size() + " queues still have UNKNOWN status."));

            for (int index : unknownIndices) {
                logWarning(routineLogTrainingLine("Queue " + enabledTroopTypes.get(index).name() + " remains UNKNOWN"));
            }
        } else {
            logInfo(routineLogTrainingLine("All queues finished cleanly identified after retries."));
        }
    }

private QueueSlot inspectForStateKeywords(
            AreaData queueArea,
            TroopTypeShape troopType,
            OcrSettingsData[] settingsToTry) {

        ResilientOcrExecutor<String> frameReader =
                new ResilientOcrExecutor<>(provider.reusingLastFrame());
        for (OcrSettingsData ocrPreset : settingsToTry) {
            try {
                String text = frameReader.attemptRecognition(
                        queueArea.topLeft(),
                        queueArea.bottomRight(),
                        1,
                        300L,
                        ocrPreset,
                        s -> !s.isEmpty(),
                        s -> s);

                if (text != null && !text.trim().isEmpty()) {
                    String lowerText = text.trim().toLowerCase();

                    if (lowerText.contains("idle")) {
                        logInfo(routineLogTrainingLine(troopType + " queue is IDLE"));
                        return new QueueSlot(troopType, QueueMood.IDLE, null);
                    }

                    if (lowerText.contains("upgrading") || lowerText.contains("upgrade")) {
                        logInfo(routineLogTrainingLine(troopType + " queue is UPGRADING"));
                        return new QueueSlot(troopType, QueueMood.UPGRADING, null);
                    }

                    if (lowerText.contains("complete")) {
                        logInfo(routineLogTrainingLine(troopType + " queue is COMPLETE"));
                        return new QueueSlot(troopType, QueueMood.COMPLETE, null);
                    }
                }
            } catch (Exception e) {
                logWarning(routineLogTrainingLine("Error extracting queue state text: " + e.getMessage()));
            }
        }

        return null;
    }

private int selectHighestUnlockedTroopLevel(TroopTypeShape troopType) {
        List<TemplatesEnum> templates = resolveTroopsTemplates(troopType);
        resetTroopListToEndFlow();
        emuManager.captureScreen(EMULATOR_NUMBER);
        Optional<TemplatesEnum> selected = TrainingTierSelector.findHighestUnlocked(
                templates,
                this::probeTroopTier);

        if (selected.isPresent()) {
            TemplatesEnum template = selected.get();
            int level = extractLevelFromTemplateNameFlow(template.name());
            logInfo(routineLogTrainingLine("Selected highest unlocked troop level: " + level + " (" + template.name() + ")"));
            return level;
        }

        logWarning(routineLogTrainingLine("Could not select an unlocked troop level."));
        return -1;
    }

private TrainingTierSelector.TierState probeTroopTier(TemplatesEnum template) {
        // Locked grayscale cards retain enough armour detail to match their tier template, so identity
        // alone cannot prove that a tier is trainable. Confirm the selected card's lock state separately.
        ImageSearchResultData troop = templateSearchHelper.locatePattern(
                template,
                SearchConfigConstants.STRICT_MATCHING);

        if (!troop.isFound()) {
            swipe(TROOP_SCROLL_END_VALUE, TROOP_SCROLL_START_VALUE);
            sleepTask(200);
            emuManager.captureScreen(EMULATOR_NUMBER);
            return TrainingTierSelector.TierState.NOT_VISIBLE;
        }

        tapInside(troop);
        sleepTask(250);
        emuManager.captureScreen(EMULATOR_NUMBER);
        ImageSearchResultData lockedIndicator = templateSearchHelper.locatePattern(
                TRAINING_TROOP_LOCKED,
                SearchConfigConstants.DEFAULT_SINGLE);
        if (lockedIndicator.isFound()) {
            logInfo(routineLogTrainingLine("Troop level locked: " + template.name() + ". Continuing search."));
            return TrainingTierSelector.TierState.LOCKED;
        }

        return TrainingTierSelector.TierState.UNLOCKED;
    }

private String routineLogTrainingLine(String note) {
        return "TrainingRoutine | " + note;
    }

private List<QueueSlot> retryUnknownQueuesFlow(List<QueueSlot> initialResults) {
        List<Integer> unknownIndices = locateUnknownQueueIndices(initialResults);

        if (unknownIndices.isEmpty()) {
            return initialResults;
        }

        logInfo(routineLogTrainingLine("Detected " + unknownIndices.size() + " queues with UNKNOWN status. Performing retries."));

        for (int attempt = 1; attempt <= MAX_QUEUE_STATUS_RETRIES_LIMIT; attempt++) {
            if (unknownIndices.isEmpty())
                break;

            logInfo(routineLogTrainingLine("Retry attempt " + attempt + "/" + MAX_QUEUE_STATUS_RETRIES_LIMIT));

            marchHelper.openLeftMenuCitySection(true);
            emuManager.captureScreen(EMULATOR_NUMBER);

            unknownIndices = retryUnknownQueuesOnceFlow(initialResults, unknownIndices);
        }

        logUnresolvedQueuesFlow(unknownIndices);
        return initialResults;
    }

private List<TemplatesEnum> resolveTroopsTemplates(TroopTypeShape type) {
        List<TemplatesEnum> templates = new ArrayList<>();

        return switch (type) {
            case INFANTRY -> {
                templates.add(TRAINING_INFANTRY_T11);
                templates.add(TRAINING_INFANTRY_T10);
                templates.add(TRAINING_INFANTRY_T9);
                templates.add(TRAINING_INFANTRY_T8);
                templates.add(TRAINING_INFANTRY_T7);
                templates.add(TRAINING_INFANTRY_T6);
                templates.add(TRAINING_INFANTRY_T5);
                templates.add(TRAINING_INFANTRY_T4);
                templates.add(TRAINING_INFANTRY_T3);
                templates.add(TRAINING_INFANTRY_T2);
                templates.add(TRAINING_INFANTRY_T1);
                yield templates;
            }
            case LANCER -> {
                templates.add(TRAINING_LANCER_T11);
                templates.add(TRAINING_LANCER_T10);
                templates.add(TRAINING_LANCER_T9);
                templates.add(TRAINING_LANCER_T8);
                templates.add(TRAINING_LANCER_T7);
                templates.add(TRAINING_LANCER_T6);
                templates.add(TRAINING_LANCER_T5);
                templates.add(TRAINING_LANCER_T4);
                templates.add(TRAINING_LANCER_T3);
                templates.add(TRAINING_LANCER_T2);
                templates.add(TRAINING_LANCER_T1);
                yield templates;
            }
            case MARKSMAN -> {
                templates.add(TRAINING_MARKSMAN_T11);
                templates.add(TRAINING_MARKSMAN_T10);
                templates.add(TRAINING_MARKSMAN_T9);
                templates.add(TRAINING_MARKSMAN_T8);
                templates.add(TRAINING_MARKSMAN_T7);
                templates.add(TRAINING_MARKSMAN_T6);
                templates.add(TRAINING_MARKSMAN_T5);
                templates.add(TRAINING_MARKSMAN_T4);
                templates.add(TRAINING_MARKSMAN_T3);
                templates.add(TRAINING_MARKSMAN_T2);
                templates.add(TRAINING_MARKSMAN_T1);
                yield templates;
            }
        };
    }

    private boolean performMaximumTraining(QueueSlot queue) {
        logInfo(routineLogTrainingLine("Training maximum troops (no appointment constraints)."));

        if (!ministryAppointmentEnabled && prioritizePromotion) {
            return performPromotionPriorityTraining(queue);
        } else {
            if (selectHighestUnlockedTroopLevel(troopTypeBeingTrained) != -1) {
                pressTrainButton();
                return true;
            }
        }
        return false;
    }



private void manageNoQueuesSelected() {
        logInfo(routineLogTrainingLine("Zero troop types selected for training. Disabling task."));
        setRecurring(false);
    }

private QueueSlot inspectForTrainingTime(
            AreaData queueArea,
            TroopTypeShape troopType,
            OcrSettingsData[] settingsToTry) {

        ResilientOcrExecutor<LocalDateTime> frameReader =
                new ResilientOcrExecutor<>(provider.reusingLastFrame());
        for (OcrSettingsData ocrPreset : settingsToTry) {
            try {
                LocalDateTime readyAt = frameReader.attemptRecognition(
                        queueArea,
                        3,
                        10,
                        ocrPreset,
                        GameTimeUtils::isAcceptedFormat,
                        text -> LocalDateTime.now().plus(GameTimeUtils.parseDuration(text)));

                if (readyAt != null) {
                    logInfo(routineLogTrainingLine(troopType + " training ready at: " + readyAt.format(DATETIME_FORMATTER)));
                    return new QueueSlot(troopType, QueueMood.TRAINING, readyAt);
                }
            } catch (Exception e) {
                logWarning(routineLogTrainingLine("Error extracting training time: " + e.getMessage()));
            }
        }

        logWarning(routineLogTrainingLine("Could not determine state for " + troopType.name() + " queue"));
        return new QueueSlot(troopType, QueueMood.UNKNOWN, null);
    }

private boolean manageUpgradingQueues(List<QueueSlot> queues) {
        boolean anyUpgrading = queues.stream()
                .anyMatch(q -> q.status() == QueueMood.UPGRADING);

        if (anyUpgrading) {
            LocalDateTime now = LocalDateTime.now();
            List<LocalDateTime> trainingCompletions = queues.stream()
                    .filter(q -> q.status() == QueueMood.TRAINING)
                    .map(QueueSlot::readyAt)
                    .filter(Objects::nonNull)
                    .toList();
            LocalDateTime cityBuildRun = nextCityBuildRun().orElse(null);
            LocalDateTime constructionCheck = earliestReservationCheck().orElse(null);
            LocalDateTime nextCheck = selectUpgradingWakeup(
                    now, trainingCompletions, cityBuildRun, constructionCheck);

            logInfo(routineLogTrainingLine(
                    "At least one queue UPGRADING. Planning next run for: "
                            + nextCheck.format(DATETIME_FORMATTER)
                            + " (earliest known training/construction event; 10-minute fallback only if unknown)."));

            reschedule(nextCheck);
            return true;
        }

        return false;
    }

private Optional<LocalDateTime> nextCityBuildRun() {
        if (profile == null || profile.getId() == null) {
            return Optional.empty();
        }

        TaskStateData cityBuildState = TaskManagementService.shared().lookupTaskState(
                profile.getId(), TpDailyTaskEnum.CITY_UPGRADE_FURNACE.getId());
        if (cityBuildState == null || !cityBuildState.isScheduled()) {
            return Optional.empty();
        }
        return Optional.ofNullable(cityBuildState.getNextExecutionTime());
    }

static LocalDateTime selectUpgradingWakeup(
        LocalDateTime now,
        Collection<LocalDateTime> trainingCompletions,
        LocalDateTime cityBuildRun,
        LocalDateTime constructionCheck) {
        LocalDateTime fallback = now.plusMinutes(UPGRADING_RESCHEDULE_MINUTES_VALUE);
        return Stream.concat(
                        trainingCompletions == null ? Stream.empty() : trainingCompletions.stream(),
                        Stream.of(cityBuildRun, constructionCheck))
                .filter(Objects::nonNull)
                .filter(candidate -> candidate.isAfter(now))
                .min(LocalDateTime::compareTo)
                .orElse(fallback);
    }

private List<QueueSlot> filterReadyQueuesFlow(List<QueueSlot> queues) {
        return queues.stream()
                .filter(q -> q.status() == QueueMood.COMPLETE || q.status() == QueueMood.IDLE)
                .filter(q -> !isReservedForConstruction(q.type()))
                .toList();
    }

private LocalDateTime trainSingleQueueFlow(QueueSlot queue) {
        navigationHelper.ensureCorrectScreenLocation(LaunchPoint.HOME);
        marchHelper.openLeftMenuCitySection(true);

        promotionCompletionTime = null;
        isPromotionTraining = false;

        AreaData areaToTap = resolvePipelineArea(queue.type());

        logInfo(routineLogTrainingLine("Preparing to train " + queue.type().name()));
        tapInside(areaToTap.topLeft(), areaToTap.bottomRight(), 1, 500);

        tapInside(TRAINING_CAMP_TAP_MIN_VALUE, TRAINING_CAMP_TAP_MAX_VALUE, 10, 100);

        if (!openUpTrainingInterface()) {
            return manageTrainingButtonNotFound(queue);
        }


        performTrainingForQueue(queue);

        return extractTrainingCompletionTimeFlow();
    }

private boolean manageSoonReadyQueue(List<QueueSlot> queues) {
        Optional<QueueSlot> soonReady = queues.stream()
                .filter(q -> q.status() == QueueMood.TRAINING && q.readyAt() != null)
                .filter(q -> !isReservedForConstruction(q.type()))
                .filter(q -> Duration.between(LocalDateTime.now(), q.readyAt())
                        .toMinutes() <= SOON_READY_THRESHOLD_MINUTES_VALUE)
                .findFirst();

        if (soonReady.isPresent()) {
            QueueSlot queue = soonReady.get();
            logInfo(routineLogTrainingLine(String.format("Queue %s ready in <%d minutes. Planning next run to %s",
                    queue.type().name(),
                    SOON_READY_THRESHOLD_MINUTES_VALUE,
                    queue.readyAt().format(DATETIME_FORMATTER))));

            reschedule(queue.readyAt());
            return true;
        }

        return false;
    }

private boolean isReservedForConstruction(TroopTypeShape type) {
        return reservationUntil(type).isPresent();
    }

private Optional<LocalDateTime> reservationUntil(TroopTypeShape type) {
        ConstructionBlockerRegistry.Consumer consumer = switch (type) {
            case INFANTRY -> ConstructionBlockerRegistry.Consumer.INFANTRY;
            case LANCER -> ConstructionBlockerRegistry.Consumer.LANCER;
            case MARKSMAN -> ConstructionBlockerRegistry.Consumer.MARKSMAN;
        };
        return ConstructionBlockerRegistry.reservationFor(profile, consumer)
                .map(ConstructionBlockerRegistry.Reservation::retryAt)
                .map(this::normalizeConstructionRetry);
    }

private LocalDateTime normalizeConstructionRetry(LocalDateTime retryAt) {
        LocalDateTime minimumRetry = LocalDateTime.now().plusMinutes(TRAINING_BUTTON_RETRY_MINUTES_VALUE);
        return retryAt.isAfter(minimumRetry) ? retryAt : minimumRetry;
}

private Optional<LocalDateTime> earliestReservationCheck() {
        return enabledTroopTypes.stream()
                .map(this::reservationUntil)
                .flatMap(Optional::stream)
                .min(LocalDateTime::compareTo);
    }

private AreaData resolvePipelineArea(TroopTypeShape type) {
        return switch (type) {
            case INFANTRY -> INFANTRY_AREA_VALUE;
            case LANCER -> LANCER_AREA_VALUE;
            case MARKSMAN -> MARKSMAN_AREA_VALUE;
        };
    }

private void manageNoReadyQueues() {
        logInfo(routineLogTrainingLine("Zero queues are ready for training. Planning next run check shortly."));
        reschedule(LocalDateTime.now().plusMinutes(TRAINING_BUTTON_RETRY_MINUTES_VALUE));
    }

private void buildQueuesListFlow() {
        queuesToCheck = new ArrayList<>();
        enabledTroopTypes = new ArrayList<>();

        if (trainInfantry) {
            queuesToCheck.add(INFANTRY_AREA_VALUE);
            enabledTroopTypes.add(TroopTypeShape.INFANTRY);
        }
        if (trainLancer) {
            queuesToCheck.add(LANCER_AREA_VALUE);
            enabledTroopTypes.add(TroopTypeShape.LANCER);
        }
        if (trainMarksman) {
            queuesToCheck.add(MARKSMAN_AREA_VALUE);
            enabledTroopTypes.add(TroopTypeShape.MARKSMAN);
        }
    }

private String formatDurationFlow(Duration duration) {
        return String.format("%02d:%02d:%02d",
                duration.toHours(),
                duration.toMinutesPart(),
                duration.toSecondsPart());
    }

private QueueSlot inspectQueueState(AreaData queueArea, TroopTypeShape troopType) {
        OcrSettingsData[] settingsToTry = {
                WHITE_SETTINGS,
                WHITE_NUMBERS,
                ORANGE_SETTINGS,
                GREEN_TEXT_SETTINGS
        };

        QueueSlot stateInfo = inspectForStateKeywords(queueArea, troopType, settingsToTry);
        if (stateInfo != null) {
            return stateInfo;
        }

        return inspectForTrainingTime(queueArea, troopType, settingsToTry);
    }

private void dismissPopupsFlow() {
        tapInside(POPUP_DISMISS_MIN_VALUE, POPUP_DISMISS_MAX_VALUE, 5, 200);
    }

private void pressTrainButton() {
        ImageSearchResultData trainButton = templateSearchHelper.locatePattern(
                TRAINING_TRAIN_BUTTON,
                SearchConfigConstants.DEFAULT_SINGLE);

        if (trainButton.isFound()) {
            tapInside(trainButton.getPoint(), trainButton.getPoint(), 1, 500);

            emuManager.captureScreen(EMULATOR_NUMBER);
            ImageSearchResultData replenishAll = templateSearchHelper.locatePattern(
                    REPLENISH_ALL_BUTTON,
                    SearchConfigConstants.DEFAULT_SINGLE);

            if (replenishAll.isFound()) {
                logInfo(routineLogTrainingLine("Filling resources."));
                tapInside(replenishAll.getPoint(), replenishAll.getPoint(), 1, 300);
                sleepTask(300);
                PointData replenishConfirm = new PointData(442, 1064);
                tapInside(replenishConfirm, replenishConfirm, 3, 100);
                tapInside(trainButton.getPoint(), trainButton.getPoint(), 1, 500);
            }
        } else {
            logWarning(routineLogTrainingLine("Train button not detected."));
        }
    }

private boolean performPromotion(TemplatesEnum template, ImageSearchResultData promoteButton) {
        logInfo(routineLogTrainingLine("Executing promotion for: " + template.name()));
        isPromotionTraining = true;

        tapInside(promoteButton.getPoint(), promoteButton.getPoint());
        sleepTask(300);


        capturePromotionCompletionTimeFlow();

        tapNear(PROMOTION_CONFIRM_POINT_VALUE);
        sleepTask(300);


        logInfo(routineLogTrainingLine("Promotion confirmed for: " + template.name()));
        return true;
    }

private List<QueueSlot> inspectAllQueues() {
        marchHelper.openLeftMenuSection(true);
        try {
            List<QueueSlot> result = new ArrayList<>();

            emuManager.captureScreen(EMULATOR_NUMBER);

            for (int i = 0; i < queuesToCheck.size(); i++) {
                AreaData queueArea = queuesToCheck.get(i);
                TroopTypeShape troopType = enabledTroopTypes.get(i);

                logInfo(routineLogTrainingLine("Analyzing queue for " + troopType.name()));
                QueueSlot queueInfo = inspectQueueState(queueArea, troopType);
                result.add(queueInfo);
            }

            return retryUnknownQueuesFlow(result);
        } finally {
            marchHelper.closeLeftMenu();
        }
    }
}
