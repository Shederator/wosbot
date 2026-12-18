package dev.frostguard.vision.ocr;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import dev.frostguard.api.domain.PointData;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Runs the production OCR retry loop on a simulated clock with a fixed cost per read. */
class OcrRetryPacingTest {

    @Test
    void fastReadsStillGiveALateTextTimeToAppear() {
        assertEquals("00:11:33", new Scenario(20, 1_300).read());
    }

    @Test
    void slowReadsKeepTheConfiguredPause() {
        Scenario scenario = new Scenario(600, Long.MAX_VALUE);

        assertNull(scenario.read());
        assertEquals(List.of(200L, 200L), scenario.pauses);
    }

    private static final class Scenario extends ResilientOcrExecutor<String> {
        private final List<Long> pauses = new ArrayList<>();
        private final long[] clock;

        private Scenario(long readMillis, long textVisibleAt) {
            this(readMillis, textVisibleAt, new long[1]);
        }

        private Scenario(long readMillis, long textVisibleAt, long[] clock) {
            super((config, topLeft, bottomRight) -> {
                String text = clock[0] >= textVisibleAt ? "00:11:33" : "";
                clock[0] += readMillis;
                return text;
            });
            this.clock = clock;
        }

        private String read() {
            return attemptRecognition(new PointData(0, 0), new PointData(10, 10), 3, 200L, null,
                    text -> !text.isBlank(), text -> text);
        }

        @Override
        void pause(long millis) {
            pauses.add(millis);
            clock[0] += millis;
        }

        @Override
        long monotonicMillis() {
            return clock[0];
        }
    }
}
