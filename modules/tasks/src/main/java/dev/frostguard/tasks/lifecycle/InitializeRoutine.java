package dev.frostguard.tasks.lifecycle;

import dev.frostguard.api.configs.TemplatesEnum;
import dev.frostguard.api.configs.TpDailyTaskEnum;
import dev.frostguard.api.domain.AreaData;
import dev.frostguard.engine.diagnostics.DiagnosticSnapshotStore;
import dev.frostguard.engine.emulator.EmulatorController;
import dev.frostguard.engine.error.ActionRequiredContext;
import dev.frostguard.engine.error.ProfileCooldownException;
import dev.frostguard.engine.error.ProfileInReconnectStateException;
import dev.frostguard.engine.error.StartupCaptureException;
import dev.frostguard.engine.error.StopExecutionException;
import dev.frostguard.api.domain.ImageSearchResultData;
import dev.frostguard.api.domain.AccountDescriptor;
import dev.frostguard.api.domain.PointData;
import dev.frostguard.api.domain.RawImageData;
import dev.frostguard.engine.schedule.DelayedTask;
import dev.frostguard.engine.schedule.LaunchPoint;
import dev.frostguard.engine.helper.CharacterSwitchHelper;
import dev.frostguard.engine.helper.CharacterSwitchHelper.MatchStatus;
import dev.frostguard.engine.nav.CommonGameAreas;
import dev.frostguard.engine.nav.CommonOCRSettings;
import dev.frostguard.vision.convert.ImageConverter;
import dev.frostguard.vision.detection.CloseCrossDetector;
import dev.frostguard.vision.match.OpenCvPatternLocator;
import dev.frostguard.vision.ocr.OcrException;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Initialize task that starts the bot and prepares the game for automation.
 * 
 * <p>
 * This task is the first task executed when the bot starts and performs
 * critical initialization:
 * <ul>
 * <li>Ensures the emulator is running (launches if needed)</li>
 * <li>Verifies Whiteout Survival is installed</li>
 * <li>Launches the game if not already running</li>
 * <li>Waits for home or world screen to appear</li>
 * <li>Reads initial stamina value from profile</li>
 * </ul>
 * 
 * <p>
 * <b>Unique Behavior:</b>
 * <ul>
 * <li>This task does NOT reschedule after execution</li>
 * <li>Sets recurring=false on start to prevent re-execution</li>
 * <li>Unknown in-game startup overlays receive one foreground-owned Back recovery</li>
 * <li>Persistent blockers pause the profile until a conservative retry time</li>
 * <li>Exception on success: Task completes without rescheduling</li>
 * </ul>
 * 
 * <p>
 * <b>Error Handling:</b>
 * <ul>
 * <li>Game not installed: Throws StopExecutionException (stops queue)</li>
 * <li>Reconnect state detected: Throws ProfileInReconnectStateException</li>
 * <li>Home screen not found: Tries one bounded in-game Back action, then pauses the profile</li>
 * <li>Verified Google Play redirect: Requires operator action and releases the
 * emulator slot during a profile cooldown</li>
 * </ul>
 * 
 * <p>
 * <b>State Management:</b>
 * The {@code isStarted} field avoids repeating emulator checks during one
 * initialization execution.
 */
public class InitializeRoutine extends DelayedTask {

	// ========== Home Screen Detection Constants ==========
	private static final int RESOURCE_DOWNLOAD_TIMEOUT_MINUTES = 10;
	private static final int RESOURCE_DOWNLOAD_POLL_DELAY_MS = 5000;
	private static final int MAX_RESOURCE_DOWNLOAD_ATTEMPTS =
			RESOURCE_DOWNLOAD_TIMEOUT_MINUTES * 60_000 / RESOURCE_DOWNLOAD_POLL_DELAY_MS;
	private static final int RESOURCE_DOWNLOAD_PROGRESS_LOG_INTERVAL = 12;
	private static final PointData WELCOME_BACK_TITLE_AREA_TOP_LEFT = new PointData(170, 170);
	private static final PointData WELCOME_BACK_TITLE_AREA_BOTTOM_RIGHT = new PointData(550, 340);
	private static final PointData WELCOME_BACK_CONFIRM_AREA_TOP_LEFT = new PointData(150, 880);
	private static final PointData WELCOME_BACK_CONFIRM_AREA_BOTTOM_RIGHT = new PointData(570, 1140);
	private static final PointData UPDATE_TITLE_AREA_TOP_LEFT = new PointData(250, 250);
	private static final PointData UPDATE_TITLE_AREA_BOTTOM_RIGHT = new PointData(470, 350);
	private static final PointData UPDATE_BUTTON_AREA_TOP_LEFT = new PointData(200, 850);
	private static final PointData UPDATE_BUTTON_AREA_BOTTOM_RIGHT = new PointData(520, 1050);
	private static final AreaData CLOSEABLE_OVERLAY_SEARCH_AREA = AreaData.of(540, 20, 719, 280);
	private static final int MAX_CLOSEABLE_OVERLAY_CENTER_Y = 240;
	private static final int UPDATE_PATTERN_THRESHOLD = 90;
	private static final int UPDATE_POSTCONDITION_TIMEOUT_MINUTES = 10;
	private static final int UPDATE_POSTCONDITION_POLL_DELAY_MS = 5000;
	private static final int MAX_UPDATE_POSTCONDITION_ATTEMPTS =
			UPDATE_POSTCONDITION_TIMEOUT_MINUTES * 60_000 / UPDATE_POSTCONDITION_POLL_DELAY_MS;
	private static final int UPDATE_PROGRESS_LOG_INTERVAL = 12;
	private static final String GOOGLE_PLAY_PACKAGE = "com.android.vending";
	private static final int MAX_WELCOME_BACK_DISMISSALS = 1;
	private static final int MAX_CLOSEABLE_OVERLAY_DISMISSALS = 3;
	private static final int MAX_TREK_EXIT_HINT_DISMISSALS = 3;
	private static final int UNKNOWN_BLOCKER_BACK_SETTLE_MS = 2000;
	// Offers and notices can open a second or two after the city first renders.
	private static final int HOME_SETTLE_BEFORE_CHARACTER_CHECK_MS = 3000;
	private static final int MAX_UNKNOWN_BLOCKER_POSTCONDITION_ATTEMPTS = 3;
	private static final int STARTUP_PATTERN_THRESHOLD = 90;

	// ========== Instance State ==========
	/**
	 * Tracks whether the emulator has been successfully started.
	 * The flag remains valid for the rest of the current initialization flow.
	 */
	boolean isStarted = false;
	private int unknownBlockerBackAttempts = 0;
	private int welcomeBackDismissals = 0;
	private int closeableOverlayDismissals = 0;
	private int trekExitHintDismissals = 0;
	private String lastVerifiedStartupState = "initialization started";
	private RawImageData lastStartupFrame;
	private boolean gameLoaded;
	private final DiagnosticSnapshotStore startupSnapshots = DiagnosticSnapshotStore.forCurrentWorkspace();

	/**
	 * Helper for character switching operations.
	 */
	private CharacterSwitchHelper characterSwitchHelper;

	/**
	 * Constructs a new InitializeRoutine.
	 *
	 * @param profile     the profile this task belongs to
	 * @param tpDailyTask the task type enum
	 */
	public InitializeRoutine(AccountDescriptor profile, TpDailyTaskEnum tpDailyTask) {
		super(profile, tpDailyTask);
		// Initialize character switch helper
		this.characterSwitchHelper = new CharacterSwitchHelper(emuManager, EMULATOR_NUMBER, profile);
	}

	/**
	 * Main execution method for initialization.
	 * 
	 * <p>
	 * Flow:
	 * <ol>
	 * <li>Set recurring=false (one-time execution by default)</li>
	 * <li>Ensure emulator is running</li>
	 * <li>Verify game is installed</li>
	 * <li>Launch game if needed</li>
	 * <li>Wait for home/world screen</li>
	 * <li>Update initial stamina value</li>
	 * </ol>
	 * 
	 * <p>
	 * <b>No Reschedule:</b>
	 * This task intentionally does not call reschedule(). It either:
	 * <ul>
	 * <li>Completes successfully (recurring=false, task stops)</li>
	 * <li>Throws a bounded cooldown exception (queue persists the retry)</li>
	 * </ul>
	 * 
	 * @throws StopExecutionException           if game is not installed
	 * @throws ProfileInReconnectStateException if profile needs reconnection
	 */
	@Override
	protected void execute() {
		lastStartupFrame = null;
		gameLoaded = false;
		setRecurring(false);

		ensureEmulatorRunning();
		ensureGameInstalled();
		ensureGameRunning();
		
		// Wait for home screen
		if (!waitForHomeScreen()) {
			// A blocking startup state already selected and logged its bounded outcome.
			return;
		}
		
		verifyAndSwitchCharacter();
		
		// All checks passed - complete initialization
		handleInitializationSuccess();
	}

	/**
	 * Ensures the emulator is running, launching it if necessary.
	 * 
	 * <p>
	 * This method loops until the emulator is confirmed running.
	 * If not running, it attempts to launch and waits before checking again.
	 * 
	 * <p>
	 * The {@code isStarted} flag prevents redundant checks on subsequent
	 * calls within the same execution.
	 */
	private void ensureEmulatorRunning() {
		logInfo("Checking emulator status...");

		if (!isStarted) {
			awaitEmulatorRunning(
					() -> emuManager.isRunning(EMULATOR_NUMBER),
					() -> {
						logInfo("Emulator not found. Attempting to start it...");
						emuManager.launchEmulator(EMULATOR_NUMBER);
					},
					() -> {
						logInfo("Waiting 10 seconds before checking again.");
						sleepTask(10000); // Wait for emulator to start
					},
					this::checkPreemption,
					StartupRecoveryPolicy.MAX_EMULATOR_BOOT_ATTEMPTS,
					rejected -> logWarning("Emulator launch was rejected; counting it as a failed boot attempt: "
							+ rejected.getMessage()),
					this::deferEmulatorBootTimeout);
			isStarted = true;
			lastVerifiedStartupState = "emulator running";
			logInfo("Emulator is running.");
		}
	}

	private void deferEmulatorBootTimeout() {
		String reason = "Emulator failed to start after bounded launch attempts";
		StartupBlockerSnapshots.Retention snapshot = retainTerminalSnapshot(
				StartupBlockerSnapshots.TYPE_EMULATOR_LAUNCH_TIMEOUT);
		LocalDateTime retryAt = LocalDateTime.now().plus(StartupRecoveryPolicy.EMULATOR_BOOT_FAILURE_COOLDOWN);
		logError("Initialization blocked for profile=" + profile.getName()
				+ ", expected=emulator-running, observed=emulator-not-running"
				+ ", lastAction=launched emulator " + EMULATOR_NUMBER
				+ ", attempts=" + StartupRecoveryPolicy.MAX_EMULATOR_BOOT_ATTEMPTS
				+ ", fallback=stop-game-and-release-slot, retryAt=" + retryAt
				+ ", reason=" + reason
				+ ", snapshot=" + snapshot.logToken()
				+ ", snapshotBasis=" + snapshot.basis() + ".");
		throw new ProfileCooldownException(reason, retryAt, new ActionRequiredContext(
				"startup.emulator-launch-timeout",
				"Emulator failed to start",
				"emulator running",
				"emulator remained stopped after " + StartupRecoveryPolicy.MAX_EMULATOR_BOOT_ATTEMPTS + " launch attempts",
				"Launched emulator and polled running state",
				"Check emulator configuration, available disk space, and VM health"))
				.withEvidencePath(snapshot.saved() ? snapshot.relativePath() : "");
	}

	static void awaitEmulatorRunning(BooleanSupplier isRunning, Runnable launch,
			Runnable retryDelay, Runnable checkPreemption) {
		awaitEmulatorRunning(isRunning, launch, retryDelay, checkPreemption,
				StartupRecoveryPolicy.MAX_EMULATOR_BOOT_ATTEMPTS,
				rejected -> { },
				() -> {
					throw new ProfileCooldownException(
							"Emulator failed to start after bounded launch attempts",
							LocalDateTime.now().plus(StartupRecoveryPolicy.EMULATOR_BOOT_FAILURE_COOLDOWN));
				});
	}

	/**
	 * A launch the backend rejects outright (for example a MuMu index that does not exist)
	 * counts as a failed attempt, so it reaches the same bounded cooldown and slot release
	 * instead of escaping as an unexpected error that keeps the slot and retries forever.
	 */
	static void awaitEmulatorRunning(BooleanSupplier isRunning, Runnable launch,
			Runnable retryDelay, Runnable checkPreemption, int maxAttempts,
			Consumer<IllegalStateException> onLaunchRejected, Runnable onExhausted) {
		for (int attempt = 1; attempt <= maxAttempts; attempt++) {
			checkPreemption.run();
			boolean running = isRunning.getAsBoolean();
			checkPreemption.run();
			if (running) {
				return;
			}
			try {
				launch.run();
			} catch (IllegalStateException rejected) {
				onLaunchRejected.accept(rejected);
			}
			checkPreemption.run();
			retryDelay.run();
		}
		checkPreemption.run();
		boolean running = isRunning.getAsBoolean();
		checkPreemption.run();
		if (running) {
			return;
		}
		onExhausted.run();
	}

	/**
	 * Verifies that Whiteout Survival is installed on the emulator.
	 * 
	 * <p>
	 * If the game is not installed, throws StopExecutionException to halt
	 * the task queue, as automation cannot proceed without the game.
	 * 
	 * @throws StopExecutionException if game is not installed
	 */
	private void ensureGameInstalled() {
		if (!emuManager.isGameInstalled(EMULATOR_NUMBER)) {
			logError("Whiteout Survival is not installed. Stopping the task queue.");
			throw new StopExecutionException("Game not installed");
		}
		lastVerifiedStartupState = "game installed";
	}

	/**
	 * Ensures the game is running, launching it if necessary.
	 * 
	 * <p>
	 * Checks if Whiteout Survival is currently running. If not, launches
	 * the game and waits for it to start.
	 */
	private void ensureGameRunning() {
		if (!emuManager.isPackageRunning(EMULATOR_NUMBER, EmulatorController.GAME.getPackageName())) {
			logInfo("Whiteout Survival is not running. Launching the game...");
			emuManager.launchApp(EMULATOR_NUMBER, EmulatorController.GAME.getPackageName());
			sleepTask(10000); // Wait for game to launch
			lastVerifiedStartupState = "game launch requested and settle delay completed";
		} else {
			lastVerifiedStartupState = "game foreground package verified";
			logInfo("Whiteout Survival is already running.");
		}
	}

	private RawImageData captureStartupFrame(String inspection) {
		String serial;
		try {
			serial = emuManager.getDeviceSerial(EMULATOR_NUMBER);
		} catch (RuntimeException failure) {
			serial = "unavailable (" + failure.getClass().getSimpleName() + ")";
		}
		RawImageData frame = StartupCaptureRetry.capture(
				new StartupCaptureRetry.CaptureContext(
						EMULATOR_NUMBER, serial, inspection, lastVerifiedStartupState),
				() -> emuManager.captureScreen(EMULATOR_NUMBER),
				this::logWarning,
				this::sleepTask);
		lastStartupFrame = frame;
		return frame;
	}

	/**
	 * Waits for the home or world screen to appear.
	 * 
	 * <p>
	 * Continuously searches for home/world screen indicators until both the check
	 * and time limits of {@link StartupRecoveryPolicy} are used up. If a reconnect
	 * popup is detected, throws ProfileInReconnectStateException.
	 * 
	 * <p>
	 * If home screen is not found within those limits, one Android Back recovery is
	 * allowed only while Whiteout Survival is verified in the foreground. A
	 * remaining blocker enters a profile cooldown and releases the emulator slot.
	 *
	 * <p>
	 * A verified update dialog uses only its detected button, then waits for a
	 * fresh known postcondition. Only a proven Google Play foreground redirect bypasses the
	 * generic startup recovery and escalates immediately.
	 *
	 * <p>
	 * The bounded unknown-overlay path:
	 * <ul>
	 * <li>Verifies that the game owns the foreground window</li>
	 * <li>Sends Android Back at most once</li>
	 * <li>Allows verified startup handlers to reveal a fresh home/world postcondition</li>
	 * <li>Otherwise stops only the game and enters a profile cooldown</li>
	 * </ul>
	 * 
	 * <p>
	 * If home screen is found, returns true to allow caller to proceed with
	 * character verification and initialization.
	 * 
	 * @return true if home screen was found, false if not found within the limits
	 * @throws ProfileInReconnectStateException if reconnect popup detected
	 */
	boolean waitForHomeScreen() {
		int attempts = 0;
		long startedAt = monotonicMillis();
		boolean homeScreenFound = false;

		while (!StartupRecoveryPolicy.homeScreenWaitExhausted(
				attempts, elapsedSince(startedAt), gameLoaded)) {
			if (searchForHomeScreen()) {
				homeScreenFound = true;
				lastVerifiedStartupState = "home/world screen";
				logInfo("Home screen found.");
				break;
			}

			checkForReconnectState();

			ResourceDownloadResult downloadResult = downloadRequiredResources();
			if (downloadResult == ResourceDownloadResult.COMPLETED) {
				homeScreenFound = true;
				logInfo("Home screen found after required resource download.");
				break;
			}
			if (downloadResult == ResourceDownloadResult.TIMED_OUT) {
				deferResourceDownloadTimeout();
			}

			if (dismissWelcomeBackIfPresent()) {
				logInfo("Verified Welcome back dialog dismissed. Waiting for home/world postcondition.");
				sleepTask(2000);
				attempts++;
				continue;
			}

			MandatoryUpdateResult updateResult = followMandatoryUpdateIfPresent();
			if (updateResult == MandatoryUpdateResult.COMPLETED) {
				homeScreenFound = true;
				logInfo("Home screen found after the game update flow.");
				break;
			}

			if (dismissCloseableStartupOverlayIfPresent()) {
				logInfo("Verified closeable startup overlay dismissed. Waiting for home/world postcondition.");
				sleepTask(2000);
				attempts++;
				continue;
			}

			if (dismissTrekExitHintIfPresent()) {
				logInfo("Verified Trek exit hint dismissed. Waiting for a fresh home/world postcondition.");
				sleepTask(2000);
				attempts++;
				continue;
			}

			// Passive checks and later recoveries do not retain a screenshot.
			logWarning("Home screen not found on an unsupported startup screen. "
					+ "Waiting 5 seconds for a passive state change before retrying...");
			sleepTask(5000);
			attempts++;
		}

		if (!homeScreenFound) {
			return recoverUnknownStartupBlocker(attempts, elapsedSince(startedAt));
		}
		
		gameLoaded = true;
		return true;
	}

	private Duration elapsedSince(long startedAt) {
		return Duration.ofMillis(monotonicMillis() - startedAt);
	}

	long monotonicMillis() {
		return System.nanoTime() / 1_000_000L;
	}

	private MandatoryUpdateResult followMandatoryUpdateIfPresent() {
		MandatoryUpdateInspection inspection;
		try {
			RawImageData capture = captureStartupFrame("mandatory-update dialog inspection");
			if (capture == null) {
				return MandatoryUpdateResult.NOT_PRESENT;
			}
			inspection = inspectMandatoryUpdate(capture);
		} catch (StartupCaptureException ex) {
			throw ex;
		} catch (RuntimeException ex) {
			logDebug("Mandatory-update screen inspection unavailable: " + ex.getMessage());
			return MandatoryUpdateResult.NOT_PRESENT;
		}

		MandatoryUpdateScreenClassifier.Evidence evidence = inspection.evidence();
		if (!evidence.detected()) {
			return MandatoryUpdateResult.NOT_PRESENT;
		}

		logInfo("Mandatory game update dialog and its action were verified. "
				+ evidence.technicalSummary());
		lastVerifiedStartupState = "mandatory in-game update dialog and button";
		if (!tapInside(inspection.updateButton())) {
			deferUnverifiedUpdatePostcondition(
					"The detected Update button could not be tapped safely.",
					evidence.technicalSummary());
		}
		logInfo("Tapped the detected in-game Update button. Waiting for a verified fresh postcondition.");
		lastVerifiedStartupState = "mandatory in-game Update action sent";
		return observeUpdatePostcondition(evidence);
	}

	private MandatoryUpdateResult observeUpdatePostcondition(
			MandatoryUpdateScreenClassifier.Evidence updateEvidence) {
		for (int attempt = 1; attempt <= MAX_UPDATE_POSTCONDITION_ATTEMPTS; attempt++) {
			sleepTask(UPDATE_POSTCONDITION_POLL_DELAY_MS);

			if (searchForHomeScreen()) {
				lastVerifiedStartupState = "home/world screen after update";
				logInfo("Game update flow returned to the home/world screen without operator action.");
				return MandatoryUpdateResult.COMPLETED;
			}
			checkForReconnectState();

			ResourceDownloadResult downloadResult = downloadRequiredResources();
			if (downloadResult == ResourceDownloadResult.COMPLETED) {
				return MandatoryUpdateResult.COMPLETED;
			}
			if (downloadResult == ResourceDownloadResult.TIMED_OUT) {
				deferUnverifiedUpdatePostcondition(
						"Required resources did not finish after the game update action.",
						updateEvidence.technicalSummary());
			}

			if (dismissWelcomeBackIfPresent()) {
				logInfo("Verified Welcome back dialog dismissed during the game update flow.");
				continue;
			}
			if (dismissCloseableStartupOverlayIfPresent()) {
				logInfo("Verified closeable startup overlay dismissed during the game update flow.");
				continue;
			}
			if (dismissTrekExitHintIfPresent()) {
				logInfo("Verified Trek exit hint dismissed during the game update flow.");
				continue;
			}

			RawImageData freshFrame = captureStartupFrame("post-update foreground screen inspection");
			StoreRedirectEvidence storeRedirect = inspectStoreRedirect(freshFrame);
			if (storeRedirect.detected()) {
				lastVerifiedStartupState = "Google Play foreground after in-game Update action";
				deferPlayStoreRedirect(updateEvidence, storeRedirect);
			}

			if (attempt % UPDATE_PROGRESS_LOG_INTERVAL == 0) {
				logInfo("Game update postcondition is still pending ("
						+ attempt * UPDATE_POSTCONDITION_POLL_DELAY_MS / 1000
						+ " seconds elapsed). No unverified screen input was sent.");
			}
		}

		deferUnverifiedUpdatePostcondition(
				"The Update action did not reach a known safe postcondition within "
						+ UPDATE_POSTCONDITION_TIMEOUT_MINUTES + " minutes.",
				updateEvidence.technicalSummary());
		return MandatoryUpdateResult.NOT_PRESENT;
	}

	private MandatoryUpdateInspection inspectMandatoryUpdate(RawImageData capture) {
		if (capture == null) {
			return new MandatoryUpdateInspection(
					MandatoryUpdateScreenClassifier.inspect(null, false, 0, false, 0),
					new ImageSearchResultData());
		}
		ImageSearchResultData title = OpenCvPatternLocator.locatePattern(
				capture,
				TemplatesEnum.GAME_START_MANDATORY_UPDATE_TITLE.getTemplate(),
				UPDATE_TITLE_AREA_TOP_LEFT,
				UPDATE_TITLE_AREA_BOTTOM_RIGHT,
				UPDATE_PATTERN_THRESHOLD);
		ImageSearchResultData updateButton = OpenCvPatternLocator.locatePattern(
				capture,
				TemplatesEnum.GAME_START_MANDATORY_UPDATE_BUTTON.getTemplate(),
				UPDATE_BUTTON_AREA_TOP_LEFT,
				UPDATE_BUTTON_AREA_BOTTOM_RIGHT,
				UPDATE_PATTERN_THRESHOLD);
		return new MandatoryUpdateInspection(
				MandatoryUpdateScreenClassifier.inspect(
						ImageConverter.toBufferedImage(capture),
						title.isFound(), title.getMatchScore(),
						updateButton.isFound(), updateButton.getMatchScore()),
				updateButton);
	}

	private boolean dismissWelcomeBackIfPresent() {
		if (welcomeBackDismissals >= MAX_WELCOME_BACK_DISMISSALS) {
			return false;
		}

		RawImageData capture = captureStartupFrame("Welcome back dialog inspection");
		if (capture == null) {
			return false;
		}
		ImageSearchResultData title = OpenCvPatternLocator.locatePattern(
				capture,
				TemplatesEnum.GAME_START_WELCOME_BACK_TITLE.getTemplate(),
				WELCOME_BACK_TITLE_AREA_TOP_LEFT,
				WELCOME_BACK_TITLE_AREA_BOTTOM_RIGHT,
				UPDATE_PATTERN_THRESHOLD);
		ImageSearchResultData confirm = OpenCvPatternLocator.locatePattern(
				capture,
				TemplatesEnum.GAME_START_WELCOME_BACK_CONFIRM_BUTTON.getTemplate(),
				WELCOME_BACK_CONFIRM_AREA_TOP_LEFT,
				WELCOME_BACK_CONFIRM_AREA_BOTTOM_RIGHT,
				UPDATE_PATTERN_THRESHOLD);
		if (!title.isFound() || !confirm.isFound()) {
			return false;
		}

		welcomeBackDismissals++;
		lastVerifiedStartupState = "Welcome back dialog and Confirm button";
		logInfo("Welcome back startup dialog and Confirm action verified from one fresh frame"
				+ "; titlePattern=" + String.format(java.util.Locale.ROOT, "%.1f", title.getMatchScore())
				+ "%"
				+ "; confirmPattern=" + String.format(java.util.Locale.ROOT, "%.1f", confirm.getMatchScore())
				+ "%");
		if (!tapInside(confirm)) {
			logWarning("Verified Welcome back Confirm area was unavailable for a safe tap; no fallback input sent.");
			return false;
		}
		lastVerifiedStartupState = "Welcome back Confirm action sent";
		return true;
	}

	private boolean dismissCloseableStartupOverlayIfPresent() {
		if (closeableOverlayDismissals >= MAX_CLOSEABLE_OVERLAY_DISMISSALS) {
			return false;
		}

		RawImageData capture = captureStartupFrame("closeable startup overlay inspection");
		if (capture == null) {
			return false;
		}
		CloseCrossDetector.Detection detectedClose = locateCloseableStartupControls(capture)
				.stream()
				.findFirst()
				.orElse(null);
		if (detectedClose == null) {
			return false;
		}
		return dismissDetectedCloseableStartupOverlay(detectedClose);
	}

	private boolean dismissDetectedCloseableStartupOverlay(CloseCrossDetector.Detection detectedClose) {
		ImageSearchResultData close = ImageSearchResultData.hit(
				detectedClose.center().getX(), detectedClose.center().getY(), detectedClose.score(),
				detectedClose.width(), detectedClose.height());

		closeableOverlayDismissals++;
		lastVerifiedStartupState = "closeable startup overlay and concrete close control";
		logInfo("Closeable startup overlay verified from a fresh frame"
				+ "; closeCrossScore="
				+ String.format(java.util.Locale.ROOT, "%.1f", close.getMatchScore())
				+ "%"
				+ "; dismissal=" + closeableOverlayDismissals
				+ "/" + MAX_CLOSEABLE_OVERLAY_DISMISSALS + ".");
		if (!tapInside(close)) {
			logWarning("Verified startup-overlay close area was unavailable for a safe tap; no fallback input sent.");
			return false;
		}
		lastVerifiedStartupState = "closeable startup overlay close action sent";
		logInfo("Tapped the verified startup-overlay close control; waiting for a fresh home/world postcondition.");
		return true;
	}

	static java.util.List<CloseCrossDetector.Detection> locateCloseableStartupControls(RawImageData capture) {
		return CloseCrossDetector.locate(capture, CLOSEABLE_OVERLAY_SEARCH_AREA)
				.stream()
				.filter(candidate -> candidate.center().getY() <= MAX_CLOSEABLE_OVERLAY_CENTER_Y)
				.toList();
	}

	private boolean dismissTrekExitHintIfPresent() {
		if (trekExitHintDismissals >= MAX_TREK_EXIT_HINT_DISMISSALS) {
			return false;
		}

		RawImageData capture = captureStartupFrame("lower Trek exit-hint inspection");
		if (capture == null) {
			return false;
		}

		TrekExitHintClassifier.Evidence evidence;
		try {
			String ocrText = emuManager.readText(
					EMULATOR_NUMBER,
					CommonGameAreas.STARTUP_EXIT_HINT_OCR_AREA.topLeft(),
					CommonGameAreas.STARTUP_EXIT_HINT_OCR_AREA.bottomRight(),
					CommonOCRSettings.STARTUP_EXIT_HINT_SETTINGS,
					true);
			evidence = TrekExitHintClassifier.inspect(ocrText);
		} catch (IOException | OcrException | RuntimeException exception) {
			logDebug("Lower startup exit-hint OCR unavailable: " + exception.getMessage());
			return false;
		}
		if (!evidence.detected()) {
			return false;
		}

		trekExitHintDismissals++;
		lastVerifiedStartupState = "Trek exit hint in lower band";
		logInfo("Trek exit hint verified from one fresh lower-band frame"
				+ "; normalizedEvidence='" + evidence.normalizedText() + "'"
				+ "; dismissal=" + trekExitHintDismissals + "/" + MAX_TREK_EXIT_HINT_DISMISSALS + ".");
		tapInside(CommonGameAreas.STARTUP_EXIT_HINT_TAP_AREA);
		lastVerifiedStartupState = "Trek lower-centre exit action sent";
		logInfo("Tapped the verified lower-centre Trek exit-hint area; outcome pending a fresh home/world frame.");
		return true;
	}

	private StoreRedirectEvidence inspectStoreRedirect(RawImageData capture) {
		boolean playStoreForeground = emuManager.isPackageRunning(EMULATOR_NUMBER, GOOGLE_PLAY_PACKAGE);
		return new StoreRedirectEvidence(
				isVerifiedPlayStoreRedirect(playStoreForeground, capture != null),
				playStoreForeground,
				capture != null);
	}

	static boolean isVerifiedPlayStoreRedirect(
			boolean playStoreForeground, boolean freshFrameCaptured) {
		return playStoreForeground && freshFrameCaptured;
	}

	private record StoreRedirectEvidence(boolean detected,
			boolean playStoreForeground, boolean freshFrameCaptured) {
	}

	private record MandatoryUpdateInspection(
			MandatoryUpdateScreenClassifier.Evidence evidence,
			ImageSearchResultData updateButton) {
	}

	private void deferPlayStoreRedirect(MandatoryUpdateScreenClassifier.Evidence updateEvidence,
			StoreRedirectEvidence storeRedirect) {
		LocalDateTime retryAt = LocalDateTime.now().plus(StartupRecoveryPolicy.PLAY_STORE_REDIRECT_COOLDOWN);
		ProfileCooldownException cooldown = playStoreRedirectCooldown(retryAt);
		StartupBlockerSnapshots.Retention snapshot = retainTerminalSnapshot(
				StartupBlockerSnapshots.TYPE_PLAY_STORE_REDIRECT);
		logError("Initialization requires operator action for profile=" + profile.getName()
				+ ", expected=update completed outside Frostguard or home/world"
				+ ", observed=Google Play foreground package"
				+ ", lastAction=tapped verified in-game Update button"
				+ ", fallback=stop-game-and-release-slot, retryAt=" + retryAt
				+ ". Technical evidence: " + updateEvidence.technicalSummary()
				+ "; foreground package " + GOOGLE_PLAY_PACKAGE + ": "
				+ storeRedirect.playStoreForeground()
				+ "; fresh post-click frame captured: " + storeRedirect.freshFrameCaptured()
				+ "; snapshot=" + snapshot.logToken()
				+ "; snapshotBasis=" + snapshot.basis() + ".");
		throw cooldown.withEvidencePath(snapshot.saved() ? snapshot.relativePath() : "");
	}

	static ProfileCooldownException playStoreRedirectCooldown(LocalDateTime retryAt) {
		String reason = "Google Play is waiting for the game update to be completed.";
		return new ProfileCooldownException(reason, retryAt, new ActionRequiredContext(
				"startup.play-store-redirect",
				"Complete the game update in Google Play",
				"Game update completed outside Frostguard or home/world screen",
				"Google Play foreground package after the in-game update action",
				"Tapped the detected in-game Update button, then captured a fresh frame while Google Play was foreground",
				"Stop the game, release the slot, and retry initialization after one hour"));
	}

	private void deferUnverifiedUpdatePostcondition(String reason, String technicalEvidence) {
		LocalDateTime retryAt = LocalDateTime.now().plus(StartupRecoveryPolicy.UPDATE_FOLLOW_UP_COOLDOWN);
		StartupBlockerSnapshots.Retention snapshot = retainTerminalSnapshot(
				StartupBlockerSnapshots.TYPE_UPDATE_FOLLOW_UP);
		logError("Initialization paused for profile=" + profile.getName()
				+ ", expected=automatic update, resource download, Play Store redirect, or home/world"
				+ ", observed=unsupported update follow-up, lastAction=tapped verified Update button"
				+ ", fallback=stop-game-and-release-slot, retryAt=" + retryAt
				+ ", reason=" + reason + " Technical evidence: " + technicalEvidence
				+ "; snapshot=" + snapshot.logToken()
				+ "; snapshotBasis=" + snapshot.basis() + ".");
		throw new ProfileCooldownException(reason, retryAt)
				.withEvidencePath(snapshot.saved() ? snapshot.relativePath() : "");
	}

	private enum MandatoryUpdateResult {
		NOT_PRESENT,
		COMPLETED
	}

	/**
	 * Searches for home or world screen indicators.
	 * 
	 * @return true if home or world screen is found, false otherwise
	 */
	private boolean searchForHomeScreen() {
		RawImageData frame = captureStartupFrame("home/world pattern inspection");
		ImageSearchResultData home = emuManager.locatePattern(
				EMULATOR_NUMBER, frame, TemplatesEnum.GAME_HOME_FURNACE, STARTUP_PATTERN_THRESHOLD);
		ImageSearchResultData world = emuManager.locatePattern(
				EMULATOR_NUMBER, frame, TemplatesEnum.GAME_HOME_WORLD, STARTUP_PATTERN_THRESHOLD);

		return home.isFound() || world.isFound();
	}

	/**
	 * Chooses the foreground download when a resource-pack prompt blocks startup,
	 * then waits for the game to reach the home or world screen. Pressing Enter
	 * Game would allow automation to run while required assets are still missing.
	 *
	 * @return the observed prompt/download outcome
	 */
	private ResourceDownloadResult downloadRequiredResources() {
		RawImageData frame = captureStartupFrame("resource-download prompt inspection");
		ImageSearchResultData downloadNow = emuManager.locatePattern(
				EMULATOR_NUMBER, frame, TemplatesEnum.GAME_START_DOWNLOAD_NOW, STARTUP_PATTERN_THRESHOLD);

		if (!downloadNow.isFound()) {
			return ResourceDownloadResult.NOT_PRESENT;
		}

		logInfo("Resource download prompt detected. Downloading required resources before entering the game.");
		lastVerifiedStartupState = "resource-download prompt and Download Now button";
		tapInside(downloadNow);
		lastVerifiedStartupState = "resource-download action sent";

		for (int attempt = 1; attempt <= MAX_RESOURCE_DOWNLOAD_ATTEMPTS; attempt++) {
			sleepTask(RESOURCE_DOWNLOAD_POLL_DELAY_MS);
			if (searchForHomeScreen()) {
				logInfo("Required resource download completed.");
				return ResourceDownloadResult.COMPLETED;
			}
			checkForReconnectState();
			if (dismissWelcomeBackIfPresent()) {
				logInfo("Verified Welcome back dialog dismissed after the required resource download.");
			}
			if (dismissCloseableStartupOverlayIfPresent()) {
				logInfo("Verified closeable startup overlay dismissed after the required resource download.");
			}
			if (dismissTrekExitHintIfPresent()) {
				logInfo("Verified Trek exit hint dismissed after the required resource download.");
			}
			if (attempt % RESOURCE_DOWNLOAD_PROGRESS_LOG_INTERVAL == 0) {
				logInfo("Required resource download still in progress ("
						+ attempt * RESOURCE_DOWNLOAD_POLL_DELAY_MS / 1000 + " seconds elapsed).");
			}
		}

		logError("Required resource download did not reach the home screen within "
				+ RESOURCE_DOWNLOAD_TIMEOUT_MINUTES + " minutes.");
		return ResourceDownloadResult.TIMED_OUT;
	}

	private enum ResourceDownloadResult {
		NOT_PRESENT,
		COMPLETED,
		TIMED_OUT
	}

	private void deferResourceDownloadTimeout() {
		LocalDateTime retryAt = LocalDateTime.now().plus(StartupRecoveryPolicy.UNKNOWN_BLOCKER_COOLDOWN);
		String reason = "required resources did not finish before the startup timeout";
		StartupBlockerSnapshots.Retention snapshot = retainTerminalSnapshot(
				StartupBlockerSnapshots.TYPE_RESOURCE_DOWNLOAD_TIMEOUT);
		logError("Initialization blocked for profile=" + profile.getName()
				+ ", expected=resource download completed and home/world"
				+ ", observed=resource-download-timeout, lastAction=tapped verified Download Now button"
				+ ", fallback=stop-game-and-release-slot, retryAt=" + retryAt
				+ ", reason=" + reason
				+ ", snapshot=" + snapshot.logToken()
				+ ", snapshotBasis=" + snapshot.basis() + ".");
		throw new ProfileCooldownException(reason, retryAt, new ActionRequiredContext(
				"startup.resource-download-timeout",
				"Required game resources did not finish downloading",
				"Resource download completed and home/world available",
				"Resource download remained incomplete for ten minutes",
				"Tapped the verified Download Now button, then waited without further input",
				"Stop the game, release the slot, and retry initialization after fifteen minutes"))
				.withEvidencePath(snapshot.saved() ? snapshot.relativePath() : "");
	}

	/**
	 * Checks for reconnect state popup.
	 * 
	 * <p>
	 * If the reconnect popup is detected, throws ProfileInReconnectStateException
	 * to notify the queue that the profile needs to reconnect before automation
	 * can continue.
	 * 
	 * @throws ProfileInReconnectStateException if reconnect popup is found
	 */
	private void checkForReconnectState() {
		RawImageData frame = captureStartupFrame("reconnect-state inspection");
		ImageSearchResultData reconnect = emuManager.locatePattern(
				EMULATOR_NUMBER, frame, TemplatesEnum.GAME_HOME_RECONNECT, STARTUP_PATTERN_THRESHOLD);

		if (reconnect.isFound()) {
			throw new ProfileInReconnectStateException(
					"Profile " + profile.getName() + " is in a reconnect state and cannot execute the task: "
							+ taskName);
		}
	}

	/**
	 * Handles the case where home screen was not found after all attempts.
	 * 
	 * <p>
	 * Strategy after known startup-state checks and passive waiting are exhausted:
	 * <ol>
	 * <li>Verify that Whiteout Survival owns the foreground window</li>
	 * <li>Send Android Back at most once</li>
	 * <li>Re-run only verified startup handlers while waiting for home/world</li>
	 * <li>Otherwise enter a cooldown that stops only the game and releases the slot</li>
	 * </ol>
	 */
	private boolean recoverUnknownStartupBlocker(int checks, Duration waited) {
		boolean gameForeground = isGameForeground();
		if (StartupRecoveryPolicy.forUnknownBlocker(gameForeground, unknownBlockerBackAttempts)
				== StartupRecoveryPolicy.UnknownBlockerAction.TRY_GAME_BACK) {
			unknownBlockerBackAttempts++;
			lastVerifiedStartupState = "unknown startup screen with Whiteout Survival foreground";
			logWarning("Home/world remained unavailable after " + checks + " passive checks in "
					+ waited.toSeconds() + " s. Whiteout Survival owns the foreground window; sending bounded Android Back recovery "
					+ unknownBlockerBackAttempts + "/"
					+ StartupRecoveryPolicy.MAX_UNKNOWN_BLOCKER_BACK_ATTEMPTS + ".");
			pressBack();
			lastVerifiedStartupState = "bounded Android Back sent to foreground game";

			for (int attempt = 1; attempt <= MAX_UNKNOWN_BLOCKER_POSTCONDITION_ATTEMPTS; attempt++) {
				sleepTask(UNKNOWN_BLOCKER_BACK_SETTLE_MS);
				if (searchForHomeScreen()) {
					lastVerifiedStartupState = "home/world screen after bounded Android Back";
					logInfo("Home screen found after one bounded Android Back recovery.");
					return true;
				}

				checkForReconnectState();
				if (dismissWelcomeBackIfPresent()) {
					logInfo("Verified Welcome back dialog dismissed after bounded Android Back recovery.");
					continue;
				}
				if (dismissCloseableStartupOverlayIfPresent()) {
					logInfo("Verified closeable startup overlay dismissed after bounded Android Back recovery.");
				}
				if (dismissTrekExitHintIfPresent()) {
					logInfo("Verified Trek exit hint dismissed after bounded Android Back recovery.");
				}
			}
		}

		deferUnknownStartupBlocker(gameForeground);
		return false;
	}

	private boolean isGameForeground() {
		return emuManager.isPackageRunning(EMULATOR_NUMBER, EmulatorController.GAME.getPackageName());
	}

	private void deferUnknownStartupBlocker(boolean gameForeground) {
		LocalDateTime retryAt = LocalDateTime.now().plus(StartupRecoveryPolicy.UNKNOWN_BLOCKER_COOLDOWN);
		String reason = "home/world remained unavailable after bounded in-game recovery";
		StartupBlockerSnapshots.Retention snapshot = retainTerminalSnapshot(
				StartupBlockerSnapshots.TYPE_INITIALIZE_BLOCKED);
		logError("Initialization blocked for profile=" + profile.getName()
				+ ", expected=home/world, observed=unknown-startup-blocker"
				+ ", gameForeground=" + gameForeground
				+ ", lastAction=" + (unknownBlockerBackAttempts > 0 ? "bounded-android-back" : "none")
				+ ", recoveryAttempts=" + unknownBlockerBackAttempts
				+ "/" + StartupRecoveryPolicy.MAX_UNKNOWN_BLOCKER_BACK_ATTEMPTS
				+ ", fallback=stop-game-and-release-slot, retryAt=" + retryAt
				+ ", reason=" + reason
				+ ", snapshot=" + snapshot.logToken()
				+ ", snapshotBasis=" + snapshot.basis() + ".");
		throw new ProfileCooldownException(reason, retryAt, new ActionRequiredContext(
				"startup.home-unavailable-after-game-back",
				"Startup remains blocked after automatic recovery",
				"home/world",
				"unsupported startup screen",
				gameForeground
						? "One bounded Android Back sent only while Whiteout Survival owned the foreground window"
						: "No input sent because Whiteout Survival did not own the foreground window",
				"Stop the game, release the slot, and retry initialization after fifteen minutes"))
				.withEvidencePath(snapshot.saved() ? snapshot.relativePath() : "");
	}

	/**
	 * Saves the last decision frame before the queue stops the game.
	 * A missing frame gets one fresh capture, marked best-effort. Failure
	 * does not replace the cooldown.
	 */
	private StartupBlockerSnapshots.Retention retainTerminalSnapshot(String type) {
		return retainTerminalSnapshot(type, lastStartupFrame);
	}

	private StartupBlockerSnapshots.Retention retainTerminalSnapshot(String type, RawImageData decisionFrame) {
		StartupBlockerSnapshots.Retention retention = StartupBlockerSnapshots.retain(
				startupSnapshots,
				decisionFrame,
				() -> captureStartupFrame("terminal startup snapshot"),
				type,
				Instant.now());
		if (!retention.saved()) {
			logWarning("Startup snapshot was not saved; cooldown continues without screen evidence.");
		}
		return retention;
	}

	private void verifyAndSwitchCharacter() {
		if ((profile.getCharacterName() == null || profile.getCharacterName().isBlank())
				&& (profile.getCharacterId() == null || profile.getCharacterId().isBlank())) {
			return;
		}
		if (!waitForSettledHomeScreen()) {
			throw characterCooldown("Home screen was not stable before the character check");
		}

		MatchStatus initial = inspectCharacter();
		if (initial == MatchStatus.MATCH) {
			return;
		}
		if (initial == MatchStatus.UNKNOWN) {
			throw characterCooldown("Active character identity could not be verified");
		}
		if (!characterSwitchHelper.switchToCharacter(profile)) {
			throw characterCooldown("Configured character could not be selected safely");
		}

		sleepTask(CharacterSwitchHelper.CHARACTER_SWITCH_RELOAD_DELAY_MS);
		if (!waitForSettledHomeScreen() || inspectCharacter() != MatchStatus.MATCH) {
			throw characterCooldown("Active character identity was not verified after switching");
		}
	}

	private MatchStatus inspectCharacter() {
		return inspectWithOneRecovery(
				() -> characterSwitchHelper.inspectCurrentCharacter(profile),
				() -> {
					logInfo("Chief Profile was not verified; handling startup popups once and re-reading the identity.");
					return waitForHomeScreen();
				});
	}

	/**
	 * Offers can open several seconds after the home screen, so a fixed settle wait cannot catch
	 * them all. An unreadable identity gets one recovery through the normal startup handlers
	 * (verified close cross, Welcome back, one bounded Back) and one more read. A mismatch or a
	 * match is final, and a failed recovery stays unknown.
	 */
	static MatchStatus inspectWithOneRecovery(Supplier<MatchStatus> inspect, BooleanSupplier recoverHome) {
		MatchStatus status = inspect.get();
		if (status != MatchStatus.UNKNOWN) {
			return status;
		}
		return recoverHome.getAsBoolean() ? inspect.get() : MatchStatus.UNKNOWN;
	}

	/**
	 * Waits for late startup popups before opening Chief Profile, then requires the home screen
	 * again from a fresh frame. The normal startup handlers close anything that opened meanwhile.
	 */
	private boolean waitForSettledHomeScreen() {
		sleepTask(HOME_SETTLE_BEFORE_CHARACTER_CHECK_MS);
		logInfo("Re-checking the home screen after " + HOME_SETTLE_BEFORE_CHARACTER_CHECK_MS
				+ " ms so late startup popups are handled before the character check.");
		return waitForHomeScreen();
	}

	private ProfileCooldownException characterCooldown(String reason) {
		isStarted = false;
		LocalDateTime retryAt = LocalDateTime.now().plus(StartupRecoveryPolicy.UNKNOWN_BLOCKER_COOLDOWN);
		StartupBlockerSnapshots.Retention snapshot = retainTerminalSnapshot(
				StartupBlockerSnapshots.TYPE_INITIALIZE_BLOCKED, null);
		logWarning("Character initialization blocked for profile=" + profile.getName()
				+ ", expected=configured active character, observed=" + reason
				+ ", fallback=stop-game-and-release-slot, retryAt=" + retryAt
				+ ", snapshot=" + snapshot.logToken() + ", snapshotBasis=" + snapshot.basis());
		return new ProfileCooldownException(reason, retryAt)
				.withEvidencePath(snapshot.saved() ? snapshot.relativePath() : "");
	}

	/**
	 * Handles successful initialization.
	 * 
	 * <p>
	 * Reads the current stamina value from the profile screen and stores it
	 * in the StaminaService for use by other tasks.
	 * 
	 * <p>
	 * After this method completes, the task ends without rescheduling
	 * (recurring=false is already set at the start of execute()).
	 */
	private void handleInitializationSuccess() {
		logInfo("Initialization successful. Reading initial stamina value.");
		staminaHelper.updateStaminaFromHud();
		logInfo("Initialization task completed successfully.");
	}

	/**
	 * Specifies that this task can start from any screen location.
	 * Since this is the first task, the screen state is unknown.
	 * 
	 * @return LaunchPoint.ANY
	 */
	@Override
	protected LaunchPoint getRequiredStartLocation() {
		return LaunchPoint.ANY;
	}

	/**
	 * Indicates that this task does not provide daily mission progress.
	 * 
	 * @return false
	 */
	@Override
	public boolean provideDailyMissionProgress() {
		return false;
	}
}
