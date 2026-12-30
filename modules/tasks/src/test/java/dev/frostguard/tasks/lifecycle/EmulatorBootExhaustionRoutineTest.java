package dev.frostguard.tasks.lifecycle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import dev.frostguard.api.configs.TpDailyTaskEnum;
import dev.frostguard.api.domain.AccountDescriptor;
import dev.frostguard.api.domain.RawImageData;
import dev.frostguard.api.runtime.WorkspacePaths;
import dev.frostguard.engine.diagnostics.DiagnosticSnapshotStore;
import dev.frostguard.engine.emulator.EmulatorController;
import dev.frostguard.engine.emulator.EmulatorInstance;
import dev.frostguard.engine.error.ActionRequiredContext;
import dev.frostguard.engine.error.ProfileCooldownException;
import dev.frostguard.engine.schedule.DelayedTask;

/**
 * Drives the production Initialize and Skip Tutorial routines into bounded emulator-boot
 * exhaustion, so their own timeout handlers (not a test lambda) decide the cooldown.
 * The timeout turns a regression to an unbounded launch loop into a failure instead of a hang.
 */
@Timeout(60)
class EmulatorBootExhaustionRoutineTest {

    private static final AccountDescriptor ACCOUNT =
            new AccountDescriptor(999L, "Synthetic boot profile", "9", true, 0L, 0L);

    @TempDir
    Path workspace;

    @BeforeAll
    static void createTestWorkspace() throws Exception {
        Files.createDirectories(WorkspacePaths.current().root());
    }

    @Test
    void initializeRejectedLaunchesEndInItsFifteenMinuteActionRequiredCooldown() throws Exception {
        NeverRunningBackend backend = new NeverRunningBackend();
        List<Long> sleeps = new ArrayList<>();
        InitializeRoutine routine = new InitializeRoutine(ACCOUNT, TpDailyTaskEnum.INITIALIZE) {
            @Override
            protected void sleepTask(long millis) {
                sleeps.add(millis);
            }
        };
        attach(routine, backend);
        setField(InitializeRoutine.class, routine, "startupSnapshots", new DiagnosticSnapshotStore(workspace));

        LocalDateTime before = LocalDateTime.now();
        ProfileCooldownException cooldown = assertThrows(ProfileCooldownException.class, routine::execute);
        LocalDateTime after = LocalDateTime.now();

        assertBoundedCooldown(cooldown, before, after, backend, "startup.emulator-launch-timeout");
        // The terminal snapshot's best-effort capture retries add short waits after the boot waits.
        assertEquals(List.of(10_000L, 10_000L, 10_000L), bootWaits(sleeps),
                "each rejected launch must still wait before the next bounded attempt");
        assertTrue(cooldown.getEvidencePath().isEmpty(), "a failed capture must not claim saved evidence");
        assertTrue(isEmptyDirectory(workspace), "no snapshot may be written when no frame was captured");
    }

    @Test
    void skipTutorialRejectedLaunchesEndInItsFifteenMinuteActionRequiredCooldown() throws Exception {
        NeverRunningBackend backend = new NeverRunningBackend();
        List<Long> sleeps = new ArrayList<>();
        SkipTutorialRoutine routine = new SkipTutorialRoutine(ACCOUNT, TpDailyTaskEnum.SKIP_TUTORIAL) {
            @Override
            protected void sleepTask(long millis) {
                sleeps.add(millis);
            }
        };
        attach(routine, backend);

        LocalDateTime before = LocalDateTime.now();
        ProfileCooldownException cooldown = assertThrows(ProfileCooldownException.class, routine::execute);
        LocalDateTime after = LocalDateTime.now();

        assertBoundedCooldown(cooldown, before, after, backend, "skip-tutorial.emulator-launch-timeout");
        assertEquals(List.of(10_000L, 10_000L, 10_000L), sleeps);
    }

    private static List<Long> bootWaits(List<Long> sleeps) {
        return sleeps.stream().filter(millis -> millis == 10_000L).toList();
    }

    private static void assertBoundedCooldown(ProfileCooldownException cooldown, LocalDateTime before,
            LocalDateTime after, NeverRunningBackend backend, String signature) {
        Duration cooldownLength = StartupRecoveryPolicy.EMULATOR_BOOT_FAILURE_COOLDOWN;
        assertEquals(Duration.ofMinutes(15), cooldownLength);
        assertTrue(!cooldown.getRetryAt().isBefore(before.plus(cooldownLength))
                        && !cooldown.getRetryAt().isAfter(after.plus(cooldownLength)),
                "retry must be scheduled one boot-failure cooldown after exhaustion, was " + cooldown.getRetryAt());
        ActionRequiredContext context = cooldown.getActionRequiredContext().orElseThrow();
        assertEquals(signature, context.signature());
        assertEquals("emulator running", context.expectedState());
        assertEquals("emulator remained stopped after " + StartupRecoveryPolicy.MAX_EMULATOR_BOOT_ATTEMPTS
                + " launch attempts", context.observedState());
        assertEquals(StartupRecoveryPolicy.MAX_EMULATOR_BOOT_ATTEMPTS, backend.launches.get(),
                "launch attempts must stop at the bound");
        assertEquals(StartupRecoveryPolicy.MAX_EMULATOR_BOOT_ATTEMPTS + 1, backend.probes.get(),
                "one probe per attempt plus the final probe before cooldown");
    }

    private static void attach(DelayedTask routine, EmulatorInstance backend) throws Exception {
        Constructor<EmulatorController> constructor = EmulatorController.class.getDeclaredConstructor();
        constructor.setAccessible(true);
        EmulatorController controller = constructor.newInstance();
        setField(EmulatorController.class, controller, "backend", backend);
        setField(DelayedTask.class, routine, "emuManager", controller);
    }

    private static void setField(Class<?> owner, Object target, String name, Object value) throws Exception {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    private static boolean isEmptyDirectory(Path directory) throws Exception {
        try (var entries = Files.walk(directory)) {
            return entries.allMatch(directory::equals);
        }
    }

    /** Mirrors the live MuMu case where the backend rejects the launch of a missing instance. */
    private static final class NeverRunningBackend extends EmulatorInstance {
        final AtomicInteger launches = new AtomicInteger();
        final AtomicInteger probes = new AtomicInteger();

        NeverRunningBackend() {
            super("synthetic");
        }

        @Override protected void initBridge() { }
        @Override protected String getDeviceSerial(String idx) { return "synthetic-" + idx; }
        @Override protected dev.frostguard.engine.emulator.EmulatorStopCycle.CommandOutcome requestVendorStop(String idx) { throw new AssertionError("No shutdown expected"); }
        @Override public RawImageData captureScreenshot(String idx) { return null; }

        @Override
        public void launchEmulator(String idx) {
            launches.incrementAndGet();
            throw new IllegalStateException("launch rejected for instance " + idx);
        }

        @Override
        public boolean isRunning(String idx) {
            probes.incrementAndGet();
            return false;
        }
    }
}
