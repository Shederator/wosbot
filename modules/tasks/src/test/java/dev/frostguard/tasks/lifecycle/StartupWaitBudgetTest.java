package dev.frostguard.tasks.lifecycle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import dev.frostguard.api.configs.TemplatesEnum;
import dev.frostguard.api.configs.TpDailyTaskEnum;
import dev.frostguard.api.domain.AccountDescriptor;
import dev.frostguard.api.domain.RawImageData;
import dev.frostguard.api.runtime.WorkspacePaths;
import dev.frostguard.engine.diagnostics.DiagnosticSnapshotStore;
import dev.frostguard.engine.emulator.EmulatorController;
import dev.frostguard.engine.emulator.EmulatorInstance;
import dev.frostguard.engine.error.ProfileCooldownException;
import dev.frostguard.engine.schedule.DelayedTask;
import dev.frostguard.vision.match.OpenCvPatternLocator;

/**
 * Drives the production home-screen wait on a simulated clock. Each capture costs a fixed
 * time, which is the only difference between a fast and a slow capture backend.
 */
@Timeout(120)
class StartupWaitBudgetTest {

    private static final AccountDescriptor ACCOUNT =
            new AccountDescriptor(999L, "Synthetic startup profile", "9", true, 0L, 0L);
    private static final int WIDTH = 720;
    private static final int HEIGHT = 1280;

    @TempDir
    Path workspace;

    @BeforeAll
    static void prepare() throws Exception {
        Files.createDirectories(WorkspacePaths.current().root());
        OpenCvPatternLocator.loadNativeLibrary();
    }

    @Test
    void fastCaptureStillWaitsForAGameThatNeedsNinetySecondsToLoad() throws Exception {
        Scenario scenario = new Scenario(15, 90_000);

        assertTrue(scenario.routine.waitForHomeScreen());
        assertEquals(List.of(), scenario.backPresses, "a game that is still loading must not receive Android Back");
    }

    @Test
    void unknownScreenWithFastCaptureEndsInOneBackAndTheFifteenMinuteCooldown() throws Exception {
        Scenario scenario = new Scenario(15, Long.MAX_VALUE);

        LocalDateTime before = LocalDateTime.now();
        ProfileCooldownException cooldown =
                assertThrows(ProfileCooldownException.class, scenario.routine::waitForHomeScreen);
        LocalDateTime after = LocalDateTime.now();

        assertEquals(1, scenario.backPresses.size());
        long backAt = scenario.backPresses.getFirst();
        assertTrue(backAt >= 120_000 && backAt <= 130_000, "Android Back sent after " + backAt + " ms");
        Duration length = Duration.ofMinutes(15);
        assertTrue(!cooldown.getRetryAt().isBefore(before.plus(length))
                && !cooldown.getRetryAt().isAfter(after.plus(length)), "retry was " + cooldown.getRetryAt());
        assertEquals("startup.home-unavailable-after-game-back",
                cooldown.getActionRequiredContext().orElseThrow().signature());
    }

    @Test
    void screenLostAfterTheGameLoadedDoesNotWaitForAnotherLoad() throws Exception {
        Scenario scenario = new Scenario(15, 0);
        assertTrue(scenario.routine.waitForHomeScreen());
        scenario.homeReadyAt = Long.MAX_VALUE;
        long lostAt = scenario.now;

        assertThrows(ProfileCooldownException.class, scenario.routine::waitForHomeScreen);

        assertEquals(1, scenario.backPresses.size());
        long waited = scenario.backPresses.getFirst() - lostAt;
        assertTrue(waited >= 50_000 && waited <= 60_000, "Android Back sent after " + waited + " ms");
    }

    @Test
    void slowCaptureStillGetsTenPassiveChecks() throws Exception {
        Scenario scenario = new Scenario(3_000, Long.MAX_VALUE);

        assertThrows(ProfileCooldownException.class, scenario.routine::waitForHomeScreen);

        assertEquals(10, scenario.passiveWaitsBeforeBack);
    }

    private final class Scenario {
        private final List<Long> backPresses = new ArrayList<>();
        private final InitializeRoutine routine;
        private long now;
        private long homeReadyAt;
        private int passiveWaitsBeforeBack;

        private Scenario(long captureMillis, long homeReadyAt) throws Exception {
            this.homeReadyAt = homeReadyAt;
            RawImageData loading = frame(new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_RGB));
            RawImageData home = frame(homeImage());
            routine = new InitializeRoutine(ACCOUNT, TpDailyTaskEnum.INITIALIZE) {
                @Override
                protected void sleepTask(long millis) {
                    now += millis;
                    if (millis == 5_000 && backPresses.isEmpty()) {
                        passiveWaitsBeforeBack++;
                    }
                }

                @Override
                long monotonicMillis() {
                    return now;
                }
            };
            EmulatorInstance backend = new EmulatorInstance("synthetic") {
                @Override protected void initBridge() { }
                @Override protected String getDeviceSerial(String idx) { return "synthetic-" + idx; }
                @Override public void launchEmulator(String idx) { throw new AssertionError("No launch expected"); }
                @Override public void closeEmulator(String idx) { throw new AssertionError("No shutdown expected"); }
                @Override public boolean isRunning(String idx) { return true; }
                @Override public boolean isPackageRunning(String idx, String pkg) { return true; }
                @Override public void pressBackButton(String idx) { backPresses.add(now); }

                @Override
                public RawImageData captureScreenshot(String idx) {
                    now += captureMillis;
                    return now >= Scenario.this.homeReadyAt ? home : loading;
                }
            };
            Constructor<EmulatorController> constructor = EmulatorController.class.getDeclaredConstructor();
            constructor.setAccessible(true);
            EmulatorController controller = constructor.newInstance();
            setField(EmulatorController.class, controller, "backend", backend);
            setField(DelayedTask.class, routine, "emuManager", controller);
            setField(InitializeRoutine.class, routine, "startupSnapshots", new DiagnosticSnapshotStore(workspace));
        }
    }

    private static void setField(Class<?> owner, Object target, String name, Object value) throws Exception {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    private static BufferedImage homeImage() throws Exception {
        BufferedImage screen = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_RGB);
        try (InputStream template = EmulatorController.class.getResourceAsStream(
                TemplatesEnum.GAME_HOME_FURNACE.getTemplate())) {
            screen.createGraphics().drawImage(ImageIO.read(template), 600, 1160, null);
        }
        return screen;
    }

    private static RawImageData frame(BufferedImage image) {
        byte[] pixels = new byte[WIDTH * HEIGHT * 4];
        for (int y = 0; y < HEIGHT; y++) {
            for (int x = 0; x < WIDTH; x++) {
                int rgb = image.getRGB(x, y);
                int offset = (y * WIDTH + x) * 4;
                pixels[offset] = (byte) (rgb >> 16);
                pixels[offset + 1] = (byte) (rgb >> 8);
                pixels[offset + 2] = (byte) rgb;
                pixels[offset + 3] = (byte) 0xFF;
            }
        }
        return RawImageData.capture(pixels, WIDTH, HEIGHT, 32);
    }
}
