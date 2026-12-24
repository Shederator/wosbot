package dev.frostguard.tasks.alliance;

import dev.frostguard.api.configs.AllianceShopItemEnum.Availability;

record AllianceShopOffer(Availability tab, int position, int price, int quantity) { }
