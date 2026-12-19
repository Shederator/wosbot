package dev.frostguard.tasks.alliance;

import dev.frostguard.api.configs.AllianceShopItemEnum;
import java.util.function.IntPredicate;

final class AllianceShopFixedSlot {
    private AllianceShopFixedSlot() {}

    static int find(AllianceShopItemEnum item, IntPredicate matches) {
        int legacy = switch (item) {
            case MYTHIC_HERO_SHARDS -> 1;
            case PET_FOOD -> 2;
            case PET_CHEST -> 3;
            case TRANSFER_PASS -> 4;
            default -> -1;
        };
        if (legacy < 0) return -1;
        if (matches.test(legacy + 1)) return legacy + 1;
        return matches.test(legacy) ? legacy : -1;
    }
}
