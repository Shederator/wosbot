package dev.frostguard.engine.emulator;

import com.android.ddmlib.IDevice;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import dev.frostguard.engine.error.ADBConnectionException;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

class AdbOfflineRecoveryTest {
    @TempDir Path temp;

    @Test
    void reconnectsOfflineTargetBeforeRestartingItsEmulator() throws Exception {
        assumeFalse(System.getProperty("os.name").toLowerCase().contains("win"));
        Path marker = temp.resolve("reconnected");
        Path adb = temp.resolve("adb");
        Files.writeString(adb, "#!/bin/sh\nif [ \"$1\" = disconnect ] && [ \"$2\" = 127.0.0.1:16416 ]; then touch '" + marker + "'; fi\necho connected\n");
        adb.toFile().setExecutable(true);
        java.util.concurrent.atomic.AtomicBoolean bootChecked = new java.util.concurrent.atomic.AtomicBoolean();
        EmulatorInstance instance = new EmulatorInstance(temp.toString()) {
            @Override protected void initBridge() { }
            @Override protected String adbPath() { return adb.toString(); }
            @Override protected String getDeviceSerial(String index) { return "127.0.0.1:16416"; }
            @Override public boolean isRunning(String index) { return true; }
            @Override public void launchEmulator(String index) { throw new AssertionError("unexpected launch"); }
            @Override protected EmulatorStopCycle.CommandOutcome requestVendorStop(String index) { throw new AssertionError("unexpected shutdown"); }
            @Override protected IDevice findDevice(String index) {
                return (IDevice) Proxy.newProxyInstance(IDevice.class.getClassLoader(), new Class<?>[] { IDevice.class },
                        (proxy, method, args) -> {
                            if (method.getName().equals("isOnline")) return Files.exists(marker);
                            if (method.getName().equals("executeShellCommand")) {
                                bootChecked.set(true);
                                byte[] output = "1\n".getBytes(java.nio.charset.StandardCharsets.UTF_8);
                                ((com.android.ddmlib.IShellOutputReceiver) args[1]).addOutput(output, 0, output.length);
                            }
                            return null;
                        });
            }
        };
        assertEquals("ok", instance.withRetries("1", device -> {
            org.junit.jupiter.api.Assertions.assertTrue(bootChecked.get(), "must verify Android readiness");
            return "ok";
        }, "test"));
    }
    @Test
    void restartsBridgeBeforeRestartingEmulatorWhenReconnectDoesNotRecover() {
        java.util.concurrent.atomic.AtomicBoolean recovered = new java.util.concurrent.atomic.AtomicBoolean();
        EmulatorInstance instance = new EmulatorInstance(temp.toString()) {
            @Override protected void initBridge() { }
            @Override protected String getDeviceSerial(String index) { return "emulator-5554"; }
            @Override public boolean isRunning(String index) { return true; }
            @Override public void launchEmulator(String index) { throw new AssertionError("unexpected launch"); }
            @Override protected EmulatorStopCycle.CommandOutcome requestVendorStop(String index) { throw new AssertionError("unexpected shutdown"); }
            @Override protected boolean restartAdbServer() { recovered.set(true); return true; }
            @Override protected IDevice findDevice(String index) {
                return (IDevice) Proxy.newProxyInstance(IDevice.class.getClassLoader(), new Class<?>[] { IDevice.class },
                        (proxy, method, args) -> {
                            if (method.getName().equals("isOnline")) return recovered.get();
                            if (method.getName().equals("executeShellCommand")) {
                                byte[] output = "1\n".getBytes(java.nio.charset.StandardCharsets.UTF_8);
                                ((com.android.ddmlib.IShellOutputReceiver) args[1]).addOutput(output, 0, output.length);
                            }
                            return null;
                        });
            }
        };
        assertEquals("ok", instance.withRetries("1", device -> "ok", "test"));
    }

    @Test
    void failedServerRestartDoesNotPretendRecoverySucceeded() throws Exception {
        assumeFalse(System.getProperty("os.name").toLowerCase().contains("win"));
        Path adb = temp.resolve("adb");
        Files.writeString(adb, "#!/bin/sh\nexit 1\n");
        adb.toFile().setExecutable(true);
        java.util.concurrent.atomic.AtomicBoolean attemptedStop = new java.util.concurrent.atomic.AtomicBoolean();
        EmulatorInstance instance = new EmulatorInstance(temp.toString()) {
            @Override protected void initBridge() { }
            @Override protected String adbPath() { return adb.toString(); }
            @Override protected String getDeviceSerial(String index) { return "emulator-5554"; }
            @Override public boolean isRunning(String index) { return true; }
            @Override public void launchEmulator(String index) { throw new AssertionError("unexpected launch"); }
            @Override protected EmulatorStopCycle.CommandOutcome requestVendorStop(String index) {
                attemptedStop.set(true);
                throw new IllegalStateException("test stop failure");
            }
            @Override public void restartAdb() { }
            @Override protected IDevice findDevice(String index) {
                return (IDevice) Proxy.newProxyInstance(IDevice.class.getClassLoader(), new Class<?>[] { IDevice.class },
                        (proxy, method, args) -> false);
            }
        };
        assertThrows(ADBConnectionException.class, () -> instance.withRetries("1", device -> "ok", "test"));
        org.junit.jupiter.api.Assertions.assertTrue(attemptedStop.get(), "must continue to emulator recovery");
    }

    @Test
    void waitsForAndroidReadinessBeforeCheckingInstalledGame() {
        java.util.concurrent.atomic.AtomicBoolean bootChecked = new java.util.concurrent.atomic.AtomicBoolean();
        EmulatorInstance instance = new EmulatorInstance(temp.toString()) {
            @Override protected void initBridge() { }
            @Override protected String getDeviceSerial(String index) { return "127.0.0.1:16416"; }
            @Override public boolean isRunning(String index) { return true; }
            @Override public void launchEmulator(String index) { throw new AssertionError("unexpected launch"); }
            @Override protected IDevice findDevice(String index) {
                return (IDevice) Proxy.newProxyInstance(IDevice.class.getClassLoader(), new Class<?>[] { IDevice.class },
                        (proxy, method, args) -> {
                            if (method.getName().equals("isOnline")) return true;
                            if (method.getName().equals("executeShellCommand")) {
                                bootChecked.set(true);
                                byte[] output = "1\n".getBytes(java.nio.charset.StandardCharsets.UTF_8);
                                ((com.android.ddmlib.IShellOutputReceiver) args[1]).addOutput(output, 0, output.length);
                            }
                            return null;
                        });
            }
        };
        assertEquals("ok", instance.withRetries("1", device -> {
            org.junit.jupiter.api.Assertions.assertTrue(bootChecked.get(), "must verify Android readiness");
            return "ok";
        }, "installed"));
    }

    @Test
    void waitsForSlowAdbAfterServerRestartBeforeRestartingEmulator() {
        java.util.concurrent.atomic.AtomicBoolean restarted = new java.util.concurrent.atomic.AtomicBoolean();
        java.util.concurrent.atomic.AtomicInteger postRestartChecks = new java.util.concurrent.atomic.AtomicInteger();
        EmulatorInstance instance = new EmulatorInstance(temp.toString()) {
            @Override protected void initBridge() { }
            @Override protected String getDeviceSerial(String index) { return "emulator-5554"; }
            @Override public boolean isRunning(String index) { return true; }
            @Override public void launchEmulator(String index) { throw new AssertionError("unexpected launch"); }
            @Override protected EmulatorStopCycle.CommandOutcome requestVendorStop(String index) { throw new AssertionError("unexpected shutdown"); }
            @Override protected boolean restartAdbServer() { restarted.set(true); return true; }
            @Override protected IDevice findDevice(String index) {
                boolean online = restarted.get() && postRestartChecks.incrementAndGet() > 10;
                return (IDevice) Proxy.newProxyInstance(IDevice.class.getClassLoader(), new Class<?>[] { IDevice.class },
                        (proxy, method, args) -> {
                            if (method.getName().equals("isOnline")) return online;
                            if (method.getName().equals("executeShellCommand")) {
                                byte[] output = "1\n".getBytes(java.nio.charset.StandardCharsets.UTF_8);
                                ((com.android.ddmlib.IShellOutputReceiver) args[1]).addOutput(output, 0, output.length);
                            }
                            return null;
                        });
            }
        };
        assertEquals("ok", instance.withRetries("1", device -> "ok", "test"));
    }

}
