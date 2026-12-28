package dev.frostguard.engine.emulator.instance;

import dev.frostguard.engine.emulator.EmulatorInstance;
import dev.frostguard.engine.emulator.EmulatorStopCycle;
import dev.frostguard.engine.emulator.BoundedProcessRunner;
import java.time.Duration;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Path;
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
    private final ConcurrentHashMap<String, String> hostProbeProblems = new ConcurrentHashMap<>();

    public MuMuEmulatorInstance(String executablePath) {
        this(executablePath, new MuMuManagerClient(Path.of(executablePath)));
    }

    MuMuEmulatorInstance(String executablePath, MuMuManagerClient manager) {
        super(executablePath);
        this.manager = manager;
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
    public void launchEmulator(String identifier) {
        executeManagerAction(identifier, true);
    }

    @Override
    protected EmulatorStopCycle.CommandOutcome requestVendorStop(String identifier) throws InterruptedException {
        try {
            manager.request(identifier, false);
            invalidateAllCaches(identifier);
            return new EmulatorStopCycle.CommandOutcome(true, "MuMu shutdown request accepted");
        } catch (IOException failure) {
            return EmulatorStopCycle.CommandOutcome.failure("MuMu shutdown failed: " + failure.getMessage());
        }
    }

    @Override
    protected EmulatorStopCycle.Probe probeVendorState(String identifier) throws InterruptedException {
        try {
            return switch (manager.state(identifier)) {
                case RUNNING, STARTING, STOPPING -> EmulatorStopCycle.Probe.RUNNING;
                case STOPPED -> EmulatorStopCycle.Probe.STOPPED;
                case UNKNOWN -> EmulatorStopCycle.Probe.UNKNOWN;
            };
        } catch (IOException failure) {
            return EmulatorStopCycle.Probe.UNKNOWN;
        }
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

    @Override
    protected EmulatorStopCycle.Probe probeHostState(String identifier) throws InterruptedException {
        String script = "$ErrorActionPreference='Stop'; $ProgressPreference='SilentlyContinue'; "
                + "[Console]::OutputEncoding=New-Object System.Text.UTF8Encoding($false); "
                + "$p=Get-CimInstance Win32_Process -Filter 'Name=''MuMuVMMHeadless.exe'''; "
                + "if ($null -eq $p) { exit 0 }; "
                + "$p | ForEach-Object { if ($null -eq $_.CommandLine) { 'FG_NULL_COMMAND_LINE' } "
                + "else { $_.CommandLine } }";
        ProcessBuilder process = new ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive",
                "-Command", script);
        return runHostProbe(process, identifier);
    }

    EmulatorStopCycle.Probe runHostProbe(ProcessBuilder process, String identifier) throws InterruptedException {
        try {
            BoundedProcessRunner.ProcessResult result = BoundedProcessRunner.run(process, Duration.ofSeconds(3));
            if (result.timedOut() || result.exitCode() != 0) {
                return reportHostProbeProblem(identifier, result.timedOut() ? "timeout" : "exit=" + result.exitCode());
            }
            EmulatorStopCycle.Probe state = hostStateFromCommandLines(result.output(), identifier);
            if (state == EmulatorStopCycle.Probe.UNKNOWN) {
                return reportHostProbeProblem(identifier, "unrecognized process output");
            }
            if (hostProbeProblems.remove(identifier) != null) {
                log.info("MuMu host probe for instance {} recovered: {}", identifier, state);
            }
            return state;
        } catch (IOException failure) {
            return reportHostProbeProblem(identifier, failure.getClass().getSimpleName());
        }
    }

    private EmulatorStopCycle.Probe reportHostProbeProblem(String identifier, String problem) {
        if (!problem.equals(hostProbeProblems.put(identifier, problem))) {
            log.warn("MuMu host probe Get-CimInstance Win32_Process for instance {} failed: {}; state=UNKNOWN",
                    identifier, problem);
        }
        return EmulatorStopCycle.Probe.UNKNOWN;
    }

    static EmulatorStopCycle.Probe hostStateFromCommandLines(String output, String identifier) {
        if (output == null || output.isBlank()) {
            return EmulatorStopCycle.Probe.STOPPED;
        }
        Pattern comment = Pattern.compile(
                "--comment\\s+\"?MuMuPlayerGlobal-[^\\s\"]+-(\\d+)(?:\\s|\"|$)",
                Pattern.CASE_INSENSITIVE);
        boolean unknown = false;
        for (String line : output.split("\\R")) {
            if (line.isBlank()) {
                continue;
            }
            var match = comment.matcher(line);
            if (match.find()) {
                if (identifier.equals(match.group(1))) {
                    return EmulatorStopCycle.Probe.RUNNING;
                }
            } else {
                unknown = true;
            }
        }
        return unknown ? EmulatorStopCycle.Probe.UNKNOWN : EmulatorStopCycle.Probe.STOPPED;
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
