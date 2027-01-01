package dev.frostguard.engine.nav;

import dev.frostguard.api.domain.AreaData;
import dev.frostguard.api.domain.PointData;

/**
 * Coordinate catalogue for interactive game regions and OCR zones.
 * All values target the standard 720 × 1280 viewport.
 */
public final class CommonGameAreas {

    // Event shortcuts sit in two bands: the inset city art and the right-hand
    // column. Sign-in/Deals push the column slot down; keep the top edge under
    // the HUD bar and the bottom above the pet/mail buttons.
    public static final AreaData FISHING_HOME_ENTRY = AreaData.of(475, 115, 720, 580);
    public static final AreaData FISHING_TOURNAMENT_TAB = AreaData.of(45, 105, 225, 175);
    public static final AreaData FISHING_ICE_CAST_BUTTON = AreaData.of(370, 1140, 670, 1240);
    public static final AreaData FISHING_FREE_BAIT = AreaData.of(497, 1095, 579, 1129);
    public static final AreaData FISHING_DEPTH = AreaData.of(20, 20, 140, 93);
    public static final AreaData FISHING_DEPTH_HUD = AreaData.of(0, 0, 175, 100);
    public static final AreaData FISHING_CAPACITY_HUD = AreaData.of(0, 108, 175, 157);
    public static final AreaData FISHING_PROTECTION_HUD = AreaData.of(0, 167, 175, 215);
    public static final AreaData FISHING_CURRENT_DEPTH = AreaData.of(20, 20, 150, 63);
    // Keep the lower/right HUD border outside the text region.
    public static final AreaData FISHING_MAXIMUM_DEPTH = AreaData.of(35, 64, 125, 91);
    public static final AreaData FISHING_LINE_LENGTH = AreaData.of(145, 870, 225, 905);
    public static final AreaData FISHING_HAUL_HEADING = AreaData.of(265, 193, 455, 264);
    public static final AreaData FISHING_HAUL_EXIT_LABEL = AreaData.of(170, 1090, 275, 1147);
    public static final AreaData FISHING_HAUL_EXIT_BUTTON = AreaData.of(100, 1090, 325, 1155);

    private CommonGameAreas() {}

    // ── micro-factories ──────────────────────────────────────────────

    private static AreaData region(int x1, int y1, int x2, int y2) {
        return new AreaData(new PointData(x1, y1), new PointData(x2, y2));
    }

    private static PointData point(int x, int y) {
        return new PointData(x, y);
    }

    // ── account / energy panel ───────────────────────────────────────

    public static final AreaData PROFILE_AVATAR        = region(24, 24, 61, 61);
    // The can and stamina value remain in this HUD band in both City and World.
    public static final AreaData HUD_STAMINA_ENTRY     = region(8, 101, 105, 126);
    public static final AreaData STAMINA_OCR_AREA      = region(324, 255, 477, 289);
    public static final AreaData SPENT_STAMINA_OCR_AREA = region(540, 1215, 590, 1245);
    // English "Tap anywhere to exit" hints are rendered in this lower strip on result overlays.
    public static final AreaData STARTUP_EXIT_HINT_OCR_AREA = region(0, 1160, 719, 1279);
    public static final AreaData STARTUP_EXIT_HINT_TAP_AREA = region(180, 1160, 540, 1279);

    // Survivor Status gives deterministic City camera navigation to these newer buildings.
    // Both flows use fixed controls measured from the standard 720 x 1280 viewport.
    public static final AreaData SURVIVOR_STATUS_ENTRY = region(238, 0, 366, 30);
    public static final AreaData SURVIVOR_STATUS_BAKERY_ENTRY = region(41, 721, 124, 808);
    public static final AreaData SURVIVOR_STATUS_BAKERY_GO = region(162, 626, 326, 674);
    public static final AreaData SURVIVOR_STATUS_BAKERY_UNFOCUS = region(166, 669, 618, 860);
    public static final PointData SURVIVOR_STATUS_BAKERY_RESET_FROM = point(355, 664);
    public static final PointData SURVIVOR_STATUS_BAKERY_RESET_TO = point(351, 900);
    public static final PointData SURVIVOR_STATUS_FARM_SCROLL_FROM = point(344, 934);
    public static final PointData SURVIVOR_STATUS_FARM_SCROLL_TO = point(341, 600);
    public static final AreaData SURVIVOR_STATUS_FARM_NAME = region(140, 1023, 229, 1061);
    public static final AreaData SURVIVOR_STATUS_FARM_ENTRY = region(37, 1032, 124, 1118);
    public static final AreaData SURVIVOR_STATUS_FARM_GO = region(160, 936, 326, 985);
    public static final AreaData SURVIVOR_STATUS_FARM_UNFOCUS = region(600, 804, 703, 884);

    // These compact zones contain the reward indicator after the City building navigation.
    public static final AreaData BAKERY_REWARD_ICON_SEARCH = region(319, 470, 391, 532);
    public static final AreaData FARM_REWARD_ICON_SEARCH = region(272, 474, 351, 548);
    public static final AreaData BUILDING_DAILY_REWARD_OVERLAY_EXIT = region(110, 1046, 673, 1252);

    // The cooldown stays in the top banner while Intel markers remain, then moves to the center
    // after every completed Intel reward has been claimed.
    public static final AreaData INTEL_COOLDOWN_WITH_MARKERS_OCR_AREA = region(378, 103, 508, 146);
    public static final AreaData INTEL_COOLDOWN_EMPTY_MAP_OCR_AREA    = region(378, 580, 530, 640);
    public static final AreaData INTEL_CLAIM_ALL_AREA                 = region(190, 1050, 530, 1200);

    // Furnace detail entry, distinct from the final building confirmation dialog.
    public static final AreaData FURNACE_PANEL_TITLE = region(0, 650, 245, 760);
    public static final AreaData FURNACE_PANEL_UPGRADE = region(475, 650, 715, 760);

    // ── side panel navigation ────────────────────────────────────────

    // The collapsed panel exposes only a thin handle at the left edge. A trigger tap is allowed only
    // after the caller has proved that no selected tab is visible, and the result is then verified.
    // An expanded World march list can cover this handle with Add March Queue.
    // Collapse the detected march panel before using the handle, keeping away from the display edge.
    public static final AreaData LEFT_MENU_TRIGGER        = region(6, 546, 16, 554);
    public static final AreaData WORLD_MARCH_PANEL_TOGGLE_AREA = region(5, 210, 45, 265);
    public static final AreaData LEFT_MENU_CITY_TAB       = region(9, 246, 146, 293);
    public static final AreaData LEFT_MENU_WILDERNESS_TAB = region(155, 246, 293, 293);
    public static final AreaData LEFT_MENU_DAILY_TAB      = region(302, 246, 438, 293);
    public static final AreaData LEFT_MENU_CLOSE          = region(450, 510, 482, 594);

    // Interior samples intentionally avoid rounded borders. The selected tab is substantially
    // brighter than both unselected tabs in every supplied post-update frame.
    private static final AreaData LEFT_MENU_CITY_TAB_SAMPLE       = region(20, 252, 135, 288);
    private static final AreaData LEFT_MENU_WILDERNESS_TAB_SAMPLE = region(165, 252, 286, 288);
    private static final AreaData LEFT_MENU_DAILY_TAB_SAMPLE      = region(310, 252, 430, 288);

    public static final AreaData SIDEBAR_CONTENT = region(10, 300, 440, 880);
    public static final AreaData SIDEBAR_ROW_ICON_COLUMN = region(15, 300, 80, 880);
    public static final PointData SIDEBAR_RESET_FROM = point(360, 350);
    public static final PointData SIDEBAR_RESET_TO = point(360, 820);
    public static final PointData SIDEBAR_SCROLL_FROM = point(360, 800);
    public static final PointData SIDEBAR_SCROLL_TO = point(360, 350);
    public static final PointData SIDEBAR_SCROLL_TOWARD_BOTTOM_FROM = point(360, 720);
    public static final PointData SIDEBAR_SCROLL_TOWARD_BOTTOM_TO = point(360, 600);

    public static AreaData sidebarTab(SidebarSection section) {
        return switch (section) {
            case CITY -> LEFT_MENU_CITY_TAB;
            case WILDERNESS -> LEFT_MENU_WILDERNESS_TAB;
            case DAILY -> LEFT_MENU_DAILY_TAB;
        };
    }

    public static AreaData sidebarTabSample(SidebarSection section) {
        return switch (section) {
            case CITY -> LEFT_MENU_CITY_TAB_SAMPLE;
            case WILDERNESS -> LEFT_MENU_WILDERNESS_TAB_SAMPLE;
            case DAILY -> LEFT_MENU_DAILY_TAB_SAMPLE;
        };
    }

    // ── shop footer navigation ──────────────────────────────────────

    public static final int SHOP_TAB_VISIBLE_COUNT = 3;
    private static final int SHOP_TAB_LEFT = 2;
    private static final int SHOP_TAB_TOP = 1208;
    private static final int SHOP_TAB_WIDTH = 189;
    private static final int SHOP_TAB_HEIGHT = 65;
    private static final int SHOP_TAB_PITCH = 198;
    private static final int SHOP_TAB_TAP_MARGIN = 10;
    private static final int SHOP_VIEWPORT_WIDTH = 720;

    public static final AreaData SHOP_LEFTMOST_TAB_OCR_AREA =
            region(SHOP_TAB_LEFT, SHOP_TAB_TOP,
                    SHOP_TAB_LEFT + SHOP_TAB_WIDTH, SHOP_TAB_TOP + SHOP_TAB_HEIGHT);
    public static final AreaData SHOP_RIGHTMOST_TAB_OCR_AREA =
            region(SHOP_VIEWPORT_WIDTH - SHOP_TAB_LEFT - SHOP_TAB_WIDTH, SHOP_TAB_TOP,
                    SHOP_VIEWPORT_WIDTH - SHOP_TAB_LEFT, SHOP_TAB_TOP + SHOP_TAB_HEIGHT);

    public static AreaData shopTabTapArea(int visibleSlot) {
        if (visibleSlot < 0 || visibleSlot >= SHOP_TAB_VISIBLE_COUNT) {
            throw new IllegalArgumentException("Shop tab slot must be between 0 and 2");
        }
        int left = SHOP_TAB_LEFT + visibleSlot * SHOP_TAB_PITCH;
        return insetShopTabArea(left);
    }

    public static AreaData shopTabTapAreaFromRight(int visibleSlotFromRight) {
        if (visibleSlotFromRight < 0 || visibleSlotFromRight >= SHOP_TAB_VISIBLE_COUNT) {
            throw new IllegalArgumentException("Shop tab slot from right must be between 0 and 2");
        }
        int rightmostLeft = SHOP_VIEWPORT_WIDTH - SHOP_TAB_LEFT - SHOP_TAB_WIDTH;
        int left = rightmostLeft - visibleSlotFromRight * SHOP_TAB_PITCH;
        return insetShopTabArea(left);
    }

    private static AreaData insetShopTabArea(int left) {
        return region(
                left + SHOP_TAB_TAP_MARGIN,
                SHOP_TAB_TOP + SHOP_TAB_TAP_MARGIN,
                left + SHOP_TAB_WIDTH - SHOP_TAB_TAP_MARGIN,
                SHOP_TAB_TOP + SHOP_TAB_HEIGHT - SHOP_TAB_TAP_MARGIN);
    }

    // ── march slot grid (top-left / bottom-right, slot 6→1) ─────────

    public static final PointData[] MARCH_SLOTS_TOP_LEFT = {
            point(189, 740), point(189, 667), point(189, 594),
            point(189, 521), point(189, 448), point(189, 375)
    };

    public static final PointData[] MARCH_SLOTS_BOTTOM_RIGHT = {
            point(258, 768), point(258, 695), point(258, 622),
            point(258, 549), point(258, 476), point(258, 403)
    };

    // ── wilderness March Queue rows (index 0 → queue 1, top) ─────────
    //
    // Each row carries an activity icon on the left and, below its title, a status line holding
    // either a word ("Idle"/"Unlock"/"Unavailable") or a countdown. Stationed troops show no status
    // line at all. The timer window matches the geometry GatherRoutine has been reading for a while.

    private static final int[] MARCH_QUEUE_ROW_Y = { 375, 448, 521, 594, 667, 740 };

    public static final AreaData[] MARCH_QUEUE_STATUS = marchQueueRows(150, 0, 300, 28);
    public static final AreaData[] MARCH_QUEUE_TIMER  = marchQueueRows(152, 3, 292, 22);
    public static final AreaData[] MARCH_QUEUE_TITLE  = marchQueueRows(70, -29, 340, -1);
    // padded past the 46x46 icon so template matching has room to slide
    public static final AreaData[] MARCH_QUEUE_ICON   = marchQueueRows(18, -27, 72, 27);

    private static AreaData[] marchQueueRows(int x1, int offsetY1, int x2, int offsetY2) {
        AreaData[] rows = new AreaData[MARCH_QUEUE_ROW_Y.length];
        for (int i = 0; i < rows.length; i++) {
            rows[i] = region(x1, MARCH_QUEUE_ROW_Y[i] + offsetY1, x2, MARCH_QUEUE_ROW_Y[i] + offsetY2);
        }
        return rows;
    }

    // ── alliance war controls ────────────────────────────────────────

    public static final AreaData BOTTOM_MENU_ALLIANCE_BUTTON       = region(493, 1187, 561, 1240);
    public static final AreaData ALLIANCE_WAR_RALLY_TAB            = region(81, 114, 195, 152);
    public static final AreaData ALLIANCE_AUTOJOIN_MENU_BUTTON     = region(260, 1200, 450, 1240);
    public static final AreaData ALLIANCE_AUTOJOIN_DISABLE_BUTTON  = region(120, 1069, 249, 1122);

    // ── rally flag & deployment ──────────────────────────────────────

    // The whole flag tab strip. Slot centres drift a few pixels between profiles, so padlocks are
    // located across the strip and mapped to the nearest slot rather than searched slot by slot.
    public static final AreaData RALLY_FLAG_BAR         = region(0, 88, 700, 158);
    // Equalize sits in the bottom button bar, but its x shifts once a profile unlocks the Balance
    // button beside it, so it is matched inside the bar rather than tapped at a fixed point.
    public static final AreaData RALLY_BOTTOM_BUTTON_BAR      = region(0, 1130, 460, 1279);
    public static final AreaData RALLY_TROOP_TRAINING_AREA    = region(190, 900, 530, 1060);
    public static final AreaData RALLY_MARCH_QUEUE_FULL_AREA  = region(220, 300, 500, 380);
    public static final PointData RALLY_MARCH_QUEUE_FULL_CLOSE = point(640, 338);
    // Body of the "Other Troops are marching toward the same target" confirmation.
    public static final AreaData SAME_TARGET_DIALOG_AREA      = region(60, 555, 680, 650);

    // ── Hold-a-rally preparation time ────────────────────────────────
    //
    // The dialog keeps whatever preparation time was last picked in game and the bot never sets it,
    // so the ticked option is read per rally. Only a green tick marks the active option.

    public static final int[] RALLY_SET_TIME_MINUTES = { 3, 5, 10, 15 };
    public static final AreaData[] RALLY_SET_TIME_CHECKBOXES = {
            region(110, 592, 152, 634), region(375, 592, 417, 634),
            region(110, 670, 152, 712), region(375, 670, 417, 712)
    };

    // Polar Terror search panel: the level number sits in the pill right of the slider, not on the
    // slider bar itself.
    public static final AreaData POLAR_LEVEL_DISPLAY = region(565, 1030, 665, 1078);
    public static final AreaData POLAR_SEARCH_BUTTON = region(301, 1200, 412, 1229);
    // Without Expert Bonus, Special Rewards is the first section in the initial Reward Details viewport.
    public static final AreaData POLAR_SPECIAL_REWARDS_WITHOUT_EXPERT_HEADER = region(35, 510, 685, 565);
    // When Expert Bonus is active, the Reward Details dialog initially presents both headers here.
    public static final AreaData POLAR_EXPERT_BONUS_HEADER = region(35, 510, 685, 565);
    public static final AreaData POLAR_SPECIAL_REWARDS_WITH_EXPERT_HEADER = region(35, 800, 685, 860);
    public static final PointData POLAR_REWARD_DETAILS_CLOSE = point(665, 195);

    // ── stamina "Obtain more" dialog ─────────────────────────────────
    //
    // Reachable both from a red deploy cost and straight from the profile stamina bar.

    public static final AreaData STAMINA_DIALOG_CURRENT     = region(340, 248, 470, 292);
    public static final AreaData STAMINA_DIALOG_ITEM_COUNT  = region(116, 535, 154, 570);
    public static final AreaData STAMINA_DIALOG_USE_BUTTON  = region(490, 480, 670, 565);
    public static final PointData STAMINA_DIALOG_CLOSE      = point(665, 135);
    // Includes the complete first digit. Starting at x=510 clipped its left half on the Intel
    // formation layout, turning "00:00:15" into the valid but false ten-hour value "10:00:15".
    public static final AreaData TRAVEL_TIME_OCR_AREA   = region(500, 1134, 622, 1162);

    // ── character identity ───────────────────────────────────────────

    // Row 1: Character Name (covers text, padding for descenders, stops before pencil edit icon)
    public static final AreaData CHARACTER_NAME_OCR_AREA = region(280, 830, 600, 885);
    // Row 2: Character ID (skips 'ID:' prefix and space, covers 9 digits, stops before copy icon)
    public static final AreaData CHARACTER_ID_OCR_AREA   = region(315, 895, 465, 935);
    /** The copy button beside the ID. The row moves with the sections shown under the profile card. */
    public static final AreaData PROFILE_ID_COPY_ICON_AREA = region(420, 400, 560, 1150);
    /**
     * From the button's centre to the right edge of the ID area. Measured on 720x1280 frames with the card
     * at its usual height: the centre is at x=484 and CHARACTER_ID_OCR_AREA ends at x=465.
     */
    public static final int CHARACTER_ID_COPY_ICON_CLEARANCE_X = 19;

    public static final AreaData PROFILE_SETTINGS_BUTTON_AREA =
            region(540, 1150, 720, 1250);
    // "You're getting popular!" like notice that can slide over Chief Profile after it opens.
    public static final AreaData PROFILE_POPULARITY_TITLE_AREA =
            region(60, 320, 660, 440);
    public static final AreaData PROFILE_POPULARITY_BUTTON_AREA =
            region(180, 770, 540, 880);
    public static final AreaData PROFILE_SETTINGS_SWITCH_CHARACTER_BUTTON_AREA =
            region(30, 280, 340, 380);
    public static final AreaData PROFILE_SETTINGS_SWITCH_CHARACTER_CHARACTER_LIST_AREA =
            region(60, 380, 660, 1100);
    public static final AreaData PROFILE_SETTINGS_SWITCH_CHARACTER_PROMPT_BUTTON_AREA =
            region(50, 750, 670, 850);
    public static final AreaData PROFILE_SETTINGS_SWITCH_CHARACTER_CONFIRM_DIALOG_NAME_OCR_AREA =
            region(170, 650, 550, 700);

    // ── character name above furnace template (relative offsets) ─────

    public static final int CHARACTER_NAME_ABOVE_FURNACE_TOP_OFFSET_Y    = 60;
    public static final int CHARACTER_NAME_ABOVE_FURNACE_BOTTOM_OFFSET_Y = 10;
    public static final int CHARACTER_NAME_ABOVE_FURNACE_X_START          = 210;
    public static final int CHARACTER_NAME_ABOVE_FURNACE_X_END            = 500;

    // Castle Battle > Appointment > Minister of Education, measured on 720x1280 frames from 2026-12-11.
    public static final AreaData CASTLE_BATTLE_APPOINTMENT_SEARCH = AreaData.of(0, 960, 720, 1140);
    public static final AreaData MINISTER_CARD_GRID_SEARCH = AreaData.of(30, 670, 690, 1250);
    // Quick Apply is centred when the account is not seated and moves left of Relieve while it is.
    public static final AreaData MINISTER_QUICK_APPLY_SEARCH = AreaData.of(120, 1080, 520, 1190);
    // Relieve appears only while this account holds the seat.
    public static final AreaData MINISTER_RELIEVE_SEARCH = AreaData.of(400, 1080, 690, 1190);
    public static final AreaData MINISTER_DIALOG_CLOSE = AreaData.of(648, 98, 684, 132);
    // "Successfully reserved: 13:30-14:00" above the Unreserve/View buttons once this account holds a slot.
    public static final AreaData MINISTER_RESERVED_SUMMARY = AreaData.of(100, 1040, 620, 1078);
    // Scrollable slot rows below the stats box; date headers interrupt the 90 px row rhythm.
    public static final AreaData MINISTER_SLOT_LIST = AreaData.of(56, 500, 664, 1025);
    public static final int MINISTER_SLOT_ROW_HALF_HEIGHT = 22;
    public static final int MINISTER_SLOT_TIME_X_START = 60;
    public static final int MINISTER_SLOT_TIME_X_END = 235;
    public static final int MINISTER_SLOT_OCCUPANT_X_START = 288;
    public static final int MINISTER_SLOT_OCCUPANT_X_END = 372;
    public static final AreaData MINISTER_SLOT_LIST_SWIPE = AreaData.of(330, 700, 390, 950);
    // Quick Apply popup: "UTC: 2026/12/11 13:30-14:00" with a UTC/local toggle at the end of the line.
    public static final AreaData MINISTER_QUICK_APPLY_SLOT_LINE = AreaData.of(60, 598, 600, 640);
    public static final AreaData MINISTER_QUICK_APPLY_CONFIRM_SEARCH = AreaData.of(360, 720, 690, 820);
    public static final AreaData MINISTER_QUICK_APPLY_CANCEL = AreaData.of(70, 742, 330, 800);
    // In local-time mode the longer label pushes the toggle right to about x=612.
    public static final AreaData MINISTER_QUICK_APPLY_LOCAL_TOGGLE = AreaData.of(602, 606, 624, 632);
    // Slot detail page opened by a row's Apply button.
    public static final AreaData MINISTER_SLOT_DETAIL_APPLY_SEARCH = AreaData.of(200, 1030, 520, 1160);
    public static final AreaData MINISTER_SLOT_DETAIL_CLOSE = AreaData.of(648, 141, 684, 176);
}
