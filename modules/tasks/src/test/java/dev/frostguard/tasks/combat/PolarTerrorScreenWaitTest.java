package dev.frostguard.tasks.combat;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import dev.frostguard.api.configs.ConfigurationKeyEnum;
import dev.frostguard.api.configs.PolarTerrorExpertBonusState;
import dev.frostguard.api.configs.PolarTerrorMode;
import dev.frostguard.api.configs.TemplatesEnum;
import dev.frostguard.api.configs.TpDailyTaskEnum;
import dev.frostguard.api.domain.AccountDescriptor;
import dev.frostguard.api.domain.AreaData;
import dev.frostguard.api.domain.MarchActivityType;
import dev.frostguard.api.domain.MarchCountdownKind;
import dev.frostguard.api.domain.MarchMovementPhase;
import dev.frostguard.api.domain.MarchSlotAvailability;
import dev.frostguard.api.domain.MarchSlotState;
import dev.frostguard.api.domain.MarchSlotStatus;
import dev.frostguard.api.domain.PointData;
import dev.frostguard.api.domain.RawImageData;
import dev.frostguard.api.runtime.WorkspacePaths;
import dev.frostguard.engine.emulator.EmulatorController;
import dev.frostguard.engine.emulator.EmulatorInstance;
import dev.frostguard.engine.helper.DeploymentHelper;
import dev.frostguard.engine.helper.EventHelper;
import dev.frostguard.engine.helper.MarchHelper;
import dev.frostguard.engine.helper.NavigationHelper;
import dev.frostguard.engine.helper.SimulatedClockTemplateSearch;
import dev.frostguard.engine.helper.StaminaHelper;
import dev.frostguard.engine.helper.StaminaTopUpResult;
import dev.frostguard.engine.input.TapInteractionService;
import dev.frostguard.engine.nav.CommonGameAreas;
import dev.frostguard.engine.schedule.DelayedTask;
import dev.frostguard.engine.schedule.LaunchPoint;
import dev.frostguard.engine.service.ConfigService;
import dev.frostguard.engine.service.StaminaService;
import dev.frostguard.vision.match.OpenCvPatternLocator;
import dev.frostguard.vision.ocr.ResilientOcrExecutor;

/**
 * Runs the production hunt with real template matching against a simulated game. Every tap starts a
 * transition with its own drawing time; a capture costs 12 ms (fast backend) or 280 ms (ADB).
 */
@Timeout(120)
class PolarTerrorScreenWaitTest {

    private static final int WIDTH = 720;
    private static final int HEIGHT = 1280;
    private static final int STAMINA = 200;
    private static final int RALLY_COST = 20;
    /** The 75 s a rally needs to fill up, twice the 60 s travel time and the 5 s margin. */
    private static final Duration FIRST_LOOK = Duration.ofSeconds(200);
    /** The full 3 min set time, twice the travel time and the 5 s margin. */
    private static final Duration LATEST_RETURN = Duration.ofSeconds(305);
    /** The only troop falls, so the way back is not expected. */
    private static final Duration ONE_TROOP_FIRST_LOOK = Duration.ofSeconds(140);
    private static final Duration FAILURE_RETRY = Duration.ofMinutes(5);
    private static final long NEVER = Long.MAX_VALUE / 4;
    private static final AtomicLong PROFILE_IDS = new AtomicLong(910_000);
    private static final Map<TemplatesEnum, BufferedImage> TEMPLATES = new EnumMap<>(TemplatesEnum.class);

    private enum Screen {
        MOVING, WORLD, SEARCH_PANEL, POLAR_TAB, TARGET, REWARDS, QUEUE_FULL, HOLD, FORMATION, NO_TROOPS,
        STAMINA_DIALOG, SAME_TARGET
    }

    @BeforeAll
    static void prepare() throws Exception {
        Files.createDirectories(WorkspacePaths.current().root());
        OpenCvPatternLocator.loadNativeLibrary();
    }

    @ParameterizedTest
    @CsvSource({"12, 10000", "280, 14000"})
    void rallyIsLaunchedAndScheduledForTheMarchReturn(long captureMillis, long limitMillis) throws Exception {
        Game game = new Game(captureMillis);

        game.run();

        game.assertRallyRecordedOnce();
        assertTrue(game.now < limitMillis, "one rally took " + game.now + " ms on the simulated clock");
    }

    @ParameterizedTest
    @CsvSource({
            "12, POLAR_TAB", "12, TARGET", "12, HOLD", "12, FORMATION", "12, WORLD",
            "280, POLAR_TAB", "280, TARGET", "280, HOLD", "280, FORMATION", "280, WORLD"})
    void lateScreenIsWaitedForWithoutInputDuringTheTransition(long captureMillis, Screen late) throws Exception {
        Game game = new Game(captureMillis);
        game.drawMillis.put(late, 4_000L);

        game.run();

        game.assertRallyRecordedOnce();
        assertEquals(List.of(), game.inputsDuringTransition);
    }

    @ParameterizedTest
    @CsvSource({
            "12, POLAR_TAB", "12, TARGET", "12, HOLD", "12, FORMATION", "12, WORLD",
            "280, POLAR_TAB", "280, TARGET", "280, HOLD", "280, FORMATION", "280, WORLD"})
    void missingScreenEndsWithoutInputAndRetriesInFiveMinutes(long captureMillis, Screen missing) throws Exception {
        Game game = new Game(captureMillis);
        game.drawMillis.put(missing, NEVER);

        game.run();

        game.assertNothingRecorded(FAILURE_RETRY);
        assertEquals(List.of(), game.inputsDuringTransition);
        assertTrue(game.now < 30_000, "gave up after " + game.now + " ms");
    }

    @Test
    void searchPanelThatNeverOpensGetsNoBackPress() throws Exception {
        Game game = new Game(12);
        game.drawMillis.put(Screen.SEARCH_PANEL, NEVER);

        game.run();

        game.assertNothingRecorded(FAILURE_RETRY);
        assertEquals(0, game.backs);
    }

    @ParameterizedTest
    @ValueSource(longs = {12, 280})
    void deployThatStaysVisibleIsNotPressedAgainOrCounted(long captureMillis) throws Exception {
        Game game = new Game(captureMillis);
        game.afterDeploy = Screen.FORMATION;

        game.run();

        game.assertNothingRecorded(FAILURE_RETRY);
        assertEquals(1, game.deployTaps);
        assertEquals(0, game.backs);
    }

    @Test
    void unconfirmedDeployKeepsAPictureOfTheScreen() throws Exception {
        Path pictures = WorkspacePaths.current().root().resolve("logs/snapshot/polarterror");
        Set<Path> before = savedPictures(pictures);
        Game game = new Game(12);
        game.afterDeploy = Screen.FORMATION;

        ConfigService.obtain().writeGlobalSetting(ConfigurationKeyEnum.MISSING_TEMPLATE_SNAPSHOT_ENABLED_BOOL, "true");
        try {
            game.run();
        } finally {
            ConfigService.obtain().writeGlobalSetting(
                    ConfigurationKeyEnum.MISSING_TEMPLATE_SNAPSHOT_ENABLED_BOOL, "false");
        }

        Set<Path> saved = savedPictures(pictures);
        saved.removeAll(before);
        assertEquals(1, saved.size());
        Path picture = saved.iterator().next();
        assertTrue(picture.getFileName().toString().endsWith("hunt-deploy-not-confirmed.png"), picture.toString());
        assertEquals(WIDTH, ImageIO.read(picture.toFile()).getWidth());
    }

    private static Set<Path> savedPictures(Path directory) throws Exception {
        if (Files.notExists(directory)) {
            return new HashSet<>();
        }
        try (var files = Files.list(directory)) {
            return files.collect(Collectors.toCollection(HashSet::new));
        }
    }

    @ParameterizedTest
    @ValueSource(longs = {12, 280})
    void lateQueueFullPopupIsClosedOnceAndRetriedInFiveMinutes(long captureMillis) throws Exception {
        Game game = new Game(captureMillis);
        game.afterRally = Screen.QUEUE_FULL;
        game.drawMillis.put(Screen.QUEUE_FULL, 2_500L);

        game.run();

        game.assertNothingRecorded(FAILURE_RETRY);
        assertEquals(1, game.queuePopupCloses);
        assertEquals(List.of(), game.inputsDuringTransition);
    }

    @ParameterizedTest
    @ValueSource(longs = {12, 280})
    void contestedTargetIsLeftWithTwoBacksPerAttemptAndRetriedInOneMinute(long captureMillis) throws Exception {
        Game game = new Game(captureMillis);
        game.afterDeploy = Screen.SAME_TARGET;
        game.drawMillis.put(Screen.SAME_TARGET, 2_500L);

        game.run();

        game.assertNothingRecorded(Duration.ofMinutes(1));
        assertEquals(4, game.deployTaps);
        assertEquals(8, game.backs);
        assertEquals(List.of(), game.inputsDuringTransition);
    }

    @Test
    void contestedTargetWhoseDialogDoesNotCloseGetsNoSecondBack() throws Exception {
        Game game = new Game(12);
        game.afterDeploy = Screen.SAME_TARGET;
        game.formationAfterBackMillis = NEVER;

        game.run();

        game.assertNothingRecorded(Duration.ofMinutes(1));
        assertEquals(4, game.backs, "one Back for each of the four contested attempts");
        assertEquals(List.of(), game.inputsDuringTransition);
    }

    @Test
    void missingTroopsAreReportedWithoutPressingDeploy() throws Exception {
        Game game = new Game(12);
        game.formation = Screen.NO_TROOPS;

        game.run();

        game.assertNothingRecorded(FAILURE_RETRY);
        assertEquals(0, game.deployTaps);
    }

    @ParameterizedTest
    @ValueSource(longs = {12, 280})
    void lateStaminaDialogIsRefilledOnlyOnceItIsOpen(long captureMillis) throws Exception {
        Game game = new Game(captureMillis);
        game.costIsRed = true;
        game.drawMillis.put(Screen.STAMINA_DIALOG, 2_500L);

        game.run();

        assertEquals(List.of(Screen.STAMINA_DIALOG), game.refillsSeenOn);
        game.assertRallyRecordedOnce();
    }

    @Test
    void staminaDialogThatNeverOpensIsNotRefilled() throws Exception {
        Game game = new Game(12);
        game.costIsRed = true;
        game.drawMillis.put(Screen.STAMINA_DIALOG, NEVER);

        game.run();

        game.assertNothingRecorded(FAILURE_RETRY);
        assertEquals(List.of(), game.refillsSeenOn);
        assertEquals(List.of(), game.inputsDuringTransition);
    }

    @Test
    void protectionThatStartsBeforeRallyLeavesRallyUntouched() throws Exception {
        Game game = new Game(12);
        game.protectedFromCheck = 1;

        game.run();

        assertEquals(0, game.rallyTaps);
        game.assertNothingRecorded(Duration.ofMinutes(Game.PROTECTION_MINUTES));
    }

    @Test
    void protectionThatStartsBeforeDeployLeavesDeployUntouched() throws Exception {
        Game game = new Game(12);
        game.protectedFromCheck = 2;

        game.run();

        assertEquals(1, game.rallyTaps);
        assertEquals(0, game.deployTaps);
        game.assertNothingRecorded(Duration.ofMinutes(Game.PROTECTION_MINUTES));
    }

    @ParameterizedTest
    @ValueSource(longs = {12, 280})
    void lateRewardDetailsAreReadBeforeTheRally(long captureMillis) throws Exception {
        Game game = new Game(captureMillis);
        game.limitToSpecialRewards("Special Rewards (4 left)");
        game.drawMillis.put(Screen.REWARDS, 3_500L);

        game.run();

        game.assertRallyRecordedOnce();
        assertEquals(1, game.rewardDetailsOpened);
    }

    @ParameterizedTest
    @ValueSource(longs = {12, 280})
    void emptySearchIsRepeatedOnceFromTheOpenPolarPanel(long captureMillis) throws Exception {
        Game game = new Game(captureMillis);
        game.emptySearches = 1;

        game.run();

        game.assertRallyRecordedOnce();
        assertEquals(2, game.searchTaps);
    }

    @Test
    void staminaShownOnTheMapCorrectsTheTrackedValue() throws Exception {
        Game game = new Game(12);
        game.hudStamina = Integer.toString(STAMINA - 3);

        game.run();

        assertEquals(STAMINA - 3 - RALLY_COST, game.stamina());
    }

    @Test
    void rememberedPolarTabIsNotTappedAgain() throws Exception {
        Game game = new Game(12);
        game.panelOpensOn = Screen.POLAR_TAB;

        game.run();

        game.assertRallyRecordedOnce();
        assertEquals(0, game.polarTabTaps);
    }

    @Test
    void secondEmptySearchEndsTheAttempt() throws Exception {
        Game game = new Game(12);
        game.emptySearches = 2;

        game.run();

        game.assertNothingRecorded(FAILURE_RETRY);
        assertEquals(2, game.searchTaps);
        assertEquals(0, game.rallyTaps);
    }

    @Test
    void rewardCountIsCarriedToTheNextVisit() throws Exception {
        Game game = new Game(12);
        game.limitToSpecialRewards("Special Rewards (4 left)");
        game.run();
        game.passTheFirstLook();

        game.run();

        assertEquals(2, game.deployTaps);
        assertEquals(1, game.rewardDetailsOpened);
    }

    @Test
    void carriedCountIsCheckedInTheGameBeforeTheDayEnds() throws Exception {
        Game game = new Game(12);
        game.limitToSpecialRewards("Special Rewards (2 left)");
        game.run();
        game.passTheFirstLook();
        game.run();
        game.assertScheduledAfter(LATEST_RETURN);

        game.passTheFirstLook();
        game.limitToSpecialRewards("Special Rewards (1 left)");
        game.run();

        assertEquals(2, game.rewardDetailsOpened);
        assertEquals(3, game.deployTaps, "a lost rally leaves its special reward to be won");
    }

    @Test
    void unreadableRewardDetailsAreNotTakenForExhaustedRewards() throws Exception {
        Game game = new Game(12);
        game.limitToSpecialRewards("");

        game.run();

        game.assertNothingRecorded(FAILURE_RETRY);
        assertEquals(0, game.rallyTaps);
    }

    @ParameterizedTest
    @ValueSource(longs = {12, 280})
    void oneTroopRallyKeepsTheLineupAndExpectsNoWayBack(long captureMillis) throws Exception {
        Game game = new Game(captureMillis);
        game.profile.setConfig(ConfigurationKeyEnum.POLAR_TERROR_ONE_TROOP_BOOL, true);

        game.run();

        game.assertRallyRecordedOnce(ONE_TROOP_FIRST_LOOK);
        assertEquals(1, game.troopsAtDeploy);
    }

    @Test
    void lineupThatIsNotReducedToOneTroopIsNotDeployed() throws Exception {
        Game game = new Game(12);
        game.profile.setConfig(ConfigurationKeyEnum.POLAR_TERROR_ONE_TROOP_BOOL, true);
        game.withdrawWorks = false;

        game.run();

        game.assertNothingRecorded(FAILURE_RETRY);
        assertEquals(0, game.deployTaps);
    }

    @Test
    void flagWhoseHeroesAreOutIsNotDeployed() throws Exception {
        Game game = new Game(12);
        game.profile.setConfig(ConfigurationKeyEnum.POLAR_TERROR_MARCH_1_FLAG_STRING, "7");
        game.flagHeroesOut = true;

        game.run();

        game.assertNothingRecorded(FAILURE_RETRY);
        assertEquals(0, game.deployTaps);
    }

    @Test
    void otherSlotsAreUsedWhileTheHeroesOfAFlagAreOut() throws Exception {
        Game game = new Game(12);
        game.profile.setConfig(ConfigurationKeyEnum.POLAR_TERROR_MARCHES_INT, 4);
        game.profile.setConfig(ConfigurationKeyEnum.POLAR_TERROR_MARCH_1_FLAG_STRING, "7");
        game.profile.setConfig(ConfigurationKeyEnum.POLAR_TERROR_MARCH_2_FLAG_STRING, "7");
        game.flagHeroesOut = true;
        game.queue = java.util.stream.IntStream.rangeClosed(1, 5)
                .mapToObj(row -> MarchSlotState.of(row, MarchSlotStatus.IDLE)).toList();

        game.run();

        assertEquals(2, game.deployTaps);
        assertEquals(2, game.trackedMarches());
        assertEquals(3, game.rallyTaps, "the flag that is out is tried once per visit");
        assertEquals(List.of(), game.hudReadsOffTheMap, "stamina is read on the map only");
        assertEquals(STAMINA - 2 * RALLY_COST, game.stamina());
        game.assertScheduledAfter(FIRST_LOOK);
    }

    /** After a restart the rally is no longer tracked, but its row still shows when it leaves. */
    @Test
    void flagOutAfterARestartWaitsForTheRallySeenInTheQueue() throws Exception {
        Game game = new Game(12);
        game.profile.setConfig(ConfigurationKeyEnum.POLAR_TERROR_MARCH_1_FLAG_STRING, "7");
        game.flagHeroesOut = true;
        game.queue = List.of(new MarchSlotState(1, MarchSlotStatus.BUSY_UNKNOWN, MarchSlotAvailability.OCCUPIED,
                MarchActivityType.RALLY, MarchMovementPhase.PREPARING, null, Duration.ofSeconds(139),
                MarchCountdownKind.RALLY_START, null), MarchSlotState.of(2, MarchSlotStatus.IDLE));

        game.run();

        game.assertNothingRecorded(Duration.ofSeconds(139).plusMinutes(1));
        assertEquals(0, game.deployTaps);
    }

    @Test
    void rallyThatCameHomeEarlyMakesRoomForTheNextOne() throws Exception {
        Game game = new Game(12);
        game.run();
        game.queue = List.of(MarchSlotState.of(1, MarchSlotStatus.IDLE));
        game.passTheFirstLook();

        game.run();

        assertEquals(2, game.deployTaps);
        assertEquals(1, game.trackedMarches());
        game.assertScheduledAfter(FIRST_LOOK);
    }

    @Test
    void rallyStillOnItsWayIsLeftAloneUntilItCanBeHome() throws Exception {
        Game game = new Game(12);
        game.run();
        game.queue = List.of(new MarchSlotState(1, MarchSlotStatus.RETURNING, MarchSlotAvailability.OCCUPIED,
                MarchActivityType.UNKNOWN, MarchMovementPhase.RETURNING, null, Duration.ofSeconds(50),
                MarchCountdownKind.RETURN, null), MarchSlotState.of(2, MarchSlotStatus.IDLE));
        game.passTheFirstLook();

        game.run();

        assertEquals(1, game.deployTaps);
        assertEquals(1, game.trackedMarches());
        game.assertScheduledAfter(Duration.ofSeconds(55));
    }

    @Test
    void secondRallyOfAVisitReusesTheQueueReadingAndTheLevel() throws Exception {
        Game game = new Game(12);
        game.profile.setConfig(ConfigurationKeyEnum.POLAR_TERROR_MARCHES_INT, 2);
        game.queue = List.of(MarchSlotState.of(1, MarchSlotStatus.IDLE), MarchSlotState.of(2, MarchSlotStatus.IDLE));

        game.run();

        assertEquals(2, game.deployTaps);
        assertEquals(2, game.trackedMarches());
        assertEquals(1, game.queueReads);
        assertEquals(1, game.levelReads);
        assertEquals(STAMINA - 2 * RALLY_COST, game.stamina());
    }

    private static final class Game {
        private static final int PROTECTION_MINUTES = 35;

        private final Map<Screen, Long> drawMillis = new EnumMap<>(Screen.class);
        private final Map<Screen, RawImageData> frames = new EnumMap<>(Screen.class);
        private final List<String> inputsDuringTransition = new ArrayList<>();
        private final List<Screen> refillsSeenOn = new ArrayList<>();
        private final List<Screen> hudReadsOffTheMap = new ArrayList<>();
        private final AccountDescriptor profile;
        private final HuntUnderTest routine;
        private final long captureMillis;

        private Screen screen = Screen.WORLD;
        private Screen afterRally = Screen.HOLD;
        private Screen afterDeploy = Screen.WORLD;
        private Screen formation = Screen.FORMATION;
        private String rewardsHeader = "";
        private long formationAfterBackMillis = 900;
        private long readyAt;
        private long now;
        private boolean costIsRed;
        private boolean withdrawWorks = true;
        private boolean flagHeroesOut;
        private int troops = 1_000;
        private int troopsAtDeploy;
        private int queueReads;
        private int searchTaps;
        private int emptySearches;
        private int polarTabTaps;
        private String hudStamina = "";
        private Screen panelOpensOn = Screen.SEARCH_PANEL;
        private int levelReads;
        private List<MarchSlotState> queue = List.of(MarchSlotState.of(1, MarchSlotStatus.IDLE));
        private int protectedFromCheck = Integer.MAX_VALUE;
        private int protectionChecks;
        private int backs;
        private int rallyTaps;
        private int deployTaps;
        private int queuePopupCloses;
        private int rewardDetailsOpened;
        private LocalDateTime startedAt;
        private LocalDateTime endedAt;

        private Game(long captureMillis) throws Exception {
            this.captureMillis = captureMillis;
            long id = PROFILE_IDS.incrementAndGet();
            profile = new AccountDescriptor(id, "Synthetic hunt profile", "9", true, 0L, 0L);
            profile.setConfig(ConfigurationKeyEnum.POLAR_TERROR_LEVEL_INT, 3);
            profile.setConfig(ConfigurationKeyEnum.POLAR_TERROR_MODE_STRING, PolarTerrorMode.UNLIMITED.getDisplayName());
            profile.setConfig(ConfigurationKeyEnum.POLAR_TERROR_USE_STAMINA_ITEMS_BOOL, true);
            profile.setConfig(ConfigurationKeyEnum.POLAR_TERROR_EXPERT_BONUS_LAYOUT_STRING,
                    PolarTerrorExpertBonusState.MISSING.getDisplayName());
            StaminaService.getServices().setStamina(id, STAMINA);
            routine = new HuntUnderTest(this);
            routine.connect();
        }

        private void limitToSpecialRewards(String header) {
            profile.setConfig(ConfigurationKeyEnum.POLAR_TERROR_MODE_STRING,
                    PolarTerrorMode.SPECIAL_REWARDS.getDisplayName());
            rewardsHeader = header;
        }

        private void run() {
            startedAt = LocalDateTime.now();
            routine.execute();
            endedAt = LocalDateTime.now();
        }

        private void assertRallyRecordedOnce() throws Exception {
            assertRallyRecordedOnce(FIRST_LOOK);
        }

        private void assertRallyRecordedOnce(Duration firstLook) throws Exception {
            assertAll(
                    () -> assertScheduledAfter(firstLook),
                    () -> assertEquals(1, deployTaps, "Deploy taps"),
                    () -> assertEquals(1, trackedMarches(), "tracked marches"),
                    () -> assertEquals(STAMINA - RALLY_COST, stamina(), "stamina"));
        }

        private void assertNothingRecorded(Duration retry) throws Exception {
            assertAll(
                    () -> assertScheduledAfter(retry),
                    () -> assertEquals(0, trackedMarches(), "tracked marches"),
                    () -> assertEquals(STAMINA, stamina(), "stamina"));
        }

        private void assertScheduledAfter(Duration wait) {
            LocalDateTime scheduled = routine.getScheduled();
            assertTrue(!scheduled.isBefore(startedAt.plus(wait)) && !scheduled.isAfter(endedAt.plus(wait)),
                    "scheduled " + Duration.between(startedAt, scheduled) + " after the start, expected " + wait);
        }

        private int stamina() {
            return StaminaService.getServices().getCurrentStamina(profile.getId());
        }

        /** Moves the tracked launch back in time, as if the scheduler had waited for the first look. */
        @SuppressWarnings("unchecked")
        private void passTheFirstLook() throws Exception {
            Field field = PolarTerrorHuntingRoutine.class.getDeclaredField("activeRallies");
            field.setAccessible(true);
            ((Map<Long, List<PolarRally>>) field.get(null)).computeIfPresent(profile.getId(), (id, rallies) ->
                    rallies.stream().map(rally -> PolarRally.launched(rally.marchNumber(),
                            rally.launchedAt().minus(FIRST_LOOK), rally.setTime(), rally.travel(),
                            rally.isOneTroop())).toList());
        }

        private int trackedMarches() throws Exception {
            Field field = PolarTerrorHuntingRoutine.class.getDeclaredField("activeRallies");
            field.setAccessible(true);
            Object marches = ((Map<?, ?>) field.get(null)).get(profile.getId());
            return marches == null ? 0 : ((List<?>) marches).size();
        }

        private void open(Screen next) {
            open(next, drawMillis.getOrDefault(next, 900L));
        }

        private void open(Screen next, long millis) {
            screen = next;
            readyAt = now + millis;
        }

        private Screen visible() {
            return now >= readyAt ? screen : Screen.MOVING;
        }

        private RawImageData capture() {
            Screen shown = visible();
            now += captureMillis;
            return frames.computeIfAbsent(shown, this::draw);
        }

        private void tap(PointData point) {
            Screen shown = visible();
            if (shown == Screen.MOVING) {
                inputsDuringTransition.add("tap " + point + " before " + screen);
                return;
            }
            if (shown == Screen.WORLD && inside(new AreaData(new PointData(20, 845), new PointData(72, 903)), point)) {
                open(panelOpensOn);
            } else if (shown == Screen.POLAR_TAB && on(TemplatesEnum.POLAR_TERROR_SEARCH_ICON, point)) {
                polarTabTaps++;
            } else if (shown == Screen.SEARCH_PANEL && on(TemplatesEnum.POLAR_TERROR_SEARCH_ICON, point)) {
                open(Screen.POLAR_TAB);
            } else if ((shown == Screen.POLAR_TAB || shown == Screen.TARGET)
                    && inside(CommonGameAreas.POLAR_SEARCH_BUTTON, point)) {
                searchTaps++;
                open(searchTaps > emptySearches ? Screen.TARGET : Screen.POLAR_TAB);
            } else if (shown == Screen.TARGET && on(TemplatesEnum.POLAR_TERROR_TAB_MAGNIFYING_GLASS_ICON, point)) {
                rewardDetailsOpened++;
                open(Screen.REWARDS);
            } else if (shown == Screen.REWARDS && point.getX() > 640 && point.getY() < 220) {
                open(Screen.POLAR_TAB, 300);
            } else if (shown == Screen.TARGET && on(TemplatesEnum.RALLY_BUTTON, point)) {
                rallyTaps++;
                open(afterRally);
            } else if (shown == Screen.QUEUE_FULL && point.getX() > 600 && point.getY() < 380) {
                queuePopupCloses++;
                open(Screen.WORLD);
            } else if (shown == Screen.HOLD && on(TemplatesEnum.RALLY_HOLD_BUTTON, point)) {
                open(formation, drawMillis.getOrDefault(Screen.FORMATION, 900L));
                troops = 1_000;
            } else if (shown == Screen.FORMATION && inside(CommonGameAreas.RALLY_WITHDRAW_ALL_BUTTON, point)) {
                troops = withdrawWorks ? 0 : troops;
                frames.remove(Screen.FORMATION);
            } else if (shown == Screen.FORMATION && inside(CommonGameAreas.RALLY_FIRST_TROOP_PLUS, point)) {
                troops++;
                frames.remove(Screen.FORMATION);
            } else if (shown == Screen.FORMATION && on(TemplatesEnum.DEPLOY_BUTTON, point)) {
                troopsAtDeploy = troops;
                if (costIsRed) {
                    open(Screen.STAMINA_DIALOG);
                } else {
                    deployTaps++;
                    if (afterDeploy != Screen.FORMATION) {
                        open(afterDeploy);
                    }
                }
            }
        }

        private void back() {
            backs++;
            Screen shown = visible();
            if (shown == Screen.MOVING) {
                inputsDuringTransition.add("Back before " + screen);
            } else if (shown == Screen.SAME_TARGET) {
                open(Screen.FORMATION, formationAfterBackMillis);
            } else {
                open(Screen.WORLD, 900);
            }
        }

        private void normalizeToWorld() {
            if (visible() != Screen.WORLD) {
                now += 1_000;
                screen = Screen.WORLD;
                readyAt = now;
            }
        }

        private String readText(PointData topLeft) {
            Screen shown = visible();
            now += captureMillis;
            if (topLeft.equals(CommonGameAreas.HUD_STAMINA_NUMBER.topLeft())) {
                if (shown != Screen.WORLD) {
                    hudReadsOffTheMap.add(shown);
                    return "";
                }
                return hudStamina;
            }
            if (shown == Screen.POLAR_TAB && topLeft.equals(CommonGameAreas.POLAR_LEVEL_DISPLAY.topLeft())) {
                levelReads++;
                return "3";
            }
            if (shown == Screen.FORMATION && topLeft.equals(CommonGameAreas.SPENT_STAMINA_OCR_AREA.topLeft())) {
                return Integer.toString(RALLY_COST);
            }
            if (shown == Screen.FORMATION && topLeft.equals(CommonGameAreas.TRAVEL_TIME_OCR_AREA.topLeft())) {
                return "00:01:00";
            }
            if (shown == Screen.REWARDS
                    && topLeft.equals(CommonGameAreas.POLAR_SPECIAL_REWARDS_WITHOUT_EXPERT_HEADER.topLeft())) {
                return rewardsHeader;
            }
            return "";
        }

        private RawImageData draw(Screen shown) {
            BufferedImage image = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_RGB);
            Graphics2D canvas = image.createGraphics();
            for (TemplatesEnum control : controlsOf(shown)) {
                PointData at = cornerOf(control);
                canvas.drawImage(template(control), at.getX(), at.getY(), null);
            }
            if (shown == Screen.POLAR_TAB || shown == Screen.TARGET) {
                drawSelectionBrackets(canvas);
            }
            if (shown == Screen.FORMATION && troops > 0) {
                canvas.setColor(new Color(78, 162, 253));
                AreaData face = CommonGameAreas.RALLY_DEPLOY_BUTTON_FACE;
                canvas.fillRect(face.topLeft().getX(), face.topLeft().getY(), 61, 31);
            }
            if (shown == Screen.FORMATION && costIsRed) {
                canvas.setColor(new Color(255, 60, 60));
                PointData cost = CommonGameAreas.SPENT_STAMINA_OCR_AREA.topLeft();
                canvas.fillRect(cost.getX() + 2, cost.getY() + 2, 12, 12);
            }
            canvas.dispose();
            return rawRgba(image);
        }

        private static void drawSelectionBrackets(Graphics2D canvas) {
            PointData corner = cornerOf(TemplatesEnum.POLAR_TERROR_SEARCH_ICON);
            BufferedImage icon = template(TemplatesEnum.POLAR_TERROR_SEARCH_ICON);
            int centreX = corner.getX() + icon.getWidth() / 2;
            int centreY = corner.getY() + icon.getHeight() / 2;
            canvas.setColor(Color.WHITE);
            for (int x : new int[] {centreX - 76, centreX + 56}) {
                for (int y : new int[] {centreY - 54, centreY + 46}) {
                    canvas.fillRect(x, y, 20, 20);
                }
            }
        }

        private static List<TemplatesEnum> controlsOf(Screen shown) {
            return switch (shown) {
                case MOVING -> List.of();
                case WORLD -> List.of(TemplatesEnum.GAME_HOME_WORLD);
                case SEARCH_PANEL -> List.of(TemplatesEnum.POLAR_TERROR_SEARCH_ICON);
                case POLAR_TAB -> List.of(TemplatesEnum.POLAR_TERROR_SEARCH_ICON);
                case TARGET -> List.of(TemplatesEnum.POLAR_TERROR_SEARCH_ICON, TemplatesEnum.RALLY_BUTTON,
                        TemplatesEnum.POLAR_TERROR_TAB_MAGNIFYING_GLASS_ICON);
                case REWARDS -> List.of();
                case QUEUE_FULL -> List.of(TemplatesEnum.RALLY_MARCH_QUEUE_FULL);
                case HOLD -> List.of(TemplatesEnum.RALLY_HOLD_BUTTON);
                case FORMATION -> List.of(TemplatesEnum.DEPLOY_BUTTON, TemplatesEnum.RALLY_EQUALIZE_BUTTON);
                case NO_TROOPS -> List.of(TemplatesEnum.RALLY_TROOP_TRAINING_BUTTON,
                        TemplatesEnum.RALLY_EQUALIZE_BUTTON);
                case STAMINA_DIALOG -> List.of(TemplatesEnum.STAMINA_ITEM_USE_BUTTON);
                case SAME_TARGET -> List.of(TemplatesEnum.TROOPS_ALREADY_MARCHING);
            };
        }

        private static PointData cornerOf(TemplatesEnum control) {
            return switch (control) {
                case GAME_HOME_WORLD -> new PointData(630, 1180);
                case POLAR_TERROR_SEARCH_ICON -> new PointData(150, 890);
                case POLAR_TERROR_TAB_MAGNIFYING_GLASS_ICON -> new PointData(520, 280);
                case RALLY_BUTTON -> new PointData(300, 465);
                case RALLY_MARCH_QUEUE_FULL -> new PointData(250, 315);
                case RALLY_HOLD_BUTTON -> new PointData(270, 900);
                case DEPLOY_BUTTON -> new PointData(500, 1200);
                case RALLY_EQUALIZE_BUTTON -> new PointData(160, 1180);
                case RALLY_TROOP_TRAINING_BUTTON -> new PointData(220, 930);
                case STAMINA_ITEM_USE_BUTTON -> new PointData(492, 487);
                case TROOPS_ALREADY_MARCHING -> new PointData(200, 580);
                default -> throw new IllegalArgumentException(control.name());
            };
        }

        private static boolean on(TemplatesEnum control, PointData point) {
            PointData corner = cornerOf(control);
            BufferedImage image = template(control);
            return inside(new AreaData(corner, new PointData(
                    corner.getX() + image.getWidth(), corner.getY() + image.getHeight())), point);
        }

        private static boolean inside(AreaData area, PointData point) {
            return point.getX() >= area.topLeft().getX() && point.getX() <= area.bottomRight().getX()
                    && point.getY() >= area.topLeft().getY() && point.getY() <= area.bottomRight().getY();
        }
    }

    private static final class HuntUnderTest extends PolarTerrorHuntingRoutine {
        private final Game game;

        private HuntUnderTest(Game game) {
            super(game.profile, TpDailyTaskEnum.EVENT_POLAR_TERROR);
            this.game = game;
        }

        private void connect() throws Exception {
            Constructor<EmulatorController> constructor = EmulatorController.class.getDeclaredConstructor();
            constructor.setAccessible(true);
            EmulatorController controller = constructor.newInstance();
            setField(EmulatorController.class, controller, "backend", backend());
            emuManager = controller;

            TapInteractionService taps = new TapInteractionService(game::tap, null, millis -> game.now += millis);
            setField(DelayedTask.class, this, "tapService", taps);
            ResilientOcrExecutor.TextExtractor text = (config, topLeft, bottomRight) -> game.readText(topLeft);
            integerHelper = new ResilientOcrExecutor<>(text);
            durationHelper = new ResilientOcrExecutor<>(text);
            stringHelper = new ResilientOcrExecutor<>(text);
            templateSearchHelper = new SimulatedClockTemplateSearch(
                    controller, profile, () -> game.now, millis -> game.now += millis);
            deploymentHelper = new DeploymentHelper(controller, EMULATOR_NUMBER, templateSearchHelper,
                    integerHelper, durationHelper, profile);
            setField(DeploymentHelper.class, deploymentHelper, "taps", taps);
            eventHelper = new EventHelper(controller, EMULATOR_NUMBER, profile) {
                @Override
                public boolean isBearRunning() {
                    return false;
                }
            };
            marchHelper = new MarchHelper(controller, EMULATOR_NUMBER, stringHelper, profile) {
                @Override
                public List<MarchSlotState> readMarchQueue() {
                    game.queueReads++;
                    return game.queue;
                }

                @Override
                public boolean selectFlag(Integer flagNumber) {
                    return true;
                }

                @Override
                public boolean areFormationHeroesOut(int flagNumber) {
                    return game.flagHeroesOut;
                }
            };
            staminaHelper = new StaminaHelper(controller, EMULATOR_NUMBER, integerHelper, profile, marchHelper) {
                @Override
                public StaminaTopUpResult refillFromOpenDialog(int target, int itemReserve) {
                    game.refillsSeenOn.add(game.visible());
                    game.costIsRed = false;
                    game.frames.remove(Screen.FORMATION);
                    game.open(Screen.FORMATION, 0);
                    return new StaminaTopUpResult(
                            StaminaTopUpResult.Status.ALREADY_SUFFICIENT, STAMINA, null, 0, STAMINA);
                }
            };
            navigationHelper = new NavigationHelper(controller, EMULATOR_NUMBER, profile) {
                @Override
                public void ensureCorrectScreenLocation(LaunchPoint target) {
                    game.normalizeToWorld();
                }
            };
        }

        private EmulatorInstance backend() {
            return new EmulatorInstance("synthetic") {
                @Override protected void initBridge() { }
                @Override protected String getDeviceSerial(String idx) { return "synthetic-" + idx; }
                @Override public void launchEmulator(String idx) { throw new AssertionError("No launch expected"); }
                @Override public void closeEmulator(String idx) { throw new AssertionError("No shutdown expected"); }
                @Override public boolean isRunning(String idx) { return true; }
                @Override public void pressBackButton(String idx) { game.back(); }
                @Override public void swipe(String idx, PointData from, PointData to) { game.now += 300; }
                @Override public RawImageData captureScreenshot(String idx) { return game.capture(); }
            };
        }

        @Override
        protected void sleepTask(long millis) {
            game.now += millis;
        }

        @Override
        protected boolean deferIfBearTrapBlocksRallyStart() {
            if (++game.protectionChecks < game.protectedFromCheck) {
                return false;
            }
            reschedule(LocalDateTime.now().plusMinutes(Game.PROTECTION_MINUTES));
            return true;
        }
    }

    private static void setField(Class<?> owner, Object target, String name, Object value) throws Exception {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    private static BufferedImage template(TemplatesEnum control) {
        return TEMPLATES.computeIfAbsent(control, key -> {
            try (InputStream stream = EmulatorController.class.getResourceAsStream(key.getTemplate())) {
                return ImageIO.read(stream);
            } catch (Exception failure) {
                throw new IllegalStateException("Missing template " + key, failure);
            }
        });
    }

    private static RawImageData rawRgba(BufferedImage image) {
        byte[] pixels = new byte[WIDTH * HEIGHT * 4];
        for (int y = 0, offset = 0; y < HEIGHT; y++) {
            for (int x = 0; x < WIDTH; x++, offset += 4) {
                int rgb = image.getRGB(x, y);
                pixels[offset] = (byte) (rgb >> 16);
                pixels[offset + 1] = (byte) (rgb >> 8);
                pixels[offset + 2] = (byte) rgb;
                pixels[offset + 3] = (byte) 0xFF;
            }
        }
        return RawImageData.capture(pixels, WIDTH, HEIGHT, 32);
    }
}
