package dev.frostguard.engine.helper;

import dev.frostguard.api.configs.TemplatesEnum;
import dev.frostguard.api.domain.AccountDescriptor;
import dev.frostguard.api.domain.AreaData;
import dev.frostguard.api.domain.ImageSearchResultData;
import dev.frostguard.api.domain.RawImageData;
import dev.frostguard.engine.emulator.EmulatorController;
import dev.frostguard.engine.helper.TemplateSearchHelper.ScreenTarget;
import dev.frostguard.engine.input.TapInteractionService;
import dev.frostguard.engine.input.TapJitterPolicy;
import dev.frostguard.engine.nav.CommonGameAreas;
import dev.frostguard.engine.nav.CommonOCRSettings;
import dev.frostguard.vision.color.GameColors;
import dev.frostguard.vision.color.PixelStats;
import dev.frostguard.vision.convert.GameTimeUtils;
import dev.frostguard.vision.logging.ProfileContextLogger;
import dev.frostguard.vision.convert.RegexNumberParser;
import dev.frostguard.vision.ocr.ResilientOcrExecutor;
import dev.frostguard.vision.ocr.OcrEngine;

import java.awt.image.BufferedImage;
import java.time.Duration;

/**
 * Reads the deployment screen every marching routine shares.
 *
 * <p>Beast hunts, rallies, intel missions and mercenary marches all end on the same screen, and all
 * of them can be blocked there for the same reasons: no deployable troops, no free march queue,
 * another player already marching at the target, or not enough stamina. Each answer is a colour or a
 * template, never a sentence, so none of this needs OCR.
 */
public class DeploymentHelper {

    public static final int MAX_ATTACK_STAMINA_COST = 10;
    public static final int MAX_RALLY_STAMINA_COST = 25;

    /** Known results of a rally flow, for {@link TemplateSearchHelper#awaitSettled}. */
    public static final ScreenTarget NO_TROOPS_NOTICE = ScreenTarget.within(
            TemplatesEnum.RALLY_TROOP_TRAINING_BUTTON, CommonGameAreas.RALLY_TROOP_TRAINING_AREA, 85);
    public static final ScreenTarget MARCH_QUEUE_FULL_POPUP = ScreenTarget.within(
            TemplatesEnum.RALLY_MARCH_QUEUE_FULL, CommonGameAreas.RALLY_MARCH_QUEUE_FULL_AREA, 85);
    public static final ScreenTarget SAME_TARGET_DIALOG = ScreenTarget.within(
            TemplatesEnum.TROOPS_ALREADY_MARCHING, CommonGameAreas.SAME_TARGET_DIALOG_AREA, 90);
    public static final ScreenTarget EQUALIZE_BUTTON = ScreenTarget.within(
            TemplatesEnum.RALLY_EQUALIZE_BUTTON, CommonGameAreas.RALLY_BOTTOM_BUTTON_BAR, 90);

    // A red cost measures ~440 matching pixels, a white one exactly 0, so the bar can sit low.
    private static final int COST_RED_PIXEL_MIN = 10;
    // The ticked preparation option shows ~390 green pixels; the three others show none.
    private static final int SET_TIME_TICK_PIXEL_MIN = 50;
    private static final long LINEUP_CHANGE_TIMEOUT_MS = 3_000;

    private final EmulatorController emu;
    private final String device;
    private final TapInteractionService taps;
    private final TemplateSearchHelper templates;
    private final ResilientOcrExecutor<Integer> integerReader;
    private final ResilientOcrExecutor<Duration> durationReader;
    private final ProfileContextLogger log;

    public DeploymentHelper(EmulatorController emuManager, String emulatorNumber,
                            TemplateSearchHelper templateSearchHelper,
                            ResilientOcrExecutor<Integer> integerReader,
                            ResilientOcrExecutor<Duration> durationReader,
                            AccountDescriptor profile) {
        this.emu = emuManager;
        this.device = emulatorNumber;
        this.taps = TapInteractionService.forController(emuManager, emulatorNumber);
        this.templates = templateSearchHelper;
        this.integerReader = integerReader;
        this.durationReader = durationReader;
        this.log = new ProfileContextLogger(DeploymentHelper.class, profile);
    }

    /**
     * Reads the values shown after lineup selection. The screen value is authoritative because hero
     * bonuses can reduce the action's nominal stamina cost.
     */
    public DeploymentScreenRead readScreen(int maxPlausibleStaminaCost) {
        if (maxPlausibleStaminaCost < 1) {
            throw new IllegalArgumentException("Maximum plausible stamina cost must be positive");
        }

        long travelSeconds = readTravelTimeSeconds();

        Integer readCost = integerReader.attemptRecognition(
                CommonGameAreas.SPENT_STAMINA_OCR_AREA,
                3, 100L,
                CommonOCRSettings.SPENT_STAMINA_SETTINGS,
                txt -> RegexNumberParser.conformsTo(txt, CommonOCRSettings.NUMBER_PATTERN),
                txt -> RegexNumberParser.extractByPattern(txt, CommonOCRSettings.NUMBER_PATTERN));
        boolean fallback = readCost == null || readCost < 1 || readCost > maxPlausibleStaminaCost;
        int staminaCost = fallback ? maxPlausibleStaminaCost : readCost;

        if (fallback) {
            log.warn("Deployment stamina cost "
                    + (readCost == null ? "unreadable" : readCost)
                    + " is out of range [1.." + maxPlausibleStaminaCost + "]; assuming "
                    + maxPlausibleStaminaCost);
        }
        log.info("Deployment screen: travelSeconds=" + travelSeconds
                + " staminaCost=" + staminaCost
                + " staminaFallback=" + fallback);
        return new DeploymentScreenRead(travelSeconds, staminaCost, fallback);
    }

    public long readTravelTimeSeconds() {
        Duration travel = durationReader.attemptRecognition(
                CommonGameAreas.TRAVEL_TIME_OCR_AREA,
                3, 100L,
                CommonOCRSettings.TRAVEL_TIME_SETTINGS,
                GameTimeUtils::isAcceptedFormat,
                GameTimeUtils::parseDuration);
        long travelSeconds = travel == null ? 0 : travel.getSeconds();
        if (travel == null) {
            log.warn("Deployment travel-time OCR failed");
        }
        return travelSeconds;
    }

    /**
     * Preparation time of the rally about to be held, in seconds. The dialog remembers whatever the
     * player last picked, so the ticked option is read rather than assumed.
     *
     * @param defaultSeconds used when the dialog cannot be read; the rally is not failed over it
     */
    public int readRallySetTimeSeconds(int defaultSeconds) {
        try {
            BufferedImage image = captureImage();
            for (int i = 0; i < CommonGameAreas.RALLY_SET_TIME_MINUTES.length; i++) {
                int tickPixels = PixelStats.count(image, CommonGameAreas.RALLY_SET_TIME_CHECKBOXES[i],
                        GameColors::isVividGreen);
                if (tickPixels >= SET_TIME_TICK_PIXEL_MIN) {
                    int minutes = CommonGameAreas.RALLY_SET_TIME_MINUTES[i];
                    log.info("Rally set time: " + minutes + " min ticked (tickPixels=" + tickPixels + ")");
                    return minutes * 60;
                }
            }
            log.warn("Rally set time: no ticked option found; assuming " + defaultSeconds + "s");
        } catch (Exception ex) {
            log.warn("Rally set time: checkbox scan failed: " + ex.getMessage());
        }
        return defaultSeconds;
    }

    /** True when the deploy cost is drawn in red, which is the game saying the stamina is not there. */
    public boolean isDeployCostRed() {
        try {
            int redPixels = PixelStats.count(captureImage(), CommonGameAreas.SPENT_STAMINA_OCR_AREA,
                    GameColors::isBlockedRed);
            boolean red = redPixels >= COST_RED_PIXEL_MIN;
            log.debug("Deploy cost red check: redPixels=" + redPixels + " result=" + red);
            return red;
        } catch (Exception ex) {
            log.warn("Deploy cost red check failed: " + ex.getMessage());
            return false;
        }
    }

    /** Deploy is blue while the lineup holds troops and grey when it holds none. */
    static boolean isDeployEnabled(BufferedImage frame) {
        AreaData face = CommonGameAreas.RALLY_DEPLOY_BUTTON_FACE;
        int blue = PixelStats.count(frame, face, GameColors::isMarchQueueIconBlue);
        int size = (face.bottomRight().getX() - face.topLeft().getX())
                * (face.bottomRight().getY() - face.topLeft().getY());
        return blue * 2 > size;
    }

    /**
     * Reduces the current lineup to a single troop and keeps its heroes.
     *
     * @return false when the troops were not seen leaving or the one troop was not seen joining
     */
    public boolean keepOneTroop() {
        taps.tapInside(CommonGameAreas.RALLY_WITHDRAW_ALL_BUTTON);
        if (!awaitDeployEnabled(false)) {
            log.warn("One troop: the lineup still shows troops after Withdraw All");
            return false;
        }
        taps.tapInside(CommonGameAreas.RALLY_FIRST_TROOP_PLUS);
        if (!awaitDeployEnabled(true)) {
            log.warn("One troop: no troop joined the emptied lineup");
            return false;
        }
        log.info("One troop: lineup reduced to a single troop");
        return true;
    }

    private boolean awaitDeployEnabled(boolean expected) {
        return templates.awaitFrame(LINEUP_CHANGE_TIMEOUT_MS, frame -> isDeployEnabled(frame) == expected);
    }

    /** The formation screen offers to train troops instead of deploying them: there are none to send. */
    public boolean hasNoDeployableTroops() {
        ImageSearchResultData trainButton = templates.locatePattern(
                NO_TROOPS_NOTICE.template(), search(NO_TROOPS_NOTICE, 2));
        if (trainButton.isFound()) {
            log.warn("No deployable troops: Troop Training button at " + trainButton.getPoint()
                    + " score=" + trainButton.getMatchScore());
            return true;
        }
        return false;
    }

    /** A popup after pressing Rally means every march queue is occupied. Closes it when present. */
    public boolean isMarchQueueFull() {
        ImageSearchResultData popup = templates.locatePattern(
                MARCH_QUEUE_FULL_POPUP.template(), search(MARCH_QUEUE_FULL_POPUP, 2));
        if (!popup.isFound()) {
            return false;
        }
        log.warn("March queue full popup at " + popup.getPoint() + " score=" + popup.getMatchScore());
        taps.tapNear(CommonGameAreas.RALLY_MARCH_QUEUE_FULL_CLOSE, TapJitterPolicy.DEFAULT_POINT_JITTER_RADIUS);
        return true;
    }

    /**
     * The "Other Troops are marching toward the same target" confirmation. Deploying anyway wastes the
     * march, so callers back out; two back presses leave the dialog and then the formation screen.
     */
    public boolean isSameTargetDialog() {
        ImageSearchResultData dialog = templates.locatePattern(
                SAME_TARGET_DIALOG.template(), search(SAME_TARGET_DIALOG, 2));
        if (dialog.isFound()) {
            log.warn("Same-target confirmation at " + dialog.getPoint() + " score=" + dialog.getMatchScore());
            return true;
        }
        return false;
    }

    /**
     * Outcome after pressing Deploy. Button disappearance alone is ambiguous; a positive World
     * screen anchor is required before callers record stamina or a march.
     */
    public LaunchCheck verifyLaunchTransition() {
        ImageSearchResultData deploy = templates.locatePattern(
                TemplatesEnum.DEPLOY_BUTTON,
                search(CommonGameAreas.RALLY_BOTTOM_BUTTON_BAR, 3, 85));
        ImageSearchResultData world = templates.locatePattern(
                TemplatesEnum.GAME_HOME_WORLD,
                TemplateSearchHelper.SearchConfig.builder()
                        .withMaxAttempts(3)
                        .withDelay(200)
                        .withThreshold(85)
                        .build());
        return classifyLaunchCheck(deploy.isFound(), world.isFound());
    }

    static LaunchCheck classifyLaunchCheck(boolean deployStillVisible, boolean worldAnchorVisible) {
        if (deployStillVisible) {
            return LaunchCheck.STILL_ON_DEPLOYMENT;
        }
        return worldAnchorVisible ? LaunchCheck.WORLD_VERIFIED : LaunchCheck.UNKNOWN;
    }

    public enum LaunchCheck {
        WORLD_VERIFIED,
        STILL_ON_DEPLOYMENT,
        UNKNOWN
    }

    /** Equalises the troop sliders. Its x shifts with the Balance button, so it is matched, not tapped blind. */
    public boolean tapEqualize() {
        ImageSearchResultData equalize = templates.locatePattern(
                EQUALIZE_BUTTON.template(), search(EQUALIZE_BUTTON, 3));
        if (!equalize.isFound()) {
            log.warn("Equalize button not found in the bottom button bar");
            return false;
        }
        taps.tapInside(equalize);
        return true;
    }

    private BufferedImage captureImage() {
        RawImageData frame = emu.captureScreen(device);
        return dev.frostguard.vision.convert.ImageConverter.toBufferedImage(frame);
    }

    private static TemplateSearchHelper.SearchConfig search(ScreenTarget target, int attempts) {
        return search(target.area(), attempts, target.threshold());
    }

    private static TemplateSearchHelper.SearchConfig search(
            dev.frostguard.api.domain.AreaData area, int attempts, int threshold) {
        return TemplateSearchHelper.SearchConfig.builder()
                .withMaxAttempts(attempts)
                .withDelay(200)
                .withThreshold(threshold)
                .withArea(area)
                .build();
    }
}
