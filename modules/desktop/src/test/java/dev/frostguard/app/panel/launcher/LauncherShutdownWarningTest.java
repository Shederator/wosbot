package dev.frostguard.app.panel.launcher;

import dev.frostguard.app.shared.JavaFxToolkit;
import javafx.application.Platform;
import javafx.stage.Window;
import javafx.scene.control.DialogPane;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LauncherShutdownWarningTest {
    @Test
    void warningCanBeRequestedFromStartStopThread() throws Exception {
        JavaFxToolkit.start();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Thread worker = new Thread(() -> {
            try {
                LauncherActionController.showShutdownWarning(List.of("instance 1"));
            } catch (Throwable problem) {
                failure.set(problem);
            }
        }, "Start-Stop-Thread");
        worker.start();
        worker.join();
        assertNull(failure.get());
        CountDownLatch checked = new CountDownLatch(1);
        AtomicReference<Boolean> shown = new AtomicReference<>(false);
        Platform.runLater(() -> {
            var warnings = Window.getWindows().stream()
                    .filter(window -> window.isShowing() && window.getScene() != null
                            && window.getScene().getRoot() instanceof DialogPane pane
                            && pane.getContentText().contains("instance 1"))
                    .toList();
            shown.set(!warnings.isEmpty());
            warnings.forEach(Window::hide);
            checked.countDown();
        });
        assertTrue(checked.await(10, TimeUnit.SECONDS));
        assertTrue(shown.get(), "warning should be displayed");
    }
}
