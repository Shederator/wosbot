package dev.frostguard.tasks.events;

import dev.frostguard.api.configs.TpDailyTaskEnum;
import dev.frostguard.api.domain.AccountDescriptor;
import dev.frostguard.api.domain.RawImageData;
import dev.frostguard.vision.ocr.OcrEngine;
import dev.frostguard.vision.ocr.ResilientOcrExecutor;
import java.lang.reflect.Method;
import java.util.Objects;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;

class JourneyOfLightOcrFrameTest {
    @Test
    void recognizesActiveEventWithRunningAndAvailableExpeditions() throws Exception {
        assertActive("active-redacted.png");
    }

    @Test
    void recognizesActiveEventWithClaimableReward() throws Exception {
        assertActive("claimable-redacted.png");
    }

    private void assertActive(String fixture) throws Exception {
        var image = ImageIO.read(Objects.requireNonNull(getClass().getResource("/journey-of-light/" + fixture)));
        byte[] pixels = new byte[image.getWidth() * image.getHeight() * 4];
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                int rgb = image.getRGB(x, y), offset = (y * image.getWidth() + x) * 4;
                pixels[offset] = (byte) (rgb >> 16);
                pixels[offset + 1] = (byte) (rgb >> 8);
                pixels[offset + 2] = (byte) rgb;
                pixels[offset + 3] = (byte) 255;
            }
        }
        var frame = RawImageData.capture(pixels, image.getWidth(), image.getHeight(), 32);
        var routine = new FrameRoutine(frame);
        Method readStatus = JourneyofLightRoutine.class.getDeclaredMethod("readEventStatus");
        readStatus.setAccessible(true);
        assertEquals(JourneyOfLightEventStatus.ACTIVE, readStatus.invoke(routine));
    }

    @Test
    void readsSecondQueueTimerFromWiderCrop() throws Exception {
        var image = ImageIO.read(Objects.requireNonNull(getClass().getResource("/journey-of-light/timers-redacted.png")));
        byte[] pixels = new byte[image.getWidth() * image.getHeight() * 4];
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                int rgb = image.getRGB(x, y), offset = (y * image.getWidth() + x) * 4;
                pixels[offset] = (byte) (rgb >> 16);
                pixels[offset + 1] = (byte) (rgb >> 8);
                pixels[offset + 2] = (byte) rgb;
                pixels[offset + 3] = (byte) 255;
            }
        }
        var frame = RawImageData.capture(pixels, image.getWidth(), image.getHeight(), 32);
        var settings = dev.frostguard.api.domain.OcrSettingsData.assembler()
                .textLayout(dev.frostguard.api.domain.OcrSettingsData.TextLayout.SINGLE_LINE)
                .charWhitelist("0123456789:").build();
        assertEquals("07:59:55", OcrEngine.recognizeText(frame,
                new dev.frostguard.api.domain.PointData(230, 1034),
                new dev.frostguard.api.domain.PointData(342, 1061), settings));
    }

    private static class FrameRoutine extends JourneyofLightRoutine {
        FrameRoutine(RawImageData frame) {
            super(new AccountDescriptor(1L, "Test", "1", true, 1L, 30L), TpDailyTaskEnum.EVENT_JOURNEY_OF_LIGHT);
            stringHelper = new ResilientOcrExecutor<>((config, topLeft, bottomRight) -> config == null
                    ? OcrEngine.recognizeText(frame, topLeft, bottomRight, "eng")
                    : OcrEngine.recognizeText(frame, topLeft, bottomRight, config));
        }
    }
}
