package dev.frostguard.tasks.city;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.frostguard.tasks.city.MinisterSlotPlanner.Slot;
import java.time.Instant;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class MinisterSlotPlannerTest {

    private static final Instant NOW = Instant.parse("2026-12-11T13:05:00Z");

    @Test
    void readsSlotRangesInTheFormsTheScreenShows() {
        assertEquals(Optional.of(LocalTime.of(13, 30)), MinisterSlotPlanner.parseStart("13:30-14:00"));
        assertEquals(Optional.of(LocalTime.of(23, 30)), MinisterSlotPlanner.parseStart("23:30-00:00"));
        assertEquals(Optional.of(LocalTime.of(13, 30)),
                MinisterSlotPlanner.parseStart("Successfully reserved: 13:30-14:00"));
        assertEquals(Optional.of(LocalTime.of(9, 0)), MinisterSlotPlanner.parseStart("09.00 - 09.30"));
    }

    @Test
    void rejectsMisreadRangesThatAreNotOneAlignedWindow() {
        assertEquals(Optional.empty(), MinisterSlotPlanner.parseStart("13:30-14:30"));
        assertEquals(Optional.empty(), MinisterSlotPlanner.parseStart("13:35-14:05"));
        assertEquals(Optional.empty(), MinisterSlotPlanner.parseStart("3:30-1:00"));
        assertEquals(Optional.empty(), MinisterSlotPlanner.parseStart("Apply"));
        assertEquals(Optional.empty(), MinisterSlotPlanner.parseStart(null));
    }

    @Test
    void takesTheDateFromTheQuickApplyPopup() {
        assertEquals(Optional.of(Instant.parse("2026-12-12T00:30:00Z")),
                MinisterSlotPlanner.resolve("UTC: 2026/12/12 00:30-01:00", NOW));
    }

    @Test
    void resolvesUndatedRowsToTheirNextOccurrenceAcrossMidnight() {
        assertEquals(Optional.of(Instant.parse("2026-12-11T13:30:00Z")),
                MinisterSlotPlanner.resolve("13:30-14:00", NOW));
        assertEquals(Optional.of(Instant.parse("2026-12-11T13:00:00Z")),
                MinisterSlotPlanner.resolve("13:00-13:30", NOW), "The running window has not ended yet");
        assertEquals(Optional.of(Instant.parse("2026-12-12T00:00:00Z")),
                MinisterSlotPlanner.resolve("00:00-00:30", NOW));
        assertEquals(Optional.of(Instant.parse("2026-12-12T12:30:00Z")),
                MinisterSlotPlanner.resolve("12:30-13:00", NOW), "An ended window belongs to tomorrow");
    }

    @Test
    void choosesTheEarliestFreeSlotAfterTheQueuesFinish() {
        List<Slot> slots = List.of(
                new Slot(Instant.parse("2026-12-11T13:30:00Z"), true),
                new Slot(Instant.parse("2026-12-11T14:00:00Z"), true),
                new Slot(Instant.parse("2026-12-11T15:00:00Z"), false),
                new Slot(Instant.parse("2026-12-11T15:30:00Z"), true));

        assertEquals(Instant.parse("2026-12-11T13:30:00Z"),
                MinisterSlotPlanner.choose(slots, NOW).orElseThrow().start(), "Idle queues take the quick slot");
        assertEquals(Instant.parse("2026-12-11T15:30:00Z"),
                MinisterSlotPlanner.choose(slots, Instant.parse("2026-12-11T14:50:00Z")).orElseThrow().start(),
                "A held slot is skipped for the next free one");
        assertEquals(Instant.parse("2026-12-11T14:00:00Z"),
                MinisterSlotPlanner.choose(slots, Instant.parse("2026-12-11T14:08:00Z")).orElseThrow().start(),
                "Queues freeing up shortly after the start still use most of the window");
    }

    @Test
    void skipsSlotsThatWouldLeaveFreeQueuesIdleForMoreThanAnHour() {
        Instant ready = Instant.parse("2026-12-11T13:05:00Z");
        assertTrue(MinisterSlotPlanner.fits(Instant.parse("2026-12-11T14:00:00Z"), ready));
        assertFalse(MinisterSlotPlanner.fits(Instant.parse("2026-12-11T14:30:00Z"), ready));
        assertEquals(Optional.empty(), MinisterSlotPlanner.choose(
                List.of(new Slot(Instant.parse("2026-12-11T16:00:00Z"), true)), ready),
                "Training at normal speed now beats idling three hours for the bonus");
    }

    @Test
    void recognisesOnlyTheFreeOccupantLabel() {
        assertTrue(MinisterSlotPlanner.isFreeOccupant("None"));
        assertTrue(MinisterSlotPlanner.isFreeOccupant(" none\n"));
        assertFalse(MinisterSlotPlanner.isFreeOccupant(""));
        assertFalse(MinisterSlotPlanner.isFreeOccupant(null));
    }

    @Test
    void detectsTheLocalTimeVariantOfThePopup() {
        assertTrue(MinisterSlotPlanner.showsLocalTime("Local Time: 2026/12/11 08:30-09:00"));
        assertFalse(MinisterSlotPlanner.showsLocalTime("UTC: 2026/12/11 13:30-14:00"));
    }
}
