package dev.frostguard.tasks.combat;

import dev.frostguard.api.configs.TemplatesEnum;
import dev.frostguard.api.domain.ImageSearchResultData;

import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

final class PolarRallyTransition {
    private static final int OBSERVATIONS = 6;

    enum Screen {
        HOLD_DIALOG, FORMATION, WORLD, QUEUE_FULL, SAME_TARGET, CONFIRMATION, BEAR_PROTECTED, UNKNOWN
    }

    record Observation(Screen screen, ImageSearchResultData button) {
    }

    private PolarRallyTransition() {
    }

    static Observation classify(Function<TemplatesEnum, ImageSearchResultData> match) {
        if (match.apply(TemplatesEnum.RALLY_MARCH_QUEUE_FULL).isFound()) {
            return new Observation(Screen.QUEUE_FULL, null);
        }
        if (match.apply(TemplatesEnum.TROOPS_ALREADY_MARCHING).isFound()) {
            return new Observation(Screen.SAME_TARGET, null);
        }
        if (match.apply(TemplatesEnum.DEPLOY_CONFIRMATION_DIALOG).isFound()) {
            return new Observation(Screen.CONFIRMATION, null);
        }
        ImageSearchResultData hold = match.apply(TemplatesEnum.RALLY_HOLD_BUTTON);
        if (hold.isFound()) {
            return new Observation(Screen.HOLD_DIALOG, hold);
        }
        ImageSearchResultData deploy = match.apply(TemplatesEnum.DEPLOY_BUTTON);
        if (match.apply(TemplatesEnum.RALLY_EQUALIZE_BUTTON).isFound()
                || match.apply(TemplatesEnum.RALLY_TROOP_TRAINING_BUTTON).isFound()) {
            return new Observation(Screen.FORMATION, deploy.isFound() ? deploy : null);
        }
        if (!deploy.isFound() && match.apply(TemplatesEnum.GAME_HOME_WORLD).isFound()) {
            return new Observation(Screen.WORLD, null);
        }
        return new Observation(Screen.UNKNOWN, null);
    }

    static Observation await(Screen source, Screen target, Supplier<Observation> observe,
                             Runnable waitForFrame, Predicate<ImageSearchResultData> retry) {
        Observation current = new Observation(Screen.UNKNOWN, null);
        for (int window = 0; window < 2; window++) {
            int consecutiveSource = 0;
            for (int attempt = 0; attempt < OBSERVATIONS; attempt++) {
                waitForFrame.run();
                current = observe.get();
                if (current.screen() == target || isBlocking(current.screen())) {
                    return current;
                }
                consecutiveSource = current.screen() == source && current.button() != null
                        ? consecutiveSource + 1 : 0;
            }
            if (window == 0 && consecutiveSource >= 2) {
                if (!retry.test(current.button())) {
                    return new Observation(Screen.BEAR_PROTECTED, null);
                }
            } else {
                break;
            }
        }
        return current;
    }

    private static boolean isBlocking(Screen screen) {
        return screen == Screen.QUEUE_FULL || screen == Screen.SAME_TARGET || screen == Screen.CONFIRMATION;
    }
}
