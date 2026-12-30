package dev.frostguard.engine.helper;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.awt.image.RescaleOp;
import java.io.InputStream;
import java.util.Objects;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;

/** Lineup states of the formation screen on live frames of 30 December 2026. */
class PolarLineupFrameTest {

    @Test
    void badgeMarksOnlyFormationsWhoseHeroesAreOut() throws Exception {
        BufferedImage heroesOut = image("polar-flag7-heroes-out-20261230.png");

        assertTrue(FormationSlotStateClassifier.heroesAreOut(heroesOut, 7));
        assertTrue(FormationSlotStateClassifier.heroesAreOut(heroesOut, 1));
        assertFalse(FormationSlotStateClassifier.heroesAreOut(heroesOut, 6));
        assertFalse(FormationSlotStateClassifier.heroesAreOut(image("polar-flag7-ready-20261230.png"), 7));
    }

    @Test
    void badgeIsStillFoundWhenItMovesALittleOrTheScreenIsDimmed() throws Exception {
        BufferedImage heroesOut = image("polar-flag7-heroes-out-20261230.png");
        for (int[] move : new int[][] {{0, 0}, {12, 12}, {-10, -10}}) {
            BufferedImage moved = new BufferedImage(720, 1280, BufferedImage.TYPE_INT_RGB);
            moved.getGraphics().drawImage(heroesOut, move[0], move[1], null);
            BufferedImage changed = new RescaleOp(0.8f, 0, null).filter(moved, null);

            assertTrue(FormationSlotStateClassifier.heroesAreOut(changed, 7), "moved by " + move[0]);
            assertFalse(FormationSlotStateClassifier.heroesAreOut(changed, 6), "moved by " + move[0]);
        }
    }

    @Test
    void deployIsEnabledOnlyWithTroops() throws Exception {
        assertTrue(DeploymentHelper.isDeployEnabled(image("polar-flag7-ready-20261230.png")));
        assertFalse(DeploymentHelper.isDeployEnabled(image("polar-no-troops-selected-20261230.png")));
        assertTrue(DeploymentHelper.isDeployEnabled(image("polar-one-troop-20261230.png")));
    }

    private static BufferedImage image(String name) throws Exception {
        try (InputStream stream = PolarLineupFrameTest.class.getResourceAsStream("/formations/" + name)) {
            return ImageIO.read(Objects.requireNonNull(stream, name));
        }
    }
}
