package dev.frostguard.engine.service;

import dev.frostguard.engine.emulator.EmulatorStopResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.function.Function;

final class TelegramRestartFlow {
    private static final Logger LOG = LoggerFactory.getLogger(TelegramRestartFlow.class);

    private TelegramRestartFlow() { }

    static List<String> restart(List<String> instances, Function<String, EmulatorStopResult> stop, Runnable launch) {
        List<String> unconfirmed = new ArrayList<>();
        for (String instance : new LinkedHashSet<>(instances)) {
            if (instance == null || instance.isBlank()) {
                continue;
            }
            try {
                EmulatorStopResult result = stop.apply(instance);
                if (!result.confirmed()) {
                    unconfirmed.add(instance);
                    LOG.warn("Emulator {} shutdown {}: {}", instance, result.status(), result.evidence());
                }
            } catch (RuntimeException failure) {
                unconfirmed.add(instance);
                LOG.warn("Emulator {} shutdown failed", instance, failure);
            }
        }
        launch.run();
        return unconfirmed;
    }
}
