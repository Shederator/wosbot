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
import dev.frostguard.vision.ocr.OcrEngine;
import dev.frostguard.vision.ocr.OcrException;
import dev.frostguard.vision.ocr.ResilientOcrExecutor;
import java.awt.*;
import java.io.IOException;
import java.util.EnumMap;
import java.util.List;
import java.util.ArrayList;
import java.util.Map;
import java.util.Objects;
import java.time.LocalDateTime;
import java.util.regex.Pattern;
import java.util.function.Supplier;
import static dev.frostguard.api.configs.TemplatesEnum.*;

public class AllianceShopRoutine extends DelayedTask {

private static final AllianceShopLayout LAYOUT = AllianceShopLayout.STANDARD;

private static final int THRESHOLD_SHOP_BUTTON_VALUE = 90;
private static final int THRESHOLD_ITEM_MATCH_VALUE = 90;

private static final int DISCOUNT_TOLERANCE_VALUE = 4;

private static final int RETRIES_SHOP_BUTTON_VALUE = 5;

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
        this(profile, tpDailyTask, null);
    }

AllianceShopRoutine(AccountDescriptor profile, TpDailyTaskEnum tpDailyTask,
        Supplier<RawImageData> shopFrameCapture) {
        super(profile, tpDailyTask);
        this.recurring = false;
        this.shopFrameCapture = shopFrameCapture == null
                ? () -> emuManager.captureScreen(EMULATOR_NUMBER)
                : Objects.requireNonNull(shopFrameCapture);
        this.inventoryIntegerReader = new ResilientOcrExecutor<>(this::extractInventoryText);
        this.inventoryStringReader = new ResilientOcrExecutor<>(this::extractInventoryText);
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
private ResilientOcrExecutor<Integer> inventoryIntegerReader;
private ResilientOcrExecutor<String> inventoryStringReader;
private RawImageData inventoryFrame;
private RawImageData selectedTabFrame;
private final Supplier<RawImageData> shopFrameCapture;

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
        String incompleteReason = incompleteVisitReason(visitProgress, failure);
        if (incompleteReason != null) {
            logWarning(routineLogAllianceShopLine(summary));
        } else {
            logInfo(routineLogAllianceShopLine(summary));
        }
        if (incompleteReason != null) {
            throw new dev.frostguard.engine.error.TaskVisitIncompleteException(incompleteReason, failure);
        }
    }

private static String incompleteVisitReason(VisitProgress progress, RuntimeException failure) {
        if (failure != null) {
            return failure.getMessage() == null ? "Alliance Shop visit failed" : failure.getMessage();
        }
        if (progress == VisitProgress.WAITING_FUNDS) {
            return "Waiting for sufficient coins";
        }
        return null;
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

        SOLD_OUT,


        INSUFFICIENT_DISCOUNT,


        ERROR
    }

private record PriceReading(Integer price, boolean soldOut) { }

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
        return shopFrameCapture.get();
    }

private String extractInventoryText(OcrSettingsData config, PointData topLeft, PointData bottomRight)
        throws IOException, OcrException {
        if (inventoryFrame != null) {
            return OcrEngine.recognizeText(inventoryFrame, topLeft, bottomRight, config);
        }
        return provider.reusingLastFrame().extractText(config, topLeft, bottomRight);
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
        PriceReading reading = scanItemPrice(cardIndex, shopItem);
        if (reading.soldOut()) {
            logInfo(routineLogAllianceShopLine("Item " + shopItem.getDisplayName() + " is sold out"));
            return new PriceCheck(BuyResult.SOLD_OUT, 0, 0);
        }
        Integer itemPrice = reading.price();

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

        Integer availableQuantity = inventoryIntegerReaderForCurrentFrame().attemptRecognition(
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

        tapInside(LAYOUT.navigation().allianceButton().asArea());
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

void dismissPurchaseDialog() {
        tapInside(LAYOUT.navigation().closeButton().asArea(), 3, 200);
    }

void openUpPurchaseDialog(int cardIndex) {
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
        return LAYOUT.cardArea(cardNumber, AllianceShopLayout.CardArea.QUANTITY, expertUnlocked, gridScrollOffset);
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

void confirmPurchaseFlow() {
        tapInside(LAYOUT.purchaseDialog().confirmButton().asArea(), 1, 1000);
    }

AllianceShopTabInventory scanConfiguredOffersForTab(
        List<AllianceShopItemEnum> items, Map<AllianceShopItemEnum, Integer> priorities,
        AllianceShopItemEnum.Availability tab) {
        selectedTabFrame = null;
        switchToTabFlow(tab);
        int cardCount = tab == AllianceShopItemEnum.Availability.DAILY
                ? LAYOUT.dailyCardCount() : LAYOUT.visibleCardCount();
        var inventory = new AllianceShopTabInventory(tab, cardCount);
        List<AllianceShopItemEnum> fixedItems = tab == AllianceShopItemEnum.Availability.WEEKLY
                ? items.stream().filter(item -> resolveFixedTemplate(item) != null).toList()
                : List.of();
        List<AllianceShopItemEnum> searchableItems = items.stream()
                .filter(item -> !fixedItems.contains(item)).toList();
        inventoryFrame = selectedTabFrame;
        try {
            for (AllianceShopItemEnum item : fixedItems) {
                scanFixedItemIntoInventory(inventory, item, priorities.get(item));
            }
            scanInventoryPositions(inventory, searchableItems, priorities, 1, LAYOUT.visibleCardCount());
            if (tab == AllianceShopItemEnum.Availability.DAILY) {
                inventoryFrame = scrollTodayToLastRow();
                scanInventoryPositions(inventory, searchableItems, priorities,
                        LAYOUT.visibleCardCount() + 1, LAYOUT.dailyCardCount());
            }
        } finally {
            inventoryFrame = null;
            selectedTabFrame = null;
        }
        long available = inventory.cards().stream()
                .filter(card -> card.state() == AllianceShopTabInventory.State.AVAILABLE).count();
        long soldOut = inventory.cards().stream()
                .filter(card -> card.state() == AllianceShopTabInventory.State.SOLD_OUT).count();
        logInfo(routineLogAllianceShopLine("Inventoried " + tab + ": " + available
                + " eligible offers, " + soldOut + " sold out, " + inventory.failureCount() + " unknown cards"));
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
        PriceCheck check = validateItemPriceFlow(position, item);
        if (check.getOutcome() == BuyResult.SOLD_OUT) {
            inventory.observe(position, item, priority, AllianceShopTabInventory.State.SOLD_OUT, 0, 0);
            logInventoryCard(inventory, inventory.card(position));
        } else if (check.getOutcome() == BuyResult.ERROR) {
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

private RuntimeException purchaseInventory(AllianceShopTabInventory inventory) {
        RuntimeException firstFailure = null;
        for (AllianceShopTabInventory.Card card : inventory.cards()) {
            RuntimeException failure = inventory.failureFor(card.position());
            if (failure != null) {
                failedActions++;
                if (firstFailure == null) firstFailure = failure;
                logWarning(routineLogAllianceShopLine("Could not inventory card " + card.line() + ","
                        + card.column() + " (" + card.item().getDisplayName() + ") in " + inventory.tab()
                        + "; continuing with other offers: " + failure.getMessage()));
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
            return matchesTemplate(template, resolveItemArea(position));
        }
        if (tab != AllianceShopItemEnum.Availability.WEEKLY) return false;
        TemplatesEnum fixed = resolveFixedTemplate(item);
        if (fixed == null) return false;
        return matchesTemplate(fixed, resolveItemArea(position));
    }

private boolean matchesTemplate(TemplatesEnum template, AreaData area) {
        if (inventoryFrame != null) {
            return matchesTemplateInFrame(inventoryFrame, template, area);
        }
        return templateSearchHelper.locatePattern(template, SearchConfig.builder()
                .withMaxAttempts(RETRIES_ITEM_SEARCH_VALUE).withDelay(200L).withArea(area).build()).isFound();
    }

boolean matchesTemplateInFrame(RawImageData frame, TemplatesEnum template, AreaData area) {
        return emuManager.locatePattern(EMULATOR_NUMBER, frame, template,
                area.topLeft(), area.bottomRight(), THRESHOLD_ITEM_MATCH_VALUE).isFound()
                || dev.frostguard.vision.match.OpenCvPatternLocator.locatePatternMono(frame, template.getTemplate(),
                        area.topLeft(), area.bottomRight(), 85).isFound();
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
        return validateItemPriceFlow(position, item).getOutcome() == BuyResult.SOLD_OUT;
    }

private ConfigurationKeyEnum dailyLimitKey(AllianceShopItemEnum item) {
        return switch (item) {
            case PET_CHEST -> ConfigurationKeyEnum.ALLIANCE_SHOP_PET_CHEST_DAILY_LIMIT_INT;
            case PET_FOOD -> ConfigurationKeyEnum.ALLIANCE_SHOP_PET_FOOD_DAILY_LIMIT_INT;
            default -> null;
        };
    }

private ConfigurationKeyEnum dailyUsageKey(AllianceShopItemEnum item) {
        return switch (item) {
            case PET_CHEST -> ConfigurationKeyEnum.ALLIANCE_SHOP_PET_CHEST_DAILY_USAGE_STRING;
            case PET_FOOD -> ConfigurationKeyEnum.ALLIANCE_SHOP_PET_FOOD_DAILY_USAGE_STRING;
            default -> null;
        };
    }

private int dailyUsage(AllianceShopItemEnum item) {
        ConfigurationKeyEnum key = dailyUsageKey(item);
        if (key == null) return 0;
        String value = profile.getConfig(key, String.class);
        if (value == null || value.isBlank()) return 0;
        try {
            String[] parts = value.split(":", -1);
            if (parts.length != 2) throw new IllegalArgumentException();
            java.time.LocalDate date = java.time.LocalDate.parse(parts[0]);
            int count = Integer.parseInt(parts[1]);
            if (count < 0 || date.isAfter(java.time.LocalDate.now(java.time.ZoneOffset.UTC))) throw new IllegalArgumentException();
            return date.equals(java.time.LocalDate.now(java.time.ZoneOffset.UTC)) ? count : 0;
        } catch (RuntimeException failure) {
            throw unknownOutcome("Invalid daily purchase usage for " + item.getDisplayName());
        }
    }

private void saveDailyUsage(AllianceShopItemEnum item, int count) {
        ConfigurationKeyEnum key = dailyUsageKey(item);
        if (key != null && !writeProfileSetting(key, java.time.LocalDate.now(java.time.ZoneOffset.UTC) + ":" + count)) {
            throw unknownOutcome("Could not save daily purchase usage for " + item.getDisplayName());
        }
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
        ConfigurationKeyEnum limitKey = dailyLimitKey(item);
        if (limitKey != null) {
            int limit = profile.getConfig(limitKey, Integer.class);
            if (limit < 0) throw unknownOutcome("Invalid daily limit for " + item.getDisplayName());
            int used = dailyUsage(item);
            if (limit > 0) quantity = Math.min(quantity, Math.max(0, limit - used));
            logInfo(routineLogAllianceShopLine(item.getDisplayName() + " daily limit=" + limit
                    + ", used or reserved=" + used + ", quantity=" + quantity));
            if (quantity == 0) {
                lastOfferState = AllianceShopTabInventory.State.INELIGIBLE;
                return;
            }
        }
        switchToTabFlow(offer.tab());
        if (offer.tab() == AllianceShopItemEnum.Availability.DAILY) ensureTodayPositionVisible(offer.position());
        visitPhase = VisitPhase.PURCHASING;
        performPurchaseSafely(item, offer.price(), offer.quantity(), quantity, offer.position());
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

Integer readCoinsFromShopDetails() {
        logDebug(routineLogAllianceShopLine("Entering shop details to read coins..."));
        tapInside(LAYOUT.navigation().shopDetailsButton().asArea(), 1, 1000);
        Integer coins = scanCurrentCoins();
        tapInside(LAYOUT.navigation().closeButton().asArea(), 3, 200);
        return coins;
    }

private Integer scanCurrentCoins() {
        return integerHelper.attemptRecognition(
                LAYOUT.navigation().coinBalance().topLeft(),
                LAYOUT.navigation().coinBalance().bottomRight(),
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
        return LAYOUT.cardArea(cardNumber, AllianceShopLayout.CardArea.PRICE, expertUnlocked, gridScrollOffset);
    }

void switchToTabFlow(AllianceShopItemEnum.Availability tab) {
        if (tab == selectedShopTab) return;
        switch (tab) {
            case WEEKLY -> tapInside(LAYOUT.navigation().weekTab().touchArea().asArea(), 3, 200);
            case DAILY -> tapInside(LAYOUT.navigation().todayTab().touchArea().asArea(), 3, 200);
            case BOTH -> {


                logDebug(routineLogAllianceShopLine("Item available in both tabs"));
            }
        }
        sleepTask(1500);
        if (tab == AllianceShopItemEnum.Availability.BOTH) {
            throw new IllegalStateException("Cannot confirm an unspecified shop tab");
        }
        boolean today = tab == AllianceShopItemEnum.Availability.DAILY;
        AllianceShopLayout.Tab selectedTab = today ? LAYOUT.navigation().todayTab() : LAYOUT.navigation().weekTab();
        selectedTabFrame = captureShopFrame();
        String label = inventoryStringReader.attemptRecognition(
                selectedTab.labelArea().topLeft(), selectedTab.labelArea().bottomRight(),
                RETRIES_OCR_VALUE, 200L,
                OcrSettingsData.assembler().textLayout(OcrSettingsData.TextLayout.SINGLE_LINE).build(),
                text -> text != null, text -> text);
        var frame = ImageConverter.toBufferedImage(selectedTabFrame);
        String expected = today ? "Today" : "Week";
        if (label == null || !label.trim().equalsIgnoreCase(expected)
                || !AllianceShopTabSelection.selected(frame, today)) {
            String snapshot = captureShopDiagnostic("tab-unconfirmed");
            throw unknownOutcome("Could not confirm selected " + expected + " tab; label=" + label + "; " + snapshot);
        }
        if (today) {
            todayViewport = TodayViewport.TOP;
        }
        gridScrollOffset = 0;
        selectedShopTab = tab;
    }

RawImageData resetTodayToTop() {
        swipe(LAYOUT.scrollGesture().top(), LAYOUT.scrollGesture().bottom(), LAYOUT.scrollGesture().durationMs());
        sleepTask(LAYOUT.scrollGesture().settleMs());
        var bottom = ImageConverter.toBufferedImage(captureShopFrame());
        swipe(LAYOUT.scrollGesture().bottom(), LAYOUT.scrollGesture().top(), LAYOUT.scrollGesture().durationMs());
        sleepTask(LAYOUT.scrollGesture().settleMs());
        RawImageData topFrame = captureShopFrame();
        var top = ImageConverter.toBufferedImage(topFrame);
        int displacement = AllianceShopViewport.scrollOffset(top, bottom);
        if (displacement <= 0) {
            throw unknownOutcome("Could not confirm Today returned to the top; displacement=" + displacement
                    + "; " + captureShopDiagnostic("top-unconfirmed"));
        }
        todayViewport = TodayViewport.TOP;
        gridScrollOffset = 0;
        return topFrame;
    }

RawImageData scrollTodayToLastRow() {
        if (todayViewport == TodayViewport.BOTTOM) {
            return inventoryFrame != null ? inventoryFrame : captureShopFrame();
        }
        RawImageData beforeFrame = inventoryFrame != null ? inventoryFrame : captureShopFrame();
        var before = ImageConverter.toBufferedImage(beforeFrame);
        swipe(LAYOUT.scrollGesture().top(), LAYOUT.scrollGesture().bottom(), LAYOUT.scrollGesture().durationMs());
        sleepTask(LAYOUT.scrollGesture().settleMs());
        RawImageData afterFrame = captureShopFrame();
        var after = ImageConverter.toBufferedImage(afterFrame);
        int offset = AllianceShopViewport.scrollOffset(before, after);
        if (offset <= 0) {
            String snapshot = captureShopDiagnostic("scroll-unconfirmed");
            throw unknownOutcome("Today shop scroll was not confirmed; " + snapshot);
        }
        gridScrollOffset = offset;
        todayViewport = TodayViewport.BOTTOM;
        if (resolveItemArea(LAYOUT.dailyCardCount()).bottomRight().getY() > LAYOUT.lastRowBottomLimit()) {
            String snapshot = captureShopDiagnostic("last-row-incomplete");
            throw unknownOutcome("Today shop last row is not fully visible; " + snapshot);
        }
        return afterFrame;
    }

private void ensureTodayPositionVisible(int position) {
        if (position > LAYOUT.visibleCardCount()) {
            scrollTodayToLastRow();
        } else if (todayViewport == TodayViewport.BOTTOM) {
            var before = ImageConverter.toBufferedImage(captureShopFrame());
            swipe(LAYOUT.scrollGesture().bottom(), LAYOUT.scrollGesture().top(), LAYOUT.scrollGesture().durationMs());
            sleepTask(LAYOUT.scrollGesture().settleMs());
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
        return LAYOUT.cardArea(cardNumber, AllianceShopLayout.CardArea.ITEM, expertUnlocked, gridScrollOffset);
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
        int previousUsage = dailyUsage(shopItem);
        if (dailyUsageKey(shopItem) != null) saveDailyUsage(shopItem, Math.addExact(previousUsage, qty));
        confirmPurchaseFlow();
        sleepTask(1000);
        dismissPurchaseDialog();
        sleepTask(500);
        Integer observedCoins = readCoinsFromShopDetails();
        int expectedCoins = currentCoins - qty * itemPrice;
        if (!coinsConfirmPurchase(observedCoins, currentCoins)) {
            if (observedCoins != null && observedCoins.equals(currentCoins) && dailyUsageKey(shopItem) != null) {
                saveDailyUsage(shopItem, previousUsage);
            }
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
                RuntimeException failure = purchaseInventory(inventory);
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

void chooseQuantity(int qty) {
        if (qty > 1) {
            tapInside(LAYOUT.purchaseDialog().addQuantityButton().asArea(), qty - 1, 300);
        }
    }

private PriceReading scanItemPrice(int cardIndex, AllianceShopItemEnum shopItem) {
        AreaData priceArea = resolvePriceArea(cardIndex);

        String priceText = inventoryStringReaderForCurrentFrame().attemptRecognition(
                priceArea.topLeft(),
                priceArea.bottomRight(),
                RETRIES_OCR_VALUE,
                1000L,

                OcrSettingsData.assembler().textLayout(OcrSettingsData.TextLayout.SINGLE_LINE).build(),
                text -> text != null && !text.isBlank(),
                String::trim);

        if (priceText == null) {
            logWarning(routineLogAllianceShopLine("Could not read price for item: " + shopItem.getDisplayName()));
            return new PriceReading(null, false);
        }

        if (priceText.toLowerCase(java.util.Locale.ROOT).contains("sold out")) {
            return new PriceReading(null, true);
        }
        Integer itemPrice = parseItemPriceLabel(priceText);
        if (itemPrice == null) {
            logWarning(routineLogAllianceShopLine("Could not read price for item: " + shopItem.getDisplayName()
                    + " (OCR text: " + priceText + ")"));
        }
        return new PriceReading(itemPrice, false);
    }

static Integer parseItemPriceLabel(String priceText) {
        if (priceText == null) return null;
        String digits = priceText.replaceAll("[^0-9]", "");
        if (digits.isEmpty()) return null;
        try {
            return Integer.valueOf(digits);
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

private ResilientOcrExecutor<Integer> inventoryIntegerReaderForCurrentFrame() {
        return inventoryFrame == null ? integerHelper : inventoryIntegerReader;
    }

private ResilientOcrExecutor<String> inventoryStringReaderForCurrentFrame() {
        return inventoryFrame == null ? stringHelper : inventoryStringReader;
    }
}
