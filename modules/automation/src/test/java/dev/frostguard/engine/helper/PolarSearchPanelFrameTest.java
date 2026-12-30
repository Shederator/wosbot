package dev.frostguard.engine.helper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.awt.image.RescaleOp;
import java.io.InputStream;
import java.util.Objects;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import dev.frostguard.api.configs.TemplatesEnum;
import dev.frostguard.api.domain.ImageSearchResultData;
import dev.frostguard.api.domain.PointData;
import dev.frostguard.api.domain.RawImageData;
import dev.frostguard.engine.nav.CommonGameAreas;
import dev.frostguard.engine.nav.CommonOCRSettings;
import dev.frostguard.vision.match.OpenCvPatternLocator;
import dev.frostguard.vision.ocr.OcrEngine;

/** Checks what tells the Polar Terror search panel apart, on live frames of 30 December 2026. */
class PolarSearchPanelFrameTest {

    private static final String BEASTS_SELECTED = "/polarterror/search-panel-beasts-selected-20261230.png";
    private static final String POLAR_SELECTED = "/polarterror/search-panel-polar-selected-20261230.png";
    private static final String TARGET_POPUP = "/polarterror/target-popup-20261230.png";

    @BeforeAll
    static void loadOpenCv() throws Exception {
        OpenCvPatternLocator.loadNativeLibrary();
    }

    @Test
    void selectionBracketsTellWhichTabIsOpen() throws Exception {
        assertFalse(isPolarTabSelected(BEASTS_SELECTED));
        assertTrue(isPolarTabSelected(POLAR_SELECTED));
        assertTrue(isPolarTabSelected(TARGET_POPUP));
    }

    /** Weather effects and small redesigns dim the panel, while its icon still matches. */
    @Test
    void openTabIsStillRecognizedOnADimmedScreen() throws Exception {
        assertTrue(isPolarTabSelected(dimmed(image(POLAR_SELECTED))));
        assertFalse(isPolarTabSelected(dimmed(image(BEASTS_SELECTED))));
    }

    private static BufferedImage dimmed(BufferedImage frame) {
        BufferedImage copy = new BufferedImage(frame.getWidth(), frame.getHeight(), BufferedImage.TYPE_INT_RGB);
        copy.getGraphics().drawImage(frame, 0, 0, null);
        return new RescaleOp(0.8f, 0, null).filter(copy, null);
    }

    @Test
    void rewardDetailsIconBelongsToTheTargetPopupAndNotToThePanel() throws Exception {
        assertFalse(find(POLAR_SELECTED, TemplatesEnum.POLAR_TERROR_TAB_MAGNIFYING_GLASS_ICON).isFound());
        assertTrue(find(TARGET_POPUP, TemplatesEnum.POLAR_TERROR_TAB_MAGNIFYING_GLASS_ICON).isFound());
        assertTrue(find(TARGET_POPUP, TemplatesEnum.RALLY_BUTTON).isFound());
    }

    /** The frames are cut out of the screen at (540,1010). */
    @ParameterizedTest
    @ValueSource(ints = {4, 5, 6, 7, 8})
    void selectedLevelIsRead(int level) throws Exception {
        BufferedImage screen = new BufferedImage(720, 1280, BufferedImage.TYPE_INT_RGB);
        screen.getGraphics().drawImage(image("/polarterror/level-" + level + ".png"), 540, 1010, null);

        assertEquals(Integer.toString(level), OcrEngine.recognizeText(rgbaFrame(screen),
                CommonGameAreas.POLAR_LEVEL_DISPLAY.topLeft(), CommonGameAreas.POLAR_LEVEL_DISPLAY.bottomRight(),
                CommonOCRSettings.POLAR_LEVEL_SETTINGS).trim());
    }

    private static boolean isPolarTabSelected(String resource) throws Exception {
        return isPolarTabSelected(image(resource));
    }

    private static boolean isPolarTabSelected(BufferedImage frame) {
        ImageSearchResultData icon = find(frame, TemplatesEnum.POLAR_TERROR_SEARCH_ICON);
        assertTrue(icon.isFound());
        return SearchTabSelection.isSelected(frame, icon.getPoint());
    }

    private static ImageSearchResultData find(String resource, TemplatesEnum template) throws Exception {
        return find(image(resource), template);
    }

    private static ImageSearchResultData find(BufferedImage frame, TemplatesEnum template) {
        return OpenCvPatternLocator.locatePattern(rgbaFrame(frame),
                template.getTemplate(), new PointData(0, 0), new PointData(720, 1280), 90);
    }

    private static RawImageData rgbaFrame(BufferedImage image) {
        byte[] pixels = new byte[image.getWidth() * image.getHeight() * 4];
        for (int y = 0, offset = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++, offset += 4) {
                int rgb = image.getRGB(x, y);
                pixels[offset] = (byte) (rgb >> 16);
                pixels[offset + 1] = (byte) (rgb >> 8);
                pixels[offset + 2] = (byte) rgb;
                pixels[offset + 3] = (byte) 0xFF;
            }
        }
        return RawImageData.capture(pixels, image.getWidth(), image.getHeight(), 32);
    }

    private static BufferedImage image(String resource) throws Exception {
        try (InputStream stream = PolarSearchPanelFrameTest.class.getResourceAsStream(resource)) {
            return ImageIO.read(Objects.requireNonNull(stream, resource));
        }
    }
}
