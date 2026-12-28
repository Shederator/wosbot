package dev.frostguard.engine.emulator;

import java.io.*;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Function;
import java.util.function.Supplier;

import dev.frostguard.vision.ocr.OcrEngine;
import dev.frostguard.api.configs.GameVersionEnum;
import dev.frostguard.engine.error.ADBConnectionException;
import dev.frostguard.engine.diagnostics.EmulatorShutdownDiagnostics;
import dev.frostguard.api.domain.*;
import com.android.ddmlib.*;
import dev.frostguard.vision.ocr.OcrException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/*
 * Abstract ADB-backed device driver.  Provides screenshot capture, input dispatch,
 * OCR, app lifecycle, and a 3-phase escalating retry (standard → emulator restart → post-restart).
 * Subclasses supply serial mapping and platform-specific commands.
 */
public abstract class EmulatorInstance {

    private static final Logger LOG = LoggerFactory.getLogger(EmulatorInstance.class);

    protected static final int RETRY_CEILING = 10, INTER_RETRY_MS = 3000;
    protected static final int BRIDGE_PROBE_LOOPS = 10, BRIDGE_PROBE_WAIT = 500;
    private static final Duration ADB_CONNECT_TIMEOUT = Duration.ofSeconds(10);

    protected String consolePath;
    protected AndroidDebugBridge bridge;

    private final ConcurrentHashMap<String, IDevice>      devCache  = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Long>         devExpiry = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Boolean>      runCache  = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Long>         runExpiry = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, RawImageData> lastFrame = new ConcurrentHashMap<>();
    private Set<String> unconfirmedStops = ConcurrentHashMap.newKeySet();
    private final ReentrantLock bridgeMtx = new ReentrantLock();

    protected abstract String  getDeviceSerial(String idx);
    public    abstract void    launchEmulator(String idx);
    public    abstract boolean isRunning(String idx);

    protected EmulatorStopCycle.CommandOutcome requestVendorStop(String idx) throws InterruptedException {
        return EmulatorStopCycle.CommandOutcome.failure("Vendor shutdown is unsupported");
    }

    protected EmulatorStopCycle.Probe probeVendorState(String idx) throws InterruptedException {
        return EmulatorStopCycle.Probe.UNKNOWN;
    }

    protected EmulatorStopCycle.Probe probeHostState(String idx) throws InterruptedException {
        return EmulatorStopCycle.Probe.UNSUPPORTED;
    }

    protected boolean supportsVerifiedStop() {
        return true;
    }

    public final EmulatorStopResult closeEmulator(String idx) {
        if (!supportsVerifiedStop()) {
            EmulatorStopResult unsupported = new EmulatorStopResult(EmulatorStopResult.Status.UNSUPPORTED,
                    EmulatorStopResult.Method.NONE, "Verified shutdown is unsupported by this backend");
            recordStopResult(idx, unsupported);
            LOG.warn("Emulator {} shutdown is unsupported; the instance may still be running", idx);
            return unsupported;
        }
        EmulatorStopResult result = EmulatorStopCycle.stop(idx, stopDriver());
        if (result.confirmed()) {
            unconfirmedStops.remove(idx);
            LOG.info("Emulator {} shutdown confirmed by {}: {}", idx, result.method(), result.evidence());
            disconnectStoppedDevice(idx);
        } else {
            unconfirmedStops.add(idx);
            LOG.error("Emulator {} shutdown {}: {}", idx, result.status(), result.evidence());
        }
        invalidateAllCaches(idx);
        return result;
    }

    private void disconnectStoppedDevice(String idx) {
        try {
            String serial = getDeviceSerial(idx);
            BoundedProcessRunner.ProcessResult result = BoundedProcessRunner.run(
                    new ProcessBuilder(adbPath(), "disconnect", serial), Duration.ofSeconds(5));
            if (result.timedOut() || result.exitCode() != 0) {
                LOG.warn("ADB disconnect for {} failed: timeout={}, exit={}",
                        serial, result.timedOut(), result.exitCode());
            }
        } catch (IOException | RuntimeException failure) {
            LOG.warn("ADB disconnect for emulator {} failed: {}", idx, failure.getMessage());
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            LOG.warn("ADB disconnect for emulator {} interrupted", idx);
        }
    }

    private EmulatorStopCycle.Driver stopDriver() {
        return new EmulatorStopCycle.Driver() {
            @Override
            public EmulatorStopCycle.CommandOutcome requestVendorStop(String instanceId)
                    throws InterruptedException {
                return EmulatorInstance.this.requestVendorStop(instanceId);
            }

            @Override
            public EmulatorStopCycle.Observation observe(String instanceId)
                    throws InterruptedException {
                return new EmulatorStopCycle.Observation(
                        probeVendorState(instanceId),
                        probeAdbState(instanceId),
                        probeHostState(instanceId));
            }

            @Override
            public EmulatorStopCycle.CommandOutcome requestAdbPowerOff(String instanceId)
                    throws InterruptedException {
                return adbPowerOff(instanceId);
            }

            @Override
            public String captureAnomaly(String instanceId) {
                EmulatorShutdownDiagnostics.CaptureResult capture =
                        EmulatorShutdownDiagnostics.capture(EmulatorInstance.this, instanceId);
                return "snapshot=" + capture.emulatorPath().orElse("unavailable")
                        + ", desktopSnapshot=" + capture.desktopPath().orElse("unavailable")
                        + ", snapshotFailure=" + capture.emulatorFailure()
                        + ", desktopSnapshotFailure=" + capture.desktopFailure();
            }
        };
    }

    public final boolean hasUnconfirmedStop(String idx) {
        return unconfirmedStops.contains(idx);
    }

    final void recordStopResult(String idx, EmulatorStopResult result) {
        if (result.permitsContinuation()) {
            unconfirmedStops.remove(idx);
        } else {
            unconfirmedStops.add(idx);
        }
    }

    final void inheritStopGate(EmulatorInstance previous) {
        if (previous != null) {
            unconfirmedStops = previous.unconfirmedStops;
        }
    }

    public final EmulatorStartupCleanup.Result cleanupStaleInstanceAtStartup(String idx) {
        if (!supportsVerifiedStop()) {
            return new EmulatorStartupCleanup.Result(EmulatorStartupCleanup.Status.NO_LIVE_ADB_DEVICE,
                    "Verified shutdown is unsupported by this backend");
        }
        EmulatorStartupCleanup.Result result = EmulatorStartupCleanup.clean(idx, stopDriver());
        invalidateAllCaches(idx);
        if (result.status() == EmulatorStartupCleanup.Status.UNCONFIRMED
                || result.status() == EmulatorStartupCleanup.Status.INTERRUPTED) {
            unconfirmedStops.add(idx);
        } else if (result.status() == EmulatorStartupCleanup.Status.CLEANED) {
            unconfirmedStops.remove(idx);
            disconnectStoppedDevice(idx);
        }
        return result;
    }

    protected EmulatorInstance(String consolePath) {
        this.consolePath = consolePath;
        initBridge();
    }

    // --- ADB bridge lifecycle ---

    protected void initBridge() {
        if (bridge != null) return;
        teardown(); AndroidDebugBridge.init(false);
        bridge = AndroidDebugBridge.createBridge(adbPath(), true, 5000, TimeUnit.MILLISECONDS);
    }

    public void restartAdb() {
        if (!bridgeMtx.tryLock()) { LOG.debug("ADB restart in progress elsewhere"); return; }
        try {
            teardown(); AndroidDebugBridge.init(false);
            bridge = AndroidDebugBridge.createBridge(adbPath(), true, 5000, TimeUnit.MILLISECONDS);
            devCache.clear(); devExpiry.clear(); runCache.clear(); runExpiry.clear();
            LOG.info("ADB bridge restarted");
        } finally { bridgeMtx.unlock(); }
    }

    protected boolean restartAdbServer() {
        bridgeMtx.lock();
        try {
            LOG.warn("Restarting shared ADB server; other devices may be interrupted");
            if (!killAdb()) {
                if (Thread.currentThread().isInterrupted()) {
                    throw new ADBConnectionException("Interrupted while stopping shared ADB server");
                }
                LOG.warn("Shared ADB server was not stopped; continuing emulator recovery");
                return false;
            }
            restartAdb();
            return true;
        } finally {
            bridgeMtx.unlock();
        }
    }

    private void teardown() {
        AndroidDebugBridge.disconnectBridge(5000, TimeUnit.MILLISECONDS);
        AndroidDebugBridge.terminate();
    }

    protected String adbPath() {
        return dev.frostguard.api.platform.PlatformPaths.resolveAdbPath(consolePath);
    }

    private boolean killAdb() {
        try {
            BoundedProcessRunner.ProcessResult result = BoundedProcessRunner.run(
                    new ProcessBuilder(adbPath(), "kill-server")
                            .directory(new File(adbPath()).getParentFile()), Duration.ofSeconds(10));
            if (result.timedOut() || result.exitCode() != 0) {
                LOG.error("ADB kill-server failed: timeout={}, exitCode={}", result.timedOut(), result.exitCode());
                return false;
            }
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            LOG.warn("ADB kill-server interrupted");
            return false;
        } catch (IOException | RuntimeException e) {
            LOG.error("ADB kill-server failed: {}", e.getMessage());
            return false;
        }
    }

    public String getAdbPath()                     { return adbPath(); }
    public String getPublicDeviceSerial(String idx) { return getDeviceSerial(idx); }

    // --- device discovery ---

    protected void waitForBridge() throws InterruptedException {
        for (int i = 0; i < BRIDGE_PROBE_LOOPS; i++) {
            if (bridge != null && bridge.hasInitialDeviceList()) return;
            Thread.sleep(BRIDGE_PROBE_WAIT);
        }
    }

    protected IDevice findDevice(String idx) throws InterruptedException {
        waitForBridge();
        String serial = getDeviceSerial(idx);
        IDevice d = scan(serial);
        if (d != null) return d;

        LOG.info("Device {} not in bridge, connecting", serial);
        if (!adbConnect(serial)) { LOG.warn("Cannot reach {}", serial); return null; }
        for (int i = 0; i < 5; i++) {
            d = scan(serial);
            if (d != null) { LOG.info("Connected {}", serial); return d; }
            Thread.sleep(1000);
        }
        LOG.warn("Device {} still absent after connect", serial);
        return null;
    }

    protected IDevice scan(String serial) {
        if (bridge == null) return null;
        for (IDevice d : bridge.getDevices()) if (serial.equals(d.getSerialNumber())) return d;
        return null;
    }

    private boolean adbConnect(String serial) {
        if (Thread.currentThread().isInterrupted()) return false;
        try {
            String ep = serial.startsWith("emulator-") ? "127.0.0.1:" + serial.substring(9) : serial;
            BoundedProcessRunner.ProcessResult result = BoundedProcessRunner.run(
                    new ProcessBuilder(adbPath(), "connect", ep)
                            .directory(new File(adbPath()).getParentFile()),
                    ADB_CONNECT_TIMEOUT);
            if (result.timedOut()) {
                LOG.error("adb connect to {} did not respond within {} seconds; killed the subprocess",
                        ep, ADB_CONNECT_TIMEOUT.toSeconds());
                return false;
            }
            String output = result.output();
            return result.exitCode() == 0
                    && (output.contains("connected") || output.contains("already connected"));
        } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
          catch (Exception e) { LOG.error("Connect error {}: {}", serial, e.getMessage()); }
        return false;
    }

    private void reconnectOfflineDevice(String idx) throws InterruptedException {
        String serial = getDeviceSerial(idx);
        if (serial == null || !serial.matches("127\\.0\\.0\\.1:[0-9]+")) {
            LOG.warn("Cannot safely reconnect offline ADB target {}", serial);
            return;
        }
        invalidateDeviceCache(idx);
        LOG.warn("Reconnecting offline ADB target {}", serial);
        try {
            BoundedProcessRunner.ProcessResult result = BoundedProcessRunner.run(
                    new ProcessBuilder(adbPath(), "disconnect", serial)
                            .directory(new File(adbPath()).getParentFile()), ADB_CONNECT_TIMEOUT);
            if (result.timedOut()) {
                LOG.warn("ADB disconnect timed out for {}", serial);
                return;
            }
            adbConnect(serial);
        } catch (IOException e) {
            LOG.warn("ADB disconnect failed for {}: {}", serial, e.getMessage());
        }
    }

    private EmulatorStopCycle.Probe probeAdbState(String idx) throws InterruptedException {
        String serial = getDeviceSerial(idx);
        String[] endpoint = serial.split(":", 2);
        if (endpoint.length != 2 || !"127.0.0.1".equals(endpoint[0])) {
            return EmulatorStopCycle.Probe.UNKNOWN;
        }
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(endpoint[0], Integer.parseInt(endpoint[1])), 500);
        } catch (ConnectException failure) {
            return EmulatorStopCycle.Probe.STOPPED;
        } catch (SocketTimeoutException failure) {
            return EmulatorStopCycle.Probe.UNKNOWN;
        } catch (IOException | NumberFormatException failure) {
            return EmulatorStopCycle.Probe.UNKNOWN;
        }
        try {
            BoundedProcessRunner.ProcessResult connection = BoundedProcessRunner.run(
                    new ProcessBuilder(adbPath(), "connect", serial), Duration.ofSeconds(2));
            if (connection.timedOut() || connection.exitCode() != 0
                    || !connection.output().toLowerCase(Locale.ROOT).contains("connected")) {
                return EmulatorStopCycle.Probe.UNKNOWN;
            }
            BoundedProcessRunner.ProcessResult state = BoundedProcessRunner.run(
                    new ProcessBuilder(adbPath(), "-s", serial, "get-state"), Duration.ofSeconds(2));
            return !state.timedOut() && state.exitCode() == 0
                    && "device".equals(state.output().trim())
                    ? EmulatorStopCycle.Probe.RUNNING
                    : EmulatorStopCycle.Probe.UNKNOWN;
        } catch (IOException failure) {
            return EmulatorStopCycle.Probe.UNKNOWN;
        }
    }

    private EmulatorStopCycle.CommandOutcome adbPowerOff(String idx) throws InterruptedException {
        String serial = getDeviceSerial(idx);
        try {
            BoundedProcessRunner.ProcessResult result = BoundedProcessRunner.run(
                    new ProcessBuilder(adbPath(), "-s", serial, "shell", "reboot", "-p"),
                    Duration.ofSeconds(10));
            return new EmulatorStopCycle.CommandOutcome(
                    !result.timedOut() && result.exitCode() == 0,
                    "serial=" + serial + ", exitCode=" + result.exitCode()
                            + ", timedOut=" + result.timedOut());
        } catch (IOException failure) {
            return EmulatorStopCycle.CommandOutcome.failure(
                    "serial=" + serial + ", error=" + failure.getClass().getSimpleName());
        }
    }

    // --- caching ---

    protected IDevice getCachedDevice(String idx) throws InterruptedException {
        long now = System.currentTimeMillis();
        IDevice d = devCache.get(idx); Long ts = devExpiry.get(idx);
        if (d != null && ts != null && now - ts < 30_000 && d.isOnline()) return d;
        d = findDevice(idx);
        if (d != null) { devCache.put(idx, d); devExpiry.put(idx, now); }
        return d;
    }

    protected void invalidateDeviceCache(String idx) { devCache.remove(idx); devExpiry.remove(idx); }

    protected boolean isRunningCached(String idx) {
        long now = System.currentTimeMillis();
        Boolean v = runCache.get(idx); Long ts = runExpiry.get(idx);
        if (v != null && ts != null && now - ts < 5_000) return v;
        boolean live = isRunning(idx);
        runCache.put(idx, live); runExpiry.put(idx, now);
        return live;
    }

    protected void invalidateRunningStatusCache(String idx) { runCache.remove(idx); runExpiry.remove(idx); }
    public void invalidateAllCaches(String idx) { invalidateDeviceCache(idx); invalidateRunningStatusCache(idx); }

    // --- 3-phase retry ---

    protected <T> T withRetries(String idx, Function<IDevice, T> action, String tag) {
        if (!isRunning(idx)) LOG.warn("Device {} appears offline before {} — will attempt retries", idx, tag);

        // Phase 1: standard retries
        T result = retryLoop(idx, action, tag, "");
        if (result != null) return result;

        // An offline transport may outlive its emulator; restart the shared server only
        // after targeted recovery and ordinary retries have failed.
        if (Thread.currentThread().isInterrupted())
            throw new ADBConnectionException("Interrupted before ADB server recovery for " + tag);
        if (restartAdbServer()) {
            result = retryLoop(idx, action, tag, "post-ADB-restart ");
            if (result != null) return result;
        }

        // Phase 2: emulator restart
        if (Thread.currentThread().isInterrupted())
            throw new ADBConnectionException("Interrupted before recovery for " + tag);
        LOG.warn("Recovering emulator for {} on dev {}", tag, idx);
        try {
            EmulatorStopResult stop = closeEmulator(idx);
            if (!stop.permitsContinuation()) {
                throw new ADBConnectionException("Recovery cannot relaunch emulator " + idx
                        + ": shutdown " + stop.status() + "; " + stop.evidence());
            }
            launchEmulator(idx);
            sleep(15000);
        }
        catch (Exception e) { throw new ADBConnectionException("Recovery failed for " + tag, e); }

        // Phase 3: post-restart retries
        result = retryLoop(idx, action, tag, "post-restart ");
        if (result != null) return result;

        throw new ADBConnectionException("Exhausted retries for " + tag + " on " + idx);
    }

    private <T> T retryLoop(String idx, Function<IDevice, T> action, String tag, String prefix) {
        if (prefix.startsWith("post-")) {
            try {
                if (!waitForAndroidReady(idx)) return null;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new ADBConnectionException("Interrupted while awaiting Android after " + prefix + tag, e);
            }
        }
        boolean verifyReadiness = "installed".equals(tag);
        for (int i = 1; i <= RETRY_CEILING; i++) {
            if (Thread.currentThread().isInterrupted())
                throw new ADBConnectionException("Interrupted during " + prefix + tag);
            try {
                IDevice d = findDevice(idx);
                if (d == null) { if (i == RETRY_CEILING / 2) restartAdb(); sleep(INTER_RETRY_MS / 2); continue; }
                if (!d.isOnline()) {
                    if (i == RETRY_CEILING / 2) {
                        reconnectOfflineDevice(idx);
                        verifyReadiness = true;
                    }
                    sleep(2000);
                    continue;
                }
                if (verifyReadiness && !waitForAndroidReady(idx)) return null;
                return action.apply(d);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new ADBConnectionException("Interrupted during " + prefix + tag, e);
            } catch (Exception e) {
                LOG.warn("{}Attempt {}/{} for {}: {}", prefix, i, RETRY_CEILING, tag, e.getMessage());
                if (i >= RETRY_CEILING - 2) { try { restartAdb(); } catch (Exception ignored) {} sleep(INTER_RETRY_MS); }
                else sleep(INTER_RETRY_MS / 2);
            }
        }
        return null;
    }

    private boolean waitForAndroidReady(String idx) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.MINUTES.toNanos(2);
        while (System.nanoTime() < deadline) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedException("Android readiness interrupted");
            IDevice device = findDevice(idx);
            if (device != null && device.isOnline()) {
                try {
                    CollectingOutputReceiver receiver = new CollectingOutputReceiver();
                    device.executeShellCommand("getprop sys.boot_completed", receiver, 5, TimeUnit.SECONDS);
                    if ("1".equals(receiver.getOutput().trim())) return true;
                } catch (Exception e) {
                    LOG.debug("Android readiness probe failed for {}: {}", idx, e.getMessage());
                }
            }
            Thread.sleep(2000);
        }
        LOG.warn("Android readiness was not confirmed for emulator {} within two minutes", idx);
        return false;
    }

    // --- ADB health check ---

    public boolean performAdbHealthCheck(String idx) {
        LOG.info("ADB health check for dev {}", idx);
        if (probe(idx)) return true;

        LOG.warn("Failed — restarting bridge");
        try { restartAdb(); Thread.sleep(3000); } catch (InterruptedException e) { Thread.currentThread().interrupt(); return false; }
        if (probe(idx)) return true;

        LOG.warn("Still failing — kill-server + restart");
        try { killAdb(); Thread.sleep(2000); restartAdb(); Thread.sleep(3000); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); return false; }
        return probe(idx);
    }

    private boolean probe(String idx) {
        try {
            invalidateDeviceCache(idx);
            IDevice d = findDevice(idx);
            if (d == null || !d.isOnline()) return false;
            CollectingOutputReceiver r = new CollectingOutputReceiver();
            d.executeShellCommand("echo adb_ok", r, 5000, TimeUnit.MILLISECONDS);
            return r.getOutput().trim().contains("adb_ok");
        } catch (Exception e) { return false; }
    }

    // --- screen capture ---

    public RawImageData captureScreenshot(String idx) {
        return captureScreenshot(idx, false);
    }

    /** A single diagnostic capture using only a device already known to the ADB bridge. */
    public RawImageData captureConnectedScreenshot(String idx) {
        return captureScreenshot(idx, true);
    }

    private RawImageData captureScreenshot(String idx, boolean connectedOnly) {
        String serial = getDeviceSerial(idx);
        if (serial == null) throw new ADBConnectionException("No serial for dev " + idx);
        ByteArrayOutputStream buf = new ByteArrayOutputStream(720 * 1280 * 4 + 64);
        try {
            IDevice d = connectedOnly ? (bridge == null ? null : scan(serial)) : getCachedDevice(idx);
            if (d == null || !d.isOnline()) {
                throw new ADBConnectionException("Device is offline");
            }
            d.executeShellCommand("screencap", new CollectingOutputReceiver() {
                @Override public void addOutput(byte[] data, int off, int len) { buf.write(data, off, len); }
            }, 2000, TimeUnit.MILLISECONDS);
            byte[] raw = buf.toByteArray();
            if (raw.length < 12) throw new RuntimeException("screencap too small");
            int w = le32(raw, 0), h = le32(raw, 4), fmt = le32(raw, 8);
            int bitsPerPixel = (fmt == 1) ? 32 : 16;
            int bytesPerPixel = bitsPerPixel / 8;
            int headerLength = raw.length - (w * h * bytesPerPixel);
            if (headerLength < 12 || headerLength > 64) {
                headerLength = 12;
            }
            byte[] px = new byte[raw.length - headerLength];
            System.arraycopy(raw, headerLength, px, 0, px.length);
            RawImageData frame = RawImageData.capture(px, w, h, bitsPerPixel);
            lastFrame.put(idx, frame);
            return frame;
        } catch (Exception e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            throw new RuntimeException(captureFailureMessage(idx, serial, buf.size(), e), e);
        }
    }

    static String captureFailureMessage(String idx, String serial, int receivedBytes, Exception failure) {
        String timeout = failure instanceof com.android.ddmlib.TimeoutException
                ? "commandTimeoutMs=2000"
                : "commandTimeoutMs=2000 (not reached or not identified as timeout)";
        return "ADB screencap failed; emulator=" + idx
                + "; serial=" + serial
                + "; command=screencap"
                + "; " + timeout
                + "; receivedBytes=" + receivedBytes
                + "; exitDetail=ddmlib shell capture exposes no process exit code"
                + "; cause=" + failure.getClass().getSimpleName() + ": "
                + Objects.requireNonNullElse(failure.getMessage(), "no message");
    }

    private static int le32(byte[] b, int o) {
        return (b[o]&0xFF) | ((b[o+1]&0xFF)<<8) | ((b[o+2]&0xFF)<<16) | ((b[o+3]&0xFF)<<24);
    }

    // --- input ---

    // Package-private on purpose: only EmulatorController (same package) may
    // dispatch physical taps, and it is itself restricted to the shared input
    // layer by the repository-wide TapInputArchitectureTest rules.
    boolean touchArea(String idx, PointData a, PointData b)                    { return tap(idx, a, b, 1, 0); }
    boolean touchArea(String idx, PointData a, PointData b, int n, int delMs) { return tap(idx, a, b, n, delMs); }

    private boolean tap(String idx, PointData c1, PointData c2, int reps, int delMs) {
        return withRetries(idx, dev -> {
            Random rng = new Random();
            int x0 = Math.min(c1.getX(), c2.getX()), x1 = Math.max(c1.getX(), c2.getX());
            int y0 = Math.min(c1.getY(), c2.getY()), y1 = Math.max(c1.getY(), c2.getY());
            for (int t = 0; t < reps; t++) {
                int tx = x0 + rng.nextInt(Math.max(1, x1 - x0 + 1));
                int ty = y0 + rng.nextInt(Math.max(1, y1 - y0 + 1));
                try { dev.executeShellCommand("input tap " + tx + " " + ty, new NullOutputReceiver()); Thread.sleep(delMs); }
                catch (Exception e) { throw new RuntimeException(e); }
            }
            return Boolean.TRUE;
        }, "tap");
    }

    public void swipe(String idx, PointData from, PointData to) {
        swipe(idx, from, to, null);
    }

    public void swipe(String idx, PointData from, PointData to, int durationMs) {
        if (durationMs <= 0) {
            throw new IllegalArgumentException("Swipe duration must be positive");
        }
        swipe(idx, from, to, Integer.valueOf(durationMs));
    }

    private void swipe(String idx, PointData from, PointData to, Integer durationMs) {
        withRetries(idx, dev -> {
            try { dev.executeShellCommand(swipeCommand(from, to, durationMs), new NullOutputReceiver()); }
            catch (Exception e) { throw new RuntimeException(e); }
            return Boolean.TRUE;
        }, "swipe");
    }

    static String swipeCommand(PointData from, PointData to, Integer durationMs) {
        String command = "input swipe " + from.getX() + " " + from.getY()
                + " " + to.getX() + " " + to.getY();
        return durationMs == null ? command : command + " " + durationMs;
    }

    public void pressBackButton(String idx) {
        withRetries(idx, dev -> {
            try { dev.executeShellCommand("input keyevent KEYCODE_BACK", new NullOutputReceiver()); }
            catch (Exception e) { throw new RuntimeException(e); }
            return Boolean.TRUE;
        }, "back");
    }

    public void writeText(String idx, String text) {
        withRetries(idx, dev -> {
            try { dev.executeShellCommand("input text \"" + esc(text) + "\"", new NullOutputReceiver()); }
            catch (Exception e) { throw new RuntimeException(e); }
            return Boolean.TRUE;
        }, "text");
    }

    public void clearText(String idx, int n) {
        withRetries(idx, dev -> {
            try { for (int c = 0; c < n; c++) { dev.executeShellCommand("input keyevent KEYCODE_DEL", new NullOutputReceiver()); Thread.sleep(50); } }
            catch (Exception e) { throw new RuntimeException(e); }
            return Boolean.TRUE;
        }, "clear");
    }

    private String esc(String s) {
        if (s == null || s.isEmpty()) return "";
        return s.replace(" ", "%s").replace("\"", "\\\"").replace("'", "\\'")
                .replace("$", "\\$").replace("`", "\\`").replace("\\", "\\\\")
                .replace("&", "\\&").replace("|", "\\|").replace(";", "\\;")
                .replace("<", "\\<").replace(">", "\\>").replace("(", "\\(").replace(")", "\\)");
    }

    // --- app management ---

    public boolean isAppInstalled(String idx, String pkg) {
        return withRetries(idx, dev -> {
            try {
                StringBuilder out = new StringBuilder();
                dev.executeShellCommand("pm list packages | grep " + pkg, new IShellOutputReceiver() {
                    public void addOutput(byte[] d, int o, int l) { out.append(new String(d, o, l)); }
                    public void flush() {} public boolean isCancelled() { return false; }
                });
                return !out.toString().trim().isEmpty();
            } catch (Exception e) { throw new RuntimeException(e); }
        }, "installed");
    }

    public boolean isPackageRunning(String idx, String pkg) {
        return withRetries(idx, dev -> {
            try {
                for (String cmd : List.of("dumpsys window windows", "dumpsys window displays",
                        "dumpsys window", "dumpsys activity activities")) {
                    CollectingOutputReceiver r = new CollectingOutputReceiver();
                    dev.executeShellCommand(cmd, r, 5, TimeUnit.SECONDS);
                    for (String line : r.getOutput().split("\\r?\\n")) {
                        String t = line.trim();
                        boolean win = cmd.contains("window"), act = cmd.contains("activity");
                        if (win && (t.contains("mCurrentFocus") || t.contains("mFocusedApp")) && t.contains(pkg + "/")) return true;
                        if (act && t.contains("mResumedActivity") && t.contains(pkg + "/")) return true;
                    }
                }
                return false;
            } catch (Exception e) { throw new RuntimeException(e); }
        }, "running");
    }

    public void launchApp(String idx, String pkg) {
        withRetries(idx, dev -> {
            try { dev.executeShellCommand("monkey -p " + pkg + " -c android.intent.category.LAUNCHER 1", new NullOutputReceiver()); LOG.info("Launched {} on {}", pkg, idx); }
            catch (Exception e) { throw new RuntimeException(e); }
            return Boolean.TRUE;
        }, "launch");
    }

    public void forceStopApp(String idx, String pkg) {
        try {
            if (probeVendorState(idx) == EmulatorStopCycle.Probe.STOPPED) {
                LOG.info("Skipping force-stop for {} on stopped emulator {}", pkg, idx);
                return;
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new ADBConnectionException("Interrupted while checking emulator state before force-stop", interrupted);
        }
        withRetries(idx, dev -> {
            try {
                dev.executeShellCommand("am force-stop " + pkg, new NullOutputReceiver());
                LOG.info("Force-stopped {} on {}", pkg, idx);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
            return Boolean.TRUE;
        }, "force-stop");
    }

    public void sendGameToBackground(String idx) {
        withRetries(idx, dev -> {
            try { dev.executeShellCommand("input keyevent KEYCODE_HOME", new NullOutputReceiver()); }
            catch (Exception e) { throw new RuntimeException(e); }
            return Boolean.TRUE;
        }, "home");
    }

    // --- OCR ---

    public String readText(String idx, PointData a, PointData b) throws IOException, OcrException {
        return readText(idx, a, b, null, false);
    }

    public String readText(String idx, PointData a, PointData b, OcrSettingsData cfg) throws IOException, OcrException {
        return readText(idx, a, b, cfg, false);
    }

    public String readText(String idx, PointData a, PointData b, OcrSettingsData cfg, boolean reuseFrame) throws IOException, OcrException {
        RawImageData scr = selectFrame(lastFrame, idx, reuseFrame, () -> captureScreenshot(idx));
        if (scr == null) throw new IOException("Capture null");
        String lang = (EmulatorController.GAME == GameVersionEnum.CHINA) ? "eng+chi_sim" : "eng";
        if (cfg == null) {
            return OcrEngine.recognizeText(scr, a, b, lang);
        }
        return OcrEngine.recognizeText(scr, a, b, cfg);
    }

    static RawImageData selectFrame(Map<String, RawImageData> frames, String idx,
            boolean reuseFrame, Supplier<RawImageData> capture) {
        RawImageData cached = reuseFrame ? frames.get(idx) : null;
        return cached != null ? cached : capture.get();
    }

    protected int getColorComponent(RawImage img, int base, int bit) {
        return bit == -1 ? 0 : img.data[base + (bit / 8)] & 0xFF;
    }

    private static void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }
}
