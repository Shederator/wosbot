package dev.frostguard.tasks.alliance;

import dev.frostguard.api.configs.AllianceShopItemEnum.Availability;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class AllianceShopOfferPlanner {
    record Offer(Availability tab, int position, int price, int quantity) {}
    private record Key(Availability tab, int position) {}

    private AllianceShopOfferPlanner() {}

    static List<Offer> prioritize(List<Offer> offers) {
        Map<Key, Offer> unique = new LinkedHashMap<>();
        for (Offer offer : offers) {
            Key key = new Key(offer.tab(), offer.position());
            Offer previous = unique.putIfAbsent(key, offer);
            if (previous != null && !previous.equals(offer)) {
                throw new IllegalStateException("Conflicting observations for shop offer " + key);
            }
        }
        return unique.values().stream().sorted(Comparator.comparingInt(Offer::price)).toList();
    }
}
