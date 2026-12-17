package dev.frostguard.engine.nav;

import dev.frostguard.api.domain.OcrSettingsData;
import dev.frostguard.api.domain.OcrSettingsData.TextLayout;

import java.awt.Color;
import java.util.regex.Pattern;

// Shared OCR presets and regex helpers for OCR-based game-state readers.
public final class CommonOCRSettings {

    public static final OcrSettingsData FISHING_DEPTH_SETTINGS = OcrSettingsData.builder()
            .textLayout(TextLayout.SINGLE_WORD).allowedGlyphs("0123456789mM").build();
    public static final OcrSettingsData FISHING_CURRENT_DEPTH_SETTINGS = FISHING_DEPTH_SETTINGS.toConfigurator()
            .textLayout(TextLayout.SINGLE_LINE).isolateForeground(true).targetColor(java.awt.Color.WHITE).build();
    public static final OcrSettingsData FISHING_RESULT_SETTINGS = OcrSettingsData.builder()
            .textLayout(TextLayout.SINGLE_LINE).allowedGlyphs("HaulExit ").build();

    private CommonOCRSettings() {}

    private static final String LATIN_LETTERS =
            "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ ";

    // Shop labels can wrap to multiple lines and selected/unselected tabs use different colours.
    public static final OcrSettingsData SHOP_TAB_TEXT_SETTINGS =
            OcrSettingsData.builder()
                    .textLayout(TextLayout.SPARSE)
                    .allowedGlyphs(LATIN_LETTERS)
                    .build();

    public static final OcrSettingsData SURVIVOR_STATUS_BUILDING_NAME_SETTINGS =
            OcrSettingsData.builder()
                    .textLayout(TextLayout.SINGLE_LINE)
                    .allowedGlyphs(LATIN_LETTERS)
                    .build();

    // Result-overlay exit hints can be centered with decorative spacing and are English in this scope.
    public static final OcrSettingsData STARTUP_EXIT_HINT_SETTINGS =
            OcrSettingsData.builder()
                    .textLayout(TextLayout.SPARSE)
                    .allowedGlyphs(LATIN_LETTERS)
                    .build();

    // stamina fraction: "123/500" style
    public static final OcrSettingsData STAMINA_FRACTION_SETTINGS =
            buildConfig("0123456789/", true, 255, 255, 255, TextLayout.SINGLE_LINE);

    // spent stamina: digits only, near-white foreground
    public static final OcrSettingsData SPENT_STAMINA_SETTINGS =
            buildSpentStaminaConfig();

    // Mystery Shop badge counter: near-white digits, optional thousands comma.
    // Measured glyphs are about (232, 235, 238), inside the channel tolerance of white.
    public static final OcrSettingsData MYSTERY_BADGE_BALANCE_SETTINGS =
            buildConfig("0123456789,", true, 255, 255, 255, TextLayout.SINGLE_LINE);

    // travel time: "12:34:56" in white, next to a clock icon that has no white pixel at all
    public static final OcrSettingsData TRAVEL_TIME_SETTINGS =
            buildConfig("0123456789:", true, 255, 255, 255, TextLayout.SINGLE_LINE);

    // Pet Adventure "Remaining attempts today: N" banner; no capital O, so the count reads as 0.
    public static final OcrSettingsData PET_ADVENTURE_ATTEMPTS_SETTINGS =
            buildConfig("Remaingtsody: 0123456789", true, 255, 255, 255, TextLayout.SINGLE_LINE);

    // march queue countdown: "00:01:53" in white on top of the progress bar
    public static final OcrSettingsData MARCH_QUEUE_TIMER_SETTINGS =
            buildConfig("0123456789:", true, 255, 255, 255, TextLayout.SINGLE_LINE);

    public static final OcrSettingsData INTEL_COOLDOWN_SETTINGS =
            buildConfig("0123456789:", true, 255, 255, 255, TextLayout.SINGLE_LINE);

    // Daily sidebar status: "Intel Gain: 8" in green.
    public static final OcrSettingsData INTEL_GAIN_SETTINGS =
            buildConfig("IntelGain: 0123456789", true, 0, 193, 0, TextLayout.SINGLE_LINE);

    // Pet Skill "On cooldown: 1d 06:50:37" line on the plain panel background. Raw glyphs keep the
    // slender "1"; the label letters stay so the parser can anchor the value after "cooldown".
    public static final OcrSettingsData PET_SKILL_COOLDOWN_LINE_SETTINGS =
            buildConfig("0123456789d: Oncolw", false, 0, 0, 0, TextLayout.SINGLE_LINE);

    // polar terror level: dark slate digits inside a pale pill
    public static final OcrSettingsData POLAR_LEVEL_SETTINGS =
            OcrSettingsData.assembler()
                    .charWhitelist("0123456789")
                    .textLayout(TextLayout.SINGLE_LINE)
                    .stripBackground(true)
                    .setTextColor(new Color(66, 84, 108))
                    .build();

    // special rewards heading: "Special Rewards (8 left)" in white on a blue section bar
    public static final OcrSettingsData POLAR_SPECIAL_REWARDS_SETTINGS =
            buildConfig("SpecialRewardsleft0123456789() ", true,
                    255, 255, 255, TextLayout.SINGLE_LINE);

    // Expert Bonus heading: "Expert Bonus (Remaining Chests: 3)" in white on a blue section bar.
    public static final OcrSettingsData POLAR_EXPERT_BONUS_SETTINGS =
            buildConfig("ExpertBonusRemainingChests0123456789(): ", true,
                    255, 255, 255, TextLayout.SINGLE_LINE);

    // Minister appointment slot text: dark slate on pale blue, such as "13:30-14:00",
    // "UTC: 2026/12/11 13:30-14:00" or "Successfully reserved: 13:30-14:00".
    public static final OcrSettingsData MINISTER_SLOT_TEXT_SETTINGS =
            OcrSettingsData.builder()
                    .textLayout(TextLayout.SINGLE_LINE)
                    .allowedGlyphs(LATIN_LETTERS + "0123456789:-/")
                    .build();

    // Occupant column of a slot row: grey "None" when free, an avatar when held.
    public static final OcrSettingsData MINISTER_SLOT_OCCUPANT_SETTINGS =
            OcrSettingsData.builder()
                    .textLayout(TextLayout.SINGLE_WORD)
                    .allowedGlyphs(LATIN_LETTERS)
                    .build();

    // extraction pattern for pulling first integer from noisy OCR text
    public static final Pattern NUMBER_PATTERN = Pattern.compile(".*?(\\d+).*");

    private static OcrSettingsData buildConfig(String glyphs, boolean isolate,
                                               int r, int g, int b,
                                               TextLayout layout) {
        OcrSettingsData.Configurator builder = OcrSettingsData.builder()
                .allowedGlyphs(glyphs)
                .textLayout(layout);
        if (isolate) builder.isolateForeground(true).targetColor(new Color(r, g, b));
        return builder.build();
    }

    private static OcrSettingsData buildSpentStaminaConfig() {
        return OcrSettingsData.builder()
                .textLayout(TextLayout.SINGLE_LINE)
                .isolateForeground(true)
                .targetColor(new Color(254, 254, 254))
                .allowedGlyphs("0123456789")
                .build();
    }
}
