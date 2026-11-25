package dev.frostguard.engine.emulator.instance;

import dev.frostguard.api.configs.CaptureMethodEnum;
import dev.frostguard.api.domain.PointData;
import dev.frostguard.api.domain.RawImageData;
import dev.frostguard.engine.emulator.EmulatorInstance;
import dev.frostguard.engine.emulator.capture.AdbScreenCapture;
import dev.frostguard.engine.emulator.capture.CaptureResult;
import dev.frostguard.engine.emulator.capture.ScreenCapture;
import dev.frostguard.engine.emulator.capture.ScreenCaptureException;
import dev.frostguard.engine.emulator.capture.mumu.MuMuNemuScreenCapture;
import dev.frostguard.engine.emulator.capture.mumu.NemuTouchInput;
import dev.frostguard.engine.error.ADBConnectionException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Controls MuMu Player emulator instances through the {@code MuMuManager.exe}
 * CLI.  Handles lifecycle operations (boot / shutdown) and ADB serial
 * resolution using MuMu's port-mapping convention.
 */
public class MuMuEmulatorInstance extends EmulatorInstance {

    private static final Logger log = LoggerFactory.getLogger(MuMuEmulatorInstance.class);

    private static final int ADB_BASE_PORT = 16384;
    private static final int ADB_PORT_STRIDE = 32;
    private final MuMuManagerClient manager;
    // The monitor probes every few seconds; report each distinct probe problem once per instance.
    private final ConcurrentHashMap<String, String> probeProblems = new ConcurrentHashMap<>();

    private final ConcurrentHashMap<String, ScreenCapture> captureBackends = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, String> effectiveCaptureBackends = new ConcurrentHashMap<>();
    private final CaptureMethodEnum captureMethod;
    private final boolean nativeTouchEnabled;
    private final ConcurrentHashMap<String, String> effectiveInputBackends = new ConcurrentHashMap<>();
    // Instances this process stopped; native sessions are not recreated until they are launched again.
    private final Set<String> stoppedInstances = ConcurrentHashMap.newKeySet();

    public MuMuEmulatorInstance(String executablePath) {
        this(executablePath, CaptureMethodEnum.ADB);
    }

    public MuMuEmulatorInstance(String executablePath, CaptureMethodEnum captureMethod) {
        this(executablePath, captureMethod, false);
    }

    public MuMuEmulatorInstance(String executablePath, CaptureMethodEnum captureMethod, boolean nativeTouchEnabled) {
        this(executablePath, new MuMuManagerClient(Path.of(executablePath)), captureMethod, nativeTouchEnabled);
    }

    MuMuEmulatorInstance(String executablePath, MuMuManagerClient manager) {
        this(executablePath, manager, CaptureMethodEnum.ADB, false);
    }

    MuMuEmulatorInstance(String executablePath, MuMuManagerClient manager,
                         CaptureMethodEnum captureMethod, boolean nativeTouchEnabled) {
        super(executablePath);
        this.manager = Objects.requireNonNull(manager, "manager");
        this.captureMethod = Objects.requireNonNull(captureMethod, "captureMethod");
        this.nativeTouchEnabled = nativeTouchEnabled;
    }

    /**
     * MuMu ADB port formula: {@code 16384 + index × 32}.
     */
    @Override
    protected String getDeviceSerial(String identifier) {
        int idx = Integer.parseInt(identifier);
        return "127.0.0.1:" + (ADB_BASE_PORT + idx * ADB_PORT_STRIDE);
    }

    @Override
    public RawImageData captureScreenshot(String idx) {
        if (captureMethod == CaptureMethodEnum.ADB || stoppedInstances.contains(idx)) {
            return captureAdbScreenshot(idx);
        }
        ScreenCapture capture = captureBackends.computeIfAbsent(idx, this::createCaptureBackend);
        try {
            CaptureResult result = capture.capture(idx);
            String previous = effectiveCaptureBackends.put(idx, result.backend());
            if (!result.backend().equals(previous)) {
                log.info("Screenshot backend for instance {}: {} (requested={})",
                        idx, result.backend(), captureMethod.name());
            }
            RawImageData frame = result.image();
            recordLastFrame(idx, frame);
            return frame;
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            throw ADBConnectionException.forDevice(getDeviceSerial(idx), "Capture interrupted", ie);
        } catch (ScreenCaptureException failure) {
            throw ADBConnectionException.forDevice(getDeviceSerial(idx), "Capture failed: " + failure.getMessage(), failure);
        }
    }

    protected RawImageData captureAdbScreenshot(String instanceId) {
        return super.captureScreenshot(instanceId);
    }

    protected ScreenCapture createCaptureBackend(String instanceId) {
        return new MuMuNemuScreenCapture(Paths.get(consolePath), instanceId,
                new AdbScreenCapture(this::captureAdbScreenshot));
    }

    @Override
    protected boolean tryNativeTouch(String instance, PointData from, PointData to, int durationMs) {
        if (Thread.currentThread().isInterrupted()) {
            throw ADBConnectionException.forDevice(getDeviceSerial(instance), "Touch cancelled");
        }
        boolean nativeUsed = false;
        if (nativeTouchEnabled && !stoppedInstances.contains(instance)) {
            ScreenCapture capture = captureBackends.computeIfAbsent(instance, this::createCaptureBackend);
            ScreenCapture primary = capture instanceof MuMuNemuScreenCapture composite ? composite.getPrimary() : capture;
            if (primary instanceof NemuTouchInput touch) {
                try {
                    nativeUsed = touch.tryTouch(instance, from.getX(), from.getY(), to.getX(), to.getY(), durationMs);
                } catch (InterruptedException cancelled) {
                    Thread.currentThread().interrupt();
                    throw ADBConnectionException.forDevice(getDeviceSerial(instance), "Touch cancelled; not replayed", cancelled);
                } catch (ScreenCaptureException failure) {
                    throw ADBConnectionException.forDevice(getDeviceSerial(instance), failure.getMessage(), failure);
                }
            }
        }
        String effective = nativeUsed ? "mumu_ipc" : "adb";
        if (!effective.equals(effectiveInputBackends.put(instance, effective))) {
            log.info("Touch backend for instance {}: {} (nativeRequested={})", instance, effective, nativeTouchEnabled);
        }
        return nativeUsed;
    }

    @Override
    public void closeCaptureSessions() {
        IllegalStateException failure = null;
        for (var entry : captureBackends.entrySet()) {
            try {
                entry.getValue().close();
                captureBackends.remove(entry.getKey(), entry.getValue());
                effectiveCaptureBackends.remove(entry.getKey());
                effectiveInputBackends.remove(entry.getKey());
            } catch (RuntimeException exception) {
                if (failure == null) {
                    failure = new IllegalStateException("MuMu capture worker cleanup was incomplete");
                }
                failure.addSuppressed(exception);
            }
        }
        if (failure != null) {
            throw failure;
        }
    }

    @Override
    public void launchEmulator(String identifier) {
        executeManagerAction(identifier, true);
        stoppedInstances.remove(identifier);
    }

    @Override
    public void closeEmulator(String identifier) {
        stoppedInstances.add(identifier);
        ScreenCapture sc = captureBackends.remove(identifier);
        effectiveCaptureBackends.remove(identifier);
        effectiveInputBackends.remove(identifier);
        if (sc != null) {
            try {
                sc.close();
            } catch (Exception e) {
                log.debug("Error closing capture backend for instance {}", identifier, e);
            }
        }
        executeManagerAction(identifier, false);
    }

    @Override
    public boolean isRunning(String identifier) {
        try {
            MuMuManagerClient.State state = manager.state(identifier);
            if (state == MuMuManagerClient.State.UNKNOWN) {
                reportProbeProblem(identifier, "state unknown; running is not confirmed", null);
            } else if (probeProblems.remove(identifier) != null) {
                log.info("MuMu state probe for instance {} recovered: {}", identifier, state);
            }
            return state == MuMuManagerClient.State.RUNNING;
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            log.debug("State probe interrupted for MuMu #{}", identifier);
        } catch (IOException ioe) {
            reportProbeProblem(identifier, "cannot query state: " + ioe.getMessage(), ioe);
        }
        return false;
    }

    private void reportProbeProblem(String identifier, String problem, IOException cause) {
        if (problem.equals(probeProblems.put(identifier, problem))) {
            log.debug("MuMu instance {} {} (repeated)", identifier, problem);
            return;
        }
        log.warn("MuMu instance {} {}; treating it as not running", identifier, problem);
        if (cause != null) {
            log.debug("MuMu state probe failure for instance {}", identifier, cause);
        }
    }

    // ── internal helpers ─────────────────────────────────────────────

    private void executeManagerAction(String instanceId, boolean launch) {
        String action = launch ? "launch" : "shutdown";
        try {
            manager.request(instanceId, launch);
            invalidateAllCaches(instanceId);
            log.info("MuMu {} request accepted for instance {}; transition completion is not confirmed",
                    action, instanceId);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("MuMu " + action + " interrupted for instance " + instanceId, ie);
        } catch (IOException ioe) {
            throw new IllegalStateException("MuMu " + action + " failed for instance " + instanceId
                    + ": " + ioe.getMessage(), ioe);
        }
    }

}
