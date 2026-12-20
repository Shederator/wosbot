package dev.frostguard.tasks.alliance;

import dev.frostguard.api.configs.AllianceShopItemEnum;
import dev.frostguard.api.configs.AllianceShopItemEnum.Availability;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

final class AllianceShopTabInventory {
    enum State { UNRECOGNIZED, AVAILABLE, INELIGIBLE, SOLD_OUT, PURCHASED, UNAFFORDABLE, UNKNOWN }

    record Card(int position, AllianceShopItemEnum item, int priority, State state, int price, int quantity) {
        int line() {
            return (position - 1) / 3 + 1;
        }

        int column() {
            return (position - 1) % 3 + 1;
        }

        AllianceShopOffer offer(Availability tab) {
            return new AllianceShopOffer(tab, position, price, quantity);
        }
    }

    private final Availability tab;
    private final Map<Integer, Card> cards = new TreeMap<>();
    private final Map<AllianceShopItemEnum, RuntimeException> failures = new java.util.EnumMap<>(AllianceShopItemEnum.class);

    AllianceShopTabInventory(Availability tab, int cardCount) {
        this.tab = tab;
        for (int position = 1; position <= cardCount; position++) {
            cards.put(position, new Card(position, null, Integer.MAX_VALUE, State.UNRECOGNIZED, 0, 0));
        }
    }

    Availability tab() {
        return tab;
    }

    void observe(int position, AllianceShopItemEnum item, int priority, State state, int price, int quantity) {
        if (!cards.containsKey(position)) {
            throw new IllegalArgumentException("Card position is outside the " + tab + " tab: " + position);
        }
        cards.put(position, new Card(position, item, priority, state, price, quantity));
    }

    void fail(AllianceShopItemEnum item, int position, int priority, RuntimeException failure) {
        failures.putIfAbsent(item, failure);
        observe(position, item, priority, State.UNKNOWN, 0, 0);
    }

    RuntimeException failureFor(AllianceShopItemEnum item) {
        return failures.get(item);
    }

    int failureCount() {
        return failures.size();
    }

    Card card(int position) {
        return cards.get(position);
    }

    List<Card> cards() {
        return List.copyOf(cards.values());
    }

    List<Card> purchaseCandidates() {
        List<Card> candidates = new ArrayList<>();
        for (Card card : cards.values()) {
            if (card.state() == State.AVAILABLE && failureFor(card.item()) == null) {
                candidates.add(card);
            }
        }
        candidates.sort(Comparator.comparingInt(Card::priority)
                .thenComparingInt(Card::price)
                .thenComparingInt(Card::position));
        return List.copyOf(candidates);
    }

    void setState(int position, State state) {
        Card card = cards.get(position);
        if (card == null) throw new IllegalArgumentException("Unknown card position " + position);
        cards.put(position, new Card(position, card.item(), card.priority(), state, card.price(), card.quantity()));
    }
}
