package com.yiyihehe.quickcraft.crafting;

import com.yiyihehe.quickcraft.QuickSlotLockAction;

import com.yiyihehe.quickcraft.render.QuickCrossBoxSortStatus;

import com.yiyihehe.quickcraft.QuickCraftKeyBindings;
import com.yiyihehe.quickcraft.QuickClientScreenAccess;
import com.yiyihehe.quickcraft.QuickContainerLock;
import com.yiyihehe.quickcraft.compat.QuickShulkerConnection;
import com.yiyihehe.quickcraft.config.QuickCraftConfigs;
import com.yiyihehe.quickcraft.config.QuickCraftConfigs.WorkbenchShulkerPipelineMode;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.StonecutterScreen;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.display.SlotDisplayContext;
import net.minecraft.world.inventory.StonecutterMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.network.chat.Component;

import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.stats.Stats;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import static com.yiyihehe.quickcraft.crafting.QuickCraftMouseCraftAckRules.*;

/**
 * 切石机普通喷射使用本地预测，盒喷按服务端回包推进。
 */
public class QuickCraftStonecutter implements ClientModInitializer {
    private static QuickCraftStonecutter INSTANCE;
    private static long nextSessionId;
    private static final Logger LOGGER = LoggerFactory.getLogger("QuickCraft/StonecutterCraft");
    private static final int INPUT_SLOT = 0;
    private static final int OUTPUT_SLOT = 1;
    private static final int MAX_PICKUP_WAIT_TICKS = 10;
    private static final int REFILL_SOURCE_SETTLING = -2;
    private static final long REFILL_SLOT_REUSE_DELAY_NANOS = TimeUnit.MILLISECONDS.toNanos(500);
    // 自循环配方在不限速时也必须让出客户端线程，由下一 tick 继续。
    private static final int MAX_BATCHES_PER_PUMP = 64;

    private boolean lastVDown;
    private boolean lastAltCDown;
    private boolean rapidCraftingActive;
    private boolean rapidCraftStartedByButton;
    private boolean singleCraftPending;
    private ItemStack lockedInputTemplate = ItemStack.EMPTY;
    private ItemStack lockedResultTemplate = ItemStack.EMPTY;
    private StonecutterMenu sessionHandler;
    private ClientPacketListener sessionNetwork;
    private boolean shulkerSession;
    private boolean packShulkerOutput;
    private WorkbenchShulkerPipelineMode shulkerMode;
    private boolean stopShulkerAfterAck;
    // 离开界面后仍要收掉未返回的统计回包，避免它被下一次盒喷当成确认。
    private ShulkerAck shulkerAck;
    private boolean outputSprayMode;
    private boolean sprayInventoryCleared;
    private boolean noIngredientRescueAttempted;
    private final QuickCraftRateLimiter rateLimiter = new QuickCraftRateLimiter();
    private int pickupWaitTicks;
    private final long[] refillSlotUsedAt = new long[36];

    enum Phase {
        REFILL, SELECT, OUTPUT
    }

    private Phase batchPhase;
    private boolean predicting;
    private boolean inputRecoveryAttempted;
    private int predictionRecipeIndex = -1;
    private int batchStartRevision;
    private ItemStack batchInput = ItemStack.EMPTY;
    private int batchSourceSlot = -1;
    private int batchSourceCount;
    private long batchSentAtNanos;
    private long sessionId;
    private long batchId;

    private record ShulkerAck(
            ClientPacketListener network,
            long sessionId,
            long sentAtNanos,
            List<ItemStack> expectedSlots,
            List<Integer> relevantSlots,
            long minimumCraftedStat,
            Component stopMessage
    ) {}

    private record ShulkerOutput(int consumed, Component failure) {}

    @Override
    public void onInitializeClient() {
        INSTANCE = this;
        ClientTickEvents.END_CLIENT_TICK.register(this::onClientTick);
    }

    public static boolean handleStonecutterCraftButton(boolean rapidCraft) {
        return QuickContainerLock.callForAction(QuickSlotLockAction.STONECUTTER, () -> handleStonecutterCraftButtonWithSlotPolicy(rapidCraft));
    }

    private static boolean handleStonecutterCraftButtonWithSlotPolicy(boolean rapidCraft) {
        return INSTANCE != null && INSTANCE.handleCraftButton(Minecraft.getInstance(), rapidCraft);
    }

    private void onClientTick(Minecraft client) {
        QuickContainerLock.runForAction(QuickSlotLockAction.STONECUTTER, () -> onClientTickWithSlotPolicy(client));
    }

    private void onClientTickWithSlotPolicy(Minecraft client) {
        expireShulkerAck(client);
        if (sessionNetwork != null && sessionNetwork != client.getConnection()) {
            resetAll("连接切换");
        }
        if (!QuickCraftConfigs.isStonecutterQuickCraftEnabled() || !isCraftingContextValid(client)) {
            resetAll("功能关闭或离开切石机");
            return;
        }
        StonecutterMenu handler = (StonecutterMenu) client.player.containerMenu;
        if (sessionHandler != null && sessionHandler != handler) {
            resetAll("切换切石机");
        }
        handleHotkeys(client, handler);
        pump(client);
    }

    public static boolean canToggleShulkerOptions() {
        Minecraft client = Minecraft.getInstance();
        return INSTANCE != null && !INSTANCE.rapidCraftingActive && !INSTANCE.singleCraftPending
                && (INSTANCE.shulkerAck == null || INSTANCE.shulkerAck.network() != client.getConnection());
    }

    public static void toggleShulkerMode() {
        if (!canToggleShulkerOptions() || !QuickCraftConfigs.isStonecutterQuickCraftEnabled()) {
            return;
        }
        var option = QuickCraftConfigs.Crafting.ENABLE_STONECUTTER_QUICK_SHULKER;
        option.toggleBooleanValue();
        if (option.getBooleanValue() && (!QuickCraftConfigs.isStonecutterShulkerCraftAvailable()
                || !QuickShulkerConnection.canOpen())) {
            option.setBooleanValue(false);
            INSTANCE.sendStatusMessage(
                    Minecraft.getInstance(),
                    Component.translatable("quickcraft.message.crafting.shulker_unavailable")
            );
            return;
        }
        QuickCraftConfigs.saveToFile();
    }

    public static void toggleShulkerOutput() {
        if (canToggleShulkerOptions() && QuickCraftConfigs.isStonecutterQuickCraftEnabled()
                && QuickCraftConfigs.isStonecutterShulkerCraftAvailable()) {
            QuickCraftConfigs.Crafting.ENABLE_STONECUTTER_QUICK_SHULKER_OUTPUT.toggleBooleanValue();
            QuickCraftConfigs.saveToFile();
        }
    }

    private boolean handleCraftButton(Minecraft client, boolean rapidCraft) {
        if (!QuickCraftConfigs.isStonecutterQuickCraftEnabled() || !isCraftingContextValid(client)) {
            return false;
        }
        StonecutterMenu handler = (StonecutterMenu) client.player.containerMenu;
        return startCraft(client, handler, rapidCraft, true);
    }

    private void handleHotkeys(Minecraft client, StonecutterMenu handler) {
        boolean singleDown = QuickCraftKeyBindings.isHotkeyDown(QuickCraftConfigs.getSingleCraftHotkey());
        boolean rapidDown = QuickCraftKeyBindings.isHotkeyDown(QuickCraftConfigs.getRapidCraftHotkey());
        if (singleDown && !lastVDown) {
            startCraft(client, handler, false, false);
        }
        if (rapidDown && !lastAltCDown) {
            startCraft(client, handler, true, false);
        }
        lastVDown = singleDown;
        lastAltCDown = rapidDown;
    }

    private boolean startCraft(Minecraft client, StonecutterMenu handler, boolean rapid, boolean fromButton) {
        if (rapidCraftingActive || singleCraftPending || client.gameMode == null || client.getConnection() == null
                || !handler.getCarried().isEmpty()) {
            if (QuickCraftConfigs.isMouseCraftAckDebugEnabled()) {
                LOGGER.info(
                        "切石机拒绝启动：syncId={}，持续={}，单次={}，光标={}",
                        handler.containerId,
                        rapidCraftingActive,
                        singleCraftPending,
                        handler.getCarried()
                );
            }
            return false;
        }
        if (sessionHandler != handler || sessionNetwork != client.getConnection()) {
            clearLockedSelection();
        }
        boolean useShulker = rapid && QuickCraftConfigs.isStonecutterShulkerCraftConfigured();
        if (useShulker && (!QuickCraftConfigs.isStonecutterShulkerCraftAvailable()
                || !QuickShulkerConnection.canOpen())) {
            sendStatusMessage(client, Component.translatable("quickcraft.message.crafting.shulker_unavailable"));
            return false;
        }
        if (shulkerAck != null && shulkerAck.network() == client.getConnection()) {
            return false;
        }
        if (!lockCurrentSelection(client, handler)) {
            if (QuickCraftConfigs.isMouseCraftAckDebugEnabled()) {
                LOGGER.info("切石机拒绝启动：未选配方，syncId={}", handler.containerId);
            }
            sendStatusMessage(client, Component.translatable("quickcraft.message.stonecutter.no_selection"));
            return false;
        }
        sessionHandler = handler;
        sessionNetwork = client.getConnection();
        rapidCraftingActive = rapid;
        shulkerSession = useShulker;
        packShulkerOutput = useShulker && QuickCraftConfigs.isStonecutterOutputToShulkerEnabled();
        shulkerMode = QuickCraftConfigs.getStonecutterShulkerPipelineMode();
        stopShulkerAfterAck = false;
        rapidCraftStartedByButton = fromButton;
        singleCraftPending = !rapid;
        outputSprayMode = unlockedEmptySlots(handler) == 0;
        sprayInventoryCleared = false;
        noIngredientRescueAttempted = false;
        pickupWaitTicks = MAX_PICKUP_WAIT_TICKS;
        Arrays.fill(refillSlotUsedAt, 0L);
        sessionId = ++nextSessionId;
        batchId = 0L;
        inputRecoveryAttempted = false;
        batchSourceSlot = -1;
        batchSourceCount = 0;
        batchInput = ItemStack.EMPTY;
        batchSentAtNanos = 0L;
        batchStartRevision = handler.getStateId();
        logCraft("会话开始：" + (rapid ? "持续合成" : "单次合成") + (fromButton ? "，按钮触发" : "，热键触发"));
        pump(client);
        return true;
    }

    private boolean isRapidInputHeld(Minecraft client) {
        return rapidCraftStartedByButton ? isCraftButtonRapidModeHeld(client)
                : QuickCraftKeyBindings.isHotkeyDown(QuickCraftConfigs.getRapidCraftHotkey());
    }

    private void pump(Minecraft client) {
        if ((!rapidCraftingActive && !singleCraftPending) || !isSessionValid(client)) {
            return;
        }
        predicting = true;
        try {
            if (shulkerSession) {
                pumpShulker(client);
                return;
            }
            for (int batches = 0; batches < MAX_BATCHES_PER_PUMP && (rapidCraftingActive
                    || singleCraftPending); batches++) {
                if (rapidCraftingActive && !isRapidInputHeld(client)) {
                    finish(client, Component.translatable("quickcraft.message.crafting.stopped"));
                    return;
                }
                if (!singleCraftPending && !rateLimiter.isReady(
                        QuickCraftConfigs.getCraftsPerSecond(),
                        System.nanoTime()
                )) {
                    long waitingSessionId = sessionId;
                    rateLimiter.resumeWhenReady(QuickCraftConfigs.getCraftsPerSecond(), client, () -> {
                        if (sessionId == waitingSessionId && rapidCraftingActive && QuickCraftConfigs
                                .isStonecutterQuickCraftEnabled() && isSessionValid(client)) {
                            pump(client);
                        }
                    });
                    return;
                }
                StonecutterMenu handler = sessionHandler;
                if (!handler.getCarried().isEmpty()) {
                    finish(client, Component.translatable("quickcraft.message.crafting.stopped"));
                    return;
                }
                restorePredictedSelection(client, handler);
                if (!recoverInput(client)) {
                    return;
                }
                boolean refilled = !handler.getSlot(INPUT_SLOT).hasItem();
                if (refilled) {
                    int source = findBestSupplyIngredientSlot(client.player.getInventory(), handler);
                    if (source == REFILL_SOURCE_SETTLING) {
                        return;
                    }
                    if (source < 0) {
                        if (rapidCraftingActive && !noIngredientRescueAttempted && unlockedEmptySlots(handler) == 0) {
                            noIngredientRescueAttempted = true;
                            outputSprayMode = true;
                            sprayInventoryCleared = true;
                            logCraft("首次缺料时释放满包产物");
                            if (dropInventoryCraftResults(client, handler) > 0) {
                                pickupWaitTicks = MAX_PICKUP_WAIT_TICKS;
                            }
                        }
                        if (pickupWaitTicks == MAX_PICKUP_WAIT_TICKS) {
                            logCraft("无可用原料，等待拾取补料");
                        }
                        if (rapidCraftingActive && pickupWaitTicks-- > 0) {
                            return;
                        }
                        finish(client, Component.translatable("quickcraft.message.crafting.no_ingredients"));
                        return;
                    }
                    beginBatch(Phase.REFILL);
                    batchSourceSlot = playerInventoryIndexToHandlerSlot(source);
                    batchSourceCount = handler.getSlot(batchSourceSlot).getItem().getCount();
                    if (rapidCraftingActive && !client.hasSingleplayerServer() && !matchesLockedInput(
                            lockedResultTemplate
                    )) {
                        refillSlotUsedAt[source] = batchSentAtNanos;
                    }
                    click(client, batchSourceSlot, 0, ContainerInput.QUICK_MOVE);
                } else {
                    beginBatch(Phase.OUTPUT);
                }
                if (!matchesLockedInput(handler.getSlot(INPUT_SLOT).getItem())) {
                    logCraft("补料后输入为空或品种不符，停止合成");
                    finish(client, Component.translatable("quickcraft.message.crafting.stopped"));
                    return;
                }
                pickupWaitTicks = MAX_PICKUP_WAIT_TICKS;
                if (!handler.getSlot(OUTPUT_SLOT).hasItem() && !selectLockedRecipe(client, handler)) {
                    finish(client, Component.translatable("quickcraft.message.stonecutter.no_selection"));
                    return;
                }
                ItemStack output = handler.getSlot(OUTPUT_SLOT).getItem();
                if (output.isEmpty() || !ItemStack.isSameItemSameComponents(output, lockedResultTemplate)) {
                    finish(client, Component.translatable("quickcraft.message.crafting.stopped"));
                    return;
                }
                if (singleCraftPending && refilled) {
                    singleCraftPending = false;
                    logCraft("单次补料完成，等待下次取出");
                    return;
                }
                batchPhase = Phase.OUTPUT;
                int inputBefore = handler.getSlot(INPUT_SLOT).getItem().getCount();
                moveOrThrowOutput(client, handler, output, inputBefore);
                if (!handler.getCarried().isEmpty() || handler.getSlot(INPUT_SLOT).getItem()
                        .getCount() >= inputBefore) {
                    logCraft("本地操作未消耗原料或光标未清空，停止合成");
                    finish(client, Component.translatable("quickcraft.message.crafting.stopped"));
                    return;
                }
                logCraft("批次本地预测完成");
                if (singleCraftPending) {
                    singleCraftPending = false;
                    dropSingleCraftTail(client, handler);
                    logCraft("单次合成结束");
                    return;
                }
            }
        } finally {
            predicting = false;
        }
    }

    private void restorePredictedSelection(Minecraft client, StonecutterMenu handler) {
        if (handler.getSelectedRecipeIndex() != predictionRecipeIndex && isRecipeIndexAvailable(handler, predictionRecipeIndex)
                && matchesLockedInput(handler.getSlot(INPUT_SLOT).getItem())
                && ItemStack.isSameItemSameComponents(handler.getSlot(OUTPUT_SLOT).getItem(), lockedResultTemplate)
                && ItemStack.matches(getDisplayResultStack(client, handler, predictionRecipeIndex), lockedResultTemplate)) {
            handler.clickMenuButton(client.player, predictionRecipeIndex);
            refreshClientPrediction(handler);
        }
    }

    private boolean prepareShulkerOutput(Minecraft client, StonecutterMenu handler) {
        restorePredictedSelection(client, handler);
        return handler.getSlot(OUTPUT_SLOT).hasItem() || selectLockedRecipe(client, handler);
    }

    private int findPredictedRecipeIndex(Minecraft client, StonecutterMenu handler) {
        // 配方列表由当前输入在客户端筛选，复用索引前仍需核对产物，兼容重新补入等价原料。
        if (isRecipeIndexAvailable(handler, predictionRecipeIndex) && ItemStack.matches(
                getDisplayResultStack(client, handler, predictionRecipeIndex),
                lockedResultTemplate
        )) {
            return predictionRecipeIndex;
        }
        return findAvailableRecipeIndexByResult(client, handler, lockedResultTemplate);
    }

    private boolean selectLockedRecipe(Minecraft client, StonecutterMenu handler) {
        int index = findPredictedRecipeIndex(client, handler);
        if (!isRecipeIndexAvailable(handler, index)) {
            return false;
        }
        batchPhase = Phase.SELECT;
        predictionRecipeIndex = index;
        if (QuickCraftConfigs.isMouseCraftAckDebugEnabled()) {
            logCraft("选择配方：index=" + index);
        }
        if (handler.getSelectedRecipeIndex() != index) {
            handler.clickMenuButton(client.player, index);
            client.gameMode.handleInventoryButtonClick(handler.containerId, index);
        }
        refreshClientPrediction(handler);
        return true;
    }

    private void pumpShulker(Minecraft client) {
        boolean stop = !isRapidInputHeld(client) || !QuickCraftConfigs.isStonecutterShulkerCraftAvailable();
        if (shulkerAck != null) {
            stopShulkerAfterAck |= stop;
            return;
        }
        if (stop || stopShulkerAfterAck) {
            finish(client, Component.translatable("quickcraft.message.crafting.stopped"));
            return;
        }
        StonecutterMenu handler = sessionHandler;
        if (!handler.getCarried().isEmpty() || QuickContainerLock.isLockedSlot(handler, INPUT_SLOT)
                || QuickContainerLock.isLockedSlot(handler, OUTPUT_SLOT)) {
            finish(client, Component.translatable("quickcraft.message.crafting.stopped"));
            return;
        }
        ItemStack input = handler.getSlot(INPUT_SLOT).getItem();
        if (input.isEmpty()) {
            refillShulkerBatch(client, handler);
            return;
        }
        if (!matchesLockedInput(input)) {
            finish(client, Component.translatable("quickcraft.message.stonecutter.input_changed"));
            return;
        }

        List<ItemStack> before = QuickCraftWorkbenchShulkerCraft.snapshotHandler(handler);
        beginBatch(Phase.OUTPUT);
        if (!prepareShulkerOutput(client, handler)) {
            finish(client, Component.translatable("quickcraft.message.stonecutter.no_selection"));
            return;
        }
        int craftedBefore = readCraftedStat(client);
        ShulkerOutput drained = drainShulkerOutput(client, handler);
        awaitShulkerAck(before, craftedBefore, drained.consumed(), drained.failure());
    }

    private ShulkerOutput drainShulkerOutput(Minecraft client, StonecutterMenu handler) {
        if (!ItemStack.matches(handler.getSlot(OUTPUT_SLOT).getItem(), lockedResultTemplate)) {
            return new ShulkerOutput(0, Component.translatable("quickcraft.message.crafting.shulker_grid_desync"));
        }
        batchPhase = Phase.OUTPUT;
        int inputBefore = handler.getSlot(INPUT_SLOT).getItem().getCount();
        Component failure = null;
        if (packShulkerOutput) {
            failure = QuickContainerLock.callWithPlayerSlotLocksBypassed(() -> packOutputBatch(client, handler));
        } else {
            click(client, OUTPUT_SLOT, 1, ContainerInput.THROW);
        }
        int consumed = inputBefore - handler.getSlot(INPUT_SLOT).getItem().getCount();
        if (consumed <= 0 && failure == null) {
            failure = Component.translatable("quickcraft.message.crafting.shulker_grid_desync");
        }
        return new ShulkerOutput(Math.max(0, consumed), failure);
    }

    private void refillShulkerBatch(Minecraft client, StonecutterMenu handler) {
        boolean combineOutput = shulkerMode != WorkbenchShulkerPipelineMode.RESPONSE_STABLE;
        int maxRefills = QuickCraftWorkbenchShulkerCraft.combinesRefillAndOutput(shulkerMode)
                ? QuickCraftWorkbenchShulker.sourceBatchesPerAck(shulkerMode) : 1;
        List<ItemStack> before = QuickCraftWorkbenchShulkerCraft.snapshotHandler(handler);
        int craftedBefore = readCraftedStat(client);
        int consumed = 0;
        Component failure = null;
        for (int refill = 0; refill < maxRefills; refill++) {
            int loose = findBestSupplyIngredientSlot(client.player.getInventory(), handler);
            int box = loose >= 0 ? -1 : QuickCraftWorkbenchShulker.findSourceSlot(
                    handler,
                    material -> matchesLockedInput(material) && handler.getSlot(INPUT_SLOT).mayPlace(material),
                    Set.of()
            );
            if (loose < 0 && box < 0) {
                failure = Component.translatable("quickcraft.message.crafting.no_ingredients");
                if (refill == 0) {
                    finish(client, failure);
                    return;
                }
                break;
            }
            if (refill == 0) {
                beginBatch(Phase.REFILL);
            }
            if (loose >= 0) {
                click(client, playerInventoryIndexToHandlerSlot(loose), 0, ContainerInput.QUICK_MOVE);
            } else {
                failure = refillFromShulker(client, handler, box);
            }
            if (failure != null) {
                break;
            }
            if (!matchesLockedInput(handler.getSlot(INPUT_SLOT).getItem())) {
                failure = Component.translatable("quickcraft.message.crafting.shulker_grid_desync");
                break;
            }
            if (!combineOutput) {
                break;
            }
            if (!prepareShulkerOutput(client, handler)) {
                failure = Component.translatable("quickcraft.message.stonecutter.no_selection");
                break;
            }
            ShulkerOutput drained = drainShulkerOutput(client, handler);
            consumed += drained.consumed();
            failure = drained.failure();
            if (failure != null || !handler.getSlot(INPUT_SLOT).getItem().isEmpty()) {
                break;
            }
        }
        awaitShulkerAck(before, craftedBefore, consumed, failure);
    }

    private Component refillFromShulker(Minecraft client, StonecutterMenu handler, int box) {
        click(client, box, 0, ContainerInput.PICKUP);
        ItemStack held = handler.getCarried();
        ItemStack material = QuickCraftWorkbenchShulkerContents.get(held).material();
        boolean extracted = QuickCraftWorkbenchShulkerOutput.isShulkerBox(held) && held.getCount() == 1
                && matchesLockedInput(material)
                && QuickCraftWorkbenchShulker.extractIntoEmptySlot(client, handler, INPUT_SLOT, material) > 0;
        if (!QuickCraftWorkbenchShulkerOutput.returnBox(client, handler, box)) {
            return Component.translatable("quickcraft.message.crafting.shulker_cursor_blocked");
        }
        return extracted ? null : Component.translatable("quickcraft.message.crafting.shulker_unavailable");
    }

    private Component packOutputBatch(Minecraft client, StonecutterMenu handler) {
        int box = QuickCraftWorkbenchShulkerOutput.takeBox(client, handler, lockedResultTemplate);
        if (box < 0) {
            return Component.translatable(handler.getCarried().isEmpty()
                    ? "quickcraft.message.crafting.no_output_shulker"
                    : "quickcraft.message.crafting.shulker_cursor_blocked");
        }
        Component failure = null;
        int available = Math.min(64, handler.getSlot(INPUT_SLOT).getItem().getCount());
        for (int i = 0; i < available; i++) {
            if (!ItemStack.matches(handler.getSlot(OUTPUT_SLOT).getItem(), lockedResultTemplate)
                    || QuickCraftWorkbenchShulkerOutput.getCapacity(handler.getCarried(), lockedResultTemplate)
                            < lockedResultTemplate.getCount()) {
                break;
            }
            int before = handler.getSlot(INPUT_SLOT).getItem().getCount();
            if (!QuickCraftWorkbenchShulkerOutput.storeOnce(client, handler, OUTPUT_SLOT, lockedResultTemplate)
                    || handler.getSlot(INPUT_SLOT).getItem().getCount() != before - 1) {
                failure = Component.translatable("quickcraft.message.crafting.shulker_output_failed");
                break;
            }
        }
        return QuickCraftWorkbenchShulkerOutput.returnBox(client, handler, box) ? failure
                : Component.translatable("quickcraft.message.crafting.shulker_cursor_blocked");
    }

    private int readCraftedStat(Minecraft client) {
        return client.player.getStats().getValue(Stats.ITEM_CRAFTED.get(lockedResultTemplate.getItem()));
    }

    private void awaitShulkerAck(List<ItemStack> before, int craftedBefore, int consumed, Component stopMessage) {
        long minimumCraftedStat = consumed == 0 ? 0L : Math.min(
                Integer.MAX_VALUE,
                craftedBefore + (long) consumed * lockedResultTemplate.getCount()
        );
        List<ItemStack> expectedSlots = QuickCraftWorkbenchShulkerCraft.snapshotHandler(sessionHandler);
        List<Integer> relevantSlots = QuickCraftWorkbenchShulkerCraft.collectAckRelevantSlots(
                before,
                expectedSlots,
                OUTPUT_SLOT
        );
        shulkerAck = new ShulkerAck(
                sessionNetwork,
                sessionId,
                System.nanoTime(),
                expectedSlots,
                relevantSlots,
                minimumCraftedStat,
                stopMessage
        );
        // 正确的预测可能没有槽位回包，统计请求在服务端主线程排在本批点击之后。
        sessionNetwork.send(new ServerboundClientCommandPacket(ServerboundClientCommandPacket.Action.REQUEST_STATS));
        logCraft("等待盒喷 ACK");
    }

    public static void onServerStatistics(ClientPacketListener source) {
        if (INSTANCE != null && INSTANCE.shulkerAck != null) {
            QuickContainerLock.runForAction(
                    QuickSlotLockAction.STONECUTTER,
                    () -> INSTANCE.confirmShulkerAck(Minecraft.getInstance(), source)
            );
        }
    }

    private void confirmShulkerAck(Minecraft client, ClientPacketListener source) {
        ShulkerAck ack = shulkerAck;
        if (ack == null || ack.network() != source) {
            return;
        }
        shulkerAck = null;
        if (!shulkerSession || !rapidCraftingActive || ack.sessionId() != sessionId || !isSessionValid(client)) {
            return;
        }
        if (!sessionHandler.getCarried().isEmpty()) {
            finish(client, Component.translatable("quickcraft.message.crafting.shulker_cursor_blocked"));
            return;
        }
        if (readCraftedStat(client) < ack.minimumCraftedStat() || !matchesShulkerAckSlots(ack)) {
            finish(client, Component.translatable("quickcraft.message.crafting.shulker_grid_desync"));
            return;
        }
        logCraft("盒喷 ACK 已确认");
        if (ack.stopMessage() != null) {
            finish(client, ack.stopMessage());
        } else {
            pump(client);
        }
    }

    private boolean matchesShulkerAckSlots(ShulkerAck ack) {
        for (int slotId : ack.relevantSlots()) {
            if (slotId != OUTPUT_SLOT && !ItemStack.matches(
                    sessionHandler.getSlot(slotId).getItem(),
                    ack.expectedSlots().get(slotId)
            )) {
                return false;
            }
        }
        ItemStack actual = sessionHandler.getSlot(OUTPUT_SLOT).getItem();
        ItemStack expected = ack.expectedSlots().get(OUTPUT_SLOT);
        if (ItemStack.matches(actual, expected)) {
            return true;
        }
        // 合并批次中，选配方的输出回包可能先抵达，耗空原料时无需再发一次匹配的预测。
        if (ack.minimumCraftedStat() > 0 && expected.isEmpty()
                && sessionHandler.getSlot(INPUT_SLOT).getItem().isEmpty() && ItemStack.matches(actual, lockedResultTemplate)) {
            sessionHandler.getSlot(OUTPUT_SLOT).set(ItemStack.EMPTY);
            return true;
        }
        return false;
    }

    private void expireShulkerAck(Minecraft client) {
        ShulkerAck ack = shulkerAck;
        if (ack == null) {
            return;
        }
        if (ack.network() != client.getConnection()) {
            shulkerAck = null;
        } else if (QuickCraftWorkbenchShulkerCraft.hasAckStatsProbeTimedOut(System.nanoTime() - ack.sentAtNanos())) {
            shulkerAck = null;
            if (shulkerSession && rapidCraftingActive && ack.sessionId() == sessionId && isSessionValid(client)) {
                finish(client, Component.translatable("quickcraft.message.stonecutter.shulker_ack_timeout"));
            }
        }
    }

    private void moveOrThrowOutput(Minecraft client, StonecutterMenu handler, ItemStack output, int inputBefore) {
        if (!outputSprayMode && shouldEnterOutputSprayMode(
                false,
                unlockedEmptySlots(handler),
                findAcceptingSlot(handler, output) >= 0
        )) {
            activateOutputSprayMode(client, handler, "背包首次占满");
        }
        if (!outputSprayMode) {
            if (!hasLockedPlayerSlots(handler)) {
                click(client, OUTPUT_SLOT, 0, ContainerInput.QUICK_MOVE);
            } else {
                // 显式放入可用格，避免原版连续合成跨越锁槽保护。
                int maximum = Math.min(64, inputBefore);
                for (int i = 0; i < maximum; i++) {
                    ItemStack next = handler.getSlot(OUTPUT_SLOT).getItem();
                    int target = findAcceptingSlot(handler, next);
                    if (next.isEmpty() || !ItemStack.isSameItemSameComponents(next, lockedResultTemplate)
                            || target < 0) {
                        break;
                    }
                    click(client, OUTPUT_SLOT, 0, ContainerInput.PICKUP);
                    ItemStack cursor = handler.getCarried();
                    if (cursor.isEmpty() || !ItemStack.isSameItemSameComponents(cursor, lockedResultTemplate)) {
                        break;
                    }
                    click(client, target, 0, ContainerInput.PICKUP);
                    if (!handler.getCarried().isEmpty()) {
                        break;
                    }
                }
            }
            // 和普通 ACK 合成一致：当前背包实际占满时才释放产物。
            if (shouldEnterOutputSprayMode(false, unlockedEmptySlots(handler), true)) {
                activateOutputSprayMode(client, handler, "背包实际占满");
            }
            return;
        }
        activateOutputSprayMode(client, handler, "产物无法放入背包");
        logCraft("从结果槽 Ctrl+Q 喷射：操作前");
        click(client, OUTPUT_SLOT, 1, ContainerInput.THROW);
        logCraft("从结果槽 Ctrl+Q 喷射：操作后");
    }

    private void activateOutputSprayMode(Minecraft client, StonecutterMenu handler, String reason) {
        if (!outputSprayMode) {
            outputSprayMode = true;
            logCraft("切换永久喷射模式：" + reason);
        }
        if (!sprayInventoryCleared) {
            sprayInventoryCleared = true;
            logCraft("进入喷射模式丢出背包产物");
            dropInventoryCraftResults(client, handler);
        }
    }

    private boolean recoverInput(Minecraft client) {
        ItemStack input = sessionHandler.getSlot(INPUT_SLOT).getItem().copy();
        if (input.isEmpty() || matchesLockedInput(input)) {
            return true;
        }
        if (inputRecoveryAttempted || !ItemStack.isSameItemSameComponents(input, lockedResultTemplate)) {
            logCraft("输入类型与锁定原料不符，停止合成");
            finish(client, Component.translatable("quickcraft.message.stonecutter.input_changed"));
            return false;
        }
        int target = findAcceptingSlot(sessionHandler, input);
        if (target < 0 || QuickContainerLock.isLockedSlot(sessionHandler, INPUT_SLOT)) {
            logCraft("输入槽误入产物，但没有可安全返还的未锁定槽位");
            finish(client, Component.translatable("quickcraft.message.stonecutter.blocked_input"));
            return false;
        }
        inputRecoveryAttempted = true;
        logCraft("返还误入输入槽的产物");
        click(client, INPUT_SLOT, 0, ContainerInput.PICKUP);
        ItemStack cursor = sessionHandler.getCarried();
        if (sessionHandler.getSlot(INPUT_SLOT).hasItem() || !ItemStack.isSameItemSameComponents(cursor, input) || cursor
                .getCount() != input.getCount()) {
            logCraft("无法完整取出误入输入槽的产物，停止返还");
            finish(client, Component.translatable("quickcraft.message.stonecutter.input_changed"));
            return false;
        }
        click(client, target, 0, ContainerInput.PICKUP);
        if (sessionHandler.getSlot(INPUT_SLOT).hasItem() || !sessionHandler.getCarried().isEmpty()) {
            logCraft("输入返还未完成，保留槽位和光标现状并停止");
            finish(client, Component.translatable("quickcraft.message.stonecutter.input_changed"));
            return false;
        }
        return true;
    }

    private boolean matchesLockedInput(ItemStack input) {
        return !input.isEmpty() && ItemStack.isSameItemSameComponents(input, lockedInputTemplate);
    }

    public static void refreshClientPrediction(StonecutterMenu handler) {
        QuickContainerLock.runForAction(QuickSlotLockAction.STONECUTTER, () -> refreshClientPredictionWithSlotPolicy(handler));
    }

    private static void refreshClientPredictionWithSlotPolicy(StonecutterMenu handler) {
        QuickCraftStonecutter active = INSTANCE;
        if (active == null
                || !active.predicting
                || active.sessionHandler != handler
                || !active.matchesLockedInput(handler.getSlot(INPUT_SLOT).getItem())
                || active.predictionRecipeIndex < 0
                || handler.getSelectedRecipeIndex() != active.predictionRecipeIndex
                || handler.getSlot(OUTPUT_SLOT).hasItem()) {
            return;
        }
        // 仅在本次点击内部补齐客户端缺少的结果，让原版连续取出在发包前完成预测。
        handler.getSlot(OUTPUT_SLOT).set(active.lockedResultTemplate.copy());
    }

    private void beginBatch(Phase phase) {
        batchPhase = phase;
        batchId++;
        batchStartRevision = sessionHandler.getStateId();
        batchInput = sessionHandler.getSlot(INPUT_SLOT).getItem().copy();
        batchSourceSlot = -1;
        batchSourceCount = 0;
        batchSentAtNanos = System.nanoTime();
        if (rapidCraftingActive && !shulkerSession) {
            rateLimiter.recordDispatch(QuickCraftConfigs.getCraftsPerSecond(), batchSentAtNanos);
        }
        logCraft("批次开始");
    }

    private void logCraft(String event) {
        if (!QuickCraftConfigs.isMouseCraftAckDebugEnabled() || !LOGGER.isInfoEnabled()) {
            return;
        }
        StringBuilder slots = new StringBuilder();
        if (sessionHandler != null) {
            for (int i = 0; i < sessionHandler.slots.size(); i++) {
                if (i > 0) {
                    slots.append(", ");
                }
                slots.append(i);
                if (QuickContainerLock.isLockedSlot(sessionHandler, i)) {
                    slots.append("(锁)");
                }
                slots.append('=').append(sessionHandler.getSlot(i).getItem());
            }
        }
        LOGGER.info(
                "切石机合成：会话=#{}，批次=#{}，事件={}，阶段={}，syncId={}，revision={}->{}，"
                        + "目标={}，批前原料={}，补料来源={}x{}，光标={}，喷射={}，当前空格={}，" + "耗时={}ms，槽位=[{}]",
                sessionId,
                batchId,
                event,
                batchId == 0 ? "未发批次" : batchPhase,
                sessionHandler == null ? -1 : sessionHandler.containerId,
                batchStartRevision,
                sessionHandler == null ? -1 : sessionHandler.getStateId(),
                lockedResultTemplate,
                batchId == 0 ? ItemStack.EMPTY : batchInput,
                batchSourceSlot,
                batchSourceCount,
                sessionHandler == null ? ItemStack.EMPTY : sessionHandler.getCarried(),
                outputSprayMode,
                sessionHandler == null ? -1 : unlockedEmptySlots(sessionHandler),
                batchSentAtNanos == 0L ? 0L : (System.nanoTime() - batchSentAtNanos) / 1_000_000L,
                slots
        );
    }

    private void click(Minecraft client, int slot, int button, ContainerInput action) {
        boolean debug = QuickCraftConfigs.isMouseCraftAckDebugEnabled();
        if (debug) {
            logCraft("点击前：slot=" + slot + "，button=" + button + "，action=" + action);
        }
        client.gameMode.handleContainerInput(sessionHandler.containerId, slot, button, action, client.player);
        if (debug) {
            logCraft("点击后：slot=" + slot + "，button=" + button + "，action=" + action);
        }
    }

    private int unlockedEmptySlots(StonecutterMenu handler) {
        int count = 0;
        for (int i = 2; i < handler.slots.size(); i++) {
            if (!QuickContainerLock.isLockedSlot(handler, i) && !handler.getSlot(i).hasItem()) {
                count++;
            }
        }
        return count;
    }

    private boolean hasLockedPlayerSlots(StonecutterMenu handler) {
        for (int i = 2; i < handler.slots.size(); i++) {
            if (QuickContainerLock.isLockedSlot(handler, i)) {
                return true;
            }
        }
        return false;
    }

    private int findAcceptingSlot(StonecutterMenu handler, ItemStack output) {
        if (output.isEmpty()) {
            return -1;
        }
        int empty = -1;
        for (int i = 2; i < handler.slots.size(); i++) {
            if (QuickContainerLock.isLockedSlot(handler, i) || !handler.getSlot(i).mayPlace(output)) {
                continue;
            }
            ItemStack stack = handler.getSlot(i).getItem();
            if (stack.isEmpty()) {
                if (empty < 0 && output.getCount() <= handler.getSlot(i).getMaxStackSize(output)) {
                    empty = i;
                }
            } else if (ItemStack.isSameItemSameComponents(stack, output) && stack.getCount() + output
                    .getCount() <= handler.getSlot(i).getMaxStackSize(output)) {
                return i;
            }
        }
        return empty;
    }

    private boolean isSessionValid(Minecraft client) {
        return QuickCraftConfigs.isStonecutterQuickCraftEnabled() && isCraftingContextValid(client)
                && client.gameMode != null && client.player.containerMenu == sessionHandler && client
                        .getConnection() == sessionNetwork;
    }

    private void dropSingleCraftTail(Minecraft client, StonecutterMenu handler) {
        if (!QuickCraftConfigs.isDropCraftResultsOnStopEnabled() || !isSessionValid(client)) {
            return;
        }
        dropInventoryCraftResults(client, handler);
    }

    private void finish(Minecraft client, Component message) {
        if (QuickCraftConfigs.isMouseCraftAckDebugEnabled()) {
            logCraft("结束会话：" + message.getString());
        }
        if (!shulkerSession && rapidCraftingActive && isSessionValid(client)
                && sessionHandler.getCarried().isEmpty() && QuickCraftConfigs
                .isDropCraftResultsOnStopEnabled()) {
            dropInventoryCraftResults(client, sessionHandler);
        }
        endShulkerSession();
        rapidCraftingActive = false;
        singleCraftPending = false;
        sendStatusMessage(client, message);
    }

    private void resetAll(String reason) {
        if (rapidCraftingActive || singleCraftPending) {
            logCraft("取消会话：" + reason);
        }
        endShulkerSession();
        rapidCraftingActive = false;
        singleCraftPending = false;
        lastVDown = false;
        lastAltCDown = false;
        sessionHandler = null;
        sessionNetwork = null;
        clearLockedSelection();
    }

    private void endShulkerSession() {
        if (shulkerSession) {
            QuickCraftWorkbenchShulkerContents.clear();
            shulkerSession = false;
        }
    }

    private int dropInventoryCraftResults(Minecraft client, StonecutterMenu handler) {
        if (client.player == null || client.gameMode == null || !handler.getCarried().isEmpty()) {
            return 0;
        }
        int droppedSlots = 0;
        for (int i = 2; i < handler.slots.size(); i++) {
            ItemStack stack = handler.getSlot(i).getItem();
            if (!stack.isEmpty() && !QuickContainerLock.isLockedSlot(handler, i) && ItemStack.isSameItemSameComponents(
                    stack,
                    lockedResultTemplate
            )) {
                logCraft("丢出背包已有产物：slot=" + i);
                client.gameMode.handleContainerInput(handler.containerId, i, 1, ContainerInput.THROW, client.player);
                droppedSlots++;
            }
        }
        return droppedSlots;
    }

    private int findBestSupplyIngredientSlot(Inventory inventory, StonecutterMenu handler) {
        int bestIndex = -1;
        int bestStackCount = -1;
        boolean bestUnused = false;
        boolean settlingSource = false;
        long now = System.nanoTime();
        List<ItemStack> stacks = mainStacks(inventory);
        for (int invIndex = 0; invIndex < stacks.size(); invIndex++) {
            ItemStack stack = stacks.get(invIndex);
            if (isLockedPlayerInventorySlot(handler, invIndex) || !matchesLockedInput(stack)) {
                continue;
            }
            // SHIFT 取出的产物可以回到刚腾空的来源槽，旧库存快照却可能还显示该槽是原料。
            long usedAt = refillSlotUsedAt[invIndex];
            boolean unused = usedAt == 0L;
            if (!unused && now - usedAt < REFILL_SLOT_REUSE_DELAY_NANOS) {
                settlingSource = true;
                continue;
            }
            if ((unused && !bestUnused) || (unused == bestUnused && stack.getCount() > bestStackCount)) {
                bestUnused = unused;
                bestStackCount = stack.getCount();
                bestIndex = invIndex;
            }
        }
        return bestIndex < 0 && settlingSource ? REFILL_SOURCE_SETTLING : bestIndex;
    }

    private boolean isLockedPlayerInventorySlot(StonecutterMenu handler, int invIndex) {
        int handlerSlot = playerInventoryIndexToHandlerSlot(invIndex);
        return handlerSlot == -1 || QuickContainerLock.isLockedSlot(handler, handlerSlot);
    }

    private boolean lockCurrentSelection(Minecraft client, StonecutterMenu handler) {
        int selectedIndex = handler.getSelectedRecipeIndex();
        if (!isRecipeIndexAvailable(handler, selectedIndex) && handler.getSlot(OUTPUT_SLOT).hasItem()) {
            selectedIndex = findAvailableRecipeIndexByResult(client, handler, handler.getSlot(OUTPUT_SLOT).getItem());
        }

        ItemStack resultTemplate = ItemStack.EMPTY;
        if (handler.getSlot(OUTPUT_SLOT).hasItem()) {
            resultTemplate = handler.getSlot(OUTPUT_SLOT).getItem().copy();
        }
        if (resultTemplate.isEmpty() && isRecipeIndexAvailable(handler, selectedIndex)) {
            resultTemplate = getDisplayResultStack(client, handler, selectedIndex);
        }

        if (resultTemplate.isEmpty()) {
            return hasLockedSelection();
        }

        lockedInputTemplate = copyTemplate(handler.getSlot(INPUT_SLOT).getItem());
        lockedResultTemplate = resultTemplate.copy();
        predictionRecipeIndex = selectedIndex;
        return true;
    }

    private boolean isRecipeIndexAvailable(StonecutterMenu handler, int recipeIndex) {
        return recipeIndex >= 0 && recipeIndex < handler.getNumberOfVisibleRecipes();
    }

    private int availableRecipeCount(StonecutterMenu handler) {
        return handler.getNumberOfVisibleRecipes();
    }

    int findAvailableRecipeIndexByResult(Minecraft client, StonecutterMenu handler, ItemStack resultTemplate) {
        if (resultTemplate.isEmpty()) {
            return -1;
        }

        int matchedIndex = -1;
        for (int i = 0; i < availableRecipeCount(handler); i++) {
            ItemStack displayedResult = getDisplayResultStack(client, handler, i);
            if (!displayedResult.isEmpty() && ItemStack.isSameItemSameComponents(displayedResult, resultTemplate)) {
                if (matchedIndex >= 0) {
                    return -1;
                }
                matchedIndex = i;
            }
        }
        return matchedIndex;
    }

    private ItemStack getDisplayResultStack(Minecraft client, StonecutterMenu handler, int recipeIndex) {
        if (client.level == null || !isRecipeIndexAvailable(handler, recipeIndex)) {
            return ItemStack.EMPTY;
        }

        try {
            return handler.getVisibleRecipes().entries().get(recipeIndex).recipe().optionDisplay().resolveForFirstStack(
                    SlotDisplayContext.fromLevel(client.level)
            ).copy();
        } catch (RuntimeException exception) {
            LOGGER.debug("无法解析切石机展示结果：配方索引={}", recipeIndex, exception);
            return ItemStack.EMPTY;
        }
    }

    private boolean hasLockedSelection() {
        return !lockedResultTemplate.isEmpty();
    }

    private ItemStack copyTemplate(ItemStack stack) {
        if (stack.isEmpty()) {
            return ItemStack.EMPTY;
        }

        ItemStack copy = stack.copy();
        copy.setCount(1);
        return copy;
    }

    private void clearLockedSelection() {
        predictionRecipeIndex = -1;
        lockedInputTemplate = ItemStack.EMPTY;
        lockedResultTemplate = ItemStack.EMPTY;
    }

    private int playerInventoryIndexToHandlerSlot(int invIndex) {
        if (invIndex >= 0 && invIndex <= 8) {
            return 29 + invIndex;
        }
        if (invIndex >= 9 && invIndex <= 35) {
            return 2 + (invIndex - 9);
        }
        return -1;
    }

    private boolean isCraftingContextValid(Minecraft client) {
        if (client.player == null || client.level == null) {
            return false;
        }

        if (!(QuickClientScreenAccess.currentScreen(client) instanceof StonecutterScreen)) {
            return false;
        }

        return client.player.containerMenu instanceof StonecutterMenu;
    }

    private List<ItemStack> mainStacks(Inventory inventory) {
        return inventory.getNonEquipmentItems();
    }

    private void sendStatusMessage(Minecraft client, Component message) {
        if (client.player != null) {
            QuickCrossBoxSortStatus.showForClient(client, message);
        }
    }

    private boolean isCraftButtonRapidModeHeld(Minecraft client) {
        return QuickCraftKeyBindings.isAltDown() && QuickCraftKeyBindings.isLeftMouseButtonDown(client);
    }
}
