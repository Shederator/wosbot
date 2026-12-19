package dev.frostguard.tasks.alliance;

import org.junit.jupiter.api.Test;
import javax.imageio.ImageIO;
import java.io.IOException;
import java.util.Objects;
import static org.junit.jupiter.api.Assertions.*;

class AllianceShopTabFrameTest {
    @Test
    void distinguishesSelectedTabBackgroundsInSavedFrames() throws IOException {
        var today = ImageIO.read(Objects.requireNonNull(getClass().getResourceAsStream("/alliance/shop-today.png")));
        var week = ImageIO.read(Objects.requireNonNull(getClass().getResourceAsStream("/alliance/shop-week.png")));
        assertTrue(AllianceShopTabSelection.selected(today, true));
        assertFalse(AllianceShopTabSelection.selected(today, false));
        assertTrue(AllianceShopTabSelection.selected(week, false));
        assertFalse(AllianceShopTabSelection.selected(week, true));
    }
}
