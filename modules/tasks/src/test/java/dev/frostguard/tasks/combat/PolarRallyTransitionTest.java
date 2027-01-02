package dev.frostguard.tasks.combat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import dev.frostguard.api.domain.PointData;
import dev.frostguard.tasks.combat.PolarRallyTransition.Observation;
import dev.frostguard.tasks.combat.PolarRallyTransition.Screen;
import dev.frostguard.vision.match.OpenCvPatternLocator;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.concurrent.atomic.AtomicInteger;

class PolarRallyTransitionTest {
    @BeforeAll
    static void loadMatcher() throws Exception {
        OpenCvPatternLocator.loadNativeLibrary();
    }

    @Test
    void retriesHoldOnlyWhileTheDialogRemainsAndWaitsForFormation() throws IOException {
        Observation hold = replay("hold-dialog");
        Observation formation = replay("formation");
        assertEquals(Screen.HOLD_DIALOG, hold.screen());
        assertEquals(Screen.FORMATION, formation.screen());

        var retries = new AtomicInteger();
        var result = PolarRallyTransition.await(Screen.HOLD_DIALOG, Screen.FORMATION,
                () -> retries.get() == 0 ? hold : formation, () -> {}, button -> {
                    assertSame(hold.button(), button);
                    retries.incrementAndGet();
                    return true;
                });

        assertEquals(Screen.FORMATION, result.screen());
        assertEquals(1, retries.get());
    }

    @Test
    void verifiesLateWorldWithoutRetryingDeploy() throws IOException {
        Observation formation = replay("formation");
        Observation world = replay("world");
        assertEquals(Screen.WORLD, world.screen());
        var frames = new AtomicInteger();
        var retries = new AtomicInteger();
        var result = PolarRallyTransition.await(Screen.FORMATION, Screen.WORLD,
                () -> frames.incrementAndGet() < 6 ? formation : world, () -> {}, button -> {
                    retries.incrementAndGet();
                    return true;
                });

        assertEquals(Screen.WORLD, result.screen());
        assertEquals(0, retries.get());
    }

    @Test
    void persistentFormationRetriesOnlyOnceAndNeverConfirmsTheRally() throws IOException {
        Observation formation = replay("formation");
        var retries = new AtomicInteger();
        var result = PolarRallyTransition.await(Screen.FORMATION, Screen.WORLD,
                () -> formation, () -> {}, button -> {
                    assertSame(formation.button(), button);
                    retries.incrementAndGet();
                    return true;
                });

        assertEquals(Screen.FORMATION, result.screen());
        assertEquals(1, retries.get());
    }

    @Test
    void unknownScreenAndConfirmationNeverAuthorizeDeployRetry() {
        for (Screen screen : new Screen[]{Screen.UNKNOWN, Screen.CONFIRMATION}) {
            var retries = new AtomicInteger();
            var result = PolarRallyTransition.await(Screen.FORMATION, Screen.WORLD,
                    () -> new Observation(screen, null), () -> {}, button -> {
                        retries.incrementAndGet();
                        return true;
                    });
            assertEquals(screen, result.screen());
            assertEquals(0, retries.get());
        }
    }

    private Observation replay(String name) throws IOException {
        try (var input = getClass().getResourceAsStream("/polarterror/transition-" + name + ".png")) {
            byte[] image = input.readAllBytes();
            return PolarRallyTransition.classify(template -> OpenCvPatternLocator.locatePattern(
                    image, template, new PointData(0, 0), new PointData(720, 1280), 90));
        }
    }
}
