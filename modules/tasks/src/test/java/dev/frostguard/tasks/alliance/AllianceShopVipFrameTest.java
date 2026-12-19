package dev.frostguard.tasks.alliance;

import dev.frostguard.api.domain.PointData;
import dev.frostguard.vision.match.OpenCvPatternLocator;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.*;

class AllianceShopVipFrameTest {
    private static final String VIP_100 = "/templates/alliance/shop/vipXP100.png";
    private static final String VIP_10 = "/templates/alliance/shop/vipXP10.png";

    @BeforeAll
    static void loadOpenCv() throws IOException {
        try {
            OpenCvPatternLocator.loadNativeLibrary();
        } catch (UnsatisfiedLinkError ignored) {
            // Another frame test may have loaded OpenCV already.
        }
    }

    @Test
    void detectsTheExpertBannerInTheWeeklyFrame() throws IOException {
        try (var stream = getClass().getResourceAsStream("/alliance/shop-week.png")) {
            var hit = OpenCvPatternLocator.locatePattern(Objects.requireNonNull(stream).readAllBytes(),
                    "/templates/alliance/expertBadge.png", new PointData(0, 0), new PointData(720, 1280), 90);
            assertTrue(hit.isFound(), "Expert layout must be recognized in the saved weekly frame");
        }
    }

    @Test
    void detectsVipCardsInTodayCardRegions() throws IOException {
        assertTrue(found("shop-today.png", VIP_100, 1));
        assertTrue(found("shop-today.png", VIP_10, 2));
        assertTrue(found("shop-today.png", VIP_100, 6));
    }

    @Test
    void detectsVipTenInTheAvailableWeeklyFrame() throws IOException {
        assertTrue(found("shop-week-available.png", VIP_10, 8));
    }

    @Test
    void rejectsVipTemplatesInWeekCardRegions() throws IOException {
        for (int card = 1; card <= 9; card++) {
            assertFalse(found("shop-week.png", VIP_100, card), "100 VIP card " + card);
            assertFalse(found("shop-week.png", VIP_10, card), "10 VIP card " + card);
        }
    }

    @Test
    void scrolledViewRetainsOverlappingVipAndRejectsLastRow() throws IOException {
        assertTrue(found("shop-today-scrolled.png", VIP_100, 6, 235));
        for (int card = 10; card <= 12; card++) {
            assertFalse(found("shop-today-scrolled.png", VIP_100, card, 235));
            assertFalse(found("shop-today-scrolled.png", VIP_10, card, 235));
        }
    }

    private boolean found(String frame, String template, int card) throws IOException {
        return found(frame, template, card, 0);
    }

    private boolean found(String frame, String template, int card, int scrollOffset) throws IOException {
        int x = 27 + ((card - 1) % 3) * 220;
        int y = 313 + ((card - 1) / 3) * 285 - scrollOffset;
        try (var stream = getClass().getResourceAsStream("/alliance/" + frame)) {
            return OpenCvPatternLocator.locatePattern(Objects.requireNonNull(stream).readAllBytes(), template,
                    new PointData(x, y), new PointData(x + 215, y + 266), 90).isFound();
        }
    }
}
