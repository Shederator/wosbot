package dev.frostguard.tasks.city;

import static dev.frostguard.api.configs.ConfigurationKeyEnum.CITY_UPGRADE_CONSTRUCTION_LOCK_STRING;
import static dev.frostguard.api.configs.ConfigurationKeyEnum.CITY_UPGRADE_FURNACE_BOOL;
import static dev.frostguard.api.configs.ConfigurationKeyEnum.CITY_UPGRADE_RESERVE_PRODUCTION_BOOL;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.frostguard.api.configs.TemplatesEnum;
import dev.frostguard.api.configs.TpDailyTaskEnum;
import dev.frostguard.api.domain.AccountDescriptor;
import dev.frostguard.api.domain.AreaData;
import dev.frostguard.api.domain.ImageSearchResultData;
import dev.frostguard.api.domain.OcrSettingsData;
import dev.frostguard.api.domain.RawImageData;
import dev.frostguard.api.runtime.WorkspacePaths;
import dev.frostguard.engine.helper.MarchHelper;
import dev.frostguard.engine.helper.NavigationHelper;
import dev.frostguard.engine.helper.TemplateSearchHelper;
import dev.frostguard.engine.nav.SidebarSection;
import dev.frostguard.engine.schedule.LaunchPoint;
import dev.frostguard.vision.match.OpenCvPatternLocator;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class UpgradeBuildingsRoutineTest {

    private static RawImageData buildingEntry;
    private static RawImageData blockedDialog;

    @BeforeAll
    static void loadFrames() throws IOException {
        Files.createDirectories(WorkspacePaths.current().root());
        OpenCvPatternLocator.loadNativeLibrary();
        buildingEntry = loadFrame("furnace-detail-upgrade-20260927.png");
        blockedDialog = loadFrame("barricade-furnace-prerequisite-20261028.png");
    }

    @Test
    void blockedUpgradeSchedulesHalfOfTheReinspectedBusyQueueTime() {
        assertRevisitAfter(new TestRoutine("024500"), Duration.ofMinutes(82));
    }

    @Test
    void blockedUpgradeFallsBackToAnHourWhenTheReinspectedTimerIsUnreadable() {
        TestRoutine routine = new TestRoutine("unreadable");
        assertRevisitAfter(routine, Duration.ofHours(1));
        assertTrue(routine.warnings.stream().anyMatch(message ->
                message.contains("Zero BUSY queues with time information detected. Planning next run for 1 hour")));
    }

    @Test
    void blockedUpgradeDoesNotCountAsAnAttemptOnTheReservedQueue() {
        TestRoutine routine = new TestRoutine("024500");
        AccountDescriptor profile = routine.getProfile();
        profile.setConfig(CITY_UPGRADE_FURNACE_BOOL, "true");
        profile.setConfig(CITY_UPGRADE_RESERVE_PRODUCTION_BOOL, "true");
        LocalDateTime retryAt = LocalDateTime.now().plusMinutes(25).withNano(0);
        var reservation = new ConstructionBlockerRegistry.Reservation(
                Set.of(ConstructionBlockerRegistry.Consumer.LANCER), 2, retryAt);
        profile.setConfig(CITY_UPGRADE_CONSTRUCTION_LOCK_STRING, ConstructionBlockerRegistry.encode(reservation));

        routine.execute();

        // Counting construction on the still-idle queue would select the busy queue's retry instead.
        assertEquals(retryAt, routine.getScheduled());
        assertEquals(reservation, ConstructionBlockerRegistry.reservation(profile).orElseThrow());
        assertOnlyOpenedUpgradeDialog(routine);
    }

    private static void assertRevisitAfter(TestRoutine routine, Duration delay) {
        LocalDateTime before = LocalDateTime.now();
        routine.execute();
        LocalDateTime after = LocalDateTime.now();

        LocalDateTime nextVisit = routine.getScheduled();
        assertNotNull(nextVisit);
        assertFalse(nextVisit.isBefore(before.plus(delay)), () -> "Scheduled too early: " + nextVisit);
        assertFalse(nextVisit.isAfter(after.plus(delay)), () -> "Scheduled too late: " + nextVisit);
        assertOnlyOpenedUpgradeDialog(routine);
    }

    private static void assertOnlyOpenedUpgradeDialog(TestRoutine routine) {
        assertEquals(1, routine.queueTaps);
        assertEquals(1, routine.upgradeTaps);
        assertTrue(routine.reinspectedTimerRead);
    }

    private static RawImageData loadFrame(String name) throws IOException {
        try (InputStream stream = UpgradeBuildingsRoutineTest.class.getResourceAsStream("/city/" + name)) {
            var image = ImageIO.read(Objects.requireNonNull(stream, name));
            int width = image.getWidth();
            int height = image.getHeight();
            int[] colors = image.getRGB(0, 0, width, height, null, 0, width);
            byte[] rgba = new byte[colors.length * 4];
            for (int i = 0; i < colors.length; i++) {
                int color = colors[i];
                int offset = i * 4;
                rgba[offset] = (byte) (color >> 16);
                rgba[offset + 1] = (byte) (color >> 8);
                rgba[offset + 2] = (byte) color;
                rgba[offset + 3] = (byte) (color >> 24);
            }
            return RawImageData.capture(rgba, width, height, 32);
        }
    }

    private static final class TestRoutine extends UpgradeBuildingsRoutine {

        private final String reinspectedTimer;
        private final List<String> warnings = new ArrayList<>();
        private int queueTaps;
        private int upgradeTaps;
        private boolean returnedHome;
        private boolean reinspectedTimerRead;

        private TestRoutine(String reinspectedTimer) {
            super(new AccountDescriptor(428L, "Test", "1", true, 1L, 30L), TpDailyTaskEnum.CITY_UPGRADE_FURNACE);
            this.reinspectedTimer = reinspectedTimer;
            navigationHelper = new NavigationHelper(emuManager, EMULATOR_NUMBER, profile) {
                @Override
                public boolean openSidebarSection(SidebarSection section) {
                    assertEquals(SidebarSection.CITY, section);
                    return true;
                }

                @Override
                public LaunchPoint ensureCorrectScreenLocation(LaunchPoint target, Runnable checkpoint) {
                    returnedHome = true;
                    return LaunchPoint.HOME;
                }
            };
            templateSearchHelper = new TemplateSearchHelper(emuManager, EMULATOR_NUMBER, profile) {
                @Override
                public ImageSearchResultData locatePattern(TemplatesEnum template, SearchConfig config) {
                    return ImageSearchResultData.miss();
                }
            };
            marchHelper = new MarchHelper(emuManager, EMULATOR_NUMBER, stringHelper, profile) {
                @Override
                public void closeLeftMenu() {
                }
            };
        }

        @Override
        RawImageData captureFrame() {
            return queueTaps > upgradeTaps ? buildingEntry : blockedDialog;
        }

        @Override
        String readQueueText(AreaData area, OcrSettingsData preset) {
            if (area.topLeft().getY() == 443) {
                return "Idle";
            }
            if (!returnedHome) {
                return "000400";
            }
            reinspectedTimerRead = true;
            return reinspectedTimer;
        }

        @Override
        ImageSearchResultData locateOnFrame(RawImageData frame, TemplatesEnum template, AreaData area, int threshold) {
            return OpenCvPatternLocator.locatePattern(frame, template.getTemplate(), area.topLeft(), area.bottomRight(), threshold);
        }

        @Override
        public void tapInside(AreaData area) {
            assertEquals(443, area.topLeft().getY());
            queueTaps++;
        }

        @Override
        public boolean tapInside(ImageSearchResultData result) {
            upgradeTaps++;
            return true;
        }

        @Override
        public void logWarning(String message) {
            warnings.add(message);
            super.logWarning(message);
        }

        @Override
        protected void sleepTask(long millis) {
        }
    }
}
