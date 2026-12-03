package com.yiyihehe.quickcraft.crafting;

import com.yiyihehe.quickcraft.QuickContainerLock;
import com.yiyihehe.quickcraft.QuickClientScreenAccess;
import com.yiyihehe.quickcraft.config.QuickCraftConfigs;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/**
 * 工作台持续合成的直接潜影盒补料器。
 * 通过 Quick Shulker 的“光标持盒右键合成格”路径直接铺满配方，不打开潜影盒界面。
 */
public final class QuickCraftWorkbenchShulker {
    private static final int GRID_START = 1;
    private static final int GRID_END = 9;
    private static final int MAX_UNBUNDLE_CLICKS_PER_SOURCE = GRID_END - GRID_START + 1;
    static final int MAX_SOURCE_SHULKERS = Inventory.INVENTORY_SIZE;
    private static final int MULTI_SOURCE_BATCHES_PER_ACK = 3;
    private static final Identifier QUICK_SHULKER_OPEN_PACKET = Identifier.fromNamespaceAndPath(
            "quickshulker",
            "open_shulker_packet"
    );

    private static Task task;
    private static TaskResult pendingResult = TaskResult.NONE;
    private static Component pendingMessage;
    private static int sessionSourceBatches;
    private static QuickCraftConfigs.WorkbenchShulkerPipelineMode sessionMode =
            QuickCraftConfigs.WorkbenchShulkerPipelineMode.RESPONSE_STABLE;

    private QuickCraftWorkbenchShulker() {}

    public static boolean isAvailable() {
        if (!QuickCraftConfigs.isWorkbenchQuickCraftWithQuickShulkerEnabled() || !FabricLoader.getInstance()
                .isModLoaded("quickshulker")) {
            return false;
        }
        try {
            // 该包只用于确认服务端装有 Quick Shulker；实际取料走右键空合成格的原版点击链。
            return ClientPlayNetworking.canSend(QUICK_SHULKER_OPEN_PACKET);
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    public static boolean isConfigured() {
        return QuickCraftConfigs.isWorkbenchQuickCraftWithQuickShulkerEnabled();
    }

    static void beginSession(QuickCraftConfigs.WorkbenchShulkerPipelineMode mode) {
        QuickCraftWorkbenchShulkerContents.clear();
        sessionSourceBatches = 0;
        sessionMode = mode;
    }

    static void clearSession() {
        QuickCraftWorkbenchShulkerContents.clear();
        sessionSourceBatches = 0;
        sessionMode = QuickCraftConfigs.WorkbenchShulkerPipelineMode.RESPONSE_STABLE;
    }

    static int sessionSourceBatches() {
        return sessionSourceBatches;
    }

    public static boolean isShulkerCraftBusy() {
        return task != null;
    }

    public static boolean shouldBlockWorkbenchInput() {
        return task != null;
    }

    public static boolean handleEscape(Minecraft client) {
        if (!shouldBlockWorkbenchInput()) {
            return false;
        }
        task.stopRequested = true;
        task.exitAfterStop = true;
        return true;
    }

    public static void requestShulkerCraftStopAfterCurrentAction() {
        if (task != null) {
            task.stopRequested = true;
        }
    }

    public static void resetShulkerCraft() {
        task = null;
        pendingResult = TaskResult.NONE;
        pendingMessage = null;
    }

    public static TaskResult consumeShulkerCraftResult() {
        TaskResult result = pendingResult;
        pendingResult = TaskResult.NONE;
        return result;
    }

    public static Component consumeShulkerCraftMessage() {
        Component message = pendingMessage;
        pendingMessage = null;
        return message;
    }

    public static boolean recoverShulkerCraftCursor(CraftingMenu handler) {
        return handler != null && isSingleShulker(handler.getCarried()) && recoverUnexpectedShulker(handler, -1);
    }

    public static RefillStart beginShulkerCraftRefill(CraftingMenu handler, List<ItemStack> pattern) {
        if (task != null || handler == null || pattern == null || pattern.isEmpty() || !isAvailable()) {
            return RefillStart.NOT_STARTED;
        }
        if (!handler.getCarried().isEmpty()) {
            if (isSingleShulker(handler.getCarried()) && recoverUnexpectedShulker(handler, -1)) {
                return RefillStart.RECOVERED_DESYNC;
            }

            return RefillStart.NOT_STARTED;
        }
        List<ItemStack> normalizedPattern = normalizePattern(pattern);
        if (!isGridCompatible(handler, normalizedPattern)) {
            int unexpectedShulkerSlot = findUnexpectedGridShulker(handler, normalizedPattern);

            if (unexpectedShulkerSlot != -1 && recoverUnexpectedShulker(handler, unexpectedShulkerSlot)) {
                return RefillStart.RECOVERED_DESYNC;
            }
            return RefillStart.GRID_MISMATCH;
        }
        task = new Task(normalizedPattern, handler.containerId);
        task.nextSource = findSource(handler, normalizedPattern, Set.of());
        if (task.nextSource == null) {
            task = null;
            return RefillStart.NO_MATERIALS;
        }
        return RefillStart.STARTED;
    }

    public static void tickShulkerCraft(Minecraft client) {
        if (task == null) {
            return;
        }
        if (client == null || client.player == null || client.gameMode == null || client.level == null
                || !(client.player.containerMenu instanceof CraftingMenu handler)
                || handler.containerId != task.workbenchSyncId) {
            finish(TaskResult.STOPPED, Component.translatable("quickcraft.message.crafting.shulker_screen_invalid"));
            return;
        }
        if (task.stopRequested) {
            finishAfterReturningHeldBox(client, handler);
            return;
        }

        int maxSourceBatches = sourceBatchesPerAck(sessionMode);
        for (int batch = 0; batch < maxSourceBatches && task != null; batch++) {
            extractDirectly(client, handler);
            if (task == null) {
                break;
            }
        }
    }

    private static void extractDirectly(Minecraft client, CraftingMenu handler) {
        sessionSourceBatches++;
        SourceShulker source = task.nextSource;
        task.nextSource = null;
        if (source == null) {
            source = findSource(handler, task.pattern, task.exhaustedSourcePlayerIndices);
        }
        if (source == null) {
            finish(
                    task.movedItems > 0 ? TaskResult.REFILLED : TaskResult.STOPPED,
                    task.movedItems > 0 ? null : Component.translatable("quickcraft.message.crafting.no_ingredients")
            );
            return;
        }

        Slot sourceSlot = findPlayerSlot(handler, source.playerIndex());
        if (sourceSlot == null || !sourceSlot.hasItem()) {
            task.exhaustedSourcePlayerIndices.add(source.playerIndex());
            return;
        }

        client.gameMode.handleContainerInput(
                handler.containerId,
                sourceSlot.index,
                0,
                ContainerInput.PICKUP,
                client.player
        );
        task.currentSourcePlayerIndex = source.playerIndex();
        ItemStack cursorBox = handler.getCarried();
        if (!isSingleShulker(cursorBox) || !isHomogeneousShulker(cursorBox)) {
            if (!returnHeldBox(client, handler, sourceSlot)) {
                finish(
                        TaskResult.STOPPED,
                        Component.translatable("quickcraft.message.crafting.shulker_cursor_blocked")
                );
                return;
            }
            task.exhaustedSourcePlayerIndices.add(source.playerIndex());

            return;
        }

        ItemStack boxMaterial = getFirstStoredStack(cursorBox);
        if (findFillableGridSlot(handler, task.pattern, boxMaterial) == -1) {
            if (!returnHeldBox(client, handler, sourceSlot)) {
                finish(
                        TaskResult.STOPPED,
                        Component.translatable("quickcraft.message.crafting.shulker_cursor_blocked")
                );
                return;
            }
            task.exhaustedSourcePlayerIndices.add(source.playerIndex());
            return;
        }

        int clicks = 0;
        boolean extractionUnavailable = false;
        while (clicks < MAX_UNBUNDLE_CLICKS_PER_SOURCE) {
            ItemStack currentCursorBox = handler.getCarried();
            if (!isSingleShulker(currentCursorBox) || getFirstStoredStack(currentCursorBox).isEmpty()) {

                break;
            }
            int targetSlotId = findFillableGridSlot(handler, task.pattern, boxMaterial);
            if (targetSlotId == -1) {
                break;
            }

            int moved = extractIntoEmptySlot(client, handler, targetSlotId, boxMaterial);
            if (moved == 0) {
                extractionUnavailable = true;
                break;
            }
            clicks++;
            task.movedItems += moved;

        }

        if (!returnHeldBox(client, handler, sourceSlot)) {
            finish(TaskResult.STOPPED, Component.translatable("quickcraft.message.crafting.shulker_cursor_blocked"));
            return;
        }
        if (extractionUnavailable) {
            finish(TaskResult.STOPPED, Component.translatable("quickcraft.message.crafting.shulker_unavailable"));
            return;
        }
        task.exhaustedSourcePlayerIndices.add(source.playerIndex());

        if (!hasAnyFillableGridSlot(handler, task.pattern)) {
            finish(TaskResult.REFILLED, null);
            return;
        }
        task.nextSource = findSource(handler, task.pattern, task.exhaustedSourcePlayerIndices);
        if (task.nextSource == null) {
            finish(TaskResult.REFILLED, null);
        }
    }

    private static void finishAfterReturningHeldBox(Minecraft client, CraftingMenu handler) {
        if (!handler.getCarried().isEmpty()) {
            Slot source = findPlayerSlot(handler, task.currentSourcePlayerIndex);
            if (source == null || !source.getItem().isEmpty()) {
                source = getFirstEmptyPlayerSlot(handler, -1);
            }
            if (source != null) {
                client.gameMode.handleContainerInput(
                        handler.containerId,
                        source.index,
                        0,
                        ContainerInput.PICKUP,
                        client.player
                );
            }
        }
        finish(
                TaskResult.STOPPED,
                handler.getCarried().isEmpty() ? null
                        : Component.translatable("quickcraft.message.crafting.shulker_cursor_blocked")
        );
    }

    static int extractIntoEmptySlot(
            Minecraft client,
            AbstractContainerMenu handler,
            int targetSlotId,
            ItemStack material
    ) {
        Slot target = handler.getSlot(targetSlotId);
        client.gameMode.handleContainerInput(handler.containerId, targetSlotId, 1, ContainerInput.PICKUP, client.player);
        ItemStack after = target.getItem();
        if (!after.isEmpty() && ItemStack.isSameItemSameComponents(after, material)) {
            return after.getCount();
        }
        // 未启用拆包时右键会把盒子放进空格，先原路拿回。
        if (handler.getCarried().isEmpty() && isSingleShulker(after)) {
            client.gameMode.handleContainerInput(handler.containerId, targetSlotId, 0, ContainerInput.PICKUP, client.player);
        }
        return 0;
    }

    private static boolean returnHeldBox(Minecraft client, CraftingMenu handler, Slot sourceSlot) {
        if (handler.getCarried().isEmpty()) {
            return true;
        }
        if (!sourceSlot.hasItem() && sourceSlot.mayPlace(handler.getCarried())) {
            client.gameMode.handleContainerInput(
                    handler.containerId,
                    sourceSlot.index,
                    0,
                    ContainerInput.PICKUP,
                    client.player
            );
        }
        return handler.getCarried().isEmpty();
    }

    private static void finish(TaskResult result, Component message) {
        boolean exitAfterStop = task != null && task.exitAfterStop;
        task = null;
        pendingResult = result;
        pendingMessage = message;
        if (exitAfterStop) {
            closeWorkbenchScreenIfSafe();
        }
    }

    private static void closeWorkbenchScreenIfSafe() {
        Minecraft client = Minecraft.getInstance();
        if (client.player == null || client.player.containerMenu == null || !client.player.containerMenu.getCarried()
                .isEmpty()) {
            return;
        }
        if (client.player.containerMenu instanceof CraftingMenu handler) {
            for (int slotId = GRID_START; slotId <= GRID_END; slotId++) {
                if (handler.getSlot(slotId).hasItem()) {
                    return;
                }
            }
        }
        client.player.closeContainer();
        QuickClientScreenAccess.setScreen(client, null);
    }

    private static Slot findPlayerSlot(AbstractContainerMenu handler, int playerIndex) {
        for (Slot slot : getPlayerStorageSlots(handler)) {
            if (slot.getContainerSlot() == playerIndex) {
                return slot;
            }
        }
        return null;
    }

    private static Slot getFirstEmptyPlayerSlot(AbstractContainerMenu handler, int excludedIndex) {
        for (Slot slot : getPlayerStorageSlots(handler)) {
            if (slot.getContainerSlot() != excludedIndex && !slot.hasItem()) {
                return slot;
            }
        }
        return null;
    }

    private static boolean isSingleShulker(ItemStack stack) {
        return stack.getCount() == 1 && isShulkerBox(stack);
    }

    private static boolean isHomogeneousShulker(ItemStack shulker) {
        QuickCraftWorkbenchShulkerContents.Contents contents = QuickCraftWorkbenchShulkerContents.get(shulker);
        return contents.count() > 0 && contents.homogeneous();
    }

    private static ItemStack getFirstStoredStack(ItemStack shulker) {
        return QuickCraftWorkbenchShulkerContents.get(shulker).material();
    }

    private static List<Slot> getPlayerStorageSlots(AbstractContainerMenu handler) {
        List<Slot> slots = new ArrayList<>();
        for (Slot slot : handler.slots) {
            if (slot.container instanceof Inventory && slot.getContainerSlot() >= 0 && slot
                    .getContainerSlot() < Inventory.INVENTORY_SIZE && slot.isActive()) {
                slots.add(slot);
            }
        }
        slots.sort(Comparator.comparingInt(Slot::getContainerSlot).thenComparingInt(slot -> slot.index));
        return slots;
    }

    static int sourceBatchesPerAck(QuickCraftConfigs.WorkbenchShulkerPipelineMode mode) {
        return mode == null || mode == QuickCraftConfigs.WorkbenchShulkerPipelineMode.RESPONSE_STABLE ? 1
                : MULTI_SOURCE_BATCHES_PER_ACK;
    }

    private static int findUnexpectedGridShulker(CraftingMenu handler, List<ItemStack> pattern) {
        for (int patternIndex = 0; patternIndex < pattern.size(); patternIndex++) {
            ItemStack expected = pattern.get(patternIndex);
            int slotId = GRID_START + patternIndex;
            ItemStack actual = handler.getSlot(slotId).getItem();
            if (isSingleShulker(actual) && (expected.isEmpty() || !ItemStack.isSameItemSameComponents(
                    expected,
                    actual
            ))) {
                return slotId;
            }
        }
        return -1;
    }

    private static boolean recoverUnexpectedShulker(CraftingMenu handler, int gridSlotId) {
        Minecraft client = Minecraft.getInstance();
        if (client.player == null || client.gameMode == null) {
            return false;
        }
        Slot destination = getFirstEmptyPlayerSlot(handler, -1);
        if (destination == null) {

            return false;
        }

        if (gridSlotId >= GRID_START && gridSlotId <= GRID_END) {
            client.gameMode.handleContainerInput(
                    handler.containerId,
                    gridSlotId,
                    0,
                    ContainerInput.PICKUP,
                    client.player
            );
        }
        if (!isSingleShulker(handler.getCarried())) {
            if (gridSlotId >= GRID_START && gridSlotId <= GRID_END && !handler.getCarried().isEmpty() && !handler
                    .getSlot(gridSlotId).hasItem()) {
                client.gameMode.handleContainerInput(
                        handler.containerId,
                        gridSlotId,
                        0,
                        ContainerInput.PICKUP,
                        client.player
                );
            }
            return false;
        }

        client.gameMode.handleContainerInput(
                handler.containerId,
                destination.index,
                0,
                ContainerInput.PICKUP,
                client.player
        );
        boolean recovered = handler.getCarried().isEmpty() && isSingleShulker(destination.getItem());
        return recovered;
    }

    private static List<ItemStack> normalizePattern(List<ItemStack> pattern) {
        List<ItemStack> normalized = new ArrayList<>(9);
        for (int i = 0; i < 9; i++) {
            ItemStack stack = i < pattern.size() ? pattern.get(i) : ItemStack.EMPTY;
            normalized.add(stack.isEmpty() ? ItemStack.EMPTY : stack.copyWithCount(1));
        }
        return normalized;
    }

    private static boolean isGridCompatible(CraftingMenu handler, List<ItemStack> pattern) {
        for (int patternIndex = 0; patternIndex < pattern.size(); patternIndex++) {
            ItemStack expected = pattern.get(patternIndex);
            ItemStack actual = handler.getSlot(GRID_START + patternIndex).getItem();
            if (expected.isEmpty() != actual.isEmpty()) {
                if (expected.isEmpty()) {
                    return false;
                }
                continue;
            }
            if (!expected.isEmpty() && !ItemStack.isSameItemSameComponents(expected, actual)) {
                return false;
            }
        }
        return true;
    }

    private static boolean hasAnyFillableGridSlot(CraftingMenu handler, List<ItemStack> pattern) {
        for (ItemStack material : pattern) {
            if (!material.isEmpty() && findFillableGridSlot(handler, pattern, material) != -1) {
                return true;
            }
        }
        return false;
    }

    private static int findFillableGridSlot(CraftingMenu handler, List<ItemStack> pattern, ItemStack material) {
        for (int patternIndex = 0; patternIndex < pattern.size(); patternIndex++) {
            ItemStack expected = pattern.get(patternIndex);
            if (expected.isEmpty() || !ItemStack.isSameItemSameComponents(expected, material)) {
                continue;
            }
            int slotId = GRID_START + patternIndex;
            Slot slot = handler.getSlot(slotId);
            ItemStack current = slot.getItem();
            // Quick Shulker 3.0.0 只拦截空目标槽；非空槽会回落到原版点击并可能交换盒子。
            if (!current.isEmpty() || !slot.mayPlace(material)) {
                continue;
            }
            return slotId;
        }
        return -1;
    }

    private static boolean isShulkerBox(ItemStack stack) {
        return stack.getItem() instanceof BlockItem blockItem && blockItem.getBlock() instanceof ShulkerBoxBlock;
    }

    private static SourceShulker findSource(
            CraftingMenu handler,
            List<ItemStack> pattern,
            Set<Integer> excludedPlayerIndices
    ) {
        int slotId = findSourceSlot(
                handler,
                material -> findFillableGridSlot(handler, pattern, material) != -1,
                excludedPlayerIndices
        );
        return slotId < 0 ? null : new SourceShulker(handler.getSlot(slotId).getContainerSlot());
    }

    static int findSourceSlot(
            AbstractContainerMenu handler,
            Predicate<ItemStack> acceptsMaterial,
            Set<Integer> excludedPlayerIndices
    ) {
        List<Slot> slots = getPlayerStorageSlots(handler);
        slots.sort(
                Comparator.comparingInt((Slot slot) -> slot.getContainerSlot() < 9 ? 1 : 0).thenComparingInt(
                        Slot::getContainerSlot
                )
        );
        int bestSource = -1;
        int smallestCount = Integer.MAX_VALUE;
        int scannedShulkers = 0;
        for (Slot slot : slots) {
            if (!slot.hasItem() || slot.getItem().getCount() != 1 || !isShulkerBox(slot.getItem())) {
                continue;
            }
            scannedShulkers++;
            if (scannedShulkers > MAX_SOURCE_SHULKERS) {
                break;
            }
            if (excludedPlayerIndices.contains(slot.getContainerSlot()) || QuickContainerLock.hasCustomizedLock(handler, slot)
                    || QuickContainerLock.hasProtectedShulkerSlots(slot.getContainerSlot())) {
                continue;
            }
            QuickCraftWorkbenchShulkerContents.Contents contents = QuickCraftWorkbenchShulkerContents.get(
                    slot.getContainerSlot(),
                    slot.getItem()
            );
            if (contents.count() == 0 || !contents.homogeneous()) {
                continue;
            }
            ItemStack material = contents.material();
            if (!acceptsMaterial.test(material)) {
                continue;
            }
            int count = contents.count();
            if (count < smallestCount) {
                bestSource = slot.index;
                smallestCount = count;
            }
        }
        return bestSource;
    }

    public enum TaskResult {
        NONE, REFILLED, STOPPED
    }

    public enum RefillStart {
        STARTED, RECOVERED_DESYNC, GRID_MISMATCH, NOT_STARTED, NO_MATERIALS
    }

    private static final class Task {
        private final int workbenchSyncId;
        private final List<ItemStack> pattern;
        private final Set<Integer> exhaustedSourcePlayerIndices = new HashSet<>();
        private int currentSourcePlayerIndex = -1;
        private int movedItems;
        private SourceShulker nextSource;
        private boolean stopRequested;
        private boolean exitAfterStop;

        private Task(List<ItemStack> pattern, int workbenchSyncId) {
            this.pattern = pattern;
            this.workbenchSyncId = workbenchSyncId;
        }
    }

    private record SourceShulker(int playerIndex) {
    }
}
