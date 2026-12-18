package dev.frostguard.engine.emulator.capture;

import java.io.IOException;

/**
 * Thrown when a screen capture backend fails to acquire or process a frame.
 */
public class ScreenCaptureException extends IOException {

    public ScreenCaptureException(String backend, String message) {
        super(backend + ": " + message);
    }

    public ScreenCaptureException(String backend, String message, Throwable cause) {
        super(backend + ": " + message, cause);
    }
}
