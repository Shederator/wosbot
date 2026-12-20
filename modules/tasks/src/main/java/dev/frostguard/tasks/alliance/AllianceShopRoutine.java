package dev.frostguard.tasks.alliance;

import dev.frostguard.api.configs.AllianceShopItemEnum;
import dev.frostguard.api.configs.ConfigurationKeyEnum;
import dev.frostguard.api.configs.TemplatesEnum;
import dev.frostguard.api.configs.TpDailyTaskEnum;
import dev.frostguard.api.domain.*;
import dev.frostguard.engine.config.PriorityConfigResolver;
import dev.frostguard.engine.diagnostics.DiagnosticSnapshotStore;
import dev.frostguard.engine.helper.TemplateSearchHelper.SearchConfig;
import dev.frostguard.engine.schedule.DelayedTask;
import dev.frostguard.engine.schedule.LaunchPoint;
import dev.frostguard.tasks.diagnostics.TaskDiagnosticSnapshots;
import dev.frostguard.tasks.diagnostics.TaskControlSignals;
import dev.frostguard.engine.service.StatisticsService;
import dev.frostguard.vision.convert.RegexNumberParser;
import dev.frostguard.vision.convert.ImageConverter;
import java.awt.*;
import java.util.EnumMap;
import java.util.List;
import java.util.ArrayList;
import java.util.Map;
import java.time.LocalDateTime;
import java.util.regex.Pattern;
import static dev.frostguard.api.configs.TemplatesEnum.*;

public class AllianceShopRoutine extends DelayedTask {

private static final PointData ALLIANCE_BUTTON_TOP_LEFT_VALUE = new PointData(493, 1187);

private static final PointData ALLIANCE_BUTTON_BOTTOM_RIGHT_VALUE = new PointData(561, 1240);

private static final PointData SHOP_DETAILS_TOP_LEFT_VALUE = new PointData(580, 30);

private static final PointData SHOP_DETAILS_BOTTOM_RIGHT_VALUE = new PointData(670, 50);

private static final PointData COINS_TOP_LEFT_VALUE = new PointData(272, 257);

private static final PointData COINS_BOTTOM_RIGHT_VALUE = new PointData(443, 285);

private static final PointData CLOSE_TOP_LEFT_VALUE = new PointData(270, 30);

private static final PointData CLOSE_BOTTOM_RIGHT_VALUE = new PointData(280, 80);

private static final PointData MAX_BUTTON_TOP_LEFT_LIMIT = new PointData(596, 690);

private static final PointData MAX_BUTTON_BOTTOM_RIGHT_LIMIT = new PointData(626, 717);

private static final PointData PLUS_BUTTON_TOP_LEFT_VALUE = new PointData(397, 691);

private static final PointData PLUS_BUTTON_BOTTOM_RIGHT_VALUE = new PointData(425, 716);

private static final PointData CONFIRM_BUTTON_TOP_LEFT_VALUE = new PointData(330, 815);

private static final PointData CONFIRM_BUTTON_BOTTOM_RIGHT_VALUE = new PointData(420, 840);

private static final PointData WEEKLY_TAB_TOP_LEFT_VALUE = new PointData(450, 1233);

private static final PointData WEEKLY_TAB_BOTTOM_RIGHT_VALUE = new PointData(590, 1263);

private static final PointData DAILY_TAB_TOP_LEFT_VALUE = new PointData(150, 1233);

private static final PointData DAILY_TAB_BOTTOM_RIGHT_VALUE = new PointData(290, 1263);

private static final PointData TODAY_LABEL_TOP_LEFT = new PointData(150, 1220);
private static final PointData TODAY_LABEL_BOTTOM_RIGHT = new PointData(290, 1270);
private static final PointData WEEK_LABEL_TOP_LEFT = new PointData(450, 1220);
private static final PointData WEEK_LABEL_BOTTOM_RIGHT = new PointData(590, 1270);

private static final int GRID_START_X_VALUE = 27;

private static final int GRID_START_Y_VALUE = 192;

private static final int ITEM_WIDTH_VALUE = 215;

private static final int ITEM_HEIGHT_VALUE = 266;

private static final int SPACING_X_VALUE = 5;

private static final int SPACING_Y_VALUE = 19;

private static final int EXPERT_Y_OFFSET_VALUE = 121;

private static final int CARDS_PER_ROW_VALUE = 3;

private static final int VISIBLE_CARD_POSITIONS = 9;
private static final int TOTAL_DAILY_CARD_POSITIONS = 12;
private static final int SHOP_SCROLL_DURATION_MS = 500;
private static final int SHOP_SCROLL_SETTLE_MS = 500;
private static final PointData SHOP_SCROLL_START = new PointData(360, 1050);
private static final PointData SHOP_SCROLL_END = new PointData(360, 623);

private static final int PRICE_OFFSET_X_VALUE = 54;

private static final int PRICE_OFFSET_Y_VALUE = 210;

private static final int PRICE_WIDTH_VALUE = 158;

private static final int PRICE_HEIGHT_VALUE = 48;

private static final int QUANTITY_OFFSET_X_VALUE = 65;

private static final int QUANTITY_OFFSET_Y_VALUE = 165;

private static final int QUANTITY_WIDTH_VALUE = 100;

private static final int QUANTITY_HEIGHT_VALUE = 35;

private static final int THRESHOLD_SHOP_BUTTON_VALUE = 90;

private static final int DISCOUNT_TOLERANCE_VALUE = 4;

private static final int RETRIES_SHOP_BUTTON_VALUE = 5;

private static final int RETRIES_SOLD_OUT_VALUE = 1;

private static final int RETRIES_ITEM_SEARCH_VALUE = 1;

private static final int RETRIES_OCR_VALUE = 5;

private Integer currentCoins;

private Integer minCoins;

private Integer minDiscountPercent;

private boolean expertUnlocked;

private int gridScrollOffset;
private AllianceShopItemEnum.Availability selectedShopTab;
private TodayViewport todayViewport = TodayViewport.TOP;
private AllianceShopTabInventory.State lastOfferState;

private enum TodayViewport { UNKNOWN, TOP, BOTTOM }

public AllianceShopRoutine(AccountDescriptor profile, TpDailyTaskEnum tpDailyTask) {
        super(profile, tpDailyTask);
        this.recurring = false;
    }

private enum VisitProgress { INACTIVE, READY, FAILED_RETRY, PARTIAL_RETRY, WAITING_FUNDS, COMPLETED_SUCCESS, COMPLETED_RETRY }
private enum VisitPhase { OPENING, SCANNING, PURCHASING, FINISHED }
private VisitProgress visitProgress = VisitProgress.READY;
private VisitPhase visitPhase = VisitPhase.OPENING;
private int failedVisits;
private int confirmedPurchases;
private int failedActions;
private boolean unaffordableOffers;
private LocalDateTime deferredUntil;

@Override
    protected void execute() {
        if (!Boolean.TRUE.equals(profile.getConfig(ConfigurationKeyEnum.ALLIANCE_SHOP_ENABLED_BOOL, Boolean.class))) {
            visitProgress = VisitProgress.INACTIVE;
            setRecurring(false);
            clearSchedule();
            throw new dev.frostguard.engine.error.TaskVisitIncompleteException("Alliance Shop disabled", null);
        }
        List<PriorityItemData> enabledPriorities = hydrateEnabledPriorities();
        if (enabledPriorities.isEmpty()) {
            visitProgress = VisitProgress.INACTIVE;
            setRecurring(false);
            clearSchedule();
            throw new dev.frostguard.engine.error.TaskVisitIncompleteException("No enabled shop items", null);
        }
        if (deferredUntil != null && LocalDateTime.now().isBefore(deferredUntil)) {
            scheduleNextVisit(deferredUntil);
            throw new dev.frostguard.engine.error.TaskVisitIncompleteException(
                    "Shop visit deferred until " + deferredUntil, null);
        }
        if (deferredUntil != null && !LocalDateTime.now().isBefore(deferredUntil)) {
            failedVisits = 0;
            deferredUntil = null;
        }
        confirmedPurchases = 0;
        failedActions = 0;
        unaffordableOffers = false;
        visitPhase = VisitPhase.OPENING;
        selectedShopTab = null;
        todayViewport = TodayViewport.UNKNOWN;
        VisitPhase failedPhase = null;
        RuntimeException failure = null;
        try {
            hydrateConfiguration();
            if (!reachShopAndReadCoins()) {
                throw unknownOutcome("Could not navigate to Alliance Shop or read coins; "
                        + captureShopDiagnostic("shop-unconfirmed"));
            }
            if (validateMinimumCoinsFlow()) {
                logPrioritiesFlow(enabledPriorities);
                detectExpertUnlockFlow();
                visitPhase = VisitPhase.SCANNING;
                handlePurchases(enabledPriorities);
            } else {
                unaffordableOffers = true;
            }
        } catch (RuntimeException error) {
            TaskControlSignals.rethrowControlSignal(error);
            failure = error;
            failedPhase = visitPhase;
            if (failedActions == 0) failedActions++;
        } finally {
            visitPhase = VisitPhase.FINISHED;
        }
        if (failure == null) {
            failedVisits = 0;
            visitProgress = unaffordableOffers ? VisitProgress.WAITING_FUNDS : VisitProgress.COMPLETED_SUCCESS;
        } else {
            if (confirmedPurchases == 0) failedVisits++;
            visitProgress = failedVisits >= 4 ? VisitProgress.COMPLETED_RETRY
                    : confirmedPurchases > 0 ? VisitProgress.PARTIAL_RETRY : VisitProgress.FAILED_RETRY;
        }
        LocalDateTime next = nextVisitTime(visitProgress, LocalDateTime.now(),
                dev.frostguard.vision.convert.GameTimeUtils.dailyResetTime());
        if (visitProgress == VisitProgress.COMPLETED_SUCCESS || visitProgress == VisitProgress.COMPLETED_RETRY) {
            deferredUntil = next;
        }
        scheduleNextVisit(next);
        if (visitProgress == VisitProgress.WAITING_FUNDS) setRecurring(false);
        String summary = "Visit " + visitProgress + "; confirmed purchases=" + confirmedPurchases
                + "; failed actions=" + failedActions + "; failed visits=" + failedVisits
                + "; phase=" + failedPhase + "; next=" + next;
        if (failure != null) {
            logWarning(routineLogAllianceShopLine(summary));
            throw new dev.frostguard.engine.error.TaskVisitIncompleteException(failure.getMessage(), failure);
        }
        logInfo(routineLogAllianceShopLine(summary));
        if (visitProgress == VisitProgress.WAITING_FUNDS) {
            throw new dev.frostguard.engine.error.TaskVisitIncompleteException("Waiting for sufficient coins", null);
        }
    }

private static LocalDateTime nextVisitTime(VisitProgress progress, LocalDateTime now, LocalDateTime reset) {
        return switch (progress) {
            case COMPLETED_SUCCESS, COMPLETED_RETRY -> reset.plusMinutes(1);
            case WAITING_FUNDS, FAILED_RETRY, PARTIAL_RETRY -> now.plusMinutes(5);
            default -> throw new IllegalStateException("Cannot schedule shop progress " + progress);
        };
    }

private void scheduleNextVisit(LocalDateTime next) {
        reschedule(next);
        setRecurring(true);
    }

@Override
    public boolean provideDailyMissionProgress() {
        return false;
    }

@Override
    protected boolean consumesStamina() {
        return false;
    }

enum BuyResult {

        PURCHASED,


        INSUFFICIENT_DISCOUNT,


        ERROR
    }

static class PriceCheck {
        private final BuyResult outcome;
        private final int price;
        private final int availableQuantity;


        PriceCheck(BuyResult outcome, int price, int availableQuantity) {
            this.outcome = outcome;
            this.price = price;
            this.availableQuantity = availableQuantity;
        }


        boolean isValid() {
            return outcome == BuyResult.PURCHASED;
        }


        BuyResult getOutcome() {
            return outcome;
        }


        int getPrice() {
            return price;
        }


        int getAvailableQuantity() {
            return availableQuantity;
        }
    }

private static class UnknownShopOutcome extends IllegalStateException {
        UnknownShopOutcome(String message) { super(message); }
    }

private static final class UnconfirmedPurchase extends UnknownShopOutcome {
        UnconfirmedPurchase(String message) { super(message); }
        UnconfirmedPurchase(String message, Throwable cause) { super(message); initCause(cause); }
    }

IllegalStateException unknownOutcome(String message) {
        return new UnknownShopOutcome(message);
    }

RawImageData captureShopFrame() {
        return emuManager.captureScreen(EMULATOR_NUMBER);
    }

RawImageData captureShopDiagnosticFrame() {
        return captureShopFrame();
    }

DiagnosticSnapshotStore shopSnapshotStore() {
        return DiagnosticSnapshotStore.forCurrentWorkspace();
    }

private String captureShopDiagnostic(String situation) {
        return TaskDiagnosticSnapshots.capture(this::captureShopDiagnosticFrame, "allianceshop", situation, shopSnapshotStore());
    }

private String routineLogAllianceShopLine(String note) {
        return "AllianceShopRoutine | " + note;
    }

private boolean meetsDiscountThresholdFlow(AllianceShopItemEnum shopItem, int itemPrice) {
        int basePrice = shopItem.getBasePrice();
        if (basePrice <= itemPrice) {


            logInfo(routineLogAllianceShopLine("Item " + shopItem.getDisplayName() +
                    " has no discount (base: " + basePrice + ", current: " + itemPrice + ")"));
            return false;
        }

        double discountPercent = ((basePrice - itemPrice) / (double) basePrice) * 100;
        double minDiscountThreshold = minDiscountPercent - DISCOUNT_TOLERANCE_VALUE;

        logInfo(routineLogAllianceShopLine("Item base price: " + basePrice +
                ", current price: " + itemPrice +
                ", discount: " + String.format("%.2f", discountPercent) + "%"));

        if (discountPercent < minDiscountThreshold) {
            logInfo(routineLogAllianceShopLine("Discount insufficient (required: " + minDiscountThreshold + "%), skipping purchase"));
            return false;
        }

        return true;
    }

private AllianceShopItemEnum locateShopItemByIdentifier(String identifier) {
        try {
            return AllianceShopItemEnum.valueOf(identifier);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

private boolean validateMinimumCoinsFlow() {
        if (currentCoins < minCoins) {
            logInfo(routineLogAllianceShopLine("Current alliance coins (" + currentCoins +
                    ") are less than the minimum required (" + minCoins + "). Skipping purchases."));
            return false;
        }
        return true;
    }

List<PriorityItemData> hydrateEnabledPriorities() {
        return PriorityConfigResolver.activeRankings(
                profile,
                ConfigurationKeyEnum.ALLIANCE_SHOP_PRIORITIES_STRING);
    }

void detectExpertUnlockFlow() {
        ImageSearchResultData expertIcon = templateSearchHelper.locatePattern(
                TemplatesEnum.ALLIANCE_SHOP_EXPERT_ICON,
                SearchConfig.builder()
                        .withThreshold(90)
                        .withMaxAttempts(3)
                        .build());

        if (expertIcon.isFound()) {
            expertUnlocked = true;
            logInfo(routineLogAllianceShopLine("Expert unlocked detected in Alliance Shop. Adjusting item coordinates accordingly."));
        } else {
            logDebug(routineLogAllianceShopLine("Expert not unlocked. Using standard coordinates."));
        }
    }

PriceCheck validateItemPriceFlow(int cardIndex, AllianceShopItemEnum shopItem) {
        Integer itemPrice = scanItemPrice(cardIndex, shopItem);

        if (itemPrice == null || itemPrice <= 0) {
            return new PriceCheck(BuyResult.ERROR, 0, 0);
        }

        if (!meetsDiscountThresholdFlow(shopItem, itemPrice)) {
            return new PriceCheck(BuyResult.INSUFFICIENT_DISCOUNT, itemPrice, 0);
        }

        Integer availableQty = scanAvailableQuantity(cardIndex, shopItem);
        if (availableQty == null) {
            logWarning(routineLogAllianceShopLine("Available quantity is unknown for " + shopItem.getDisplayName()
                    + "; skipping purchase. "
                    + captureShopDiagnostic("quantity-ocr")));
            return new PriceCheck(BuyResult.ERROR, itemPrice, 0);
        }

        return new PriceCheck(BuyResult.PURCHASED, itemPrice, availableQty);
    }

private Integer scanAvailableQuantity(int cardIndex, AllianceShopItemEnum shopItem) {
        AreaData quantityArea = resolveQuantityArea(cardIndex);

        Integer availableQuantity = integerHelper.attemptRecognition(
                quantityArea.topLeft(),
                quantityArea.bottomRight(),
                RETRIES_OCR_VALUE,
                1000L,

                OcrSettingsData.assembler()
                        .charWhitelist("0123456789")
                        .setTextColor(Color.white)
                        .stripBackground(true)
                        .build(),
                text -> RegexNumberParser.conformsTo(text, Pattern.compile(".*?(\\d+).*")),
                text -> RegexNumberParser.extractByPattern(text, Pattern.compile(".*?(\\d+).*")));

        if (availableQuantity == null) {
            logWarning(routineLogAllianceShopLine("Could not read available quantity for item: "
                    + shopItem.getDisplayName() + "."));
        }

        return availableQuantity;
    }

boolean reachShopAndReadCoins() {
        logDebug(routineLogAllianceShopLine("Moving to Alliance Shop..."));

        tapInside(ALLIANCE_BUTTON_TOP_LEFT_VALUE, ALLIANCE_BUTTON_BOTTOM_RIGHT_VALUE);
        sleepTask(3000);


        ImageSearchResultData shopButton = templateSearchHelper.locatePattern(
                TemplatesEnum.ALLIANCE_SHOP_BUTTON,
                SearchConfig.builder()
                        .withThreshold(THRESHOLD_SHOP_BUTTON_VALUE)
                        .withMaxAttempts(RETRIES_SHOP_BUTTON_VALUE)
                        .build());

        if (!shopButton.isFound()) {
            logWarning(routineLogAllianceShopLine("Could not find Alliance Shop button"));
            return false;
        }

        logDebug(routineLogAllianceShopLine("Shop button detected at: " + shopButton.getPoint()));
        tapInside(shopButton.getPoint(), shopButton.getPoint(), 1, 1000);

        currentCoins = readCoinsFromShopDetails();

        if (currentCoins == null) {
            logWarning(routineLogAllianceShopLine("Could not read current alliance coins."));
            return false;
        }

        logInfo(routineLogAllianceShopLine("Current alliance coins: " + currentCoins + ". Minimum to save: " + minCoins));
        return true;
    }

private void dismissPurchaseDialog() {
        tapInside(CLOSE_TOP_LEFT_VALUE, CLOSE_BOTTOM_RIGHT_VALUE, 3, 200);
    }

private void openUpPurchaseDialog(int cardIndex) {
        AreaData priceArea = resolvePriceArea(cardIndex);
        tapInside(priceArea.topLeft(), priceArea.bottomRight(), 1, 1500);
    }

private void hydrateConfiguration() {
        this.minCoins = profile.getConfig(
                ConfigurationKeyEnum.ALLIANCE_SHOP_MIN_COINS_INT,
                Integer.class);

        this.minDiscountPercent = profile.getConfig(
                ConfigurationKeyEnum.ALLIANCE_SHOP_MIN_PERCENTAGE_INT,
                Integer.class);


        this.expertUnlocked = false;

        logDebug(routineLogAllianceShopLine(String.format(
                "Configuration loaded - Min coins: %d, Min discount: %d%%",
                minCoins, minDiscountPercent)));
    }

private AreaData resolveQuantityArea(int cardNumber) {
        return resolveCardArea(cardNumber, QUANTITY_OFFSET_X_VALUE, QUANTITY_OFFSET_Y_VALUE, QUANTITY_WIDTH_VALUE, QUANTITY_HEIGHT_VALUE);
    }

private TemplatesEnum resolveItemTemplate(AllianceShopItemEnum item) {
        return switch (item) {
            case VIP_XP_100 -> ALLIANCE_SHOP_100_VIP_XP;
            case VIP_XP_10 -> ALLIANCE_SHOP_10_VIP_XP;
            case MARCH_RECALL -> ALLIANCE_SHOP_RECALL_MARCH;
            case ADVANCED_TELEPORT -> ALLIANCE_SHOP_ADVANCED_TELEPORT;
            case TERRITORY_TELEPORT -> ALLIANCE_SHOP_TERRITORY_TELEPORT;
            default -> null;
        };
    }

private TemplatesEnum resolveFixedTemplate(AllianceShopItemEnum item) {
        return switch (item) {
            case MYTHIC_HERO_SHARDS -> ALLIANCE_SHOP_MYTHIC_SHARD;
            case PET_FOOD -> ALLIANCE_SHOP_PET_FOOD;
            case PET_CHEST -> ALLIANCE_SHOP_PET_CHEST;
            case TRANSFER_PASS -> ALLIANCE_SHOP_TRANSFER_PASS;
            default -> null;
        };
    }

private void confirmPurchaseFlow() {
        tapInside(CONFIRM_BUTTON_TOP_LEFT_VALUE, CONFIRM_BUTTON_BOTTOM_RIGHT_VALUE, 1, 1000);
    }

AllianceShopTabInventory scanConfiguredOffersForTab(
        List<AllianceShopItemEnum> items, Map<AllianceShopItemEnum, Integer> priorities,
        AllianceShopItemEnum.Availability tab) {
        switchToTabFlow(tab);
        int cardCount = tab == AllianceShopItemEnum.Availability.DAILY
                ? TOTAL_DAILY_CARD_POSITIONS : VISIBLE_CARD_POSITIONS;
        var inventory = new AllianceShopTabInventory(tab, cardCount);
        List<AllianceShopItemEnum> fixedItems = tab == AllianceShopItemEnum.Availability.WEEKLY
                ? items.stream().filter(item -> resolveFixedTemplate(item) != null).toList()
                : List.of();
        List<AllianceShopItemEnum> searchableItems = items.stream()
                .filter(item -> !fixedItems.contains(item)).toList();

        for (AllianceShopItemEnum item : fixedItems) {
            scanFixedItemIntoInventory(inventory, item, priorities.get(item));
        }
        scanInventoryPositions(inventory, searchableItems, priorities, 1, VISIBLE_CARD_POSITIONS);
        if (tab == AllianceShopItemEnum.Availability.DAILY) {
            scrollTodayToLastRow();
            scanInventoryPositions(inventory, searchableItems, priorities,
                    VISIBLE_CARD_POSITIONS + 1, TOTAL_DAILY_CARD_POSITIONS);
        }
        long available = inventory.cards().stream()
                .filter(card -> card.state() == AllianceShopTabInventory.State.AVAILABLE).count();
        long soldOut = inventory.cards().stream()
                .filter(card -> card.state() == AllianceShopTabInventory.State.SOLD_OUT).count();
        logInfo(routineLogAllianceShopLine("Inventoried " + tab + ": " + available
                + " eligible offers, " + soldOut + " sold out, " + inventory.failureCount() + " unknown items"));
        return inventory;
    }

private void scanFixedItemIntoInventory(AllianceShopTabInventory inventory, AllianceShopItemEnum item, int priority) {
        AllianceShopItemEnum.Availability tab = inventory.tab();
        int expectedPosition = AllianceShopFixedSlot.find(item, candidate -> true);
        try {
            int position = AllianceShopFixedSlot.find(item, candidate -> matchesItemAt(item, tab, candidate));
            if (position < 0) {
                int soldOut = AllianceShopFixedSlot.find(item, candidate ->
                        candidate == confirmedSoldOutPosition(item) && isSoldOutAt(item, candidate));
                if (soldOut >= 0) {
                    inventory.observe(soldOut, item, priority, AllianceShopTabInventory.State.SOLD_OUT, 0, 0);
                    logInventoryCard(inventory, inventory.card(soldOut));
                    return;
                }
                inventory.fail(item, expectedPosition, priority, unknownOutcome("Alliance Shop could not confirm "
                        + item.getDisplayName() + " at either the expert or legacy position; "
                        + captureShopDiagnostic("fixed-item-unconfirmed")));
                return;
            }
            scanMatchedItemIntoInventory(inventory, item, position, priority);
        } catch (RuntimeException failure) {
            TaskControlSignals.rethrowControlSignal(failure);
            inventory.fail(item, expectedPosition, priority, failure);
        }
    }

private void scanInventoryPositions(AllianceShopTabInventory inventory, List<AllianceShopItemEnum> items,
        Map<AllianceShopItemEnum, Integer> priorities, int firstPosition, int lastPosition) {
        for (int position = firstPosition; position <= lastPosition; position++) {
            for (AllianceShopItemEnum item : items) {
                if (inventory.failureFor(item) != null) continue;
                try {
                    if (matchesItemAt(item, inventory.tab(), position)) {
                        scanMatchedItemIntoInventory(inventory, item, position, priorities.get(item));
                        break;
                    }
                } catch (RuntimeException failure) {
                    TaskControlSignals.rethrowControlSignal(failure);
                    inventory.fail(item, position, priorities.get(item), failure);
                }
            }
        }
    }

private void scanMatchedItemIntoInventory(AllianceShopTabInventory inventory, AllianceShopItemEnum item,
        int position, int priority) {
        if (hasSoldOut(resolveItemArea(position), item)) {
            inventory.observe(position, item, priority, AllianceShopTabInventory.State.SOLD_OUT, 0, 0);
            logInventoryCard(inventory, inventory.card(position));
            return;
        }
        PriceCheck check = validateItemPriceFlow(position, item);
        if (check.getOutcome() == BuyResult.ERROR) {
            inventory.fail(item, position, priority, offerUnknown(item, inventory.tab()));
        } else if (check.getOutcome() == BuyResult.INSUFFICIENT_DISCOUNT) {
            inventory.observe(position, item, priority, AllianceShopTabInventory.State.INELIGIBLE,
                    check.getPrice(), 0);
            logInventoryCard(inventory, inventory.card(position));
        } else {
            inventory.observe(position, item, priority, AllianceShopTabInventory.State.AVAILABLE,
                    check.getPrice(), check.getAvailableQuantity());
            logInventoryCard(inventory, inventory.card(position));
        }
    }

private void logInventoryCard(AllianceShopTabInventory inventory, AllianceShopTabInventory.Card card) {
        logDebug(routineLogAllianceShopLine("Inventory " + inventory.tab() + " card " + card.line() + ","
                + card.column() + ": " + card.item().getDisplayName() + ", state=" + card.state()
                + ", priority=" + card.priority() + ", price=" + card.price()
                + ", quantity=" + card.quantity()));
    }

private RuntimeException purchaseInventory(AllianceShopTabInventory inventory, List<AllianceShopItemEnum> items) {
        RuntimeException firstFailure = null;
        for (AllianceShopItemEnum item : items) {
            RuntimeException failure = inventory.failureFor(item);
            if (failure != null) {
                failedActions++;
                if (firstFailure == null) firstFailure = failure;
                logWarning(routineLogAllianceShopLine("Could not inventory " + item.getDisplayName()
                        + " in " + inventory.tab() + "; continuing with other offers: " + failure.getMessage()));
            }
        }
        for (AllianceShopTabInventory.Card card : inventory.purchaseCandidates()) {
            try {
                lastOfferState = AllianceShopTabInventory.State.UNKNOWN;
                purchaseObservedOffer(card.item(), card.offer(inventory.tab()));
                inventory.setState(card.position(), lastOfferState);
                logInventoryCard(inventory, inventory.card(card.position()));
            } catch (UnconfirmedPurchase failure) {
                inventory.setState(card.position(), AllianceShopTabInventory.State.UNKNOWN);
                failedActions++;
                throw failure;
            } catch (RuntimeException failure) {
                TaskControlSignals.rethrowControlSignal(failure);
                inventory.setState(card.position(), AllianceShopTabInventory.State.UNKNOWN);
                failedActions++;
                if (firstFailure == null) firstFailure = failure;
                logWarning(routineLogAllianceShopLine("Could not process " + card.item().getDisplayName()
                        + " at " + card.line() + "," + card.column() + " on " + inventory.tab()
                        + "; continuing: " + failure.getMessage()));
            }
        }
        return firstFailure;
    }

boolean matchesItemAt(AllianceShopItemEnum item, AllianceShopItemEnum.Availability tab, int position) {
        TemplatesEnum template = resolveItemTemplate(item);
        if (template != null) {
            return templateSearchHelper.locatePattern(template, SearchConfig.builder()
                    .withMaxAttempts(RETRIES_ITEM_SEARCH_VALUE).withDelay(200L)
                    .withArea(resolveItemArea(position)).build()).isFound();
        }
        if (tab != AllianceShopItemEnum.Availability.WEEKLY) return false;
        TemplatesEnum fixed = resolveFixedTemplate(item);
        if (fixed == null) return false;
        SearchConfig config = SearchConfig.builder().withMaxAttempts(RETRIES_ITEM_SEARCH_VALUE)
                .withDelay(200L).withArea(resolveItemArea(position)).build();
        return templateSearchHelper.locatePattern(fixed, config).isFound();
    }

int confirmedSoldOutPosition(AllianceShopItemEnum item) {
        if (expertUnlocked) {
            return AllianceShopFixedSlot.find(item, candidate -> true);
        }
        for (AllianceShopItemEnum anchor : List.of(AllianceShopItemEnum.MYTHIC_HERO_SHARDS,
                AllianceShopItemEnum.PET_FOOD, AllianceShopItemEnum.PET_CHEST, AllianceShopItemEnum.TRANSFER_PASS)) {
            if (anchor == item) continue;
            int expertPosition = AllianceShopFixedSlot.find(anchor, candidate -> true);
            if (matchesItemAt(anchor, AllianceShopItemEnum.Availability.WEEKLY, expertPosition - 1)) {
                return AllianceShopFixedSlot.find(item, candidate -> true) - 1;
            }
        }
        return -1;
    }

boolean isSoldOutAt(AllianceShopItemEnum item, int position) {
        return hasSoldOut(resolveItemArea(position), item);
    }

void purchaseObservedOffer(AllianceShopItemEnum item, AllianceShopOffer offer) {
        lastOfferState = AllianceShopTabInventory.State.UNKNOWN;
        int quantity = computeBuyQtyFlow(currentCoins, minCoins, offer.price(), offer.quantity());
        if (quantity <= 0) {
            unaffordableOffers = true;
            lastOfferState = AllianceShopTabInventory.State.UNAFFORDABLE;
            logInfo(routineLogAllianceShopLine("Cannot afford " + item.getDisplayName() + " at " + offer.price()
                    + "; checking remaining offers."));
            return;
        }
        switchToTabFlow(offer.tab());
        if (offer.tab() == AllianceShopItemEnum.Availability.DAILY) ensureTodayPositionVisible(offer.position());
        if (!matchesItemAt(item, offer.tab(), offer.position())) {
            throw offerUnknown(item, offer.tab());
        }
        if (hasSoldOut(resolveItemArea(offer.position()), item)) {
            lastOfferState = AllianceShopTabInventory.State.SOLD_OUT;
            logInfo(routineLogAllianceShopLine(item.getDisplayName() + " is now sold out; checking remaining offers."));
            return;
        }
        PriceCheck check = validateItemPriceFlow(offer.position(), item);
        if (!check.isValid() || check.getPrice() != offer.price()) {
            throw offerUnknown(item, offer.tab());
        }
        quantity = computeBuyQtyFlow(currentCoins, minCoins, check.getPrice(), check.getAvailableQuantity());
        if (quantity <= 0) {
            unaffordableOffers = true;
            lastOfferState = AllianceShopTabInventory.State.UNAFFORDABLE;
            logInfo(routineLogAllianceShopLine("No affordable quantity remains for " + item.getDisplayName()
                    + "; checking remaining offers."));
            return;
        }
        visitPhase = VisitPhase.PURCHASING;
        performPurchaseSafely(item, check.getPrice(), check.getAvailableQuantity(), quantity, offer.position());
        visitPhase = VisitPhase.SCANNING;
        confirmedPurchases++;
        lastOfferState = AllianceShopTabInventory.State.PURCHASED;
        StatisticsService.obtain().addToCounter(profile, "Alliance Shop Purchases", 1);
    }

private IllegalStateException offerUnknown(AllianceShopItemEnum item, AllianceShopItemEnum.Availability tab) {
        String snapshot = captureShopDiagnostic("offer-unknown");
        return unknownOutcome("Alliance Shop outcome unknown for " + item.getDisplayName() + " in " + tab
                + "; retry required; " + snapshot);
    }

private void logPrioritiesFlow(List<PriorityItemData> priorities) {
        logInfo(routineLogAllianceShopLine("Detected " + priorities.size() + " enabled purchase priorities:"));
        for (PriorityItemData priority : priorities) {
            logInfo(routineLogAllianceShopLine(" Priority " + priority.getPriority() + ": " +
                    priority.getName() + " (ID: " + priority.getIdentifier() + ")"));
        }
    }

static int computeBuyQtyFlow(int currentCoins, int minCoins, int itemPrice, int availableQuantity) {
        if (itemPrice <= 0) {
            return 0;
        }

        int affordable = (currentCoins - minCoins) / itemPrice;
        return Math.max(0, Math.min(availableQuantity, affordable));
    }

static boolean coinsConfirmPurchase(Integer observedCoins, int previousCoins) {
        return observedCoins != null && observedCoins < previousCoins;
    }

private Integer readCoinsFromShopDetails() {
        logDebug(routineLogAllianceShopLine("Entering shop details to read coins..."));
        tapInside(SHOP_DETAILS_TOP_LEFT_VALUE, SHOP_DETAILS_BOTTOM_RIGHT_VALUE, 1, 1000);
        Integer coins = scanCurrentCoins();
        tapInside(CLOSE_TOP_LEFT_VALUE, CLOSE_BOTTOM_RIGHT_VALUE, 3, 200);
        return coins;
    }

private Integer scanCurrentCoins() {
        return integerHelper.attemptRecognition(
                COINS_TOP_LEFT_VALUE,
                COINS_BOTTOM_RIGHT_VALUE,
                RETRIES_OCR_VALUE,
                200L,

                OcrSettingsData.assembler()
                        .charWhitelist("0123456789")
                        .textLayout(OcrSettingsData.TextLayout.SINGLE_LINE)
                        .build(),
                text -> RegexNumberParser.conformsTo(text, Pattern.compile(".*?(\\d+).*")),
                text -> RegexNumberParser.extractByPattern(text, Pattern.compile(".*?(\\d+).*")));
    }

private AreaData resolvePriceArea(int cardNumber) {
        return resolveCardArea(cardNumber, PRICE_OFFSET_X_VALUE, PRICE_OFFSET_Y_VALUE, PRICE_WIDTH_VALUE, PRICE_HEIGHT_VALUE);
    }

void switchToTabFlow(AllianceShopItemEnum.Availability tab) {
        if (tab == selectedShopTab) return;
        switch (tab) {
            case WEEKLY -> tapInside(WEEKLY_TAB_TOP_LEFT_VALUE, WEEKLY_TAB_BOTTOM_RIGHT_VALUE, 3, 200);
            case DAILY -> tapInside(DAILY_TAB_TOP_LEFT_VALUE, DAILY_TAB_BOTTOM_RIGHT_VALUE, 3, 200);
            case BOTH -> {


                logDebug(routineLogAllianceShopLine("Item available in both tabs"));
            }
        }
        sleepTask(1500);
        if (tab == AllianceShopItemEnum.Availability.BOTH) {
            throw new IllegalStateException("Cannot confirm an unspecified shop tab");
        }
        boolean today = tab == AllianceShopItemEnum.Availability.DAILY;
        PointData topLeft = today ? TODAY_LABEL_TOP_LEFT : WEEK_LABEL_TOP_LEFT;
        PointData bottomRight = today ? TODAY_LABEL_BOTTOM_RIGHT : WEEK_LABEL_BOTTOM_RIGHT;
        String label = readStringValue(topLeft, bottomRight, OcrSettingsData.assembler()
                .textLayout(OcrSettingsData.TextLayout.SINGLE_LINE).build());
        var frame = ImageConverter.toBufferedImage(captureShopFrame());
        String expected = today ? "Today" : "Week";
        if (label == null || !label.trim().equalsIgnoreCase(expected)
                || !AllianceShopTabSelection.selected(frame, today)) {
            String snapshot = captureShopDiagnostic("tab-unconfirmed");
            throw unknownOutcome("Could not confirm selected " + expected + " tab; label=" + label + "; " + snapshot);
        }
        if (today) {
            resetTodayToTop();
            todayViewport = TodayViewport.TOP;
        }
        gridScrollOffset = 0;
        selectedShopTab = tab;
    }

void resetTodayToTop() {
        swipe(SHOP_SCROLL_START, SHOP_SCROLL_END, SHOP_SCROLL_DURATION_MS);
        sleepTask(SHOP_SCROLL_SETTLE_MS);
        var bottom = ImageConverter.toBufferedImage(captureShopFrame());
        swipe(SHOP_SCROLL_END, SHOP_SCROLL_START, SHOP_SCROLL_DURATION_MS);
        sleepTask(SHOP_SCROLL_SETTLE_MS);
        var top = ImageConverter.toBufferedImage(captureShopFrame());
        int displacement = AllianceShopViewport.scrollOffset(top, bottom);
        if (displacement <= 0) {
            throw unknownOutcome("Could not confirm Today returned to the top; displacement=" + displacement
                    + "; " + captureShopDiagnostic("top-unconfirmed"));
        }
        todayViewport = TodayViewport.TOP;
        gridScrollOffset = 0;
    }

void scrollTodayToLastRow() {
        if (todayViewport == TodayViewport.BOTTOM) return;
        var before = ImageConverter.toBufferedImage(captureShopFrame());
        swipe(SHOP_SCROLL_START, SHOP_SCROLL_END, SHOP_SCROLL_DURATION_MS);
        sleepTask(SHOP_SCROLL_SETTLE_MS);
        var after = ImageConverter.toBufferedImage(captureShopFrame());
        int offset = AllianceShopViewport.scrollOffset(before, after);
        if (offset <= 0) {
            String snapshot = captureShopDiagnostic("scroll-unconfirmed");
            throw unknownOutcome("Today shop scroll was not confirmed; " + snapshot);
        }
        gridScrollOffset = offset;
        todayViewport = TodayViewport.BOTTOM;
        if (resolveItemArea(TOTAL_DAILY_CARD_POSITIONS).bottomRight().getY() > 1207) {
            String snapshot = captureShopDiagnostic("last-row-incomplete");
            throw unknownOutcome("Today shop last row is not fully visible; " + snapshot);
        }
    }

private void ensureTodayPositionVisible(int position) {
        if (position > VISIBLE_CARD_POSITIONS) {
            scrollTodayToLastRow();
        } else if (todayViewport == TodayViewport.BOTTOM) {
            var before = ImageConverter.toBufferedImage(captureShopFrame());
            swipe(SHOP_SCROLL_END, SHOP_SCROLL_START, SHOP_SCROLL_DURATION_MS);
            sleepTask(SHOP_SCROLL_SETTLE_MS);
            var after = ImageConverter.toBufferedImage(captureShopFrame());
            if (AllianceShopViewport.scrollOffset(after, before) <= 0) {
                throw unknownOutcome("Today shop could not return to the top; "
                        + captureShopDiagnostic("top-unconfirmed"));
            }
            gridScrollOffset = 0;
            todayViewport = TodayViewport.TOP;
        } else if (todayViewport == TodayViewport.UNKNOWN) {
            resetTodayToTop();
        }
    }

private AreaData resolveItemArea(int cardNumber) {
        return resolveCardArea(cardNumber, 0, 0, ITEM_WIDTH_VALUE, ITEM_HEIGHT_VALUE);
    }

private AreaData resolveCardArea(int cardNumber, int offsetX, int offsetY, int width, int height) {
        if (cardNumber < 1 || cardNumber > TOTAL_DAILY_CARD_POSITIONS) {
            throw new IllegalArgumentException("Card number must be between 1 and " + TOTAL_DAILY_CARD_POSITIONS);
        }

        int expertOffset = expertUnlocked ? EXPERT_Y_OFFSET_VALUE : 0;

        int row = (cardNumber - 1) / CARDS_PER_ROW_VALUE;
        int col = (cardNumber - 1) % CARDS_PER_ROW_VALUE;

        int cardX = GRID_START_X_VALUE + col * (ITEM_WIDTH_VALUE + SPACING_X_VALUE);
        int cardY = GRID_START_Y_VALUE + expertOffset + row * (ITEM_HEIGHT_VALUE + SPACING_Y_VALUE) - gridScrollOffset;

        int x1 = cardX + offsetX;
        int y1 = cardY + offsetY;
        int x2 = x1 + width;
        int y2 = y1 + height;

        return new AreaData(new PointData(x1, y1), new PointData(x2, y2));
    }

void performPurchaseSafely(AllianceShopItemEnum item, int price, int available, int quantity, int position) {
        try {
            if (!performPurchase(item, price, available, quantity, position)) {
                throw new UnconfirmedPurchase("Purchase outcome and balance are unconfirmed for " + item.getDisplayName());
            }
        } catch (UnconfirmedPurchase failure) {
            throw failure;
        } catch (RuntimeException failure) {
            TaskControlSignals.rethrowControlSignal(failure);
            throw new UnconfirmedPurchase("Purchase outcome and balance are unconfirmed for " + item.getDisplayName()
                    + "; " + captureShopDiagnostic("purchase-outcome"), failure);
        }
    }

boolean performPurchase(
            AllianceShopItemEnum shopItem,
            int itemPrice,
            int availableQuantity,
            int qty,
            int cardIndex) {

        logInfo(routineLogAllianceShopLine("Buying " + qty + " of " + shopItem.getDisplayName() +
                " (Price: " + itemPrice + ", Available: " + availableQuantity +
                ", Current Coins: " + currentCoins + ")"));

        openUpPurchaseDialog(cardIndex);
        chooseQuantity(qty);
        confirmPurchaseFlow();
        sleepTask(1000);
        dismissPurchaseDialog();
        sleepTask(500);
        Integer observedCoins = readCoinsFromShopDetails();
        int expectedCoins = currentCoins - qty * itemPrice;
        if (!coinsConfirmPurchase(observedCoins, currentCoins)) {
            String snapshot = captureShopDiagnostic("purchase-outcome");
            logWarning(routineLogAllianceShopLine("Purchase outcome for " + shopItem.getDisplayName()
                    + " is unverified; expected coins=" + expectedCoins + ", observed=" + observedCoins
                    + ". Stopping purchases. " + snapshot));
            return false;
        }
        int previousCoins = currentCoins;
        currentCoins = observedCoins;

        logInfo(routineLogAllianceShopLine("Purchase of " + shopItem.getDisplayName()
                + " confirmed by balance decrease from " + previousCoins + " to " + currentCoins
                + "; requested quantity=" + qty));
        return true;
    }

void handlePurchases(List<PriorityItemData> enabledPriorities) {
        RuntimeException firstFailure = null;
        List<AllianceShopItemEnum> items = new ArrayList<>();
        Map<AllianceShopItemEnum, Integer> priorities = new EnumMap<>(AllianceShopItemEnum.class);
        int nextPriority = 0;
        for (PriorityItemData priority : enabledPriorities) {
            AllianceShopItemEnum shopItem = locateShopItemByIdentifier(priority.getIdentifier());
            if (shopItem != null && !priorities.containsKey(shopItem)) {
                priorities.put(shopItem, nextPriority++);
                items.add(shopItem);
            }
        }

        for (AllianceShopItemEnum.Availability tab : List.of(
                AllianceShopItemEnum.Availability.DAILY, AllianceShopItemEnum.Availability.WEEKLY)) {
            List<AllianceShopItemEnum> tabItems = items.stream()
                    .filter(item -> tab == AllianceShopItemEnum.Availability.DAILY
                            ? item.availability().includesDaily() : item.availability().includesWeekly())
                    .toList();
            if (tabItems.isEmpty()) continue;
            try {
                AllianceShopTabInventory inventory = scanConfiguredOffersForTab(tabItems, priorities, tab);
                RuntimeException failure = purchaseInventory(inventory, tabItems);
                if (firstFailure == null) firstFailure = failure;
            } catch (UnconfirmedPurchase failure) {
                throw failure;
            } catch (RuntimeException failure) {
                TaskControlSignals.rethrowControlSignal(failure);
                failedActions++;
                if (firstFailure == null) firstFailure = failure;
                logWarning(routineLogAllianceShopLine("Could not finish " + tab
                        + " inventory; checking the next tab: " + failure.getMessage()));
            }
        }
        if (firstFailure != null) throw firstFailure;
    }

private void chooseQuantity(int qty) {
        if (qty > 1) {
            tapInside(PLUS_BUTTON_TOP_LEFT_VALUE, PLUS_BUTTON_BOTTOM_RIGHT_VALUE, qty - 1, 300);
        }
    }

private Integer scanItemPrice(int cardIndex, AllianceShopItemEnum shopItem) {
        AreaData priceArea = resolvePriceArea(cardIndex);

        Integer itemPrice = integerHelper.attemptRecognition(
                priceArea.topLeft(),
                priceArea.bottomRight(),
                RETRIES_OCR_VALUE,
                1000L,

                OcrSettingsData.assembler()
                        .charWhitelist("0123456789")
                        .build(),
                text -> RegexNumberParser.conformsTo(text, Pattern.compile(".*?(\\d+).*")),
                text -> RegexNumberParser.extractByPattern(text, Pattern.compile(".*?(\\d+).*")));

        if (itemPrice == null) {
            logWarning(routineLogAllianceShopLine("Could not read price for item: " + shopItem.getDisplayName()));
        }

        return itemPrice;
    }

boolean hasSoldOut(AreaData cardCoords, AllianceShopItemEnum shopItem) {
        ImageSearchResultData soldOutResult = templateSearchHelper.locatePattern(
                TemplatesEnum.ALLIANCE_SHOP_SOLD_OUT,
                SearchConfig.builder()
                        .withMaxAttempts(RETRIES_SOLD_OUT_VALUE)
                        .withDelay(100L)
                        .withArea(cardCoords)
                        .build());

        if (soldOutResult.isFound()) {
            logInfo(routineLogAllianceShopLine("Item " + shopItem.getDisplayName() + " is sold out"));
            return true;
        }
        return false;
    }
}
