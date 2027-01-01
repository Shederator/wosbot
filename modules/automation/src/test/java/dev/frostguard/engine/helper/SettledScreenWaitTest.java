package dev.frostguard.engine.helper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.frostguard.api.configs.TemplatesEnum;
import dev.frostguard.api.domain.AccountDescriptor;
import dev.frostguard.api.domain.ImageSearchResultData;
import dev.frostguard.api.domain.RawImageData;
import dev.frostguard.engine.helper.TemplateSearchHelper.ScreenMatch;
import dev.frostguard.engine.helper.TemplateSearchHelper.ScreenTarget;
import java.util.HashMap;
import java.util.Map;
import java.util.function.LongFunction;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Runs the settled-screen wait on a simulated clock with a fixed cost per capture. */
class SettledScreenWaitTest {

    private static final AccountDescriptor PROFILE =
            new AccountDescriptor(999L, "Synthetic search", "review", true, 0L, 0L);
    private static final ScreenTarget POPUP = ScreenTarget.of(TemplatesEnum.RALLY_MARCH_QUEUE_FULL);
    private static final ScreenTarget HOLD = ScreenTarget.of(TemplatesEnum.RALLY_HOLD_BUTTON);
    private static final ScreenTarget DEPLOY = ScreenTarget.of(TemplatesEnum.DEPLOY_BUTTON);
    private static final ScreenTarget WORLD = ScreenTarget.of(TemplatesEnum.GAME_HOME_WORLD);

    @ParameterizedTest
    @ValueSource(longs = {12, 280})
    void lateScreenIsFoundSoonAfterItAppears(long captureMillis) {
        Scenario scenario = new Scenario(captureMillis);
        scenario.show(TemplatesEnum.RALLY_HOLD_BUTTON, at -> at >= 2_700 ? 600 : null);

        assertTrue(scenario.awaitSettled(5_000, HOLD).shows(TemplatesEnum.RALLY_HOLD_BUTTON));
        assertTrue(scenario.now >= 2_700 && scenario.now <= 4_100, "took " + scenario.now + " ms");
    }

    @Test
    void foundScreenIsConfirmedSoonerThanTheUsualCheckInterval() {
        Scenario scenario = new Scenario(12);
        scenario.show(TemplatesEnum.RALLY_HOLD_BUTTON, at -> 600);

        assertTrue(scenario.awaitSettled(5_000, HOLD).isSettled());
        assertTrue(scenario.now >= 100 && scenario.now <= 160, "took " + scenario.now + " ms");
    }

    @ParameterizedTest
    @ValueSource(longs = {12, 280})
    void missingScreenEndsAtTheTimeout(long captureMillis) {
        Scenario scenario = new Scenario(captureMillis);

        assertFalse(scenario.awaitSettled(3_000, HOLD).isSettled());
        assertTrue(scenario.now >= 3_000 && scenario.now <= 3_600, "took " + scenario.now + " ms");
    }

    @Test
    void movingControlIsReportedOnlyAtItsFinalPosition() {
        Scenario scenario = new Scenario(12);
        scenario.show(TemplatesEnum.RALLY_HOLD_BUTTON, at -> (int) Math.max(600, 1_000 - at / 3));

        ScreenMatch match = scenario.awaitSettled(5_000, HOLD);

        assertTrue(match.shows(TemplatesEnum.RALLY_HOLD_BUTTON));
        assertEquals(600, match.hit().getPoint().getY());
    }

    @Test
    void controlThatNeverStopsMovingStaysBounded() {
        Scenario scenario = new Scenario(12);
        scenario.show(TemplatesEnum.RALLY_HOLD_BUTTON, at -> (int) (at % 1_000));

        assertFalse(scenario.awaitSettled(3_000, HOLD).isSettled());
        assertTrue(scenario.now <= 4_000, "took " + scenario.now + " ms");
    }

    @Test
    void earlierTargetWinsWhenBothAreOnTheSameFrame() {
        Scenario scenario = new Scenario(12);
        scenario.show(TemplatesEnum.RALLY_HOLD_BUTTON, at -> 900);
        scenario.show(TemplatesEnum.RALLY_MARCH_QUEUE_FULL, at -> 340);

        assertTrue(scenario.awaitSettled(3_000, POPUP, HOLD).shows(TemplatesEnum.RALLY_MARCH_QUEUE_FULL));
    }

    @Test
    void oldScreenHoldsBackTheNextOneUntilItIsGone() {
        Scenario scenario = new Scenario(12);
        scenario.show(TemplatesEnum.DEPLOY_BUTTON, at -> at < 1_500 ? 1_200 : null);
        scenario.show(TemplatesEnum.GAME_HOME_WORLD, at -> 1_100);

        assertTrue(scenario.awaitSettled(5_000, DEPLOY.leaving(), WORLD).shows(TemplatesEnum.GAME_HOME_WORLD));
        assertTrue(scenario.now >= 1_500, "took " + scenario.now + " ms");
    }

    @Test
    void oldScreenThatStaysIsReportedAsLastSeenButNotSettled() {
        Scenario scenario = new Scenario(12);
        scenario.show(TemplatesEnum.DEPLOY_BUTTON, at -> 1_200);

        ScreenMatch match = scenario.awaitSettled(3_000, DEPLOY.leaving(), WORLD);

        assertFalse(match.isSettled());
        assertFalse(match.shows(TemplatesEnum.DEPLOY_BUTTON));
        assertTrue(match.lastSaw(TemplatesEnum.DEPLOY_BUTTON));
    }

    private static final class Scenario extends TemplateSearchHelper {
        private final Map<TemplatesEnum, LongFunction<Integer>> positions = new HashMap<>();
        private final long captureMillis;
        private long now;
        private long frameAt;

        private Scenario(long captureMillis) {
            super(null, "review", PROFILE);
            this.captureMillis = captureMillis;
        }

        private void show(TemplatesEnum template, LongFunction<Integer> yAt) {
            positions.put(template, yAt);
        }

        @Override
        RawImageData captureFrame() {
            frameAt = now;
            now += captureMillis;
            return null;
        }

        @Override
        ImageSearchResultData matchOnFrame(RawImageData frame, ScreenTarget target) {
            LongFunction<Integer> yAt = positions.get(target.template());
            Integer y = yAt == null ? null : yAt.apply(frameAt);
            return y == null ? ImageSearchResultData.miss() : ImageSearchResultData.hit(360, y, 99.0, 80, 40);
        }

        @Override
        void pause(long millis) {
            now += millis;
        }

        @Override
        long monotonicMillis() {
            return now;
        }
    }
}
