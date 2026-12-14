package dev.frostguard.tasks.pets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import dev.frostguard.api.configs.TpDailyTaskEnum;
import dev.frostguard.api.domain.AccountDescriptor;
import dev.frostguard.api.domain.RawImageData;
import dev.frostguard.api.runtime.WorkspacePaths;
import dev.frostguard.engine.diagnostics.DiagnosticSnapshotStore;
import dev.frostguard.tasks.pets.PetSkillsRoutine.PetSkill;
import dev.frostguard.vision.ocr.ResilientOcrExecutor;

/** Drives the cooldown line text through the production parser, tracking, and final reschedule. */
class PetSkillsCooldownScheduleTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 5, 10, 0);

    @TempDir
    Path workspace;

    @BeforeAll
    static void createTestWorkspace() throws IOException {
        Files.createDirectories(WorkspacePaths.current().root());
    }

    @Test
    void schedulesTheEarliestOfSeveralReadCooldowns() {
        TestRoutine routine = new TestRoutine(workspace, null);

        routine.read(PetSkill.STAMINA, "On cooldown: 22:39:21");
        routine.read(PetSkill.FOOD, "On cooldown: 03:41:07");
        routine.read(PetSkill.TREASURE, "On cooldown: 1d 22:39:23");
        routine.finalizeRescheduling();

        assertEquals(List.of(NOW.plusHours(3).plusMinutes(41).plusSeconds(7)), routine.scheduledTimes);
        assertTrue(routine.lastInfo().contains("FOOD cooldown"), routine.lastInfo());
        assertFalse(routine.lastInfo().contains("fallback"), routine.lastInfo());
    }

    @Test
    void schedulesAnUnreadableCooldownAsANamedFiveMinuteFallback() {
        TestRoutine routine = new TestRoutine(workspace, null);

        routine.read(PetSkill.STAMINA, "On cooldown: 22:39:21");
        routine.read(PetSkill.TREASURE, "81d22:40:13");
        routine.finalizeRescheduling();

        assertEquals(List.of(NOW.plusMinutes(5)), routine.scheduledTimes);
        assertTrue(routine.lastInfo().contains("TREASURE cooldown unreadable; 5-minute fallback"),
                routine.lastInfo());
        assertFalse(routine.infoMessages.stream().anyMatch(line -> line.contains("TREASURE skill cooldown until")),
                () -> "fallback logged as a read cooldown: " + routine.infoMessages);
    }

    @Test
    void aReadCooldownSoonerThanTheFallbackStillWins() {
        TestRoutine routine = new TestRoutine(workspace, null);

        routine.read(PetSkill.TREASURE, "55");
        routine.read(PetSkill.STAMINA, "On cooldown: 00:02:10");
        routine.finalizeRescheduling();

        assertEquals(List.of(NOW.plusMinutes(2).plusSeconds(10)), routine.scheduledTimes);
        assertTrue(routine.lastInfo().contains("STAMINA cooldown"), routine.lastInfo());
        assertFalse(routine.lastInfo().contains("fallback"), routine.lastInfo());
    }

    @Test
    void retainsTheSelectedPanelWhenTheCooldownIsUnreadable() throws IOException {
        RawImageData frame = bitsPerPixelFrameReportedInvalid();
        assertEquals(32, frame.getColorDepth());
        assertFalse(frame.isValid());
        TestRoutine routine = new TestRoutine(workspace, frame);

        routine.read(PetSkill.TREASURE, "55");

        String warning = routine.warningMessages.getLast();
        assertTrue(warning.contains("TREASURE"), warning);
        assertTrue(warning.contains("05-12-2026 10:05:00"), warning);
        String marker = "snapshot=logs/snapshot/petskills/";
        assertTrue(warning.contains(marker), warning);
        String path = warning.substring(warning.indexOf("logs/snapshot/"), warning.indexOf(".png") + 4);
        BufferedImage saved = ImageIO.read(workspace.resolve(path).toFile());
        assertNotNull(saved, "saved panel must be a readable PNG");
        assertEquals(2, saved.getWidth());
    }

    @Test
    void doesNotCaptureThePanelWhenTheCooldownIsRead() {
        TestRoutine routine = new TestRoutine(workspace, bitsPerPixelFrameReportedInvalid());

        routine.read(PetSkill.STAMINA, "On cooldown: 22:39:21");

        assertFalse(Files.exists(workspace.resolve("logs/snapshot/petskills")));
    }

    private static RawImageData bitsPerPixelFrameReportedInvalid() {
        RawImageData frame = new RawImageData() {
            @Override
            public boolean isValid() {
                return false;
            }
        };
        frame.setFrameBytes(new byte[2 * 2 * 4]);
        frame.setScanlineWidth(2);
        frame.setScanlineCount(2);
        frame.setColorDepth(32);
        return frame;
    }

    private static final class TestRoutine extends PetSkillsRoutine {
        private static final AccountDescriptor PROFILE = new AccountDescriptor(
                999L, "Synthetic Pet Skills", "review", true, 0L, 0L);

        private final Path workspace;
        private final RawImageData frame;
        private final List<LocalDateTime> scheduledTimes = new ArrayList<>();
        private final List<String> infoMessages = new ArrayList<>();
        private final List<String> warningMessages = new ArrayList<>();
        private String cooldownLine;

        private TestRoutine(Path workspace, RawImageData frame) {
            super(PROFILE, TpDailyTaskEnum.PET_SKILLS);
            this.workspace = workspace;
            this.frame = frame;
            this.durationHelper = new ResilientOcrExecutor<>((settings, topLeft, bottomRight) -> cooldownLine);
        }

        private void read(PetSkill skill, String line) {
            cooldownLine = line;
            readAndTrackCooldown(skill);
        }

        private String lastInfo() {
            return infoMessages.getLast();
        }

        @Override
        LocalDateTime now() {
            return NOW;
        }

        @Override
        RawImageData captureDiagnosticFrame() {
            return frame;
        }

        @Override
        DiagnosticSnapshotStore diagnosticSnapshotStore() {
            return new DiagnosticSnapshotStore(workspace);
        }

        @Override
        public void reschedule(LocalDateTime time) {
            scheduledTimes.add(time);
        }

        @Override
        public void logInfo(String message) {
            infoMessages.add(message);
        }

        @Override
        public void logWarning(String message) {
            warningMessages.add(message);
        }
    }
}
