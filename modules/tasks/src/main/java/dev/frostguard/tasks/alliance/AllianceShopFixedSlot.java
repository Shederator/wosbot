package dev.frostguard.tasks.alliance;

import dev.frostguard.api.configs.AllianceShopItemEnum;
import java.util.List;
import java.util.function.IntPredicate;

final class AllianceShopFixedSlot {
    private static final List<FixedOfferPositions> FIXED_OFFERS = List.of(
            new FixedOfferPositions(AllianceShopItemEnum.MYTHIC_HERO_SHARDS, 2, 1),
            new FixedOfferPositions(AllianceShopItemEnum.PET_FOOD, 3, 2),
            new FixedOfferPositions(AllianceShopItemEnum.PET_CHEST, 4, 3),
            new FixedOfferPositions(AllianceShopItemEnum.TRANSFER_PASS, 5, 4));

    private AllianceShopFixedSlot() {}

    static int find(AllianceShopItemEnum item, IntPredicate matches) {
        return FIXED_OFFERS.stream()
                .filter(offer -> offer.item() == item)
                .findFirst()
                .map(offer -> offer.find(matches))
                .orElse(-1);
    }

    private record FixedOfferPositions(AllianceShopItemEnum item, int expertPosition, int legacyPosition) {
        int find(IntPredicate matches) {
            if (matches.test(expertPosition)) return expertPosition;
            return matches.test(legacyPosition) ? legacyPosition : -1;
        }
    }
}
