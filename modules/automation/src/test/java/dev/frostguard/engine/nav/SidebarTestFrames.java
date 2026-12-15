package dev.frostguard.engine.nav;

import java.awt.Color;

import dev.frostguard.api.domain.AreaData;

/** Paints a synthetic open sidebar with the tab palette measured on live 720x1280 frames. */
public final class SidebarTestFrames {

    public static final Color SELECTED_TAB = new Color(114, 175, 224);
    public static final Color UNSELECTED_TAB = new Color(30, 89, 140);

    private SidebarTestFrames() {}

    /** Paints the close-handle anchor and all tab samples into a 4-byte-per-pixel RGBA buffer. */
    public static void paintOpenSidebar(byte[] rgba, int width, SidebarSection selected) {
        paint(rgba, width, CommonGameAreas.LEFT_MENU_CLOSE, Color.WHITE);
        for (SidebarSection section : SidebarSection.values()) {
            paint(rgba, width, CommonGameAreas.sidebarTabSample(section),
                    section == selected ? SELECTED_TAB : UNSELECTED_TAB);
        }
    }

    private static void paint(byte[] rgba, int width, AreaData area, Color color) {
        for (int y = area.topLeft().getY(); y <= area.bottomRight().getY(); y++) {
            for (int x = area.topLeft().getX(); x <= area.bottomRight().getX(); x++) {
                int index = (y * width + x) * 4;
                rgba[index] = (byte) color.getRed();
                rgba[index + 1] = (byte) color.getGreen();
                rgba[index + 2] = (byte) color.getBlue();
                rgba[index + 3] = (byte) 255;
            }
        }
    }
}
