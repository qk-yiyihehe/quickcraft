package com.yiyihehe.quickcraft;

import com.yiyihehe.quickcraft.render.QuickCrossBoxSortStatus;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.yiyihehe.quickcraft.config.QuickCraftConfigs;
import com.yiyihehe.quickcraft.mixin.HandledScreenAccessor;
import com.yiyihehe.quickcraft.mixin.MerchantScreenAccessor;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.gui.screen.ingame.MerchantScreen;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.entity.Entity;
import net.minecraft.entity.passive.MerchantEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.network.packet.c2s.play.SelectMerchantTradeC2SPacket;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.screen.MerchantScreenHandler;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.TypeFilter;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.Box;
import net.minecraft.village.TradeOffer;
import net.minecraft.village.TradeOfferList;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 村民交易增强：
 * - 中键收藏多条交易，再次中键已收藏交易会逐条取消
 * - 收藏交易会按收藏顺序排在原版交易列表前面
 * - 右键一条交易时，尽可能连续完成该交易
 * - 开启快速交易后，对着村民右键会按顺序自动完成全部收藏交易并关闭界面
 * - 开启持续交易后，自动扫描交互距离内的村民并按顺序完成全部收藏交易
 */
public final class QuickTrade implements ClientModInitializer {
    private static final int ROW_X_OFFSET = 5;
    private static final int ROW_Y_OFFSET = 18;
    private static final int ROW_WIDTH = 88;
    private static final int ROW_HEIGHT = 20;
    private static final int VISIBLE_ROW_COUNT = 7;
    private static final int STAR_X_OFFSET = 1;
    private static final int STAR_Y_OFFSET = 1;
    private static final int OUTPUT_SLOT_ID = 2;
    private static final int MAX_BATCH_TRADES = 512;
    private static final int AUTO_TRADE_TIMEOUT_TICKS = 40;
    private static final int MERCHANT_OPEN_TIMEOUT_TICKS = 20;
    // 开屏失败后的短期退避；离开范围、关闭功能或换档案时由扫描/状态清理负责释放。
    private static final int MERCHANT_RETRY_TICKS = 100;
    // 扫描盒按原版默认实体交互距离外扩，实际目标仍由玩家实体交互范围校验。
    private static final double CONTINUOUS_TRADE_SCAN_RADIUS = 4.5;

    private static final Map<String, List<FavoriteTrade>> FAVORITE_TRADES = new HashMap<>();
    private static final List<FavoriteTrade> GLOBAL_FAVORITE_TRADES = new ArrayList<>();
    private static final Set<String> CONTINUOUS_HANDLED_MERCHANTS = new HashSet<>();
    private static final Map<String, Integer> MERCHANT_OPEN_BACKOFF = new HashMap<>();
    private static boolean lastUseDown;
    private static boolean pendingAutoTrade;
    private static boolean pendingContinuousTrade;
    private static int pendingAutoTradeTicks;
    private static int pendingMerchantTicks;
    private static String pendingMerchantKey;
    private static String currentScreenMerchantKey;
    private static String continuousTaskMerchantKey;
    private static MerchantScreen continuousClaimedScreen;
    private static MerchantScreenHandler continuousClaimedHandler;
    private static TradeOrderState currentOrderState;

    @Override
    public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(this::onClientTick);
    }

    void onClientTick(MinecraftClient client) {
        QuickContainerLock.runForAction(QuickSlotLockAction.TRADE, () -> onClientTickWithSlotPolicy(client));
    }

    private void onClientTickWithSlotPolicy(MinecraftClient client) {
        // 关闭持续交易后不再执行等待中的自动选择/付款/取出；已认领的商人菜单在此关闭并归还付款。
        if (pendingContinuousTrade && !QuickCraftConfigs.isContinuousTradeEnabled()) {
            cancelPendingContinuousTrade(client);
        }

        handleMerchantUseAttempt(client);
        processPendingMerchantOpen(client);
        clearCurrentMerchantKeyIfNeeded(client);

        if (!QuickCraftConfigs.isQuickTradeEnabled() && !pendingContinuousTrade) {
            clearPendingAutoTradeState();
        } else {
            processPendingAutoTrade(client);
        }

        processContinuousTrade(client);

        if (currentOrderState != null && client.currentScreen != currentOrderState.screen()) {
            restoreTradeOrder(
                    currentOrderState.screen(),
                    currentOrderState.offers(),
                    currentOrderState.originalOffers()
            );
            currentOrderState = null;
        }
    }

    public static boolean handleMerchantMouseClicked(MerchantScreen screen, double mouseX, double mouseY, int button) {
        return QuickContainerLock.callForAction(QuickSlotLockAction.TRADE, () -> handleMerchantMouseClickedWithSlotPolicy(screen, mouseX, mouseY, button));
    }

    private static boolean handleMerchantMouseClickedWithSlotPolicy(MerchantScreen screen, double mouseX, double mouseY, int button) {
        bindCurrentMerchant(screen);
        prepareTradeOrder(screen);

        int tradeIndex = findVisibleTradeIndexAt(screen, mouseX, mouseY);
        if (tradeIndex < 0) {
            return false;
        }

        if (button == GLFW.GLFW_MOUSE_BUTTON_MIDDLE && QuickCraftConfigs.isFavoriteTradeEnabled()) {
            toggleFavorite(screen, tradeIndex);
            return true;
        }

        // 交易界面里的右键连续成交由独立开关控制；关闭时交还原版右键行为。
        if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT && QuickCraftConfigs.isQuickTradeRightClickEnabled()) {
            showTradeResult(screen, tradeAllAvailable(screen, tradeIndex, false));
            return true;
        }

        return false;
    }

    public static boolean handleGlobalFavoriteHotkey() {
        MinecraftClient client = MinecraftClient.getInstance();
        if (!QuickCraftConfigs.isFavoriteTradeEnabled() || !(client.currentScreen instanceof MerchantScreen screen)) {
            return false;
        }

        var window = client.getWindow();
        double mouseX = client.mouse.getX() * window.getScaledWidth() / window.getWidth();
        double mouseY = client.mouse.getY() * window.getScaledHeight() / window.getHeight();
        int tradeIndex = findVisibleTradeIndexAt(screen, mouseX, mouseY);
        if (tradeIndex < 0) {
            return false;
        }

        QuickPersistentState.onClientTick(client);
        if (!QuickPersistentState.hasCurrentProfile()) {
            return false;
        }

        TradeOffer offer = getOffer(screen.getScreenHandler().getRecipes(), tradeIndex);
        if (offer == null) {
            return false;
        }

        toggleFavorite(GLOBAL_FAVORITE_TRADES, offer);
        refreshTradeOrder(screen, true);
        QuickPersistentState.saveCurrentProfileState();
        return true;
    }

    public static void prepareTradeOrder(MerchantScreen screen) {
        QuickContainerLock.runForAction(QuickSlotLockAction.TRADE, () -> prepareTradeOrderWithSlotPolicy(screen));
    }

    private static void prepareTradeOrderWithSlotPolicy(MerchantScreen screen) {
        bindCurrentMerchant(screen);
        TradeOfferList offers = screen.getScreenHandler().getRecipes();
        if (offers == null || offers.isEmpty()) {
            return;
        }

        if (currentOrderState != null && currentOrderState.screen() == screen && currentOrderState.offers() == offers
                && currentOrderState.originalOffers().length == offers.size()) {
            return;
        }

        TradeOffer[] originalOffers = offers.toArray(new TradeOffer[0]);
        TradeDisplayOrder displayOrder = buildDisplayOrder(originalOffers, getFavoriteTrades(screen));
        applyDisplayOrder(offers, originalOffers, displayOrder.displayToServerIndex());
        currentOrderState = new TradeOrderState(
                screen,
                offers,
                originalOffers,
                displayOrder.displayToServerIndex(),
                displayOrder.favoriteCount(),
                displayOrder.globalFavorites()
        );

        setIndexStartOffset(screen, 0);
    }

    public static void renderFavoriteStar(MerchantScreen screen, DrawContext context) {
        bindCurrentMerchant(screen);
        prepareTradeOrder(screen);

        if (!QuickCraftConfigs.isFavoriteTradeEnabled() || currentOrderState == null || currentOrderState
                .screen() != screen || currentOrderState.favoriteCount() == 0) {
            return;
        }

        int startOffset = getIndexStartOffset(screen);
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.textRenderer == null) {
            return;
        }

        int rowLeft = getGuiLeft(screen) + ROW_X_OFFSET;
        int firstVisibleFavorite = Math.max(0, startOffset);
        int favoriteEnd = Math.min(currentOrderState.favoriteCount(), startOffset + VISIBLE_ROW_COUNT);
        for (int favoriteIndex = firstVisibleFavorite; favoriteIndex < favoriteEnd; favoriteIndex++) {
            int visibleRow = favoriteIndex - startOffset;
            int rowTop = getGuiTop(screen) + ROW_Y_OFFSET + visibleRow * ROW_HEIGHT;
            context.drawTextWithShadow(
                    client.textRenderer,
                    "★",
                    rowLeft + STAR_X_OFFSET,
                    rowTop + STAR_Y_OFFSET,
                    QuickTradeAccess.getFavoriteStarColor(currentOrderState.globalFavorites()[favoriteIndex])
            );
        }
    }

    private static void handleMerchantUseAttempt(MinecraftClient client) {
        if (client == null || client.player == null) {
            lastUseDown = false;
            return;
        }

        boolean useDown = QuickCraftKeyBindings.isVanillaKeyDown(client, client.options.useKey);
        if (useDown && !lastUseDown && client.currentScreen == null) {
            MerchantEntity merchant = getLookedAtMerchant(client);
            if (merchant != null) {
                // 手动使用另一商人即接管旧持续任务；旧任务不再拥有后续菜单或自动操作。
                abandonContinuousTaskForManualUse();
                pendingMerchantKey = buildMerchantKey(merchant);
                pendingMerchantTicks = 0;

                if (QuickCraftConfigs.isQuickTradeEnabled()) {
                    if (!hasFavoriteTrades(pendingMerchantKey)) {
                        sendStatusMessage(client, Text.translatable("quickcraft.message.trade.no_favorite_saved"));
                    } else {
                        pendingAutoTrade = true;
                        pendingContinuousTrade = false;
                        pendingAutoTradeTicks = 0;
                    }
                }
            }
        }

        lastUseDown = useDown;
    }

    private static void processPendingAutoTrade(MinecraftClient client) {
        if (!pendingAutoTrade) {
            return;
        }

        pendingAutoTradeTicks++;
        MerchantScreen screen = client.currentScreen instanceof MerchantScreen merchantScreen ? merchantScreen : null;
        MerchantScreenHandler handler = screen != null ? screen.getScreenHandler() : getOpenMerchantHandler(client);
        if (handler == null || (!pendingContinuousTrade && screen == null)) {
            if (pendingAutoTradeTicks > AUTO_TRADE_TIMEOUT_TICKS) {
                clearPendingAutoTradeState();
            }
            return;
        }

        if (client.player == null || client.interactionManager == null) {
            clearPendingAutoTradeState();
            return;
        }

        if (screen != null) {
            bindCurrentMerchant(screen);
            prepareTradeOrder(screen);
        }

        TradeOfferList offers = handler.getRecipes();
        if (offers.isEmpty()) {
            if (pendingAutoTradeTicks > AUTO_TRADE_TIMEOUT_TICKS) {
                if (pendingContinuousTrade) {
                    finishPendingAutoTrade(client, TradeResult.BLOCKED);
                } else {
                    clearPendingAutoTradeState();
                }
            }
            return;
        }

        List<FavoriteTrade> favoriteTrades = screen != null ? getFavoriteTrades(screen)
                : getFavoriteTrades(currentScreenMerchantKey);
        boolean dropOutput = QuickCraftConfigs.ContainerTools.DROP_FAVORITE_TRADE_RESULTS.getBooleanValue();
        boolean foundFavorite = false;
        TradeResult result = TradeResult.COMPLETE;
        for (FavoriteTrade favoriteTrade : favoriteTrades) {
            int favoriteIndex = findFavoriteOfferIndex(offers, favoriteTrade);
            if (favoriteIndex < 0) {
                continue;
            }

            foundFavorite = true;
            TradeOffer favoriteOffer = getOffer(offers, favoriteIndex);
            if (favoriteOffer == null || favoriteOffer.isDisabled()) {
                continue;
            }

            TradeResult trade = screen != null
                    ? tradeAllAvailable(screen, favoriteIndex, dropOutput)
                    : tradeAllAvailable(handler, favoriteIndex, dropOutput);
            if (result != TradeResult.LOCKED_PAYMENT_AMBIGUOUS && trade != TradeResult.COMPLETE) {
                result = trade;
            }
        }

        if (!foundFavorite) {
            var message = Text.translatable("quickcraft.message.trade.current_villager_no_favorite");
            if (pendingContinuousTrade) {
                // 仅为探查全局收藏打开的村民没有匹配报价时，直接结束这次检查。
                if (currentScreenMerchantKey != null && FAVORITE_TRADES.containsKey(currentScreenMerchantKey)) {
                    sendStatusMessage(client, message);
                }
                finishPendingAutoTrade(client, TradeResult.COMPLETE);
            } else {
                clearPendingAutoTradeState();
                QuickCrossBoxSortStatus.show(screen, message);
            }
            return;
        }

        finishPendingAutoTrade(client, result);
    }

    private static void processContinuousTrade(MinecraftClient client) {
        if (!QuickCraftConfigs.isContinuousTradeEnabled() || !QuickCraftConfigs.isFavoriteTradeEnabled()) {
            CONTINUOUS_HANDLED_MERCHANTS.clear();
            MERCHANT_OPEN_BACKOFF.clear();
            return;
        }

        tickMerchantBackoff();

        var player = client.player;
        var world = client.world;
        var manager = client.interactionManager;
        if (player == null || world == null || manager == null
                || client.currentScreen != null || pendingAutoTrade || pendingMerchantKey != null) {
            return;
        }

        Box scanBox = player.getBoundingBox().expand(CONTINUOUS_TRADE_SCAN_RADIUS);
        List<MerchantEntity> nearbyMerchants = world.getEntitiesByType(
                TypeFilter.instanceOf(MerchantEntity.class),
                scanBox,
                merchant -> !merchant.isRemoved() && player.canInteractWithEntity(merchant, 0.0)
        );
        Set<String> nearbyKeys = new HashSet<>();
        for (MerchantEntity merchant : nearbyMerchants) {
            nearbyKeys.add(buildMerchantKey(merchant));
        }
        CONTINUOUS_HANDLED_MERCHANTS.retainAll(nearbyKeys);
        MERCHANT_OPEN_BACKOFF.keySet().retainAll(nearbyKeys);

        MerchantEntity target = nearbyMerchants.stream().filter(
                merchant -> !CONTINUOUS_HANDLED_MERCHANTS.contains(buildMerchantKey(merchant))
        ).filter(merchant -> !MERCHANT_OPEN_BACKOFF.containsKey(buildMerchantKey(merchant))).filter(
                merchant -> hasFavoriteTrades(buildMerchantKey(merchant))
        ).min(
                (left, right) -> Double.compare(
                        player.squaredDistanceTo(left),
                        player.squaredDistanceTo(right)
                )
        ).orElse(null);
        if (target == null) {
            return;
        }

        pendingMerchantKey = buildMerchantKey(target);
        pendingMerchantTicks = 0;
        pendingAutoTrade = true;
        pendingContinuousTrade = true;
        pendingAutoTradeTicks = 0;
        continuousTaskMerchantKey = pendingMerchantKey;
        continuousClaimedScreen = null;
        continuousClaimedHandler = null;
        manager.interactEntity(player, target, Hand.MAIN_HAND);
    }

    private static void tickMerchantBackoff() {
        MERCHANT_OPEN_BACKOFF.entrySet().removeIf(entry -> {
            entry.setValue(entry.getValue() - 1);
            return entry.getValue() <= 0;
        });
    }

    /**
     * 兼容未被 setScreen 拦截的边界调用；正常持续交易不会创建前台 MerchantScreen。
     */
    public static boolean shouldHideContinuousTradeScreen(MerchantScreen screen) {
        return pendingContinuousTrade && QuickCraftConfigs.isContinuousTradeEnabled() && MinecraftClient
                .getInstance().currentScreen == screen;
    }

    public static boolean shouldSuppressContinuousTradeScreenOpen() {
        return pendingContinuousTrade && QuickCraftConfigs.isContinuousTradeEnabled();
    }

    private static void processPendingMerchantOpen(MinecraftClient client) {
        if (pendingMerchantKey == null) {
            return;
        }

        pendingMerchantTicks++;
        MerchantScreen screen = client.currentScreen instanceof MerchantScreen merchantScreen ? merchantScreen : null;
        MerchantScreenHandler handler = screen != null ? screen.getScreenHandler() : getOpenMerchantHandler(client);
        if (screen != null || handler != null) {
            bindPendingMerchant(screen, handler);
            return;
        }

        if (pendingMerchantTicks > MERCHANT_OPEN_TIMEOUT_TICKS) {
            if (pendingContinuousTrade) {
                MERCHANT_OPEN_BACKOFF.put(pendingMerchantKey, MERCHANT_RETRY_TICKS);
            }
            pendingMerchantKey = null;
            pendingMerchantTicks = 0;
        }
    }

    private static void clearCurrentMerchantKeyIfNeeded(MinecraftClient client) {
        if (!(client.currentScreen instanceof MerchantScreen) && getOpenMerchantHandler(client) == null) {
            currentScreenMerchantKey = null;
        }
    }

    private static MerchantScreenHandler getOpenMerchantHandler(MinecraftClient client) {
        if (client == null || client.player == null) {
            return null;
        }

        if (client.player.currentScreenHandler instanceof MerchantScreenHandler handler && handler.syncId != 0) {
            return handler;
        }

        return null;
    }

    private static TradeResult tradeAllAvailable(MerchantScreen screen, int tradeIndex, boolean dropOutput) {
        return tradeAllAvailable(screen.getScreenHandler(), tradeIndex, () -> selectTrade(screen, tradeIndex), dropOutput);
    }

    private static TradeResult tradeAllAvailable(MerchantScreenHandler handler, int tradeIndex, boolean dropOutput) {
        return tradeAllAvailable(handler, tradeIndex, () -> selectTrade(handler, tradeIndex), dropOutput);
    }

    private static TradeResult tradeAllAvailable(
            MerchantScreenHandler handler,
            int tradeIndex,
            Runnable selectTradeAction,
            boolean dropOutput
    ) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player == null || client.interactionManager == null) {
            return TradeResult.BLOCKED;
        }

        TradeOffer offer = getOffer(handler.getRecipes(), tradeIndex);
        if (offer == null) {
            return TradeResult.BLOCKED;
        }
        if (offer.isDisabled()) {
            return TradeResult.COMPLETE;
        }

        if (needsExplicitPayments(handler, offer)) {
            return tradeWithExplicitPayments(client, handler, tradeIndex, offer, dropOutput);
        }
        selectTradeAction.run();

        for (int attempt = 0; attempt < MAX_BATCH_TRADES; attempt++) {
            if (!handler.getSlot(OUTPUT_SLOT_ID).hasStack()) {
                if (needsExplicitPayments(handler, offer)) {
                    return tradeWithExplicitPayments(client, handler, tradeIndex, offer, dropOutput);
                }
                selectTradeAction.run();
                if (!handler.getSlot(OUTPUT_SLOT_ID).hasStack()) {
                    TradeOffer currentOffer = getOffer(handler.getRecipes(), tradeIndex);
                    return currentOffer == null || !currentOffer.isDisabled() ? TradeResult.BLOCKED
                            : TradeResult.COMPLETE;
                }
            }

            if (!takeTradeOutput(client, handler, offer, dropOutput)) {
                return TradeResult.BLOCKED;
            }
        }

        return TradeResult.COMPLETE;
    }

    private static boolean takeTradeOutput(
            MinecraftClient client,
            MerchantScreenHandler handler,
            TradeOffer offer,
            boolean dropOutput
    ) {
        var player = client.player;
        var manager = client.interactionManager;
        if (player == null || manager == null) {
            return false;
        }
        ItemStack output = handler.getSlot(OUTPUT_SLOT_ID).getStack();
        if (dropOutput) {
            if (!handler.getCursorStack().isEmpty() || !ItemStack.areEqual(output, offer.getSellItem())) {
                return false;
            }

            // 丢弃后背包数量不变，用客户端配方的成交次数判断是否继续。
            int previousUses = offer.getUses();
            manager.clickSlot(handler.syncId, OUTPUT_SLOT_ID, 1, SlotActionType.THROW, player);
            return offer.getUses() > previousUses;
        }

        ItemStack resultTemplate = output.copy();
        int beforeCount = countMatchingItems(player.getInventory(), resultTemplate);
        QuickSlotTransfer.quickMove(client, handler, OUTPUT_SLOT_ID, QuickSlotTransfer::isPlayerStorageSlot, true);
        return countMatchingItems(player.getInventory(), resultTemplate) > beforeCount;
    }

    private static boolean needsExplicitPayments(MerchantScreenHandler handler, TradeOffer offer) {
        ItemStack first = offer.getDisplayedFirstBuyItem();
        ItemStack second = offer.getDisplayedSecondBuyItem();
        boolean hasLockedDestination = false;
        for (int id = 3; id < handler.slots.size(); id++) {
            if (!QuickContainerLock.isLockedSlot(handler, id)) {
                continue;
            }
            hasLockedDestination = true;
            ItemStack stack = handler.getSlot(id).getStack();
            if (!stack.isEmpty() && (stack.isOf(first.getItem()) || (!second.isEmpty() && stack.isOf(
                    second.getItem()
            )))) {
                return true;
            }
        }
        // 选择交易也会把旧付款退回背包，目的锁格同样不能交给服务端自行选择。
        return hasLockedDestination && (handler.getSlot(0).hasStack() || handler.getSlot(1).hasStack());
    }

    private static TradeResult tradeWithExplicitPayments(
            MinecraftClient client,
            MerchantScreenHandler handler,
            int tradeIndex,
            TradeOffer offer,
            boolean dropOutput
    ) {
        TradeResult preparation = prepareExplicitPayments(client, handler, tradeIndex, offer);
        if (preparation != TradeResult.COMPLETE) {
            return preparation;
        }
        try {
            for (int attempt = 0; attempt < MAX_BATCH_TRADES && !offer.isDisabled(); attempt++) {
                if (!fillExplicitPayment(client, handler, 0, offer.getDisplayedFirstBuyItem()) || !fillExplicitPayment(
                        client,
                        handler,
                        1,
                        offer.getDisplayedSecondBuyItem()
                )) {
                    return TradeResult.BLOCKED;
                }
                ItemStack expected = offer.copySellItem();
                ItemStack actual = handler.getSlot(OUTPUT_SLOT_ID).getStack();
                if (!ItemStack.areItemsAndComponentsEqual(actual, expected) || actual.getCount() != expected
                        .getCount()) {
                    return TradeResult.BLOCKED;
                }
                if (!takeTradeOutput(client, handler, offer, dropOutput) || !handler.getCursorStack().isEmpty()) {
                    return TradeResult.BLOCKED;
                }
            }
            return TradeResult.COMPLETE;
        } finally {
            clearExplicitPayments(client, handler);
        }
    }

    private static TradeResult prepareExplicitPayments(
            MinecraftClient client,
            MerchantScreenHandler handler,
            int tradeIndex,
            TradeOffer offer
    ) {
        ItemStack first = offer.getDisplayedFirstBuyItem();
        ItemStack second = offer.getDisplayedSecondBuyItem();
        TradeOffer[] serverOrder = currentOrderState != null && currentOrderState.offers() == handler.getRecipes()
                ? currentOrderState.originalOffers()
                : handler.getRecipes().toArray(TradeOffer[]::new);
        TradeOffer matched = null;
        for (TradeOffer candidate : serverOrder) {
            if (candidate.matchesBuyItems(first, second)) {
                matched = candidate;
                break;
            }
        }
        if (matched != offer) {
            return TradeResult.LOCKED_PAYMENT_AMBIGUOUS;
        }
        var connection = client.getNetworkHandler();
        if (client.player == null || client.interactionManager == null || !handler.getCursorStack().isEmpty()
                || connection == null) {
            return TradeResult.BLOCKED;
        }
        // 原版对 -1 不执行自动补料；清除选中提示后，只发送明确来源的取放。
        connection.sendPacket(new SelectMerchantTradeC2SPacket(-1));
        handler.setRecipeIndex(tradeIndex);
        if (!clearExplicitPayments(client, handler)) {
            return TradeResult.BLOCKED;
        }
        return TradeResult.COMPLETE;
    }

    private static boolean clearExplicitPayments(MinecraftClient client, MerchantScreenHandler handler) {
        var player = client.player;
        if (player == null || player.currentScreenHandler != handler || !handler.getCursorStack().isEmpty()) {
            return false;
        }
        for (int id = 0; id < 2; id++) {
            if (handler.getSlot(id).hasStack()) {
                QuickSlotTransfer.quickMove(client, handler, id, QuickSlotTransfer::isPlayerStorageSlot, true);
                if (handler.getSlot(id).hasStack() || !handler.getCursorStack().isEmpty()) {
                    return false;
                }
            }
        }
        return true;
    }

    private static boolean fillExplicitPayment(
            MinecraftClient client,
            MerchantScreenHandler handler,
            int target,
            ItemStack cost
    ) {
        var player = client.player;
        var manager = client.interactionManager;
        if (player == null || manager == null) {
            return false;
        }
        if (cost.isEmpty()) {
            return !handler.getSlot(target).hasStack();
        }
        ItemStack existing = handler.getSlot(target).getStack();
        if (!existing.isEmpty() && !ItemStack.areItemsAndComponentsEqual(existing, cost)) {
            return false;
        }
        for (int id = 3; id < handler.slots.size(); id++) {
            int missing = cost.getCount() - handler.getSlot(target).getStack().getCount();
            if (missing <= 0) {
                return true;
            }
            var source = handler.getSlot(id);
            if (QuickContainerLock.isLockedSlot(handler, source) || !source.canTakeItems(player) || !ItemStack
                    .areItemsAndComponentsEqual(source.getStack(), cost)) {
                continue;
            }
            int amount = Math.min(missing, source.getStack().getCount());
            manager.clickSlot(handler.syncId, id, 0, SlotActionType.PICKUP, player);
            ItemStack cursor = handler.getCursorStack();
            if (!ItemStack.areItemsAndComponentsEqual(cursor, cost)) {
                return false;
            }
            if (cursor.getCount() <= amount) {
                manager.clickSlot(handler.syncId, target, 0, SlotActionType.PICKUP, player);
            } else {
                for (int placed = 0; placed < amount; placed++) {
                    manager.clickSlot(
                            handler.syncId,
                            target,
                            1,
                            SlotActionType.PICKUP,
                            player
                    );
                }
                manager.clickSlot(handler.syncId, id, 0, SlotActionType.PICKUP, player);
            }
            if (!handler.getCursorStack().isEmpty()) {
                return false;
            }
        }
        return handler.getSlot(target).getStack().getCount() >= cost.getCount();
    }

    private static void selectTrade(MerchantScreen screen, int tradeIndex) {
        MinecraftClient client = MinecraftClient.getInstance();
        MerchantScreenHandler handler = screen.getScreenHandler();
        int serverTradeIndex = toServerTradeIndex(screen, tradeIndex);

        setSelectedIndex(screen, tradeIndex);
        handler.setRecipeIndex(tradeIndex);
        handler.switchTo(tradeIndex);

        if (client.getNetworkHandler() != null) {
            client.getNetworkHandler().sendPacket(new SelectMerchantTradeC2SPacket(serverTradeIndex));
        }
    }

    private static void selectTrade(MerchantScreenHandler handler, int tradeIndex) {
        MinecraftClient client = MinecraftClient.getInstance();
        handler.setRecipeIndex(tradeIndex);
        handler.switchTo(tradeIndex);

        if (client.getNetworkHandler() != null) {
            client.getNetworkHandler().sendPacket(new SelectMerchantTradeC2SPacket(tradeIndex));
        }
    }

    public static void syncRecipeIndex(MerchantScreen screen) {
        QuickContainerLock.runForAction(QuickSlotLockAction.TRADE, () -> syncRecipeIndexWithSlotPolicy(screen));
    }

    private static void syncRecipeIndexWithSlotPolicy(MerchantScreen screen) {
        bindCurrentMerchant(screen);
        prepareTradeOrder(screen);

        MerchantScreenHandler handler = screen.getScreenHandler();
        int displayTradeIndex = getSelectedIndex(screen);
        if (displayTradeIndex < 0) {
            return;
        }
        MinecraftClient client = MinecraftClient.getInstance();
        TradeOffer offer = getOffer(handler.getRecipes(), displayTradeIndex);
        if (offer != null && needsExplicitPayments(handler, offer)) {
            TradeResult preparation = prepareExplicitPayments(client, handler, displayTradeIndex, offer);
            if (preparation == TradeResult.LOCKED_PAYMENT_AMBIGUOUS) {
                sendStatusMessage(client, Text.translatable("quickcraft.message.trade.locked_payment_ambiguous"));
                return;
            }
            if (preparation != TradeResult.COMPLETE) {
                return;
            }
            if (!offer.isDisabled()) {
                fillExplicitPayment(client, handler, 0, offer.getDisplayedFirstBuyItem());
                fillExplicitPayment(client, handler, 1, offer.getDisplayedSecondBuyItem());
            }
            return;
        }

        int serverTradeIndex = toServerTradeIndex(screen, displayTradeIndex);
        handler.setRecipeIndex(displayTradeIndex);
        handler.switchTo(displayTradeIndex);

        ClientPlayNetworkHandler networkHandler = client.getNetworkHandler();
        if (networkHandler != null) {
            networkHandler.sendPacket(new SelectMerchantTradeC2SPacket(serverTradeIndex));
        }
    }

    private static int findVisibleTradeIndexAt(MerchantScreen screen, double mouseX, double mouseY) {
        TradeOfferList offers = screen.getScreenHandler().getRecipes();
        if (offers.isEmpty()) {
            return -1;
        }

        int guiLeft = getGuiLeft(screen);
        int guiTop = getGuiTop(screen);
        int startOffset = getIndexStartOffset(screen);

        for (int visibleRow = 0; visibleRow < VISIBLE_ROW_COUNT; visibleRow++) {
            int rowLeft = guiLeft + ROW_X_OFFSET;
            int rowTop = guiTop + ROW_Y_OFFSET + visibleRow * ROW_HEIGHT;
            if (mouseX < rowLeft || mouseX >= rowLeft + ROW_WIDTH) {
                continue;
            }
            if (mouseY < rowTop || mouseY >= rowTop + ROW_HEIGHT) {
                continue;
            }

            int tradeIndex = startOffset + visibleRow;
            return tradeIndex < offers.size() ? tradeIndex : -1;
        }

        return -1;
    }

    private static void toggleFavorite(MerchantScreen screen, int tradeIndex) {
        if (!QuickCraftConfigs.isFavoriteTradeEnabled()) {
            return;
        }

        bindCurrentMerchant(screen);
        String merchantKey = getCurrentMerchantKey(screen);
        if (merchantKey == null) {
            return;
        }

        TradeOfferList offers = screen.getScreenHandler().getRecipes();
        TradeOffer offer = getOffer(offers, tradeIndex);
        if (offer == null) {
            return;
        }

        List<FavoriteTrade> favoriteTrades = FAVORITE_TRADES.computeIfAbsent(merchantKey, ignored -> new ArrayList<>());
        toggleFavorite(favoriteTrades, offer);
        if (favoriteTrades.isEmpty()) {
            FAVORITE_TRADES.remove(merchantKey);
        }
        refreshTradeOrder(screen, true);
        QuickPersistentState.saveCurrentProfileState();
    }

    private static void toggleFavorite(List<FavoriteTrade> favoriteTrades, TradeOffer offer) {
        int favoriteIndex = findFavoriteTradeIndex(favoriteTrades, offer);
        if (favoriteIndex >= 0) {
            favoriteTrades.remove(favoriteIndex);
        } else {
            favoriteTrades.add(FavoriteTrade.from(offer));
        }
    }

    private static int findFavoriteTradeIndex(List<FavoriteTrade> favoriteTrades, TradeOffer offer) {
        for (int index = 0; index < favoriteTrades.size(); index++) {
            if (favoriteTrades.get(index).matches(offer)) {
                return index;
            }
        }
        return -1;
    }

    private static int findFavoriteOfferIndex(TradeOfferList offers, FavoriteTrade favoriteTrade) {
        if (!QuickCraftConfigs.isFavoriteTradeEnabled() || favoriteTrade == null || offers == null) {
            return -1;
        }

        for (int index = 0; index < offers.size(); index++) {
            if (favoriteTrade.matches(offers.get(index))) {
                return index;
            }
        }

        return -1;
    }

    private static TradeOffer getOffer(TradeOfferList offers, int tradeIndex) {
        if (offers == null || tradeIndex < 0 || tradeIndex >= offers.size()) {
            return null;
        }
        return offers.get(tradeIndex);
    }

    public static TradeOffer getValidOfferForCurrentOrder(
            TradeOfferList offers,
            ItemStack firstBuyItem,
            ItemStack secondBuyItem,
            int tradeIndex
    ) {
        return getValidOfferForCurrentOrder(
                offers,
                firstBuyItem,
                secondBuyItem,
                tradeIndex,
                () -> offers.getValidOffer(firstBuyItem, secondBuyItem, tradeIndex)
        );
    }

    public static TradeOffer getValidOfferForCurrentOrder(
            TradeOfferList offers,
            ItemStack firstBuyItem,
            ItemStack secondBuyItem,
            int tradeIndex,
            java.util.function.Supplier<TradeOffer> original
    ) {
        if (tradeIndex == 0
                && !offers.isEmpty()
                && currentOrderState != null
                && currentOrderState.favoriteCount() > 0
                && currentOrderState.offers() == offers
                && currentOrderState.screen().getScreenHandler().getRecipes() == offers) {
            TradeOffer firstOffer = offers.get(0);
            return firstOffer.matchesBuyItems(firstBuyItem, secondBuyItem) ? firstOffer : null;
        }

        return original.get();
    }

    private static int countMatchingItems(PlayerInventory inventory, ItemStack template) {
        if (template.isEmpty()) {
            return 0;
        }

        int total = 0;
        for (int slot = 0; slot < 36; slot++) {
            ItemStack stack = inventory.getStack(slot);
            if (ItemStack.areItemsAndComponentsEqual(stack, template)) {
                total += stack.getCount();
            }
        }
        return total;
    }

    private static void sendStatusMessage(MinecraftClient client, Text text) {
        if (client.player == null) {
            return;
        }
        client.player.sendMessage(text, true);
    }

    private static void showTradeResult(MerchantScreen screen, TradeResult result) {
        if (result.messageKey != null) {
            QuickCrossBoxSortStatus.show(screen, Text.translatable(result.messageKey));
        }
    }

    private static void finishPendingAutoTrade(MinecraftClient client, TradeResult result) {
        showTradeResult(null, result);

        if (pendingContinuousTrade && currentScreenMerchantKey != null) {
            CONTINUOUS_HANDLED_MERCHANTS.add(currentScreenMerchantKey);
        }

        if (client.player != null && (client.currentScreen instanceof MerchantScreen || getOpenMerchantHandler(
                client
        ) != null)) {
            client.player.closeHandledScreen();
        }

        clearPendingAutoTradeState();
    }

    private static void clearPendingAutoTradeState() {
        pendingAutoTrade = false;
        pendingContinuousTrade = false;
        pendingAutoTradeTicks = 0;
        continuousTaskMerchantKey = null;
        continuousClaimedScreen = null;
        continuousClaimedHandler = null;
    }

    private static void abandonContinuousTaskForManualUse() {
        if (!pendingContinuousTrade) {
            return;
        }
        clearPendingAutoTradeState();
    }

    private static void cancelPendingContinuousTrade(MinecraftClient client) {
        MerchantScreen screen = client.currentScreen instanceof MerchantScreen merchantScreen ? merchantScreen : null;
        MerchantScreenHandler handler = screen != null ? screen.getScreenHandler() : getOpenMerchantHandler(client);
        boolean ownsClaimedMenu = continuousTaskMerchantKey != null && ((continuousClaimedScreen != null
                && screen == continuousClaimedScreen) || (continuousClaimedHandler != null
                        && handler == continuousClaimedHandler));
        boolean ownsPendingOpen = pendingMerchantKey != null && pendingMerchantKey.equals(continuousTaskMerchantKey);
        boolean ownsCurrentBinding = ownsClaimedMenu && continuousTaskMerchantKey.equals(currentScreenMerchantKey);

        clearPendingAutoTradeState();
        if (ownsPendingOpen) {
            pendingMerchantKey = null;
        }
        pendingMerchantTicks = 0;
        if (ownsClaimedMenu && client.player != null) {
            client.player.closeHandledScreen();
        }
        if (ownsCurrentBinding) {
            currentScreenMerchantKey = null;
        }
    }

    private static void refreshTradeOrder(MerchantScreen screen, boolean resetScroll) {
        bindCurrentMerchant(screen);
        TradeOfferList offers = screen.getScreenHandler().getRecipes();
        if (offers == null || offers.isEmpty()) {
            return;
        }

        TradeOffer[] originalOffers = currentOrderState != null && currentOrderState.screen() == screen
                && currentOrderState.offers() == offers && currentOrderState.originalOffers().length == offers.size()
                ? currentOrderState.originalOffers()
                : offers.toArray(new TradeOffer[0]);

        TradeDisplayOrder displayOrder = buildDisplayOrder(originalOffers, getFavoriteTrades(screen));
        applyDisplayOrder(offers, originalOffers, displayOrder.displayToServerIndex());
        currentOrderState = new TradeOrderState(
                screen,
                offers,
                originalOffers,
                displayOrder.displayToServerIndex(),
                displayOrder.favoriteCount(),
                displayOrder.globalFavorites()
        );

        if (resetScroll) {
            setIndexStartOffset(screen, 0);
        }
    }

    private static void restoreTradeOrder(
            MerchantScreen screen,
            TradeOfferList expectedOffers,
            TradeOffer[] originalOffers
    ) {
        TradeOfferList offers = screen.getScreenHandler().getRecipes();
        if (offers == null || offers != expectedOffers || originalOffers == null || offers
                .size() != originalOffers.length) {
            return;
        }

        for (int index = 0; index < originalOffers.length; index++) {
            offers.set(index, originalOffers[index]);
        }
    }

    private static TradeDisplayOrder buildDisplayOrder(
            TradeOffer[] originalOffers,
            List<FavoriteTrade> favoriteTrades
    ) {
        int[] displayToServerIndex = new int[originalOffers.length];
        boolean[] pinnedServerIndices = new boolean[originalOffers.length];
        boolean[] globalFavorites = new boolean[originalOffers.length];
        int displayIndex = 0;

        if (QuickCraftConfigs.isFavoriteTradeEnabled()) {
            for (FavoriteTrade favoriteTrade : favoriteTrades) {
                int serverIndex = findFavoriteOfferIndex(originalOffers, favoriteTrade, pinnedServerIndices);
                if (serverIndex >= 0) {
                    globalFavorites[displayIndex] = findFavoriteTradeIndex(
                            GLOBAL_FAVORITE_TRADES,
                            originalOffers[serverIndex]
                    ) >= 0;
                    displayToServerIndex[displayIndex++] = serverIndex;
                    pinnedServerIndices[serverIndex] = true;
                }
            }
        }

        int favoriteCount = displayIndex;
        for (int serverIndex = 0; serverIndex < originalOffers.length; serverIndex++) {
            if (!pinnedServerIndices[serverIndex]) {
                displayToServerIndex[displayIndex++] = serverIndex;
            }
        }
        return new TradeDisplayOrder(displayToServerIndex, favoriteCount, globalFavorites);
    }

    private static void applyDisplayOrder(
            TradeOfferList offers,
            TradeOffer[] originalOffers,
            int[] displayToServerIndex
    ) {
        if (offers.size() != originalOffers.length || originalOffers.length != displayToServerIndex.length) {
            return;
        }

        for (int displayIndex = 0; displayIndex < displayToServerIndex.length; displayIndex++) {
            offers.set(displayIndex, originalOffers[displayToServerIndex[displayIndex]]);
        }
    }

    private static int toServerTradeIndex(MerchantScreen screen, int displayTradeIndex) {
        if (currentOrderState == null || currentOrderState.screen() != screen) {
            return displayTradeIndex;
        }
        if (displayTradeIndex < 0 || displayTradeIndex >= currentOrderState.displayToServerIndex().length) {
            return displayTradeIndex;
        }
        return currentOrderState.displayToServerIndex()[displayTradeIndex];
    }

    private static int getGuiLeft(HandledScreen<?> screen) {
        return ((HandledScreenAccessor) screen).quickcraft$getGuiLeft();
    }

    private static int getGuiTop(HandledScreen<?> screen) {
        return ((HandledScreenAccessor) screen).quickcraft$getGuiTop();
    }

    private static int getIndexStartOffset(MerchantScreen screen) {
        return ((MerchantScreenAccessor) screen).quickcraft$getIndexStartOffset();
    }

    private static void setIndexStartOffset(MerchantScreen screen, int value) {
        ((MerchantScreenAccessor) screen).quickcraft$setIndexStartOffset(Math.max(0, value));
    }

    private static void setSelectedIndex(MerchantScreen screen, int value) {
        ((MerchantScreenAccessor) screen).quickcraft$setSelectedIndex(value);
    }

    private static int getSelectedIndex(MerchantScreen screen) {
        return ((MerchantScreenAccessor) screen).quickcraft$getSelectedIndex();
    }

    private static void bindCurrentMerchant(MerchantScreen screen) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client == null || client.currentScreen != screen) {
            return;
        }

        if (currentScreenMerchantKey == null && pendingMerchantKey != null) {
            bindPendingMerchant(screen, screen.getScreenHandler());
        }
    }

    private static void bindPendingMerchant(MerchantScreen screen, MerchantScreenHandler handler) {
        currentScreenMerchantKey = pendingMerchantKey;
        if (pendingContinuousTrade && pendingMerchantKey.equals(continuousTaskMerchantKey)) {
            continuousClaimedScreen = screen;
            continuousClaimedHandler = handler;
        }
        pendingMerchantKey = null;
        pendingMerchantTicks = 0;
    }

    private static String getCurrentMerchantKey(MerchantScreen screen) {
        bindCurrentMerchant(screen);
        return currentScreenMerchantKey;
    }

    private static List<FavoriteTrade> getFavoriteTrades(MerchantScreen screen) {
        String merchantKey = getCurrentMerchantKey(screen);
        return getFavoriteTrades(merchantKey);
    }

    private static boolean hasFavoriteTrades(String merchantKey) {
        return !GLOBAL_FAVORITE_TRADES.isEmpty() || FAVORITE_TRADES.containsKey(merchantKey);
    }

    private static List<FavoriteTrade> getFavoriteTrades(String merchantKey) {
        List<FavoriteTrade> merchantFavorites = FAVORITE_TRADES.getOrDefault(merchantKey, List.of());
        if (merchantFavorites.isEmpty()) {
            return GLOBAL_FAVORITE_TRADES;
        }
        if (GLOBAL_FAVORITE_TRADES.isEmpty()) {
            return merchantFavorites;
        }

        List<FavoriteTrade> combined = new ArrayList<>(merchantFavorites);
        for (FavoriteTrade globalFavorite : GLOBAL_FAVORITE_TRADES) {
            if (merchantFavorites.stream().noneMatch(globalFavorite::matches)) {
                combined.add(globalFavorite);
            }
        }
        return combined;
    }

    private static String buildMerchantKey(MerchantEntity merchant) {
        return merchant.getUuidAsString();
    }

    private static MerchantEntity getLookedAtMerchant(MinecraftClient client) {
        HitResult hitResult = client.crosshairTarget;
        if (!(hitResult instanceof EntityHitResult entityHitResult)) {
            return null;
        }

        Entity entity = entityHitResult.getEntity();
        return entity instanceof MerchantEntity merchant ? merchant : null;
    }

    private static int findFavoriteOfferIndex(
            TradeOffer[] offers,
            FavoriteTrade favoriteTrade,
            boolean[] excludedIndices
    ) {
        if (!QuickCraftConfigs.isFavoriteTradeEnabled() || favoriteTrade == null || offers == null
                || excludedIndices == null || offers.length != excludedIndices.length) {
            return -1;
        }

        for (int index = 0; index < offers.length; index++) {
            if (!excludedIndices[index] && favoriteTrade.matches(offers[index])) {
                return index;
            }
        }

        return -1;
    }

    static void clearPersistentState() {
        FAVORITE_TRADES.clear();
        GLOBAL_FAVORITE_TRADES.clear();
        CONTINUOUS_HANDLED_MERCHANTS.clear();
        MERCHANT_OPEN_BACKOFF.clear();
        currentOrderState = null;
        clearPendingAutoTradeState();
        pendingMerchantKey = null;
        currentScreenMerchantKey = null;
        pendingMerchantTicks = 0;
        lastUseDown = false;
    }

    static void loadPersistentState(JsonObject root, RegistryWrapper.WrapperLookup registryLookup) {
        JsonObject state = getObject(root, "quickTrade");
        if (state == null) {
            return;
        }

        GLOBAL_FAVORITE_TRADES.addAll(readFavorites(state.get("globalFavoriteTrades"), registryLookup));
        JsonObject favoriteTrades = getObject(state, "favoriteTrades");
        if (favoriteTrades == null) {
            return;
        }

        for (Map.Entry<String, JsonElement> entry : favoriteTrades.entrySet()) {
            List<FavoriteTrade> loadedFavorites = readFavorites(entry.getValue(), registryLookup);
            if (!loadedFavorites.isEmpty()) {
                FAVORITE_TRADES.put(entry.getKey(), loadedFavorites);
            }
        }
    }

    private static List<FavoriteTrade> readFavorites(JsonElement value, RegistryWrapper.WrapperLookup registryLookup) {
        List<FavoriteTrade> favorites = new ArrayList<>();
        if (value != null && value.isJsonArray()) {
            for (JsonElement element : value.getAsJsonArray()) {
                if (element.isJsonObject()) {
                    FavoriteTrade favorite = FavoriteTrade.fromJson(element.getAsJsonObject(), registryLookup);
                    if (favorite != null) {
                        favorites.add(favorite);
                    }
                }
            }
        } else if (value != null && value.isJsonObject()) {
            FavoriteTrade favorite = FavoriteTrade.fromJson(value.getAsJsonObject(), registryLookup);
            if (favorite != null) {
                favorites.add(favorite);
            }
        }
        return favorites;
    }

    static void writePersistentState(JsonObject root, RegistryWrapper.WrapperLookup registryLookup) {
        JsonObject state = new JsonObject();
        JsonObject favoriteTrades = new JsonObject();
        for (Map.Entry<String, List<FavoriteTrade>> entry : FAVORITE_TRADES.entrySet()) {
            favoriteTrades.add(entry.getKey(), writeFavorites(entry.getValue(), registryLookup));
        }
        state.add("favoriteTrades", favoriteTrades);
        state.add("globalFavoriteTrades", writeFavorites(GLOBAL_FAVORITE_TRADES, registryLookup));
        root.add("quickTrade", state);
    }

    private static JsonArray writeFavorites(List<FavoriteTrade> favorites, RegistryWrapper.WrapperLookup registryLookup) {
        JsonArray array = new JsonArray();
        for (FavoriteTrade favorite : favorites) {
            array.add(favorite.toJson(registryLookup));
        }
        return array;
    }

    private static JsonObject getObject(JsonObject root, String key) {
        JsonElement element = root != null && root.has(key) ? root.get(key) : null;
        return element != null && element.isJsonObject() ? element.getAsJsonObject() : null;
    }

    private enum TradeResult {
        COMPLETE(null), BLOCKED("quickcraft.message.trade.blocked"), LOCKED_PAYMENT_AMBIGUOUS(
                "quickcraft.message.trade.locked_payment_ambiguous");

        private final String messageKey;

        TradeResult(String messageKey) {
            this.messageKey = messageKey;
        }
    }

    private record TradeOrderState(
            MerchantScreen screen,
            TradeOfferList offers,
            TradeOffer[] originalOffers,
            int[] displayToServerIndex,
            int favoriteCount,
            boolean[] globalFavorites
    ) {
    }

    private record TradeDisplayOrder(int[] displayToServerIndex, int favoriteCount, boolean[] globalFavorites) {
    }

    private record FavoriteTrade(ItemStack firstBuyItem, ItemStack secondBuyItem, ItemStack sellItem) {
        private static FavoriteTrade from(TradeOffer offer) {
            return new FavoriteTrade(
                    normalize(offer.getDisplayedFirstBuyItem()),
                    normalize(offer.getDisplayedSecondBuyItem()),
                    normalize(offer.copySellItem())
            );
        }

        private boolean matches(TradeOffer offer) {
            return matches(offer.getDisplayedFirstBuyItem(), offer.getDisplayedSecondBuyItem(), offer.copySellItem());
        }

        private boolean matches(FavoriteTrade other) {
            return matches(other.firstBuyItem(), other.secondBuyItem(), other.sellItem());
        }

        private boolean matches(ItemStack firstBuy, ItemStack secondBuy, ItemStack sell) {
            return sameIgnoringCount(firstBuyItem, firstBuy)
                    && sameIgnoringCount(secondBuyItem, secondBuy)
                    && sameIgnoringCount(sellItem, sell);
        }

        private JsonObject toJson(RegistryWrapper.WrapperLookup registryLookup) {
            JsonObject json = new JsonObject();
            json.addProperty("firstBuyItem", encodeStack(firstBuyItem, registryLookup));
            json.addProperty("secondBuyItem", encodeStack(secondBuyItem, registryLookup));
            json.addProperty("sellItem", encodeStack(sellItem, registryLookup));
            return json;
        }

        private static FavoriteTrade fromJson(JsonObject json, RegistryWrapper.WrapperLookup registryLookup) {
            if (json == null) {
                return null;
            }

            ItemStack firstBuy = decodeStack(json.get("firstBuyItem"), registryLookup);
            ItemStack secondBuy = decodeStack(json.get("secondBuyItem"), registryLookup);
            ItemStack sell = decodeStack(json.get("sellItem"), registryLookup);
            if (sell.isEmpty()) {
                return null;
            }

            return new FavoriteTrade(normalize(firstBuy), normalize(secondBuy), normalize(sell));
        }

        private static ItemStack normalize(ItemStack stack) {
            if (stack.isEmpty()) {
                return ItemStack.EMPTY;
            }

            ItemStack copy = stack.copy();
            copy.setCount(1);
            return copy;
        }

        private static boolean sameIgnoringCount(ItemStack expected, ItemStack actual) {
            if (expected.isEmpty() && actual.isEmpty()) {
                return true;
            }
            if (expected.isEmpty() || actual.isEmpty()) {
                return false;
            }

            ItemStack normalizedActual = actual.copy();
            normalizedActual.setCount(1);
            return ItemStack.areItemsAndComponentsEqual(expected, normalizedActual);
        }

        private static String encodeStack(ItemStack stack, RegistryWrapper.WrapperLookup registryLookup) {
            return QuickTradeAccess.encodeStack(normalize(stack), registryLookup);
        }

        private static ItemStack decodeStack(JsonElement element, RegistryWrapper.WrapperLookup registryLookup) {
            return QuickTradeAccess.decodeStack(element, registryLookup);
        }
    }
}
