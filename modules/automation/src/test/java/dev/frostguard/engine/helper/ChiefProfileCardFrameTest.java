package dev.frostguard.engine.helper;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.Objects;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import dev.frostguard.api.configs.TemplatesEnum;
import dev.frostguard.api.domain.AreaData;
import dev.frostguard.api.domain.OcrSettingsData;
import dev.frostguard.api.domain.RawImageData;
import dev.frostguard.engine.nav.CommonGameAreas;
import dev.frostguard.vision.match.OpenCvPatternLocator;
import dev.frostguard.vision.ocr.OcrEngine;

/**
 * The sections under Chief Profile's card push it up: with none the ID row is near y=976, with Gift
 * Showcase near 915, and with Collection Gallery as well near 631. The frames keep only the name and
 * ID rows, with a synthetic name and ID.
 */
class ChiefProfileCardFrameTest {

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
            "/profile/chief-profile-card-full-redacted.png",
            "/profile/chief-profile-card-short-redacted.png",
            "/profile/chief-profile-card-high-redacted.png"})
    void verifiesTheIdWhereverTheCardPutsIt(String path) throws Exception {
        String liveId = read(path, identityAreas(path).id(), "0123456789");

        assertEquals(CharacterSwitchHelper.MatchStatus.MATCH,
                CharacterSwitchHelper.evaluateMatch("234578902", liveId, null, null).status(), liveId);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "/profile/chief-profile-card-full-redacted.png",
            "/profile/chief-profile-card-short-redacted.png",
            "/profile/chief-profile-card-high-redacted.png"})
    void verifiesTheNameWhereverTheCardPutsIt(String path) throws Exception {
        String liveName = read(path, identityAreas(path).name(),
                "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789[]()-_.'# ");

        assertEquals(CharacterSwitchHelper.MatchStatus.MATCH,
                CharacterSwitchHelper.evaluateMatch(null, null, "Sample", liveName).status(), liveName);
    }

    private CharacterSwitchHelper.IdentityAreas identityAreas(String path) throws IOException {
        AreaData search = CommonGameAreas.PROFILE_ID_COPY_ICON_AREA;
        try (InputStream stream = getClass().getResourceAsStream(path)) {
            return CharacterSwitchHelper.identityAreas(OpenCvPatternLocator.locatePattern(
                    Objects.requireNonNull(stream, "Missing frame: " + path).readAllBytes(),
                    TemplatesEnum.GAME_PROFILE_ID_COPY_ICON, search.topLeft(), search.bottomRight(), 80));
        }
    }

    private String read(String path, AreaData area, String allowed) throws Exception {
        var settings = OcrSettingsData.builder()
                .textLayout(OcrSettingsData.TextLayout.SINGLE_LINE)
                .setAllowedChars(allowed)
                .build();
        return OcrEngine.recognizeText(frame(path), area.topLeft(), area.bottomRight(), settings).strip();
    }

    private RawImageData frame(String path) throws IOException {
        BufferedImage image = ImageIO.read(Objects.requireNonNull(getClass().getResourceAsStream(path)));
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
