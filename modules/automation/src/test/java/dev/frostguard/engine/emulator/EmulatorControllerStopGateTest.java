package dev.frostguard.engine.emulator;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import dev.frostguard.api.runtime.WorkspacePaths;
import dev.frostguard.engine.emulator.instance.BlueStacksAirEmulatorInstance;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

class EmulatorControllerStopGateTest {

    @BeforeAll
    static void prepareWorkspace() throws Exception {
        Files.createDirectories(WorkspacePaths.current().root());
    }

    @Test
    void refusesToRelaunchAnInstanceWhosePreviousStopWasUnconfirmed() throws Exception {
        Constructor<EmulatorController> constructor = EmulatorController.class.getDeclaredConstructor();
        constructor.setAccessible(true);
        EmulatorController controller = constructor.newInstance();
        FakeBackend backend = new FakeBackend();
        backend.interruptStop = true;
        Field backendField = EmulatorController.class.getDeclaredField("backend");
        backendField.setAccessible(true);
        backendField.set(controller, backend);

        controller.recordStopResult("1", new EmulatorStopResult(
                EmulatorStopResult.Status.UNCONFIRMED, EmulatorStopResult.Method.NONE,
                "MuMu manager reported stopped while host process was live"));

        try {
            assertThrows(IllegalStateException.class, () -> controller.launchEmulator("1"));
        } finally {
            Thread.interrupted();
        }
        assertEquals(0, backend.launches);
    }

    @Test
    void retriesAnUnconfirmedStopBeforeLaunching() throws Exception {
        Constructor<EmulatorController> constructor = EmulatorController.class.getDeclaredConstructor();
        constructor.setAccessible(true);
        EmulatorController controller = constructor.newInstance();
        FakeBackend backend = new FakeBackend();
        Field backendField = EmulatorController.class.getDeclaredField("backend");
        backendField.setAccessible(true);
        backendField.set(controller, backend);
        controller.recordStopResult("1", new EmulatorStopResult(
                EmulatorStopResult.Status.UNCONFIRMED, EmulatorStopResult.Method.NONE, "previous failure"));

        controller.launchEmulator("1");

        assertEquals(1, backend.launches);
        assertEquals(1, backend.stops);
    }

    @Test
    void doesNotLaunchWhenStopRemainsUnknownOnRetry() throws Exception {
        FakeBackend backend = new FakeBackend();
        backend.vendorUnknown = true;
        EmulatorController controller = controllerWith(backend);
        controller.recordStopResult("1", new EmulatorStopResult(
                EmulatorStopResult.Status.UNCONFIRMED, EmulatorStopResult.Method.NONE, "previous failure"));
        assertThrows(IllegalStateException.class, () -> controller.launchEmulator("1"));
        assertEquals(0, backend.launches);
        assertTrue(controller.hasUnconfirmedStop("1"));
    }

    @Test
    void forceStopDoesNotContactAdbWhenVendorConfirmsStopped() {
        FakeBackend backend = new FakeBackend() {
            @Override
            protected String getDeviceSerial(String idx) {
                throw new AssertionError("ADB must not be contacted");
            }
        };
        backend.forceStopApp("1", "game.package");
        assertEquals(0, backend.launches);
    }

    @Test
    void interruptedForceStopDoesNotReportSuccess() {
        FakeBackend backend = new FakeBackend() {
            @Override
            protected EmulatorStopCycle.Probe probeVendorState(String idx) throws InterruptedException {
                throw new InterruptedException("interrupted probe");
            }
        };
        try {
            assertThrows(dev.frostguard.engine.error.ADBConnectionException.class,
                    () -> backend.forceStopApp("1", "game.package"));
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    void startupWithoutLiveAdbKeepsAnUnconfirmedStopBlocked() throws Exception {
        EmulatorController controller = controllerWith(new FakeBackend());
        controller.recordStopResult("1", new EmulatorStopResult(
                EmulatorStopResult.Status.UNCONFIRMED, EmulatorStopResult.Method.NONE, "previous failure"));
        controller.cleanupStaleEmulatorsAtStartup(List.of("1"));
        assertTrue(controller.hasUnconfirmedStop("1"));
    }

    @Test
    void runningInstanceWithUnconfirmedStopMustStillGoThroughRecovery() throws Exception {
        FakeBackend backend = new FakeBackend();
        backend.running = true;
        EmulatorController controller = controllerWith(backend);
        controller.recordStopResult("1", new EmulatorStopResult(
                EmulatorStopResult.Status.UNCONFIRMED, EmulatorStopResult.Method.NONE, "previous failure"));
        assertTrue(controller.isRunning("1"));
        assertFalse(controller.isReadyForUse("1"));
    }

    @Test
    void interruptionBeforeStartupCleanupRecordsAStopGate() throws Exception {
        EmulatorController controller = controllerWith(new FakeBackend());
        try {
            Thread.currentThread().interrupt();
            controller.cleanupStaleEmulatorsAtStartup(List.of("1"));
            assertTrue(controller.hasUnconfirmedStop("1"));
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    void replacementBackendKeepsTheExistingStopGate() {
        FakeBackend oldBackend = new FakeBackend();
        oldBackend.recordStopResult("1", new EmulatorStopResult(
                EmulatorStopResult.Status.UNCONFIRMED, EmulatorStopResult.Method.NONE, "previous failure"));
        FakeBackend replacement = new FakeBackend();
        replacement.inheritStopGate(oldBackend);
        assertTrue(replacement.hasUnconfirmedStop("1"));
    }

    @Test
    void blueStacksStopIsUnsupportedWithoutPretendingItWasConfirmed() {
        BlueStacksAirEmulatorInstance backend = new BlueStacksAirEmulatorInstance("") {
            @Override
            protected void initBridge() { }
        };
        EmulatorStopResult result = assertTimeoutPreemptively(Duration.ofSeconds(3),
                () -> backend.closeEmulator("1"));
        assertEquals("UNSUPPORTED", result.status().name());
        assertFalse(result.confirmed());
        assertFalse(backend.hasUnconfirmedStop("1"));
    }

    @Test
    @EnabledOnOs(OS.LINUX)
    void disconnectsOnlyTheStoppedInstancesSerial(@TempDir Path temp) throws Exception {
        Path calls = temp.resolve("calls");
        Path adb = temp.resolve("adb");
        Files.writeString(adb, "#!/bin/sh\nprintf '%s\\n' \"$*\" >> '" + calls + "'\n");
        assertTrue(adb.toFile().setExecutable(true));
        FakeBackend backend = new FakeBackend() {
            @Override
            protected String adbPath() { return adb.toString(); }
        };
        assertTrue(backend.closeEmulator("1").confirmed());
        assertEquals(List.of("disconnect 127.0.0.1:1"), Files.readAllLines(calls));
        backend.interruptStop = true;
        try {
            assertFalse(backend.closeEmulator("2").confirmed());
        } finally {
            Thread.interrupted();
        }
        assertEquals(List.of("disconnect 127.0.0.1:1"), Files.readAllLines(calls));
    }

    @Test
    void failedKillServerDoesNotAbortRecovery(@TempDir Path temp) {
        FakeBackend backend = new FakeBackend() {
            @Override
            protected String adbPath() { return temp.resolve("missing-adb").toString(); }
        };
        backend.restartAdbServer();
    }

    private static EmulatorController controllerWith(FakeBackend backend) throws Exception {
        Constructor<EmulatorController> constructor = EmulatorController.class.getDeclaredConstructor();
        constructor.setAccessible(true);
        EmulatorController controller = constructor.newInstance();
        Field field = EmulatorController.class.getDeclaredField("backend");
        field.setAccessible(true);
        field.set(controller, backend);
        return controller;
    }

    private static class FakeBackend extends EmulatorInstance {
        private int launches;
        private int stops;
        private boolean interruptStop;
        private boolean vendorUnknown;
        private boolean running;

        private FakeBackend() {
            super("unused");
        }

        @Override
        protected void initBridge() {
            // This test never talks to an Android device.
        }

        @Override
        protected String adbPath() {
            return Path.of(System.getProperty("java.io.tmpdir"), "frostguard-test-missing-adb").toString();
        }

        @Override
        protected String getDeviceSerial(String idx) {
            return "127.0.0.1:1";
        }

        @Override
        public void launchEmulator(String idx) {
            launches++;
        }

        @Override
        public boolean isRunning(String idx) {
            return running;
        }

        @Override
        protected EmulatorStopCycle.CommandOutcome requestVendorStop(String idx) throws InterruptedException {
            stops++;
            if (interruptStop) {
                throw new InterruptedException("test");
            }
            return new EmulatorStopCycle.CommandOutcome(true, "stopped");
        }

        @Override
        protected EmulatorStopCycle.Probe probeVendorState(String idx) throws InterruptedException {
            return vendorUnknown ? EmulatorStopCycle.Probe.UNKNOWN : EmulatorStopCycle.Probe.STOPPED;
        }
    }
}
