package com.yiyihehe.quickcraft;

import static com.yiyihehe.quickcraft.QuickContainerCopySources.*;

import com.yiyihehe.quickcraft.compat.QuickLargeBarrel;
import com.yiyihehe.quickcraft.compat.QuickShulkerConnection;
import com.yiyihehe.quickcraft.compat.voidwarehouse.QuickContainerWarehouseReturn;
import com.yiyihehe.quickcraft.compat.voidwarehouse.QuickContainerWarehouseSupply;
import com.yiyihehe.quickcraft.config.QuickCraftConfigs;
import com.yiyihehe.quickcraft.litematica.QuickLitematicaContainerAutofill;
import com.yiyihehe.quickcraft.litematica.QuickLitematicaContainerVerifier;
import com.yiyihehe.quickcraft.render.QuickContainerFillStatus;
import com.yiyihehe.quickcraft.render.QuickContainerToolModeHud;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.BlastFurnaceBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.BrewingStandBlock;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.CrafterBlock;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.DropperBlock;
import net.minecraft.world.level.block.FurnaceBlock;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.world.level.block.SmokerBlock;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.entity.vehicle.minecart.MinecartHopper;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.inventory.BlastFurnaceMenu;
import net.minecraft.world.inventory.BrewingStandMenu;
import net.minecraft.world.inventory.CrafterMenu;
import net.minecraft.world.inventory.FurnaceMenu;
import net.minecraft.world.inventory.DispenserMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.HopperMenu;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ShulkerBoxMenu;
import net.minecraft.world.inventory.SmokerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * 容器内容复制：
 * - 支持漏斗、漏斗矿车、箱子、木桶、潜影盒、发射器、投掷器、合成器、炉子和酿造台
 * - 先用热键记录一个模板
 * - 再按住填充热键对准同类容器，把对应材料按槽位顺序复制进去
 */
public final class QuickContainerCopy implements ClientModInitializer {
    private static final int OPEN_TIMEOUT_TICKS = 20;
    private static final int BACKGROUND_ACTION_TIMEOUT_TICKS = 40;
    private static final int CONTINUOUS_REOPEN_DELAY_TICKS = 1;

    private static boolean lastUseDown;
    private static boolean lastContinuousFillDown;
    private static int pendingTicks;
    private static AbstractContainerMenu pendingWarehouseMenu;
    private static PendingAction pendingAction = PendingAction.NONE;
    private static SupportedContainerType pendingContainerType;
    private static HitResult pendingFillTarget;
    private static QuickContainerFillStatus.Handle pendingFillStatus;
    private static RecordedContainerTemplate recordedTemplate;
    private static boolean allowQuickShulkerSources;
    private static ContinuousFillTask continuousTask;
    private static TargetInteraction suppressedContinuousTarget;
    private static PendingStashRecovery pendingStashRecovery;
    private static Object lastPendingStashScreen;
    private static boolean suppressContainerVerifierRemember;

    @Override
    public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(this::onClientTick);
        QuickContainerFillStatus.initialize();
        QuickContainerToolModeHud.initialize();
        QuickContainerWarehouseSupply.initialize();
    }

    public static boolean handleRecordHotkey(Minecraft client) {
        if (client == null || client.player == null || client.level == null || client.gameMode == null
                || getCurrentScreen(client) != null || !QuickCraftConfigs.isQuickContainerCopyEnabled()) {
            return false;
        }

        HitResult hitResult = client.hitResult;
        if (hitResult == null || hitResult.getType() == HitResult.Type.MISS) {
            clearRecordedTemplate(client);
            return true;
        }

        SupportedContainerType type = getSupportedContainerType(client, hitResult);
        if (type == null) {
            return false;
        }

        pendingAction = PendingAction.RECORD;
        pendingContainerType = type;
        QuickContainerFillStatus.stop(client, pendingFillStatus, false);
        pendingFillTarget = hitResult;
        pendingFillStatus = null;
        pendingWarehouseMenu = null;
        pendingTicks = 0;
        if (hitResult instanceof BlockHitResult blockHitResult) {
            client.gameMode.useItemOn(client.player, InteractionHand.MAIN_HAND, blockHitResult);
        } else if (hitResult instanceof EntityHitResult entityHitResult) {
            client.gameMode.interact(
                    client.player,
                    entityHitResult.getEntity(),
                    entityHitResult,
                    InteractionHand.MAIN_HAND
            );
        } else {
            return false;
        }
        return true;
    }

    public static boolean canApplyTemplateSnapshot(AbstractContainerMenu handler, TemplateSnapshot snapshot) {
        return QuickContainerLock.callForAction(QuickSlotLockAction.COPY_CONTAINER, () -> canApplyTemplateSnapshotWithSlotPolicy(handler, snapshot));
    }

    private static boolean canApplyTemplateSnapshotWithSlotPolicy(AbstractContainerMenu handler, TemplateSnapshot snapshot) {
        SupportedContainerType type = SupportedContainerType.fromPublicType(snapshot.type());
        return type != null && isSupportedHandlerForType(handler, type) && (type != SupportedContainerType.LARGE_BARREL
                || snapshot.slotTemplates().size() == 54);
    }

    public static void applyTemplateSnapshot(
            Minecraft client,
            AbstractContainerMenu handler,
            TemplateSnapshot snapshot,
            boolean useQuickShulkerSources,
            HitResult target,
            QuickContainerFillStatus.Handle fillStatus
    ) {
        QuickContainerLock.runForAction(QuickSlotLockAction.PROJECTION_FILL, () -> applyTemplateSnapshotWithSlotPolicy(client, handler, snapshot, useQuickShulkerSources, target, fillStatus));
    }

    private static void applyTemplateSnapshotWithSlotPolicy(
            Minecraft client,
            AbstractContainerMenu handler,
            TemplateSnapshot snapshot,
            boolean useQuickShulkerSources,
            HitResult target,
            QuickContainerFillStatus.Handle fillStatus
    ) {
        SupportedContainerType type = SupportedContainerType.fromPublicType(snapshot.type());
        QuickLargeBarrel barrelPair = type == SupportedContainerType.LARGE_BARREL ? getLargeBarrelPair(client, target)
                : null;
        if (!canApplyTemplateSnapshot(handler, snapshot) || (type == SupportedContainerType.LARGE_BARREL
                && barrelPair == null)) {
            sendStatusMessage(
                    client,
                    Component.translatable("quickcraft.message.container_copy.projection_type_mismatch")
            );
            return;
        }
        if (barrelPair != null) {
            if (fillStatus == null) {
                fillStatus = QuickContainerFillStatus.begin(client, target);
            }
            QuickContainerFillStatus.confirmLargeBarrel(client, fillStatus, handler);
        }

        RecordedContainerTemplate previousTemplate = recordedTemplate;
        boolean previousQuickShulkerSources = allowQuickShulkerSources;
        recordedTemplate = new RecordedContainerTemplate(
                type,
                copyTemplates(snapshot.slotTemplates()),
                List.copyOf(snapshot.disabledStates())
        );
        allowQuickShulkerSources = useQuickShulkerSources;

        try {
            QuickContainerCopy copy = new QuickContainerCopy();
            FillResult result = copy.applyTemplate(
                    client,
                    handler,
                    SuccessMessage.of("quickcraft.message.container_copy.projection_filled", type.displayName()),
                    true,
                    target != null ? new TargetInteraction(target, type, barrelPair) : null
            );
            QuickContainerFillStatus.finish(client, fillStatus, result.issueCount());
            refreshContainerVerifier(client, target, handler);
            if (result.isComplete()) {
                suppressContinuousFillAfterSingleAction(client, target, type);
            }
        } finally {
            recordedTemplate = previousTemplate;
            allowQuickShulkerSources = previousQuickShulkerSources;
        }
    }

    private void onClientTick(Minecraft client) {
        QuickContainerLock.runForAction(QuickSlotLockAction.COPY_CONTAINER, () -> onClientTickWithSlotPolicy(client));
    }

    private void onClientTickWithSlotPolicy(Minecraft client) {
        QuickContainerWarehouseSupply.tick(client);
        processPendingStashRecovery(client);
        if (!QuickCraftConfigs.isQuickContainerCopyEnabled() && !QuickCraftConfigs
                .isLitematicaContainerAutofillEnabled()) {
            lastUseDown = false;
            lastContinuousFillDown = false;
            pendingAction = PendingAction.NONE;
            pendingContainerType = null;
            QuickContainerFillStatus.stop(client, pendingFillStatus, true);
            pendingFillTarget = null;
            pendingFillStatus = null;
            pendingWarehouseMenu = null;
            pendingTicks = 0;
            stopContinuousTask(client, false, null);
            return;
        }

        handleContinuousFillHotkey(client);
        if (continuousTask != null) {
            QuickContainerLock.runForAction(continuousTask.template.slotLockAction(), () -> processContinuousTask(client));
        }

        if (continuousTask == null) {
            handleUseAttempt(client);
            processPendingOpen(client);
        }
    }

    private void handleContinuousFillHotkey(Minecraft client) {
        boolean fillDown = QuickCraftKeyBindings.isHotkeyDown(
                client,
                QuickCraftConfigs.Hotkeys.CONTINUOUS_CONTAINER_FILL.getKeybind(),
                client.options.keyUse
        );
        if (!fillDown) {
            if (lastContinuousFillDown) {
                boolean showHoldHint = continuousTask != null;
                stopContinuousTask(client, true, null);
                if (showHoldHint) {
                    sendStatusMessage(
                            client,
                            Component.translatable("quickcraft.message.container_copy.hold_to_fill").withStyle(
                                    ChatFormatting.RED
                            )
                    );
                }
            }
            suppressedContinuousTarget = null;
            lastContinuousFillDown = false;
            return;
        }

        if (continuousTask == null) {
            tryStartContinuousTask(client);
        }
        lastContinuousFillDown = true;
    }

    private void tryStartContinuousTask(Minecraft client) {
        if (pendingAction == PendingAction.RECORD) {
            return;
        }
        if (client == null || client.player == null || client.level == null || client.gameMode == null
                || getCurrentScreen(client) != null) {
            return;
        }

        HitResult hitResult = client.hitResult;
        if (hitResult == null || hitResult.getType() == HitResult.Type.MISS) {
            return;
        }

        SupportedContainerType type = getSupportedContainerType(client, hitResult);
        if (type == null) {
            return;
        }
        if (suppressedContinuousTarget != null && targetMatches(client, suppressedContinuousTarget, hitResult, type)) {
            return;
        }

        ContinuousTemplate template = resolveContinuousTemplate(client, hitResult, type);
        QuickLargeBarrel barrelPair = type == SupportedContainerType.BARREL ? getLargeBarrelPair(client, hitResult)
                : null;
        ContinuousTemplate largeBarrelTemplate = barrelPair != null ? resolveContinuousTemplate(
                client,
                hitResult,
                SupportedContainerType.LARGE_BARREL
        ) : null;
        if (template == null && largeBarrelTemplate == null) {
            if (!lastContinuousFillDown) {
                sendStatusMessage(client, Component.translatable("quickcraft.message.container_copy.no_fill_template"));
            }
            return;
        }

        QuickLitematicaContainerAutofill.cancelPendingForContinuousFill(client);
        pendingAction = PendingAction.NONE;
        pendingContainerType = null;
        QuickContainerFillStatus.stop(client, pendingFillStatus, false);
        pendingFillTarget = null;
        pendingFillStatus = null;
        pendingWarehouseMenu = null;
        pendingTicks = 0;
        suppressedContinuousTarget = null;
        ContinuousTemplate initialTemplate = template != null ? template : largeBarrelTemplate;
        continuousTask = new ContinuousFillTask(
                new TargetInteraction(hitResult, initialTemplate.recordedTemplate().type, barrelPair),
                initialTemplate,
                client.level.dimension(),
                template != null ? QuickContainerFillStatus.begin(client, hitResult) : null
        );
        continuousTask.alternateBarrelTemplate = template != null ? largeBarrelTemplate : null;
        continuousTask.worldRef = new WeakReference<>(client.level);
        if (template != null) {
            sendStatusMessage(
                    client,
                    Component.translatable("quickcraft.message.container_copy.background_start", type.displayName())
            );
        }
    }

    public static boolean canHandleContinuousContainerFillHotkey(Minecraft client) {
        if (client == null || client.player == null || client.level == null || client.gameMode == null
                || getCurrentScreen(client) != null) {
            return continuousTask != null;
        }

        if (!QuickCraftConfigs.isQuickContainerCopyEnabled() && !QuickCraftConfigs
                .isLitematicaContainerAutofillEnabled()) {
            return continuousTask != null;
        }

        HitResult hitResult = client.hitResult;
        if (hitResult == null || hitResult.getType() == HitResult.Type.MISS) {
            return continuousTask != null;
        }

        SupportedContainerType type = getSupportedContainerType(client, hitResult);
        if (type == null) {
            return continuousTask != null;
        }

        return hasContinuousTemplate(client, hitResult, type) || (type == SupportedContainerType.BARREL
                && isPotentialLargeBarrel(client, hitResult) && hasContinuousTemplate(
                        client,
                        hitResult,
                        SupportedContainerType.LARGE_BARREL
                ));
    }

    private static boolean hasContinuousTemplate(Minecraft client, HitResult hitResult, SupportedContainerType type) {
        return getContinuousProjectionTemplate(client, hitResult, type) != null || (QuickCraftConfigs
                .isQuickContainerCopyEnabled() && recordedTemplate != null && recordedTemplate.type == type);
    }

    private static TemplateSnapshot getContinuousProjectionTemplate(
            Minecraft client,
            HitResult hitResult,
            SupportedContainerType type
    ) {
        if (!(hitResult instanceof BlockHitResult blockHitResult) || !QuickCraftConfigs
                .isLitematicaContainerAutofillEnabled()) {
            return null;
        }
        TemplateSnapshot snapshot = QuickLitematicaContainerAutofill.getTemplateSnapshot(
                client,
                blockHitResult.getBlockPos(),
                type == SupportedContainerType.LARGE_BARREL
        );
        return snapshot != null && snapshot.type() == type.publicType ? snapshot : null;
    }

    private ContinuousTemplate resolveContinuousTemplate(
            Minecraft client,
            HitResult hitResult,
            SupportedContainerType type
    ) {
        TemplateSnapshot snapshot = getContinuousProjectionTemplate(client, hitResult, type);
        if (snapshot != null) {
            return new ContinuousTemplate(
                    new RecordedContainerTemplate(
                            type,
                            copyTemplates(snapshot.slotTemplates()),
                            List.copyOf(snapshot.disabledStates())
                    ),
                    shouldUseQuickShulker(),
                    SuccessMessage.of("quickcraft.message.container_copy.projection_filled", type.displayName()),
                    QuickSlotLockAction.PROJECTION_FILL
            );
        }

        if (QuickCraftConfigs.isQuickContainerCopyEnabled() && recordedTemplate != null
                && recordedTemplate.type == type) {
            return new ContinuousTemplate(
                    copyRecordedTemplate(recordedTemplate),
                    shouldUseQuickShulker(),
                    SuccessMessage.of("quickcraft.message.container_copy.copied", type.displayName()),
                    QuickSlotLockAction.COPY_CONTAINER
            );
        }

        return null;
    }

    private void processContinuousTask(Minecraft client) {
        if (continuousTask == null) {
            return;
        }
        if (client == null || client.player == null || client.gameMode == null) {
            stopContinuousTask(client, false, null);
            return;
        }
        Screen currentScreen = getCurrentScreen(client);
        if (currentScreen != null && !(currentScreen instanceof AbstractContainerScreen<?>)) {
            stopContinuousTask(
                    client,
                    false,
                    Component.translatable("quickcraft.message.container_copy.background_screen_open")
            );
            return;
        }

        switch (continuousTask.stage) {
            case OPEN_TARGET -> openContinuousTarget(client);
            case WAIT_TARGET_SCREEN -> waitForContinuousTarget(client);
            case FILL_TARGET -> fillContinuousTarget(client);
            case WAIT_SOURCE_SCREEN -> waitForSourceShulker(client);
            case EXTRACT_SOURCE -> extractFromSourceShulker(client);
            case REOPEN_DELAY -> waitBeforeReopen();
        }
    }

    private void openContinuousTarget(Minecraft client) {
        if (continuousTask == null) {
            return;
        }
        AbstractContainerMenu handler = getOpenHandledContainer(client);
        if (handler != null && bindContinuousTargetMenu(client, handler)) {
            continuousTask.stage = ContinuousStage.FILL_TARGET;
            continuousTask.ticks = 0;
            return;
        }
        if (getCurrentScreen(client) != null) {
            stopContinuousTask(
                    client,
                    false,
                    Component.translatable("quickcraft.message.container_copy.background_screen_open")
            );
            return;
        }

        if (!openTarget(client, continuousTask.target)) {
            stopContinuousTask(
                    client,
                    false,
                    Component.translatable("quickcraft.message.container_copy.target_open_failed")
            );
            return;
        }
        continuousTask.stage = ContinuousStage.WAIT_TARGET_SCREEN;
        continuousTask.ticks = 0;
    }

    private void waitForContinuousTarget(Minecraft client) {
        if (continuousTask == null) {
            return;
        }
        continuousTask.ticks++;
        AbstractContainerMenu handler = getOpenHandledContainer(client);
        if (handler == null) {
            if (continuousTask.ticks > OPEN_TIMEOUT_TICKS) {
                stopContinuousTask(
                        client,
                        false,
                        Component.translatable("quickcraft.message.container_copy.target_open_timeout")
                );
            }
            return;
        }

        if (!bindContinuousTargetMenu(client, handler)) {
            boolean keepBarrelOpen = isUnmatchedBarrelMenu(continuousTask, handler);
            stopContinuousTask(
                    client,
                    !keepBarrelOpen,
                    keepBarrelOpen ? null
                            : Component.translatable("quickcraft.message.container_copy.template_type_mismatch")
            );
            return;
        }

        if (continuousTask.target.hitResult() instanceof BlockHitResult hit) {
            QuickContainerLock.bindOpenedBlockContainer(client, handler, hit);
        }
        continuousTask.stage = ContinuousStage.FILL_TARGET;
        continuousTask.ticks = 0;
    }

    private void fillContinuousTarget(Minecraft client) {
        if (continuousTask == null) {
            return;
        }

        AbstractContainerMenu handler = getOpenHandledContainer(client);
        if (continuousTask.warehouseMenu != null && continuousTask.warehouseMenu != handler) {
            stopContinuousTask(client, false, null);
            return;
        }
        if (handler == null) {
            continuousTask.stage = ContinuousStage.OPEN_TARGET;
            return;
        }

        if (!isSupportedHandlerForTarget(client, handler, continuousTask.target)) {
            stopContinuousTask(
                    client,
                    true,
                    Component.translatable("quickcraft.message.container_copy.template_type_mismatch")
            );
            return;
        }

        List<Integer> containerSlotIds = getContainerSlotIds(handler);
        if (continuousTask.temporaryStash != null && countEmptyPlayerStorageSlots(handler) > 0
                && !restoreTemporaryContainerStash(handler, containerSlotIds, client)) {
            stopContinuousTask(
                    client,
                    true,
                    Component.translatable("quickcraft.message.container_copy.temporary_stash_restore_failed")
            );
            return;
        }

        if (QuickContainerWarehouseSupply.ensure(
                client,
                handler,
                continuousTask.template.recordedTemplate().slotTemplates
        ) == QuickContainerWarehouseSupply.Result.WAIT) {
            continuousTask.warehouseMenu = handler;
            return;
        }
        continuousTask.warehouseMenu = null;

        RecordedContainerTemplate previousTemplate = recordedTemplate;
        boolean previousQuickShulkerSources = allowQuickShulkerSources;
        recordedTemplate = continuousTask.template.recordedTemplate();
        allowQuickShulkerSources = continuousTask.template.useQuickShulker();

        FillResult result;
        try {
            result = applyTemplate(
                    client,
                    handler,
                    continuousTask.template.successMessage(),
                    false,
                    continuousTask.target
            );
        } finally {
            recordedTemplate = previousTemplate;
            allowQuickShulkerSources = previousQuickShulkerSources;
        }
        QuickContainerFillStatus.progress(client, continuousTask.fillStatus, result.issueCount());

        if (result.isComplete()) {
            QuickContainerFillStatus.finish(client, continuousTask.fillStatus, 0);
            if (continuousTask.temporaryStash != null && !restoreTemporaryContainerStash(
                    handler,
                    containerSlotIds,
                    client
            )) {
                stopContinuousTask(
                        client,
                        true,
                        Component.translatable("quickcraft.message.container_copy.filled_but_stash_restore_failed")
                );
                return;
            }
            refreshContainerVerifier(client, continuousTask.target.hitResult(), handler);
            stopContinuousTask(client, true, continuousTask.template.successMessage().text());
            return;
        }

        if (!continuousTask.template.useQuickShulker() || result.missingDemands().isEmpty()
                || !canUseQuickShulkerOpenPacket()) {
            QuickContainerFillStatus.finish(client, continuousTask.fillStatus, result.issueCount());
            refreshContainerVerifier(client, continuousTask.target.hitResult(), handler);
            stopContinuousTask(client, true, result.message(continuousTask.template.successMessage()));
            return;
        }

        PrepareBatchResult prepareResult;
        RecordedContainerTemplate previousPrepareTemplate = recordedTemplate;
        recordedTemplate = continuousTask.template.recordedTemplate();
        try {
            prepareResult = preparePlayerStorageForBatchExtraction(
                    handler,
                    containerSlotIds,
                    result.missingDemands(),
                    client
            );
        } finally {
            recordedTemplate = previousPrepareTemplate;
        }
        if (prepareResult == PrepareBatchResult.WAIT) {
            return;
        }
        if (prepareResult == PrepareBatchResult.BLOCKED) {
            stopContinuousTask(
                    client,
                    true,
                    Component.translatable("quickcraft.message.container_copy.shulker_batch_no_space")
            );
            return;
        }

        SourceShulker source = findSourceShulkerForDemandsExcept(handler, result.missingDemands(), -1);
        if (source == null) {
            QuickContainerFillStatus.finish(client, continuousTask.fillStatus, result.issueCount());
            refreshContainerVerifier(client, continuousTask.target.hitResult(), handler);
            stopContinuousTask(client, true, result.message(continuousTask.template.successMessage()));
            return;
        }

        int currentSyncId = handler.containerId;
        if (!sendOpenQuickShulkerPacket(source.slotId())) {
            stopContinuousTask(
                    client,
                    true,
                    Component.translatable("quickcraft.message.container_copy.quick_shulker_open_failed")
            );
            return;
        }

        continuousTask.batchFreeSlotsTarget = -1;
        continuousTask.missingDemands = copyMissingDemands(result.missingDemands());
        continuousTask.currentSourcePlayerIndex = source.playerIndex();
        continuousTask.previousSyncId = currentSyncId;
        continuousTask.stage = ContinuousStage.WAIT_SOURCE_SCREEN;
        continuousTask.ticks = 0;
    }

    private void waitForSourceShulker(Minecraft client) {
        if (continuousTask == null) {
            return;
        }
        continuousTask.ticks++;
        AbstractContainerMenu handler = getOpenHandledContainer(client);
        if (handler == null) {
            if (continuousTask.ticks > BACKGROUND_ACTION_TIMEOUT_TICKS) {
                stopContinuousTask(
                        client,
                        false,
                        Component.translatable("quickcraft.message.container_copy.quick_shulker_open_timeout")
                );
            }
            return;
        }

        if (handler instanceof ShulkerBoxMenu && handler.containerId != continuousTask.previousSyncId) {
            continuousTask.stage = ContinuousStage.EXTRACT_SOURCE;
            continuousTask.ticks = 0;
            return;
        }

        if (continuousTask.ticks > BACKGROUND_ACTION_TIMEOUT_TICKS) {
            stopContinuousTask(
                    client,
                    true,
                    Component.translatable("quickcraft.message.container_copy.quick_shulker_open_timeout")
            );
        }
    }

    private void extractFromSourceShulker(Minecraft client) {
        if (continuousTask == null || continuousTask.missingDemands.isEmpty()) {
            stopContinuousTask(client, true, null);
            return;
        }

        AbstractContainerMenu currentHandler = getOpenHandledContainer(client);
        if (!(currentHandler instanceof ShulkerBoxMenu handler)) {
            stopContinuousTask(
                    client,
                    true,
                    Component.translatable("quickcraft.message.container_copy.quick_shulker_screen_invalid")
            );
            return;
        }

        QuickContainerLock.rememberInventoryShulkerMenu(handler, continuousTask.currentSourcePlayerIndex);
        if (continuousTask.openNextSourceBeforeExtract) {
            openNextSourceShulkerOrReopenTarget(client, handler);
            return;
        }

        ExtractResult extractResult = moveMatchingItemsFromOpenShulker(handler, continuousTask.missingDemands, client);
        continuousTask.missingDemands = extractResult.remainingDemands();

        if (extractResult.moved() > 0) {
            if (continuousTask.missingDemands.isEmpty()) {
                closeCurrentScreen(client);
                continuousTask.stage = ContinuousStage.REOPEN_DELAY;
                continuousTask.ticks = 0;
            } else if (hasPlayerStorageCapacityForAnyDemand(handler, continuousTask.missingDemands)) {
                continuousTask.openNextSourceBeforeExtract = true;
            }
            return;
        }

        openNextSourceShulkerOrReopenTarget(client, handler);
    }

    private void openNextSourceShulkerOrReopenTarget(Minecraft client, ShulkerBoxMenu handler) {
        if (continuousTask == null) {
            return;
        }
        if (!continuousTask.missingDemands.isEmpty() && hasPlayerStorageCapacityForAnyDemand(
                handler,
                continuousTask.missingDemands
        )) {
            SourceShulker nextSource = findSourceShulkerForDemandsExcept(
                    handler,
                    continuousTask.missingDemands,
                    continuousTask.currentSourcePlayerIndex
            );
            if (nextSource != null) {
                int currentSyncId = handler.containerId;
                if (!sendOpenQuickShulkerPacket(nextSource.slotId())) {
                    stopContinuousTask(
                            client,
                            true,
                            Component.translatable("quickcraft.message.container_copy.quick_shulker_open_failed")
                    );
                    return;
                }

                continuousTask.currentSourcePlayerIndex = nextSource.playerIndex();
                continuousTask.previousSyncId = currentSyncId;
                continuousTask.openNextSourceBeforeExtract = false;
                continuousTask.stage = ContinuousStage.WAIT_SOURCE_SCREEN;
                continuousTask.ticks = 0;
                return;
            }
        }

        continuousTask.openNextSourceBeforeExtract = false;
        closeCurrentScreen(client);
        continuousTask.stage = ContinuousStage.REOPEN_DELAY;
        continuousTask.ticks = 0;
    }

    private void waitBeforeReopen() {
        if (continuousTask == null) {
            return;
        }
        continuousTask.ticks++;
        if (continuousTask.ticks >= CONTINUOUS_REOPEN_DELAY_TICKS) {
            continuousTask.stage = ContinuousStage.OPEN_TARGET;
            continuousTask.ticks = 0;
        }
    }

    private boolean openTarget(Minecraft client, TargetInteraction target) {
        HitResult hitResult = target.hitResult();
        if (hitResult instanceof BlockHitResult blockHitResult) {
            suppressContainerVerifierRemember = true;
            try {
                client.gameMode.useItemOn(client.player, InteractionHand.MAIN_HAND, blockHitResult);
            } finally {
                suppressContainerVerifierRemember = false;
            }
            return true;
        }
        if (hitResult instanceof EntityHitResult entityHitResult) {
            client.gameMode.interact(
                    client.player,
                    entityHitResult.getEntity(),
                    entityHitResult,
                    InteractionHand.MAIN_HAND
            );
            return true;
        }
        return false;
    }

    private void stopContinuousTask(Minecraft client, boolean closeScreen, Component message) {
        if (continuousTask == null) {
            return;
        }
        ContinuousFillTask task = continuousTask;
        TemporaryContainerStash stash = task.temporaryStash;
        boolean stashPending = false;
        if (stash != null && !QuickContainerLock.callForAction(task.template.slotLockAction(),
                () -> tryRestoreContinuousStash(client, task, stash))) {
            pendingStashRecovery = new PendingStashRecovery(task.target, task.worldRef, stash, task.template.slotLockAction());
            stashPending = true;
        }
        Component displayMessage = stashPending ? stashPendingMessage(message, stash) : message;
        QuickContainerFillStatus.stop(client, task.fillStatus, displayMessage != null);
        suppressedContinuousTarget = lastContinuousFillDown ? task.target : null;
        if (lastContinuousFillDown) {
            // 本 tick 结束后台任务后仍会进入普通右键处理；消费同一次按住，避免重复打开已填完的容器。
            lastUseDown = true;
        }
        task.batchFreeSlotsTarget = -1;
        task.temporaryStash = null;
        continuousTask = null;
        allowQuickShulkerSources = false;
        clearLitematicaHandledScreenBinding();
        if (closeScreen) {
            closeCurrentScreen(client);
        }
        if (displayMessage != null) {
            sendStatusMessage(client, displayMessage);
        }
    }

    private boolean tryRestoreContinuousStash(
            Minecraft client,
            ContinuousFillTask task,
            TemporaryContainerStash stash
    ) {
        if (client == null
                || client.player == null
                || client.level == null
                || task.worldRef == null
                || task.worldRef.get() != client.level
                || !task.worldKey.equals(client.level.dimension())) {
            return false;
        }
        if (task.stage == ContinuousStage.WAIT_SOURCE_SCREEN || task.stage == ContinuousStage.EXTRACT_SOURCE) {
            return false;
        }
        Screen screen = getCurrentScreen(client);
        if (screen != null && !(screen instanceof AbstractContainerScreen<?>)) {
            return false;
        }
        if (!currentTargetStillMatches(client, task.target, client.hitResult)) {
            return false;
        }
        AbstractContainerMenu handler = getOpenHandledContainer(client);
        if (handler == null || !isSupportedHandlerForTarget(client, handler, task.target)) {
            return false;
        }
        continuousTask = task;
        task.temporaryStash = stash;
        boolean restored = restoreTemporaryContainerStash(handler, getContainerSlotIds(handler), client);
        task.temporaryStash = null;
        return restored;
    }

    private void processPendingStashRecovery(Minecraft client) {
        if (pendingStashRecovery == null) {
            lastPendingStashScreen = null;
            return;
        }
        if (client == null || client.level == null || client.player == null) {
            return;
        }
        Screen currentScreen = getCurrentScreen(client);
        if (currentScreen == null) {
            lastPendingStashScreen = null;
            return;
        }
        if (!(currentScreen instanceof AbstractContainerScreen<?> screen)) {
            return;
        }
        if (screen == lastPendingStashScreen) {
            return;
        }
        lastPendingStashScreen = screen;

        if (continuousTask != null && (continuousTask.stage == ContinuousStage.WAIT_SOURCE_SCREEN
                || continuousTask.stage == ContinuousStage.EXTRACT_SOURCE)) {
            // 已知源盒阶段打开的潜影盒是取料来源，不能当作原目标恢复。
            return;
        }

        PendingStashRecovery pending = pendingStashRecovery;
        if (pending.worldRef() == null || pending.worldRef().get() != client.level || !currentTargetStillMatches(
                client,
                pending.target(),
                client.hitResult
        )) {
            return;
        }
        AbstractContainerMenu handler = screen.getMenu();
        if (!isSupportedHandlerForTarget(client, handler, pending.target())) {
            return;
        }

        pendingStashRecovery = null;
        if (QuickContainerLock.callForAction(pending.slotLockAction(),
                () -> restoreTemporaryContainerStash(handler, getContainerSlotIds(handler), client, pending.stash()))) {} else {
            pendingStashRecovery = pending;
            sendStatusMessage(
                    client,
                    stashMessage("quickcraft.message.container_copy.temporary_stash_recovery_failed", pending.stash())
            );
        }
    }

    /**
     * 原目标寄存尚未恢复时，不能在同一容器的写入路径里清格或丢弃寄存物。
     * 客户端菜单库存与世界方块实体不是同一对象，只能按本次操作的实际目标位置和类型判断关系：
     * 同目标/可能同一容器先恢复，恢复失败就阻断；确认无关的容器照常操作；无法排除碰撞时阻断。
     */
    private boolean preparePendingStashForHandler(
            Minecraft client,
            AbstractContainerMenu handler,
            TargetInteraction operationTarget
    ) {
        PendingStashRecovery pending = pendingStashRecovery;
        if (pending == null) {
            return true;
        }
        if (client == null || client.level == null || pending.worldRef() == null || pending.worldRef()
                .get() != client.level) {
            return true;
        }
        StashTargetRelation relation = classifyStashTarget(client, pending.target(), operationTarget);
        if (relation == StashTargetRelation.UNRELATED) {
            return true;
        }
        if (relation == StashTargetRelation.SAME_CONTAINER && isSupportedHandlerForTarget(
                client,
                handler,
                pending.target()
        ) && QuickContainerLock.callForAction(pending.slotLockAction(),
                () -> restoreTemporaryContainerStash(handler, getContainerSlotIds(handler), client, pending.stash()))) {
            pendingStashRecovery = null;
            return true;
        }
        return false;
    }

    private StashTargetRelation classifyStashTarget(
            Minecraft client,
            TargetInteraction stashedTarget,
            TargetInteraction operationTarget
    ) {
        if (operationTarget == null) {
            return StashTargetRelation.UNCERTAIN;
        }
        if (!(stashedTarget.hitResult() instanceof BlockHitResult stashedHit) || !(operationTarget
                .hitResult() instanceof BlockHitResult operationHit)) {
            if (!QuickContainerFillStatus.sameTarget(client, stashedTarget.hitResult(), operationTarget.hitResult())) {
                return StashTargetRelation.UNRELATED;
            }
            return stashedTarget.type() == operationTarget.type() ? StashTargetRelation.SAME_CONTAINER
                    : StashTargetRelation.UNCERTAIN;
        }

        BlockPos stashedPos = stashedHit.getBlockPos();
        BlockPos operationPos = operationHit.getBlockPos();
        boolean sameType = stashedTarget.type() == operationTarget.type();
        boolean largeBarrelTarget = stashedTarget.type() == SupportedContainerType.LARGE_BARREL || operationTarget
                .type() == SupportedContainerType.LARGE_BARREL;
        if (largeBarrelTarget && stashedTarget.barrelPair() != null && stashedTarget.barrelPair().equals(
                operationTarget.barrelPair()
        ) && sameType) {
            return StashTargetRelation.SAME_CONTAINER;
        }
        if (stashedPos.equals(operationPos)) {
            return sameType && !largeBarrelTarget ? StashTargetRelation.SAME_CONTAINER : StashTargetRelation.UNCERTAIN;
        }
        if (sameType && QuickContainerFillStatus.sameTarget(
                client,
                stashedTarget.hitResult(),
                operationTarget.hitResult()
        )) {
            return StashTargetRelation.SAME_CONTAINER;
        }
        if (largeBarrelTarget && (includesBarrelHalf(stashedTarget.barrelPair(), operationPos) || includesBarrelHalf(
                operationTarget.barrelPair(),
                stashedPos
        ))) {
            return StashTargetRelation.UNCERTAIN;
        }
        if (areConnectedChestHalves(client, stashedPos, operationPos)) {
            return StashTargetRelation.UNCERTAIN;
        }
        return StashTargetRelation.UNRELATED;
    }

    private boolean areConnectedChestHalves(Minecraft client, BlockPos firstPos, BlockPos secondPos) {
        if (client == null || client.level == null || firstPos.distManhattan(secondPos) != 1) {
            return false;
        }
        var firstState = client.level.getBlockState(firstPos);
        var secondState = client.level.getBlockState(secondPos);
        if (!(firstState.getBlock() instanceof ChestBlock) || firstState.getBlock() != secondState.getBlock()) {
            return false;
        }
        ChestType firstType = firstState.getValue(ChestBlock.TYPE);
        return firstType != ChestType.SINGLE && secondState.getValue(ChestBlock.TYPE) == firstType.getOpposite()
                && firstState.getValue(ChestBlock.FACING) == secondState.getValue(ChestBlock.FACING) && ChestBlock
                        .getConnectedBlockPos(firstPos, firstState).equals(secondPos);
    }

    private Component stashPendingMessage(Component reason, TemporaryContainerStash stash) {
        Component pending = stashMessage("quickcraft.message.container_copy.temporary_stash_pending", stash);
        return reason == null ? pending
                : Component.translatable(
                        "quickcraft.message.container_copy.temporary_stash_pending_with_reason",
                        reason,
                        pending
                );
    }

    private Component stashMessage(String key, TemporaryContainerStash stash) {
        return Component.translatable(key, stash.stack().getHoverName(), stash.stack().getCount());
    }

    public static boolean shouldHideBackgroundHandledScreen() {
        return continuousTask != null;
    }

    /**
     * 连续填充期间只保留后台 AbstractContainerMenu，不真正把容器界面切到前台。
     */
    public static boolean shouldSuppressBackgroundHandledScreenOpen(AbstractContainerMenu handler) {
        ContinuousFillTask task = continuousTask;
        return task != null && !(task.stage == ContinuousStage.WAIT_TARGET_SCREEN && isUnmatchedBarrelMenu(
                task,
                handler
        ));
    }

    /**
     * 连续填充热键默认就是鼠标右键，前台不弹界面后要额外压住原版 use 输入。
     */
    public static boolean shouldSuppressContinuousFillUseInput() {
        return continuousTask != null || suppressedContinuousTarget != null && lastContinuousFillDown;
    }

    public static boolean shouldSuppressContainerVerifierRemember() {
        return suppressContainerVerifierRemember;
    }

    private static void refreshContainerVerifier(Minecraft client, HitResult target, AbstractContainerMenu handler) {
        if (target instanceof BlockHitResult blockHit && FabricLoader.getInstance().isModLoaded("litematica")) {
            QuickLitematicaContainerVerifier.refreshFilledContainer(client, blockHit.getBlockPos(), handler);
        }
    }

    private void clearLitematicaHandledScreenBinding() {
        if (FabricLoader.getInstance().isModLoaded("litematica")) {
            QuickLitematicaContainerVerifier.clearCurrentHandledScreenBinding();
        }
    }

    private static Screen getCurrentScreen(Minecraft client) {
        return QuickClientScreenAccess.currentScreen(client);
    }

    private AbstractContainerMenu getOpenHandledContainer(Minecraft client) {
        if (client == null || client.player == null) {
            return null;
        }

        if (getCurrentScreen(client) instanceof AbstractContainerScreen<?> screen) {
            return screen.getMenu();
        }

        AbstractContainerMenu handler = client.player.containerMenu;
        if (handler == null || handler == client.player.inventoryMenu || handler.containerId == 0) {
            return null;
        }

        return handler;
    }

    private boolean targetMatches(
            Minecraft client,
            TargetInteraction target,
            HitResult hitResult,
            SupportedContainerType type
    ) {
        return matchesTargetType(client, hitResult, type, target.type()) && QuickContainerFillStatus.sameTarget(
                client,
                target.hitResult(),
                hitResult
        );
    }

    /**
     * 保存的 type 只描述记录时的容器；同形状菜单（小箱/木桶/三行ChestMenu）还要核对当前世界里准星目标的实际类型，
     * 避免原容器被拆换后从同坐标的另一类容器取走物品。
     */
    private boolean currentTargetStillMatches(Minecraft client, TargetInteraction target, HitResult currentHitResult) {
        return targetMatches(client, target, currentHitResult, getSupportedContainerType(client, currentHitResult));
    }

    public static boolean isContainerFillHotkeyDown(Minecraft client) {
        var keybind = QuickCraftConfigs.Hotkeys.CONTINUOUS_CONTAINER_FILL.getKeybind();
        return !keybind.getKeys().isEmpty() && QuickCraftKeyBindings.isHotkeyDown(
                client,
                keybind,
                client.options.keyUse
        );
    }

    public static boolean requireContainerFillHotkey(Minecraft client) {
        var keybind = QuickCraftConfigs.Hotkeys.CONTINUOUS_CONTAINER_FILL.getKeybind();
        if (isContainerFillHotkeyDown(client)) {
            return true;
        }
        String messageKey = keybind.getKeys().isEmpty() ? "quickcraft.message.container_copy.fill_hotkey_unbound"
                : "quickcraft.message.container_copy.hold_to_fill";
        sendStatusMessage(client, Component.translatable(messageKey).withStyle(ChatFormatting.RED));
        return false;
    }

    private void handleUseAttempt(Minecraft client) {
        if (suppressedContinuousTarget != null && lastContinuousFillDown) {
            lastUseDown = QuickCraftKeyBindings.isVanillaKeyDown(client, client.options.keyUse);
            return;
        }
        if (pendingAction != PendingAction.NONE
                || !QuickCraftConfigs.isQuickContainerCopyEnabled()
                || recordedTemplate == null
                || client.player == null
                || client.level == null
                || getCurrentScreen(client) != null) {
            lastUseDown = false;
            return;
        }

        boolean useDown = QuickCraftKeyBindings.isVanillaKeyDown(client, client.options.keyUse);
        if (useDown && !lastUseDown) {
            if (QuickMaterialCollector.shouldHandleCurrentTarget(client) || QuickLitematicaContainerAutofill
                    .shouldHandleCurrentTarget(client)) {
                lastUseDown = true;
                return;
            }

            SupportedContainerType type = getSupportedContainerType(client, client.hitResult);
            boolean largeBarrelTemplate = recordedTemplate.type == SupportedContainerType.LARGE_BARREL;
            if (matchesTargetType(client, client.hitResult, type, recordedTemplate.type) && (largeBarrelTemplate
                    ? isContainerFillHotkeyDown(client)
                    : requireContainerFillHotkey(client))) {
                pendingAction = PendingAction.APPLY;
                pendingContainerType = type;
                pendingFillTarget = client.hitResult;
                pendingWarehouseMenu = null;
                pendingTicks = 0;
                pendingFillStatus = largeBarrelTemplate ? null
                        : QuickContainerFillStatus.begin(client, pendingFillTarget);
            }
        }

        lastUseDown = useDown;
    }

    private void processPendingOpen(Minecraft client) {
        if (pendingAction == PendingAction.NONE) {
            return;
        }

        pendingTicks++;
        if (!(getCurrentScreen(client) instanceof AbstractContainerScreen<?> screen)
                || pendingWarehouseMenu != null && pendingWarehouseMenu != screen.getMenu()) {
            if (pendingWarehouseMenu != null || pendingTicks > OPEN_TIMEOUT_TICKS) {
                QuickContainerFillStatus.stop(client, pendingFillStatus, true);
                pendingAction = PendingAction.NONE;
                pendingContainerType = null;
                pendingFillTarget = null;
                pendingFillStatus = null;
                pendingWarehouseMenu = null;
                pendingTicks = 0;
            }
            return;
        }

        AbstractContainerMenu handler = screen.getMenu();
        SupportedContainerType expectedType = pendingContainerType;
        SupportedContainerType type = expectedType;
        QuickLargeBarrel barrelPair = type == SupportedContainerType.BARREL && QuickLargeBarrel.hasSixRows(handler)
                ? getLargeBarrelPair(client, pendingFillTarget)
                : null;
        if (barrelPair != null) {
            type = SupportedContainerType.LARGE_BARREL;
        }
        if (type == null || !isSupportedHandlerForType(handler, type)) {
            QuickContainerFillStatus.stop(client, pendingFillStatus, true);
            pendingAction = PendingAction.NONE;
            pendingContainerType = null;
            pendingFillTarget = null;
            pendingFillStatus = null;
            pendingWarehouseMenu = null;
            pendingTicks = 0;
            return;
        }

        PendingAction action = pendingAction;
        HitResult fillTarget = pendingFillTarget;
        QuickContainerFillStatus.Handle fillStatus = pendingFillStatus;
        pendingAction = PendingAction.NONE;
        pendingContainerType = null;
        pendingFillTarget = null;
        pendingFillStatus = null;
        pendingWarehouseMenu = null;
        pendingTicks = 0;

        if (action == PendingAction.RECORD) {
            recordTemplate(client, handler, type);
            closeCurrentScreen(client);
            return;
        }

        if (recordedTemplate != null && recordedTemplate.type == SupportedContainerType.LARGE_BARREL
                && type == SupportedContainerType.BARREL) {
            return;
        }
        if (recordedTemplate == null || recordedTemplate.type != type) {
            QuickContainerFillStatus.stop(client, fillStatus, true);
            sendStatusMessage(
                    client,
                    Component.translatable("quickcraft.message.container_copy.no_record_for_type", type.displayName())
            );
            if (recordedTemplate == null || !isBarrelType(type) || !isBarrelType(recordedTemplate.type)) {
                closeCurrentScreen(client);
            }
            return;
        }

        if (QuickContainerWarehouseSupply.ensure(
                client,
                handler,
                recordedTemplate.slotTemplates
        ) == QuickContainerWarehouseSupply.Result.WAIT) {
            // 还差仓库到货：把这次待处理状态原样放回，下一 tick 重新判定。
            pendingAction = action;
            pendingContainerType = expectedType;
            pendingFillTarget = fillTarget;
            pendingFillStatus = fillStatus;
            pendingWarehouseMenu = handler;
            pendingTicks = 0;
            return;
        }

        if (barrelPair != null) {
            if (fillStatus == null) {
                fillStatus = QuickContainerFillStatus.begin(client, fillTarget);
            }
            QuickContainerFillStatus.confirmLargeBarrel(client, fillStatus, handler);
        }
        allowQuickShulkerSources = shouldUseQuickShulker();
        try {
            FillResult result = applyTemplate(
                    client,
                    handler,
                    SuccessMessage.of("quickcraft.message.container_copy.copied", recordedTemplate.type.displayName()),
                    true,
                    fillTarget != null ? new TargetInteraction(fillTarget, type, barrelPair) : null
            );
            QuickContainerFillStatus.finish(client, fillStatus, result.issueCount());
            refreshContainerVerifier(client, fillTarget, handler);
            if (result.isComplete()) {
                suppressContinuousFillAfterSingleAction(client, fillTarget, type);
            }
        } finally {
            allowQuickShulkerSources = false;
        }
        closeCurrentScreen(client);
    }

    private static void suppressContinuousFillAfterSingleAction(
            Minecraft client,
            HitResult target,
            SupportedContainerType type
    ) {
        boolean hotkeyHeld = QuickCraftKeyBindings.isHotkeyDown(
                client,
                QuickCraftConfigs.Hotkeys.CONTINUOUS_CONTAINER_FILL.getKeybind(),
                client.options.keyUse
        );
        if ((!lastContinuousFillDown && !hotkeyHeld) || continuousTask != null || target == null) {
            return;
        }
        suppressedContinuousTarget = new TargetInteraction(target, type);
    }

    private void recordTemplate(Minecraft client, AbstractContainerMenu handler, SupportedContainerType type) {
        List<Integer> containerSlotIds = getContainerSlotIds(handler);
        List<ItemStack> templates = new ArrayList<>(containerSlotIds.size());
        List<Boolean> disabledStates = new ArrayList<>(containerSlotIds.size());

        for (int slotId : containerSlotIds) {
            ItemStack stack = handler.getSlot(slotId).getItem();
            templates.add(stack.isEmpty() ? ItemStack.EMPTY : stack.copy());
            disabledStates.add(isCrafterInputSlotDisabled(handler, slotId));
        }

        recordedTemplate = new RecordedContainerTemplate(type, templates, disabledStates);
        sendStatusMessage(
                client,
                Component.translatable("quickcraft.message.container_copy.recorded", type.displayName())
        );
    }

    public static List<ItemStack> warehouseDeficits(AbstractContainerMenu handler, List<ItemStack> templates) {
        List<ItemStack> deficits = new ArrayList<>();
        List<Integer> slotIds = getContainerSlotIds(handler);
        for (int i = 0; i < slotIds.size() && i < templates.size(); i++) {
            ItemStack template = templates.get(i);
            if (template.isEmpty()) {
                continue;
            }
            Slot slot = handler.getSlot(slotIds.get(i));
            if (QuickContainerLock.isLockedSlot(handler, slot) || !slot.isActive() || !slot.mayPlace(template)) {
                continue;
            }
            ItemStack current = slot.getItem();
            int have = ItemStack.isSameItemSameComponents(current, template) ? current.getCount() : 0;
            if (template.getCount() > have) {
                deficits.add(template.copyWithCount(template.getCount() - have));
            }
        }
        return deficits;
    }

    private FillResult applyTemplate(
            Minecraft client,
            AbstractContainerMenu handler,
            SuccessMessage successMessage,
            boolean showMessages,
            TargetInteraction operationTarget
    ) {
        QuickContainerWarehouseReturn.markActivity();
        List<Component> missingMessages = new ArrayList<>();
        List<Component> blockedMessages = new ArrayList<>();
        List<MissingDemand> missingDemands = new ArrayList<>();

        if (client.player == null || client.gameMode == null || recordedTemplate == null) {
            return FillResult.empty();
        }

        if (!handler.getCarried().isEmpty()) {
            FillResult result = FillResult.blocked(
                    Component.translatable("quickcraft.message.container_copy.cursor_stack_blocked")
            );
            if (showMessages) {
                sendStatusMessage(client, result.message(successMessage));
            }
            return result;
        }

        if (!preparePendingStashForHandler(client, handler, operationTarget)) {
            PendingStashRecovery pending = pendingStashRecovery;
            FillResult result = FillResult.blocked(
                    stashMessage("quickcraft.message.container_copy.temporary_stash_recovery_failed", pending.stash())
            );
            if (showMessages) {
                sendStatusMessage(client, result.message(successMessage));
            }
            return result;
        }

        List<Integer> containerSlotIds = getContainerSlotIds(handler);
        applyCrafterSlotStates(handler, containerSlotIds, client);
        if (client.player.getAbilities().instabuild && QuickCraftConfigs.isCreativeContainerFillEnabled()) {
            FillResult result = applyCreativeTemplate(client, handler, containerSlotIds);
            if (showMessages) {
                Component message = result.isComplete() ? successMessage.text()
                        : Component.translatable(
                                "quickcraft.message.container_copy.creative_partial_failed",
                                joinTexts(result.blockedMessages())
                        );
                sendStatusMessage(client, message);
            }
            return result;
        }

        List<Integer> excessSlotIndexes = new ArrayList<>();
        List<Integer> wrongSlotIndexes = new ArrayList<>();

        // 先补齐正确格/空格，材料优先从容器内其它错误格拿，背包只做补充来源。
        for (int i = 0; i < containerSlotIds.size() && i < recordedTemplate.slotTemplates.size(); i++) {
            ItemStack template = recordedTemplate.slotTemplates.get(i);
            int containerSlotId = containerSlotIds.get(i);
            Slot slot = handler.getSlot(containerSlotId);
            if (QuickContainerLock.isLockedSlot(handler, slot)) {
                continue;
            }
            if (template.isEmpty()) {
                if (slot.hasItem()) {
                    wrongSlotIndexes.add(i);
                }
                continue;
            }

            ItemStack currentStack = slot.getItem();
            if (!currentStack.isEmpty() && !ItemStack.isSameItemSameComponents(currentStack, template)) {
                wrongSlotIndexes.add(i);
                continue;
            }
            if (currentStack.getCount() > template.getCount()) {
                excessSlotIndexes.add(i);
                continue;
            }

            int neededCount = currentStack.isEmpty() ? template.getCount()
                    : Math.max(0, template.getCount() - currentStack.getCount());
            if (neededCount <= 0) {
                continue;
            }

            int missingCount = fillContainerSlotFromContainer(
                    handler,
                    containerSlotIds,
                    i,
                    template,
                    neededCount,
                    client
            );
            if (missingCount > 0) {
                missingCount = fillContainerSlot(handler, containerSlotId, template, missingCount, client);
            }
            if (missingCount > 0) {
                missingMessages.add(
                        Component.translatable(
                                "quickcraft.message.container_copy.slot_missing_item",
                                i + 1,
                                missingCount,
                                template.getHoverName()
                        )
                );
                addMissingDemand(missingDemands, template, missingCount);
            }
        }

        for (int index : excessSlotIndexes) {
            if (index >= containerSlotIds.size() || index >= recordedTemplate.slotTemplates.size()) {
                continue;
            }

            int containerSlotId = containerSlotIds.get(index);
            ItemStack template = recordedTemplate.slotTemplates.get(index);
            Slot slot = handler.getSlot(containerSlotId);
            if (QuickContainerLock.isLockedSlot(handler, slot)) {
                continue;
            }
            int extraCount = slot.getItem().getCount() - template.getCount();
            if (extraCount <= 0) {
                continue;
            }

            if (!trimMatchingContainerSlot(handler, containerSlotId, template, client)) {
                blockedMessages.add(
                        Component.translatable(
                                "quickcraft.message.container_copy.slot_extra_item",
                                index + 1,
                                extraCount,
                                template.getHoverName()
                        )
                );
            }
        }

        // 错误格先尝试容器内部换位，再动背包，避免打乱容器时第一次只把东西全取出来。
        for (int index : wrongSlotIndexes) {
            if (index >= containerSlotIds.size() || index >= recordedTemplate.slotTemplates.size()) {
                continue;
            }

            int containerSlotId = containerSlotIds.get(index);
            ItemStack template = recordedTemplate.slotTemplates.get(index);
            if (QuickContainerLock.isLockedSlot(handler, containerSlotId)) {
                continue;
            }
            if (template.isEmpty()) {
                continue;
            }

            int missingCount = normalizeNonEmptyTemplateSlot(handler, containerSlotIds, index, template, client);
            if (missingCount > 0) {
                missingMessages.add(
                        Component.translatable(
                                "quickcraft.message.container_copy.slot_missing_item",
                                index + 1,
                                missingCount,
                                template.getHoverName()
                        )
                );
                addMissingDemand(missingDemands, template, missingCount);
            }
        }

        for (int i = 0; i < containerSlotIds.size() && i < recordedTemplate.slotTemplates.size(); i++) {
            if (excessSlotIndexes.contains(i)) {
                continue;
            }

            ItemStack template = recordedTemplate.slotTemplates.get(i);
            if (template.isEmpty()) {
                continue;
            }

            int containerSlotId = containerSlotIds.get(i);
            Slot slot = handler.getSlot(containerSlotId);
            if (QuickContainerLock.isLockedSlot(handler, slot)) {
                continue;
            }
            if (!slot.hasItem() || !ItemStack.isSameItemSameComponents(slot.getItem(), template) || slot.getItem()
                    .getCount() <= template.getCount()) {
                continue;
            }

            int extraCount = slot.getItem().getCount() - template.getCount();
            if (!trimMatchingContainerSlot(handler, containerSlotId, template, client)) {
                blockedMessages.add(
                        Component.translatable(
                                "quickcraft.message.container_copy.slot_extra_item",
                                i + 1,
                                extraCount,
                                template.getHoverName()
                        )
                );
            }
        }

        for (int index : wrongSlotIndexes) {
            if (index >= containerSlotIds.size() || index >= recordedTemplate.slotTemplates.size()) {
                continue;
            }

            ItemStack template = recordedTemplate.slotTemplates.get(index);
            if (!template.isEmpty()) {
                continue;
            }

            int containerSlotId = containerSlotIds.get(index);
            if (QuickContainerLock.isLockedSlot(handler, containerSlotId)) {
                continue;
            }
            if (!tryMoveSlotToPlayerStorage(handler, containerSlotId, client)) {
                blockedMessages.add(
                        Component.translatable("quickcraft.message.container_copy.slot_cannot_clear", index + 1)
                );
            }
        }

        FillResult result = new FillResult(missingMessages, blockedMessages, missingDemands);
        if (showMessages) {
            sendStatusMessage(client, result.message(successMessage));
        }
        return result;
    }

    private void addMissingDemand(List<MissingDemand> missingDemands, ItemStack template, int count) {
        if (count <= 0 || template.isEmpty()) {
            return;
        }

        for (int i = 0; i < missingDemands.size(); i++) {
            MissingDemand demand = missingDemands.get(i);
            if (ItemStack.isSameItemSameComponents(demand.template(), template)) {
                missingDemands.set(i, new MissingDemand(demand.template(), demand.count() + count));
                return;
            }
        }

        ItemStack demandTemplate = template.copy();
        demandTemplate.setCount(1);
        missingDemands.add(new MissingDemand(demandTemplate, count));
    }

    private FillResult applyCreativeTemplate(
            Minecraft client,
            AbstractContainerMenu handler,
            List<Integer> containerSlotIds
    ) {
        List<Component> blockedMessages = new ArrayList<>();
        for (int i = 0; i < containerSlotIds.size() && i < recordedTemplate.slotTemplates.size(); i++) {
            int containerSlotId = containerSlotIds.get(i);
            Slot slot = handler.getSlot(containerSlotId);
            ItemStack template = recordedTemplate.slotTemplates.get(i);
            if (QuickContainerLock.isLockedSlot(handler, slot)) {
                continue;
            }
            if (slotMatchesTemplate(slot, template)) {
                continue;
            }
            if (!slot.isActive()) {
                blockedMessages.add(
                        Component.translatable("quickcraft.message.container_copy.slot_cannot_fill", i + 1)
                );
                continue;
            }

            boolean applied = template.isEmpty() ? clearContainerSlotInCreative(handler, containerSlotId, client)
                    : setContainerSlotInCreative(handler, containerSlotId, template, client);
            if (!applied) {
                blockedMessages.add(
                        Component.translatable("quickcraft.message.container_copy.slot_cannot_fill", i + 1)
                );
            }
        }

        return new FillResult(List.of(), blockedMessages, List.of());
    }

    private static Component joinTexts(List<Component> texts) {
        MutableComponent joined = Component.empty();
        for (int i = 0; i < texts.size(); i++) {
            if (i > 0) {
                joined.append(Component.translatable("quickcraft.message.separator"));
            }
            joined.append(texts.get(i));
        }
        return joined;
    }

    private boolean slotMatchesTemplate(Slot slot, ItemStack template) {
        ItemStack currentStack = slot.getItem();
        if (template.isEmpty()) {
            return currentStack.isEmpty();
        }

        return !currentStack.isEmpty() && ItemStack.isSameItemSameComponents(currentStack, template) && currentStack
                .getCount() == template.getCount();
    }

    private boolean setContainerSlotInCreative(
            AbstractContainerMenu handler,
            int containerSlotId,
            ItemStack template,
            Minecraft client
    ) {
        Slot targetSlot = handler.getSlot(containerSlotId);
        if (!targetSlot.isActive() || !targetSlot.mayPlace(template) || template.getCount() > Math.min(
                template.getMaxStackSize(),
                targetSlot.getMaxStackSize(template)
        )) {
            return false;
        }

        if (targetSlot.hasItem() && !clearContainerSlotInCreative(handler, containerSlotId, client)) {
            return false;
        }

        int scratchSlotId = findCreativeScratchSlotId(handler);
        if (scratchSlotId == -1) {
            return false;
        }

        Slot scratchSlot = handler.getSlot(scratchSlotId);
        ItemStack originalScratchStack = scratchSlot.getItem().copy();
        setCreativePlayerSlot(handler, scratchSlotId, template.copy(), client);

        client.gameMode.handleContainerInput(
                handler.containerId,
                scratchSlotId,
                0,
                ContainerInput.PICKUP,
                client.player
        );
        client.gameMode.handleContainerInput(
                handler.containerId,
                containerSlotId,
                0,
                ContainerInput.PICKUP,
                client.player
        );

        if (!handler.getCarried().isEmpty()) {
            returnCursorStack(handler, scratchSlotId, client);
        }
        setCreativePlayerSlot(handler, scratchSlotId, originalScratchStack, client);
        return handler.getCarried().isEmpty() && targetSlot.hasItem() && ItemStack.isSameItemSameComponents(
                targetSlot.getItem(),
                template
        ) && targetSlot.getItem().getCount() == template.getCount();
    }

    private boolean clearContainerSlotInCreative(AbstractContainerMenu handler, int containerSlotId, Minecraft client) {
        Slot targetSlot = handler.getSlot(containerSlotId);
        if (!targetSlot.hasItem()) {
            return true;
        }
        if (!targetSlot.mayPickup(client.player)) {
            return false;
        }

        int scratchSlotId = findCreativeScratchSlotId(handler);
        if (scratchSlotId == -1) {
            return false;
        }

        Slot scratchSlot = handler.getSlot(scratchSlotId);
        ItemStack originalScratchStack = scratchSlot.getItem().copy();
        setCreativePlayerSlot(handler, scratchSlotId, ItemStack.EMPTY, client);

        client.gameMode.handleContainerInput(
                handler.containerId,
                containerSlotId,
                0,
                ContainerInput.PICKUP,
                client.player
        );
        returnCursorStack(handler, scratchSlotId, client);
        setCreativePlayerSlot(handler, scratchSlotId, originalScratchStack, client);
        return handler.getCarried().isEmpty() && !targetSlot.hasItem();
    }

    private int findCreativeScratchSlotId(AbstractContainerMenu handler) {
        int fallbackSlotId = -1;
        for (int slotId : getPlayerStorageSlotIds(handler)) {
            Slot slot = handler.getSlot(slotId);
            if (!slot.isActive()) {
                continue;
            }
            if (!slot.hasItem()) {
                return slotId;
            }
            if (fallbackSlotId == -1) {
                fallbackSlotId = slotId;
            }
        }

        return fallbackSlotId;
    }

    private void setCreativePlayerSlot(AbstractContainerMenu handler, int slotId, ItemStack stack, Minecraft client) {
        int creativeSlotId = getCreativePlayerScreenSlotId(handler.getSlot(slotId));
        if (creativeSlotId == -1) {
            return;
        }

        ItemStack stackCopy = stack.isEmpty() ? ItemStack.EMPTY : stack.copy();
        client.gameMode.handleCreativeModeItemAdd(stackCopy, creativeSlotId);
        handler.getSlot(slotId).set(stackCopy.copy());
    }

    private int getCreativePlayerScreenSlotId(Slot slot) {
        if (!isPlayerStorageSlot(slot)) {
            return -1;
        }

        int index = slot.getContainerSlot();
        return index < 9 ? 36 + index : index;
    }

    private void applyCrafterSlotStates(
            AbstractContainerMenu handler,
            List<Integer> containerSlotIds,
            Minecraft client
    ) {
        if (!(handler instanceof CrafterMenu crafterHandler) || client.gameMode == null || recordedTemplate == null) {
            return;
        }

        for (int i = 0; i < containerSlotIds.size() && i < recordedTemplate.disabledStates.size(); i++) {
            int slotId = containerSlotIds.get(i);
            if (QuickContainerLock.isLockedSlot(handler, slotId)) {
                continue;
            }
            boolean shouldBeEnabled = !recordedTemplate.disabledStates.get(i);
            boolean isEnabled = !crafterHandler.isSlotDisabled(slotId);
            if (isEnabled == shouldBeEnabled) {
                continue;
            }

            crafterHandler.setSlotState(slotId, shouldBeEnabled);
            client.gameMode.handleSlotStateChanged(slotId, handler.containerId, shouldBeEnabled);
        }
    }

    private int fillContainerSlot(
            AbstractContainerMenu handler,
            int containerSlotId,
            ItemStack template,
            int neededCount,
            Minecraft client
    ) {
        Slot targetSlot = handler.getSlot(containerSlotId);
        if (!targetSlot.isActive() || !targetSlot.mayPlace(template)) {
            return neededCount;
        }

        int remaining = neededCount;
        while (remaining > 0) {
            int sourceSlotId = findMatchingPlayerSlotId(handler, template);
            if (sourceSlotId == -1) {
                break;
            }

            int moved = moveItemsToTargetSlot(handler, sourceSlotId, containerSlotId, remaining, client);
            if (moved <= 0) {
                break;
            }

            remaining -= moved;
        }

        return remaining;
    }

    private int normalizeNonEmptyTemplateSlot(
            AbstractContainerMenu handler,
            List<Integer> containerSlotIds,
            int templateIndex,
            ItemStack template,
            Minecraft client
    ) {
        int containerSlotId = containerSlotIds.get(templateIndex);
        Slot targetSlot = handler.getSlot(containerSlotId);
        if (!targetSlot.isActive() || !targetSlot.mayPlace(template) || !handler.getCarried().isEmpty()) {
            return template.getCount();
        }

        ItemStack targetStack = targetSlot.getItem();
        if (!targetStack.isEmpty() && ItemStack.isSameItemSameComponents(targetStack, template)) {
            int neededCount = template.getCount() - targetStack.getCount();
            if (neededCount <= 0) {
                return 0;
            }
            int missingCount = fillContainerSlotFromContainer(
                    handler,
                    containerSlotIds,
                    templateIndex,
                    template,
                    neededCount,
                    client
            );
            return missingCount == 0 ? 0 : fillContainerSlot(handler, containerSlotId, template, missingCount, client);
        }

        int sourceSlotId = findMatchingWrongContainerSlotId(handler, containerSlotIds, templateIndex, template);
        if (sourceSlotId != -1 && swapContainerSlots(handler, sourceSlotId, containerSlotId, client)) {
            return topUpMatchingContainerSlot(handler, containerSlotId, template, client);
        }

        if (!targetSlot.mayPickup(client.player)) {
            return template.getCount();
        }
        if (tryMoveSlotToPlayerStorage(handler, containerSlotId, client)) {
            return fillContainerSlot(handler, containerSlotId, template, template.getCount(), client);
        }

        int playerSourceSlotId = findBestReplacementSourceSlotId(handler, template);
        if (playerSourceSlotId == -1) {
            return template.getCount();
        }

        if (!swapPlayerStackIntoContainerSlot(handler, playerSourceSlotId, containerSlotId, client)) {
            return template.getCount();
        }

        return topUpMatchingContainerSlot(handler, containerSlotId, template, client);
    }

    private int fillContainerSlotFromContainer(
            AbstractContainerMenu handler,
            List<Integer> containerSlotIds,
            int targetTemplateIndex,
            ItemStack template,
            int neededCount,
            Minecraft client
    ) {
        int targetSlotId = containerSlotIds.get(targetTemplateIndex);
        Slot targetSlot = handler.getSlot(targetSlotId);
        if (!targetSlot.isActive() || !targetSlot.mayPlace(template)) {
            return neededCount;
        }

        int remaining = neededCount;
        while (remaining > 0) {
            int sourceSlotId = findMatchingWrongContainerSlotId(
                    handler,
                    containerSlotIds,
                    targetTemplateIndex,
                    template
            );
            if (sourceSlotId == -1) {
                break;
            }

            int moved = moveItemsToTargetSlot(handler, sourceSlotId, targetSlotId, remaining, client);
            if (moved <= 0) {
                break;
            }

            remaining -= moved;
        }

        return remaining;
    }

    private int findMatchingWrongContainerSlotId(
            AbstractContainerMenu handler,
            List<Integer> containerSlotIds,
            int targetTemplateIndex,
            ItemStack template
    ) {
        Minecraft client = Minecraft.getInstance();
        if (client.player == null) {
            return -1;
        }

        for (int i = 0; i < containerSlotIds.size() && i < recordedTemplate.slotTemplates.size(); i++) {
            if (i == targetTemplateIndex) {
                continue;
            }

            ItemStack expected = recordedTemplate.slotTemplates.get(i);
            int slotId = containerSlotIds.get(i);
            Slot slot = handler.getSlot(slotId);
            if (QuickContainerLock.isLockedSlot(handler, slot) || !slot.hasItem() || !slot.mayPickup(client.player)
                    || !ItemStack.isSameItemSameComponents(slot.getItem(), template)) {
                continue;
            }

            if (expected.isEmpty() || !ItemStack.isSameItemSameComponents(slot.getItem(), expected)) {
                return slotId;
            }
        }

        return -1;
    }

    private boolean swapContainerSlots(
            AbstractContainerMenu handler,
            int sourceSlotId,
            int targetSlotId,
            Minecraft client
    ) {
        Slot sourceSlot = handler.getSlot(sourceSlotId);
        Slot targetSlot = handler.getSlot(targetSlotId);
        if (!sourceSlot.hasItem() || !sourceSlot.mayPickup(client.player) || !targetSlot.mayPlace(sourceSlot.getItem())
                || (targetSlot.hasItem() && !targetSlot.mayPickup(client.player))) {
            return false;
        }

        client.gameMode.handleContainerInput(
                handler.containerId,
                sourceSlotId,
                0,
                ContainerInput.PICKUP,
                client.player
        );

        if (handler.getCarried().isEmpty()) {
            return false;
        }

        client.gameMode.handleContainerInput(
                handler.containerId,
                targetSlotId,
                0,
                ContainerInput.PICKUP,
                client.player
        );

        if (!handler.getCarried().isEmpty()) {
            client.gameMode.handleContainerInput(
                    handler.containerId,
                    sourceSlotId,
                    0,
                    ContainerInput.PICKUP,
                    client.player
            );
        }

        return handler.getCarried().isEmpty();
    }

    private boolean swapPlayerStackIntoContainerSlot(
            AbstractContainerMenu handler,
            int sourceSlotId,
            int containerSlotId,
            Minecraft client
    ) {
        client.gameMode.handleContainerInput(
                handler.containerId,
                sourceSlotId,
                0,
                ContainerInput.PICKUP,
                client.player
        );

        if (handler.getCarried().isEmpty()) {
            return false;
        }

        client.gameMode.handleContainerInput(
                handler.containerId,
                containerSlotId,
                0,
                ContainerInput.PICKUP,
                client.player
        );

        returnCursorStack(handler, sourceSlotId, client);
        return handler.getCarried().isEmpty();
    }

    private int topUpMatchingContainerSlot(
            AbstractContainerMenu handler,
            int containerSlotId,
            ItemStack template,
            Minecraft client
    ) {
        ItemStack currentStack = handler.getSlot(containerSlotId).getItem();
        if (currentStack.isEmpty() || !ItemStack.isSameItemSameComponents(currentStack, template)) {
            return template.getCount();
        }

        int neededCount = Math.max(0, template.getCount() - currentStack.getCount());
        return neededCount == 0 ? 0 : fillContainerSlot(handler, containerSlotId, template, neededCount, client);
    }

    private boolean tryMoveSlotToPlayerStorage(AbstractContainerMenu handler, int containerSlotId, Minecraft client) {
        Slot slot = handler.getSlot(containerSlotId);
        if (!slot.hasItem() || !slot.mayPickup(client.player)) {
            return !slot.hasItem();
        }

        QuickSlotTransfer.quickMove(client, handler, containerSlotId, QuickSlotTransfer::isPlayerStorageSlot, true);

        if (handler.getSlot(containerSlotId).hasItem() && handler.getCarried().isEmpty() && allowQuickShulkerSources) {
            if (packSlotIntoQuickShulker(handler, containerSlotId, client)) {
                return true;
            }

            if (freePlayerStorageSlotIntoQuickShulker(handler, client)) {
                QuickSlotTransfer.quickMove(
                        client,
                        handler,
                        containerSlotId,
                        QuickSlotTransfer::isPlayerStorageSlot,
                        true
                );
            }
        }

        if (handler.getSlot(containerSlotId).hasItem() && handler.getCarried().isEmpty() && !isTemporaryStashSlot(
                containerSlotId
        ) && QuickCraftConfigs.isContainerFillOverflowDropEnabled()) {
            return dropContainerSlot(handler, containerSlotId, client);
        }

        return !handler.getSlot(containerSlotId).hasItem() && handler.getCarried().isEmpty();
    }

    private boolean trimMatchingContainerSlot(
            AbstractContainerMenu handler,
            int containerSlotId,
            ItemStack template,
            Minecraft client
    ) {
        Slot slot = handler.getSlot(containerSlotId);
        if (!slot.hasItem() || !slot.mayPickup(client.player) || !ItemStack.isSameItemSameComponents(
                slot.getItem(),
                template
        )) {
            return false;
        }

        int extraCount = slot.getItem().getCount() - template.getCount();
        if (extraCount <= 0) {
            return true;
        }
        ItemStack extraStack = template.copyWithCount(extraCount);
        boolean canReturnExtra = canStoreStackInPlayerStorage(handler, extraStack) || (allowQuickShulkerSources
                && canStoreStackInQuickShulkers(handler, extraStack));
        if (!canReturnExtra && allowQuickShulkerSources && freePlayerStorageSlotIntoQuickShulker(handler, client)) {
            canReturnExtra = canStoreStackInPlayerStorage(handler, extraStack) || canStoreStackInQuickShulkers(
                    handler,
                    extraStack
            );
        }
        boolean allowOverflowDrop = QuickCraftConfigs.isContainerFillOverflowDropEnabled();
        if (!canReturnExtra && !allowOverflowDrop) {
            return false;
        }

        if (QuickShulkerClickSafety.isBundlingConflict(template)) {
            int remaining = extraCount;
            for (int returnSlotId : getPlayerStorageSlotIds(handler)) {
                int moved = QuickShulkerClickSafety.moveExactAmountToSlot(
                        handler,
                        containerSlotId,
                        returnSlotId,
                        remaining,
                        client
                );
                remaining -= moved;
                if (remaining == 0 || !handler.getCarried().isEmpty()) {
                    break;
                }
            }
            return remaining == 0 && handler.getCarried().isEmpty() && handler.getSlot(containerSlotId).hasItem()
                    && handler.getSlot(containerSlotId).getItem().getCount() == template.getCount();
        }

        client.gameMode.handleContainerInput(
                handler.containerId,
                containerSlotId,
                0,
                ContainerInput.PICKUP,
                client.player
        );

        if (handler.getCarried().isEmpty()) {
            return false;
        }

        for (int i = 0; i < template.getCount(); i++) {
            client.gameMode.handleContainerInput(
                    handler.containerId,
                    containerSlotId,
                    1,
                    ContainerInput.PICKUP,
                    client.player
            );
        }

        if (!handler.getCarried().isEmpty()) {
            if (canReturnExtra) {
                returnCursorStack(handler, findReturnSlotId(handler, handler.getCarried()), client);
            }
            if (!handler.getCarried().isEmpty() && allowOverflowDrop) {
                dropCursorStack(handler, client);
            }
        }
        return handler.getCarried().isEmpty() && handler.getSlot(containerSlotId).hasItem() && handler.getSlot(
                containerSlotId
        ).getItem().getCount() == template.getCount();
    }

    private boolean dropContainerSlot(AbstractContainerMenu handler, int slotId, Minecraft client) {
        Slot slot = handler.getSlot(slotId);
        if (!slot.hasItem() || !slot.mayPickup(client.player) || !handler.getCarried().isEmpty()) {
            return false;
        }

        client.gameMode.handleContainerInput(handler.containerId, slotId, 1, ContainerInput.THROW, client.player);
        return !handler.getSlot(slotId).hasItem();
    }

    private void dropCursorStack(AbstractContainerMenu handler, Minecraft client) {
        if (handler.getCarried().isEmpty()) {
            return;
        }

        client.gameMode.handleContainerInput(handler.containerId, -999, 0, ContainerInput.PICKUP, client.player);
    }

    int moveItemsToTargetSlot(
            AbstractContainerMenu handler,
            int sourceSlotId,
            int targetSlotId,
            int neededCount,
            Minecraft client
    ) {
        Slot sourceSlot = handler.getSlot(sourceSlotId);
        if (!sourceSlot.hasItem()) {
            return 0;
        }

        if (QuickShulkerClickSafety.isBundlingConflict(sourceSlot.getItem()) && sourceSlot.getItem()
                .getCount() > neededCount) {
            return QuickShulkerClickSafety.moveExactAmountToSlot(
                    handler,
                    sourceSlotId,
                    targetSlotId,
                    neededCount,
                    client
            );
        }

        client.gameMode.handleContainerInput(
                handler.containerId,
                sourceSlotId,
                0,
                ContainerInput.PICKUP,
                client.player
        );

        ItemStack cursorStack = handler.getCarried();
        if (cursorStack.isEmpty()) {
            return 0;
        }

        Slot targetSlot = handler.getSlot(targetSlotId);
        int beforeCount = targetSlot.hasItem() ? targetSlot.getItem().getCount() : 0;

        boolean split = cursorStack.getCount() > neededCount;
        QuickSlotTransfer.placeCursorAmount(client, handler, targetSlot, neededCount);
        if (split) {
            returnCursorStack(handler, sourceSlotId, client);
        }

        int afterCount = targetSlot.hasItem() ? targetSlot.getItem().getCount() : 0;
        return Math.max(0, afterCount - beforeCount);
    }

    private void returnCursorStack(AbstractContainerMenu handler, int preferredSlotId, Minecraft client) {
        if (handler.getCarried().isEmpty()) {
            return;
        }

        int targetSlotId = preferredSlotId >= 0 && preferredSlotId < handler.slots.size() && canAcceptCursorStack(
                handler.getSlot(preferredSlotId),
                handler.getCarried()
        ) ? preferredSlotId : findReturnSlotId(handler, handler.getCarried());

        if (targetSlotId != -1) {
            client.gameMode.handleContainerInput(
                    handler.containerId,
                    targetSlotId,
                    0,
                    ContainerInput.PICKUP,
                    client.player
            );
            return;
        }

        if (allowQuickShulkerSources) {
            packCursorIntoQuickShulkerExcept(handler, -1, client);
        }
    }

    private int findMatchingPlayerSlotId(AbstractContainerMenu handler, ItemStack template) {
        for (int slotId : getPlayerStorageSlotIds(handler)) {
            Slot slot = handler.getSlot(slotId);
            if (!slot.hasItem()) {
                continue;
            }

            if (ItemStack.isSameItemSameComponents(slot.getItem(), template)) {
                return slotId;
            }
        }

        return -1;
    }

    ExtractResult moveMatchingItemsFromOpenShulker(
            ShulkerBoxMenu handler,
            List<MissingDemand> demands,
            Minecraft client
    ) {
        if (client.player == null || client.gameMode == null || !handler.getCarried().isEmpty()) {
            return new ExtractResult(0, demands);
        }

        int totalMoved = 0;
        List<MissingDemand> remainingDemands = demands;
        List<Integer> remainingSourceSlotIds = new ArrayList<>(getContainerSlotIds(handler));
        while (!remainingSourceSlotIds.isEmpty()) {
            if (remainingDemands.isEmpty() || !hasPlayerStorageCapacityForAnyDemand(handler, remainingDemands)) {
                break;
            }

            int slotId = findBestSourceContainerSlotId(handler, remainingSourceSlotIds, remainingDemands);
            if (slotId == -1) {
                break;
            }
            remainingSourceSlotIds.remove(Integer.valueOf(slotId));

            Slot slot = handler.getSlot(slotId);
            MissingDemand demand = slot.hasItem() ? findDemandForStack(remainingDemands, slot.getItem()) : null;
            if (!slot.hasItem() || QuickContainerLock.isLockedSlot(handler, slot) || !slot.mayPickup(client.player)
                    || demand == null) {
                continue;
            }

            ItemStack template = demand.template();
            if (!canStoreAnyStackInPlayerStorage(handler, slot.getItem())) {
                continue;
            }

            int before = countMatchingPlayerStorage(handler, template);
            List<Integer> playerSlotIds = new ArrayList<>(getPlayerStorageSlotIds(handler));
            playerSlotIds.sort(Comparator.comparing(playerSlotId -> !handler.getSlot(playerSlotId).hasItem()));
            for (int playerSlotId : playerSlotIds) {
                int remaining = demand.count() - (countMatchingPlayerStorage(handler, template) - before);
                if (remaining <= 0 || !slot.hasItem() || !handler.getCarried().isEmpty()) {
                    break;
                }

                Slot playerSlot = handler.getSlot(playerSlotId);
                if (!playerSlot.mayPlace(template) || playerSlot.hasItem() && !ItemStack.isSameItemSameComponents(
                        playerSlot.getItem(),
                        template
                )) {
                    continue;
                }
                int capacity = Math.min(template.getMaxStackSize(), playerSlot.getMaxStackSize(template)) - (playerSlot
                        .hasItem() ? playerSlot.getItem().getCount() : 0);
                if (capacity <= 0) {
                    continue;
                }

                // 限制为缺口和目标容量，拆分后的余量由现有转移逻辑放回原盒槽位。
                moveItemsToTargetSlot(handler, slotId, playerSlotId, Math.min(remaining, capacity), client);
            }

            int moved = Math.max(0, countMatchingPlayerStorage(handler, template) - before);
            if (moved <= 0) {
                break;
            }

            totalMoved += moved;
            remainingDemands = subtractMissingDemand(remainingDemands, template, moved);
            if (!handler.getCarried().isEmpty()) {
                break;
            }
        }

        return new ExtractResult(totalMoved, remainingDemands);
    }

    private int findReturnSlotId(AbstractContainerMenu handler, ItemStack cursorStack) {
        for (int slotId : getPlayerStorageSlotIds(handler)) {
            if (canAcceptCursorStack(handler.getSlot(slotId), cursorStack)) {
                return slotId;
            }
        }

        return -1;
    }

    private boolean canAcceptCursorStack(Slot slot, ItemStack cursorStack) {
        if (!slot.isActive() || !slot.mayPlace(cursorStack)) {
            return false;
        }

        if (!slot.hasItem()) {
            return true;
        }

        ItemStack existing = slot.getItem();
        return ItemStack.isSameItemSameComponents(existing, cursorStack) && existing.getCount() + cursorStack
                .getCount() <= existing.getMaxStackSize();
    }

    private boolean canStoreStackInPlayerStorage(AbstractContainerMenu handler, ItemStack stack) {
        int remaining = stack.getCount();
        for (int slotId : getPlayerStorageSlotIds(handler)) {
            Slot slot = handler.getSlot(slotId);
            if (!slot.isActive() || !slot.mayPlace(stack)) {
                continue;
            }

            if (!slot.hasItem()) {
                remaining -= Math.min(stack.getMaxStackSize(), slot.getMaxStackSize(stack));
            } else if (ItemStack.isSameItemSameComponents(slot.getItem(), stack)) {
                int maxCount = Math.min(slot.getItem().getMaxStackSize(), slot.getMaxStackSize(stack));
                remaining -= Math.max(0, maxCount - slot.getItem().getCount());
            }

            if (remaining <= 0) {
                return true;
            }
        }

        return false;
    }

    private boolean hasPlayerStorageCapacityForAnyDemand(AbstractContainerMenu handler, List<MissingDemand> demands) {
        for (MissingDemand demand : demands) {
            if (demand.count() > 0 && canStoreAnyStackInPlayerStorage(handler, demand.template())) {
                return true;
            }
        }

        return false;
    }

    private PrepareBatchResult preparePlayerStorageForBatchExtraction(
            AbstractContainerMenu handler,
            List<Integer> containerSlotIds,
            List<MissingDemand> demands,
            Minecraft client
    ) {
        if (continuousTask != null && continuousTask.batchFreeSlotsTarget == -1) {
            int limit = QuickCraftConfigs.getContainerFillFreeSlotsLimit();
            continuousTask.batchFreeSlotsTarget = limit == 0 ? 36 : limit;
        }

        int targetFreeSlots = continuousTask != null ? continuousTask.batchFreeSlotsTarget
                : Math.max(1, QuickCraftConfigs.getContainerFillFreeSlotsLimit());
        if (countEmptyPlayerStorageSlots(handler) >= targetFreeSlots) {
            return PrepareBatchResult.READY;
        }

        PrepareBatchResult freeResult = freePlayerStorageSlotsIntoQuickShulkers(
                handler,
                demands,
                targetFreeSlots,
                client
        );
        if (freeResult == PrepareBatchResult.WAIT) {
            return PrepareBatchResult.WAIT;
        }
        if (countEmptyPlayerStorageSlots(handler) > 0) {
            return PrepareBatchResult.READY;
        }

        if (continuousTask != null && continuousTask.temporaryStash == null && pendingStashRecovery == null
                && stashOnePlayerStackInEmptyContainerSlot(handler, containerSlotIds, client)) {
            return PrepareBatchResult.READY;
        }

        return countEmptyPlayerStorageSlots(handler) > 0 ? PrepareBatchResult.READY : PrepareBatchResult.BLOCKED;
    }

    private PrepareBatchResult freePlayerStorageSlotsIntoQuickShulkers(
            AbstractContainerMenu handler,
            List<MissingDemand> demands,
            int targetFreeSlots,
            Minecraft client
    ) {
        int emptySlots = countEmptyPlayerStorageSlots(handler);
        if (emptySlots >= targetFreeSlots) {
            return PrepareBatchResult.READY;
        }

        int candidateSlotId = findFreeablePlayerStorageSlotId(handler, demands);
        if (candidateSlotId == -1) {
            return emptySlots > 0 ? PrepareBatchResult.READY : PrepareBatchResult.BLOCKED;
        }

        return packSlotIntoQuickShulker(handler, candidateSlotId, client) ? PrepareBatchResult.WAIT
                : (countEmptyPlayerStorageSlots(handler) > 0 ? PrepareBatchResult.READY : PrepareBatchResult.BLOCKED);
    }

    private int countEmptyPlayerStorageSlots(AbstractContainerMenu handler) {
        int count = 0;
        for (int slotId : getPlayerStorageSlotIds(handler)) {
            Slot slot = handler.getSlot(slotId);
            if (slot.isActive() && !slot.hasItem()) {
                count++;
            }
        }
        return count;
    }

    private int findFreeablePlayerStorageSlotId(AbstractContainerMenu handler, List<MissingDemand> demands) {
        boolean keptFireworkRocketStack = false;
        int bestSlotId = -1;
        int bestDestinationCount = Integer.MAX_VALUE;
        int bestDestinationCapacity = -1;
        int bestStackCount = Integer.MAX_VALUE;

        for (int slotId : getPlayerStorageSlotIds(handler)) {
            Slot slot = handler.getSlot(slotId);
            if (!slot.hasItem()) {
                continue;
            }

            ItemStack stack = slot.getItem();
            if (stack.is(Items.FIREWORK_ROCKET) && !keptFireworkRocketStack) {
                keptFireworkRocketStack = true;
                continue;
            }
            if (!canUsePlayerStackToFreeQuickShulkerSpace(stack) || findDemandForStack(demands, stack) != null
                    || !canStoreStackInQuickShulkers(handler, stack)) {
                continue;
            }

            int destinationCount = getQuickShulkerDestinationCount(handler, stack, -1);
            int destinationCapacity = getLargestQuickShulkerCapacity(handler, stack, -1);
            if (destinationCount < bestDestinationCount || destinationCount == bestDestinationCount
                    && destinationCapacity > bestDestinationCapacity || destinationCount == bestDestinationCount
                            && destinationCapacity == bestDestinationCapacity && stack.getCount() < bestStackCount) {
                bestSlotId = slotId;
                bestDestinationCount = destinationCount;
                bestDestinationCapacity = destinationCapacity;
                bestStackCount = stack.getCount();
            }
        }

        return bestSlotId;
    }

    private boolean stashOnePlayerStackInEmptyContainerSlot(
            AbstractContainerMenu handler,
            List<Integer> containerSlotIds,
            Minecraft client
    ) {
        int playerSlotId = findTemporaryStashPlayerSlotId(handler, client);
        if (playerSlotId == -1) {
            return false;
        }

        Slot playerSlot = handler.getSlot(playerSlotId);
        ItemStack stashedStack = playerSlot.getItem().copy();
        int containerSlotId = findTemporaryStashContainerSlotId(handler, containerSlotIds, stashedStack);
        if (containerSlotId == -1) {
            return false;
        }

        client.gameMode.handleContainerInput(
                handler.containerId,
                playerSlotId,
                0,
                ContainerInput.PICKUP,
                client.player
        );
        if (handler.getCarried().isEmpty()) {
            return false;
        }

        client.gameMode.handleContainerInput(
                handler.containerId,
                containerSlotId,
                0,
                ContainerInput.PICKUP,
                client.player
        );

        if (!handler.getCarried().isEmpty()) {
            returnCursorStack(handler, playerSlotId, client);
            return false;
        }

        continuousTask.temporaryStash = new TemporaryContainerStash(
                getContainerTemplateIndex(containerSlotIds, containerSlotId),
                containerSlotId,
                stashedStack
        );
        return !playerSlot.hasItem();
    }

    private int findTemporaryStashContainerSlotId(
            AbstractContainerMenu handler,
            List<Integer> containerSlotIds,
            ItemStack stack
    ) {
        int fallback = -1;
        for (int i = 0; i < containerSlotIds.size() && i < recordedTemplate.slotTemplates.size(); i++) {
            int slotId = containerSlotIds.get(i);
            Slot slot = handler.getSlot(slotId);
            if (!slot.isActive() || QuickContainerLock.isLockedSlot(handler, slot) || slot.hasItem() || !slot.mayPlace(
                    stack
            )) {
                continue;
            }
            if (recordedTemplate.slotTemplates.get(i).isEmpty()) {
                return slotId;
            }
            if (fallback == -1) {
                fallback = slotId;
            }
        }
        return fallback;
    }

    private int findTemporaryStashPlayerSlotId(AbstractContainerMenu handler, Minecraft client) {
        int shulkerFallback = -1;
        for (int slotId : getPlayerStorageSlotIds(handler)) {
            Slot slot = handler.getSlot(slotId);
            if (!slot.hasItem() || !slot.mayPickup(client.player)) {
                continue;
            }

            ItemStack stack = slot.getItem();
            if (isShulkerBox(stack)) {
                if (shulkerFallback == -1) {
                    shulkerFallback = slotId;
                }
                continue;
            }
            if (canUsePlayerStackToFreeQuickShulkerSpace(stack)) {
                return slotId;
            }
        }

        return shulkerFallback;
    }

    private boolean isTemporaryStashSlot(int slotId) {
        return continuousTask != null && continuousTask.temporaryStash != null && continuousTask.temporaryStash
                .slotId() == slotId;
    }

    private int getContainerTemplateIndex(List<Integer> containerSlotIds, int containerSlotId) {
        for (int i = 0; i < containerSlotIds.size(); i++) {
            if (containerSlotIds.get(i) == containerSlotId) {
                return i;
            }
        }
        return -1;
    }

    private boolean restoreTemporaryContainerStash(
            AbstractContainerMenu handler,
            List<Integer> containerSlotIds,
            Minecraft client
    ) {
        if (continuousTask == null || continuousTask.temporaryStash == null) {
            return true;
        }

        boolean restored = restoreTemporaryContainerStash(
                handler,
                containerSlotIds,
                client,
                continuousTask.temporaryStash
        );
        if (restored) {
            continuousTask.temporaryStash = null;
        }
        return restored;
    }

    private boolean restoreTemporaryContainerStash(
            AbstractContainerMenu handler,
            List<Integer> containerSlotIds,
            Minecraft client,
            TemporaryContainerStash stash
    ) {
        if (stash.templateIndex() < 0 || stash.templateIndex() >= containerSlotIds.size()) {
            return false;
        }

        int containerSlotId = containerSlotIds.get(stash.templateIndex());
        Slot slot = handler.getSlot(containerSlotId);
        if (!slot.hasItem()) {
            return true;
        }
        if (!ItemStack.isSameItemSameComponents(slot.getItem(), stash.stack()) || slot.getItem().getCount() != stash
                .stack().getCount()) {
            return false;
        }

        client.gameMode.handleContainerInput(
                handler.containerId,
                containerSlotId,
                0,
                ContainerInput.PICKUP,
                client.player
        );
        if (handler.getCarried().isEmpty()) {
            return true;
        }

        returnCursorStack(handler, -1, client);
        if (!handler.getCarried().isEmpty()) {
            client.gameMode.handleContainerInput(
                    handler.containerId,
                    containerSlotId,
                    0,
                    ContainerInput.PICKUP,
                    client.player
            );
            return false;
        }

        return true;
    }

    private boolean canStoreStackInQuickShulkers(AbstractContainerMenu handler, ItemStack stack) {
        return canStoreStackInQuickShulkersExcept(handler, stack, -1);
    }

    private boolean canStoreStackInQuickShulkersExcept(
            AbstractContainerMenu handler,
            ItemStack stack,
            int excludedSlotId
    ) {
        if (stack.isEmpty() || isShulkerBox(stack)) {
            return false;
        }

        int remaining = stack.getCount();
        for (int slotId : getPlayerStorageSlotIds(handler)) {
            if (slotId == excludedSlotId) {
                continue;
            }

            Slot slot = handler.getSlot(slotId);
            if (!slot.hasItem() || slot.getItem().getCount() != 1 || !isShulkerBox(slot.getItem())) {
                continue;
            }

            remaining -= getShulkerCapacityFor(slot.getItem(), stack);
            if (remaining <= 0) {
                return true;
            }
        }

        return false;
    }

    private boolean freePlayerStorageSlotIntoQuickShulker(AbstractContainerMenu handler, Minecraft client) {
        if (!handler.getCarried().isEmpty()) {
            return false;
        }

        boolean keptFireworkRocketStack = false;
        for (int sourceSlotId : getPlayerStorageSlotIds(handler)) {
            Slot sourceSlot = handler.getSlot(sourceSlotId);
            if (!sourceSlot.hasItem()) {
                continue;
            }

            ItemStack sourceStack = sourceSlot.getItem();
            if (sourceStack.is(Items.FIREWORK_ROCKET) && !keptFireworkRocketStack) {
                keptFireworkRocketStack = true;
                continue;
            }
            if (!canUsePlayerStackToFreeQuickShulkerSpace(sourceStack)) {
                continue;
            }

            if (packSlotIntoQuickShulker(handler, sourceSlotId, client)) {
                return true;
            }
        }

        return false;
    }

    boolean canUsePlayerStackToFreeQuickShulkerSpace(ItemStack stack) {
        // 腾格子保护常用物，其它物品允许临时塞进潜影盒。
        if (stack.isEmpty() || isShulkerBox(stack) || isConfiguredProtectedFillItem(stack)) {
            return false;
        }

        return !isProtectedEnchantedDiamondOrNetheriteGear(stack);
    }

    private boolean isConfiguredProtectedFillItem(ItemStack stack) {
        Identifier itemId = BuiltInRegistries.ITEM.getKey(stack.getItem());
        String fullId = itemId.toString();
        String pathId = itemId.getPath();
        String displayName = stack.getHoverName().getString();

        for (String entry : QuickCraftConfigs.getContainerFillProtectedItems()) {
            String value = normalizeProtectedItemEntry(entry);
            if (value.isEmpty()) {
                continue;
            }

            if (value.equalsIgnoreCase(displayName) || value.equalsIgnoreCase(fullId) || value.equalsIgnoreCase(
                    pathId
            )) {
                return true;
            }
        }

        return false;
    }

    private String normalizeProtectedItemEntry(String entry) {
        return entry == null ? "" : entry.trim().toLowerCase(Locale.ROOT);
    }

    private boolean isProtectedEnchantedDiamondOrNetheriteGear(ItemStack stack) {
        if (!stack.isEnchanted()) {
            return false;
        }

        return isDiamondOrNetheriteItem(stack.getItem());
    }

    private boolean isDiamondOrNetheriteItem(Item item) {
        return item == Items.DIAMOND_SHOVEL || item == Items.DIAMOND_PICKAXE || item == Items.DIAMOND_AXE
                || item == Items.DIAMOND_HOE || item == Items.DIAMOND_SWORD || item == Items.DIAMOND_HELMET
                || item == Items.DIAMOND_CHESTPLATE || item == Items.DIAMOND_LEGGINGS || item == Items.DIAMOND_BOOTS
                || item == Items.NETHERITE_SHOVEL || item == Items.NETHERITE_PICKAXE || item == Items.NETHERITE_AXE
                || item == Items.NETHERITE_HOE || item == Items.NETHERITE_SWORD || item == Items.NETHERITE_HELMET
                || item == Items.NETHERITE_CHESTPLATE || item == Items.NETHERITE_LEGGINGS
                || item == Items.NETHERITE_BOOTS;
    }

    private boolean packSlotIntoQuickShulker(AbstractContainerMenu handler, int sourceSlotId, Minecraft client) {
        return packSlotIntoQuickShulkerExcept(handler, sourceSlotId, -1, client);
    }

    boolean packSlotIntoQuickShulkerExcept(
            AbstractContainerMenu handler,
            int sourceSlotId,
            int excludedShulkerSlotId,
            Minecraft client
    ) {
        Slot sourceSlot = handler.getSlot(sourceSlotId);
        if (!sourceSlot.hasItem() || !sourceSlot.mayPickup(client.player) || isShulkerBox(sourceSlot.getItem())
                || !canStoreStackInQuickShulkersExcept(handler, sourceSlot.getItem(), excludedShulkerSlotId)) {
            return false;
        }

        client.gameMode.handleContainerInput(
                handler.containerId,
                sourceSlotId,
                0,
                ContainerInput.PICKUP,
                client.player
        );

        int moved = packCursorIntoQuickShulkerExcept(handler, excludedShulkerSlotId, client);
        returnCursorStack(handler, sourceSlotId, client);
        return moved > 0 && !sourceSlot.hasItem() && handler.getCarried().isEmpty();
    }

    private int packCursorIntoQuickShulkerExcept(AbstractContainerMenu handler, int excludedSlotId, Minecraft client) {
        if (handler.getCarried().isEmpty() || isShulkerBox(handler.getCarried())) {
            return 0;
        }

        int moved = 0;
        while (!handler.getCarried().isEmpty()) {
            int shulkerSlotId = findQuickShulkerDestinationSlotId(handler, handler.getCarried(), excludedSlotId);
            if (shulkerSlotId == -1) {
                break;
            }

            int before = handler.getCarried().getCount();
            client.gameMode.handleContainerInput(
                    handler.containerId,
                    shulkerSlotId,
                    1,
                    ContainerInput.PICKUP,
                    client.player
            );
            int after = handler.getCarried().isEmpty() ? 0 : handler.getCarried().getCount();
            if (isShulkerBox(handler.getCarried()) && !isShulkerBox(handler.getSlot(shulkerSlotId).getItem())) {
                // 未启用快盒装盒时，撤销原版交换，交由调用方归还光标物品。
                client.gameMode.handleContainerInput(
                        handler.containerId,
                        shulkerSlotId,
                        0,
                        ContainerInput.PICKUP,
                        client.player
                );
                break;
            }
            if (after >= before) {
                break;
            }
            moved += before - after;
        }

        return moved;
    }

    private int findQuickShulkerDestinationSlotId(
            AbstractContainerMenu handler,
            ItemStack insertStack,
            int excludedSlotId
    ) {
        if (insertStack.isEmpty() || isShulkerBox(insertStack)) {
            return -1;
        }

        int bestSlotId = -1;
        int bestCapacity = 0;
        for (int slotId : getPlayerStorageSlotIds(handler)) {
            if (slotId == excludedSlotId) {
                continue;
            }

            Slot slot = handler.getSlot(slotId);
            if (!slot.hasItem() || slot.getItem().getCount() != 1 || !isShulkerBox(slot.getItem())) {
                continue;
            }

            int capacity = getShulkerCapacityFor(slot.getItem(), insertStack);
            if (capacity > bestCapacity) {
                bestSlotId = slotId;
                bestCapacity = capacity;
            }
        }

        return bestSlotId;
    }

    private int getLargestQuickShulkerCapacity(
            AbstractContainerMenu handler,
            ItemStack insertStack,
            int excludedSlotId
    ) {
        int largestCapacity = 0;
        for (int slotId : getPlayerStorageSlotIds(handler)) {
            if (slotId == excludedSlotId) {
                continue;
            }

            Slot slot = handler.getSlot(slotId);
            if (!slot.hasItem() || slot.getItem().getCount() != 1 || !isShulkerBox(slot.getItem())) {
                continue;
            }

            largestCapacity = Math.max(largestCapacity, getShulkerCapacityFor(slot.getItem(), insertStack));
        }
        return largestCapacity;
    }

    private int getQuickShulkerDestinationCount(
            AbstractContainerMenu handler,
            ItemStack insertStack,
            int excludedSlotId
    ) {
        List<Integer> capacities = new ArrayList<>();
        for (int slotId : getPlayerStorageSlotIds(handler)) {
            if (slotId == excludedSlotId) {
                continue;
            }

            Slot slot = handler.getSlot(slotId);
            if (!slot.hasItem() || slot.getItem().getCount() != 1 || !isShulkerBox(slot.getItem())) {
                continue;
            }

            int capacity = getShulkerCapacityFor(slot.getItem(), insertStack);
            if (capacity > 0) {
                capacities.add(capacity);
            }
        }

        capacities.sort(Comparator.reverseOrder());
        int remaining = insertStack.getCount();
        for (int i = 0; i < capacities.size(); i++) {
            remaining -= capacities.get(i);
            if (remaining <= 0) {
                return i + 1;
            }
        }
        return Integer.MAX_VALUE;
    }

    private boolean shouldUseQuickShulker() {
        return QuickCraftConfigs.isLitematicaContainerAutofillWithQuickShulkerEnabled() && QuickShulkerConnection
                .canBundle();
    }

    private boolean canUseQuickShulkerOpenPacket() {
        return QuickShulkerConnection.canOpen();
    }

    private boolean sendOpenQuickShulkerPacket(int slotId) {
        return QuickShulkerConnection.sendOpen(slotId);
    }

    private static SupportedContainerType getSupportedContainerType(Minecraft client, BlockHitResult blockHitResult) {
        if (client.level == null) {
            return null;
        }

        var blockState = client.level.getBlockState(blockHitResult.getBlockPos());
        Block block = blockState.getBlock();
        if (block instanceof HopperBlock) {
            return SupportedContainerType.HOPPER;
        }
        if (block instanceof ChestBlock) {
            ChestType chestType = blockState.getValue(ChestBlock.TYPE);
            return chestType == ChestType.SINGLE ? SupportedContainerType.SMALL_CHEST
                    : SupportedContainerType.LARGE_CHEST;
        }
        if (block instanceof BarrelBlock) {
            return SupportedContainerType.BARREL;
        }
        if (block instanceof ShulkerBoxBlock) {
            return SupportedContainerType.SHULKER_BOX;
        }
        if (block instanceof DropperBlock) {
            return SupportedContainerType.DROPPER;
        }
        if (block instanceof DispenserBlock) {
            return SupportedContainerType.DISPENSER;
        }
        if (block instanceof CrafterBlock) {
            return SupportedContainerType.CRAFTER;
        }
        if (block instanceof FurnaceBlock) {
            return SupportedContainerType.FURNACE;
        }
        if (block instanceof BlastFurnaceBlock) {
            return SupportedContainerType.BLAST_FURNACE;
        }
        if (block instanceof SmokerBlock) {
            return SupportedContainerType.SMOKER;
        }
        if (block instanceof BrewingStandBlock) {
            return SupportedContainerType.BREWING_STAND;
        }

        return null;
    }

    public static PublicContainerType getPublicContainerType(Minecraft client, BlockHitResult blockHitResult) {
        SupportedContainerType type = getSupportedContainerType(client, blockHitResult);
        return type != null ? type.publicType : null;
    }

    public static PublicContainerType getPublicContainerType(Block block, ChestType chestType) {
        if (block instanceof HopperBlock) {
            return PublicContainerType.HOPPER;
        }
        if (block instanceof ChestBlock) {
            return chestType == ChestType.SINGLE ? PublicContainerType.SMALL_CHEST : PublicContainerType.LARGE_CHEST;
        }
        if (block instanceof BarrelBlock) {
            return PublicContainerType.BARREL;
        }
        if (block instanceof ShulkerBoxBlock) {
            return PublicContainerType.SHULKER_BOX;
        }
        if (block instanceof DropperBlock) {
            return PublicContainerType.DROPPER;
        }
        if (block instanceof DispenserBlock) {
            return PublicContainerType.DISPENSER;
        }
        if (block instanceof CrafterBlock) {
            return PublicContainerType.CRAFTER;
        }
        if (block instanceof FurnaceBlock) {
            return PublicContainerType.FURNACE;
        }
        if (block instanceof BlastFurnaceBlock) {
            return PublicContainerType.BLAST_FURNACE;
        }
        if (block instanceof SmokerBlock) {
            return PublicContainerType.SMOKER;
        }
        if (block instanceof BrewingStandBlock) {
            return PublicContainerType.BREWING_STAND;
        }
        return null;
    }

    private static SupportedContainerType getSupportedContainerType(Minecraft client, EntityHitResult entityHitResult) {
        return entityHitResult.getEntity() instanceof MinecartHopper ? SupportedContainerType.HOPPER : null;
    }

    private static SupportedContainerType getSupportedContainerType(Minecraft client, HitResult hitResult) {
        if (hitResult instanceof BlockHitResult blockHitResult) {
            return getSupportedContainerType(client, blockHitResult);
        }
        if (hitResult instanceof EntityHitResult entityHitResult) {
            return getSupportedContainerType(client, entityHitResult);
        }
        return null;
    }

    private static boolean isSupportedHandlerForType(AbstractContainerMenu handler, SupportedContainerType type) {
        return switch (type) {
            case HOPPER -> handler instanceof HopperMenu;
            case SMALL_CHEST, BARREL -> handler instanceof ChestMenu genericHandler && genericHandler
                    .getRowCount() == 3;
            case LARGE_CHEST, LARGE_BARREL -> handler instanceof ChestMenu genericHandler && genericHandler
                    .getRowCount() == 6;
            case SHULKER_BOX -> handler instanceof ShulkerBoxMenu;
            case DISPENSER, DROPPER -> handler instanceof DispenserMenu;
            case CRAFTER -> handler instanceof CrafterMenu;
            case FURNACE -> handler instanceof FurnaceMenu;
            case BLAST_FURNACE -> handler instanceof BlastFurnaceMenu;
            case SMOKER -> handler instanceof SmokerMenu;
            case BREWING_STAND -> handler instanceof BrewingStandMenu;
        };
    }

    private static boolean isPotentialLargeBarrel(Minecraft client, HitResult hitResult) {
        return getLargeBarrelPair(client, hitResult) != null;
    }

    private static QuickLargeBarrel getLargeBarrelPair(Minecraft client, HitResult hitResult) {
        return hitResult instanceof BlockHitResult blockHit ? QuickLargeBarrel.findPair(
                client.level,
                blockHit.getBlockPos()
        ) : null;
    }

    private static boolean includesBarrelHalf(QuickLargeBarrel pair, BlockPos pos) {
        return pair != null && (pair.first().equals(pos) || pair.second().equals(pos));
    }

    private static boolean isBarrelType(SupportedContainerType type) {
        return type == SupportedContainerType.BARREL || type == SupportedContainerType.LARGE_BARREL;
    }

    private static boolean matchesTargetType(
            Minecraft client,
            HitResult target,
            SupportedContainerType blockType,
            SupportedContainerType templateType
    ) {
        return blockType == templateType || (blockType == SupportedContainerType.BARREL
                && templateType == SupportedContainerType.LARGE_BARREL && isPotentialLargeBarrel(client, target));
    }

    private static boolean isSupportedHandlerForTarget(
            Minecraft client,
            AbstractContainerMenu handler,
            TargetInteraction target
    ) {
        return isSupportedHandlerForType(handler, target.type()) && (target
                .type() != SupportedContainerType.LARGE_BARREL || sameLargeBarrel(client, target));
    }

    private static boolean sameLargeBarrel(Minecraft client, TargetInteraction target) {
        return target.barrelPair() != null && target.barrelPair().equals(
                getLargeBarrelPair(client, target.hitResult())
        );
    }

    private boolean bindContinuousTargetMenu(Minecraft client, AbstractContainerMenu handler) {
        ContinuousFillTask task = continuousTask;
        if (task.alternateBarrelTemplate != null && QuickLargeBarrel.hasSixRows(handler) && sameLargeBarrel(
                client,
                task.target
        )) {
            task.target = new TargetInteraction(
                    task.target.hitResult(),
                    SupportedContainerType.LARGE_BARREL,
                    task.target.barrelPair()
            );
            task.template = task.alternateBarrelTemplate;
        }
        if (!isSupportedHandlerForTarget(client, handler, task.target)) {
            return false;
        }
        if (task.target.type() == SupportedContainerType.LARGE_BARREL) {
            if (task.fillStatus == null) {
                task.fillStatus = QuickContainerFillStatus.begin(client, task.target.hitResult());
            }
            QuickContainerFillStatus.confirmLargeBarrel(client, task.fillStatus, handler);
        }
        task.alternateBarrelTemplate = null;
        return true;
    }

    private static boolean isUnmatchedBarrelMenu(ContinuousFillTask task, AbstractContainerMenu handler) {
        if (!(handler instanceof ChestMenu chest)) {
            return false;
        }
        // 配对候选只有收到菜单后才知道容量，缺少对应模板时保留原版打开的界面。
        return switch (task.target.type()) {
            case LARGE_BARREL -> chest.getRowCount() == 3;
            case BARREL -> chest.getRowCount() == 6 && task.alternateBarrelTemplate == null;
            default -> false;
        };
    }

    private boolean isCrafterInputSlotDisabled(AbstractContainerMenu handler, int slotId) {
        return handler instanceof CrafterMenu crafterHandler && crafterHandler.isSlotDisabled(slotId);
    }

    private static void clearRecordedTemplate(Minecraft client) {
        recordedTemplate = null;
        sendStatusMessage(client, Component.translatable("quickcraft.message.container_copy.cache_cleared"));
    }

    private void closeCurrentScreen(Minecraft client) {
        clearLitematicaHandledScreenBinding();
        if (client.player != null) {
            client.player.closeContainer();
        }
    }

    private static void sendStatusMessage(Minecraft client, Component message) {
        if (client != null && client.player != null) {
            client.player.sendOverlayMessage(message);
        }
    }

    private enum PendingAction {
        NONE, RECORD, APPLY
    }

    private enum ContinuousStage {
        OPEN_TARGET, WAIT_TARGET_SCREEN, FILL_TARGET, WAIT_SOURCE_SCREEN, EXTRACT_SOURCE, REOPEN_DELAY
    }

    private enum StashTargetRelation {
        SAME_CONTAINER, UNRELATED, UNCERTAIN
    }

    private static final class ContinuousFillTask {
        private AbstractContainerMenu warehouseMenu;
        private TargetInteraction target;
        private ContinuousTemplate template;
        private ContinuousTemplate alternateBarrelTemplate;
        private final ResourceKey<Level> worldKey;
        private QuickContainerFillStatus.Handle fillStatus;
        private WeakReference<Level> worldRef;
        private ContinuousStage stage = ContinuousStage.OPEN_TARGET;
        private int ticks;
        private int previousSyncId = -1;
        private int batchFreeSlotsTarget = -1;
        private int currentSourcePlayerIndex = -1;
        private boolean openNextSourceBeforeExtract;
        private List<MissingDemand> missingDemands = List.of();
        private TemporaryContainerStash temporaryStash;

        private ContinuousFillTask(
                TargetInteraction target,
                ContinuousTemplate template,
                ResourceKey<Level> worldKey,
                QuickContainerFillStatus.Handle fillStatus
        ) {
            this.target = target;
            this.template = template;
            this.worldKey = worldKey;
            this.fillStatus = fillStatus;
        }
    }

    private record TargetInteraction(HitResult hitResult, SupportedContainerType type, QuickLargeBarrel barrelPair) {
        private TargetInteraction(HitResult hitResult, SupportedContainerType type) {
            this(hitResult, type, null);
        }

        private TargetInteraction {
            if (hitResult instanceof BlockHitResult blockHitResult) {
                hitResult = blockHitResult.withPosition(blockHitResult.getBlockPos().immutable());
            }
        }
    }

    private record ContinuousTemplate(
            RecordedContainerTemplate recordedTemplate,
            boolean useQuickShulker,
            SuccessMessage successMessage,
            QuickSlotLockAction slotLockAction
    ) {
    }

    private record TemporaryContainerStash(int templateIndex, int slotId, ItemStack stack) {
    }

    private record PendingStashRecovery(
            TargetInteraction target,
            WeakReference<Level> worldRef,
            TemporaryContainerStash stash,
            QuickSlotLockAction slotLockAction
    ) {
    }

    record ExtractResult(int moved, List<MissingDemand> remainingDemands) {
    }

    private record FillResult(
            List<Component> missingMessages,
            List<Component> blockedMessages,
            List<MissingDemand> missingDemands
    ) {
        private static FillResult empty() {
            return new FillResult(List.of(), List.of(), List.of());
        }

        private static FillResult blocked(Component message) {
            return new FillResult(List.of(), List.of(message), List.of());
        }

        private boolean isComplete() {
            return missingMessages.isEmpty() && blockedMessages.isEmpty();
        }

        private int issueCount() {
            return missingMessages.size() + blockedMessages.size();
        }

        private Component message(SuccessMessage successMessage) {
            if (isComplete()) {
                return successMessage.text();
            }
            if (!missingMessages.isEmpty() && blockedMessages.isEmpty()) {
                return Component.translatable(
                        "quickcraft.message.container_copy.material_shortage_prefix",
                        joinTexts(missingMessages)
                );
            }
            if (missingMessages.isEmpty()) {
                return Component.translatable(
                        "quickcraft.message.container_copy.inventory_shortage_prefix",
                        joinTexts(blockedMessages)
                );
            }
            return Component.translatable(
                    "quickcraft.message.container_copy.both_shortages",
                    joinTexts(missingMessages),
                    joinTexts(blockedMessages)
            );
        }
    }

    private enum PrepareBatchResult {
        READY, WAIT, BLOCKED
    }

    /**
     * 类型按“实际容器种类”区分，避免不同槽位数的容器误套模板。
     */
    private enum SupportedContainerType {
        HOPPER(PublicContainerType.HOPPER, "quickcraft.container_type.hopper"), SMALL_CHEST(
                PublicContainerType.SMALL_CHEST, "quickcraft.container_type.small_chest"), LARGE_CHEST(
                        PublicContainerType.LARGE_CHEST, "quickcraft.container_type.large_chest"), BARREL(
                                PublicContainerType.BARREL, "quickcraft.container_type.barrel"), LARGE_BARREL(
                                        PublicContainerType.LARGE_BARREL, "quickcraft.container_type.large_barrel"),
        SHULKER_BOX(PublicContainerType.SHULKER_BOX, "quickcraft.container_type.shulker_box"), DISPENSER(
                PublicContainerType.DISPENSER, "quickcraft.container_type.dispenser"), DROPPER(
                        PublicContainerType.DROPPER, "quickcraft.container_type.dropper"), CRAFTER(
                                PublicContainerType.CRAFTER, "quickcraft.container_type.crafter"), FURNACE(
                                        PublicContainerType.FURNACE, "quickcraft.container_type.furnace"),
        BLAST_FURNACE(PublicContainerType.BLAST_FURNACE, "quickcraft.container_type.blast_furnace"), SMOKER(
                PublicContainerType.SMOKER, "quickcraft.container_type.smoker"), BREWING_STAND(
                        PublicContainerType.BREWING_STAND, "quickcraft.container_type.brewing_stand");

        private final PublicContainerType publicType;
        private final String displayNameKey;

        SupportedContainerType(PublicContainerType publicType, String displayNameKey) {
            this.publicType = publicType;
            this.displayNameKey = displayNameKey;
        }

        private Component displayName() {
            return Component.translatable(displayNameKey);
        }

        private static SupportedContainerType fromPublicType(PublicContainerType publicType) {
            for (SupportedContainerType type : values()) {
                if (type.publicType == publicType) {
                    return type;
                }
            }

            return null;
        }
    }

    private static final class RecordedContainerTemplate {
        private final SupportedContainerType type;
        private final List<ItemStack> slotTemplates;
        private final List<Boolean> disabledStates;

        private RecordedContainerTemplate(
                SupportedContainerType type,
                List<ItemStack> slotTemplates,
                List<Boolean> disabledStates
        ) {
            this.type = type;
            this.slotTemplates = slotTemplates;
            this.disabledStates = disabledStates;
        }
    }

    private record SuccessMessage(String translationKey, Object[] args) {
        private static SuccessMessage of(String translationKey, Object... args) {
            return new SuccessMessage(translationKey, args);
        }

        private Component text() {
            return Component.translatable(translationKey, args);
        }
    }

    private static List<ItemStack> copyTemplates(List<ItemStack> templates) {
        List<ItemStack> copies = new ArrayList<>(templates.size());
        for (ItemStack template : templates) {
            copies.add(template.isEmpty() ? ItemStack.EMPTY : template.copy());
        }
        return copies;
    }

    private static RecordedContainerTemplate copyRecordedTemplate(RecordedContainerTemplate template) {
        return new RecordedContainerTemplate(
                template.type,
                copyTemplates(template.slotTemplates),
                List.copyOf(template.disabledStates)
        );
    }

    public enum PublicContainerType {
        HOPPER, SMALL_CHEST, LARGE_CHEST, BARREL, LARGE_BARREL, SHULKER_BOX, DISPENSER, DROPPER, CRAFTER, FURNACE,
        BLAST_FURNACE, SMOKER, BREWING_STAND
    }

    public record TemplateSnapshot(
            PublicContainerType type,
            List<ItemStack> slotTemplates,
            List<Boolean> disabledStates,
            String replacementContextKey,
            String containerGroupKey
    ) {
        public TemplateSnapshot(PublicContainerType type, List<ItemStack> slotTemplates, List<Boolean> disabledStates) {
            this(type, slotTemplates, disabledStates, "", "");
        }
    }
}
