package dev.frostguard.engine.helper;

import java.awt.image.BufferedImage;
import java.util.Optional;
import java.util.function.Predicate;

import dev.frostguard.api.configs.TemplatesEnum;
import dev.frostguard.api.domain.AccountDescriptor;
import dev.frostguard.api.domain.AreaData;
import dev.frostguard.api.domain.ImageSearchResultData;
import dev.frostguard.api.domain.PointData;
import dev.frostguard.api.domain.RawImageData;
import dev.frostguard.engine.emulator.EmulatorController;
import dev.frostguard.engine.input.TapInteractionService;
import dev.frostguard.engine.nav.CommonGameAreas;
import dev.frostguard.engine.nav.SidebarDestination;
import dev.frostguard.engine.nav.SidebarFrameClassifier;
import dev.frostguard.engine.nav.SidebarRowAction;
import dev.frostguard.engine.nav.SidebarRowLookup;
import dev.frostguard.engine.nav.SidebarSection;
import dev.frostguard.engine.nav.SidebarViewportChangeDetector;
import dev.frostguard.engine.nav.SearchConfigConstants;
import dev.frostguard.vision.convert.ImageConverter;
import dev.frostguard.vision.logging.ProfileContextLogger;

/** State-verified navigation through the City, Wilderness, and Daily sidebar. */
public final class SidebarNavigator {

    private static final int SECTION_SETTLE_MS = 400;
    static final int TRANSITION_POLL_MS = 200;
    static final int TRANSITION_POLL_CHECKS = 9;
    static final int MAX_TRIGGER_TAPS = 2;
    static final int SIDEBAR_OPEN_SETTLE_MS = 2_000;
    static final int SCROLL_SETTLE_MS = 2_000;
    static final int SCROLL_DISTANCE_PX = 120;
    private static final int SCROLL_DURATION_MS = 500;
    private static final int MAX_BOUNDARY_STEPS = 10;
    private static final int DESTINATION_SETTLE_MS = 2_000;
    private static final int ROW_ICON_THRESHOLD = 88;
    private static final int ROW_ACTION_THRESHOLD = 88;
    private static final int GO_LEFT_OFFSET = 315;
    private static final int GO_RIGHT_OFFSET = 394;
    private static final int GO_HALF_HEIGHT = 30;

    private final EmulatorController emu;
    private final String device;
    private final TapInteractionService taps;
    private final ScreenStateReader screenStates;
    private final Waiter transitionWaiter;
    private final ProfileContextLogger log;

    public SidebarNavigator(EmulatorController emu, String device, AccountDescriptor profile) {
        this.emu = emu;
        this.device = device;
        this.taps = TapInteractionService.forController(emu, device);
        this.screenStates = this::captureScreenState;
        this.transitionWaiter = this::interruptibleWait;
        this.log = new ProfileContextLogger(SidebarNavigator.class, profile);
    }

    public boolean openSection(SidebarSection target) {
        return openSectionInternal(target);
    }

    public boolean navigateTo(SidebarDestination destination) {
        ImageSearchResultData locatedRow = findRow(destination);
        if (locatedRow == null || !locatedRow.isFound()) {
            return false;
        }

        RawImageData actionFrame = emu.captureScreen(device);
        ImageSearchResultData rowIcon = locateRowIcon(destination, actionFrame);
        if (!rowIcon.isFound()) {
            log.info("Sidebar row moved before its action could be verified: " + destination);
            return false;
        }

        AreaData actionArea = rowActionAreaFor(rowIcon);
        ImageSearchResultData action = locateRowAction(destination, actionArea, actionFrame);
        if (action == null || !action.isFound()) {
            log.info("Sidebar row found without an expected action: " + destination
                    + " icon=" + rowIcon + " actionArea=" + actionArea);
            return false;
        }

        log.info("Sidebar destination found: " + destination + " icon=" + rowIcon
                + " action=" + action);
        taps.tapInside(action, 1, DESTINATION_SETTLE_MS);
        if (selectedSection().isEmpty()) {
            return true;
        }
        log.warn("Sidebar stayed open after tapping destination " + destination);
        return false;
    }

    /** Finds a row from its left icon in the current viewport and after every settled scroll. */
    public ImageSearchResultData findRow(SidebarDestination destination) {
        return findRowWithStatus(destination).rowIcon();
    }

    /** Distinguishes a failed sidebar transition from a completed scan with no matching row. */
    public SidebarRowLookup findRowWithStatus(SidebarDestination destination) {
        if (!openSection(destination.section())) {
            return SidebarRowLookup.sidebarUnavailable();
        }

        RawImageData frame = emu.captureScreen(device);
        if (frame == null || selectedSection(frame).orElse(null) != destination.section()) {
            log.warn("Sidebar state changed before scanning for " + destination);
            return SidebarRowLookup.sidebarUnavailable();
        }
        ImageSearchResultData current = locateRowIcon(destination, frame);
        if (current.isFound()) {
            return SidebarRowLookup.fromRow(current);
        }

        ScrollScanResult bottomScan = scan(destination, ScrollDirection.TOWARD_BOTTOM, frame);
        if (!bottomScan.completed()) {
            log.warn("Sidebar scan did not complete on a verified " + destination.section()
                    + " section: " + destination);
            return SidebarRowLookup.sidebarUnavailable();
        }
        if (bottomScan.rowIcon().isFound()) {
            return SidebarRowLookup.fromRow(bottomScan.rowIcon());
        }
        log.info("Sidebar destination unavailable after bounded icon scan: " + destination
                + " bottomBoundary=" + bottomScan.boundaryReached());
        return SidebarRowLookup.fromRow(ImageSearchResultData.miss());
    }

    public boolean close() {
        if (selectedSection().isEmpty()) {
            return true;
        }
        taps.tapInside(CommonGameAreas.LEFT_MENU_CLOSE, 1, SECTION_SETTLE_MS);
        boolean closed = selectedSection().isEmpty();
        if (!closed) {
            log.warn("Sidebar close control did not close the panel");
        }
        return closed;
    }

    private boolean openSectionInternal(SidebarSection target) {
        if (Thread.currentThread().isInterrupted()) return false;
        ScreenState initialState = screenStates.read();
        Optional<SidebarSection> current = initialState.section();

        if (current.isEmpty()) {
            if (!initialState.rootScreen()) {
                log.warn("Refusing to tap the sidebar trigger without a Home or World anchor");
                return false;
            }
            int triggerTaps = 0;
            boolean collapseAttempted = false;
            while (current.isEmpty() && triggerTaps < MAX_TRIGGER_TAPS) {
                if (Thread.currentThread().isInterrupted()) return false;
                if (initialState.marchPanelToggle().isFound()) {
                    if (collapseAttempted) {
                        log.warn("World march panel reappeared; refusing an obstructed sidebar trigger");
                        return false;
                    }
                    collapseAttempted = true;
                    initialState = collapseMarchPanel(initialState.marchPanelToggle());
                    if (initialState == null) return false;
                    current = initialState.section();
                    if (current.isPresent()) break;
                }
                if (!initialState.rootScreen() || Thread.currentThread().isInterrupted()) return false;
                triggerTaps++;
                log.debug("Sidebar closed/unknown; trigger tap " + triggerTaps + "/" + MAX_TRIGGER_TAPS
                        + " before selecting " + target);
                taps.tapInside(CommonGameAreas.LEFT_MENU_TRIGGER, 1, SIDEBAR_OPEN_SETTLE_MS);

                TransitionObservation observation = awaitSection(Optional::isPresent);
                current = observation.section();
                if (current.isPresent()) {
                    if (observation.checks() > 1 || triggerTaps > 1) {
                        log.debug("Sidebar open confirmed after triggerTaps=" + triggerTaps
                                + " checks=" + observation.checks()
                                + " observed=" + current.orElseThrow());
                    }
                    break;
                }

                ScreenState retryState = screenStates.read();
                initialState = retryState;
                current = retryState.section();
                if (current.isPresent()) {
                    log.debug("Sidebar open confirmed on retry verification without another trigger: observed="
                            + current.orElseThrow());
                    break;
                }
                boolean rootScreen = retryState.rootScreen();
                if (!shouldRetryTrigger(triggerTaps, observation, current, rootScreen)) {
                    log.warn("Sidebar open not confirmed: triggerTaps=" + triggerTaps + "/"
                            + MAX_TRIGGER_TAPS + " checks=" + observation.checks()
                            + " interrupted=" + observation.interrupted()
                            + " observed=closed/unknown rootScreen=" + rootScreen);
                    return false;
                }
                log.debug("Sidebar still closed/unknown on a verified root screen after checks="
                        + observation.checks() + "; retrying the trigger once");
            }
        }

        if (current.orElse(null) != target) {
            taps.tapInside(CommonGameAreas.sidebarTab(target), 1, SECTION_SETTLE_MS);
            TransitionObservation observation = awaitSection(section -> section.orElse(null) == target);
            current = observation.section();
            if (current.orElse(null) != target) {
                log.warn("Sidebar section selection failed: requested=" + target
                        + " observed=" + current.map(Enum::name).orElse("closed/unknown")
                        + " checks=" + observation.checks());
                return false;
            }
            if (observation.checks() > 1) {
                log.debug("Sidebar section transition recovered after checks="
                        + observation.checks() + " requested=" + target);
            }
        }

        log.debug("Sidebar section ready without assuming a scroll origin: " + target);
        return true;
    }

    private ScreenState collapseMarchPanel(ImageSearchResultData toggle) {
        if (Thread.currentThread().isInterrupted()) return null;
        log.debug("Expanded World march panel detected; collapsing before opening the sidebar");
        taps.tapInside(toggle);
        int consecutiveClear = 0;
        for (int check = 1; check <= TRANSITION_POLL_CHECKS; check++) {
            if (Thread.currentThread().isInterrupted()) return null;
            ScreenState observed = screenStates.read();
            if (observed.section().isEmpty() && !observed.rootScreen()) {
                log.warn("Unknown screen after collapsing the World march panel; no sidebar trigger sent");
                return null;
            }
            boolean ready = observed.section().isPresent() || !observed.marchPanelToggle().isFound();
            consecutiveClear = ready ? consecutiveClear + 1 : 0;
            if (consecutiveClear >= 2) return observed;
            if (check < TRANSITION_POLL_CHECKS && !transitionWaiter.waitFor(TRANSITION_POLL_MS)) return null;
        }
        log.warn("World march panel collapse was not confirmed; no sidebar trigger sent");
        return null;
    }

    static AreaData rowActionAreaFor(ImageSearchResultData rowIcon) {
        PointData center = rowIcon.getPoint();
        if (center == null) {
            throw new IllegalArgumentException("A located row icon is required");
        }
        int top = Math.max(CommonGameAreas.SIDEBAR_CONTENT.topLeft().getY(), center.getY() - GO_HALF_HEIGHT);
        int bottom = Math.min(CommonGameAreas.SIDEBAR_CONTENT.bottomRight().getY(), center.getY() + GO_HALF_HEIGHT);
        return new AreaData(
                new PointData(center.getX() + GO_LEFT_OFFSET, top),
                new PointData(center.getX() + GO_RIGHT_OFFSET, bottom));
    }

    static AreaData goButtonFor(ImageSearchResultData rowIcon) {
        return rowActionAreaFor(rowIcon);
    }

    private ScrollScanResult scan(SidebarDestination destination, ScrollDirection direction,
                                  RawImageData initialFrame) {
        RawImageData before = initialFrame;
        for (int step = 1; step <= MAX_BOUNDARY_STEPS; step++) {
            RawImageData after = scrollAndCapture(direction);
            if (after == null || selectedSection(after).orElse(null) != destination.section()) {
                log.warn("Sidebar state changed while scanning for " + destination
                        + " direction=" + direction + " step=" + step);
                return new ScrollScanResult(ImageSearchResultData.miss(), before, false, false);
            }

            ImageSearchResultData rowIcon = locateRowIcon(destination, after);
            boolean changed = SidebarViewportChangeDetector.materiallyChanged(
                    ImageConverter.toBufferedImage(before), ImageConverter.toBufferedImage(after));
            log.debug("Sidebar icon scan: destination=" + destination + " direction=" + direction
                    + " step=" + step + "/" + MAX_BOUNDARY_STEPS
                    + " changed=" + changed + " found=" + rowIcon.isFound());
            if (rowIcon.isFound()) {
                return new ScrollScanResult(rowIcon, after, false, true);
            }
            if (!changed) {
                return new ScrollScanResult(ImageSearchResultData.miss(), after, true, true);
            }
            before = after;
        }
        return new ScrollScanResult(ImageSearchResultData.miss(), before, false, true);
    }

    private RawImageData scrollAndCapture(ScrollDirection direction) {
        emu.swipeScreen(device, direction.from(), direction.to(), SCROLL_DURATION_MS);
        if (!interruptibleWait(SCROLL_SETTLE_MS)) {
            return null;
        }
        return emu.captureScreen(device);
    }

    private ImageSearchResultData locateRowIcon(SidebarDestination destination, RawImageData frame) {
        return emu.locatePattern(device, frame, destination.rowIcon(),
                CommonGameAreas.SIDEBAR_ROW_ICON_COLUMN.topLeft(),
                CommonGameAreas.SIDEBAR_ROW_ICON_COLUMN.bottomRight(), ROW_ICON_THRESHOLD);
    }

    private ImageSearchResultData locateRowAction(SidebarDestination destination, AreaData area,
                                                  RawImageData frame) {
        for (SidebarRowAction action : destination.actions()) {
            for (TemplatesEnum template : action.templates()) {
                ImageSearchResultData result = emu.locatePattern(device, frame, template,
                        area.topLeft(), area.bottomRight(), ROW_ACTION_THRESHOLD);
                if (result.isFound()) {
                    return result;
                }
            }
        }
        return ImageSearchResultData.miss();
    }

    private ScreenState captureScreenState() {
        RawImageData frame = emu.captureScreen(device);
        Optional<SidebarSection> section = selectedSection(frame);
        if (section.isPresent()) return new ScreenState(section, false);
        double threshold = SearchConfigConstants.DEFAULT_SINGLE.getThreshold();
        boolean atWorld = emu.locatePattern(device, frame, TemplatesEnum.GAME_HOME_WORLD, threshold).isFound();
        boolean root = atWorld || emu.locatePattern(device, frame, TemplatesEnum.GAME_HOME_FURNACE, threshold).isFound();
        ImageSearchResultData toggle = ImageSearchResultData.miss();
        if (atWorld) {
            toggle = emu.locatePattern(device, frame, TemplatesEnum.WORLD_MARCH_PANEL_EXPANDED,
                    CommonGameAreas.WORLD_MARCH_PANEL_TOGGLE_AREA.topLeft(),
                    CommonGameAreas.WORLD_MARCH_PANEL_TOGGLE_AREA.bottomRight(), threshold);
        }
        return new ScreenState(section, root, toggle);
    }

    private Optional<SidebarSection> selectedSection() {
        return selectedSection(emu.captureScreen(device));
    }

    private Optional<SidebarSection> selectedSection(RawImageData frame) {
        return SidebarFrameClassifier.selectedSection(ImageConverter.toBufferedImage(frame));
    }

    private TransitionObservation awaitSection(Predicate<Optional<SidebarSection>> accepted) {
        return awaitSection(accepted, this::selectedSection, transitionWaiter);
    }

    static TransitionObservation awaitSection(Predicate<Optional<SidebarSection>> accepted,
                                               SectionReader reader, Waiter waiter) {
        Optional<SidebarSection> observed = Optional.empty();
        boolean interrupted = false;
        for (int check = 1; check <= TRANSITION_POLL_CHECKS; check++) {
            observed = reader.read();
            if (accepted.test(observed) || check == TRANSITION_POLL_CHECKS) {
                return new TransitionObservation(observed, check, interrupted);
            }
            if (!waiter.waitFor(TRANSITION_POLL_MS)) {
                return new TransitionObservation(observed, check, true);
            }
        }
        throw new IllegalStateException("Unreachable sidebar transition polling state");
    }

    static boolean shouldRetryTrigger(int triggerTaps, TransitionObservation observation,
                                      Optional<SidebarSection> observed, boolean rootScreen) {
        return !observation.interrupted() && triggerTaps < MAX_TRIGGER_TAPS
                && observed.isEmpty() && rootScreen;
    }

    private boolean interruptibleWait(long milliseconds) {
        try {
            Thread.sleep(milliseconds);
            return true;
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private record ScrollScanResult(ImageSearchResultData rowIcon, RawImageData frame,
                                    boolean boundaryReached, boolean completed) {}

    record TransitionObservation(Optional<SidebarSection> section, int checks, boolean interrupted) {}

    record ScreenState(Optional<SidebarSection> section, boolean rootScreen, ImageSearchResultData marchPanelToggle) {
        ScreenState(Optional<SidebarSection> section, boolean rootScreen) {
            this(section, rootScreen, ImageSearchResultData.miss());
        }
    }

    @FunctionalInterface
    interface SectionReader {
        Optional<SidebarSection> read();
    }

    @FunctionalInterface
    interface ScreenStateReader {
        ScreenState read();
    }

    @FunctionalInterface
    interface Waiter {
        boolean waitFor(long milliseconds);
    }

    private enum ScrollDirection {
        TOWARD_BOTTOM(CommonGameAreas.SIDEBAR_SCROLL_TOWARD_BOTTOM_FROM,
                CommonGameAreas.SIDEBAR_SCROLL_TOWARD_BOTTOM_TO);

        private final PointData from;
        private final PointData to;

        ScrollDirection(PointData from, PointData to) {
            this.from = from;
            this.to = to;
        }

        PointData from() {
            return from;
        }

        PointData to() {
            return to;
        }
    }
}
