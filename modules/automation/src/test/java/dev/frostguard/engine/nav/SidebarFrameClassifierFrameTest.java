package dev.frostguard.engine.nav;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.Optional;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;

import dev.frostguard.api.domain.AreaData;

class SidebarFrameClassifierFrameTest {

    private static final String ROOT = "/navigation/sidebar-update-20260817/";
    private static final String DAYLIGHT = "/navigation/sidebar-daylight-20261211/";

    @Test
    void detectsSelectedSectionAcrossAllSuppliedPostUpdateFrames() throws IOException {
        assertEquals(SidebarSection.CITY, selected("city.png"));
        assertEquals(SidebarSection.WILDERNESS, selected("wilderness.png"));
        assertEquals(SidebarSection.DAILY, selected("daily-top.png"));
        assertEquals(SidebarSection.DAILY, selected("daily-middle.png"));
        assertEquals(SidebarSection.DAILY, selected("daily-bottom.png"));
    }

    @Test
    void snowyDaylightWorldWithClosedSidebarIsNotClassifiedAsAnOpenTab() throws IOException {
        assertTrue(classify(DAYLIGHT + "daylight-expanded-closed.png").isEmpty());
        assertTrue(classify(DAYLIGHT + "daylight-collapsed-closed.png").isEmpty());
    }

    @Test
    void detectsDailyOnASidebarOpenedOverASnowyDaylightWorld() throws IOException {
        assertEquals(Optional.of(SidebarSection.DAILY), classify(DAYLIGHT + "daylight-daily-open.png"));
    }

    @Test
    void rejectsWhiteTabSamplesEvenWithAVisibleAnchor() {
        BufferedImage frame = new BufferedImage(720, 1280, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = frame.createGraphics();
        try {
            graphics.setColor(Color.WHITE);
            fill(graphics, CommonGameAreas.LEFT_MENU_CLOSE);
            graphics.setColor(new Color(211, 218, 240));
            fill(graphics, CommonGameAreas.sidebarTabSample(SidebarSection.DAILY));
            graphics.setColor(new Color(111, 120, 135));
            fill(graphics, CommonGameAreas.sidebarTabSample(SidebarSection.CITY));
            fill(graphics, CommonGameAreas.sidebarTabSample(SidebarSection.WILDERNESS));
        } finally {
            graphics.dispose();
        }

        assertTrue(SidebarFrameClassifier.selectedSection(frame).isEmpty());
    }

    @Test
    void rejectsFramesThatCannotContainTheSidebarTabs() {
        assertTrue(SidebarFrameClassifier.selectedSection(new BufferedImage(100, 100,
                BufferedImage.TYPE_INT_RGB)).isEmpty());
    }

    @Test
    void rejectsTabLikeBrightnessWithoutVisiblePanelAnchor() {
        BufferedImage frame = new BufferedImage(720, 1280, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = frame.createGraphics();
        try {
            graphics.setColor(new Color(180, 180, 180));
            fill(graphics, CommonGameAreas.sidebarTabSample(SidebarSection.CITY));
            graphics.setColor(new Color(90, 90, 90));
            fill(graphics, CommonGameAreas.sidebarTabSample(SidebarSection.WILDERNESS));
            fill(graphics, CommonGameAreas.sidebarTabSample(SidebarSection.DAILY));
        } finally {
            graphics.dispose();
        }

        assertTrue(SidebarFrameClassifier.selectedSection(frame).isEmpty());
    }

    private SidebarSection selected(String name) throws IOException {
        return classify(ROOT + name).orElseThrow();
    }

    private Optional<SidebarSection> classify(String resource) throws IOException {
        try (InputStream stream = getClass().getResourceAsStream(resource)) {
            if (stream == null) {
                throw new IOException("Missing sidebar frame: " + resource);
            }
            return SidebarFrameClassifier.selectedSection(ImageIO.read(stream));
        }
    }

    private void fill(Graphics2D graphics, AreaData area) {
        graphics.fillRect(area.topLeft().getX(), area.topLeft().getY(),
                area.bottomRight().getX() - area.topLeft().getX() + 1,
                area.bottomRight().getY() - area.topLeft().getY() + 1);
    }
}
