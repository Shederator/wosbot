package dev.frostguard.engine.helper;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.util.Objects;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import dev.frostguard.api.configs.TemplatesEnum;
import dev.frostguard.api.domain.AreaData;
import dev.frostguard.engine.nav.CommonGameAreas;
import dev.frostguard.vision.match.OpenCvPatternLocator;

/**
 * 2026-12-05: a "You're getting popular!" notice opened over Chief Profile and hid Settings, once
 * before the switch and once at the identity check after it (a group variant). Other players'
 * names and avatars are redacted.
 */
class ProfilePopularityNoticeFrameTest {

    // Same threshold as CharacterSwitchHelper template lookups.
    private static final double THRESHOLD = 80;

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
            "/profile/popularity-popup-over-profile.png",
            "/profile/popularity-popup-group-over-profile.png"})
    void recognisesTheNoticeAndItsButtonWhileSettingsIsHidden(String path) throws IOException {
        byte[] frame = encoded(path);

        assertTrue(found(frame, TemplatesEnum.GAME_PROFILE_POPULARITY_TITLE,
                CommonGameAreas.PROFILE_POPULARITY_TITLE_AREA));
        assertTrue(found(frame, TemplatesEnum.GAME_PROFILE_POPULARITY_AMAZING_BUTTON,
                CommonGameAreas.PROFILE_POPULARITY_BUTTON_AREA));
        assertFalse(found(frame, TemplatesEnum.GAME_PROFILE_SETTINGS_BUTTON,
                CommonGameAreas.PROFILE_SETTINGS_BUTTON_AREA));
    }

    @Test
    void doesNotReportTheNoticeOnAPlainChiefProfile() throws IOException {
        byte[] frame = encoded("/startup/chief-profile-settings-redacted.png");

        assertFalse(found(frame, TemplatesEnum.GAME_PROFILE_POPULARITY_TITLE,
                CommonGameAreas.PROFILE_POPULARITY_TITLE_AREA));
        assertFalse(found(frame, TemplatesEnum.GAME_PROFILE_POPULARITY_AMAZING_BUTTON,
                CommonGameAreas.PROFILE_POPULARITY_BUTTON_AREA));
    }

    private static boolean found(byte[] frame, TemplatesEnum template, AreaData area) {
        var result = OpenCvPatternLocator.locatePattern(frame, template, area.topLeft(), area.bottomRight(), THRESHOLD);
        return result != null && result.isFound();
    }

    private byte[] encoded(String path) throws IOException {
        try (InputStream stream = getClass().getResourceAsStream(path)) {
            return Objects.requireNonNull(stream, "Missing frame: " + path).readAllBytes();
        }
    }
}
