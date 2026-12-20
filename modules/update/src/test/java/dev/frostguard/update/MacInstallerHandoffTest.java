package dev.frostguard.update;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MacInstallerHandoffTest {
    @TempDir
    Path temp;

    @Test
    void stagesAndCancelsAuthorizedHandoff() throws Exception {
        Path installer = Files.writeString(temp.resolve("update.pkg"), "installer");
        Path launcher = Files.writeString(temp.resolve("Frostguard"), "launcher");
        Path workspace = Files.createDirectory(temp.resolve("workspace"));
        AtomicReference<List<String>> command = new AtomicReference<>();
        AtomicReference<Map<String, String>> environment = new AtomicReference<>();
        MacInstallerHandoff handoff = new MacInstallerHandoff((actualCommand, actualEnvironment) -> {
            command.set(actualCommand);
            environment.set(actualEnvironment);
        });

        InstallerHandoff.HandoffSession session = handoff.stage(installer, 42, launcher, workspace);
        assertEquals("/bin/bash", command.get().getFirst());
        assertEquals(installer.toAbsolutePath().normalize().toString(),
                environment.get().get(MacInstallerHandoff.INSTALLER_ENV));
        assertEquals("42", environment.get().get(MacInstallerHandoff.PID_ENV));
        Path token = Path.of(environment.get().get(MacInstallerHandoff.TOKEN_PATH_ENV));
        assertFalse(Files.exists(token));
        session.authorize();
        assertEquals(environment.get().get(MacInstallerHandoff.TOKEN_VALUE_ENV), Files.readString(token));
        session.cancel();
        assertFalse(Files.exists(token));
    }

    @Test
    @EnabledOnOs({ OS.MAC, OS.LINUX })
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
