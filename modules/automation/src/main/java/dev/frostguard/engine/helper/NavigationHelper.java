package dev.frostguard.engine.helper;

import dev.frostguard.api.configs.TemplatesEnum;
import dev.frostguard.api.configs.TpMessageSeverityEnum;
import dev.frostguard.api.domain.AccountDescriptor;
import dev.frostguard.api.domain.AreaData;
import dev.frostguard.api.domain.ImageSearchResultData;
import dev.frostguard.api.domain.PointData;
import dev.frostguard.api.domain.RawImageData;
import dev.frostguard.engine.diagnostics.DiagnosticSnapshotStore;
import dev.frostguard.engine.emulator.EmulatorController;
import dev.frostguard.engine.error.HomeNotFoundException;
import dev.frostguard.engine.error.ProfileInReconnectStateException;
import dev.frostguard.engine.input.TapInteractionService;
import dev.frostguard.engine.nav.ButtonConstants;
import dev.frostguard.engine.nav.CommonGameAreas;
import dev.frostguard.engine.nav.CommonOCRSettings;
import dev.frostguard.engine.nav.SearchConfigConstants;
import dev.frostguard.engine.nav.SidebarDestination;
import dev.frostguard.engine.nav.SidebarRowLookup;
import dev.frostguard.engine.nav.SidebarSection;
import dev.frostguard.engine.nav.ShopTab;
import dev.frostguard.engine.schedule.LaunchPoint;
import dev.frostguard.engine.service.LoggingService;
import dev.frostguard.vision.logging.ProfileContextLogger;
import dev.frostguard.vision.convert.ImageConverter;

import java.time.Instant;

// Screen location verification and cross-screen navigation for
// primary game views and auxiliary menus.
public class NavigationHelper {

    private static final int MAX_INTEL_NAV_PASSES = 3;
    private static final int BANK_NAVIGATION_ATTEMPTS = 2;
    private static final long DEALS_CAROUSEL_SETTLE_MS = 1000L;
    private static final long BANK_INTERFACE_SETTLE_MS = 1500L;
    private static final PointData DEALS_SWIPE_START = new PointData(630, 143);
    private static final PointData DEALS_SWIPE_END = new PointData(2, 128);
    private static final PointData DEALS_TAB_BAR_TOP_LEFT = new PointData(0, 80);
    private static final PointData DEALS_TAB_BAR_BOTTOM_RIGHT = new PointData(720, 190);
    static final AreaData WORLD_INTEL_BUTTON_AREA = area(615, 800, 715, 1000);
    private static final TemplateSearchHelper.SearchConfig WORLD_INTEL_BUTTON_SEARCH =
            TemplateSearchHelper.SearchConfig.builder()
                    .withMaxAttempts(2)
                    .withDelay(250)
                    .withThreshold(88)
                    .withArea(WORLD_INTEL_BUTTON_AREA)
                    .build();

    private static final TemplateSearchHelper.SearchConfig ALLIANCE_MENU_ENTRY_SEARCH =
            TemplateSearchHelper.SearchConfig.builder()
                    .withMaxAttempts(3)
                    .withDelay(200)
                    .withThreshold(90)
                    .withMinSearchMillis(3_000)
                    .build();

    /**
     * The clouds between city and world have been seen lasting about four seconds. Back pressed
     * during them is applied to the arriving scene, where it opens the quit-game dialog.
     */
    private static final TemplateSearchHelper.SearchConfig SCENE_ARRIVAL_SEARCH =
            TemplateSearchHelper.SearchConfig.builder()
                    .withMaxAttempts(2)
                    .withDelay(300)
                    .withThreshold(SearchConfigConstants.DEFAULT_SINGLE.getThreshold())
                    .withMinSearchMillis(8_000)
                    .build();

    private static final PointData EVENT_TAB_SEARCH_TOP_LEFT = new PointData(0, 80);
    private static final PointData EVENT_TAB_SEARCH_BOTTOM_RIGHT = new PointData(720, 210);
    private static final PointData EVENT_TAB_RESET_FROM = new PointData(80, 120);
    private static final PointData EVENT_TAB_RESET_TO = new PointData(578, 130);
    private static final PointData EVENT_TAB_SCAN_FROM = new PointData(630, 143);
    private static final PointData EVENT_TAB_SCAN_TO = new PointData(400, 128);
    private static final int EVENT_TAB_RESET_SWIPES = 3;
    private static final int EVENT_TAB_SCAN_SWIPES = 7;
    private static final long EVENT_TAB_SETTLE_MS = 1000L;
    private static final AreaData LABYRINTH_LEADERBOARD = area(646, 185, 704, 264);
    private static final AreaData LABYRINTH_CATEGORY = area(90, 190, 320, 450);
    private static final AreaData ALLIANCE_POWER_RANKINGS = area(80, 1035, 290, 1100);
    private static final PointData RANKING_SCROLL_FROM = new PointData(360, 900);
    private static final PointData RANKING_SCROLL_TO = new PointData(360, 620);
    private static final int ALLIANCE_POWER_RANKING_SCROLLS = 23;
    private static final int ALLIANCE_POWER_RANKING_SCROLL_DURATION_MS = 250;
    private static final long ALLIANCE_POWER_ROW_LOAD_MS = 500;
    static final AreaData CRYSTAL_LAB_TUTORIAL_DISMISSAL = AreaData.of(470, 890, 490, 910);
    static final AreaData CRYSTAL_LAB_BUILDING_ANCHOR = AreaData.of(330, 600, 500, 780);
    private static final int CRYSTAL_LAB_NAVIGATION_ATTEMPTS = 2;
    private static final int CRYSTAL_LAB_ANCHOR_CHECKS = 3;
    private static final int CRYSTAL_LAB_UI_CHECKS = 3;
    private static final long CRYSTAL_LAB_CHECK_DELAY_MS = 500L;
    private static final long CRYSTAL_LAB_CITY_SETTLE_MS = 1_000L;
    private static final long BUILDING_NAVIGATION_SETTLE_MS = 500L;
    private static final int FARM_ENTRY_CHECKS = 4;
    private static final long ISLAND_DRAW_MS = 5_000L;
    /** The Intel map has been seen taking about four seconds to replace the world map. */
    private static final long INTEL_SCREEN_WAIT_MS = 6_000L;

    private final TemplateSearchHelper searcher;
    private final EmulatorController emu;
    private final String device;
    private final TapInteractionService taps;
    private final ProfileContextLogger log;
    private final String accountName;
    private final LoggingService logs;
    private final SidebarNavigator sidebar;
    private final ShopNavigator shops;

    public NavigationHelper(EmulatorController emuManager, String emulatorNumber,
                            AccountDescriptor profile) {
        this(emuManager, emulatorNumber, profile,
                TapInteractionService.forController(emuManager, emulatorNumber),
                new TemplateSearchHelper(emuManager, emulatorNumber, profile));
    }

    NavigationHelper(EmulatorController emuManager, String emulatorNumber, AccountDescriptor profile,
                     TapInteractionService taps, TemplateSearchHelper searcher) {
        this.emu = emuManager;
        this.device = emulatorNumber;
        this.taps = taps;
        this.searcher = searcher;
        this.log = new ProfileContextLogger(NavigationHelper.class, profile);
        this.accountName = profile.getName();
        this.logs = LoggingService.obtain();
        this.sidebar = new SidebarNavigator(emuManager, emulatorNumber, profile);
        this.shops = new ShopNavigator(emuManager, emulatorNumber, profile);
    }

    // ── alliance menu ────────────────────────────────────────────────

    public boolean navigateToAllianceMenu(AllianceMenu menu) {
        taps.tapInside(ButtonConstants.BOTTOM_MENU_ALLIANCE_BUTTON);

        TemplatesEnum tpl;
        if (menu == AllianceMenu.WAR) tpl = TemplatesEnum.ALLIANCE_WAR_BUTTON;
        else if (menu == AllianceMenu.CHESTS) tpl = TemplatesEnum.ALLIANCE_CHEST_BUTTON;
        else if (menu == AllianceMenu.TERRITORY) tpl = TemplatesEnum.ALLIANCE_TERRITORY_BUTTON;
        else if (menu == AllianceMenu.SHOP) tpl = TemplatesEnum.ALLIANCE_SHOP_BUTTON;
        else if (menu == AllianceMenu.TECH) tpl = TemplatesEnum.ALLIANCE_TECH_BUTTON;
        else if (menu == AllianceMenu.HELP) tpl = TemplatesEnum.ALLIANCE_HELP_BUTTON;
        else tpl = TemplatesEnum.ALLIANCE_TRIUMPH_BUTTON;

        ImageSearchResultData hit = searcher.locatePattern(tpl, ALLIANCE_MENU_ENTRY_SEARCH);
        if (!hit.isFound()) return false;
        taps.tapInside(hit, 1, 1000);
        return true;
    }

    public boolean navigateToLabyrinth() {
        ensureCorrectScreenLocation(LaunchPoint.HOME);
        return navigateToSidebarDestination(SidebarDestination.LAND_OF_HEROES);
    }

    /**
     * Reaches a supported new City building through Survivor Status and leaves
     * the camera unfocused so the caller can perform its own interaction.
     */
    public boolean navigateToBuilding(BuildingDestination destination) {
        return navigateToBuilding(destination, true);
    }

    /**
     * Reaches a supported new City building while making Farm-entry absence either required or optional.
     */
    public boolean navigateToBuilding(BuildingDestination destination, boolean farmExpected) {
        ensureCorrectScreenLocation(LaunchPoint.HOME);
        broadcastInfo("Navigating through Survivor Status to " + destination.displayName());
        tapSurvivorStatusEntry();
        waitForBuildingTransition();

        if (destination == BuildingDestination.BAKERY) {
            swipeToBakeryEntry();
            waitForBuildingTransition();
        } else if (destination == BuildingDestination.FARM) {
            if (!scrollToFarmEntry()) {
                pressBackFromSurvivorStatus();
                if (farmExpected) {
                    broadcastWarn("Farm entry was not confirmed after the bounded Survivor Status scroll");
                } else {
                    broadcastInfo("Farm entry was not confirmed; Farm is optional for this visit.");
                }
                return false;
            }
        }

        tapBuildingEntry(destination);
        waitForBuildingTransition();
        tapBuildingGo(destination);
        waitForBuildingTransition();
        tapBuildingUnfocusArea(destination);
        waitForBuildingTransition();
        broadcastInfo("Building navigation completed without an action confirmation: "
                + destination.displayName());
        return true;
    }

    void tapSurvivorStatusEntry() {
        taps.tapInside(CommonGameAreas.SURVIVOR_STATUS_ENTRY);
    }

    /** Repeats the swipe with each check because one sent before the list has opened is lost. */
    private boolean scrollToFarmEntry() {
        for (int check = 1; check <= FARM_ENTRY_CHECKS; check++) {
            swipeToFarmEntry();
            waitForBuildingTransition();
            if (isFarmEntryVisible()) {
                return true;
            }
        }
        return false;
    }

    void swipeToFarmEntry() {
        emu.swipeScreen(device, CommonGameAreas.SURVIVOR_STATUS_FARM_SCROLL_FROM,
                CommonGameAreas.SURVIVOR_STATUS_FARM_SCROLL_TO);
    }

    void swipeToBakeryEntry() {
        emu.swipeScreen(device, CommonGameAreas.SURVIVOR_STATUS_BAKERY_RESET_FROM,
                CommonGameAreas.SURVIVOR_STATUS_BAKERY_RESET_TO);
    }

    boolean isFarmEntryVisible() {
        try {
            String text = emu.readText(device, CommonGameAreas.SURVIVOR_STATUS_FARM_NAME.topLeft(),
                    CommonGameAreas.SURVIVOR_STATUS_FARM_NAME.bottomRight(),
                    CommonOCRSettings.SURVIVOR_STATUS_BUILDING_NAME_SETTINGS);
            return text != null && text.toLowerCase(java.util.Locale.ROOT).contains("farm");
        } catch (Exception exception) {
            broadcastWarn("Could not read the Farm Survivor Status entry: "
                    + exception.getClass().getSimpleName());
            return false;
        }
    }

    void tapBuildingEntry(BuildingDestination destination) {
        taps.tapInside(destination.entryArea());
    }

    void tapBuildingGo(BuildingDestination destination) {
        taps.tapInside(destination.goArea());
    }

    void tapBuildingUnfocusArea(BuildingDestination destination) {
        taps.tapInside(destination.unfocusArea());
    }

    void pressBackFromSurvivorStatus() {
        emu.pressBack(device);
    }

    void waitForBuildingTransition() {
        interruptibleWait(BUILDING_NAVIGATION_SETTLE_MS);
    }

    /** Completes the Crystal Laboratory city transition after its Daily sidebar destination is selected. */
    private boolean navigateToCrystalLaboratory() {
        String finalFailure = null;
        for (int attempt = 1; attempt <= CRYSTAL_LAB_NAVIGATION_ATTEMPTS; attempt++) {
            if (!navigateToDirectSidebarDestination(SidebarDestination.CRYSTAL_LABORATORY)) {
                finalFailure = "sidebar-navigation-failed";
            } else {
                tapCrystalLabTutorialDismissal();
                waitForCrystalLabTransition(CRYSTAL_LAB_CITY_SETTLE_MS);

                ImageSearchResultData anchor = locateCrystalLabBuildingAnchor();
                if (anchor == null || !anchor.isFound()) {
                    finalFailure = "building-anchor-missing";
                } else {
                    tapCrystalLabBuildingAnchor(anchor);
                    waitForCrystalLabTransition(CRYSTAL_LAB_CITY_SETTLE_MS);
                    if (isCrystalLabInterfaceVisible()) {
                        broadcastInfo("Crystal Laboratory destination verified");
                        return true;
                    }
                    finalFailure = "screen-validation-failed";
                }
            }

            if (attempt < CRYSTAL_LAB_NAVIGATION_ATTEMPTS) {
                broadcastWarn("Crystal Laboratory navigation attempt " + attempt + "/"
                        + CRYSTAL_LAB_NAVIGATION_ATTEMPTS + " was not confirmed; recovering Home");
                ensureCorrectScreenLocation(LaunchPoint.HOME);
            }
        }

        String snapshot = finalFailure == null || "sidebar-navigation-failed".equals(finalFailure)
                ? "snapshot=not-applicable"
                : retainCrystalLabDiagnosticSnapshot(finalFailure);
        broadcastWarn("Crystal Laboratory navigation failed after " + CRYSTAL_LAB_NAVIGATION_ATTEMPTS
                + " bounded attempts; reason=" + finalFailure + "; " + snapshot);
        return false;
    }

    ImageSearchResultData locateCrystalLabBuildingAnchor() {
        return searcher.locatePatternMono(TemplatesEnum.CRYSTAL_LAB_BUILDING_ANCHOR,
                TemplateSearchHelper.SearchConfig.builder()
                        .withArea(CRYSTAL_LAB_BUILDING_ANCHOR)
                        .withMaxAttempts(CRYSTAL_LAB_ANCHOR_CHECKS)
                        .withDelay(CRYSTAL_LAB_CHECK_DELAY_MS)
                        .withThreshold(90)
                        .build());
    }

    boolean isCrystalLabInterfaceVisible() {
        for (int check = 1; check <= CRYSTAL_LAB_UI_CHECKS; check++) {
            ImageSearchResultData result = locateCrystalLabInterface();
            if (result != null && result.isFound()) {
                return true;
            }
            if (check < CRYSTAL_LAB_UI_CHECKS) {
                waitForCrystalLabTransition(CRYSTAL_LAB_CHECK_DELAY_MS);
            }
        }
        return false;
    }

    ImageSearchResultData locateCrystalLabInterface() {
        return searcher.locatePattern(TemplatesEnum.VALIDATION_CRYSTAL_LAB_UI,
                TemplateSearchHelper.SearchConfig.builder().withThreshold(90).build());
    }

    void tapCrystalLabTutorialDismissal() {
        taps.tapInside(CRYSTAL_LAB_TUTORIAL_DISMISSAL);
    }

    void tapCrystalLabBuildingAnchor(ImageSearchResultData anchor) {
        taps.tapInside(anchor);
    }

    void waitForCrystalLabTransition(long milliseconds) {
        interruptibleWait(milliseconds);
    }

    RawImageData captureCrystalLabDiagnosticFrame() {
        return emu.captureScreen(device);
    }

    DiagnosticSnapshotStore diagnosticSnapshotStore() {
        return DiagnosticSnapshotStore.forCurrentWorkspace();
    }

    String retainCrystalLabDiagnosticSnapshot(String type) {
        try {
            RawImageData frame = captureCrystalLabDiagnosticFrame();
            try {
                ImageConverter.toBufferedImage(frame);
            } catch (RuntimeException failure) {
                return "snapshot=unavailable; reason=capture-returned-no-valid-frame";
            }
            return diagnosticSnapshotStore().write(frame, "crystallaboratory", type, Instant.now())
                    .map(path -> "snapshot=" + path)
                    .orElse("snapshot=unavailable; reason=write-failed");
        } catch (RuntimeException failure) {
            return "snapshot=unavailable; reason=" + failure.getClass().getSimpleName();
        }
    }

    public boolean openSidebarSection(SidebarSection section) {
        return sidebar.openSection(section);
    }

    public boolean navigateToSidebarDestination(SidebarDestination destination) {
        ensureCorrectScreenLocation(LaunchPoint.ANY);
        broadcastInfo("Navigating through sidebar to " + destination);

        boolean reached;
        if (destination.openingPolicy() == SidebarDestination.OpeningPolicy.WILDERNESS_INTEL) {
            reached = navigateToWildernessIntel(destination);
        } else if (destination == SidebarDestination.CRYSTAL_LABORATORY) {
            reached = navigateToCrystalLaboratory();
        } else if (destination == SidebarDestination.LIFE_ESSENCE) {
            reached = navigateToDirectSidebarDestination(destination) && awaitIsland();
        } else {
            reached = navigateToDirectSidebarDestination(destination);
        }

        if (!reached) {
            broadcastWarn("Sidebar navigation failed: " + destination);
        }
        return reached;
    }

    /**
     * The island carries the same City button as the world map. Its buildings and claim markers
     * are drawn a few seconds after that button, so an earlier capture looks like an empty island.
     */
    boolean awaitIsland() {
        if (!searcher.locatePattern(TemplatesEnum.GAME_HOME_WORLD, SCENE_ARRIVAL_SEARCH).isFound()) {
            broadcastWarn("Island did not finish loading");
            return false;
        }
        interruptibleWait(ISLAND_DRAW_MS);
        return true;
    }

    /** Waits for the city after the island exit so the next task does not press Back on the clouds. */
    public void awaitCityAfterIsland() {
        searcher.locatePattern(TemplatesEnum.GAME_HOME_FURNACE, SCENE_ARRIVAL_SEARCH);
    }

    boolean navigateToDirectSidebarDestination(SidebarDestination destination) {
        return sidebar.navigateTo(destination);
    }

    /**
     * Opens Intel through the detected Wilderness shortcut and verifies the destination screen.
     * The caller gets a bounded false result when the shortcut or destination cannot be confirmed.
     */
    public boolean openIntelFromWilderness() {
        ensureCorrectScreenLocation(LaunchPoint.WORLD);
        for (int pass = 1; pass <= MAX_INTEL_NAV_PASSES; pass++) {
            ImageSearchResultData button = locateIntelShortcut();
            if (button == null || !button.isFound()) {
                broadcastWarn("Wilderness Intel shortcut absent, pass " + pass + "/"
                        + MAX_INTEL_NAV_PASSES);
                if (!waitForIntelTransition(350)) {
                    return false;
                }
                continue;
            }

            broadcastInfo("Wilderness Intel shortcut found and tapped, pass " + pass + "/"
                    + MAX_INTEL_NAV_PASSES);
            tapIntelShortcut(button);
            if (!waitForIntelTransition(800)) {
                return false;
            }
            if (isIntelScreenActive()) {
                broadcastInfo("Intel destination verified after Wilderness shortcut");
                return true;
            }
            broadcastWarn("Wilderness Intel shortcut did not open the Intel map, pass " + pass
                    + "/" + MAX_INTEL_NAV_PASSES);
            if (!waitForIntelTransition(400)) {
                return false;
            }
        }
        broadcastWarn("Failed to verify Intel destination after the bounded Wilderness attempts");
        return false;
    }

    boolean navigateToWildernessIntel(SidebarDestination destination) {
        SidebarRowLookup lookup = findSidebarDestinationRowWithStatus(destination);
        if (lookup.status() == SidebarRowLookup.Status.SIDEBAR_UNAVAILABLE) {
            broadcastWarn("Sidebar navigation failed before validating " + destination);
            return false;
        }
        if (!lookup.isFound()) {
            broadcastInfo("Sidebar destination unavailable after bounded scan: " + destination);
            if (!closeSidebar()) {
                broadcastWarn("Failed to close Daily sidebar after missing " + destination);
            }
            return false;
        }
        broadcastInfo("Sidebar row validated; closing Daily before opening " + destination);
        if (!closeSidebar()) {
            broadcastWarn("Failed to close Daily sidebar before opening " + destination);
            return false;
        }
        boolean reached = openIntelFromWilderness();
        if (!reached) {
            broadcastWarn("Sidebar navigation failed: Intel destination was not verified");
        }
        return reached;
    }

    ImageSearchResultData locateIntelShortcut() {
        return searcher.locatePattern(TemplatesEnum.GAME_HOME_INTEL, WORLD_INTEL_BUTTON_SEARCH);
    }

    void tapIntelShortcut(ImageSearchResultData button) {
        taps.tapInside(button);
    }

    boolean isIntelScreenActive() {
        long startedAt = monotonicMillis();
        do {
            if (isIntelTemplateVisible(TemplatesEnum.INTEL_SCREEN_1)
                    || isIntelTemplateVisible(TemplatesEnum.INTEL_SCREEN_2)) {
                return true;
            }
        } while (monotonicMillis() - startedAt < INTEL_SCREEN_WAIT_MS && waitForIntelTransition(300));
        return false;
    }

    boolean isIntelTemplateVisible(TemplatesEnum template) {
        ImageSearchResultData hit = searcher.locatePattern(template, SearchConfigConstants.DEFAULT_SINGLE);
        return hit != null && hit.isFound();
    }

    long monotonicMillis() {
        return System.nanoTime() / 1_000_000L;
    }

    boolean waitForIntelTransition(long milliseconds) {
        try {
            Thread.sleep(milliseconds);
            return true;
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            broadcastWarn("Intel navigation interrupted while waiting for screen confirmation");
            return false;
        }
    }

    public ImageSearchResultData findSidebarDestinationRow(SidebarDestination destination) {
        ensureCorrectScreenLocation(LaunchPoint.ANY);
        return sidebar.findRow(destination);
    }

    public SidebarRowLookup findSidebarDestinationRowWithStatus(SidebarDestination destination) {
        ensureCorrectScreenLocation(LaunchPoint.ANY);
        return sidebar.findRowWithStatus(destination);
    }

    public boolean closeSidebar() {
        return sidebar.close();
    }

    public boolean navigateToShop(ShopTab target) {
        ensureCorrectScreenLocation(LaunchPoint.HOME);
        broadcastInfo("Navigating to shop tab " + target.displayName());
        boolean reached = shops.navigateTo(target);
        if (!reached) {
            broadcastWarn("Shop navigation failed: " + target.displayName());
        }
        return reached;
    }

    public void navigateToLabyrinthRanking() {
        if (!navigateToLabyrinth()) {
            throw new IllegalStateException("Land of Heroes entry was not found in the Daily sidebar");
        }
        taps.tapInside(LABYRINTH_LEADERBOARD, 1, 2_500);
        for (int attempt = 1; attempt <= 3; attempt++) {
            taps.tapInside(LABYRINTH_CATEGORY, 1, 1_500);
            if (headerContains("THE LABYRINTH")) {
                return;
            }
        }
        throw new IllegalStateException("The Labyrinth ranking did not open");
    }

    public void navigateToPowerRanking() {
        ensureCorrectScreenLocation(LaunchPoint.HOME);
        taps.tapInside(CommonGameAreas.BOTTOM_MENU_ALLIANCE_BUTTON, 1, 2_000);
        ImageSearchResultData allianceAnchor = searcher.locatePattern(
                TemplatesEnum.ALLIANCE_WAR_BUTTON, SearchConfigConstants.SINGLE_WITH_RETRIES);
        if (!allianceAnchor.isFound()) {
            throw new IllegalStateException("Alliance menu did not open");
        }
        taps.tapInside(ALLIANCE_POWER_RANKINGS, 1, 2_500);
        if (!headerContains("ALLIANCE RANKING")) {
            throw new IllegalStateException("Power Ranking did not open");
        }
        interruptibleWait(5_000);
        for (int index = 0; index < ALLIANCE_POWER_RANKING_SCROLLS; index++) {
            emu.swipeScreen(device, RANKING_SCROLL_FROM, RANKING_SCROLL_TO,
                    ALLIANCE_POWER_RANKING_SCROLL_DURATION_MS);
            interruptibleWait(ALLIANCE_POWER_ROW_LOAD_MS);
        }
        interruptibleWait(5_000);
    }

    private boolean headerContains(String expected) {
        try {
            String header = emu.readText(device, new PointData(70, 0), new PointData(500, 80));
            return header != null && header.toUpperCase(java.util.Locale.ROOT).contains(expected);
        } catch (Exception exception) {
            log.warn("Could not verify screen header: " + exception.getMessage());
            return false;
        }
    }

    private static AreaData area(int x1, int y1, int x2, int y2) {
        return new AreaData(new PointData(x1, y1), new PointData(x2, y2));
    }

    // ── Deals destinations ────────────────────────────────────────────

    /** Opens and verifies one of the supported destinations inside Deals. */
    public boolean navigateToDeals(DealsTarget target) {
        return switch (target) {
            case BANK -> navigateToBankDealsTab();
            case JOURNEY_OF_LIGHT -> navigateToJourneyOfLight();
        };
    }

    private boolean navigateToBankDealsTab() {
        broadcastInfo("Navigating to Bank through Deals");
        for (int attempt = 1; attempt <= BANK_NAVIGATION_ATTEMPTS; attempt++) {
            if (attempt > 1) {
                broadcastInfo("Retrying Bank navigation after the destination was not verified");
                ensureCorrectScreenLocation(LaunchPoint.HOME);
            }
            if (!openDealsPanel(2000L)) {
                broadcastWarn("Bank navigation attempt " + attempt + "/" + BANK_NAVIGATION_ATTEMPTS
                        + " could not open Deals");
                continue;
            }
            emu.swipeScreen(device, DEALS_SWIPE_START, DEALS_SWIPE_END);
            interruptibleWait(400L);
            emu.swipeScreen(device, DEALS_SWIPE_START, DEALS_SWIPE_END);
            interruptibleWait(DEALS_CAROUSEL_SETTLE_MS);
            ImageSearchResultData bank = searcher.locatePattern(
                    TemplatesEnum.EVENTS_DEALS_BANK,
                    TemplateSearchHelper.SearchConfig.builder().withMaxAttempts(1).withThreshold(90)
                            .withDelay(300L).withCoordinates(DEALS_TAB_BAR_TOP_LEFT, DEALS_TAB_BAR_BOTTOM_RIGHT)
                            .build());
            if (!bank.isFound()) {
                broadcastWarn("Bank tab not found in Deals on attempt " + attempt + "/"
                        + BANK_NAVIGATION_ATTEMPTS);
                continue;
            }
            taps.tapInside(bank);
            interruptibleWait(BANK_INTERFACE_SETTLE_MS);
            String evidence = findBankInterfaceEvidence();
            if (evidence != null) {
                broadcastInfo("Reached Bank in Deals; verified by " + evidence);
                return true;
            }
            broadcastWarn("Bank candidate was tapped, but bank controls were not detected on attempt "
                    + attempt + "/" + BANK_NAVIGATION_ATTEMPTS);
        }
        broadcastWarn("Bank navigation failed after " + BANK_NAVIGATION_ATTEMPTS + " attempts");
        return false;
    }

    private String findBankInterfaceEvidence() {
        if (searcher.locatePattern(TemplatesEnum.EVENTS_DEALS_BANK_WITHDRAW,
                SearchConfigConstants.DEFAULT_SINGLE).isFound()) return "withdraw control";
        if (searcher.locatePattern(TemplatesEnum.EVENTS_DEALS_BANK_INDEPOSIT,
                SearchConfigConstants.DEFAULT_SINGLE).isFound()) return "active-deposit control";
        if (searcher.locatePattern(TemplatesEnum.EVENTS_DEALS_BANK_DEPOSIT,
                SearchConfigConstants.DEFAULT_SINGLE).isFound()) return "deposit control";
        return null;
    }

    private boolean navigateToJourneyOfLight() {
        broadcastInfo("Navigating to Journey of Light through Deals");
        if (!openDealsPanel(1500L)) {
            broadcastWarn("Journey of Light navigation could not open Deals");
            return false;
        }
        for (int attempt = 1; attempt <= 4; attempt++) {
            if (attempt > 1) {
                broadcastDebug("Retrying Journey of Light tab detection, attempt " + attempt + "/4");
                interruptibleWait(1000L);
            }
            taps.tapInside(new AreaData(new PointData(529, 27), new PointData(635, 63)), 5, 300);
            ImageSearchResultData selected = searcher.locatePattern(
                    TemplatesEnum.JOURNEY_OF_LIGHT_TAB, SearchConfigConstants.DEFAULT_SINGLE);
            ImageSearchResultData unselected = searcher.locatePattern(
                    TemplatesEnum.JOURNEY_OF_LIGHT_UNSELECTED_TAB, SearchConfigConstants.DEFAULT_SINGLE);
            if (!selected.isFound() && !unselected.isFound()) continue;
            taps.tapInside(selected.isFound() ? selected : unselected);
            interruptibleWait(500L);
            taps.tapInside(new AreaData(new PointData(50, 220), new PointData(350, 260)));
            interruptibleWait(500L);
            broadcastInfo("Reached Journey of Light and selected its main tab");
            return true;
        }
        broadcastWarn("Journey of Light tab was not detected after 4 attempts");
        return false;
    }

    private boolean openDealsPanel(long settleMs) {
        ImageSearchResultData deals = searcher.locatePattern(
                TemplatesEnum.HOME_DEALS_BUTTON, SearchConfigConstants.DEFAULT_SINGLE);
        if (!deals.isFound()) return false;
        taps.tapInside(deals);
        interruptibleWait(settleMs);
        return true;
    }

    // ── event menu ───────────────────────────────────────────────────

    public boolean navigateToEventMenu(EventMenu event) {
        return openEventMenu(event) == EventMenuOpenResult.REACHED;
    }

    public EventMenuOpenResult openEventMenu(EventMenu event) {
        broadcastInfo("Navigating to " + event.name());

        // open the events panel
        ImageSearchResultData evtBtn = searcher.locatePattern(
                TemplatesEnum.HOME_EVENTS_BUTTON, SearchConfigConstants.SINGLE_WITH_RETRIES);
        if (!evtBtn.isFound()) {
            broadcastWarn("Events panel missed");
            return EventMenuOpenResult.PANEL_CLOSED;
        }
        taps.tapInside(evtBtn);
        interruptibleWait(2000);

        // clear existing selection
        taps.tapInside(new AreaData(new PointData(529, 27), new PointData(635, 63)), 5, 300);
        interruptibleWait(300);

        TemplatesEnum tpl = switch (event) {
            case HERO_MISSION -> TemplatesEnum.HERO_MISSION_EVENT_TAB;
            case MERCENARY -> TemplatesEnum.MERCENARY_EVENT_TAB;
            case ALLIANCE_CHAMPIONSHIP -> TemplatesEnum.ALLIANCE_CHAMPIONSHIP_TAB;
            case ALLIANCE_MOBILIZATION -> TemplatesEnum.ALLIANCE_MOBILIZATION_TAB;
            case TUNDRA_TRUCK -> TemplatesEnum.TUNDRA_TRUCK_TAB;
        };

        // The horizontal event strip continues moving after the swipe gesture returns. Searching during
        // that animation can miss even a 97% match, so settle fully and inspect only the header strip.
        ImageSearchResultData tab = locateEventTab(tpl);
        if (!tab.isFound()) {
            for (int i = 0; i < EVENT_TAB_RESET_SWIPES && !tab.isFound(); i++) {
                emu.swipeScreen(device, EVENT_TAB_RESET_FROM, EVENT_TAB_RESET_TO);
                interruptibleWait(EVENT_TAB_SETTLE_MS);
                tab = locateEventTab(tpl);
            }

            for (int i = 0; i < EVENT_TAB_SCAN_SWIPES && !tab.isFound(); i++) {
                emu.swipeScreen(device, EVENT_TAB_SCAN_FROM, EVENT_TAB_SCAN_TO);
                interruptibleWait(EVENT_TAB_SETTLE_MS);
                tab = locateEventTab(tpl);
            }
        }

        // fallback for mobilization unselected variant
        if (!tab.isFound() && event == EventMenu.ALLIANCE_MOBILIZATION) {
            broadcastDebug("Trying unselected mobilization tab");
            tab = searcher.locatePattern(TemplatesEnum.ALLIANCE_MOBILIZATION_UNSELECTED_TAB,
                    SearchConfigConstants.DEFAULT_SINGLE);
        }

        if (!tab.isFound()) {
            broadcastWarn("Tab not found: " + event);
            return EventMenuOpenResult.TAB_ABSENT;
        }

        taps.tapInside(tab);
        interruptibleWait(1000);
        broadcastInfo("Reached " + event.name());
        return EventMenuOpenResult.REACHED;
    }

    private ImageSearchResultData locateEventTab(TemplatesEnum template) {
        return searcher.locatePattern(template,
                TemplateSearchHelper.SearchConfig.builder()
                        .withMaxAttempts(1)
                        .withThreshold(90)
                        .withCoordinates(EVENT_TAB_SEARCH_TOP_LEFT, EVENT_TAB_SEARCH_BOTTOM_RIGHT)
                        .build());
    }

    public void clearEventTabSelection() {
        taps.tapInside(new AreaData(new PointData(529, 27), new PointData(635, 63)), 5, 300);
        interruptibleWait(300);
    }

    // ── screen location ──────────────────────────────────────────────

    public void ensureCorrectScreenLocation(LaunchPoint target) {
        ensureCorrectScreenLocation(target, () -> {});
    }

    /** Allows task-owned recovery to yield before every navigation action. */
    public LaunchPoint ensureCorrectScreenLocation(LaunchPoint target, Runnable checkpoint) {
        broadcastDebug("Locating screen - need " + target);
        int budget = 10;
        int pass = 1;
        while (pass <= budget) {
            checkpoint.run();
            // detect reconnect
            if (searcher.locatePattern(TemplatesEnum.GAME_HOME_RECONNECT,
                    SearchConfigConstants.DEFAULT_SINGLE).isFound()) {
                throw new ProfileInReconnectStateException(accountName + " in reconnect state");
            }

            boolean atHome = searcher.locatePattern(TemplatesEnum.GAME_HOME_FURNACE,
                    SearchConfigConstants.DEFAULT_SINGLE).isFound();
            boolean atWorld = !atHome && searcher.locatePattern(TemplatesEnum.GAME_HOME_WORLD,
                    SearchConfigConstants.DEFAULT_SINGLE).isFound();

            checkpoint.run();
            // check if already at desired location
            if (target == LaunchPoint.ANY && (atHome || atWorld)) return atHome ? LaunchPoint.HOME : LaunchPoint.WORLD;
            if (target == LaunchPoint.HOME && atHome) return LaunchPoint.HOME;
            if (target == LaunchPoint.WORLD && atWorld) return LaunchPoint.WORLD;

            // try to navigate to desired location
            if (target == LaunchPoint.HOME && atWorld) {
                ImageSearchResultData w = searcher.locatePattern(TemplatesEnum.GAME_HOME_WORLD,
                        SearchConfigConstants.DEFAULT_SINGLE);
                if (w.isFound() && isStableScreenAnchorFlow(TemplatesEnum.GAME_HOME_WORLD)) {
                    checkpoint.run();
                    taps.tapInside(w);
                    interruptibleWait(2000);
                    if (searcher.locatePattern(TemplatesEnum.GAME_HOME_FURNACE,
                            SCENE_ARRIVAL_SEARCH).isFound()) return target;
                }
            } else if (target == LaunchPoint.WORLD && atHome) {
                ImageSearchResultData h = searcher.locatePattern(TemplatesEnum.GAME_HOME_FURNACE,
                        SearchConfigConstants.DEFAULT_SINGLE);
                if (h.isFound() && isStableScreenAnchorFlow(TemplatesEnum.GAME_HOME_FURNACE)) {
                    checkpoint.run();
                    taps.tapInside(h);
                    interruptibleWait(2000);
                    if (searcher.locatePattern(TemplatesEnum.GAME_HOME_WORLD,
                            SCENE_ARRIVAL_SEARCH).isFound()) return target;
                }
            }

            // unknown screen - go back
            if (!atHome && !atWorld) {
                broadcastDebug("Unknown screen - back (" + pass + "/" + budget + ")");
                checkpoint.run();
                pressBack();
                interruptibleWait(300);
            }
            pass++;
        }
        throw new HomeNotFoundException("Home not found after " + budget + " attempts");
    }

    // Require one immediate re-check before tapping a home/world anchor to reduce transient mis-taps.
    private boolean isStableScreenAnchorFlow(TemplatesEnum anchorTemplate) {
        interruptibleWait(120);
        return searcher.locatePattern(anchorTemplate, SearchConfigConstants.DEFAULT_SINGLE).isFound();
    }

    // ── logging shortcuts ────────────────────────────────────────────

    private void broadcastInfo(String msg) {
        log.info(accountName + " - " + msg);
        logs.emit(TpMessageSeverityEnum.INFO, "NavigationHelper", accountName, msg);
    }

    private void broadcastWarn(String msg) {
        log.warn(accountName + " - " + msg);
        logs.emit(TpMessageSeverityEnum.WARNING, "NavigationHelper", accountName, msg);
    }

    private void broadcastDebug(String msg) {
        log.debug(accountName + " - " + msg);
        logs.emit(TpMessageSeverityEnum.DEBUG, "NavigationHelper", accountName, msg);
    }

    void pressBack() {
        emu.pressBack(device);
    }

    void interruptibleWait(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }

    private enum ScreenState { HOME, WORLD, RECONNECT, UNKNOWN }
    public enum AllianceMenu { WAR, CHESTS, TERRITORY, SHOP, TECH, HELP, TRIUMPH }
    public enum EventMenu { HERO_MISSION, MERCENARY, ALLIANCE_CHAMPIONSHIP, ALLIANCE_MOBILIZATION, TUNDRA_TRUCK }
    public enum DealsTarget { BANK, JOURNEY_OF_LIGHT }
    public enum BuildingDestination {
        BAKERY("Bakery", CommonGameAreas.SURVIVOR_STATUS_BAKERY_ENTRY,
                CommonGameAreas.SURVIVOR_STATUS_BAKERY_GO,
                CommonGameAreas.SURVIVOR_STATUS_BAKERY_UNFOCUS),
        FARM("Farm", CommonGameAreas.SURVIVOR_STATUS_FARM_ENTRY,
                CommonGameAreas.SURVIVOR_STATUS_FARM_GO,
                CommonGameAreas.SURVIVOR_STATUS_FARM_UNFOCUS);

        private final String displayName;
        private final AreaData entryArea;
        private final AreaData goArea;
        private final AreaData unfocusArea;

        BuildingDestination(String displayName, AreaData entryArea, AreaData goArea,
                            AreaData unfocusArea) {
            this.displayName = displayName;
            this.entryArea = entryArea;
            this.goArea = goArea;
            this.unfocusArea = unfocusArea;
        }

        public String displayName() {
            return displayName;
        }

        AreaData entryArea() {
            return entryArea;
        }

        AreaData goArea() {
            return goArea;
        }

        AreaData unfocusArea() {
            return unfocusArea;
        }
    }

    public enum EventMenuOpenResult { REACHED, PANEL_CLOSED, TAB_ABSENT }
}
