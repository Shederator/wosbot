package dev.frostguard.update;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MacInstallerHandoffTest {
    @TempDir
    Path temp;

    @Test
    void opensInstallerAfterAuthorizationAndDoesNotRelaunchBeforeInstallation() throws Exception {
        Path installer = Files.writeString(temp.resolve("update.pkg"), "installer");
        Path launcher = Files.writeString(temp.resolve("Frostguard"), "launcher");
        Path workspace = Files.createDirectory(temp.resolve("workspace"));
        Path marker = temp.resolve("opened");
        Path bin = Files.createDirectory(temp.resolve("bin"));
        Path open = Files.writeString(bin.resolve("open"), "#!/bin/bash\nprintf '%s' \"$1\" > \"$MARKER\"\n");
        assertTrue(open.toFile().setExecutable(true));
        AtomicReference<Process> process = new AtomicReference<>();
        MacInstallerHandoff handoff = new MacInstallerHandoff((command, environment) -> {
            ProcessBuilder builder = new ProcessBuilder(command);
            builder.environment().putAll(environment);
            builder.environment().put("PATH", bin + ":/usr/bin:/bin");
            builder.environment().put("MARKER", marker.toString());
            process.set(builder.start());
        });
        InstallerHandoff.HandoffSession session = handoff.stage(installer, 99999999, launcher, workspace);
        assertFalse(Files.exists(marker));
        session.authorize();
        assertTrue(process.get().waitFor(5, TimeUnit.SECONDS));
        assertEquals(0, process.get().exitValue());
        assertEquals(installer.toAbsolutePath().toString(), Files.readString(marker));
    }
}
