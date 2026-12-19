package dev.frostguard.tasks.alliance;

import dev.frostguard.api.configs.AllianceShopItemEnum;
import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class AllianceShopFixedSlotTest {
    @Test
    void triesExpertPositionBeforeLegacyPosition() {
        List<Integer> checked = new ArrayList<>();
        int found = AllianceShopFixedSlot.find(AllianceShopItemEnum.PET_FOOD, position -> {
            checked.add(position);
            return position == 2;
        });
        assertEquals(2, found);
        assertEquals(List.of(3, 2), checked);
    }

    @Test
    void stopsAfterTheExpertPositionMatches() {
        List<Integer> checked = new ArrayList<>();
        int found = AllianceShopFixedSlot.find(AllianceShopItemEnum.PET_CHEST, position -> {
            checked.add(position);
            return position == 4;
        });
        assertEquals(4, found);
        assertEquals(List.of(4), checked);
    }

    @Test
    void failsWhenNeitherPositionMatches() {
        List<Integer> checked = new ArrayList<>();
        assertEquals(-1, AllianceShopFixedSlot.find(AllianceShopItemEnum.PET_FOOD, position -> {
            checked.add(position);
            return false;
        }));
        assertEquals(List.of(3, 2), checked);
    }
}
