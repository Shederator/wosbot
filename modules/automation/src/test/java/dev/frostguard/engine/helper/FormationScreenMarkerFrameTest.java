package dev.frostguard.engine.helper;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.util.Objects;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import dev.frostguard.api.configs.TemplatesEnum;
import dev.frostguard.api.domain.ImageSearchResultData;
import dev.frostguard.api.domain.PointData;
import dev.frostguard.api.domain.RawImageData;
import dev.frostguard.engine.helper.TemplateSearchHelper.ScreenTarget;
import dev.frostguard.vision.match.OpenCvPatternLocator;

/** Checks the markers that tell the formation screen from World on a saved Polar Terror frame. */
class FormationScreenMarkerFrameTest {

    @BeforeAll
    static void loadOpenCv() throws Exception {
        OpenCvPatternLocator.loadNativeLibrary();
    }

    @Test
    void formationShowsDeployAndEqualizeButNeitherWorldNorAnotherResult() throws Exception {
        RawImageData formation = frame("/deployment/polar-after-equalize-20260709.png");

        assertTrue(match(formation, ScreenTarget.of(TemplatesEnum.DEPLOY_BUTTON)));
        assertTrue(match(formation, DeploymentHelper.EQUALIZE_BUTTON));
        assertFalse(match(formation, ScreenTarget.of(TemplatesEnum.GAME_HOME_WORLD)));
        assertFalse(match(formation, DeploymentHelper.NO_TROOPS_NOTICE));
        assertFalse(match(formation, DeploymentHelper.SAME_TARGET_DIALOG));
        assertFalse(match(formation, DeploymentHelper.MARCH_QUEUE_FULL_POPUP));
    }

    private static boolean match(RawImageData frame, ScreenTarget target) {
        PointData topLeft = target.area() == null ? new PointData(0, 0) : target.area().topLeft();
        PointData bottomRight = target.area() == null ? new PointData(720, 1280) : target.area().bottomRight();
        ImageSearchResultData hit = OpenCvPatternLocator.locatePattern(
                frame, target.template().getTemplate(), topLeft, bottomRight, target.threshold());
        return hit.isFound();
    }


    private static RawImageData frame(String resource) throws Exception {
        BufferedImage image;
        try (InputStream stream = FormationScreenMarkerFrameTest.class.getResourceAsStream(resource)) {
            image = ImageIO.read(Objects.requireNonNull(stream, resource));
        }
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
}
