package dev.frostguard.engine.emulator.capture.mumu;

import dev.frostguard.engine.emulator.capture.ScreenCapture;

import java.nio.file.Path;
import java.util.Objects;

/**
 * The native resources of one MuMu instance. Capture and touch are selected independently but share
 * one helper process and command lock, so closing the capture side also ends touch.
 */
public record MuMuSession(ScreenCapture capture, NemuTouchInput touch) implements AutoCloseable {

    public MuMuSession {
        Objects.requireNonNull(capture, "capture");
        Objects.requireNonNull(touch, "touch");
    }

    public static MuMuSession open(Path mumuRoot, String instance, ScreenCapture adbFallback) {
        MuMuNemuProcessCapture worker = new MuMuNemuProcessCapture(mumuRoot, instance);
        return new MuMuSession(new MuMuNemuScreenCapture(worker, adbFallback), worker);
    }

    @Override
    public void close() {
        capture.close();
    }
}
