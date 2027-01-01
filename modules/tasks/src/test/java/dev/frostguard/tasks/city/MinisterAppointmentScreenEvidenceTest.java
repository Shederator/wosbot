package dev.frostguard.tasks.city;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import dev.frostguard.api.domain.AreaData;
import dev.frostguard.api.domain.ImageSearchResultData;
import dev.frostguard.api.domain.PointData;
import dev.frostguard.api.domain.RawImageData;
import dev.frostguard.engine.nav.CommonGameAreas;
import dev.frostguard.engine.nav.CommonOCRSettings;
import dev.frostguard.vision.match.OpenCvPatternLocator;
import dev.frostguard.vision.ocr.TesseractOcrSession;
import java.io.IOException;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** Saved 720x1280 frames from 2026-12-11 with player names and avatars blanked. */
class MinisterAppointmentScreenEvidenceTest {

    private static final String FRAMES = "/city/minister/";
    private static final String TEMPLATES = "/templates/events/castlebattle/";
    private static final Instant NOW = Instant.parse("2026-12-11T13:05:00Z");

    @BeforeAll
    static void loadOpenCv() throws IOException {
        try {
            OpenCvPatternLocator.loadNativeLibrary();
        } catch (UnsatisfiedLinkError ignored) {
            // Another saved-frame test may already have loaded OpenCV in this JVM.
        }
    }

    @Test
    void findsTheCastleBattleTabInBothStates() throws IOException {
        ImageSearchResultData unselected = locate("castle-battle-tab-unselected-20261211.png",
                "castleBattleTab.png", AreaData.of(0, 80, 720, 210));
        assertTrue(unselected.isFound(), "Unselected Castle Battle tab: " + unselected);
        assertTrue(unselected.getHitX() > 480, "The tab sits right of Bear Hunt: " + unselected);

        ImageSearchResultData selected = locate("castle-battle-president-perks-20261211.png",
                "castleBattleTabSelected.png", AreaData.of(0, 80, 720, 210));
        assertTrue(selected.isFound(), "Selected Castle Battle tab: " + selected);
        assertFalse(locate("castle-battle-president-perks-20261211.png",
                "castleBattleTab.png", AreaData.of(0, 80, 720, 210)).isFound(),
                "The unselected template must not match the selected tab, which has no label");
    }

    @Test
    void reachesTheEducationMinisterFromCastleBattle() throws IOException {
        ImageSearchResultData appointment = locate("castle-battle-president-perks-20261211.png",
                "appointmentButton.png", CommonGameAreas.CASTLE_BATTLE_APPOINTMENT_SEARCH);
        assertTrue(appointment.isFound(), "Appointment button: " + appointment);
        assertTrue(appointment.getHitX() < 200, "Appointment is the left button: " + appointment);

        ImageSearchResultData education = locate("appointment-grid-20261211.png",
                "educationMinisterTitle.png", CommonGameAreas.MINISTER_CARD_GRID_SEARCH);
        assertTrue(education.isFound(), "Minister of Education title: " + education);
        assertTrue(education.getHitX() > 480 && education.getHitY() > 980,
                "Education is the bottom-right card, not Health or Strategy: " + education);
    }

    @Test
    void separatesTheQuickApplyAndReservedStates() throws IOException {
        assertTrue(locate("education-slots-free-20261211.png", "quickApplyButton.png",
                CommonGameAreas.MINISTER_QUICK_APPLY_SEARCH).isFound());
        assertFalse(locate("education-slots-reserved-20261211.png", "quickApplyButton.png",
                CommonGameAreas.MINISTER_QUICK_APPLY_SEARCH).isFound(),
                "A held slot replaces Quick Apply with Unreserve and View");

        ImageSearchResultData confirm = locate("education-quick-apply-popup-20261211.png",
                "quickApplyConfirmButton.png", CommonGameAreas.MINISTER_QUICK_APPLY_CONFIRM_SEARCH);
        assertTrue(confirm.isFound(), "Quick Apply Confirm: " + confirm);
    }

    @Test
    void recognisesThatThisAccountStillHoldsTheSeat() throws IOException {
        ImageSearchResultData relieve = locate("education-seated-20261211.png", "relieveButton.png",
                CommonGameAreas.MINISTER_RELIEVE_SEARCH);
        assertTrue(relieve.isFound(), "Relieve is shown to the sitting minister: " + relieve);
        assertTrue(locate("education-seated-20261211.png", "quickApplyButton.png",
                CommonGameAreas.MINISTER_QUICK_APPLY_SEARCH).isFound(),
                "Quick Apply moves left of Relieve but stays detectable");

        assertFalse(locate("education-slots-free-20261211.png", "relieveButton.png",
                CommonGameAreas.MINISTER_RELIEVE_SEARCH).isFound());
        assertFalse(locate("education-slots-reserved-20261211.png", "relieveButton.png",
                CommonGameAreas.MINISTER_RELIEVE_SEARCH).isFound(),
                "Unreserve on a future reservation is not Relieve");
    }

    @Test
    void findsEveryRowApplyButtonButNotTheOwnSlotView() throws IOException {
        var rows = OpenCvPatternLocator.locateAllPatterns(
                resource(FRAMES + "education-slots-reserved-20261211.png"),
                TEMPLATES + "slotApplyButton.png",
                CommonGameAreas.MINISTER_SLOT_LIST.topLeft(),
                CommonGameAreas.MINISTER_SLOT_LIST.bottomRight(),
                90, 8);
        assertEquals(4, rows.size(), "Rows 14:00, 14:30, 15:00 and 15:30 offer Apply; 13:30 shows View: " + rows);
    }

    @Test
    void readsSlotTextFromSavedFrames() throws Exception {
        assumeTrue(System.getProperty("os.name").startsWith("Windows"),
                "Native saved-frame OCR check uses the bundled Windows Tesseract runtime");
        try (var text = new TesseractOcrSession(CommonOCRSettings.MINISTER_SLOT_TEXT_SETTINGS);
             var occupant = new TesseractOcrSession(CommonOCRSettings.MINISTER_SLOT_OCCUPANT_SETTINGS)) {
            RawImageData popup = frame("education-quick-apply-popup-20261211.png");
            assertEquals(Optional.of(Instant.parse("2026-12-11T13:30:00Z")), MinisterSlotPlanner.resolve(
                    text.recognize(popup, CommonGameAreas.MINISTER_QUICK_APPLY_SLOT_LINE), NOW));

            RawImageData reserved = frame("education-slots-reserved-20261211.png");
            String summary = text.recognize(reserved, CommonGameAreas.MINISTER_RESERVED_SUMMARY);
            assertTrue(summary.toLowerCase().contains("reserved"), summary);
            assertEquals(Optional.of(Instant.parse("2026-12-11T13:30:00Z")),
                    MinisterSlotPlanner.resolve(summary, NOW));

            RawImageData free = frame("education-slots-free-20261211.png");
            assertTrue(text.recognize(free, CommonGameAreas.MINISTER_RESERVED_SUMMARY).isBlank()
                            || MinisterSlotPlanner.parseStart(
                                    text.recognize(free, CommonGameAreas.MINISTER_RESERVED_SUMMARY)).isEmpty(),
                    "Without a reservation there is no summary to read");

            assertEquals(Optional.of(Instant.parse("2026-12-11T14:00:00Z")),
                    MinisterSlotPlanner.resolve(text.recognize(free, timeCell(679)), NOW));
            assertEquals(Optional.of(Instant.parse("2026-12-11T15:00:00Z")),
                    MinisterSlotPlanner.resolve(text.recognize(free, timeCell(859)), NOW));
            assertTrue(MinisterSlotPlanner.isFreeOccupant(occupant.recognize(free, occupantCell(679))));
            assertFalse(MinisterSlotPlanner.isFreeOccupant(occupant.recognize(free, occupantCell(859))),
                    "The 15:00 slot shows another player's avatar");
        }
    }

    private static AreaData timeCell(int rowCenterY) {
        return AreaData.of(CommonGameAreas.MINISTER_SLOT_TIME_X_START,
                rowCenterY - CommonGameAreas.MINISTER_SLOT_ROW_HALF_HEIGHT,
                CommonGameAreas.MINISTER_SLOT_TIME_X_END,
                rowCenterY + CommonGameAreas.MINISTER_SLOT_ROW_HALF_HEIGHT);
    }

    private static AreaData occupantCell(int rowCenterY) {
        return AreaData.of(CommonGameAreas.MINISTER_SLOT_OCCUPANT_X_START,
                rowCenterY - CommonGameAreas.MINISTER_SLOT_ROW_HALF_HEIGHT,
                CommonGameAreas.MINISTER_SLOT_OCCUPANT_X_END,
                rowCenterY + CommonGameAreas.MINISTER_SLOT_ROW_HALF_HEIGHT);
    }

    private static ImageSearchResultData locate(String frame, String template, AreaData area) throws IOException {
        return OpenCvPatternLocator.locatePattern(
                resource(FRAMES + frame), TEMPLATES + template, area.topLeft(), area.bottomRight(), 90);
    }

    private static byte[] resource(String path) throws IOException {
        try (var stream = MinisterAppointmentScreenEvidenceTest.class.getResourceAsStream(path)) {
            return Objects.requireNonNull(stream, "Missing test resource: " + path).readAllBytes();
        }
    }

    private static RawImageData frame(String name) throws IOException {
        var image = ImageIO.read(Objects.requireNonNull(
                MinisterAppointmentScreenEvidenceTest.class.getResource(FRAMES + name)));
        byte[] pixels = new byte[image.getWidth() * image.getHeight() * 4];
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                int rgb = image.getRGB(x, y);
                int offset = (y * image.getWidth() + x) * 4;
                pixels[offset] = (byte) (rgb >> 16);
                pixels[offset + 1] = (byte) (rgb >> 8);
                pixels[offset + 2] = (byte) rgb;
                pixels[offset + 3] = (byte) 255;
            }
        }
        return RawImageData.capture(pixels, image.getWidth(), image.getHeight(), 32);
    }
}
