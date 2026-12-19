package dev.frostguard.tasks.alliance;

import org.junit.jupiter.api.Test;
import javax.imageio.ImageIO;
import java.io.IOException;
import java.util.Objects;
import static org.junit.jupiter.api.Assertions.*;

class AllianceShopViewportTest {
    @Test
    void verifiesTheMeasuredSwipeAndRejectsAnUnchangedFrame() throws IOException {
        var before = ImageIO.read(Objects.requireNonNull(getClass().getResourceAsStream("/alliance/shop-today.png")));
        var after = ImageIO.read(Objects.requireNonNull(getClass().getResourceAsStream("/alliance/shop-today-scrolled.png")));
        assertEquals(235, AllianceShopViewport.scrollOffset(before, after));
        assertEquals(-1, AllianceShopViewport.scrollOffset(before, before));
    }
}
