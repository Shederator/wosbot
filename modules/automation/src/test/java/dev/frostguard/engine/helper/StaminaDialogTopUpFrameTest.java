package dev.frostguard.engine.helper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.locks.LockSupport;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import dev.frostguard.api.domain.AccountDescriptor;
import dev.frostguard.api.domain.PointData;
import dev.frostguard.api.domain.RawImageData;
import dev.frostguard.engine.emulator.EmulatorController;
import dev.frostguard.engine.emulator.EmulatorInstance;
import dev.frostguard.engine.input.TapInteractionService;
import dev.frostguard.vision.match.OpenCvPatternLocator;
import dev.frostguard.vision.ocr.ResilientOcrExecutor;

/** Runs the production top-up on live frames of the "Obtain more" dialog; only the device is replaced. */
class StaminaDialogTopUpFrameTest {

    private static final String STAMINA_8_CANS_36 = "/stamina/obtain-more-two-extra-rows-20261230.png";
    private static final String STAMINA_22_CANS_27 = "/stamina/obtain-more-27-cans-20261230.png";
    private static final String STAMINA_9_CANS_199_CLAIM_READY = "/stamina/obtain-more-claim-ready.png";
    private static final String STAMINA_19_NO_CANS = "/stamina/obtain-more-no-cans-20261230.png";
    private static final int ROW_HEIGHT = 142;

    @BeforeAll
    static void loadVision() throws Exception {
        OpenCvPatternLocator.loadNativeLibrary();
    }

    @ParameterizedTest
    @ValueSource(ints = {510, 2100})
    void storedStaminaIsReadInFullAndUsesNoItem(int stamina) throws Exception {
        BufferedImage dialog = image(STAMINA_8_CANS_36);
        // The saved number band was cut out of the screen at (300,240).
        dialog.getGraphics().drawImage(image("/stamina/dialog-" + stamina + ".png"), 300, 240, null);
        Device device = new Device(dialog);

        StaminaTopUpResult result = device.helper().refillFromOpenDialog(stamina, 0);

        assertEquals(StaminaTopUpResult.Status.ALREADY_SUFFICIENT, result.status());
        assertEquals(stamina, result.observedStamina());
        assertEquals(List.of(), device.itemTaps());
    }

    @Test
    void itemBelowOtherRowsIsUsedUntilTheTargetIsConfirmed() throws Exception {
        Device device = new Device(image(STAMINA_8_CANS_36));
        device.afterItemTap = image(STAMINA_22_CANS_27);

        StaminaTopUpResult result = device.helper().refillFromOpenDialog(18, 5);

        assertEquals(StaminaTopUpResult.Status.TOPPED_UP, result.status());
        assertEquals(8, result.observedStamina());
        assertEquals(36, result.itemCount());
        assertEquals(22, result.finalStamina());
        assertEquals(1, device.itemTaps().size());
        assertEquals(664, device.itemTaps().getFirst().getY(), 30);
    }

    @Test
    void itemOneRowHigherIsUsedThere() throws Exception {
        Device device = new Device(withoutTheSecondRow(image(STAMINA_8_CANS_36)));
        device.afterItemTap = image(STAMINA_22_CANS_27);

        StaminaTopUpResult result = device.helper().refillFromOpenDialog(18, 5);

        assertEquals(36, result.itemCount());
        assertEquals(StaminaTopUpResult.Status.TOPPED_UP, result.status());
        assertEquals(664 - ROW_HEIGHT, device.itemTaps().getFirst().getY(), 30);
    }

    @Test
    void reserveIsComparedWithTheCountOfTheItemRow() throws Exception {
        Device device = new Device(image(STAMINA_9_CANS_199_CLAIM_READY));

        StaminaTopUpResult result = device.helper().refillFromOpenDialog(18, 199);

        assertEquals(StaminaTopUpResult.Status.INSUFFICIENT_ITEMS, result.status());
        assertEquals(199, result.itemCount());
        assertEquals(List.of(), device.itemTaps());
    }

    @Test
    void gemOfferInThePlaceOfTheItemIsNeverTapped() throws Exception {
        Device device = new Device(image(STAMINA_19_NO_CANS));

        StaminaTopUpResult result = device.helper().refillFromOpenDialog(200, 0);

        assertEquals(StaminaTopUpResult.uiNotFound().status(), result.status());
        assertEquals(List.of(), device.itemTaps());
    }

    @Test
    void dialogThatIsStillDrawingIsWaitedFor() throws Exception {
        BufferedImage growing = new BufferedImage(720, 1280, BufferedImage.TYPE_INT_RGB);
        growing.getGraphics().drawImage(image(STAMINA_9_CANS_199_CLAIM_READY), 0, -12, null);
        Device device = new Device(image(STAMINA_9_CANS_199_CLAIM_READY));
        device.firstFrames.add(new BufferedImage(720, 1280, BufferedImage.TYPE_INT_RGB));
        device.firstFrames.add(growing);

        StaminaTopUpResult result = device.helper().refillFromOpenDialog(18, 199);

        assertEquals(199, result.itemCount());
        assertEquals(9, result.observedStamina());
        assertTrue(device.firstFrames.isEmpty());
    }

    @Test
    void rowFirstSeenAfterTheTimeIsUpStillGetsItsSecondCheck() throws Exception {
        Device device = new Device(image(STAMINA_9_CANS_199_CLAIM_READY));
        device.firstCaptureMs = 4_100;

        assertEquals(199, device.helper().refillFromOpenDialog(18, 199).itemCount());
    }

    private static BufferedImage withoutTheSecondRow(BufferedImage dialog) {
        BufferedImage below = copy(dialog.getSubimage(0, 604, 720, 560));
        Graphics2D canvas = dialog.createGraphics();
        canvas.setColor(new Color(214, 226, 245));
        canvas.fillRect(0, 604 - ROW_HEIGHT, 720, 560 + ROW_HEIGHT);
        canvas.drawImage(below, 0, 604 - ROW_HEIGHT, null);
        canvas.dispose();
        return dialog;
    }

    private static BufferedImage image(String resource) throws Exception {
        return copy(ImageIO.read(Objects.requireNonNull(
                StaminaDialogTopUpFrameTest.class.getResourceAsStream(resource), resource)));
    }

    private static BufferedImage copy(BufferedImage source) {
        BufferedImage copy = new BufferedImage(source.getWidth(), source.getHeight(), BufferedImage.TYPE_INT_RGB);
        copy.getGraphics().drawImage(source, 0, 0, null);
        return copy;
    }

    private static final class Device extends EmulatorInstance {
        private static final int LOWEST_HEADER_Y = 320;

        final List<BufferedImage> firstFrames = new ArrayList<>();
        final List<PointData> taps = new ArrayList<>();
        BufferedImage shown;
        BufferedImage afterItemTap;
        long firstCaptureMs;

        Device(BufferedImage shown) {
            super("");
            this.shown = shown;
        }

        StaminaHelper helper() throws Exception {
            Constructor<EmulatorController> constructor = EmulatorController.class.getDeclaredConstructor();
            constructor.setAccessible(true);
            EmulatorController controller = constructor.newInstance();
            set(EmulatorController.class, "backend", controller, this);

            StaminaHelper helper = new StaminaHelper(controller, "0",
                    new ResilientOcrExecutor<>((settings, from, to) -> controller.readText("0", from, to, settings)),
                    new AccountDescriptor(9401L, "test", "0", true, 0L, 0L), null);
            set(StaminaHelper.class, "taps", helper, new TapInteractionService(this::tapped, null, millis -> { }));
            return helper;
        }

        /** Every tap below the header; the close button sits in the header. */
        List<PointData> itemTaps() {
            return taps.stream().filter(tap -> tap.getY() > LOWEST_HEADER_Y).toList();
        }

        private void tapped(PointData target) {
            taps.add(target);
            if (target.getY() > LOWEST_HEADER_Y && afterItemTap != null) {
                shown = afterItemTap;
            }
        }

        private static void set(Class<?> owner, String name, Object target, Object value) throws Exception {
            Field field = owner.getDeclaredField(name);
            field.setAccessible(true);
            field.set(target, value);
        }

        @Override
        public RawImageData captureScreenshot(String idx) {
            LockSupport.parkNanos(firstCaptureMs * 1_000_000L);
            firstCaptureMs = 0;
            return rgbaFrame(firstFrames.isEmpty() ? shown : firstFrames.removeFirst());
        }

        private static RawImageData rgbaFrame(BufferedImage image) {
            byte[] rgba = new byte[image.getWidth() * image.getHeight() * 4];
            for (int y = 0, offset = 0; y < image.getHeight(); y++) {
                for (int x = 0; x < image.getWidth(); x++) {
                    int rgb = image.getRGB(x, y);
                    rgba[offset++] = (byte) (rgb >> 16);
                    rgba[offset++] = (byte) (rgb >> 8);
                    rgba[offset++] = (byte) rgb;
                    rgba[offset++] = (byte) 0xFF;
                }
            }
            return RawImageData.capture(rgba, image.getWidth(), image.getHeight(), 32);
        }

        @Override protected void initBridge() { }
        @Override protected String getDeviceSerial(String idx) { return "test"; }
        @Override public void launchEmulator(String idx) { }
        @Override public boolean isRunning(String idx) { return true; }
    }
}
