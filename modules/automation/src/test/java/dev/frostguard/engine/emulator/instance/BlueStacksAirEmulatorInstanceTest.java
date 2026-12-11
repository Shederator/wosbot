package dev.frostguard.engine.emulator.instance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.android.ddmlib.IDevice;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BlueStacksAirEmulatorInstanceTest {

    @Test
    void returnsWhenAdbConnectDoesNotFinish(@TempDir Path temp) throws Exception {
        assumeTrue(!System.getProperty("os.name").toLowerCase().contains("win"));
        Path pidFile = temp.resolve("adb.pid");
        Path adb = temp.resolve("adb");
        Files.writeString(adb, "#!/bin/sh\necho $$ > '" + pidFile + "'\nexec sleep 30\n");
        adb.toFile().setExecutable(true);
        BlueStacksAirEmulatorInstance instance = new BlueStacksAirEmulatorInstance("") {
            @Override protected void initBridge() { }
            @Override protected String adbPath() { return adb.toString(); }
            @Override protected String getDeviceSerial(String index) { return "127.0.0.1:5555"; }
            @Override protected void waitForBridge() { }
            @Override protected IDevice scan(String serial) { return null; }
        };
        try {
            assertTimeoutPreemptively(Duration.ofSeconds(20), () -> assertFalse(instance.isRunning("0")));
            long pid = Long.parseLong(Files.readString(pidFile).trim());
            assertFalse(ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false));
        } finally {
            if (Files.exists(pidFile)) {
                ProcessHandle.of(Long.parseLong(Files.readString(pidFile).trim()))
                        .ifPresent(ProcessHandle::destroyForcibly);
            }
        }
    }

    @Test
    void reportsTheDiscoveredDevicesOnlineState() {
        for (boolean online : new boolean[] { true, false }) {
            IDevice device = (IDevice) java.lang.reflect.Proxy.newProxyInstance(
                    IDevice.class.getClassLoader(), new Class<?>[] { IDevice.class },
                    (proxy, method, args) -> method.getName().equals("isOnline") ? online : null);
            BlueStacksAirEmulatorInstance instance = new BlueStacksAirEmulatorInstance("") {
                @Override protected void initBridge() { }
                @Override protected IDevice findDevice(String index) { return device; }
            };
            assertEquals(online, instance.isRunning("0"));
        }
    }

    @Test
    void preservesInterruptionWhileCheckingDevice() {
        BlueStacksAirEmulatorInstance instance = new BlueStacksAirEmulatorInstance("") {
            @Override protected void initBridge() { }
            @Override protected IDevice findDevice(String index) throws InterruptedException {
                throw new InterruptedException();
            }
        };
        try {
            assertFalse(instance.isRunning("0"));
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    void mapsBlankIdentifierToBasePort() {
        assertEquals("127.0.0.1:5555", BlueStacksAirEmulatorInstance.mapDeviceSerial("", "127.0.0.1", 5555));
        assertEquals("127.0.0.1:5555", BlueStacksAirEmulatorInstance.mapDeviceSerial(null, "127.0.0.1", 5555));
    }

    @Test
    void mapsExplicitHostPortAsIs() {
        assertEquals("10.0.0.2:5615", BlueStacksAirEmulatorInstance.mapDeviceSerial("10.0.0.2:5615", "127.0.0.1", 5555));
    }

    @Test
    void mapsAbsolutePortsDirectly() {
        assertEquals("127.0.0.1:5565", BlueStacksAirEmulatorInstance.mapDeviceSerial("5565", "127.0.0.1", 5555));
    }

    @Test
    void mapsSmallIndexesRelativeToBasePort() {
        assertEquals("127.0.0.1:5555", BlueStacksAirEmulatorInstance.mapDeviceSerial("0", "127.0.0.1", 5555));
        assertEquals("127.0.0.1:5556", BlueStacksAirEmulatorInstance.mapDeviceSerial("1", "127.0.0.1", 5555));
        assertEquals("127.0.0.1:5557", BlueStacksAirEmulatorInstance.mapDeviceSerial("2", "127.0.0.1", 5555));
    }
}
