package dev.frostguard.tasks.alliance;

import dev.frostguard.api.configs.TpDailyTaskEnum;
import dev.frostguard.api.domain.AccountDescriptor;
import dev.frostguard.api.domain.PointData;
import dev.frostguard.api.domain.RawImageData;
import dev.frostguard.engine.diagnostics.DiagnosticSnapshotStore;
import dev.frostguard.vision.convert.ImageConverter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.Objects;
import static org.junit.jupiter.api.Assertions.*;

class AllianceShopScrollFlowTest {
    @TempDir Path workspace;

    @Test
    void measuredSwipeSetsTheLastRowOffset() throws Exception {
        var routine = new FrameRoutine(workspace, fixture("shop-today.png", false), fixture("shop-today-scrolled.png", false));
        routine.scrollTodayToLastRow();
        var field = AllianceShopRoutine.class.getDeclaredField("gridScrollOffset");
        field.setAccessible(true);
        assertEquals(235, field.getInt(routine));
        assertEquals(1, routine.swipes);
    }

    @Test
    void unchangedScreenRetainsDiagnosticAndSchedulesShortRetry() throws Exception {
        var frame = fixture("shop-today.png", false);
        var routine = new FrameRoutine(workspace, frame, frame);
        LocalDateTime prior = LocalDateTime.now().plusDays(1);
        routine.reschedule(prior);
        IllegalStateException failure = assertThrows(IllegalStateException.class, routine::scrollTodayToLastRow);
        assertEquals(prior, routine.getScheduled());
        int start = failure.getMessage().indexOf("logs/snapshot/allianceshop/");
        assertTrue(start >= 0, failure.getMessage());
        Path snapshot = workspace.resolve(failure.getMessage().substring(start));
        assertTrue(Files.isRegularFile(snapshot));
        var saved = ImageIO.read(snapshot.toFile());
        assertNotNull(saved);
        assertEquals(720, saved.getWidth());
        assertEquals(1280, saved.getHeight());
    }

    @Test
    void failedReturnToTopIsRejectedAndRetainsDiagnostic() throws Exception {
        var scrolled = fixture("shop-today-scrolled.png", false);
        var routine = new FrameRoutine(workspace, scrolled, scrolled);
        var expert = AllianceShopRoutine.class.getDeclaredField("expertUnlocked");
        expert.setAccessible(true);
        expert.setBoolean(routine, true);
        IllegalStateException failure = assertThrows(IllegalStateException.class, routine::resetTodayToTop);
        assertTrue(failure.getMessage().contains("top-unconfirmed"));
        assertEquals(2, routine.swipes);
    }

    @Test
    void resetFromBottomConfirmsMeasuredReturnToTop() throws Exception {
        var routine = new FrameRoutine(workspace, fixture("shop-today-scrolled.png", false), fixture("shop-today.png", false));
        var expert = AllianceShopRoutine.class.getDeclaredField("expertUnlocked");
        expert.setAccessible(true);
        expert.setBoolean(routine, true);
        assertDoesNotThrow(routine::resetTodayToTop);
        assertEquals(2, routine.swipes);
    }

    @Test
    void resetFromBottomAcceptsGameClampedDistanceBeyondMeasuredFixture() throws Exception {
        var top = fixture("shop-today.png", false);
        var bottom = fixtureWithAdditionalScroll("shop-today-scrolled.png", 14);
        assertEquals(249, AllianceShopViewport.scrollOffset(
                ImageConverter.toBufferedImage(top), ImageConverter.toBufferedImage(bottom)));
        var routine = new FrameRoutine(workspace, bottom, top);
        var expert = AllianceShopRoutine.class.getDeclaredField("expertUnlocked");
        expert.setAccessible(true);
        expert.setBoolean(routine, true);

        assertDoesNotThrow(routine::resetTodayToTop);
        assertEquals(2, routine.swipes);
    }

    private static RawImageData fixture(String name, boolean invalid) throws IOException {
        var image = ImageIO.read(Objects.requireNonNull(AllianceShopScrollFlowTest.class.getResourceAsStream("/alliance/" + name)));
        return rawFrame(image, invalid);
    }

    private static RawImageData fixtureWithAdditionalScroll(String name, int extraPixels) throws IOException {
        var source = ImageIO.read(Objects.requireNonNull(AllianceShopScrollFlowTest.class.getResourceAsStream("/alliance/" + name)));
        var shifted = new BufferedImage(source.getWidth(), source.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = shifted.createGraphics();
        try {
            graphics.drawImage(source, 0, -extraPixels, null);
        } finally {
            graphics.dispose();
        }
        return rawFrame(shifted, false);
    }

    private static RawImageData rawFrame(BufferedImage image, boolean invalid) {
        byte[] pixels = new byte[image.getWidth() * image.getHeight() * 4];
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                int rgb = image.getRGB(x, y), i = (y * image.getWidth() + x) * 4;
                pixels[i] = (byte) (rgb >> 16);
                pixels[i + 1] = (byte) (rgb >> 8);
                pixels[i + 2] = (byte) rgb;
                pixels[i + 3] = (byte) 255;
            }
        }
        RawImageData result = new RawImageData() { @Override public boolean isValid() { return !invalid; } };
        result.setFrameBytes(pixels);
        result.setScanlineWidth(image.getWidth());
        result.setScanlineCount(image.getHeight());
        result.setColorDepth(32);
        return result;
    }

    private static class FrameRoutine extends AllianceShopRoutine {
        private final Path workspace;
        private final RawImageData before;
        private final RawImageData after;
        private int captures;
        int swipes;
        FrameRoutine(Path workspace, RawImageData before, RawImageData after) {
            super(new AccountDescriptor(4L, "Test", "1", true, 1L, 30L), TpDailyTaskEnum.ALLIANCE_SHOP);
            this.workspace = workspace;
            this.before = before;
            this.after = after;
        }
        @Override RawImageData captureShopFrame() { return captures++ == 0 ? before : after; }
        @Override RawImageData captureShopDiagnosticFrame() {
            RawImageData frame = new RawImageData() { @Override public boolean isValid() { return false; } };
            frame.setFrameBytes(before.getFrameBytes());
            frame.setScanlineWidth(before.getScanlineWidth());
            frame.setScanlineCount(before.getScanlineCount());
            frame.setColorDepth(32);
            assertFalse(frame.isValid());
            return frame;
        }
        @Override DiagnosticSnapshotStore shopSnapshotStore() { return new DiagnosticSnapshotStore(workspace); }
        @Override public void swipe(PointData start, PointData end, int durationMs) { swipes++; }
        @Override protected void sleepTask(long millis) { }
    }
}
