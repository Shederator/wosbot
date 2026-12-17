package dev.frostguard.tasks.events;

import dev.frostguard.api.configs.TpDailyTaskEnum;
import dev.frostguard.api.domain.AccountDescriptor;
import dev.frostguard.api.domain.RawImageData;
import dev.frostguard.engine.diagnostics.DiagnosticSnapshotStore;
import dev.frostguard.vision.ocr.OcrEngine;
import dev.frostguard.vision.ocr.ResilientOcrExecutor;
import java.awt.Color;
import java.awt.Font;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class JourneyOfLightQueueVisitTest {
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 17, 22, 44);
    @TempDir Path workspace;

    @Test
    void incompleteVisitsRetainTheEarliestReadTimerAndSaveDiagnostics() throws Exception {
        var routine = new FrameRoutine(workspace);
        routine.frame = frame(false, true);
        routine.scanAndScheduleQueues();
        assertEquals(NOW.plusMinutes(5), routine.last());
        assertTrue(routine.warnings.getLast().contains("snapshot=logs/snapshot/journeyoflight/"));
        String warning = routine.warnings.getLast();
        String path = warning.substring(warning.indexOf("logs/snapshot/"), warning.indexOf(".png") + 4);
        assertNotNull(ImageIO.read(workspace.resolve(path).toFile()));
        routine.frame = frame(true, true);
        routine.clock = NOW.plusMinutes(5);
        routine.scanAndScheduleQueues();
        assertEquals(NOW.plusMinutes(10), routine.last());
        routine.clock = NOW.plusMinutes(10);
        routine.scanAndScheduleQueues();
        assertEquals(NOW.plusHours(6).plusMinutes(30).plusSeconds(46), routine.last());
        assertEquals(3, routine.scheduled.size());
    }

    @Test
    void realOrangeAndBlueAvailableSlotsScheduleEarliestTimer() throws Exception {
        var image = ImageIO.read(Objects.requireNonNull(getClass().getResource("/journey-of-light/orange-slot-redacted.png")));
        byte[] pixels = new byte[image.getWidth() * image.getHeight() * 4];
        for (int y = 0; y < image.getHeight(); y++) for (int x = 0; x < image.getWidth(); x++) {
            int rgb = image.getRGB(x, y), i = (y * image.getWidth() + x) * 4;
            pixels[i] = (byte) (rgb >> 16); pixels[i + 1] = (byte) (rgb >> 8);
            pixels[i + 2] = (byte) rgb; pixels[i + 3] = (byte) 255;
        }
        var routine = new FrameRoutine(workspace);
        routine.frame = RawImageData.capture(pixels, image.getWidth(), image.getHeight(), 32);
        routine.failOrangeBlockRead = true;
        routine.scanAndScheduleQueues();
        assertEquals(NOW.plusHours(5).plusMinutes(17).plusSeconds(36), routine.last());
        assertTrue(routine.warnings.isEmpty());
    }

    @Test
    void availableSlotsAreNominalAndEarliestTimerWins() throws Exception {
        var routine = new FrameRoutine(workspace);
        routine.frame = frame(false, false);
        routine.scanAndScheduleQueues();
        assertEquals(NOW.plusHours(6).plusMinutes(30).plusSeconds(46), routine.last());
        assertTrue(routine.warnings.isEmpty());
        assertFalse(Files.exists(workspace.resolve("logs/snapshot/journeyoflight")));
    }

    @Test
    void noReadableTimerAfterThreeVisitsUsesReset() throws Exception {
        var routine = new FrameRoutine(workspace);
        routine.frame = frame(true, true);
        for (int i = 0; i < 3; i++) {
            routine.clock = NOW.plusMinutes(5L * i);
            routine.scanAndScheduleQueues();
        }
        assertEquals(NOW.plusDays(1), routine.last());
    }

    @Test
    void claimInvalidatesOldDeadlineAndNewReadingReplacesIt() throws Exception {
        var routine = new FrameRoutine(workspace);
        routine.frame = frame(false, true);
        routine.scanAndScheduleQueues();
        routine.invalidateClaimedSlot(0, "Claim");
        routine.frame = replacementFrame();
        routine.clock = NOW.plusMinutes(5);
        routine.scanAndScheduleQueues();
        routine.frame = frame(true, true);
        routine.clock = NOW.plusMinutes(10);
        routine.scanAndScheduleQueues();
        assertEquals(NOW.plusMinutes(5).plusHours(7).plusMinutes(59).plusSeconds(55), routine.last());
    }

    @Test
    void detectsClaimableChestClaimsAndSchedulesReplacementTimer() throws Exception {
        var routine = new FrameRoutine(workspace);
        routine.frame = frame(true, false);
        routine.scanAndScheduleQueues();
        routine.clock = NOW.plusMinutes(5);
        routine.frame = claimableFrame();
        routine.afterClaim = frame(true, false);
        routine.claimCompletedExpeditions();
        assertEquals(1, routine.claimTaps);
        routine.scanAndScheduleQueues();
        routine.frame = frame(true, true);
        routine.clock = NOW.plusMinutes(10);
        routine.scanAndScheduleQueues();
        assertEquals(NOW.plusMinutes(5).plusHours(7).plusMinutes(59).plusSeconds(55), routine.last());
    }

    @Test
    void detectedChestDiscardsOldDeadlineWhenReplacementIsUnreadable() throws Exception {
        var routine = new FrameRoutine(workspace);
        routine.frame = frame(true, false);
        routine.scanAndScheduleQueues();
        routine.clock = NOW.plusMinutes(5);
        routine.frame = claimableFrame();
        routine.afterClaim = frame(true, true);
        routine.claimCompletedExpeditions();
        routine.scanAndScheduleQueues();
        routine.clock = NOW.plusMinutes(10);
        routine.scanAndScheduleQueues();
        assertEquals(NOW.plusDays(1), routine.last());
    }

    private static RawImageData claimableFrame() throws Exception {
        BufferedImage image = ImageIO.read(Objects.requireNonNull(JourneyOfLightQueueVisitTest.class.getResource("/journey-of-light/claimable-redacted.png")));
        byte[] pixels = new byte[image.getWidth() * image.getHeight() * 4];
        for (int y = 0; y < image.getHeight(); y++) for (int x = 0; x < image.getWidth(); x++) {
            int rgb = image.getRGB(x, y), i = (y * image.getWidth() + x) * 4;
            pixels[i] = (byte) (rgb >> 16); pixels[i + 1] = (byte) (rgb >> 8);
            pixels[i + 2] = (byte) rgb; pixels[i + 3] = (byte) 255;
        }
        return RawImageData.capture(pixels, image.getWidth(), image.getHeight(), 32);
    }

    private static RawImageData replacementFrame() throws Exception {
        RawImageData raw = frame(false, true);
        RawImageData source = frame(false, false);
        byte[] destination = raw.getFrameBytes();
        byte[] original = source.getFrameBytes();
        for (int y = 1034; y < 1061; y++) {
            System.arraycopy(original, (y * 720 + 230) * 4, destination, (y * 720 + 58) * 4, 112 * 4);
        }
        return raw;
    }

    private static RawImageData frame(boolean hideFirst, boolean hideSecond) throws Exception {
        BufferedImage image = ImageIO.read(Objects.requireNonNull(JourneyOfLightQueueVisitTest.class.getResource("/journey-of-light/timers-redacted.png")));
        var g = image.createGraphics();
        g.setColor(new Color(55, 87, 118));
        if (hideFirst) g.fillRect(58, 1034, 112, 27);
        if (hideSecond) g.fillRect(230, 1034, 112, 27);
        g.setColor(Color.WHITE);
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 18));
        if (hideFirst) g.drawString("XXXXXXX", 59, 1054);
        if (hideSecond) g.drawString("XXXXXXX", 231, 1054);
        g.dispose();
        byte[] pixels = new byte[image.getWidth() * image.getHeight() * 4];
        for (int y = 0; y < image.getHeight(); y++) for (int x = 0; x < image.getWidth(); x++) {
            int rgb = image.getRGB(x, y), i = (y * image.getWidth() + x) * 4;
            pixels[i] = (byte) (rgb >> 16); pixels[i + 1] = (byte) (rgb >> 8);
            pixels[i + 2] = (byte) rgb; pixels[i + 3] = (byte) 255;
        }
        RawImageData raw = new RawImageData() { @Override public boolean isValid() { return false; } };
        raw.setFrameBytes(pixels); raw.setScanlineWidth(image.getWidth());
        raw.setScanlineCount(image.getHeight()); raw.setColorDepth(32);
        return raw;
    }

    private static class FrameRoutine extends JourneyofLightRoutine {
        final Path workspace;
        final List<LocalDateTime> scheduled = new ArrayList<>();
        final List<String> warnings = new ArrayList<>();
        LocalDateTime clock = NOW;
        RawImageData frame;
        RawImageData afterClaim;
        int claimTaps;
        boolean failOrangeBlockRead;
        FrameRoutine(Path workspace) {
            super(new AccountDescriptor(1L, "Test", "1", true, 1L, 30L), TpDailyTaskEnum.EVENT_JOURNEY_OF_LIGHT);
            this.workspace = workspace;
            var reader = (ResilientOcrExecutor.TextExtractor) (cfg, a, b) -> {
                if (failOrangeBlockRead && a.getX() == 528
                        && cfg.textLayout() == dev.frostguard.api.domain.OcrSettingsData.TextLayout.TEXT_BLOCK) {
                    return "unreadable";
                }
                return OcrEngine.recognizeText(frame, a, b, cfg);
            };
            stringHelper = new ResilientOcrExecutor<>(reader);
            textHelper = new ResilientOcrExecutor<>(reader);
        }
        LocalDateTime last() { return scheduled.getLast(); }
        @Override LocalDateTime now() { return clock; }
        @Override LocalDateTime dailyReset() { return NOW.plusDays(1); }
        @Override RawImageData captureQueueFrame() { assertFalse(frame.isValid()); return frame; }
        @Override DiagnosticSnapshotStore diagnosticSnapshotStore() { return new DiagnosticSnapshotStore(workspace); }
        @Override public void tapInside(dev.frostguard.api.domain.PointData a, dev.frostguard.api.domain.PointData b, int count, int delay) {
            claimTaps++;
            frame = afterClaim;
        }
        @Override public void reschedule(LocalDateTime time) { scheduled.add(time); }
        @Override public void logWarning(String message) { warnings.add(message); }
        @Override public void logInfo(String message) { }
    }
}
