package dev.frostguard.engine.helper;

import dev.frostguard.api.domain.AccountDescriptor;
import dev.frostguard.api.domain.ImageSearchResultData;
import dev.frostguard.api.domain.RawImageData;
import dev.frostguard.engine.emulator.EmulatorController;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.function.LongConsumer;
import java.util.function.LongSupplier;

/** The production template search with its waits moved to a simulated clock. */
public final class SimulatedClockTemplateSearch extends TemplateSearchHelper {

    private final Map<RawImageData, Map<ScreenTarget, ImageSearchResultData>> matches = new IdentityHashMap<>();
    private final LongSupplier clock;
    private final LongConsumer advance;

    public SimulatedClockTemplateSearch(EmulatorController controller, AccountDescriptor profile,
                                        LongSupplier clock, LongConsumer advance) {
        super(controller, profile.getEmulatorNumber(), profile);
        this.clock = clock;
        this.advance = advance;
    }

    /** The simulated game repeats identical frames, so each one is matched only once per target. */
    @Override
    ImageSearchResultData matchOnFrame(RawImageData frame, ScreenTarget target) {
        return matches.computeIfAbsent(frame, key -> new HashMap<>())
                .computeIfAbsent(target, key -> super.matchOnFrame(frame, key));
    }

    @Override
    void pause(long millis) {
        advance.accept(millis);
    }

    @Override
    long monotonicMillis() {
        return clock.getAsLong();
    }
}
