package dev.frostguard.engine.emulator;

import com.android.ddmlib.IDevice;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
        EmulatorInstance instance = new EmulatorInstance(temp.toString()) {
            @Override protected void initBridge() { }
            @Override protected String adbPath() { return adb.toString(); }
            @Override protected String getDeviceSerial(String index) { return "127.0.0.1:16416"; }
            @Override public boolean isRunning(String index) { return true; }
            @Override public void launchEmulator(String index) { throw new AssertionError("unexpected launch"); }
            @Override public void closeEmulator(String index) { throw new AssertionError("unexpected shutdown"); }
            @Override protected IDevice findDevice(String index) {
                return (IDevice) Proxy.newProxyInstance(IDevice.class.getClassLoader(), new Class<?>[] { IDevice.class },
                        (proxy, method, args) -> method.getName().equals("isOnline") && Files.exists(marker));
            }
        };
        assertEquals("ok", instance.withRetries("1", device -> "ok", "test"));
    }
    @Test
    void restartsBridgeBeforeRestartingEmulatorWhenReconnectDoesNotRecover() {
        java.util.concurrent.atomic.AtomicBoolean recovered = new java.util.concurrent.atomic.AtomicBoolean();
        EmulatorInstance instance = new EmulatorInstance(temp.toString()) {
            @Override protected void initBridge() { }
            @Override protected String getDeviceSerial(String index) { return "emulator-5554"; }
            @Override public boolean isRunning(String index) { return true; }
            @Override public void launchEmulator(String index) { throw new AssertionError("unexpected launch"); }
            @Override public void closeEmulator(String index) { throw new AssertionError("unexpected shutdown"); }
            @Override protected void restartAdbServer() { recovered.set(true); }
            @Override protected IDevice findDevice(String index) {
                return (IDevice) Proxy.newProxyInstance(IDevice.class.getClassLoader(), new Class<?>[] { IDevice.class },
                        (proxy, method, args) -> method.getName().equals("isOnline") && recovered.get());
            }
        };
        assertEquals("ok", instance.withRetries("1", device -> "ok", "test"));
    }

}
