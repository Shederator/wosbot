package dev.frostguard.engine.error;

/** A task visit failed after the task already chose its next execution time. */
public class TaskVisitIncompleteException extends IllegalStateException {
    public TaskVisitIncompleteException(String message, Throwable cause) {
        super(message, cause);
    }
}
