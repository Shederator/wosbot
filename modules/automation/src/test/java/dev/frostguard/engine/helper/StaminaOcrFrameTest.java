package dev.frostguard.engine.helper;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.awt.image.BufferedImage;
import java.util.Objects;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import dev.frostguard.api.domain.RawImageData;
import dev.frostguard.engine.nav.CommonGameAreas;
import dev.frostguard.engine.nav.CommonOCRSettings;
import dev.frostguard.vision.convert.RegexNumberParser;
import dev.frostguard.vision.ocr.OcrEngine;

class StaminaOcrFrameTest {

    @Test
    void obtainMoreDialogReadsCurrentStaminaFractionAndNumerator() throws Exception {
        String text = OcrEngine.recognizeText(
                rgbaFrame(image("/stamina/obtain-more-130-of-200.png")),
                CommonGameAreas.STAMINA_OCR_AREA.topLeft(),
                CommonGameAreas.STAMINA_OCR_AREA.bottomRight(),
                CommonOCRSettings.STAMINA_DIALOG_SETTINGS).trim();

        assertEquals("130/200", text);
        assertEquals(130, RegexNumberParser.numerator(text));
    }

    /** The frames are cut out of the screen at (300,240). */
    @ParameterizedTest
    @ValueSource(ints = {19, 510, 2100})
    void obtainMoreDialogKeepsEveryDigit(int stamina) throws Exception {
        BufferedImage screen = new BufferedImage(720, 1280, BufferedImage.TYPE_INT_RGB);
        screen.getGraphics().drawImage(image("/stamina/dialog-" + stamina + ".png"), 300, 240, null);

        assertEquals(stamina + "/200", OcrEngine.recognizeText(rgbaFrame(screen),
                CommonGameAreas.STAMINA_OCR_AREA.topLeft(), CommonGameAreas.STAMINA_OCR_AREA.bottomRight(),
                CommonOCRSettings.STAMINA_DIALOG_SETTINGS).trim());
    }

    private BufferedImage image(String resource) throws Exception {
        return ImageIO.read(Objects.requireNonNull(getClass().getResourceAsStream(resource)));
    }

    private RawImageData rgbaFrame(BufferedImage image) {
        byte[] rgba = new byte[image.getWidth() * image.getHeight() * 4];
        int offset = 0;
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                int rgb = image.getRGB(x, y);
                rgba[offset++] = (byte) ((rgb >> 16) & 0xFF);
                rgba[offset++] = (byte) ((rgb >> 8) & 0xFF);
                rgba[offset++] = (byte) (rgb & 0xFF);
                rgba[offset++] = (byte) 0xFF;
            }
        }
        return RawImageData.capture(rgba, image.getWidth(), image.getHeight(), 32);
    }
}
