package dev.frostguard.engine.helper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import dev.frostguard.api.domain.RawImageData;
import dev.frostguard.engine.diagnostics.DiagnosticSnapshotStore;
import dev.frostguard.engine.service.StaminaService;

class StaminaHelperHudReadTest {

    @TempDir
    Path workspace;

    @Test
    void directHudEntryPersistsTheReadingAndCleansUpOnce() {
        StaminaService service = StaminaService.getServices();
        RecordingHudUi ui = new RecordingHudUi(42);
        StaminaHelper helper = new StaminaHelper(service, 9301L, ui);

        helper.updateStaminaFromHud();

        assertEquals(List.of("open-hud", "read", "cleanup"), ui.events);
        assertEquals(1, ui.dialogOpenCount);
        assertEquals(1, ui.ocrCount);
        assertEquals(5, ui.ocrAttempts);
        assertEquals(200L, ui.ocrRetryMs);
        assertEquals(1, ui.cleanupCount);
        assertEquals(42, service.findCurrentStamina(9301L).orElseThrow());
    }

    @Test
    void exhaustedOcrCapturesStaminaFailureBeforeOneCleanup() throws IOException {
        StaminaService service = StaminaService.getServices();
        RecordingHudUi ui = new RecordingHudUi(null);
        SnapshotStaminaHelper helper = new SnapshotStaminaHelper(service, 9302L, ui, workspace);

        helper.updateStaminaFromHud();

        assertTrue(service.findCurrentStamina(9302L).isEmpty());
        assertEquals(List.of("open-hud", "read", "snapshot", "cleanup"), ui.events);
        assertEquals(1, ui.cleanupCount);
        assertEquals(1, helper.captureCount);
        assertTrue(helper.snapshotResult.startsWith("snapshot=logs/snapshot/stamina/"));
        Path captures = workspace.resolve("logs/snapshot/stamina");
        try (var files = Files.list(captures)) {
            List<Path> saved = files.toList();
            assertEquals(1, saved.size());
            assertTrue(saved.getFirst().getFileName().toString().endsWith("-ocr-failed.png"));
        }
    }

    @Test
    void disabledDiagnosticsDoNotCaptureOrWriteAFile() {
        StaminaService service = StaminaService.getServices();
        RecordingHudUi ui = new RecordingHudUi(null);
        SnapshotStaminaHelper helper = new SnapshotStaminaHelper(service, 9303L, ui, workspace);
        helper.snapshotsEnabled = false;

        helper.updateStaminaFromHud();

        assertTrue(service.findCurrentStamina(9303L).isEmpty());
        assertEquals(List.of("open-hud", "read", "cleanup"), ui.events);
        assertEquals(0, helper.captureCount);
        assertEquals(1, ui.cleanupCount);
        assertEquals("snapshot=disabled", helper.snapshotResult);
        assertTrue(Files.notExists(workspace.resolve("logs/snapshot/stamina")));
    }

    @Test
    void readExceptionLeavesStaminaUnknownAndStillCleansUp() {
        StaminaService service = StaminaService.getServices();
        RecordingHudUi ui = new RecordingHudUi(null);
        ui.failRead = true;
        StaminaHelper helper = new StaminaHelper(service, 9304L, ui);

        helper.updateStaminaFromHud();

        assertTrue(service.findCurrentStamina(9304L).isEmpty());
        assertEquals(List.of("open-hud", "read", "cleanup"), ui.events);
        assertEquals(1, ui.cleanupCount);
    }

    @Test
    void smallDifferenceOnTheHudIsTakenWithoutATap() {
        RecordingHudUi ui = new RecordingHudUi(null);
        ui.hudNumber = 56;

        assertEquals(56, syncedFrom(58, 9311L, ui));
        assertTrue(ui.events.isEmpty());
    }

    @Test
    void unreadableHudNumberKeepsTheTrackedValue() {
        RecordingHudUi ui = new RecordingHudUi(null);

        assertEquals(58, syncedFrom(58, 9312L, ui));
        assertTrue(ui.events.isEmpty());
    }

    @Test
    void largeDifferenceOnTheHudIsSettledByTheDialog() {
        RecordingHudUi misread = new RecordingHudUi(117);
        misread.hudNumber = 7;
        RecordingHudUi spentByHand = new RecordingHudUi(20);
        spentByHand.hudNumber = 20;

        assertEquals(117, syncedFrom(116, 9313L, misread));
        assertEquals(20, syncedFrom(180, 9314L, spentByHand));
        assertEquals(List.of("open-hud", "read", "cleanup"), misread.events);
    }

    private static int syncedFrom(int tracked, long account, RecordingHudUi ui) {
        StaminaService service = StaminaService.getServices();
        service.setStamina(account, tracked);
        new StaminaHelper(service, account, ui).syncWithHudNumber();
        return service.getCurrentStamina(account);
    }

    private static final class RecordingHudUi implements StaminaHelper.HudStaminaUi {
        private final Integer reading;
        private Integer hudNumber;
        private boolean failRead;
        private final List<String> events = new ArrayList<>();
        private int dialogOpenCount;
        private int ocrCount;
        private int ocrAttempts;
        private long ocrRetryMs;
        private int cleanupCount;

        private RecordingHudUi(Integer reading) {
            this.reading = reading;
        }

        @Override
        public void openStaminaDialog(int settleMs) {
            events.add("open-hud");
            dialogOpenCount++;
        }

        @Override
        public Integer readHudNumber() {
            return hudNumber;
        }

        @Override
        public Integer readStamina(int attempts, long retryMs) {
            events.add("read");
            ocrCount++;
            ocrAttempts = attempts;
            ocrRetryMs = retryMs;
            if (failRead) {
                throw new IllegalStateException("simulated OCR failure");
            }
            return reading;
        }

        @Override
        public void cleanup() {
            events.add("cleanup");
            cleanupCount++;
        }
    }

    private static final class SnapshotStaminaHelper extends StaminaHelper {
        private final RecordingHudUi ui;
        private final DiagnosticSnapshotStore snapshots;
        private boolean snapshotsEnabled = true;
        private int captureCount;
        private String snapshotResult;

        private SnapshotStaminaHelper(StaminaService persistence, Long accountKey,
                                      RecordingHudUi ui, Path workspace) {
            super(persistence, accountKey, ui);
            this.ui = ui;
            this.snapshots = new DiagnosticSnapshotStore(workspace);
        }

        @Override
        RawImageData captureStaminaDiagnosticFrame() {
            captureCount++;
            ui.events.add("snapshot");
            return RawImageData.capture(new byte[2 * 2 * 4], 2, 2, 32);
        }

        @Override
        DiagnosticSnapshotStore diagnosticSnapshotStore() {
            return snapshots;
        }

        @Override
        boolean diagnosticSnapshotsEnabled() {
            return snapshotsEnabled;
        }

        @Override
        String retainStaminaOcrFailureSnapshot() {
            snapshotResult = super.retainStaminaOcrFailureSnapshot();
            return snapshotResult;
        }
    }
}
