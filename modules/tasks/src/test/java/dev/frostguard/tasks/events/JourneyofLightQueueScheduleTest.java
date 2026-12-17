package dev.frostguard.tasks.events;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;

class JourneyofLightQueueScheduleTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 9, 28, 12, 0);

    @Test
    void incompleteScansUseEarlierTimerThenPoolAfterThirdAttempt() {
        LocalDateTime reset = NOW.plusDays(1);
        assertEquals(NOW.plusMinutes(2), JourneyofLightRoutine.incompleteQueueNext(NOW, NOW.plusMinutes(2), reset, 1));
        assertEquals(NOW.plusMinutes(5), JourneyofLightRoutine.incompleteQueueNext(NOW, NOW.plusHours(6), reset, 2));
        assertEquals(NOW.plusHours(6), JourneyofLightRoutine.incompleteQueueNext(NOW, NOW.plusHours(6), reset, 3));
        assertEquals(reset, JourneyofLightRoutine.incompleteQueueNext(NOW, null, reset, 3));
        assertEquals(reset, JourneyofLightRoutine.incompleteQueueNext(NOW, NOW.minusSeconds(1), reset, 3));
    }
    @Test
    void distinguishesAvailableAndClaimableSlotsFromUnknownText() {
        assertEquals(JourneyofLightRoutine.SlotState.AVAILABLE,
                JourneyofLightRoutine.classifySlot("Employ Expedition Teams"));
        assertEquals(JourneyofLightRoutine.SlotState.CLAIMABLE,
                JourneyofLightRoutine.classifySlot("Claim"));
        assertEquals(JourneyofLightRoutine.SlotState.UNKNOWN,
                JourneyofLightRoutine.classifySlot(""));
    }
}
