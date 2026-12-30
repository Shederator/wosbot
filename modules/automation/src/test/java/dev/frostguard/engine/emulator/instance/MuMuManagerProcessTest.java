package dev.frostguard.engine.emulator.instance;

import dev.frostguard.engine.emulator.BoundedProcessRunner;
import java.io.IOException;
import dev.frostguard.engine.emulator.EmulatorStopCycle;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.fail;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MuMuManagerProcessTest {

    @TempDir
    Path tempDir;

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void realWindowsHostProbeReturnsAConclusiveState() throws Exception {
        MuMuEmulatorInstance instance = new MuMuEmulatorInstance("dummy") {
            @Override
            protected void initBridge() { }
        };
        EmulatorStopCycle.Probe state = instance.probeHostState("0");
        assertTrue(state == EmulatorStopCycle.Probe.STOPPED || state == EmulatorStopCycle.Probe.RUNNING,
                () -> "Windows host probe returned " + state);
    }

    @Test
    void acceptsRunningStateWhenManagerExits() throws Exception {
        boolean running = readRunningState(
                childProcess("running", tempDir.resolve("normal.pid")), Duration.ofSeconds(5));

        assertTrue(running);
    }

    @Test
    void rejectsStoppedStateWhenManagerExits() throws Exception {
        boolean running = readRunningState(
                childProcess("stopped", tempDir.resolve("stopped.pid")), Duration.ofSeconds(5));

        assertFalse(running);
    }

    @Test
    void hostProbeMatchesOnlyTheRequestedInstance() {
        String output = "MuMuVMMHeadless.exe --comment MuMuPlayerGlobal-12.0-0 --startvm uuid0\n"
                + "MuMuVMMHeadless.exe --comment MuMuPlayerGlobal-12.0-1 --startvm uuid1\n";

        assertEquals(EmulatorStopCycle.Probe.RUNNING,
                MuMuEmulatorInstance.hostStateFromCommandLines(output, "1"));
        assertEquals(EmulatorStopCycle.Probe.STOPPED,
                MuMuEmulatorInstance.hostStateFromCommandLines(output, "2"));
        assertEquals(EmulatorStopCycle.Probe.UNKNOWN,
                MuMuEmulatorInstance.hostStateFromCommandLines("FG_NULL_COMMAND_LINE", "2"));
    }

    @Test
    void malformedWindowsOutputRemainsUnknown() throws Exception {
        MuMuEmulatorInstance instance = new MuMuEmulatorInstance("dummy");
        assertEquals(EmulatorStopCycle.Probe.UNKNOWN,
                instance.runHostProbe(childProcess("malformed", tempDir.resolve("invalid.pid")), "0"));
    }

    @Test
    void hostProcessInterruptionPropagatesAndTerminatesChild() throws Exception {
        MuMuEmulatorInstance instance = new MuMuEmulatorInstance("dummy");
        Path pidFile = tempDir.resolve("host-interrupt.pid");
        AtomicBoolean interrupted = new AtomicBoolean();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Thread worker = new Thread(() -> {
            try {
                instance.runHostProbe(childProcess("hang", pidFile), "0");
            } catch (InterruptedException expected) {
                interrupted.set(true);
            } catch (Throwable unexpected) {
                failure.set(unexpected);
            }
        });
        worker.start();
        long pid = readPid(pidFile);
        worker.interrupt();
        worker.join(2_000);
        assertFalse(worker.isAlive());
        assertTrue(interrupted.get());
        assertNull(failure.get());
        assertProcessExited(pid);
    }

    @Test
    void emptyHostOutputConfirmsNoMatchingProcess() {
        assertEquals(EmulatorStopCycle.Probe.STOPPED,
                MuMuEmulatorInstance.hostStateFromCommandLines("", "0"));
        assertEquals(EmulatorStopCycle.Probe.UNKNOWN,
                MuMuEmulatorInstance.hostStateFromCommandLines("unrecognized output", "0"));
    }

    @Test
    void rejectsRunningTokenFromFailedManagerCommand() throws Exception {
        boolean running = readRunningState(
                childProcess("failed", tempDir.resolve("failed.pid")), Duration.ofSeconds(5));

        assertFalse(running);
    }

    @Test
    void timesOutAndKillsManagerThatKeepsOutputOpen() throws Exception {
        Path pidFile = tempDir.resolve("timeout.pid");
        long startedAt = System.nanoTime();

        boolean running = readRunningState(
                childProcess("hang", pidFile), Duration.ofSeconds(3));

        assertFalse(running);
        assertTrue(Duration.ofNanos(System.nanoTime() - startedAt).compareTo(Duration.ofSeconds(6)) < 0);
        assertProcessExited(readPid(pidFile));
    }

    @Test
    void interruptionKillsManagerAndReturnsControl() throws Exception {
        Path pidFile = tempDir.resolve("interrupt.pid");
        AtomicBoolean interrupted = new AtomicBoolean();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Thread worker = new Thread(() -> {
            try {
                readRunningState(
                        childProcess("hang", pidFile), Duration.ofSeconds(30));
            } catch (InterruptedException expected) {
                interrupted.set(true);
            } catch (Throwable unexpected) {
                failure.set(unexpected);
            }
        });

        worker.start();
        long childPid = readPid(pidFile);
        worker.interrupt();
        worker.join(2_000);

        assertFalse(worker.isAlive());
        assertTrue(interrupted.get());
        assertNull(failure.get());
        assertProcessExited(childPid);
    }

    private boolean readRunningState(ProcessBuilder child, Duration timeout) throws InterruptedException {
        MuMuManagerClient client = new MuMuManagerClient(tempDir, (command, budget) -> {
            if (command.command().get(1).equals("info")) {
                return new BoundedProcessRunner.ProcessResult(0, "unknown cmd: info", false);
            }
            return BoundedProcessRunner.run(child, timeout);
        });
        try {
            return client.state("0") == MuMuManagerClient.State.RUNNING;
        } catch (IOException failure) {
            return false;
        }
    }

    private ProcessBuilder childProcess(String action, Path pidFile) {
        String javaExecutable = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        return new ProcessBuilder(
                javaExecutable,
                "-cp",
                System.getProperty("java.class.path"),
                ChildProcess.class.getName(),
                action,
                pidFile.toString());
    }

    private long readPid(Path pidFile) throws Exception {
        long deadline = System.nanoTime() + Duration.ofSeconds(2).toNanos();
        while (System.nanoTime() < deadline) {
            if (Files.exists(pidFile)) {
                String pid = Files.readString(pidFile).trim();
                if (!pid.isEmpty()) {
                    return Long.parseLong(pid);
                }
            }
            Thread.sleep(20);
        }
        return fail("child process did not publish its PID before the deadline");
    }

    private void assertProcessExited(long pid) throws Exception {
        long deadline = System.nanoTime() + Duration.ofSeconds(2).toNanos();
        while (ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false)
                && System.nanoTime() < deadline) {
            Thread.sleep(20);
        }
        assertFalse(ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false));
    }

    static final class ChildProcess {
        public static void main(String[] args) throws Exception {
            if ("malformed".equals(args[0])) {
                System.out.write(new byte[] {'P', 'r', (byte) 0x82, 'p'});
                return;
            }
            Files.writeString(Path.of(args[1]), Long.toString(ProcessHandle.current().pid()));
            if ("json-stopped".equals(args[0])) {
                System.out.println("{\"error_code\":0,\"is_process_started\":false}");
                return;
            }
            if ("json-malformed".equals(args[0])) {
                System.out.println("{\"error_code\":0}");
                return;
            }
            if ("stopped".equals(args[0])) {
                System.out.println("state=stopped");
                return;
            }
            System.out.println("state=start_finished");
            System.out.flush();
            if ("failed".equals(args[0])) {
                System.exit(7);
            }
            if ("hang".equals(args[0])) {
                Thread.sleep(30_000);
            }
        }
    }
}
