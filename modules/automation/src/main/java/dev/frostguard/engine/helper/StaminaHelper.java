package dev.frostguard.engine.helper;

import dev.frostguard.api.configs.TemplatesEnum;
import dev.frostguard.api.configs.TpMessageSeverityEnum;
import dev.frostguard.api.domain.AccountDescriptor;
import dev.frostguard.api.domain.RawImageData;
import dev.frostguard.engine.diagnostics.DiagnosticSnapshotStore;
import dev.frostguard.engine.emulator.EmulatorController;
import dev.frostguard.engine.input.TapInteractionService;
import dev.frostguard.engine.input.TapJitterPolicy;
import dev.frostguard.engine.nav.CommonGameAreas;
import dev.frostguard.engine.nav.CommonOCRSettings;
import dev.frostguard.engine.schedule.StaminaWaitScheduler;
import dev.frostguard.engine.service.LoggingService;
import dev.frostguard.engine.service.StaminaService;
import dev.frostguard.vision.convert.GameTimeUtils;
import dev.frostguard.vision.convert.ImageConverter;
import dev.frostguard.vision.convert.RegexNumberParser;
import dev.frostguard.vision.logging.ProfileContextLogger;
import dev.frostguard.vision.ocr.ResilientOcrExecutor;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Optional;

// Orchestrates stamina tracking: OCR reads, regen delay computation,
// availability gating, item top-ups, and travel time parsing.
public class StaminaHelper {

    private static final int STAMINA_DIALOG_SETTLE_MS = 1000;
    private static final long ITEM_ROW_TIMEOUT_MS = 4_000L;
    private static final long ITEM_ROW_CHECK_PAUSE_MS = 200L;
    private static final int STAMINA_OCR_ATTEMPTS = 5;
    private static final long STAMINA_OCR_RETRY_MS = 200L;

    private final EmulatorController device;
    private final String deviceSlot;
    private final TapInteractionService taps;
    private final ResilientOcrExecutor<Integer> numberReader;
    private final StaminaService persistence;
    private final Long accountKey;
    private final ProfileContextLogger trace;
    private final MarchHelper marchSupport;
    private final String accountLabel;
    private final LoggingService centralLog;
    private final StaminaItemTopUpFlow itemTopUpFlow;
    private final HudStaminaUi hudStaminaUi;

    interface HudStaminaUi {
        void openStaminaDialog(int settleMs) throws Exception;
        Integer readStamina(int attempts, long retryMs) throws Exception;
        void cleanup() throws Exception;
    }

    public StaminaHelper(EmulatorController emuManager, String emulatorNumber,
                         ResilientOcrExecutor<Integer> integerHelper,
                         AccountDescriptor profile, MarchHelper marchHelper) {
        this.device = emuManager;
        this.deviceSlot = emulatorNumber;
        this.taps = TapInteractionService.forController(emuManager, emulatorNumber);
        this.numberReader = integerHelper;
        this.persistence = StaminaService.getServices();
        this.accountKey = profile.getId();
        this.trace = new ProfileContextLogger(StaminaHelper.class, profile);
        this.marchSupport = marchHelper;
        this.accountLabel = profile.getName();
        this.centralLog = LoggingService.obtain();
        this.itemTopUpFlow = new StaminaItemTopUpFlow(observed -> {
            int tracked = persistence.getCurrentStamina(accountKey);
            persistence.setStamina(accountKey, observed);
            emitInfo("Obtain-more dialog: synchronized tracked stamina " + tracked + " -> " + observed);
        });
        this.hudStaminaUi = new HudStaminaUi() {
            @Override
            public void openStaminaDialog(int settleMs) {
                taps.tapInside(CommonGameAreas.HUD_STAMINA_ENTRY, 1, settleMs);
            }

            @Override
            public Integer readStamina(int attempts, long retryMs) {
                return numberReader.attemptRecognition(
                        CommonGameAreas.STAMINA_OCR_AREA.topLeft(),
                        CommonGameAreas.STAMINA_OCR_AREA.bottomRight(),
                        attempts, retryMs,
                        CommonOCRSettings.STAMINA_DIALOG_SETTINGS,
                        RegexNumberParser::hasFractionSyntax,
                        RegexNumberParser::numerator);
            }

            @Override
            public void cleanup() {
                device.pressBack(deviceSlot);
            }
        };
    }

    StaminaHelper(StaminaService persistence, Long accountKey, HudStaminaUi hudStaminaUi) {
        this.device = null;
        this.deviceSlot = null;
        this.taps = null;
        this.numberReader = null;
        this.persistence = persistence;
        this.accountKey = accountKey;
        this.trace = null;
        this.marchSupport = null;
        this.accountLabel = "test";
        this.centralLog = null;
        this.itemTopUpFlow = null;
        this.hudStaminaUi = hudStaminaUi;
    }

    // Reads the stable City/World HUD entry via bounded OCR retries, persists, then closes its dialog.
    public void updateStaminaFromHud() {
        emitDebug("Opening HUD stamina dialog");
        long startMs = System.currentTimeMillis();

        try {
            hudStaminaUi.openStaminaDialog(STAMINA_DIALOG_SETTLE_MS);

            Integer reading = hudStaminaUi.readStamina(STAMINA_OCR_ATTEMPTS, STAMINA_OCR_RETRY_MS);

            if (reading == null) {
                String snapshot = retainStaminaOcrFailureSnapshot();
                emitWarn("Stamina OCR failed after " + STAMINA_OCR_ATTEMPTS + " attempts (elapsed "
                        + (System.currentTimeMillis() - startMs) + "ms); " + snapshot);
            } else {
                emitInfo("Stamina read: " + reading);
                persistence.setStamina(accountKey, reading);
            }
        } catch (Exception ex) {
            emitWarn("Stamina update error: " + ex.getMessage());
        } finally {
            // Safety navigation back
            try {
                hudStaminaUi.cleanup();
            } catch (Exception ex) {
                emitDebug("Press-back cleanup error: " + ex.getMessage());
            }
        }
    }

    /**
     * Uses Chief Stamina items until the HUD holds at least {@code targetStamina}, opening the
     * Obtain-more dialog from the City or World HUD. The structured result distinguishes a
     * confirmed item shortage from transient OCR or UI failures so callers can schedule safely.
     *
     * @param itemReserve number of items never to spend
     */
    public StaminaTopUpResult topUpFromHud(int targetStamina, int itemReserve) {
        taps.tapInside(CommonGameAreas.HUD_STAMINA_ENTRY, 1, 200);
        pause(1000);

        StaminaTopUpResult result = useItemsInOpenDialog(targetStamina, itemReserve);
        device.pressBack(deviceSlot);
        pause(500);
        return result;
    }

    RawImageData captureStaminaDiagnosticFrame() {
        return device.captureScreen(deviceSlot);
    }

    DiagnosticSnapshotStore diagnosticSnapshotStore() {
        return DiagnosticSnapshotStore.forCurrentWorkspace();
    }

    boolean diagnosticSnapshotsEnabled() {
        return diagnosticSnapshotStore().isEnabled();
    }

    String retainStaminaOcrFailureSnapshot() {
        if (!diagnosticSnapshotsEnabled()) {
            return "snapshot=disabled";
        }
        try {
            RawImageData frame = captureStaminaDiagnosticFrame();
            try {
                ImageConverter.toBufferedImage(frame);
            } catch (RuntimeException failure) {
                return "snapshot=unavailable; reason=capture-returned-no-valid-frame";
            }
            return diagnosticSnapshotStore().write(frame, "stamina", "ocr-failed", Instant.now())
                    .map(path -> "snapshot=" + path)
                    .orElse("snapshot=unavailable; reason=write-failed");
        } catch (RuntimeException failure) {
            return "snapshot=unavailable; reason=" + failure.getClass().getSimpleName();
        }
    }

    /** Same, but for the dialog the game opens itself when a red deploy cost is pressed. */
    public StaminaTopUpResult refillFromOpenDialog(int targetStamina, int itemReserve) {
        StaminaTopUpResult result = useItemsInOpenDialog(targetStamina, itemReserve);
        emitInfo("Closing obtain-more dialog");
        taps.tapNear(CommonGameAreas.STAMINA_DIALOG_CLOSE, TapJitterPolicy.DEFAULT_POINT_JITTER_RADIUS);
        pause(800);
        return result;
    }

    private StaminaTopUpResult useItemsInOpenDialog(int targetStamina, int itemReserve) {
        var itemRow = awaitItemRow();
        if (itemRow.isEmpty()) {
            emitWarn("Chief Stamina Use button not found in the obtain-more dialog");
            return StaminaTopUpResult.uiNotFound();
        }

        StaminaTopUpResult result = itemTopUpFlow.topUp(new StaminaItemTopUpFlow.Dialog() {
            @Override
            public Integer readCurrentStamina() {
                return readDialogNumber(CommonGameAreas.STAMINA_OCR_AREA,
                        CommonOCRSettings.STAMINA_DIALOG_SETTINGS, "current stamina");
            }

            @Override
            public Integer readItemCount() {
                return readDialogNumber(itemRow.get().itemCount(),
                        CommonOCRSettings.SPENT_STAMINA_SETTINGS, "chief stamina item count");
            }

            @Override
            public boolean useItem() {
                var currentRow = findItemRow();
                if (currentRow.isEmpty()) {
                    emitWarn("Chief Stamina Use button disappeared during top-up");
                    return false;
                }
                taps.tapInside(currentRow.get().useButton());
                pause(600);
                return true;
            }
        }, targetStamina, itemReserve);
        logTopUpResult(result, targetStamina, itemReserve);
        return result;
    }

    /**
     * The dialog can take seconds to draw right after a game start, and it grows while it opens. A count
     * read during that lost its last digit, so the row has to stand still on two checks.
     */
    private Optional<StaminaDialogRows.ItemRow> awaitItemRow() {
        long deadline = System.nanoTime() + ITEM_ROW_TIMEOUT_MS * 1_000_000L;
        Optional<StaminaDialogRows.ItemRow> previous = Optional.empty();
        while (true) {
            Optional<StaminaDialogRows.ItemRow> row = findItemRow();
            if (row.isPresent() && previous.isPresent() && row.get().standsWhere(previous.get())) {
                return row;
            }
            // One slow look may use up the time, so a row seen for the first time still gets its second check.
            boolean firstSighting = row.isPresent() && previous.isEmpty();
            if (Thread.currentThread().isInterrupted() || System.nanoTime() >= deadline && !firstSighting) {
                return Optional.empty();
            }
            previous = row;
            pause(ITEM_ROW_CHECK_PAUSE_MS);
        }
    }

    private Optional<StaminaDialogRows.ItemRow> findItemRow() {
        RawImageData frame = device.captureScreen(deviceSlot);
        return StaminaDialogRows.findItemRow(ImageConverter.toBufferedImage(frame),
                area -> device.locatePattern(deviceSlot, frame, TemplatesEnum.STAMINA_ITEM_USE_BUTTON,
                        area.topLeft(), area.bottomRight(), 85));
    }

    private void logTopUpResult(StaminaTopUpResult result, int targetStamina, int itemReserve) {
        String evidence = "status=" + result.status()
                + " observed=" + result.observedStamina()
                + " target=" + targetStamina
                + " itemCount=" + result.itemCount()
                + " reserve=" + itemReserve
                + " needed=" + result.itemsNeeded()
                + " final=" + result.finalStamina();
        if (result.successful()) {
            emitInfo("Stamina top-up result: " + evidence);
        } else {
            emitWarn("Stamina top-up result: " + evidence);
        }
    }

    private Integer readDialogNumber(dev.frostguard.api.domain.AreaData area,
                                     dev.frostguard.api.domain.OcrSettingsData settings, String label) {
        Integer value = numberReader.attemptRecognition(area.topLeft(), area.bottomRight(), 3, 100L, settings,
                txt -> RegexNumberParser.conformsTo(txt, CommonOCRSettings.NUMBER_PATTERN),
                txt -> RegexNumberParser.extractByPattern(txt, CommonOCRSettings.NUMBER_PATTERN));
        emitInfo("Obtain-more dialog: " + label + " = " + (value == null ? "unreadable" : value));
        return value;
    }

    private void pause(long ms) {
        try { Thread.sleep(ms); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }

    public void subtractStamina(Integer spent, boolean rally) {
        int deduction;
        if (spent != null) {
            deduction = spent;
        } else {
            deduction = rally ? 25 : 10;
        }
        emitDebug("Deducting " + deduction + " (current " + persistence.getCurrentStamina(accountKey) + ")");
        persistence.subtractStamina(accountKey, deduction);
    }

    public void addStamina(Integer amount) {
        if (amount == null) return;
        emitDebug("Crediting " + amount + " (current " + persistence.getCurrentStamina(accountKey) + ")");
        persistence.addStamina(accountKey, amount);
    }

    public int getCurrentStamina() {
        return persistence.getCurrentStamina(accountKey);
    }

    // Computes minutes needed for stamina to regenerate from current to target.
    public int staminaRegenerationTime(int current, int target) {
        int waitMinutes = Math.toIntExact(StaminaService.minutesToRegenerate(current, target));
        if (waitMinutes > 0) {
            emitDebug((target - current) + " points deficit → " + waitMinutes + " min wait");
        }
        return waitMinutes;
    }

    // Validates stamina and optionally march slots; reschedules on failure.
    // If verifyMarches is true, also checks march availability.
    public boolean checkStaminaAndMarchesOrReschedule(
            int min, int refresh, StaminaWaitScheduler scheduler) {
        return verifyReadiness(min, refresh, scheduler, true);
    }

    public boolean checkStaminaOrReschedule(
            int min, int refresh, StaminaWaitScheduler scheduler) {
        return verifyReadiness(min, refresh, scheduler, false);
    }

    private boolean verifyReadiness(int min, int refresh,
                                    StaminaWaitScheduler scheduler, boolean verifyMarches) {
        int level = persistence.getCurrentStamina(accountKey);
        emitInfo("Stamina check: " + level);

        if (level < min) {
            int regenMinutes = staminaRegenerationTime(level, refresh);
            LocalDateTime retry = LocalDateTime.now().plusMinutes(regenMinutes);
            scheduler.deferForStamina(min, refresh, retry);
            emitWarn("Insufficient (" + level + "/" + min + ") - retry " +
                    GameTimeUtils.formatCountdown(retry));
            return false;
        }

        if (verifyMarches && !marchSupport.checkMarchesAvailable()) {
            scheduler.reschedule(LocalDateTime.now().plusMinutes(1));
            emitWarn("No march slots - retry in 1 min");
            return false;
        }

        return true;
    }

    // ── logging shortcuts ────────────────────────────────────────────

    private void emitInfo(String msg) {
        String full = accountLabel + " - " + msg;
        if (trace != null) trace.info(full);
        if (centralLog != null) centralLog.emit(TpMessageSeverityEnum.INFO, "StaminaHelper", accountLabel, msg);
    }

    private void emitWarn(String msg) {
        String full = accountLabel + " - " + msg;
        if (trace != null) trace.warn(full);
        if (centralLog != null) centralLog.emit(TpMessageSeverityEnum.WARNING, "StaminaHelper", accountLabel, msg);
    }

    private void emitDebug(String msg) {
        String full = accountLabel + " - " + msg;
        if (trace != null) trace.debug(full);
        if (centralLog != null) centralLog.emit(TpMessageSeverityEnum.DEBUG, "StaminaHelper", accountLabel, msg);
    }
}
