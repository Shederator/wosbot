package dev.frostguard.engine.helper;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.lang.reflect.Field;
import java.util.Objects;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import dev.frostguard.api.domain.AccountDescriptor;
import dev.frostguard.api.domain.AreaData;
import dev.frostguard.api.domain.ImageSearchResultData;
import dev.frostguard.api.domain.RawImageData;
import dev.frostguard.engine.emulator.EmulatorController;
import dev.frostguard.engine.emulator.EmulatorInstance;
import dev.frostguard.engine.helper.CharacterSwitchHelper.IdentityAreas;
import dev.frostguard.engine.helper.CharacterSwitchHelper.MatchStatus;
import dev.frostguard.engine.input.TapInteractionService;
import dev.frostguard.engine.nav.CommonGameAreas;
import dev.frostguard.vision.match.OpenCvPatternLocator;

/**
 * The sections under Chief Profile's card push it up: with none the ID row is near y=976, with Gift
 * Showcase near 915, and with Collection Gallery as well near 631. The frames keep only the name and
 * ID rows, with a synthetic name and ID; the Settings button comes from another redacted frame.
 */
class ChiefProfileCardFrameTest {

    private static final String USUAL_HEIGHT = "/profile/chief-profile-card-full-redacted.png";
    private static final String SAMPLE_ID = "234578902";
    private static final String SAMPLE_NAME = "Sample";

    @BeforeAll
    static void loadOpenCv() throws IOException {
        try {
            OpenCvPatternLocator.loadNativeLibrary();
        } catch (UnsatisfiedLinkError ignored) {
            // Another frame test may already have loaded the native library in this JVM.
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {
            USUAL_HEIGHT,
            "/profile/chief-profile-card-short-redacted.png",
            "/profile/chief-profile-card-high-redacted.png"})
    void verifiesTheIdWhereverTheCardPutsIt(String path) throws Exception {
        assertEquals(MatchStatus.MATCH, inspect(chiefProfile(path), SAMPLE_ID, null));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            USUAL_HEIGHT,
            "/profile/chief-profile-card-short-redacted.png",
            "/profile/chief-profile-card-high-redacted.png"})
    void verifiesTheNameWhereverTheCardPutsIt(String path) throws Exception {
        assertEquals(MatchStatus.MATCH, inspect(chiefProfile(path), null, SAMPLE_NAME));
    }

    @Test
    void readsTheUsualPositionsWhenTheCopyButtonIsNotOnScreen() throws Exception {
        BufferedImage frame = chiefProfile(USUAL_HEIGHT);
        AreaData id = CommonGameAreas.CHARACTER_ID_OCR_AREA;
        fill(frame, id.bottomRight().getX(), id.topLeft().getY(), 60, 45);

        assertEquals(MatchStatus.MATCH, inspect(frame, SAMPLE_ID, null));
    }

    @Test
    void keepsTheUsualAreasWithoutACopyButtonMatch() {
        IdentityAreas usual = new IdentityAreas(
                CommonGameAreas.CHARACTER_ID_OCR_AREA, CommonGameAreas.CHARACTER_NAME_OCR_AREA);

        assertEquals(usual, CharacterSwitchHelper.identityAreas(null));
        assertEquals(usual, CharacterSwitchHelper.identityAreas(ImageSearchResultData.miss()));
    }

    /** Runs the production lookup, so its search area, threshold and OCR settings are the ones tested. */
    private static MatchStatus inspect(BufferedImage frame, String id, String name) throws Exception {
        var constructor = EmulatorController.class.getDeclaredConstructor();
        constructor.setAccessible(true);
        EmulatorController controller = constructor.newInstance();
        put(controller, "backend", new StillFrame(rgba(frame)));

        AccountDescriptor profile = new AccountDescriptor(999L, "Synthetic profile", "0", false, 0L, 0L);
        profile.setCharacterId(id);
        profile.setCharacterName(name);
        CharacterSwitchHelper helper = new CharacterSwitchHelper(controller, "synthetic", profile);
        put(helper, "taps", new TapInteractionService(point -> { }, null, millis -> { }));
        return helper.inspectCurrentCharacter(profile);
    }

    private static BufferedImage chiefProfile(String path) throws IOException {
        BufferedImage frame = image(path);
        AreaData settings = CommonGameAreas.PROFILE_SETTINGS_BUTTON_AREA;
        int x = settings.topLeft().getX();
        int y = settings.topLeft().getY();
        BufferedImage button = image("/startup/chief-profile-settings-redacted.png").getSubimage(x, y,
                settings.bottomRight().getX() - x, settings.bottomRight().getY() - y);
        Graphics2D graphics = frame.createGraphics();
        graphics.drawImage(button, x, y, null);
        graphics.dispose();
        return frame;
    }

    private static void fill(BufferedImage frame, int x, int y, int width, int height) {
        Graphics2D graphics = frame.createGraphics();
        graphics.setColor(new Color(frame.getRGB(x, y)));
        graphics.fillRect(x, y, width, height);
        graphics.dispose();
    }

    private static BufferedImage image(String path) throws IOException {
        try (var stream = ChiefProfileCardFrameTest.class.getResourceAsStream(path)) {
            return ImageIO.read(Objects.requireNonNull(stream, "Missing frame: " + path));
        }
    }

    private static RawImageData rgba(BufferedImage image) {
        byte[] rgba = new byte[image.getWidth() * image.getHeight() * 4];
        int offset = 0;
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                int rgb = image.getRGB(x, y);
                rgba[offset++] = (byte) (rgb >> 16);
                rgba[offset++] = (byte) (rgb >> 8);
                rgba[offset++] = (byte) rgb;
                rgba[offset++] = (byte) 0xFF;
            }
        }
        return RawImageData.capture(rgba, image.getWidth(), image.getHeight(), 32);
    }

    private static void put(Object target, String field, Object value) throws Exception {
        Field declared = target.getClass().getDeclaredField(field);
        declared.setAccessible(true);
        declared.set(target, value);
    }

    private static final class StillFrame extends EmulatorInstance {
        private final RawImageData frame;

        StillFrame(RawImageData frame) {
            super("synthetic");
            this.frame = frame;
        }

        @Override protected void initBridge() { }
        @Override protected String getDeviceSerial(String idx) { throw new AssertionError("No real device"); }
        @Override public void launchEmulator(String idx) { throw new AssertionError("No launch"); }
        @Override protected dev.frostguard.engine.emulator.EmulatorStopCycle.CommandOutcome requestVendorStop(String idx) { throw new AssertionError("No shutdown"); }
        @Override public boolean isRunning(String idx) { throw new AssertionError("No lifecycle probe"); }
        @Override public RawImageData captureScreenshot(String idx) { return frame; }
        @Override public void pressBackButton(String idx) { }
    }
}
