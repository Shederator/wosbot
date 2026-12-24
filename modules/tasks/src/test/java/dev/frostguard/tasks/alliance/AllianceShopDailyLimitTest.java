package dev.frostguard.tasks.alliance;

import dev.frostguard.api.configs.AllianceShopItemEnum;
import dev.frostguard.api.configs.ConfigurationKeyEnum;
import dev.frostguard.api.configs.TpDailyTaskEnum;
import dev.frostguard.api.domain.AccountDescriptor;
import dev.frostguard.api.runtime.WorkspacePaths;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import java.io.IOException;
import java.nio.file.Files;
import java.time.LocalDate;
import java.time.ZoneOffset;
import static org.junit.jupiter.api.Assertions.*;

class AllianceShopDailyLimitTest {
    private static final ConfigurationKeyEnum USAGE = ConfigurationKeyEnum.ALLIANCE_SHOP_PET_FOOD_DAILY_USAGE_STRING;

    @BeforeAll
    static void createTestWorkspace() throws IOException {
        Files.createDirectories(WorkspacePaths.current().root());
    }

    @Test
    void confirmedPurchaseRemainsCountedAfterRoutineRestart() {
        var profile = new AccountDescriptor(71L, "Test", "1", true, 1L, 30L);
        var first = new Routine(profile, 900);
        assertTrue(first.performPurchase(AllianceShopItemEnum.PET_FOOD, 100, 5, 1, 3));
        assertEquals(LocalDate.now(ZoneOffset.UTC) + ":1", profile.getConfig(USAGE, String.class));
        var restarted = new Routine(profile, 800);
        assertTrue(restarted.performPurchase(AllianceShopItemEnum.PET_FOOD, 100, 5, 1, 3));
        assertEquals(LocalDate.now(ZoneOffset.UTC) + ":2", profile.getConfig(USAGE, String.class));
    }

    @Test
    void unchangedBalanceReleasesReservationButUnreadableBalanceKeepsIt() {
        var profile = new AccountDescriptor(71L, "Test", "1", true, 1L, 30L);
        assertFalse(new Routine(profile, 1000).performPurchase(AllianceShopItemEnum.PET_FOOD, 100, 5, 1, 3));
        assertEquals(LocalDate.now(ZoneOffset.UTC) + ":0", profile.getConfig(USAGE, String.class));
        assertFalse(new Routine(profile, null).performPurchase(AllianceShopItemEnum.PET_FOOD, 100, 5, 1, 3));
        assertEquals(LocalDate.now(ZoneOffset.UTC) + ":1", profile.getConfig(USAGE, String.class));
    }

    @Test
    void dailyLimitCapsQuantityAndZeroMeansUnlimited() {
        var profile = new AccountDescriptor(71L, "Test", "1", true, 1L, 30L);
        var routine = new Routine(profile, 900);
        var offer = new AllianceShopOffer(AllianceShopItemEnum.Availability.WEEKLY, 3, 100, 5);
        routine.purchaseObservedOffer(AllianceShopItemEnum.PET_FOOD, offer);
        assertEquals(1, routine.attemptedQuantity);
        profile.setConfig(ConfigurationKeyEnum.ALLIANCE_SHOP_PET_FOOD_DAILY_LIMIT_INT, 0);
        routine.purchaseObservedOffer(AllianceShopItemEnum.PET_FOOD, offer);
        assertEquals(5, routine.attemptedQuantity);
    }

    @Test
    void previousDayDoesNotConsumeTodayAndMalformedUsageBlocksPurchase() {
        var profile = new AccountDescriptor(71L, "Test", "1", true, 1L, 30L);
        var routine = new Routine(profile, 900);
        var offer = new AllianceShopOffer(AllianceShopItemEnum.Availability.WEEKLY, 3, 100, 5);
        profile.setConfig(USAGE, LocalDate.now(ZoneOffset.UTC).minusDays(1) + ":1");
        routine.purchaseObservedOffer(AllianceShopItemEnum.PET_FOOD, offer);
        assertEquals(1, routine.attemptedQuantity);
        profile.setConfig(USAGE, "invalid");
        assertThrows(IllegalStateException.class, () -> routine.purchaseObservedOffer(AllianceShopItemEnum.PET_FOOD, offer));
    }

    private static class Routine extends AllianceShopRoutine {
        private final Integer balance;
        int attemptedQuantity;
        Routine(AccountDescriptor profile, Integer balance) {
            super(profile, TpDailyTaskEnum.ALLIANCE_SHOP);
            this.balance = balance;
            try {
                var field = AllianceShopRoutine.class.getDeclaredField("currentCoins");
                field.setAccessible(true);
                field.set(this, 1000);
                var floor = AllianceShopRoutine.class.getDeclaredField("minCoins");
                floor.setAccessible(true);
                floor.set(this, 0);
            } catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
        }
        @Override protected boolean writeProfileSetting(ConfigurationKeyEnum key, Object value) {
            profile.setConfig(key, value);
            return true;
        }
        @Override void switchToTabFlow(AllianceShopItemEnum.Availability tab) { }
        @Override void performPurchaseSafely(AllianceShopItemEnum item, int price, int available, int quantity, int position) {
            attemptedQuantity = quantity;
        }
        @Override void openUpPurchaseDialog(int position) { }
        @Override void chooseQuantity(int quantity) { }
        @Override void confirmPurchaseFlow() { }
        @Override void dismissPurchaseDialog() { }
        @Override Integer readCoinsFromShopDetails() { return balance; }
        @Override protected void sleepTask(long millis) { }
    }
}
