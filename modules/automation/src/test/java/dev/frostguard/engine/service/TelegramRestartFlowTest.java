package dev.frostguard.engine.service;

import dev.frostguard.engine.emulator.EmulatorStopResult;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TelegramRestartFlowTest {
    @Test
    void restartsAfterUnconfirmedStopAndReportsTheAffectedInstance() {
        List<String> events = new ArrayList<>();
        List<String> failures = TelegramRestartFlow.restart(List.of("0", "1", "1"), id -> {
            events.add("stop:" + id);
            return new EmulatorStopResult(id.equals("0") ? EmulatorStopResult.Status.UNCONFIRMED
                    : EmulatorStopResult.Status.CONFIRMED_STOPPED, EmulatorStopResult.Method.NONE, "evidence");
        }, () -> events.add("launch"));
        assertEquals(List.of("stop:0", "stop:1", "launch"), events);
        assertEquals(List.of("0"), failures);
    }
}
