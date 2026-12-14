package dev.frostguard.tasks.pets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.time.Duration;
import java.util.Objects;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import dev.frostguard.api.domain.AreaData;
import dev.frostguard.api.domain.RawImageData;
import dev.frostguard.engine.nav.CommonOCRSettings;
import dev.frostguard.vision.ocr.OcrEngine;

class PetSkillsCooldownOcrFrameTest {

    // 2026-12-05 live frames, one per selected skill. The tile timers misread Treasure as "55" and
    // "81d22:40:13"; the selected-skill line must give the exact remaining time for every skill.
    @ParameterizedTest
    @CsvSource({
            "stamina, PT22H39M21S",
            "gathering, PT30H50M37S",
            "food, PT22H41M7S",
            "treasure, PT46H39M23S"})
    void readsTheSelectedSkillCooldownLine(String skill, Duration expected) throws Exception {
        String line = readCooldownLine(loadFrame("/pets/pet-skill-selected-" + skill + "-20261205.png"));

        assertEquals(expected, PetSkillsRoutine.parseCooldownLine(line), () -> skill + " read '" + line + "'");
    }

    @Test
    void noCooldownIsReadWhenNoSkillIsSelected() throws Exception {
        String line = readCooldownLine(loadFrame());

        assertNull(PetSkillsRoutine.parseCooldownLine(line), () -> "read '" + line + "'");
    }

    @Test
    void noCooldownIsReadForALockedSkillWhoseRedLineIsAnUnlockHint() throws Exception {
        // Second account: "Unlocked after Arctic Wolf reaches Lv. 10 advancement." sits in the same area.
        String line = readCooldownLine(loadFrame("/pets/pet-skill-selected-locked-20261205.png"));

        assertNull(PetSkillsRoutine.parseCooldownLine(line), () -> "read '" + line + "'");
    }

    @Test
    void cooldownLineParserRejectsFragmentsAndImpossibleClocks() {
        assertEquals(Duration.ofDays(1).plusHours(6).plusMinutes(50).plusSeconds(37),
                PetSkillsRoutine.parseCooldownLine("On cooldown: 1d 06:50:37"));
        assertEquals(Duration.ofHours(22).plusMinutes(39).plusSeconds(21),
                PetSkillsRoutine.parseCooldownLine("On cooldown:22:39:21"));
        assertNull(PetSkillsRoutine.parseCooldownLine("55"));
        assertNull(PetSkillsRoutine.parseCooldownLine("81d22:40:13"));
        assertNull(PetSkillsRoutine.parseCooldownLine("On cooldown: 22:39:2"));
        assertNull(PetSkillsRoutine.parseCooldownLine("On cooldown: 1d 26:00:00"));
        assertNull(PetSkillsRoutine.parseCooldownLine(null));
    }

    private String readCooldownLine(BufferedImage image) throws Exception {
        return OcrEngine.recognizeText(
                rgbaFrame(image),
                PetSkillsRoutine.SELECTED_SKILL_COOLDOWN_LINE_AREA.topLeft(),
                PetSkillsRoutine.SELECTED_SKILL_COOLDOWN_LINE_AREA.bottomRight(),
                CommonOCRSettings.PET_SKILL_COOLDOWN_LINE_SETTINGS);
    }

    @Test
    void distinguishesLearnedSkillTilesFromEmptySlots() throws Exception {
        BufferedImage image = loadFrame();

        assertTrue(hasSkillTile(image, PetSkillsRoutine.PetSkill.STAMINA));
        assertTrue(hasSkillTile(image, PetSkillsRoutine.PetSkill.GATHERING));
        assertFalse(hasSkillTile(image, PetSkillsRoutine.PetSkill.FOOD));
        assertFalse(hasSkillTile(image, PetSkillsRoutine.PetSkill.TREASURE));
    }

    private boolean hasSkillTile(BufferedImage image, PetSkillsRoutine.PetSkill skill) {
        return PetSkillsRoutine.hasDistinctiveSkillTilePixels(
                image,
                new AreaData(skill.getTopLeft(), skill.getBottomRight()));
    }

    private BufferedImage loadFrame() throws Exception {
        return loadFrame("/pets/pet-skill-day-cooldown-20260810.png");
    }

    private BufferedImage loadFrame(String path) throws Exception {
        return ImageIO.read(Objects.requireNonNull(getClass().getResourceAsStream(path)));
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
