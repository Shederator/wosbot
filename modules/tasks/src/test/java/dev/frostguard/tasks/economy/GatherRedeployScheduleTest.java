package dev.frostguard.tasks.economy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;

class GatherRedeployScheduleTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 5, 11, 14, 31);

    @Test
    void usesTheStartOfRunMarchTimerWhenTheEndOfRunReadFails() {
        // 2026-12-05 live: the only gather march had 2h04m45s left and no troops were home,
        // yet Gather rescheduled itself every five minutes.
        LocalDateTime startGather = NOW.plusHours(2).plusMinutes(4).plusSeconds(45);

        assertEquals(startGather, GatherRoutine.earliestKnownRedeploy(null, startGather, NOW.plusMinutes(1)));
    }

    @Test
    void prefersTheFreshEndOfRunRead() {
        LocalDateTime fresh = NOW.plusMinutes(40);

        assertEquals(fresh, GatherRoutine.earliestKnownRedeploy(fresh, NOW.plusHours(2), NOW.plusMinutes(1)));
    }

    @Test
    void fallsBackToAnyMarchSlotAndThenToUnknown() {
        LocalDateTime slot = NOW.plusMinutes(25);

        assertEquals(slot, GatherRoutine.earliestKnownRedeploy(null, null, slot));
        assertNull(GatherRoutine.earliestKnownRedeploy(null, null, null));
    }
}
