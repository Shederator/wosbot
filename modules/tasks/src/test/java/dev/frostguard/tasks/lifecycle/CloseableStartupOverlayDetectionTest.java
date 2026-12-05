package dev.frostguard.tasks.lifecycle;

import dev.frostguard.api.domain.AreaData;
import dev.frostguard.api.domain.RawImageData;
import dev.frostguard.vision.detection.CloseCrossDetector;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CloseableStartupOverlayDetectionTest {

    private static final AreaData PREVIOUS_STARTUP_CLOSE_AREA = AreaData.of(540, 65, 680, 240);
    private static final AreaData PREVIOUS_HIGH_CLOSE_AREA = AreaData.of(540, 65, 719, 280);

    @Test
    void detectsStartupCloseControlUsingReusableDetector() throws IOException {
        List<CloseCrossDetector.Detection> detections = inspect(
                "/startup/closeable-offer-overlay-20260821.png");

        assertFalse(detections.isEmpty());
        assertTrue(detections.getFirst().score() >= 55.0);
        assertTrue(detections.getFirst().bounds().topLeft().getX() >= 540);
        assertTrue(detections.getFirst().bounds().bottomRight().getX() <= 680);
        assertTrue(Math.abs(detections.getFirst().center().getX() - 610) <= 8);
        assertTrue(Math.abs(detections.getFirst().center().getY() - 130) <= 8,
                () -> "expected startup cross near (610,130), got " + detections);
    }

    @Test
    void detectsCloseControlExtendingBelowPreviousSearchArea() throws IOException {
        String fixture = "/startup/closeable-offer-cross-below-old-limit.png";
        assertTrue(inspect(fixture, AreaData.of(0, 0, 139, 135)).isEmpty(),
                "the old bottom boundary must clip this cross");
        List<CloseCrossDetector.Detection> detections = inspect(
                fixture,
                AreaData.of(0, 0, 139, 174));

        assertFalse(detections.isEmpty());
        assertTrue(detections.getFirst().bounds().bottomRight().getY() <= 175);
        assertTrue(Math.abs(detections.getFirst().center().getX() - 70) <= 8);
        assertTrue(Math.abs(detections.getFirst().center().getY() - 110) <= 8,
                () -> "expected startup cross near (70,110), got " + detections);
    }

    @Test
    void detectsCraftsmanControlOnlyInTheRevisedBoundedStartupArea() throws IOException {
        String fixture = "/startup/craftsman-treasure-close-control-20261010.png";

        assertTrue(inspect(fixture, PREVIOUS_STARTUP_CLOSE_AREA).isEmpty(),
                "the former bounds cannot contain the complete Craftsman control");
        List<CloseCrossDetector.Detection> detections = InitializeRoutine.locateCloseableStartupControls(
                rawRgbaFrame(frame(fixture)));

        assertTrue(detections.stream().anyMatch(candidate ->
                        Math.abs(candidate.center().getX() - 664) <= 8
                                && Math.abs(candidate.center().getY() - 229) <= 8),
                () -> "expected Craftsman close cross near (664,229), got " + detections);
    }

    @Test
    void detectsCraftsmanOfferThatOpenedAfterTheHomeScreenOverChiefProfile() throws IOException {
        // 2026-12-05: opened just after home; the settled-home re-check must close it via this cross.
        List<CloseCrossDetector.Detection> detections = InitializeRoutine.locateCloseableStartupControls(
                rawRgbaFrame(frame("/startup/craftsman-treasure-after-home-20261205.png")));

        assertTrue(detections.stream().anyMatch(candidate ->
                        Math.abs(candidate.center().getX() - 664) <= 8
                                && Math.abs(candidate.center().getY() - 229) <= 8),
                () -> "expected Craftsman close cross near (664,229), got " + detections);
    }

    @Test
    void detectsMyriadBazaarHighCloseControlInTheGenericStartupBand() throws IOException {
        String fixture = "/startup/myriad-bazaar-overlay-20261017.png";
        RawImageData frame = rawRgbaFrame(frame(fixture));

        assertTrue(CloseCrossDetector.locate(frame, PREVIOUS_HIGH_CLOSE_AREA).isEmpty(),
                "the previous y=65 boundary must exclude the Myriad close control");
        List<CloseCrossDetector.Detection> detections = InitializeRoutine.locateCloseableStartupControls(frame);

        assertTrue(detections.stream().anyMatch(candidate ->
                        Math.abs(candidate.center().getX() - 680) <= 8
                                && Math.abs(candidate.center().getY() - 43) <= 8),
                () -> "expected Myriad close cross near (680,43), got " + detections);
    }

    @Test
    void preservesDetectionForOtherCloseableStartupOverlays() throws IOException {
        assertContainsCloseControl("/startup/closeable-offer-overlay-20260821.png", 610, 130);
        assertContainsCloseControl("/startup/craftsman-treasure-close-control-20261010.png", 664, 229);
    }

    @Test
    void rejectsHigherPriorityAndNonCloseableStartupDialogs() throws IOException {
        for (String path : new String[] {
                "/startup/mandatory-update-dialog-20260820.png",
                "/startup/resource-download-prompt-20260817.png",
                "/startup/welcome-back-dialog-20260821.png",
                "/startup/android-launcher-no-close-control-20261016.png" }) {
            List<CloseCrossDetector.Detection> detections = inspect(path);
            assertTrue(detections.isEmpty(), path + ": " + detections);
        }
    }

    private static List<CloseCrossDetector.Detection> inspect(String path) throws IOException {
        return InitializeRoutine.locateCloseableStartupControls(rawRgbaFrame(frame(path)));
    }

    private static List<CloseCrossDetector.Detection> inspect(String path, AreaData searchArea) throws IOException {
        return CloseCrossDetector.locate(rawRgbaFrame(frame(path)), searchArea);
    }

    private static void assertContainsCloseControl(String path, int x, int y) throws IOException {
        assertTrue(inspect(path).stream().anyMatch(candidate ->
                        Math.abs(candidate.center().getX() - x) <= 8
                                && Math.abs(candidate.center().getY() - y) <= 8),
                () -> path + " did not retain its close control");
    }

    private static BufferedImage frame(String path) throws IOException {
        try (InputStream stream = CloseableStartupOverlayDetectionTest.class.getResourceAsStream(path)) {
            return Objects.requireNonNull(ImageIO.read(Objects.requireNonNull(stream,
                    "Missing test resource: " + path)), "Could not decode test resource: " + path);
        }
    }

    private static RawImageData rawRgbaFrame(BufferedImage frame) {
        byte[] pixels = new byte[frame.getWidth() * frame.getHeight() * 4];
        for (int y = 0, offset = 0; y < frame.getHeight(); y++) {
            for (int x = 0; x < frame.getWidth(); x++, offset += 4) {
                int argb = frame.getRGB(x, y);
                pixels[offset] = (byte) (argb >> 16);
                pixels[offset + 1] = (byte) (argb >> 8);
                pixels[offset + 2] = (byte) argb;
                pixels[offset + 3] = (byte) 0xFF;
            }
        }
        return RawImageData.capture(pixels, frame.getWidth(), frame.getHeight(), 32);
    }
}
