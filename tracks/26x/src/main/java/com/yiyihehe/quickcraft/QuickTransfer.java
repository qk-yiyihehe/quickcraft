package com.yiyihehe.quickcraft;

import com.yiyihehe.quickcraft.config.QuickCraftConfigs;
import com.yiyihehe.quickcraft.crafting.QuickCraftMouseCraftLayout;
import com.yiyihehe.quickcraft.crafting.QuickCraftRecipeLockAccess;
import com.yiyihehe.quickcraft.mixin.CreativeInventoryScreenInvoker;
import com.yiyihehe.quickcraft.mixin.CreativeSlotAccessor;
import com.yiyihehe.quickcraft.mixin.HandledScreenAccessor;
import fi.dy.masa.malilib.hotkeys.IKeybind;
import fi.dy.masa.malilib.hotkeys.KeybindMulti;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.AbstractFurnaceMenu;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.BeaconMenu;
import net.minecraft.world.inventory.BrewingStandMenu;
import net.minecraft.world.inventory.CartographyTableMenu;
import net.minecraft.world.inventory.GrindstoneMenu;
import net.minecraft.world.inventory.LoomMenu;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.inventory.MerchantResultSlot;
import net.minecraft.world.inventory.ResultSlot;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.inventory.SmithingMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.StonecutterMenu;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.IntPredicate;
import java.util.function.Predicate;

/**
 * 可配置组合键同类转移：
 * - 鼠标在玩家主背包/快捷栏：转移同类物品到当前打开容器
 * - 鼠标在容器/合成格等非背包区域：转移同类物品到玩家主背包/快捷栏
 * - 按住快捷键滑过物品时，每个滑过的物品种类触发一次同类转移
 * - 按住格子转移快捷键滑过格子时，每个滑过的格子触发一次原版 Shift 转移
 * - 按住保留一个快捷键单击或滑过格子时，对当前格子执行一次“源侧保留 1 个”的转移
 */
public final class QuickTransfer implements ClientModInitializer {
    private static final int SLOT_SIZE = 18;
    private static final int SLIDE_SAMPLE_STEP = SLOT_SIZE / 2;
    private static final long RESULT_SYNC_TIMEOUT_NANOS = TimeUnit.SECONDS.toNanos(2);

    private static AbstractContainerScreen<?> activeScreen;
    private static TransferMode activeMode = TransferMode.NONE;
    private static SlotKey lastHoveredSlotKey;
    private static boolean hasLastMousePosition;
    private static double lastMouseX;
    private static double lastMouseY;
    private static java.lang.ref.WeakReference<AbstractContainerScreen<?>> scrollScreen = new java.lang.ref.WeakReference<>(null);
    private static SlotKey scrollSlotKey;
    private static ItemStack scrollTemplate = ItemStack.EMPTY;
    private static ResultTransfer pendingResultTransfer;

    @Override
    public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(this::onClientTick);
    }

    public static boolean handleQuickTransferHotkey(IKeybind keybind) {
        return QuickContainerLock.callForAction(QuickSlotLockAction.TRANSFER, () -> handleQuickTransferHotkeyWithSlotPolicy(keybind));
    }

    private static boolean handleQuickTransferHotkeyWithSlotPolicy(IKeybind keybind) {
        Minecraft client = Minecraft.getInstance();
        if (!(getCurrentScreen(client) instanceof AbstractContainerScreen<?> screen) || !canUseQuickTransfer(
                client,
                screen
        ) || !isTransferHotkeyDown(keybind)) {
            return false;
        }

        double mouseX = getMouseX(client);
        double mouseY = getMouseY(client);
        ensureHoldGesture(screen, TransferMode.MATCHING);

        Slot hoveredSlot = findHoveredSlot(screen, mouseX, mouseY);
        if (hoveredSlot == null) {
            return false;
        }

        boolean handled = processHoveredSlot(screen, hoveredSlot, TransferMode.MATCHING);
        lastHoveredSlotKey = createSlotKey(screen, hoveredSlot);
        hasLastMousePosition = true;
        lastMouseX = mouseX;
        lastMouseY = mouseY;
        return handled;
    }

    public static boolean handleSlotQuickTransferHotkey(IKeybind keybind) {
        return QuickContainerLock.callForAction(QuickSlotLockAction.TRANSFER, () -> handleSlotQuickTransferHotkeyWithSlotPolicy(keybind));
    }

    private static boolean handleSlotQuickTransferHotkeyWithSlotPolicy(IKeybind keybind) {
        if (!isTransferHotkeyDown(keybind)) {
            return false;
        }
        cancelResultTransfer();

        Minecraft client = Minecraft.getInstance();
        if (!(getCurrentScreen(client) instanceof AbstractContainerScreen<?> screen) || !canUseQuickTransfer(
                client,
                screen
        )) {
            return false;
        }

        double mouseX = getMouseX(client);
        double mouseY = getMouseY(client);
        ensureHoldGesture(screen, TransferMode.SLOT);

        Slot hoveredSlot = findHoveredSlot(screen, mouseX, mouseY);
        if (hoveredSlot == null) {
            return false;
        }

        boolean handled = processHoveredSlot(screen, hoveredSlot, TransferMode.SLOT);
        lastHoveredSlotKey = createSlotKey(screen, hoveredSlot);
        hasLastMousePosition = true;
        lastMouseX = mouseX;
        lastMouseY = mouseY;
        return handled;
    }

    public static boolean handleQuickTransferRetainOneHotkey(IKeybind keybind) {
        return QuickContainerLock.callForAction(QuickSlotLockAction.TRANSFER, () -> handleQuickTransferRetainOneHotkeyWithSlotPolicy(keybind));
    }

    private static boolean handleQuickTransferRetainOneHotkeyWithSlotPolicy(IKeybind keybind) {
        Minecraft client = Minecraft.getInstance();
        if (!(getCurrentScreen(client) instanceof AbstractContainerScreen<?> screen) || !canUseQuickTransfer(
                client,
                screen
        ) || !isTransferHotkeyDown(keybind)) {
            return false;
        }

        double mouseX = getMouseX(client);
        double mouseY = getMouseY(client);
        ensureHoldGesture(screen, TransferMode.MATCHING_RETAIN_ONE);

        Slot hoveredSlot = findHoveredSlot(screen, mouseX, mouseY);
        if (hoveredSlot == null) {
            return false;
        }

        boolean handled = processHoveredSlot(screen, hoveredSlot, TransferMode.MATCHING_RETAIN_ONE);
        lastHoveredSlotKey = createSlotKey(screen, hoveredSlot);
        hasLastMousePosition = true;
        lastMouseX = mouseX;
        lastMouseY = mouseY;
        return handled;
    }

    /** 第三方输入入口只查询事件归属，不发点击或修改滚轮记忆。 */
    public static boolean shouldHandleScrollTransfer() {
        Minecraft client = Minecraft.getInstance();
        if (!(getCurrentScreen(client) instanceof AbstractContainerScreen<?> screen)
                || screen instanceof CreativeModeInventoryScreen || !canUseScrollTransfer(client, screen)) {
            return false;
        }
        Slot slot = findHoveredSlot(screen, getMouseX(client), getMouseY(client));
        return slot != null && isVisibleSlot(slot) && !resolveScrollTemplate(screen, slot).isEmpty();
    }

    private static ItemStack resolveScrollTemplate(AbstractContainerScreen<?> screen, Slot slot) {
        if (slot.hasItem()) {
            return slot.getItem();
        }
        return scrollScreen.get() == screen && createSlotKey(screen, slot).equals(scrollSlotKey) ? scrollTemplate
                : ItemStack.EMPTY;
    }

    private static void refreshScrollMemory(Minecraft client) {
        var scrollScreen = QuickTransfer.scrollScreen.get();
        if (scrollScreen == null) {
            resetScrollMemory();
            return;
        }
        if (getCurrentScreen(client) != scrollScreen || !canUseScrollTransfer(client, scrollScreen)) {
            resetScrollMemory();
            return;
        }
        Slot slot = findHoveredSlot(scrollScreen, getMouseX(client), getMouseY(client));
        if (slot == null || !createSlotKey(scrollScreen, slot).equals(scrollSlotKey) || !canUseScrollTransferSlot(
                scrollScreen,
                slot,
                client
        ) || (slot.hasItem() && !ItemStack.isSameItemSameComponents(slot.getItem(), scrollTemplate))) {
            resetScrollMemory();
        }
    }

    private static void resetScrollMemory() {
        scrollScreen.clear();
        scrollSlotKey = null;
        scrollTemplate = ItemStack.EMPTY;
    }

    public static boolean handleScrollTransfer(
            AbstractContainerScreen<?> screen,
            double mouseX,
            double mouseY,
            double verticalAmount
    ) {
        return QuickContainerLock.callForAction(QuickSlotLockAction.SCROLL_TRANSFER, () -> handleScrollTransferWithSlotPolicy(screen, mouseX, mouseY, verticalAmount));
    }

    private static boolean handleScrollTransferWithSlotPolicy(
            AbstractContainerScreen<?> screen,
            double mouseX,
            double mouseY,
            double verticalAmount
    ) {
        Minecraft client = Minecraft.getInstance();
        if (verticalAmount == 0 || screen instanceof CreativeModeInventoryScreen || !canUseScrollTransfer(
                client,
                screen
        )) {
            resetScrollMemory();
            return false;
        }

        Slot hoveredSlot = findHoveredSlot(screen, mouseX, mouseY);
        if (hoveredSlot == null || !isVisibleSlot(hoveredSlot)) {
            resetScrollMemory();
            return false;
        }
        ItemStack template = resolveScrollTemplate(screen, hoveredSlot).copy();
        if (template.isEmpty()) {
            resetScrollMemory();
            return false;
        }
        // 认领事件与是否能移动分开，满包、缺料和锁格时也不交给其它滚轮处理器重试。
        if (!canUseScrollTransferSlot(screen, hoveredSlot, client)) {
            resetScrollMemory();
            return true;
        }
        template.setCount(1);
        scrollScreen = new java.lang.ref.WeakReference<>(screen);
        scrollSlotKey = createSlotKey(screen, hoveredSlot);
        scrollTemplate = template;

        boolean moveToOtherInventory = verticalAmount > 0;
        if (QuickCraftKeyBindings.isShiftDown()) {
            moveFullStackByScroll(screen, hoveredSlot, template, moveToOtherInventory);
        } else if (QuickCraftKeyBindings.isAltDown()) {
            moveMatchingStacksByScroll(screen, hoveredSlot, template, moveToOtherInventory);
        } else {
            moveSingleItemByScroll(screen, hoveredSlot, template, moveToOtherInventory);
        }
        return true;
    }

    private void onClientTick(Minecraft client) {
        QuickContainerLock.runForAction(QuickSlotLockAction.TRANSFER, () -> onClientTickWithSlotPolicy(client));
    }

    private void onClientTickWithSlotPolicy(Minecraft client) {
        continueResultTransfer(client);
        refreshScrollMemory(client);
        TransferMode mode = getHeldTransferMode();
        if (mode == TransferMode.NONE) {
            resetHoldGesture();
            return;
        }

        if (!(getCurrentScreen(client) instanceof AbstractContainerScreen<?> screen) || !canUseQuickTransfer(
                client,
                screen
        )) {
            resetHoldGesture();
            return;
        }

        double mouseX = getMouseX(client);
        double mouseY = getMouseY(client);
        ensureHoldGesture(screen, mode);

        SlotKey previousHoveredSlotKey = lastHoveredSlotKey;
        List<Slot> hoveredSlots = findHoveredSlotsAlongPath(screen, mouseX, mouseY);
        for (Slot slot : hoveredSlots) {
            SlotKey key = createSlotKey(screen, slot);
            if (key.equals(previousHoveredSlotKey)) {
                continue;
            }
            processHoveredSlot(screen, slot, mode);
        }

        Slot currentHoveredSlot = findHoveredSlot(screen, mouseX, mouseY);
        lastHoveredSlotKey = currentHoveredSlot == null ? null : createSlotKey(screen, currentHoveredSlot);
        hasLastMousePosition = true;
        lastMouseX = mouseX;
        lastMouseY = mouseY;
    }

    private static Screen getCurrentScreen(Minecraft client) {
        return QuickClientScreenAccess.currentScreen(client);
    }

    private static boolean canUseQuickTransfer(Minecraft client, AbstractContainerScreen<?> screen) {
        return QuickCraftConfigs.isQuickTransferEnabled() && client.player != null && client.gameMode != null
                && !QuickCrossBoxSort.blocksInventoryInput(screen)
                && !isTextInputFocused(screen) && screen.getMenu().getCarried().isEmpty();
    }

    public static Slot resolveHighlightSlot(AbstractContainerScreen<?> screen) {
        Minecraft client = Minecraft.getInstance();
        return QuickCraftConfigs.isMatchingTransferHighlightEnabled() && canUseQuickTransfer(client, screen)
                ? findHoveredSlot(screen, getMouseX(client), getMouseY(client))
                : null;
    }

    public static boolean shouldHighlightMatchingSlot(AbstractContainerScreen<?> screen, Slot slot, Slot hoveredSlot) {
        Minecraft client = Minecraft.getInstance();
        if (!QuickCraftConfigs.isMatchingTransferHighlightEnabled() || !canUseQuickTransfer(client, screen)
                || !isVisibleSlot(slot) || !slot.hasItem()) {
            return false;
        }

        return hoveredSlot != null && hoveredSlot.hasItem() && ItemStack.isSameItemSameComponents(
                slot.getItem(),
                hoveredSlot.getItem()
        );
    }

    private static boolean canUseScrollTransfer(Minecraft client, AbstractContainerScreen<?> screen) {
        return QuickCraftConfigs.isScrollTransferEnabled() && client.player != null && client.gameMode != null
                && !isTextInputFocused(screen) && screen.getMenu().getCarried().isEmpty();
    }

    private static boolean canUseScrollTransferSlot(AbstractContainerScreen<?> screen, Slot slot, Minecraft client) {
        return slot != null && isVisibleSlot(slot) && slot.mayPickup(client.player) && !QuickContainerLock.isLockedSlot(
                screen.getMenu(),
                slot
        );
    }

    private static boolean moveFullStackByScroll(
            AbstractContainerScreen<?> screen,
            Slot hoveredSlot,
            ItemStack template,
            boolean moveToOtherInventory
    ) {
        Slot sourceSlot = findScrollSourceSlot(screen, hoveredSlot, template, moveToOtherInventory);
        return sourceSlot != null && quickMoveHoveredSlot(screen, sourceSlot, isPlayerStorageSlot(sourceSlot));
    }

    private static boolean moveMatchingStacksByScroll(
            AbstractContainerScreen<?> screen,
            Slot hoveredSlot,
            ItemStack template,
            boolean moveToOtherInventory
    ) {
        Slot sourceSlot = findScrollSourceSlot(screen, hoveredSlot, template, moveToOtherInventory);
        return sourceSlot != null && processHoveredSlot(screen, sourceSlot, TransferMode.MATCHING);
    }

    private static boolean moveSingleItemByScroll(
            AbstractContainerScreen<?> screen,
            Slot hoveredSlot,
            ItemStack template,
            boolean moveToOtherInventory
    ) {
        Slot sourceSlot = findScrollSourceSlot(screen, hoveredSlot, template, moveToOtherInventory);
        if (sourceSlot == null) {
            return false;
        }
        if (canMoveFromPlayerStorage(screen.getMenu()) && isSingleShulkerBox(sourceSlot.getItem())) {
            // QuickShulker 将单个潜影盒右键放入空槽识别为解包；快速移动可避免触发该物品回调。
            return quickMoveHoveredSlot(screen, sourceSlot, isPlayerStorageSlot(sourceSlot));
        }
        List<Integer> targetSlotIds = moveToOtherInventory ? getOtherInventoryTargetSlotIds(
                screen.getMenu(),
                hoveredSlot
        ) : getPreferredTargetSlotIds(screen.getMenu(), hoveredSlot);
        return moveOneSourceItemToTargetSlots(screen, sourceSlot.index, template, targetSlotIds);
    }

    private static boolean isSingleShulkerBox(ItemStack stack) {
        return stack.getCount() == 1 && stack.getItem() instanceof BlockItem blockItem && blockItem
                .getBlock() instanceof ShulkerBoxBlock;
    }

    private static Slot findScrollSourceSlot(
            AbstractContainerScreen<?> screen,
            Slot hoveredSlot,
            ItemStack template,
            boolean moveToOtherInventory
    ) {
        AbstractContainerMenu handler = screen.getMenu();
        Minecraft client = Minecraft.getInstance();
        if (moveToOtherInventory && isMatchingTransferCandidate(hoveredSlot, template, client, handler)) {
            return hoveredSlot;
        }
        if (!canMoveFromPlayerStorage(handler) && !moveToOtherInventory) {
            return null;
        }
        // 结果槽移空后不借用其它输入/结果槽继续操作。
        if (moveToOtherInventory && !hoveredSlot.mayPlace(template)) {
            return null;
        }
        boolean sourceFromPlayerStorage = moveToOtherInventory == isPlayerStorageSlot(hoveredSlot);
        for (Slot slot : handler.slots) {
            if (isMatchingSourceSlot(slot, template, sourceFromPlayerStorage, client, handler)
                    && (canMoveFromPlayerStorage(handler) || !isPlayerStorageSlot(hoveredSlot)
                            || belongsToPlayerStorageSide(slot, isPlayerHotbarSlot(hoveredSlot)))) {
                return slot;
            }
        }
        return null;
    }

    private static TransferMode getHeldTransferMode() {
        if (isTransferHotkeyDown(QuickCraftConfigs.Hotkeys.QUICK_TRANSFER_RETAIN_ONE.getKeybind())) {
            return TransferMode.MATCHING_RETAIN_ONE;
        }
        if (isTransferHotkeyDown(QuickCraftConfigs.Hotkeys.SLOT_QUICK_TRANSFER.getKeybind())) {
            return TransferMode.SLOT;
        }
        if (isTransferHotkeyDown(QuickCraftConfigs.Hotkeys.QUICK_TRANSFER.getKeybind())) {
            return TransferMode.MATCHING;
        }
        return TransferMode.NONE;
    }

    private static boolean isTransferHotkeyDown(IKeybind keybind) {
        // 热键缓存可能在鼠标松开后仍为按下。转移前核对配置中的实际按键。
        return QuickCraftKeyBindings.isHotkeyDown(keybind) && keybind.getKeys().stream().allMatch(KeybindMulti::isKeyDown);
    }

    private static void ensureHoldGesture(AbstractContainerScreen<?> screen, TransferMode mode) {
        if (activeScreen == screen && activeMode == mode) {
            return;
        }

        activeScreen = screen;
        activeMode = mode;
        lastHoveredSlotKey = null;
        hasLastMousePosition = false;
    }

    private static void resetHoldGesture() {
        activeScreen = null;
        activeMode = TransferMode.NONE;
        lastHoveredSlotKey = null;
        hasLastMousePosition = false;
    }

    private static boolean processHoveredSlot(AbstractContainerScreen<?> screen, Slot hoveredSlot, TransferMode mode) {
        Minecraft client = Minecraft.getInstance();
        if (client.player == null || !isVisibleSlot(hoveredSlot)) {
            return false;
        }

        if (screen instanceof CreativeModeInventoryScreen creativeScreen) {
            return processCreativeHoveredSlot(creativeScreen, hoveredSlot, mode);
        }

        AbstractContainerMenu handler = screen.getMenu();
        if (QuickContainerLock.isLockedSlot(handler, hoveredSlot)) {
            return false;
        }

        if (!hoveredSlot.hasItem() || !hoveredSlot.mayPickup(client.player)) {
            return false;
        }

        boolean sourceFromPlayerStorage = isPlayerStorageSlot(hoveredSlot);

        boolean handled;
        if (mode == TransferMode.SLOT) {
            handled = quickMoveHoveredSlot(screen, hoveredSlot, sourceFromPlayerStorage);
        } else if (mode == TransferMode.MATCHING_RETAIN_ONE) {
            handled = moveHoveredSlotRetainingOne(screen, hoveredSlot, sourceFromPlayerStorage);
        } else if (sourceFromPlayerStorage && !canMoveFromPlayerStorage(handler)) {
            // 玩家物品栏界面没有外部容器时，同类滑动按主背包/快捷栏两边互转处理。
            handled = moveAllMatchingPlayerStorageStacksByQuickMove(screen, hoveredSlot);
        } else if (sourceFromPlayerStorage) {
            handled = moveAllMatchingStacksByQuickMove(screen, hoveredSlot, true);
        } else {
            handled = moveAllMatchingStacksToPlayerMainInventory(screen, hoveredSlot);
        }

        return handled;
    }

    private static boolean processCreativeHoveredSlot(
            CreativeModeInventoryScreen screen,
            Slot hoveredSlot,
            TransferMode mode
    ) {
        Minecraft client = Minecraft.getInstance();
        if (client.player == null
                || !isCreativePlayerStorageSlot(hoveredSlot)
                || QuickContainerLock.isLockedSlot(client.player.inventoryMenu, unwrapCreativeSlot(hoveredSlot))
                || !hoveredSlot.hasItem()
                || !hoveredSlot.mayPickup(client.player)) {
            return false;
        }

        if (mode == TransferMode.MATCHING_RETAIN_ONE) {
            return false;
        }

        // 创造模式下，Alt 同类转移也要保持“主背包/快捷栏两边互转”的语义，
        // 不能一律退化成原版 Shift 的单格快速移动。
        if (mode != TransferMode.SLOT) {
            return moveAllMatchingCreativePlayerStorageStacksByQuickMove(screen, hoveredSlot);
        }

        return quickMoveCreativeSlot(screen, hoveredSlot);
    }

    private static boolean quickMoveCreativeSlot(CreativeModeInventoryScreen screen, Slot slot) {
        Minecraft client = Minecraft.getInstance();
        if (client.player == null || client.gameMode == null) {
            return false;
        }

        if (screen.isInventoryOpen()) {
            Slot effectiveSlot = unwrapCreativeSlot(slot);
            if (QuickContainerLock.isLockedSlot(client.player.inventoryMenu, effectiveSlot)) {
                return false;
            }
            client.gameMode.handleContainerInput(
                    client.player.inventoryMenu.containerId,
                    effectiveSlot.index,
                    0,
                    ContainerInput.QUICK_MOVE,
                    client.player
            );
            return true;
        }

        ((CreativeInventoryScreenInvoker) screen).quickcraft$invokeOnMouseClick(
                slot,
                slot.index,
                0,
                ContainerInput.QUICK_MOVE
        );
        return true;
    }

    private static boolean isCreativePlayerStorageSlot(Slot slot) {
        return isCreativePlayerStorageSlotInRange(slot, 0, 35);
    }

    private static boolean isCreativePlayerMainInventorySlot(Slot slot) {
        return isCreativePlayerStorageSlotInRange(slot, 9, 35);
    }

    private static boolean isCreativePlayerHotbarSlot(Slot slot) {
        return isCreativePlayerStorageSlotInRange(slot, 0, 8);
    }

    private static boolean isCreativePlayerStorageSlotInRange(Slot slot, int minInventoryIndex, int maxInventoryIndex) {
        return isPlayerStorageSlotInRange(unwrapCreativeSlot(slot), minInventoryIndex, maxInventoryIndex);
    }

    private static boolean moveAllMatchingCreativePlayerStorageStacksByQuickMove(
            CreativeModeInventoryScreen screen,
            Slot hoveredSlot
    ) {
        ItemStack template = hoveredSlot.getItem().copy();
        if (template.isEmpty()) {
            return false;
        }

        boolean sourceFromHotbar = isCreativePlayerHotbarSlot(hoveredSlot);
        Minecraft client = Minecraft.getInstance();
        if (client.player == null) {
            return false;
        }
        AbstractContainerMenu handler = client.player.inventoryMenu;
        List<Slot> sourceSlots = snapshotMatchingSlots(
                screen.getMenu().slots,
                hoveredSlot,
                slot -> isMatchingCreativePlayerStorageSideSlot(slot, template, sourceFromHotbar, client, handler)
        );
        return moveMatchingSlots(
                sourceSlots,
                slot -> isMatchingCreativePlayerStorageSideSlot(slot, template, sourceFromHotbar, client, handler),
                slot -> quickMoveCreativeSlot(screen, slot)
        );
    }

    private static boolean belongsToCreativePlayerStorageSide(Slot slot, boolean sourceFromHotbar) {
        return sourceFromHotbar ? isCreativePlayerHotbarSlot(slot) : isCreativePlayerMainInventorySlot(slot);
    }

    private static Slot unwrapCreativeSlot(Slot slot) {
        if (slot instanceof CreativeSlotAccessor accessor) {
            Slot wrappedSlot = accessor.quickcraft$getWrappedSlot();
            if (wrappedSlot != null) {
                return wrappedSlot;
            }
        }
        return slot;
    }

    private static SlotKey createSlotKey(AbstractContainerScreen<?> screen, Slot slot) {
        if (screen instanceof CreativeModeInventoryScreen) {
            Slot effectiveSlot = unwrapCreativeSlot(slot);
            return new SlotKey(screen.getMenu(), effectiveSlot.index);
        }
        return new SlotKey(screen.getMenu(), slot.index);
    }

    private static boolean quickMoveHoveredSlot(
            AbstractContainerScreen<?> screen,
            Slot hoveredSlot,
            boolean sourceFromPlayerStorage
    ) {
        Minecraft client = Minecraft.getInstance();
        if (client.player == null || client.gameMode == null) {
            return false;
        }

        if (!isVisibleSlot(hoveredSlot)
                || !hoveredSlot.hasItem()
                || !hoveredSlot.mayPickup(client.player)
                || QuickContainerLock.isLockedSlot(screen.getMenu(), hoveredSlot)
                || !belongsToSourceRegion(hoveredSlot, sourceFromPlayerStorage)) {
            return false;
        }

        if (isRepeatableResult(screen.getMenu(), hoveredSlot)) {
            quickMoveResult(client, screen, hoveredSlot);
        } else {
            quickMoveSlot(screen, hoveredSlot);
        }
        return true;
    }

    private static boolean isRepeatableResult(AbstractContainerMenu handler, Slot slot) {
        return slot instanceof ResultSlot || slot instanceof MerchantResultSlot || (handler instanceof StonecutterMenu
                && slot.index == 1) || (handler instanceof CartographyTableMenu && slot.index == 2)
                || ((handler instanceof LoomMenu || handler instanceof SmithingMenu) && slot.index == 3);
    }

    static boolean handleVanillaQuickMove(Minecraft client, AbstractContainerScreen<?> screen, Slot source) {
        if (screen instanceof CreativeModeInventoryScreen || !source.hasItem()) {
            return false;
        }
        AbstractContainerMenu handler = screen.getMenu();
        boolean fromStorage = isPlayerStorageSlot(source);
        boolean fromHotbar = isPlayerHotbarSlot(source);
        if (!fromStorage && client.hasSingleplayerServer()
                && handler.slots.stream().noneMatch(slot -> QuickContainerLock.hasCustomizedLock(handler, slot))) {
            return false;
        }
        if (handler.slots.stream().noneMatch(target -> target != source
                && QuickContainerLock.isLockedSlot(handler, target)
                && (fromStorage ? !isPlayerStorageSlot(target) || isPlayerHotbarSlot(target) != fromHotbar
                        : isPlayerStorageSlot(target)))) {
            return false;
        }
        if (isRepeatableResult(handler, source) && !needsLockedResultTransfer(handler, source, client)) {
            return false;
        }
        if (handler instanceof ChestMenu chest) {
            int storageStart = chest.getRowCount() * 9;
            if (!wouldQuickMoveUseLockedSlot(
                    handler.slots, source.getItem(), source.getItem().getCount(),
                    fromStorage ? 0 : storageStart, fromStorage ? storageStart
                            : storageStart + QuickCraftMouseCraftLayout.PLAYER_INVENTORY_SIZE,
                    !fromStorage, id -> QuickContainerLock.isLockedSlot(handler, id)
            )) {
                return false;
            }
        }
        if (!handler.getCarried().isEmpty() || QuickContainerLock.isLockedSlot(handler, source)) {
            // 显式转移需要空光标，且不能把有手动权限的源格放行给服务端自动选择落点。
            return true;
        }
        if (isRepeatableResult(handler, source)) {
            cancelResultTransfer();
            moveResultRound(client, screen, source, source.getItem().copy(), true);
        } else {
            quickMoveSlot(screen, source, true);
        }
        return true;
    }

    private static void quickMoveResult(
            Minecraft client,
            AbstractContainerScreen<?> screen,
            Slot source
    ) {
        cancelResultTransfer();
        AbstractContainerMenu handler = screen.getMenu();
        if (!needsLockedResultTransfer(handler, source, client)
                || (client.hasSingleplayerServer() && handler.slots.stream().noneMatch(
                        slot -> QuickContainerLock.hasCustomizedLock(handler, slot)))) {
            client.gameMode.handleContainerInput(
                    handler.containerId,
                    source.index,
                    0,
                    ContainerInput.QUICK_MOVE,
                    client.player
            );
            return;
        }

        moveResultRound(client, screen, source, source.getItem().copy(), false);
    }

    private static boolean needsLockedResultTransfer(AbstractContainerMenu handler, Slot source, Minecraft client) {
        var layout = source instanceof ResultSlot ? QuickCraftMouseCraftLayout.fromHandler(handler) : null;
        ItemStack result = source.getItem();
        if (handler.slots.stream().noneMatch(slot -> isPlayerStorageSlot(slot)
                && QuickContainerLock.isLockedSlot(handler, slot)
                && (layout == null || couldCraftingResultUseSlot(slot, result)))) {
            return false;
        }
        if (layout == null) {
            return true;
        }
        long amount = QuickCraftRecipeLockAccess.fixedBatchOutput(client, handler, layout, result);
        int start = layout.playerMainInventoryStart();
        return amount <= 0 || wouldQuickMoveUseLockedSlot(
                handler.slots, result, amount, start, start + QuickCraftMouseCraftLayout.PLAYER_INVENTORY_SIZE,
                true, id -> QuickContainerLock.isLockedSlot(handler, id)
        );
    }

    static boolean wouldQuickMoveUseLockedSlot(
            List<Slot> slots, ItemStack stack, long remaining, int start, int end, boolean backwards, IntPredicate locked
    ) {
        int first = backwards ? end - 1 : start;
        int step = backwards ? -1 : 1;
        // 原版先扫完整个范围合并，再按同一方向填空格。
        for (int i = first; i >= start && i < end && remaining > 0; i += step) {
            Slot target = slots.get(i);
            ItemStack existing = target.getItem();
            if (!ItemStack.isSameItemSameComponents(existing, stack)) {
                continue;
            }
            int room = target.getMaxStackSize(stack) - existing.getCount();
            if (room > 0) {
                if (locked.test(i)) {
                    return true;
                }
                remaining -= room;
            }
        }
        for (int i = first; i >= start && i < end && remaining > 0; i += step) {
            Slot target = slots.get(i);
            if (target.hasItem() || !target.mayPlace(stack) || target.getMaxStackSize(stack) <= 0) {
                continue;
            }
            if (locked.test(i)) {
                return true;
            }
            remaining -= target.getMaxStackSize(stack);
        }
        return false;
    }

    static boolean couldCraftingResultUseSlot(Slot slot, ItemStack result) {
        ItemStack existing = slot.getItem();
        // 原版会连续领取同类产物，后续产物的组件可能变化，因此这里按物品类型判断。
        return existing.isEmpty() || (ItemStack.isSameItem(existing, result)
                && existing.getCount() < slot.getMaxStackSize(existing));
    }

    // 远程服务端自行选择 QUICK_MOVE 落点，显式取放才能避开客户端的锁格。
    private static void moveResultRound(
            Minecraft client,
            AbstractContainerScreen<?> screen,
            Slot source,
            ItemStack result,
            boolean vanillaInput
    ) {
        if (QuickSlotTransfer.moveResultWithPickup(client, screen.getMenu(), source.index)) {
            pendingResultTransfer = new ResultTransfer(
                    screen,
                    source,
                    result,
                    vanillaInput,
                    System.nanoTime() + RESULT_SYNC_TIMEOUT_NANOS
            );
        }
    }

    private static void continueResultTransfer(Minecraft client) {
        ResultTransfer transfer = pendingResultTransfer;
        if (transfer == null) {
            return;
        }
        if (client.player == null || client.gameMode == null || getCurrentScreen(client) != transfer.screen() || (!transfer.vanillaInput() && !canUseQuickTransfer(client, transfer.screen())
                && !canUseScrollTransfer(client, transfer.screen())) || client.player.containerMenu != transfer.screen()
                        .getMenu() || System.nanoTime() - transfer.syncDeadline() >= 0) {
            cancelResultTransfer();
            return;
        }
        ItemStack next = transfer.source().getItem();
        if (next.isEmpty()) {
            return;
        }

        cancelResultTransfer();
        if (ItemStack.isSameItem(transfer.result(), next)) {
            if (transfer.vanillaInput()) {
                QuickContainerLock.runForAction(QuickSlotLockAction.VANILLA_QUICK_MOVE,
                        () -> moveResultRound(client, transfer.screen(), transfer.source(), transfer.result(), true));
            } else {
                moveResultRound(client, transfer.screen(), transfer.source(), transfer.result(), false);
            }
        }
    }

    public static void cancelResultTransfer() {
        pendingResultTransfer = null;
    }

    private record ResultTransfer(
            AbstractContainerScreen<?> screen,
            Slot source,
            ItemStack result,
            boolean vanillaInput,
            long syncDeadline
    ) {
    }

    private static void quickMoveSlot(AbstractContainerScreen<?> screen, Slot slot) {
        quickMoveSlot(screen, slot, false);
    }

    private static void quickMoveSlot(AbstractContainerScreen<?> screen, Slot slot, boolean forceExplicit) {
        Minecraft client = Minecraft.getInstance();
        if (client.player == null || client.gameMode == null) {
            return;
        }

        var handler = screen.getMenu();
        if (!handler.getCarried().isEmpty()) {
            return;
        }
        boolean fromPlayer = isPlayerStorageSlot(slot);
        boolean fromHotbar = isPlayerHotbarSlot(slot);
        boolean localServer = client.hasSingleplayerServer();
        if (!forceExplicit && localServer && (!fromPlayer || handler instanceof CraftingMenu)
                && handler.slots.stream().noneMatch(target -> QuickContainerLock.hasCustomizedLock(handler, target))) {
            client.gameMode.handleContainerInput(
                    handler.containerId,
                    slot.index,
                    0,
                    ContainerInput.QUICK_MOVE,
                    client.player
            );
            return;
        }

        if (fromPlayer && handler instanceof CraftingMenu) {
            // 远程服的原版回退可能写进锁格，只有这个方向有锁格时才需要显式取放。
            var layout = QuickCraftMouseCraftLayout.WORKBENCH;
            int fallbackStart = fromHotbar ? layout.playerMainInventoryStart() : layout.playerHotbarStart();
            int fallbackEnd = fromHotbar ? layout.playerHotbarStart()
                    : layout.playerMainInventoryStart() + QuickCraftMouseCraftLayout.PLAYER_INVENTORY_SIZE;
            ItemStack before = slot.getItem().copy();
            if (QuickContainerLock.hasLockedSlotInRange(handler, fallbackStart, fallbackEnd) && QuickSlotTransfer
                    .tryMoveToWorkbenchGrid(client, handler, slot)) {
                ItemStack remaining = slot.getItem();
                if (remaining.isEmpty() || !handler.getCarried().isEmpty() || !ItemStack.isSameItemSameComponents(
                        before,
                        remaining
                ) || remaining.getCount() >= before.getCount()) {
                    return;
                }
            }
        }
        if (fromPlayer && handler instanceof InventoryMenu) {
            EquipmentSlot equipment = client.player.getEquipmentSlotForItem(slot.getItem());
            int equipmentSlotId = switch (equipment) {
                case HEAD -> 5;
                case CHEST -> 6;
                case LEGS -> 7;
                case FEET -> 8;
                case OFFHAND -> InventoryMenu.SHIELD_SLOT;
                default -> -1;
            };
            if (equipmentSlotId >= 0 && !handler.getSlot(equipmentSlotId).hasItem() && QuickContainerLock
                    .hasLockedSlotInRange(handler, fromHotbar ? 9 : 36, fromHotbar ? 36 : 45)) {
                Slot target = handler.getSlot(equipmentSlotId);
                QuickSlotTransfer.moveAmount(client, handler, slot, target, slot.getItem().getCount());
                return;
            }
        }
        boolean playerStorageOnly = fromPlayer && (!canMoveFromPlayerStorage(handler) || ((!localServer || forceExplicit)
                && usesPlayerStorageFallback(client, handler, slot.getItem())));
        QuickSlotTransfer.quickMove(client, handler, slot.index, target -> {
            if (!fromPlayer) {
                return isPlayerStorageSlot(target);
            }
            if (!playerStorageOnly) {
                return !isPlayerStorageSlot(target);
            }
            return fromHotbar ? isPlayerMainInventorySlot(target) : isPlayerHotbarSlot(target);
        }, !fromPlayer && !returnsInputInForwardOrder(handler, slot), forceExplicit);
    }

    private static boolean usesPlayerStorageFallback(Minecraft client, AbstractContainerMenu handler, ItemStack stack) {
        if (handler instanceof MerchantMenu) {
            return true;
        }
        if (handler instanceof StonecutterMenu) {
            return !client.level.recipeAccess().stonecutterRecipes().acceptsInput(stack);
        }
        if (handler instanceof AbstractFurnaceMenu) {
            return !QuickFillContainer.isFurnaceInputAccepted(client, handler, stack) && !QuickTransferFuelAccess
                    .isFurnaceFuel(client, stack);
        }
        if (handler instanceof BeaconMenu) {
            Slot payment = handler.getSlot(0);
            return payment.hasItem() || stack.getCount() != 1 || !payment.mayPlace(stack);
        }
        if (handler instanceof GrindstoneMenu) {
            return handler.getSlot(0).hasItem() && handler.getSlot(1).hasItem();
        }
        if (handler instanceof SmithingMenu smithing) {
            return !smithing.canMoveIntoInputSlots(stack);
        }
        int inputCount = switch (handler) {
            case CartographyTableMenu ignored -> 2;
            case LoomMenu ignored -> 3;
            case BrewingStandMenu ignored -> 5;
            default -> 0;
        };
        for (int i = 0; i < inputCount; i++) {
            if (handler.getSlot(i).mayPlace(stack)) {
                return false;
            }
        }
        return inputCount > 0;
    }

    private static boolean returnsInputInForwardOrder(AbstractContainerMenu handler, Slot slot) {
        return !isRepeatableResult(handler, slot) && (handler instanceof CraftingMenu
                || handler instanceof InventoryMenu || handler instanceof StonecutterMenu
                || handler instanceof MerchantMenu || handler instanceof LoomMenu
                || handler instanceof CartographyTableMenu || handler instanceof SmithingMenu || (slot.index < 2
                        && (handler instanceof AbstractFurnaceMenu || handler instanceof AnvilMenu
                                || handler instanceof GrindstoneMenu)));
    }

    private static boolean moveAllMatchingStacksByQuickMove(
            AbstractContainerScreen<?> screen,
            Slot hoveredSlot,
            boolean sourceFromPlayerStorage
    ) {
        ItemStack template = hoveredSlot.getItem().copy();
        if (template.isEmpty()) {
            return false;
        }

        Minecraft client = Minecraft.getInstance();
        AbstractContainerMenu handler = screen.getMenu();
        List<Slot> sourceSlots = snapshotMatchingSlots(
                handler.slots,
                hoveredSlot,
                slot -> isMatchingSourceSlot(slot, template, sourceFromPlayerStorage, client, handler)
        );
        return moveMatchingSlots(
                sourceSlots,
                slot -> isMatchingSourceSlot(slot, template, sourceFromPlayerStorage, client, handler),
                slot -> quickMoveSlot(screen, slot)
        );
    }

    private static boolean moveAllMatchingStacksToPlayerMainInventory(
            AbstractContainerScreen<?> screen,
            Slot hoveredSlot
    ) {
        ItemStack template = hoveredSlot.getItem().copy();
        if (template.isEmpty()) {
            return false;
        }

        Minecraft client = Minecraft.getInstance();
        AbstractContainerMenu handler = screen.getMenu();
        List<Slot> sourceSlots = snapshotMatchingSlots(
                handler.slots,
                hoveredSlot,
                slot -> isMatchingSourceSlot(slot, template, false, client, handler)
        );
        if (sourceSlots.isEmpty()) {
            return false;
        }
        List<Integer> targetSlotIds = getPlayerPreferredStorageSlotIds(handler);
        for (Slot sourceSlot : sourceSlots) {
            if (!hasSpaceInTargetSlots(handler, template, targetSlotIds)) {
                return true;
            }
            moveOneSourceStackToTargetSlots(screen, sourceSlot.index, template, targetSlotIds, false);
        }
        return true;
    }

    private static boolean moveHoveredSlotRetainingOne(
            AbstractContainerScreen<?> screen,
            Slot hoveredSlot,
            boolean sourceFromPlayerStorage
    ) {
        AbstractContainerMenu handler = screen.getMenu();
        if (!canMoveFromPlayerStorage(handler)) {
            return false;
        }

        ItemStack template = hoveredSlot.getItem().copy();
        if (template.isEmpty()) {
            return false;
        }

        List<Integer> targetSlotIds = sourceFromPlayerStorage ? getContainerPreferredSlotIds(handler)
                : getPlayerPreferredStorageSlotIds(handler);
        if (targetSlotIds.isEmpty()) {
            return false;
        }
        if (!hasSpaceInTargetSlots(handler, template, targetSlotIds)) {
            return false;
        }

        return moveOneSourceStackToTargetSlots(screen, hoveredSlot.index, template, targetSlotIds, true);
    }

    private static boolean moveAllMatchingPlayerStorageStacksByQuickMove(
            AbstractContainerScreen<?> screen,
            Slot hoveredSlot
    ) {
        ItemStack template = hoveredSlot.getItem().copy();
        if (template.isEmpty()) {
            return false;
        }

        boolean sourceFromHotbar = isPlayerHotbarSlot(hoveredSlot);
        Minecraft client = Minecraft.getInstance();
        AbstractContainerMenu handler = screen.getMenu();
        List<Slot> sourceSlots = snapshotMatchingSlots(
                handler.slots,
                hoveredSlot,
                slot -> isMatchingPlayerStorageSideSlot(slot, template, sourceFromHotbar, client, handler)
        );
        return moveMatchingSlots(
                sourceSlots,
                slot -> isMatchingPlayerStorageSideSlot(slot, template, sourceFromHotbar, client, handler),
                slot -> quickMoveSlot(screen, slot)
        );
    }

    private static boolean belongsToSourceRegion(Slot slot, boolean sourceFromPlayerStorage) {
        return sourceFromPlayerStorage == isPlayerStorageSlot(slot);
    }

    private static boolean belongsToPlayerStorageSide(Slot slot, boolean sourceFromHotbar) {
        return sourceFromHotbar ? isPlayerHotbarSlot(slot) : isPlayerMainInventorySlot(slot);
    }

    private static boolean isMatchingSourceSlot(
            Slot slot,
            ItemStack template,
            boolean sourceFromPlayerStorage,
            Minecraft client,
            AbstractContainerMenu handler
    ) {
        return isMatchingTransferCandidate(slot, template, client, handler) && belongsToSourceRegion(
                slot,
                sourceFromPlayerStorage
        );
    }

    private static boolean isMatchingPlayerStorageSideSlot(
            Slot slot,
            ItemStack template,
            boolean sourceFromHotbar,
            Minecraft client,
            AbstractContainerMenu handler
    ) {
        return isMatchingTransferCandidate(slot, template, client, handler) && belongsToPlayerStorageSide(
                slot,
                sourceFromHotbar
        );
    }

    private static boolean isMatchingCreativePlayerStorageSideSlot(
            Slot slot,
            ItemStack template,
            boolean sourceFromHotbar,
            Minecraft client,
            AbstractContainerMenu handler
    ) {
        return isMatchingTransferCandidate(slot, template, client, handler) && belongsToCreativePlayerStorageSide(
                slot,
                sourceFromHotbar
        );
    }

    private static boolean isMatchingTransferCandidate(
            Slot slot,
            ItemStack template,
            Minecraft client,
            AbstractContainerMenu handler
    ) {
        return client.player != null && isVisibleSlot(slot) && slot.hasItem() && !QuickContainerLock.isLockedSlot(
                handler,
                slot
        ) && slot.mayPickup(client.player) && ItemStack.isSameItemSameComponents(slot.getItem(), template);
    }

    private static List<Slot> snapshotMatchingSlots(List<Slot> slots, Slot hoveredSlot, Predicate<Slot> matcher) {
        List<Slot> matchingSlots = new ArrayList<>();
        addMatchingSlotIfNeeded(hoveredSlot, matcher, matchingSlots);

        for (Slot slot : slots) {
            if (slot == hoveredSlot) {
                continue;
            }
            addMatchingSlotIfNeeded(slot, matcher, matchingSlots);
        }

        return matchingSlots;
    }

    private static void addMatchingSlotIfNeeded(Slot slot, Predicate<Slot> matcher, List<Slot> matchingSlots) {
        if (matcher.test(slot)) {
            matchingSlots.add(slot);
        }
    }

    private static boolean moveMatchingSlots(
            List<Slot> sourceSlots,
            Predicate<Slot> stillMatches,
            Consumer<Slot> moveAction
    ) {
        if (sourceSlots.isEmpty()) {
            return false;
        }

        for (Slot slot : sourceSlots) {
            if (stillMatches.test(slot)) {
                moveAction.accept(slot);
            }
        }

        return true;
    }

    private static List<Slot> findHoveredSlotsAlongPath(
            AbstractContainerScreen<?> screen,
            double mouseX,
            double mouseY
    ) {
        if (!hasLastMousePosition) {
            Slot slot = findHoveredSlot(screen, mouseX, mouseY);
            return slot == null ? List.of() : List.of(slot);
        }

        double deltaX = mouseX - lastMouseX;
        double deltaY = mouseY - lastMouseY;
        int steps = Math.max(1, (int) (Math.max(Math.abs(deltaX), Math.abs(deltaY)) / SLIDE_SAMPLE_STEP));
        Set<Slot> slots = new LinkedHashSet<>();

        for (int i = 0; i <= steps; i++) {
            double sampleX = lastMouseX + deltaX * i / steps;
            double sampleY = lastMouseY + deltaY * i / steps;
            Slot slot = findHoveredSlot(screen, sampleX, sampleY);
            if (slot != null) {
                slots.add(slot);
            }
        }

        return new ArrayList<>(slots);
    }

    private static boolean moveOneSourceStackToTargetSlots(
            AbstractContainerScreen<?> screen,
            int sourceSlotId,
            ItemStack template,
            List<Integer> targetSlotIds,
            boolean leaveOneInSource
    ) {
        Minecraft client = Minecraft.getInstance();
        if (client.player == null || client.gameMode == null) {
            return false;
        }

        AbstractContainerMenu handler = screen.getMenu();
        if (!handler.getCarried().isEmpty()) {
            return false;
        }
        Slot sourceSlot = handler.getSlot(sourceSlotId);
        if (!isVisibleSlot(sourceSlot) || QuickContainerLock.isLockedSlot(handler, sourceSlot) || !sourceSlot.hasItem()
                || !sourceSlot.mayPickup(client.player)) {
            return false;
        }
        if (!ItemStack.isSameItemSameComponents(sourceSlot.getItem(), template)) {
            return false;
        }
        if (leaveOneInSource && !canLeaveOneInSource(handler, sourceSlot)) {
            return false;
        }
        if (leaveOneInSource && sourceSlot.getItem().getCount() <= 1) {
            return false;
        }

        clickSlot(screen, sourceSlotId, 0, ContainerInput.PICKUP);
        if (handler.getCarried().isEmpty()) {
            return false;
        }
        if (leaveOneInSource) {
            clickSlot(screen, sourceSlotId, 1, ContainerInput.PICKUP);
        }

        int cursorCountBeforeFill = handler.getCarried().getCount();
        fillCursorIntoTargetSlots(screen, targetSlotIds, false);
        fillCursorIntoTargetSlots(screen, targetSlotIds, true);
        boolean moved = handler.getCarried().getCount() < cursorCountBeforeFill;

        if (!handler.getCarried().isEmpty()) {
            clickSlot(screen, sourceSlotId, 0, ContainerInput.PICKUP);
        }
        return moved;
    }

    private static boolean moveOneSourceItemToTargetSlots(
            AbstractContainerScreen<?> screen,
            int sourceSlotId,
            ItemStack template,
            List<Integer> targetSlotIds
    ) {
        Minecraft client = Minecraft.getInstance();
        if (client.player == null || client.gameMode == null || targetSlotIds.isEmpty()) {
            return false;
        }

        AbstractContainerMenu handler = screen.getMenu();
        if (!handler.getCarried().isEmpty()) {
            return false;
        }

        Slot sourceSlot = handler.getSlot(sourceSlotId);
        if (!isMatchingTransferCandidate(sourceSlot, template, client, handler)) {
            return false;
        }

        if (QuickShulkerClickSafety.isBundlingConflict(template)) {
            int emptyTargetSlot = -1;
            for (int targetSlotId : targetSlotIds) {
                Slot targetSlot = handler.getSlot(targetSlotId);
                if (!isVisibleSlot(targetSlot) || QuickContainerLock.isLockedSlot(handler, targetSlot) || !targetSlot
                        .mayPlace(template) || (targetSlot.hasItem() && (!ItemStack.isSameItemSameComponents(
                                targetSlot.getItem(),
                                template
                        ) || targetSlot.getItem().getCount() >= targetSlot.getItem().getMaxStackSize()))) {
                    continue;
                }
                if (!targetSlot.hasItem()) {
                    emptyTargetSlot = targetSlotId;
                    break;
                }
                if (QuickShulkerClickSafety.moveExactAmountToSlot(handler, sourceSlotId, targetSlotId, 1, client) > 0) {
                    return true;
                }
            }
            if (emptyTargetSlot == -1) {
                return false;
            }
            // 空目标沿用原版单件放置，且不再尝试可能被第三方接管的其它目标。
            targetSlotIds = List.of(emptyTargetSlot);
        }

        clickSlot(screen, sourceSlotId, 1, ContainerInput.PICKUP);
        if (handler.getCarried().isEmpty()) {
            return false;
        }

        int cursorCount = handler.getCarried().getCount();
        boolean moved = false;
        for (int targetSlotId : targetSlotIds) {
            Slot targetSlot = handler.getSlot(targetSlotId);
            ItemStack cursorStack = handler.getCarried();
            if (!isVisibleSlot(targetSlot) || QuickContainerLock.isLockedSlot(handler, targetSlot) || !targetSlot
                    .mayPlace(cursorStack) || (targetSlot.hasItem() && (!ItemStack.isSameItemSameComponents(
                            targetSlot.getItem(),
                            cursorStack
                    ) || targetSlot.getItem().getCount() >= targetSlot.getItem().getMaxStackSize()))) {
                continue;
            }

            clickSlot(screen, targetSlotId, 1, ContainerInput.PICKUP);
            if (handler.getCarried().isEmpty() || handler.getCarried().getCount() < cursorCount) {
                moved = true;
                break;
            }
        }

        if (!handler.getCarried().isEmpty()) {
            clickSlot(screen, sourceSlotId, 0, ContainerInput.PICKUP);
        }
        return moved;
    }

    private static void fillCursorIntoTargetSlots(
            AbstractContainerScreen<?> screen,
            List<Integer> targetSlotIds,
            boolean emptySlotsOnly
    ) {
        AbstractContainerMenu handler = screen.getMenu();
        for (int targetSlotId : targetSlotIds) {
            ItemStack cursorStack = handler.getCarried();
            if (cursorStack.isEmpty()) {
                return;
            }

            Slot targetSlot = handler.getSlot(targetSlotId);
            if (!isVisibleSlot(targetSlot) || QuickContainerLock.isLockedSlot(handler, targetSlot) || !targetSlot
                    .mayPlace(cursorStack)) {
                continue;
            }

            if (emptySlotsOnly) {
                if (targetSlot.hasItem()) {
                    continue;
                }
            } else {
                if (!targetSlot.hasItem()) {
                    continue;
                }
                if (!ItemStack.isSameItemSameComponents(targetSlot.getItem(), cursorStack)) {
                    continue;
                }
                if (targetSlot.getItem().getCount() >= targetSlot.getItem().getMaxStackSize()) {
                    continue;
                }
            }

            clickSlot(screen, targetSlotId, 0, ContainerInput.PICKUP);
        }
    }

    private static boolean hasSpaceInTargetSlots(
            AbstractContainerMenu handler,
            ItemStack template,
            List<Integer> targetSlotIds
    ) {
        for (int targetSlotId : targetSlotIds) {
            Slot targetSlot = handler.getSlot(targetSlotId);
            if (!isVisibleSlot(targetSlot) || QuickContainerLock.isLockedSlot(handler, targetSlot) || !targetSlot
                    .mayPlace(template)) {
                continue;
            }
            if (!targetSlot.hasItem()) {
                return true;
            }
            if (ItemStack.isSameItemSameComponents(targetSlot.getItem(), template) && targetSlot.getItem()
                    .getCount() < targetSlot.getItem().getMaxStackSize()) {
                return true;
            }
        }
        return false;
    }

    // 只对能放回同类物品的普通槽位保留 1 个，避免影响产物槽等特殊槽位。
    private static boolean canLeaveOneInSource(AbstractContainerMenu handler, Slot sourceSlot) {
        ItemStack stack = sourceSlot.getItem();
        return handler.getCarried().isEmpty() && sourceSlot.hasItem() && !QuickContainerLock.isLockedSlot(
                handler,
                sourceSlot
        ) && !stack.isEmpty() && stack.getMaxStackSize() > 1 && sourceSlot.mayPlace(stack);
    }

    private static List<Integer> getContainerPreferredSlotIds(AbstractContainerMenu handler) {
        List<Slot> targetSlots = new ArrayList<>();
        for (Slot slot : handler.slots) {
            if (!isVisibleSlot(slot) || isPlayerStorageSlot(slot) || QuickContainerLock.isLockedSlot(handler, slot)) {
                continue;
            }
            targetSlots.add(slot);
        }

        targetSlots.sort(
                Comparator.comparingInt((Slot slot) -> slot.y).thenComparingInt(slot -> slot.x).thenComparingInt(
                        slot -> slot.index
                )
        );

        return targetSlots.stream().map(slot -> slot.index).toList();
    }

    private static List<Integer> getPlayerPreferredStorageSlotIds(AbstractContainerMenu handler) {
        if (handler instanceof ChestMenu) {
            // 与普通箱子原版 Shift 取出的槽位顺序一致。
            return handler.slots.reversed().stream().filter(
                    slot -> isPlayerStorageSlot(slot) && isVisibleSlot(slot) && !QuickContainerLock.isLockedSlot(
                            handler,
                            slot
                    )
            ).map(slot -> slot.index).toList();
        }
        List<Integer> targetSlotIds = new ArrayList<>(36);
        targetSlotIds.addAll(getPlayerStorageSlotIdsByRange(handler, 9, 35));
        targetSlotIds.addAll(getPlayerStorageSlotIdsByRange(handler, 0, 8));
        return targetSlotIds;
    }

    private static List<Integer> getOtherInventoryTargetSlotIds(AbstractContainerMenu handler, Slot sourceSlot) {
        if (!canMoveFromPlayerStorage(handler)) {
            return List.of();
        }

        return isPlayerStorageSlot(sourceSlot) ? getContainerPreferredSlotIds(handler)
                : getPlayerPreferredStorageSlotIds(handler);
    }

    private static List<Integer> getPreferredTargetSlotIds(AbstractContainerMenu handler, Slot preferredSlot) {
        List<Integer> targetSlotIds = new ArrayList<>(
                isPlayerStorageSlot(preferredSlot) ? getPlayerPreferredStorageSlotIds(handler)
                        : getContainerPreferredSlotIds(handler)
        );
        targetSlotIds.remove(Integer.valueOf(preferredSlot.index));
        targetSlotIds.add(0, preferredSlot.index);
        return targetSlotIds;
    }

    private static List<Integer> getPlayerStorageSlotIdsByRange(
            AbstractContainerMenu handler,
            int minInventoryIndex,
            int maxInventoryIndex
    ) {
        List<Slot> targetSlots = new ArrayList<>();
        for (Slot slot : handler.slots) {
            if (!isVisibleSlot(slot) || !isPlayerStorageSlotInRange(slot, minInventoryIndex, maxInventoryIndex)
                    || QuickContainerLock.isLockedSlot(handler, slot)) {
                continue;
            }
            targetSlots.add(slot);
        }

        targetSlots.sort(
                Comparator.comparingInt((Slot slot) -> slot.y).thenComparingInt(slot -> slot.x).thenComparingInt(
                        slot -> slot.index
                )
        );

        return targetSlots.stream().map(slot -> slot.index).toList();
    }

    private static void clickSlot(
            AbstractContainerScreen<?> screen,
            int slotId,
            int button,
            ContainerInput actionType
    ) {
        Minecraft client = Minecraft.getInstance();
        if (client.player == null || client.gameMode == null) {
            return;
        }

        client.gameMode.handleContainerInput(screen.getMenu().containerId, slotId, button, actionType, client.player);
    }

    private static boolean isPlayerStorageSlot(Slot slot) {
        if (!(slot.container instanceof Inventory)) {
            return false;
        }

        int inventoryIndex = slot.getContainerSlot();
        return inventoryIndex >= 0 && inventoryIndex <= 35;
    }

    private static boolean isPlayerStorageSlotInRange(Slot slot, int minInventoryIndex, int maxInventoryIndex) {
        if (!(slot.container instanceof Inventory)) {
            return false;
        }

        int inventoryIndex = slot.getContainerSlot();
        return inventoryIndex >= minInventoryIndex && inventoryIndex <= maxInventoryIndex;
    }

    private static boolean isPlayerMainInventorySlot(Slot slot) {
        return isPlayerStorageSlotInRange(slot, 9, 35);
    }

    private static boolean isPlayerHotbarSlot(Slot slot) {
        return isPlayerStorageSlotInRange(slot, 0, 8);
    }

    private static boolean canMoveFromPlayerStorage(AbstractContainerMenu handler) {
        // 玩家自身 2x2 和工作台 3x3 都不算“目标容器”，不能按背包 -> 容器处理。
        return !(handler instanceof InventoryMenu) && !(handler instanceof CraftingMenu);
    }

    private static Slot findHoveredSlot(AbstractContainerScreen<?> screen, double mouseX, double mouseY) {
        HandledScreenAccessor accessor = (HandledScreenAccessor) screen;
        int guiLeft = accessor.quickcraft$getGuiLeft();
        int guiTop = accessor.quickcraft$getGuiTop();

        for (Slot slot : screen.getMenu().slots) {
            if (!isVisibleSlot(slot)) {
                continue;
            }
            if (isMouseOverSlot(slot, guiLeft, guiTop, mouseX, mouseY)) {
                return slot;
            }
        }

        return null;
    }

    private static boolean isTextInputFocused(AbstractContainerScreen<?> screen) {
        GuiEventListener focused = screen.getFocused();
        return focused instanceof EditBox;
    }

    private static boolean isVisibleSlot(Slot slot) {
        return slot.isActive() && slot.x >= 0 && slot.y >= 0;
    }

    private static boolean isMouseOverSlot(Slot slot, int guiLeft, int guiTop, double mouseX, double mouseY) {
        int slotLeft = guiLeft + slot.x;
        int slotTop = guiTop + slot.y;
        return mouseX >= slotLeft && mouseX < slotLeft + SLOT_SIZE && mouseY >= slotTop && mouseY < slotTop + SLOT_SIZE;
    }

    private static double getMouseX(Minecraft client) {
        return client.mouseHandler.getScaledXPos(client.getWindow());
    }

    private static double getMouseY(Minecraft client) {
        return client.mouseHandler.getScaledYPos(client.getWindow());
    }

    private enum TransferMode {
        NONE, MATCHING, MATCHING_RETAIN_ONE, SLOT
    }

    private record SlotKey(AbstractContainerMenu handler, int slotId) {
    }
}
