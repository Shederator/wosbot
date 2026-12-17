package dev.frostguard.update;

public final class UpdatePendingException extends UpdateException {
    public UpdatePendingException(String version) {
        super("Frostguard " + version + " is available for Windows. The macOS update is pending.");
    }
}
