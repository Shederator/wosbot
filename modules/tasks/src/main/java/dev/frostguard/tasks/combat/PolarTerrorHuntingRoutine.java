package dev.frostguard.tasks.combat;

import dev.frostguard.api.configs.ConfigurationKeyEnum;
import dev.frostguard.api.configs.PolarTerrorExpertBonusState;
import dev.frostguard.api.configs.PolarTerrorMode;
import dev.frostguard.api.configs.TemplatesEnum;
import dev.frostguard.api.configs.TpDailyTaskEnum;
import dev.frostguard.api.domain.AccountDescriptor;
import dev.frostguard.api.domain.AreaData;
import dev.frostguard.api.domain.ImageSearchResultData;
import dev.frostguard.api.domain.MarchSlotAvailability;
import dev.frostguard.api.domain.MarchSlotState;
import dev.frostguard.api.domain.PointData;
import dev.frostguard.data.entity.DailyTask;
import dev.frostguard.data.repository.DailyTaskRepository;
import dev.frostguard.engine.helper.DeploymentHelper;
import dev.frostguard.engine.helper.MarchSlotAvailabilityEstimator;
import dev.frostguard.engine.helper.SearchTabSelection;
import dev.frostguard.engine.helper.StaminaTopUpResult;
import dev.frostguard.engine.helper.TemplateSearchHelper.ScreenMatch;
import dev.frostguard.engine.helper.TemplateSearchHelper.ScreenTarget;
import dev.frostguard.engine.nav.CommonGameAreas;
import dev.frostguard.engine.nav.CommonOCRSettings;
import dev.frostguard.engine.nav.SearchConfigConstants;
import dev.frostguard.engine.schedule.DelayedTask;
import dev.frostguard.engine.schedule.LaunchPoint;
import dev.frostguard.tasks.diagnostics.TaskDiagnosticSnapshots;
import dev.frostguard.engine.service.ConfigService;
import dev.frostguard.engine.service.TaskManagementService;
import dev.frostguard.vision.convert.GameTimeUtils;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

public class PolarTerrorHuntingRoutine extends DelayedTask {

private static final int DEFAULT_STAMINA_RESERVE = 130;
private static final int MIN_POLAR_LEVEL = 1;
private static final int MAX_POLAR_LEVEL_LIMIT = 8;
// Enough taps to cross the selector's whole range in one go, in either direction.
private static final int LEVEL_SELECTOR_SWEEP_TAPS = MAX_POLAR_LEVEL_LIMIT;
// The selector minimum differs per profile (older accounts cannot go below level 4), so the level is
// steered by reading it back rather than by counting taps from an assumed floor.
private static final int LEVEL_SELECTOR_MAX_ADJUSTMENTS = 3;
private static final PointData LEVEL_MINUS_BUTTON = new PointData(70, 1054);
private static final PointData LEVEL_PLUS_BUTTON = new PointData(486, 1054);

// A polar rally costs at most 25 stamina; heroes such as Gina only lower it.
private static final int MAX_POLAR_RALLY_STAMINA_COST = 25;
// The in-game default; the real value is read off the Hold-a-rally dialog per rally.
private static final int DEFAULT_RALLY_SET_TIME_SECONDS = 180;

// Every slot is busy with a countdown that says nothing about the return (rally, attack): look again
// shortly. If no slot announces a return at all (encamped, reinforcing, locked), back off much further.
private static final int UNKNOWN_MARCH_RETRY_MINUTES = 5;
private static final int STATIONED_MARCH_RETRY_MINUTES = 60;
private static final int LOWER_BOUND_RECHECK_BUFFER_MINUTES = 1;
private static final int GATHER_RETURN_BUFFER_MINUTES = 5;
private static final int MIN_RETRY_SECONDS = 30;
private static final MarchSlotAvailabilityEstimator.Settings MARCH_SLOT_ESTIMATE_SETTINGS =
        new MarchSlotAvailabilityEstimator.Settings(
                Duration.ofMinutes(LOWER_BOUND_RECHECK_BUFFER_MINUTES),
                Duration.ofMinutes(GATHER_RETURN_BUFFER_MINUTES),
                Duration.ofMinutes(UNKNOWN_MARCH_RETRY_MINUTES),
                Duration.ofMinutes(STATIONED_MARCH_RETRY_MINUTES));
// Another player beat us to the target: search again in-run, and only give up on the whole wake-up
// once several fresh targets in a row turn out to be contested.
private static final int TARGET_TAKEN_MAX_RETRIES = 3;
private static final int TARGET_TAKEN_RETRY_MINUTES = 1;
private static final int RALLY_FAILURE_RETRY_MINUTES = 5;
private static final int STAMINA_TOP_UP_RETRY_MINUTES = 5;

// Longest waits for a screen to appear. Reaching one ends the attempt without further input.
private static final long SCREEN_TIMEOUT_MS = 5_000;
private static final long TARGET_TIMEOUT_MS = 6_000;
private static final long EMPTY_SEARCH_CHECK_TIMEOUT_MS = 1_000;
private static final long DEPLOY_RESULT_TIMEOUT_MS = 8_000;
// The tab strip keeps its last position, so the Polar tab may need a swipe before it can appear.
private static final long SEARCH_TAB_TIMEOUT_MS = 2_000;

// Fixed pauses remain only where nothing on screen says that the change is finished.
private static final long LEVEL_CHANGE_SETTLE_MS = 500;
// The flag strip is inspected on one frame, on which an undrawn flag looks like an empty slot.
private static final long FLAG_STRIP_SETTLE_MS = 300;
// Travel time and cost are redrawn after a lineup change; the previous values look just as valid.
private static final long LINEUP_CHANGE_SETTLE_MS = 300;
// The new march needs a moment to occupy its row before the queue is read for the next rally.
private static final long MARCH_QUEUE_UPDATE_MS = 1_500;
private static final int REWARD_DETAILS_CHECKS = 8;
private static final long REWARD_DETAILS_CHECK_PAUSE_MS = 500;

private static final String SPECIAL_REWARDS_COUNT_PATTERN = ".*special\\s*rewards\\s*\\(?\\s*(\\d+)\\s*left.*";

private static final ScreenTarget POLAR_TAB_ICON = ScreenTarget.of(TemplatesEnum.POLAR_TERROR_SEARCH_ICON);
private static final ScreenTarget POLAR_TAB_SELECTED = POLAR_TAB_ICON.provided(SearchTabSelection::isSelected);
private static final ScreenTarget BEAST_TAB_ICON = ScreenTarget.of(TemplatesEnum.BEAST_SEARCH_ICON);
private static final ScreenTarget REWARD_DETAILS_ICON =
        ScreenTarget.of(TemplatesEnum.POLAR_TERROR_TAB_MAGNIFYING_GLASS_ICON);
private static final ScreenTarget RALLY_BUTTON = ScreenTarget.of(TemplatesEnum.RALLY_BUTTON);
private static final ScreenTarget HOLD_RALLY_BUTTON = ScreenTarget.of(TemplatesEnum.RALLY_HOLD_BUTTON);
private static final ScreenTarget DEPLOY_BUTTON = ScreenTarget.of(TemplatesEnum.DEPLOY_BUTTON);
private static final ScreenTarget WORLD_ANCHOR = ScreenTarget.of(TemplatesEnum.GAME_HOME_WORLD);
private static final ScreenTarget STAMINA_USE_BUTTON = ScreenTarget.within(
        TemplatesEnum.STAMINA_ITEM_USE_BUTTON, CommonGameAreas.STAMINA_DIALOG_USE_BUTTON, 85);

// Loaded from STAMINA_RESERVE_INT in hydrateConfiguration(): the reserve kept back
// for Intel/Rally (minStaminaLevel) and the level to regen back up to (refreshStaminaLevel).
private int refreshStaminaLevel = DEFAULT_STAMINA_RESERVE + 50;

private int minStaminaLevel = DEFAULT_STAMINA_RESERVE;

private final DailyTaskRepository iDailyTaskRepository = DailyTaskRepository.getRepository();

private final TaskManagementService taskManagementService = TaskManagementService.shared();

private static final Map<Long, List<PolarRally>> activeRallies = new ConcurrentHashMap<>();
// The player can win special rewards by hand too, so a remembered count is trusted only for a while.
private static final Duration REWARD_COUNT_TRUSTED_FOR = Duration.ofMinutes(30);
private static final Map<Long, RememberedRewards> rememberedRewards = new ConcurrentHashMap<>();

private int polarTerrorLevel;

// When set, the configured level is ignored and the selector is driven to whatever ceiling the
// server currently offers, so a newly unlocked polar level needs no config change.
private boolean huntHighestLevel;

// Read off the Hold-a-rally dialog of the rally currently being launched.
private int rallySetTimeSeconds = DEFAULT_RALLY_SET_TIME_SECONDS;

private boolean limitedHunting;

private int maxMarches;

private boolean oneTroop;

// The game keeps the selected level while the task hunts, so one confirmed reading serves the visit.
private boolean levelConfirmed;

private boolean useStaminaItems;

private int staminaItemReserve;

private PolarTerrorExpertBonusState configuredExpertBonusState;

private PolarTerrorExpertBonusState effectiveExpertBonusState;

private boolean rewardDetailsLayoutResolved;

private String specialRewardsFailureSnapshot;

// This exists only for one task visit; rememberedRewards carries the count to the next ones for a while.
private PolarSpecialRewardsBudget specialRewardsBudget = new PolarSpecialRewardsBudget();
private boolean rewardCountIsRemembered;

private record RememberedRewards(int remaining, LocalDateTime validUntil) { }

public PolarTerrorHuntingRoutine(AccountDescriptor profile, TpDailyTaskEnum tpTask) {
        super(profile, tpTask);
    }

    private enum RallyLaunchOutcome {
        SUCCESS,
        BEAR_TRAP_PROTECTED,
        SEARCH_FAILED,
        NO_SPECIAL_REWARDS,
        RALLY_BUTTON_MISSING,
        HOLD_RALLY_MISSING,
        FLAG_NOT_AVAILABLE,
        FLAG_HEROES_OUT,
        ONE_TROOP_NOT_CONFIRMED,
        DEPLOY_NOT_FOUND,
        DEPLOY_NOT_CONFIRMED,
        TARGET_ALREADY_TAKEN,
        MARCH_QUEUE_FULL,
        NO_TROOPS_AVAILABLE,
        STAMINA_ITEMS_DISABLED,
        STAMINA_ITEMS_INSUFFICIENT,
        STAMINA_REFILL_FAILED
    }

private record RallyLaunchResult(RallyLaunchOutcome outcome, String detail) {
        boolean success() {
            return outcome == RallyLaunchOutcome.SUCCESS;
        }
    }

@Override
    protected void execute() {

        hydrateConfiguration();

        if (eventHelper.isBearRunning()) {
            LocalDateTime rescheduleTo = LocalDateTime.now().plusMinutes(30);
            logInfo(routineLogPolarTerrorHuntingLine("Bear Hunt is running, planning next run for " + rescheduleTo));
            reschedule(rescheduleTo);
            return;
        }

        if (profile.getConfig(ConfigurationKeyEnum.INTEL_BOOL, Boolean.class)
                && profile.getConfig(ConfigurationKeyEnum.POLAR_TERROR_ENABLED_BOOL, Boolean.class)
                && taskManagementService.lookupTaskState(profile.getId(), TpDailyTaskEnum.INTEL.getId()).isScheduled()) {

            DailyTask intel = iDailyTaskRepository.findByAccountIdAndTaskType(profile.getId(), TpDailyTaskEnum.INTEL);
            if (isIntelDueSoon(intel, LocalDateTime.now())) {
                reschedule(LocalDateTime.now().plusMinutes(5));
                logWarning(routineLogPolarTerrorHuntingLine("Intel task is scheduled to run soon. Planning next run Polar Hunt to run 5 min after intel."));
                return;
            }
        }

        logInfo(routineLogPolarTerrorHuntingLine(String.format(
                "Configuration: level=%s mode=%s marches=%d oneTroop=%s staminaReserve=%d useStaminaItems=%s itemReserve=%d",
                huntHighestLevel ? "highest available" : Integer.toString(polarTerrorLevel),
                limitedHunting
                        ? PolarTerrorMode.SPECIAL_REWARDS.getDisplayName()
                        : PolarTerrorMode.UNLIMITED.getDisplayName(),
                maxMarches,
                oneTroop,
                minStaminaLevel,
                useStaminaItems,
                staminaItemReserve)));

        List<PolarRally> rallies = ralliesPossiblyOut();
        boolean queueRead = false;
        long idleSlots = 0;
        List<MarchSlotState> marchQueue = List.of();
        Set<String> flagsOut = new HashSet<>();

        while (rallies.size() < maxMarches || !queueRead) {

            if (rallies.size() < maxMarches && !staminaCouldSupportRally())
                return;

            // One reading serves the visit. Should another march take a counted slot, Rally answers
            // with the queue-full popup.
            if (idleSlots == 0) {
                marchQueue = marchHelper.readMarchQueue();
                queueRead = true;
                rallies = PolarRally.stillOut(rallies, marchQueue, LocalDateTime.now());
                activeRallies.put(profile.getId(), rallies);
                idleSlots = marchQueue.stream().filter(MarchSlotState::isIdle).count();
                logMarches(rallies, marchQueue);
                if (rallies.size() >= maxMarches) {
                    break;
                }
                if (idleSlots == 0) {
                    LocalDateTime retryAt = resolveNoSlotRetry(marchQueue);
                    logInfo(routineLogPolarTerrorHuntingLine(String.format(
                            "Zero marches available, %d rallies out. Planning next run at %s.",
                            rallies.size(),
                            GameTimeUtils.formatCountdown(retryAt))));
                    reschedule(retryAt);
                    return;
                }
            }

            if (!ensureStaminaForRally())
                return;

            // A later rally can come home first, and its heroes are the ones that are free again.
            OptionalInt freeMarch = lowestFreeMarchNumber(rallies, flagsOut);
            if (freeMarch.isEmpty()) {
                break;
            }
            int marchNumber = freeMarch.getAsInt();
            String flagString = flagOfMarch(marchNumber);

            boolean useFlag = false;
            int currentFlagNumber = 0;

            if (flagString != null && !flagString.trim().equals("No Flag")) {
                try {
                    currentFlagNumber = Integer.parseInt(flagString.trim());
                    useFlag = true;
                } catch (NumberFormatException e) {
                    logWarning(routineLogPolarTerrorHuntingLine("Invalid flag number in config: " + flagString + " for march " + marchNumber));
                }
            }

            logInfo(routineLogPolarTerrorHuntingLine("Launching rally " + marchNumber + " of " + maxMarches +
                    (useFlag ? " with flag #" + currentFlagNumber : " (Equalize fallback)")));

            RallyLaunchResult result = launchSingleRallyFlow(
                    polarTerrorLevel, marchNumber, useFlag, currentFlagNumber, limitedHunting);

            // Cancelling costs no stamina and the search hands out a different creature, so the
            // cheapest answer to a contested target is to look again right away.
            for (int attempt = 1; attempt <= TARGET_TAKEN_MAX_RETRIES
                    && result.outcome() == RallyLaunchOutcome.TARGET_ALREADY_TAKEN; attempt++) {
                logInfo(routineLogPolarTerrorHuntingLine(String.format(
                        "Target was taken by another player; searching for a different polar terror (retry %d/%d)",
                        attempt, TARGET_TAKEN_MAX_RETRIES)));
                result = launchSingleRallyFlow(
                        polarTerrorLevel, marchNumber, useFlag, currentFlagNumber, false);
            }

            if (result.outcome() == RallyLaunchOutcome.NO_SPECIAL_REWARDS) {
                logInfo(routineLogPolarTerrorHuntingLine(
                        "Zero special rewards left. Planning next run after daily reset."));
                reschedule(GameTimeUtils.dailyResetTime().plusMinutes(30));
                return;
            }

            if (result.outcome() == RallyLaunchOutcome.TARGET_ALREADY_TAKEN) {
                logInfo(routineLogPolarTerrorHuntingLine(String.format(
                        "Every target was contested after %d retries. Searching again in %d min.",
                        TARGET_TAKEN_MAX_RETRIES, TARGET_TAKEN_RETRY_MINUTES)));
                reschedule(LocalDateTime.now().plusMinutes(TARGET_TAKEN_RETRY_MINUTES));
                return;
            }

            if (result.outcome() == RallyLaunchOutcome.MARCH_QUEUE_FULL) {
                logInfo(routineLogPolarTerrorHuntingLine("March queue popup detected after Rally. Waiting for a march slot to return."));
                reschedule(LocalDateTime.now().plusMinutes(UNKNOWN_MARCH_RETRY_MINUTES));
                return;
            }

            if (result.outcome() == RallyLaunchOutcome.FLAG_HEROES_OUT) {
                // Equalize may have sent these heroes with another rally; the other slots need not wait for them.
                flagsOut.add(flagString);
                if (lowestFreeMarchNumber(rallies, flagsOut).isPresent()) {
                    logInfo(routineLogPolarTerrorHuntingLine(result.detail() + ". Trying the next slot."));
                    // The formation screen is still open, and the stamina check needs the map.
                    navigationHelper.ensureCorrectScreenLocation(getRequiredStartLocation());
                    continue;
                }
                LocalDateTime retryAt = nextLookAtRallies().orElse(retryForUntrackedMarch(marchQueue));
                logInfo(routineLogPolarTerrorHuntingLine(result.detail()
                        + ". Planning next run at " + GameTimeUtils.formatCountdown(retryAt) + "."));
                reschedule(retryAt);
                return;
            }

            if (result.outcome() == RallyLaunchOutcome.BEAR_TRAP_PROTECTED) {
                return;
            }

            if (result.outcome() == RallyLaunchOutcome.STAMINA_ITEMS_INSUFFICIENT) {
                logInfo(routineLogPolarTerrorHuntingLine(
                        "Confirmed usable stamina items cannot fund the rally; waiting for regeneration."));
                rescheduleForStaminaRegen();
                return;
            }

            if (!result.success()) {
                LocalDateTime retryAt = LocalDateTime.now().plusMinutes(RALLY_FAILURE_RETRY_MINUTES);
                String snapshot = specialRewardsFailureSnapshot != null
                        ? specialRewardsFailureSnapshot
                        : TaskDiagnosticSnapshots.capture(
                                emuManager, EMULATOR_NUMBER, "polarterror", failureSnapshotType(result.outcome()));
                logWarning(routineLogPolarTerrorHuntingLine(String.format(
                        "Rally attempt %d/%d result=%s detail=%s. Planning next run at %s; %s.",
                        marchNumber,
                        maxMarches,
                        result.outcome(),
                        result.detail(),
                        retryAt.format(DATETIME_FORMATTER),
                        snapshot)));
                reschedule(retryAt);
                return;
            }

            rallies = ralliesPossiblyOut();
            idleSlots--;
            if (limitedHunting) {
                int remainingRewards = specialRewardsBudget.consumeConfirmedRally();
                logInfo(routineLogPolarTerrorHuntingLine(
                        "Special rewards visit budget: " + remainingRewards + " left after confirmed rally"));
                rememberedRewards.computeIfPresent(profile.getId(), (id, rewards) -> remainingRewards == 0
                        ? null : new RememberedRewards(remainingRewards, rewards.validUntil()));
                if (remainingRewards == 0 && rewardCountIsRemembered) {
                    // A lost rally keeps its special reward, so the game's own counter ends the day.
                    LocalDateTime recheckAt = ralliesPossiblyOut().stream().map(PolarRally::latestRelease)
                            .max(Comparator.naturalOrder()).orElseThrow();
                    logInfo(routineLogPolarTerrorHuntingLine(
                            "Remembered special rewards are used up. Checking the counter in the game at "
                                    + GameTimeUtils.formatCountdown(recheckAt) + "."));
                    reschedule(recheckAt);
                    return;
                }
                if (remainingRewards == 0) {
                    logInfo(routineLogPolarTerrorHuntingLine(
                            "Special rewards visit budget is exhausted after a confirmed rally. Planning next run after daily reset."));
                    reschedule(GameTimeUtils.dailyResetTime().plusMinutes(30));
                    return;
                }
            }
            logInfo(routineLogPolarTerrorHuntingLine("Rally #" + marchNumber + " deployed finished cleanly. Current stamina: "
                    + staminaHelper.getCurrentStamina()));
            if (rallies.size() < maxMarches && idleSlots == 0) {
                sleepTask(MARCH_QUEUE_UPDATE_MS);
            }
        }

        LocalDateTime nextRun = nextLookAtRallies().orElse(LocalDateTime.now().plusMinutes(15));

        // Waking when the march returns but the next rally is still unaffordable burns a profile
        // switch for nothing. Items can close that gap on the spot, regeneration cannot.
        if (!useStaminaItems && staminaHelper.getCurrentStamina() < requiredStaminaForRally()) {
            LocalDateTime staminaReadyAt = LocalDateTime.now().plusMinutes(
                    staminaHelper.staminaRegenerationTime(staminaHelper.getCurrentStamina(), refreshStaminaLevel));
            if (staminaReadyAt.isAfter(nextRun)) {
                LocalDateTime marchReadyAt = nextRun;
                logInfo(routineLogPolarTerrorHuntingLine(String.format(
                        "Stamina runs out before the march returns; delaying the next run from %s to %s",
                        GameTimeUtils.formatCountdown(nextRun),
                        GameTimeUtils.formatCountdown(staminaReadyAt))));
                nextRun = staminaReadyAt;
                deferForStamina(requiredStaminaForRally(), refreshStaminaLevel, nextRun, marchReadyAt);
            }
        }

        reschedule(nextRun);
        logInfo(routineLogPolarTerrorHuntingLine(String.format(
                "%d of %d configured rallies are out. Planning next run at %s.",
                rallies.size(),
                maxMarches,
                GameTimeUtils.formatCountdown(nextRun))));
    }

static boolean isIntelDueSoon(DailyTask intel, LocalDateTime now) {
        return intel != null && intel.getScheduledAt() != null
                && ChronoUnit.MINUTES.between(now, intel.getScheduledAt()) < 5;
}

@Override
    protected LaunchPoint getRequiredStartLocation() {
        return LaunchPoint.WORLD;
    }

@Override
    protected boolean consumesStamina() {
        return true;
    }

private String routineLogPolarTerrorHuntingLine(String note) {
        return "PolarTerrorHuntingRoutine | " + note;
    }

private List<PolarRally> ralliesPossiblyOut() {
        LocalDateTime now = LocalDateTime.now();
        return activeRallies.getOrDefault(profile.getId(), List.of()).stream()
                .filter(rally -> rally.latestRelease().isAfter(now))
                .toList();
    }

private Optional<LocalDateTime> nextLookAtRallies() {
        return ralliesPossiblyOut().stream().map(PolarRally::nextLook).min(Comparator.naturalOrder());
    }

private OptionalInt lowestFreeMarchNumber(List<PolarRally> rallies, Set<String> flagsOut) {
        return IntStream.rangeClosed(1, maxMarches)
                .filter(number -> rallies.stream().noneMatch(rally -> rally.marchNumber() == number))
                .filter(number -> !flagsOut.contains(flagOfMarch(number)))
                .findFirst();
    }

private String flagOfMarch(int marchNumber) {
        return profile.getConfig(
                ConfigurationKeyEnum.valueOf("POLAR_TERROR_MARCH_" + marchNumber + "_FLAG_STRING"), String.class);
    }

private void logMarches(List<PolarRally> rallies, List<MarchSlotState> marchQueue) {
        Map<MarchSlotAvailability, Long> rows = marchQueue.stream()
                .collect(Collectors.groupingBy(MarchSlotState::availability, Collectors.counting()));
        long gathering = marchQueue.stream().filter(MarchSlotState::isGather).count();
        long occupied = rows.getOrDefault(MarchSlotAvailability.OCCUPIED, 0L);
        logInfo(routineLogPolarTerrorHuntingLine(String.format(
                "Marches: polar=%d gathering=%d other=%d free=%d unreadable=%d",
                rallies.size(), gathering, Math.max(0, occupied - gathering - rallies.size()),
                rows.getOrDefault(MarchSlotAvailability.IDLE, 0L),
                rows.getOrDefault(MarchSlotAvailability.UNKNOWN, 0L))));
    }

private RallyLaunchResult launchSingleRallyFlow(int polarLevel, int marchNumber, boolean useFlag, int flagNumber,
                                                boolean checkSpecialRewards) {
        specialRewardsFailureSnapshot = null;
        logInfo(routineLogPolarTerrorHuntingLine(String.format("Opening Polar Terror search: level=%s",
                huntHighestLevel ? "highest available" : Integer.toString(polarLevel))));
        if (!openUpPolarsMenu(polarLevel)) {
            logError(routineLogPolarTerrorHuntingLine("Could not open polars menu."));
            return fail(RallyLaunchOutcome.SEARCH_FAILED, "Polar tab/search result was not verified");
        }

        if (checkSpecialRewards && specialRewardsBudget.requiresInitialRead()) {
            Integer rewardsRemaining = inspectSpecialRewards();
            if (rewardsRemaining == null) {
                return fail(RallyLaunchOutcome.SEARCH_FAILED,
                        "Special rewards could not be checked from the Polar Terror result");
            }
            specialRewardsBudget.recordInitialRead(rewardsRemaining);
            LocalDateTime trustedUntil = LocalDateTime.now().plus(REWARD_COUNT_TRUSTED_FOR);
            LocalDateTime reset = GameTimeUtils.dailyResetTime();
            rememberedRewards.put(profile.getId(), new RememberedRewards(rewardsRemaining,
                    trustedUntil.isBefore(reset) ? trustedUntil : reset));
            logInfo(routineLogPolarTerrorHuntingLine(
                    "Special rewards visit budget initialized: " + rewardsRemaining + " left"));
            if (specialRewardsBudget.isExhausted()) {
                return fail(RallyLaunchOutcome.NO_SPECIAL_REWARDS,
                        "The reward details show zero special rewards left");
            }
            // Closing the details also closes the target, so no earlier Rally button is left behind.
            if (!templateSearchHelper.awaitSettled(SCREEN_TIMEOUT_MS, POLAR_TAB_SELECTED).isSettled()) {
                return fail(RallyLaunchOutcome.SEARCH_FAILED,
                        "The Polar Terror panel did not return after closing the reward details");
            }
            logInfo(routineLogPolarTerrorHuntingLine(
                    "Special rewards remain; searching from the retained Polar Terror panel."));
            tapInside(
                    CommonGameAreas.POLAR_SEARCH_BUTTON.topLeft(),
                    CommonGameAreas.POLAR_SEARCH_BUTTON.bottomRight());
        }

        logInfo(routineLogPolarTerrorHuntingLine("Opening rally dialog"));
        RallyLaunchResult rallyDialog = openUpRallyMenu();
        if (!rallyDialog.success()) {
            logError(routineLogPolarTerrorHuntingLine("Could not open rally menu: " + rallyDialog.detail()));
            return rallyDialog;
        }

        if (useFlag) {
            logInfo(routineLogPolarTerrorHuntingLine("Formation setup: selecting flag #" + flagNumber));
            sleepTask(FLAG_STRIP_SETTLE_MS);
            if (!marchHelper.selectFlag(flagNumber)) {
                String detail = "Configured flag #" + flagNumber + " is unavailable or could not be verified";
                logWarning(routineLogPolarTerrorHuntingLine("Formation setup: " + detail));
                return fail(RallyLaunchOutcome.FLAG_NOT_AVAILABLE, detail);
            }
            logInfo(routineLogPolarTerrorHuntingLine("Formation setup: flag #" + flagNumber + " confirmed"));
        } else {
            logInfo(routineLogPolarTerrorHuntingLine("Formation setup: no flag configured, using Equalize"));
            deploymentHelper.tapEqualize();
        }
        sleepTask(LINEUP_CHANGE_SETTLE_MS);
        if (useFlag && marchHelper.areFormationHeroesOut(flagNumber)) {
            return fail(RallyLaunchOutcome.FLAG_HEROES_OUT,
                    "Heroes of flag #" + flagNumber + " are still marching, so nothing was sent");
        }

        ScreenMatch lineup = templateSearchHelper.awaitSettled(
                SCREEN_TIMEOUT_MS, DeploymentHelper.NO_TROOPS_NOTICE, DEPLOY_BUTTON);
        if (lineup.shows(TemplatesEnum.RALLY_TROOP_TRAINING_BUTTON)) {
            return fail(RallyLaunchOutcome.NO_TROOPS_AVAILABLE,
                    "The formation screen offers Troop Training, so there are no troops to send");
        }

        if (!lineup.isSettled()) {
            return deployNotFound();
        }

        if (oneTroop) {
            if (!deploymentHelper.keepOneTroop()) {
                return fail(RallyLaunchOutcome.ONE_TROOP_NOT_CONFIRMED,
                        "The lineup could not be reduced to one troop, so nothing was sent");
            }
            sleepTask(LINEUP_CHANGE_SETTLE_MS);
        }

        var deployment = deploymentHelper.readScreen(MAX_POLAR_RALLY_STAMINA_COST);
        long travelTimeSeconds = deployment.travelTimeSeconds();
        int rallyStaminaCost = deployment.staminaCost();

        ImageSearchResultData deploy = templateSearchHelper.locatePattern(
                TemplatesEnum.DEPLOY_BUTTON,
                SearchConfigConstants.SINGLE_WITH_RETRIES);
        if (!deploy.isFound()) {
            return deployNotFound();
        }

        if (deploymentHelper.isDeployCostRed()) {
            if (!useStaminaItems) {
                String detail = "Deploy stamina cost is red and stamina item use is disabled";
                logWarning(routineLogPolarTerrorHuntingLine("Stamina gate: " + detail));
                return fail(RallyLaunchOutcome.STAMINA_ITEMS_DISABLED, detail);
            }

            logInfo(routineLogPolarTerrorHuntingLine("Stamina gate: pressing Deploy to open the obtain-more dialog"));
            tapInside(deploy);
            if (!templateSearchHelper.awaitSettled(SCREEN_TIMEOUT_MS, STAMINA_USE_BUTTON).isSettled()) {
                return fail(RallyLaunchOutcome.STAMINA_REFILL_FAILED,
                        "The obtain-more dialog with its Use button did not appear");
            }

            StaminaTopUpResult refill = staminaHelper.refillFromOpenDialog(
                    rallyStaminaCost, staminaItemReserve);
            if (!refill.successful()) {
                RallyLaunchOutcome outcome = refill.confirmedItemShortage()
                        ? RallyLaunchOutcome.STAMINA_ITEMS_INSUFFICIENT
                        : RallyLaunchOutcome.STAMINA_REFILL_FAILED;
                return fail(outcome, "Stamina refill ended with " + refill.status());
            }

            deploy = templateSearchHelper.locatePattern(
                    TemplatesEnum.DEPLOY_BUTTON,
                    SearchConfigConstants.SINGLE_WITH_RETRIES);
            if (!deploy.isFound()) {
                return fail(RallyLaunchOutcome.STAMINA_REFILL_FAILED, "Deploy button not restored after stamina refill");
            }
        }

        logInfo(routineLogPolarTerrorHuntingLine(String.format(
                "Deployment decision: Deploy found at %s score=%.2f; pressing",
                deploy.getPoint(), deploy.getMatchScore())));
        if (deferIfBearTrapBlocksRallyStart()) {
            return fail(RallyLaunchOutcome.BEAR_TRAP_PROTECTED,
                    "Bear Trap protection became active before deployment");
        }
        tapInside(deploy);

        // World counts only on a frame without Deploy, and has to hold for a second frame.
        ScreenMatch result = templateSearchHelper.awaitSettled(DEPLOY_RESULT_TIMEOUT_MS,
                DeploymentHelper.SAME_TARGET_DIALOG, DEPLOY_BUTTON.leaving(), WORLD_ANCHOR);
        if (result.shows(TemplatesEnum.TROOPS_ALREADY_MARCHING)) {
            leaveSameTargetDialog();
            return fail(RallyLaunchOutcome.TARGET_ALREADY_TAKEN,
                    "Another player's troops are already marching toward this target; the rally was cancelled");
        }
        if (result.lastSaw(TemplatesEnum.DEPLOY_BUTTON)) {
            logWarning(routineLogPolarTerrorHuntingLine(
                    "Deployment result: Deploy still visible; rally not confirmed"));
            return fail(RallyLaunchOutcome.DEPLOY_NOT_CONFIRMED,
                    "Deploy button remained visible after pressing; likely blocked by stamina, troops, march slot, or formation validation");
        }
        if (!result.shows(TemplatesEnum.GAME_HOME_WORLD)) {
            logWarning(routineLogPolarTerrorHuntingLine(
                    "Deployment result: Deploy disappeared but World anchor was not verified; not treating this as a confirmed rally"));
            return fail(RallyLaunchOutcome.DEPLOY_NOT_CONFIRMED,
                    "Deploy disappeared, but the routine could not verify that the game returned to World");
        }

        logInfo(routineLogPolarTerrorHuntingLine("Deployment result: World verified after Deploy; treating rally as started"));

        staminaHelper.subtractStamina(rallyStaminaCost, true);

        PolarRally rally = PolarRally.launched(marchNumber, LocalDateTime.now(),
                Duration.ofSeconds(rallySetTimeSeconds),
                travelTimeSeconds > 0 ? Duration.ofSeconds(travelTimeSeconds) : null, oneTroop);
        List<PolarRally> rallies = new ArrayList<>(ralliesPossiblyOut());
        rallies.add(rally);
        activeRallies.put(profile.getId(), List.copyOf(rallies));
        logInfo(routineLogPolarTerrorHuntingLine(String.format(
                "Rally tracked: nextLook=%s latestReturn=%s setSeconds=%d travelSeconds=%s staminaCost=%d",
                GameTimeUtils.formatCountdown(rally.nextLook()),
                GameTimeUtils.formatCountdown(rally.latestRelease()),
                rallySetTimeSeconds,
                travelTimeSeconds > 0 ? Long.toString(travelTimeSeconds) : "unreadable",
                rallyStaminaCost)));

        return ok("Rally deployed and World anchor verified");
    }

// Backing out of the confirmation returns to the formation screen, from where one more back press
// reaches World. Neither stamina nor a march slot has been spent at that point.
// The second press is sent only from a recognized formation screen.
private void leaveSameTargetDialog() {
        pressBack();
        ScreenMatch behindDialog = templateSearchHelper.awaitSettled(SCREEN_TIMEOUT_MS,
                DeploymentHelper.SAME_TARGET_DIALOG.leaving(), DEPLOY_BUTTON, WORLD_ANCHOR);
        if (behindDialog.shows(TemplatesEnum.DEPLOY_BUTTON)) {
            pressBack();
            behindDialog = templateSearchHelper.awaitSettled(
                    SCREEN_TIMEOUT_MS, DEPLOY_BUTTON.leaving(), WORLD_ANCHOR);
        }
        if (!behindDialog.shows(TemplatesEnum.GAME_HOME_WORLD)) {
            logWarning(routineLogPolarTerrorHuntingLine(
                    "World anchor not verified after cancelling; the next search re-navigates"));
        }
    }

private RallyLaunchResult deployNotFound() {
        String detail = "Deploy button not found after formation setup; known causes: no troops, flag locked, autojoin consumed the march slot, or unexpected formation screen";
        logWarning(routineLogPolarTerrorHuntingLine("Deployment decision: " + detail));
        return fail(RallyLaunchOutcome.DEPLOY_NOT_FOUND, detail);
    }

// Picks the next useful wake-up when every march slot is busy. Rallies this routine launched itself
// name their next look; the panel contributes exact returning countdowns or conservative recheck
// hints for gather, rally, attack, and stationed rows.
private LocalDateTime resolveNoSlotRetry(List<MarchSlotState> marchQueue) {
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime earliest = nextLookAtRallies().orElse(null);

        LocalDateTime panelEstimate = MarchSlotAvailabilityEstimator
                .estimateEarliestCheckAt(marchQueue, now, MARCH_SLOT_ESTIMATE_SETTINGS)
                .orElse(null);
        if (panelEstimate != null && (earliest == null || panelEstimate.isBefore(earliest))) {
            earliest = panelEstimate;
        }

        if (earliest == null) {
            logInfo(routineLogPolarTerrorHuntingLine(
                    "March queue has no usable wake-up estimate; rechecking in "
                            + STATIONED_MARCH_RETRY_MINUTES + " min"));
            earliest = now.plusMinutes(STATIONED_MARCH_RETRY_MINUTES);
        }

        LocalDateTime floor = now.plusSeconds(MIN_RETRY_SECONDS);
        return earliest.isBefore(floor) ? floor : earliest;
    }

/** After a restart the rally that holds the heroes is not tracked, but its row still has a countdown. */
private LocalDateTime retryForUntrackedMarch(List<MarchSlotState> marchQueue) {
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime usualRetry = now.plusMinutes(RALLY_FAILURE_RETRY_MINUTES);
        List<MarchSlotState> timedMarches = marchQueue.stream()
                .filter(march -> !march.isIdle() && march.countdown() != null).toList();
        return MarchSlotAvailabilityEstimator
                .estimateEarliestCheckAt(timedMarches, now, MARCH_SLOT_ESTIMATE_SETTINGS)
                .map(estimate -> estimate.isBefore(now.plusSeconds(MIN_RETRY_SECONDS))
                        ? now.plusSeconds(MIN_RETRY_SECONDS) : estimate)
                .filter(usualRetry::isAfter).orElse(usualRetry);
    }

private int requiredStaminaForRally() {
        return minStaminaLevel + MAX_POLAR_RALLY_STAMINA_COST;
    }

// Regeneration is waited out up to the refresh level rather than the bare minimum, so one long nap
// covers two rallies instead of waking for each.
private void rescheduleForStaminaRegen() {
        int current = staminaHelper.getCurrentStamina();
        int waitMinutes = staminaHelper.staminaRegenerationTime(current, refreshStaminaLevel);
        LocalDateTime retryAt = LocalDateTime.now().plusMinutes(waitMinutes);
        logInfo(routineLogPolarTerrorHuntingLine(String.format(
                "Stamina gate: waiting %d min for regeneration from %d to %d",
                waitMinutes, current, refreshStaminaLevel)));
        deferForStamina(requiredStaminaForRally(), refreshStaminaLevel, retryAt);
    }

private void rescheduleForStaminaTopUpRetry(StaminaTopUpResult result) {
        LocalDateTime retryAt = LocalDateTime.now().plusMinutes(STAMINA_TOP_UP_RETRY_MINUTES);
        logWarning(routineLogPolarTerrorHuntingLine(String.format(
                "Stamina gate: top-up ended with %s; retrying UI/OCR in %d min at %s",
                result.status(), STAMINA_TOP_UP_RETRY_MINUTES, GameTimeUtils.formatCountdown(retryAt))));
        reschedule(retryAt);
    }

// Cheap in-memory guard before any navigation: when items cannot bridge the gap, opening the march
// panel only to discover the rally is unaffordable wastes a wake-up and a profile switch.
private boolean staminaCouldSupportRally() {
        if (useStaminaItems || staminaHelper.getCurrentStamina() >= requiredStaminaForRally())
            return true;

        rescheduleForStaminaRegen();
        return false;
    }

// A rally must not push stamina below the configured reserve, which is held back for Intel and
// rallies. With stamina items enabled the shortfall is topped up from the profile's Obtain-more
// dialog instead of waiting out the regeneration, so reserve and item usage stop contradicting.
private boolean ensureStaminaForRally() {
        int required = requiredStaminaForRally();
        staminaHelper.syncWithHudNumber();
        int current = staminaHelper.getCurrentStamina();
        if (current >= required)
            return true;

        logInfo(routineLogPolarTerrorHuntingLine(String.format(
                "Stamina gate: current=%d required=%d (reserve %d + rally %d) useItems=%s",
                current, required, minStaminaLevel, MAX_POLAR_RALLY_STAMINA_COST, useStaminaItems)));

        if (useStaminaItems) {
            StaminaTopUpResult result = staminaHelper.topUpFromHud(required, staminaItemReserve);
            switch (PolarStaminaTopUpPolicy.decide(result)) {
                case CONTINUE:
                    return true;
                case RETRY_SOON:
                    rescheduleForStaminaTopUpRetry(result);
                    return false;
                case WAIT_FOR_REGENERATION:
                    break;
            }
        }

        rescheduleForStaminaRegen();
        return false;
    }

private void hydrateConfiguration() {
        Integer configuredLevel = profile.getConfig(ConfigurationKeyEnum.POLAR_TERROR_LEVEL_INT, Integer.class);
        this.polarTerrorLevel = configuredLevel != null ? configuredLevel : MIN_POLAR_LEVEL;

        String mode = profile.getConfig(ConfigurationKeyEnum.POLAR_TERROR_MODE_STRING, String.class);
        this.limitedHunting = PolarTerrorMode.fromStoredValue(mode) == PolarTerrorMode.SPECIAL_REWARDS;

        Integer configuredMarches = profile.getConfig(ConfigurationKeyEnum.POLAR_TERROR_MARCHES_INT, Integer.class);
        this.maxMarches = configuredMarches != null ? configuredMarches : 1;

        Integer configReserve = profile.getConfig(ConfigurationKeyEnum.STAMINA_RESERVE_INT, Integer.class);
        this.minStaminaLevel = (configReserve != null) ? configReserve : DEFAULT_STAMINA_RESERVE;
        this.refreshStaminaLevel = this.minStaminaLevel + 50;

        Boolean configuredOneTroop = profile.getConfig(ConfigurationKeyEnum.POLAR_TERROR_ONE_TROOP_BOOL, Boolean.class);
        this.oneTroop = configuredOneTroop != null && configuredOneTroop;
        this.levelConfirmed = false;

        Boolean configuredUseItems = profile.getConfig(ConfigurationKeyEnum.POLAR_TERROR_USE_STAMINA_ITEMS_BOOL, Boolean.class);
        this.useStaminaItems = configuredUseItems != null && configuredUseItems;

        Integer configuredItemReserve = profile.getConfig(ConfigurationKeyEnum.POLAR_TERROR_STAMINA_ITEM_RESERVE_INT, Integer.class);
        this.staminaItemReserve = configuredItemReserve != null ? Math.max(0, configuredItemReserve) : 0;

        Boolean configuredHighestLevel = profile.getConfig(ConfigurationKeyEnum.POLAR_TERROR_HIGHEST_LEVEL_BOOL, Boolean.class);
        this.huntHighestLevel = configuredHighestLevel != null && configuredHighestLevel;

        String configuredLayout = profile.getConfig(
                ConfigurationKeyEnum.POLAR_TERROR_EXPERT_BONUS_LAYOUT_STRING, String.class);
        this.configuredExpertBonusState = PolarTerrorExpertBonusState.fromStoredValue(configuredLayout);
        this.effectiveExpertBonusState = configuredExpertBonusState;
        this.rewardDetailsLayoutResolved = false;
        this.specialRewardsBudget = new PolarSpecialRewardsBudget();
        RememberedRewards remembered = rememberedRewards.get(profile.getId());
        this.rewardCountIsRemembered = remembered != null && remembered.remaining() > 0
                && remembered.validUntil().isAfter(LocalDateTime.now());
        if (rewardCountIsRemembered) {
            specialRewardsBudget.recordInitialRead(remembered.remaining());
        }

        this.maxMarches = Math.min(6, Math.max(1, this.maxMarches));

        if (huntHighestLevel)
            return;

        if (this.polarTerrorLevel < MIN_POLAR_LEVEL) {
            logWarning(routineLogPolarTerrorHuntingLine("Configured Polar Terror level " + this.polarTerrorLevel
                    + " is below " + MIN_POLAR_LEVEL + ". Using " + MIN_POLAR_LEVEL + "."));
            this.polarTerrorLevel = MIN_POLAR_LEVEL;
        }
        if (this.polarTerrorLevel > MAX_POLAR_LEVEL_LIMIT) {
            logWarning(routineLogPolarTerrorHuntingLine("Configured Polar Terror level " + this.polarTerrorLevel
                    + " is above " + MAX_POLAR_LEVEL_LIMIT + ". Using " + MAX_POLAR_LEVEL_LIMIT + "."));
            this.polarTerrorLevel = MAX_POLAR_LEVEL_LIMIT;
        }
    }

private Integer inspectSpecialRewards() {
        ScreenMatch detailsIcon = templateSearchHelper.awaitSettled(SCREEN_TIMEOUT_MS, REWARD_DETAILS_ICON);
        if (!detailsIcon.isSettled()) {
            return null;
        }

        tapInside(detailsIcon.hit());
        Integer remaining = null;
        if (awaitRewardDetails()) {
            resolveRewardDetailsLayout();
            remaining = searchSpecialRewardsValue(rewardDetailsLayout());
        }
        if (remaining == null) {
            specialRewardsFailureSnapshot = TaskDiagnosticSnapshots.capture(
                    emuManager, EMULATOR_NUMBER, "polarterror", "special-rewards-read-failed");
            logWarning(routineLogPolarTerrorHuntingLine(
                    "Special Rewards could not be read after opening Reward Details; " + specialRewardsFailureSnapshot));
            return null;
        }
        tapNear(CommonGameAreas.POLAR_REWARD_DETAILS_CLOSE);
        return remaining;
    }

// The Expert Bonus probe and the counter each get one look, so the dialog must be drawn first. Both
// layouts show the Special Rewards header in one of two places, or the exhausted label.
private boolean awaitRewardDetails() {
        for (int check = 1; check <= REWARD_DETAILS_CHECKS; check++) {
            if (isSpecialRewardsExhausted()
                    || readSpecialRewardsHeader(CommonGameAreas.POLAR_SPECIAL_REWARDS_WITHOUT_EXPERT_HEADER) != null
                    || readSpecialRewardsHeader(CommonGameAreas.POLAR_SPECIAL_REWARDS_WITH_EXPERT_HEADER) != null) {
                return true;
            }
            if (check < REWARD_DETAILS_CHECKS) {
                sleepTask(REWARD_DETAILS_CHECK_PAUSE_MS);
            }
        }
        return false;
    }

private void resolveRewardDetailsLayout() {
        if (rewardDetailsLayoutResolved || configuredExpertBonusState != PolarTerrorExpertBonusState.NOT_DEFINED) {
            return;
        }

        rewardDetailsLayoutResolved = true;
        String detected = stringHelper.attemptRecognition(
                CommonGameAreas.POLAR_EXPERT_BONUS_HEADER,
                1,
                0L,
                CommonOCRSettings.POLAR_EXPERT_BONUS_SETTINGS,
                text -> text != null && text.toLowerCase(Locale.ROOT).matches(".*expert\\s*bonus.*"),
                String::trim);
        PolarRewardDetailsLayout.Resolution resolution = PolarRewardDetailsLayout.resolve(
                configuredExpertBonusState, detected != null);
        effectiveExpertBonusState = resolution.effectiveState();
        if (!resolution.persistExistence()) {
            logWarning(routineLogPolarTerrorHuntingLine(
                    "Expert Bonus layout probe was inconclusive; using the no-Expert Special Rewards mapping for this run"));
            return;
        }

        if (ConfigService.obtain().writeAccountSetting(
                profile,
                ConfigurationKeyEnum.POLAR_TERROR_EXPERT_BONUS_LAYOUT_STRING,
                PolarTerrorExpertBonusState.EXIST.getDisplayName())) {
            configuredExpertBonusState = PolarTerrorExpertBonusState.EXIST;
            logInfo(routineLogPolarTerrorHuntingLine("Expert Bonus layout confirmed and saved for this profile"));
        } else {
            logWarning(routineLogPolarTerrorHuntingLine(
                    "Expert Bonus layout was recognized but could not be saved; using it for this run"));
        }
    }

private PolarRewardDetailsLayout.Mapping rewardDetailsLayout() {
        return PolarRewardDetailsLayout.resolve(effectiveExpertBonusState, false).mapping();
    }

private Integer searchSpecialRewardsValue(PolarRewardDetailsLayout.Mapping layout) {
        AreaData headerArea = layout == PolarRewardDetailsLayout.Mapping.CONFIRMED_EXPERT_BONUS
                ? CommonGameAreas.POLAR_SPECIAL_REWARDS_WITH_EXPERT_HEADER
                : CommonGameAreas.POLAR_SPECIAL_REWARDS_WITHOUT_EXPERT_HEADER;
        return readVisibleSpecialRewardsCount(headerArea);
    }

private Integer readVisibleSpecialRewardsCount(AreaData headerArea) {
        Integer count = isSpecialRewardsExhausted() ? Integer.valueOf(0) : readSpecialRewardsHeader(headerArea);
        if (count != null) {
            logInfo(routineLogPolarTerrorHuntingLine("Special rewards counter: " + count + " left"));
        }
        return count;
    }

private boolean isSpecialRewardsExhausted() {
        return templateSearchHelper.locatePattern(
                TemplatesEnum.POLAR_TERROR_TAB_SPECIAL_REWARDS,
                SearchConfigConstants.QUICK_SEARCH).isFound();
    }

private Integer readSpecialRewardsHeader(AreaData headerArea) {
        return integerHelper.attemptRecognition(
                headerArea,
                1,
                0L,
                CommonOCRSettings.POLAR_SPECIAL_REWARDS_SETTINGS,
                text -> text != null && text.toLowerCase().matches(SPECIAL_REWARDS_COUNT_PATTERN),
                text -> Integer.parseInt(text.toLowerCase().replaceFirst(SPECIAL_REWARDS_COUNT_PATTERN, "$1")));
    }

private String failureSnapshotType(RallyLaunchOutcome outcome) {
        return "hunt-" + outcome.name().toLowerCase(Locale.ROOT).replace('_', '-');
    }

private boolean openUpPolarsMenu(int polarLevel) {

        ScreenMatch searchTab = null;
        for (int attempt = 1; attempt <= 2 && !showsPolarTab(searchTab); attempt++) {
            navigationHelper.ensureCorrectScreenLocation(getRequiredStartLocation());
            logInfo(routineLogPolarTerrorHuntingLine(String.format(
                    "Search panel attempt %d/2: opening world search area", attempt)));
            tapInside(new PointData(25, 850), new PointData(67, 898));

            // Another tab proves that the panel is open and only the strip position is wrong.
            searchTab = templateSearchHelper.awaitSettled(
                    SEARCH_TAB_TIMEOUT_MS, POLAR_TAB_SELECTED, POLAR_TAB_ICON, BEAST_TAB_ICON);
            for (int i = 0; i < 4 && !showsPolarTab(searchTab); i++) {
                swipe(new PointData(40, 913), new PointData(678, 913));
                searchTab = templateSearchHelper.awaitSettled(SEARCH_TAB_TIMEOUT_MS, POLAR_TAB_ICON);
            }

            // The next attempt or the end of the task normalizes the screen. Back would be blind here:
            // when the panel never opened, it raises the quit-game dialog over World.
            if (!showsPolarTab(searchTab)) {
                logWarning(routineLogPolarTerrorHuntingLine(String.format(
                        "Search panel attempt %d/2: Polar Terror tab not verified", attempt)));
            }
        }

        if (!showsPolarTab(searchTab)) {
            logWarning(routineLogPolarTerrorHuntingLine("Polar Terror tab not found after swiping search tabs"));
            return false;
        }

        // The panel reopens on the tab that was used last.
        boolean isPolarTabOpen = searchTab.meets(POLAR_TAB_SELECTED);
        if (!isPolarTabOpen) {
            tapInside(searchTab.hit());
        }
        // Every creature tab has a level in the same place, so the open tab has to be the Polar one.
        if (!isPolarTabOpen && !templateSearchHelper.awaitSettled(SCREEN_TIMEOUT_MS, POLAR_TAB_SELECTED).isSettled()) {
            logWarning(routineLogPolarTerrorHuntingLine("Polar Terror tab was pressed but its panel did not appear"));
            return false;
        }
        if (polarLevel != -1 && !levelConfirmed) {
            boolean levelSelected;
            if (huntHighestLevel) {
                levelSelected = selectHighestPolarLevel();
            } else {
                if (polarLevel < MIN_POLAR_LEVEL || polarLevel > MAX_POLAR_LEVEL_LIMIT) {
                    logError(routineLogPolarTerrorHuntingLine(String.format("Invalid Polar Terror level configured: %d. Must be between %d and %d.",
                            polarLevel, MIN_POLAR_LEVEL, MAX_POLAR_LEVEL_LIMIT)));
                    return false;
                }
                levelSelected = selectPolarLevel(polarLevel);
            }
            if (!levelSelected) {
                LocalDateTime retryAt = LocalDateTime.now().plusMinutes(5);
                String snapshot = TaskDiagnosticSnapshots.capture(
                        emuManager, EMULATOR_NUMBER, "polarterror", "level-selection");
                logWarning(routineLogPolarTerrorHuntingLine("Level selection was not verified; aborting search and retrying at "
                        + retryAt.format(DATETIME_FORMATTER) + "; " + snapshot + "."));
                reschedule(retryAt);
                return false;
            }
            levelConfirmed = true;
        }

        tapInside(
                CommonGameAreas.POLAR_SEARCH_BUTTON.topLeft(),
                CommonGameAreas.POLAR_SEARCH_BUTTON.bottomRight());
        return true;
    }

private static boolean showsPolarTab(ScreenMatch match) {
        return match != null && match.shows(TemplatesEnum.POLAR_TERROR_SEARCH_ICON);
    }

private RallyLaunchResult openUpRallyMenu() {

        ScreenMatch target = templateSearchHelper.awaitSettled(TARGET_TIMEOUT_MS, RALLY_BUTTON);
        // The search can come back empty right after a kill. Only the open Polar panel is searched again.
        if (!target.isSettled() && templateSearchHelper.awaitSettled(
                EMPTY_SEARCH_CHECK_TIMEOUT_MS, POLAR_TAB_SELECTED).isSettled()) {
            logInfo(routineLogPolarTerrorHuntingLine("The search found no target; searching once more"));
            tapInside(
                    CommonGameAreas.POLAR_SEARCH_BUTTON.topLeft(),
                    CommonGameAreas.POLAR_SEARCH_BUTTON.bottomRight());
            target = templateSearchHelper.awaitSettled(TARGET_TIMEOUT_MS, RALLY_BUTTON);
        }
        ImageSearchResultData rallyButton = target.hit();
        if (!target.isSettled()) {
            return fail(RallyLaunchOutcome.RALLY_BUTTON_MISSING,
                    "Rally button was not found after Polar Terror search; known causes: no target found, locked level, or wrong result screen");
        }

        logInfo(routineLogPolarTerrorHuntingLine(String.format(
                "Rally button found at %s score=%.2f",
                rallyButton.getPoint(), rallyButton.getMatchScore())));
        if (deferIfBearTrapBlocksRallyStart()) {
            return fail(RallyLaunchOutcome.BEAR_TRAP_PROTECTED,
                    "Bear Trap protection became active before opening the rally");
        }
        tapInside(rallyButton);

        ScreenMatch rallyResult = templateSearchHelper.awaitSettled(
                SCREEN_TIMEOUT_MS, DeploymentHelper.MARCH_QUEUE_FULL_POPUP, HOLD_RALLY_BUTTON);
        if (rallyResult.shows(TemplatesEnum.RALLY_MARCH_QUEUE_FULL)) {
            tapNear(CommonGameAreas.RALLY_MARCH_QUEUE_FULL_CLOSE);
            return fail(RallyLaunchOutcome.MARCH_QUEUE_FULL,
                    "March Queue popup opened after pressing Rally; no march slot available for a new rally");
        }
        if (!rallyResult.isSettled()) {
            logWarning(routineLogPolarTerrorHuntingLine("Hold Rally button not found after pressing Rally"));
            return fail(RallyLaunchOutcome.HOLD_RALLY_MISSING,
                    "Hold Rally button was not found after pressing Rally");
        }

        rallySetTimeSeconds = deploymentHelper.readRallySetTimeSeconds(DEFAULT_RALLY_SET_TIME_SECONDS);
        tapInside(rallyResult.hit());
        if (!templateSearchHelper.awaitSettled(SCREEN_TIMEOUT_MS, DeploymentHelper.NO_TROOPS_NOTICE,
                DEPLOY_BUTTON, DeploymentHelper.EQUALIZE_BUTTON).isSettled()) {
            return fail(RallyLaunchOutcome.DEPLOY_NOT_FOUND,
                    "The formation screen did not appear after pressing Hold Rally");
        }
        return ok("Hold Rally opened formation screen");
    }

// Drives the selector against its ceiling instead of trusting a hard-coded maximum, so a server that
// unlocks a new polar level needs no config change. A level that stops rising marks the top.
private boolean selectHighestPolarLevel() {
        Integer currentLevel = readPolarLevelSelection();
        if (currentLevel == null) {
            logWarning(routineLogPolarTerrorHuntingLine(
                    "Level selector: OCR unreadable; cannot determine the highest level, keeping the current selection"));
            return false;
        }

        for (int attempt = 1; attempt <= LEVEL_SELECTOR_MAX_ADJUSTMENTS; attempt++) {
            tapInside(LEVEL_PLUS_BUTTON, LEVEL_PLUS_BUTTON, LEVEL_SELECTOR_SWEEP_TAPS, 40);
            sleepTask(LEVEL_CHANGE_SETTLE_MS);

            Integer updatedLevel = readPolarLevelSelection();
            if (updatedLevel == null) {
                logWarning(routineLogPolarTerrorHuntingLine(
                        "Level selector: post-sweep OCR unreadable; continuing at level " + currentLevel));
                return false;
            }
            if (updatedLevel.equals(currentLevel)) {
                logInfo(routineLogPolarTerrorHuntingLine("Level selector: highest selectable level is " + currentLevel));
                polarTerrorLevel = currentLevel;
                return true;
            }
            currentLevel = updatedLevel;
        }

        logWarning(routineLogPolarTerrorHuntingLine(String.format(
                "Level selector: level still rising after %d sweeps; continuing at %d",
                LEVEL_SELECTOR_MAX_ADJUSTMENTS, currentLevel)));
        polarTerrorLevel = currentLevel;
        return true;
    }

// Steers the selector by reading the level back after every adjustment. The lowest selectable level
// is not always 1 - older profiles start at 4 - so counting taps from an assumed floor would land on
// the wrong level. A level that refuses to move marks the end of the selector's range.
private boolean selectPolarLevel(int polarLevel) {
        Integer currentLevel = readPolarLevelSelection();
        if (currentLevel == null) {
            logWarning(routineLogPolarTerrorHuntingLine(
                    "Level selector: OCR unreadable; resetting to the selector minimum before retrying"));
            tapInside(LEVEL_MINUS_BUTTON, LEVEL_MINUS_BUTTON, LEVEL_SELECTOR_SWEEP_TAPS, 40);
            sleepTask(LEVEL_CHANGE_SETTLE_MS);
            currentLevel = readPolarLevelSelection();
        }
        if (currentLevel == null) {
            logWarning(routineLogPolarTerrorHuntingLine(
                    "Level selector: still unreadable; hunting at the selector minimum, which is the safest target"));
            return false;
        }

        for (int attempt = 1; attempt <= LEVEL_SELECTOR_MAX_ADJUSTMENTS && currentLevel != polarLevel; attempt++) {
            int delta = polarLevel - currentLevel;
            PointData button = delta > 0 ? LEVEL_PLUS_BUTTON : LEVEL_MINUS_BUTTON;
            logInfo(routineLogPolarTerrorHuntingLine(String.format(
                    "Level selector: current=%d target=%d; adjusting with %d %s tap(s)",
                    currentLevel, polarLevel, Math.abs(delta), delta > 0 ? "plus" : "minus")));
            tapInside(button, button, Math.abs(delta), 60);
            sleepTask(LEVEL_CHANGE_SETTLE_MS);

            Integer updatedLevel = readPolarLevelSelection();
            if (updatedLevel == null) {
                logWarning(routineLogPolarTerrorHuntingLine(
                        "Level selector: post-adjustment OCR unreadable; continuing with the selected UI state"));
                return false;
            }
            if (updatedLevel.equals(currentLevel)) {
                logWarning(routineLogPolarTerrorHuntingLine(String.format(
                        "Level selector: stuck at %d while aiming for %d; this profile cannot select that level",
                        currentLevel, polarLevel)));
                return false;
            }
            currentLevel = updatedLevel;
        }

        if (currentLevel == polarLevel) {
            logInfo(routineLogPolarTerrorHuntingLine("Level selector: confirmed level " + polarLevel));
            polarTerrorLevel = polarLevel;
            return true;
        } else {
            logWarning(routineLogPolarTerrorHuntingLine(String.format(
                    "Level selector: settled at %d instead of %d after %d adjustments",
                    currentLevel, polarLevel, LEVEL_SELECTOR_MAX_ADJUSTMENTS)));
            return false;
        }
    }

private Integer readPolarLevelSelection() {
        return integerHelper.attemptRecognition(
                CommonGameAreas.POLAR_LEVEL_DISPLAY.topLeft(),
                CommonGameAreas.POLAR_LEVEL_DISPLAY.bottomRight(),
                2,
                100L,
                CommonOCRSettings.POLAR_LEVEL_SETTINGS,
                text -> text != null && text.matches(".*\\d+.*"),
                text -> {
                    String digits = text.replaceAll("\\D+", "");
                    return digits.isBlank() ? null : Integer.parseInt(digits);
                });
    }

private RallyLaunchResult ok(String detail) {
        return new RallyLaunchResult(RallyLaunchOutcome.SUCCESS, detail);
    }

private RallyLaunchResult fail(RallyLaunchOutcome outcome, String detail) {
        return new RallyLaunchResult(outcome, detail);
    }
}
