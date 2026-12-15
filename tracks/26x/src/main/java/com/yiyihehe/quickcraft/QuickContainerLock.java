package com.yiyihehe.quickcraft;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.InputConstants;
import com.yiyihehe.quickcraft.compat.QuickLargeBarrel;
import com.yiyihehe.quickcraft.config.QuickCraftConfigs;
import com.yiyihehe.quickcraft.crafting.QuickCraftRecipeLockAccess;
import com.yiyihehe.quickcraft.mixin.CreativeSlotAccessor;
import com.yiyihehe.quickcraft.render.QuickCrossBoxSortStatus;
import com.yiyihehe.quickcraft.sort.QuickCrossBoxSortSessions;
import fi.dy.masa.malilib.event.InputEventHandler;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.AbstractFurnaceMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.ShulkerBoxMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.display.RecipeDisplayId;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.EnderChestBlock;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.phys.BlockHitResult;

import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * 容器锁：
 * - 对指定箱子记录一个客户端侧“锁定”状态
 * - 槽位锁分为玩家背包全局锁和容器内部锁两类
 * - 只隐藏锁按钮时，不清除已经记录的锁状态
 */
public final class QuickContainerLock implements ClientModInitializer {
    private static final int OPEN_TIMEOUT_TICKS = 20;
    private static final int SLOT_SIZE = 18;
    private static final int SLOT_LOCK_WIDTH = 8;
    private static final int SLOT_LOCK_HEIGHT = 9;
    private static final int SLOT_LOCK_TEXTURE_WIDTH = 28;
    private static final int SLOT_LOCK_TEXTURE_HEIGHT = 30;
    private static final int SLOT_LOCK_X_OFFSET = 10;
    private static final int SLOT_LOCK_Y_OFFSET = -3;
    private static final int PLAYER_STORAGE_SLOT_COUNT = 36;
    private static final int HOTBAR_SLOT_COUNT = 9;
    private static final int INVALID_LOCK_SLOT = -1;
    private static final int LEFT_PICKUP_BUTTON = 0;
    private static final int AUTO_ELYTRA_CALLER_NONE = 0;
    private static final int AUTO_ELYTRA_CALLER_TWEAKEROO = 1;
    private static final int AUTO_ELYTRA_CALLER_OMMC = 2;
    private static final int AUTO_ELYTRA_SESSION_CLICK_COUNT = 3;
    private static final int AUTO_ELYTRA_LINGER_TICKS = 2;
    private static final String PLAYER_CONTAINER_KEY = "player_inventory";
    private static final String ENDER_CHEST_KEY = "ender_chest";
    private static final String QUICK_SHULKER_CONTAINER_KEY_PREFIX = "quickshulker:";
    private static final String TWEAKEROO_ELYTRA_SWAP_CLASS = "fi.dy.masa.tweakeroo.util.InventoryUtils";
    private static final String TWEAKEROO_ELYTRA_SWAP_METHOD = "swapElytraAndChestPlate";
    private static final String TWEAKEROO_EQUIP_BEST_ELYTRA_METHOD = "equipBestElytra";
    private static final String TWEAKEROO_SWAP_ITEM_TO_EQUIPMENT_SLOT_METHOD = "swapItemToEquipmentSlot";
    private static final String TWEAKEROO_SWAP_SLOTS_METHOD = "swapSlots";
    private static final String OMMC_ELYTRA_SWAP_CLASS =
            "com.plusls.ommc.feature.autoSwitchElytra.AutoSwitchElytraUtil";
    private static final String OMMC_ELYTRA_SWAP_METHOD = "autoSwitch";
    private static final Identifier SLOT_LOCK_TEXTURE = Identifier.fromNamespaceAndPath(
            "quickcraft",
            "textures/gui/slot_lock.png"
    );

    private static final ThreadLocal<QuickSlotLockAction> ACTION = new ThreadLocal<>();
    private static final ThreadLocal<Integer> HAND_RESTOCK_TARGET = new ThreadLocal<>();
    private static final SlotRule DEFAULT_SLOT_RULE = new SlotRule(Set.of(QuickSlotLockAction.AUTO_ELYTRA), Set.of(), true);
    private static final Map<SlotKey, SlotRule> SLOT_RULES = new HashMap<>();
    private static QuickSlotLockPanel slotLockPanel;
    private static final Set<Integer> EDITOR_PRESSED_BUTTONS = new HashSet<>();

    private static final Set<String> LOCKED_CONTAINERS = new HashSet<>();
    private static final Set<String> MIGRATED_DOUBLE_CHESTS = new HashSet<>();
    private static final Set<Integer> LOCKED_PLAYER_SLOTS = new HashSet<>();
    private static final Map<String, Set<Integer>> LOCKED_CONTAINER_SLOTS = new HashMap<>();
    private static final Map<AbstractContainerMenu, String> HANDLER_CONTAINER_KEYS = new WeakHashMap<>();
    private static AbstractContainerScreen<?> slotLockDragScreen;
    private static final Set<Slot> DRAGGED_LOCK_SLOTS = new HashSet<>();
    private static boolean lastUseDown;
    private static int pendingTicks;
    private static String pendingContainerKey;
    private static BlockPos pendingBlockPos;
    private static Level pendingBlockWorld;
    private static boolean pendingShulkerBoxOpen;
    private static AbstractContainerMenu pendingSourceHandler;
    private static AbstractContainerMenu currentScreenHandler;
    private static String currentScreenContainerKey;
    private static ManualSlotClick pendingManualClick;
    private static Boolean manualSlotTakePermission;
    private static boolean bypassPlayerSlotLocks;
    private static int scopedPlayerSlotLockBypassDepth;
    private static final Set<Integer> activeAutoElytraPlayerSlots = new HashSet<>();
    private static final Set<Integer> pendingAutoElytraPlayerSlots = new HashSet<>();
    private static int activeAutoElytraHotbarIndex = INVALID_LOCK_SLOT;
    private static int pendingAutoElytraCaller = AUTO_ELYTRA_CALLER_NONE;
    private static int pendingAutoElytraButton = INVALID_LOCK_SLOT;
    private static int pendingAutoElytraRemainingClicks;
    private static ContainerInput pendingAutoElytraActionType;
    private static final Set<Integer> lingeringAutoElytraPlayerSlots = new HashSet<>();
    private static int lingeringAutoElytraHotbarIndex = INVALID_LOCK_SLOT;
    private static int lingeringAutoElytraTicks;

    @Override
    public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(this::onClientTick);
        InputEventHandler.getInputManager().registerMouseInputHandler(new QuickContainerLockInput());
    }

    private void onClientTick(Minecraft client) {
        tickLingeringAutoElytraSession();
        if (slotLockPanel != null && slotLockPanel.screen() != QuickClientScreenAccess.currentScreen(client)) {
            slotLockPanel = null;
        }
        QuickPersistentState.onClientTick(client);
        validateSlotLockDrag(client);
        handleUseAttempt(client);
        processPendingOpen(client);
        clearCurrentScreenKeyIfNeeded(client);
    }

    public static void runForAction(QuickSlotLockAction action, Runnable task) {
        callForAction(action, () -> {
            task.run();
            return null;
        });
    }

    public static <T> T callForAction(QuickSlotLockAction action, Supplier<T> task) {
        QuickSlotLockAction previous = ACTION.get();
        ACTION.set(action);
        try {
            return task.get();
        } finally {
            if (previous == null) {
                ACTION.remove();
            } else {
                ACTION.set(previous);
            }
        }
    }

    public static <T> T callForHandRestock(int target, Supplier<T> task) {
        Integer previous = HAND_RESTOCK_TARGET.get();
        HAND_RESTOCK_TARGET.set(target);
        try {
            return callForAction(QuickSlotLockAction.HAND_RESTOCK, task);
        } finally {
            if (previous == null) {
                HAND_RESTOCK_TARGET.remove();
            } else {
                HAND_RESTOCK_TARGET.set(previous);
            }
        }
    }

    public static boolean hasCustomizedLock(AbstractContainerMenu handler, Slot slot) {
        return activeSlotRule(handler, slot) != null && isLockedSlot(handler, slot);
    }

    private static boolean blocksPlayerAction(SlotRule rule, int index) {
        if (rule != null && ACTION.get() == QuickSlotLockAction.HAND_RESTOCK
                && Integer.valueOf(index).equals(HAND_RESTOCK_TARGET.get())) {
            return !rule.allowed().contains(QuickSlotLockAction.HAND_RESTOCK_RECEIVE);
        }
        return blocksAction(rule);
    }

    public static boolean blocksShulkerAccess(AbstractContainerMenu handler, Slot slot) {
        return playerSlotRule(slot.getContainerSlot()) == null
                ? isLockedSlot(handler, slot) : blocksConfiguredShulkerAccess(slot.getContainerSlot());
    }

    public static boolean blocksConfiguredShulkerAccess(int index) {
        SlotRule rule = playerSlotRule(index);
        return rule != null && (ACTION.get() == null || !rule.contentsAllowed().contains(ACTION.get()));
    }

    public static void rememberInventoryShulkerMenu(AbstractContainerMenu menu, int index) {
        rememberHandlerKey(menu, QUICK_SHULKER_CONTAINER_KEY_PREFIX + index);
    }

    public static boolean hasProtectedShulkerSlots(int inventoryIndex) {
        String key = QUICK_SHULKER_CONTAINER_KEY_PREFIX + inventoryIndex;
        if (LOCKED_CONTAINERS.contains(key)) {
            return true;
        }
        Set<Integer> slots = LOCKED_CONTAINER_SLOTS.get(key);
        return slots != null && slots.stream().anyMatch(index -> isContainerSlotLocked(key, index));
    }

    private record SlotKey(String container, int index) {
    }

    private record SlotRule(
            Set<QuickSlotLockAction> allowed,
            Set<QuickSlotLockAction> contentsAllowed,
            boolean inheritManual
    ) {
        boolean permits(QuickSlotLockAction action) {
            return action == QuickSlotLockAction.MANUAL && inheritManual
                    ? QuickCraftConfigs.areManualLockedSlotInteractionsAllowed() : allowed.contains(action);
        }
    }

    private static SlotRule playerSlotRule(int index) {
        return LOCKED_PLAYER_SLOTS.contains(index) ? SLOT_RULES.get(new SlotKey(PLAYER_CONTAINER_KEY, index)) : null;
    }

    private static SlotRule activeSlotRule(AbstractContainerMenu handler, Slot slot) {
        if (slot == null) {
            return null;
        }
        slot = unwrapCreativeSlot(slot);
        if (isPlayerStorageSlot(slot)) {
            return playerSlotRule(slot.getContainerSlot());
        }
        String key = getContainerKey(handler);
        int index = getContainerSlotLockIndex(handler, slot);
        Set<Integer> locked = LOCKED_CONTAINER_SLOTS.get(key);
        return locked != null && locked.contains(index) ? SLOT_RULES.get(new SlotKey(key, index)) : null;
    }

    private static boolean blocksAction(SlotRule rule) {
        QuickSlotLockAction action = ACTION.get();
        return rule == null || action == null || !rule.permits(action);
    }

    public static boolean blocksHotbarInput(int index, QuickSlotLockAction action) {
        if (!LOCKED_PLAYER_SLOTS.contains(index)) {
            return false;
        }
        SlotRule rule = playerSlotRule(index);
        return rule == null
                ? action != QuickSlotLockAction.MANUAL || !QuickCraftConfigs.areManualLockedSlotInteractionsAllowed()
                : !rule.permits(action);
    }

    public static boolean blocksFeatureSlot(Slot slot, QuickSlotLockAction action) {
        return callForAction(action, () -> isLockedSlot(slot));
    }

    public static boolean blocksFeatureSlot(AbstractContainerMenu handler, int slot, QuickSlotLockAction action) {
        return callForAction(action, () -> isLockedSlot(handler, slot));
    }

    public static boolean blocksTradePayment(AbstractContainerMenu handler, Slot slot) {
        return callForAction(ACTION.get() == null ? QuickSlotLockAction.VANILLA_TRADE : ACTION.get(),
                () -> isLockedSlot(handler, slot));
    }

    public static boolean handleSlotLockEditorHotkey(Minecraft client) {
        return QuickClientScreenAccess.currentScreen(client) instanceof AbstractContainerScreen<?> screen
                && openSlotLockPanel(screen, getMouseX(client), getMouseY(client));
    }

    public static boolean handleSlotLockEditorButton(Minecraft client, int button, boolean pressed) {
        if (!pressed) {
            if (!EDITOR_PRESSED_BUTTONS.remove(button)) {
                return false;
            }
            if (button == InputConstants.MOUSE_BUTTON_LEFT && slotLockPanel != null) {
                slotLockPanel.endScrollDrag();
            }
            return true;
        }
        if (!(QuickClientScreenAccess.currentScreen(client) instanceof AbstractContainerScreen<?> screen)) {
            return false;
        }
        double x = getMouseX(client);
        double y = getMouseY(client);
        if (hasSlotLockPanel(screen)) {
            if (!slotLockPanel.contains(x, y)) {
                slotLockPanel = null;
                return false;
            }
            EDITOR_PRESSED_BUTTONS.add(button);
            if (button == InputConstants.MOUSE_BUTTON_LEFT) {
                slotLockPanel.click(x, y);
            }
            return true;
        }
        return false;
    }

    public static boolean handleSlotLockEditorMove(Minecraft client, double y) {
        return hasSlotLockPanel(QuickClientScreenAccess.currentScreen(client)) && slotLockPanel.dragScroll(y);
    }

    private static boolean openSlotLockPanel(AbstractContainerScreen<?> screen, double mouseX, double mouseY) {
        if (!shouldShowSlotLocks(screen)) {
            return false;
        }
        bindCurrentScreen(screen);
        AbstractContainerMenu handler = screen.getMenu();
        int left = getGuiLeft(screen);
        int top = getGuiTop(screen);
        for (Slot slot : handler.slots) {
            if (!isLockableSlot(screen, slot) || !isLockedSlot(handler, slot)
                    || !isMouseOverSlotLock(slot, left, top, mouseX, mouseY)) {
                continue;
            }
            if (hasSlotLockPanel(screen)) {
                return true;
            }
            Slot effective = unwrapCreativeSlot(slot);
            boolean playerSlot = isPlayerStorageSlot(effective);
            String key = playerSlot ? PLAYER_CONTAINER_KEY : getCurrentScreenContainerKey(screen);
            if (key == null) {
                continue;
            }
            int index = playerSlot ? effective.getContainerSlot() : getContainerSlotLockIndex(handler, effective);
            SlotKey slotKey = new SlotKey(key, index);
            SlotRule stored = SLOT_RULES.getOrDefault(slotKey, DEFAULT_SLOT_RULE);
            EnumSet<QuickSlotLockAction> allowed = EnumSet.noneOf(QuickSlotLockAction.class);
            EnumSet<QuickSlotLockAction> contents = EnumSet.noneOf(QuickSlotLockAction.class);
            allowed.addAll(stored.allowed());
            contents.addAll(stored.contentsAllowed());
            boolean inheritManual = stored.inheritManual();
            boolean initiallyAllowed = inheritManual ? QuickCraftConfigs.areManualLockedSlotInteractionsAllowed()
                    : allowed.contains(QuickSlotLockAction.MANUAL);
            if (initiallyAllowed) {
                allowed.add(QuickSlotLockAction.MANUAL);
            } else {
                allowed.remove(QuickSlotLockAction.MANUAL);
            }
            clearSlotLockDrag();
            slotLockPanel = new QuickSlotLockPanel(screen, left + slot.x, top + slot.y, allowed, contents,
                    playerSlot && isShulkerBoxItem(effective.getItem()), () -> {
                        if (playerSlot) {
                            LOCKED_PLAYER_SLOTS.add(index);
                        } else {
                            LOCKED_CONTAINER_SLOTS.computeIfAbsent(key, ignored -> new HashSet<>()).add(index);
                        }
                        boolean keepInherited = inheritManual
                                && allowed.contains(QuickSlotLockAction.MANUAL) == initiallyAllowed;
                        SLOT_RULES.put(slotKey, new SlotRule(Set.copyOf(allowed), Set.copyOf(contents), keepInherited));
                        QuickPersistentState.saveCurrentProfileState();
                    });
            return true;
        }
        return false;
    }

    public static boolean hasSlotLockPanel(Object screen) {
        return slotLockPanel != null && slotLockPanel.screen() == screen;
    }

    public static boolean handleSlotLockEditorKey(Object screen, boolean escape) {
        if (!hasSlotLockPanel(screen)) {
            return false;
        }
        if (escape) {
            slotLockPanel = null;
        }
        return true;
    }

    public static boolean handleSlotLockEditorScroll(Minecraft client, double amount) {
        if (!hasSlotLockPanel(QuickClientScreenAccess.currentScreen(client)) || !slotLockPanel.contains(getMouseX(client), getMouseY(client))) {
            return false;
        }
        slotLockPanel.scroll(amount);
        return true;
    }

    public static boolean shouldShowLockButton(AbstractContainerScreen<?> screen) {
        return QuickCraftConfigs.isContainerLockButtonVisible() && !(screen instanceof CreativeModeInventoryScreen)
                && isLockButtonSupportedHandler(screen.getMenu()) && getCurrentScreenContainerKey(screen) != null;
    }

    public static boolean shouldShowSlotLocks(AbstractContainerScreen<?> screen) {
        return QuickCraftConfigs.isSlotLockOverlayVisible() && hasAnyLockableSlot(screen);
    }

    public static void bindCurrentScreen(AbstractContainerScreen<?> screen) {
        Minecraft client = Minecraft.getInstance();
        if (client == null || getCurrentScreen(client) != screen) {
            return;
        }

        AbstractContainerMenu handler = screen.getMenu();
        if (isCreativePlayerInventoryScreen(screen) || handler instanceof InventoryMenu) {
            setCurrentScreenHandler(handler, PLAYER_CONTAINER_KEY);
            // 开盒响应到达前来源背包仍会渲染，不能清掉这次 QuickShulker 绑定。
            if (handler != pendingSourceHandler) {
                clearPendingContainerOpen();
            }
            return;
        }

        if (isPendingContainerScreen(screen)) {
            bindPendingContainer(client, handler);
            return;
        }

        // 使用手持的末影箱时，会绕过 QuickShulker 自定义的打开请求。
        String key = HANDLER_CONTAINER_KEYS.get(handler);
        if (key == null && isEnderChestScreen(screen)) {
            bindEnderChestScreen(screen);
            return;
        }
        setCurrentScreenHandler(handler, key);
    }

    public static void prepareQuickShulkerOpen(int handlerSlotId) {
        clearPendingContainerOpen();
        Minecraft client = Minecraft.getInstance();
        if (client.player == null) {
            return;
        }

        AbstractContainerMenu handler = getCurrentScreen(client) instanceof CreativeModeInventoryScreen
                ? client.player.inventoryMenu
                : client.player.containerMenu;
        Slot slot = getSlot(handler, handlerSlotId);
        if (slot == null || slot.container != client.player.getInventory() || (!isPlayerStorageSlot(slot) && slot
                .getContainerSlot() != Inventory.SLOT_OFFHAND)) {
            return;
        }

        AbstractContainerMenu sourceHandler = getCurrentScreen(client) instanceof AbstractContainerScreen<?> screen
                ? screen.getMenu()
                : handler;
        prepareQuickShulkerOpen(slot.getItem(), slot.getContainerSlot(), sourceHandler);
    }

    public static void prepareQuickShulkerHandOpen(Player player, InteractionHand hand) {
        Minecraft client = Minecraft.getInstance();
        if (client.player != player || getCurrentScreen(client) != null) {
            return;
        }
        clearPendingContainerOpen();
        int slot = hand == InteractionHand.MAIN_HAND ? player.getInventory().getSelectedSlot() : Inventory.SLOT_OFFHAND;
        prepareQuickShulkerOpen(player.getItemInHand(hand), slot, player.containerMenu);
    }

    private static void prepareQuickShulkerOpen(ItemStack stack, int slot, AbstractContainerMenu sourceHandler) {
        boolean box = isShulkerBoxItem(stack);
        if (!box && !stack.is(Items.ENDER_CHEST)) {
            return;
        }
        QuickBackgroundContainerOpen.INSTANCE.clear();
        pendingShulkerBoxOpen = box;
        pendingContainerKey = box ? QUICK_SHULKER_CONTAINER_KEY_PREFIX + slot : ENDER_CHEST_KEY;
        pendingSourceHandler = sourceHandler;
    }

    static boolean openInventoryShulkerForTool(double mouseX, double mouseY) {
        Minecraft client = Minecraft.getInstance();
        if (client.player == null || !(getCurrentScreen(client) instanceof AbstractContainerScreen<?> screen)) {
            return false;
        }
        for (Slot slot : screen.getMenu().slots) {
            Slot effectiveSlot = unwrapCreativeSlot(slot);
            if (slot.isActive() && slot.x >= 0 && slot.y >= 0 && isPlayerStorageSlot(effectiveSlot) && isMouseOverSlot(
                    slot,
                    getGuiLeft(screen),
                    getGuiTop(screen),
                    mouseX,
                    mouseY
            ) && isShulkerBoxItem(effectiveSlot.getItem()) && effectiveSlot.getItem().getCount() == 1) {
                return QuickInventoryShulkerTools.tryOpen(screen, effectiveSlot);
            }
        }
        return false;
    }

    public static void bindInventoryShulkerScreen(AbstractContainerScreen<?> screen, int inventorySlot) {
        setCurrentScreenHandler(screen.getMenu(), QUICK_SHULKER_CONTAINER_KEY_PREFIX + inventorySlot);
        clearPendingContainerOpen();
    }

    public static boolean isInventoryShulkerScreen(AbstractContainerScreen<?> screen) {
        if (!(screen.getMenu() instanceof ShulkerBoxMenu)) {
            return false;
        }
        // 首帧可能早于锁格来源绑定，开盒请求此时仍在等待归属。
        if (pendingShulkerBoxOpen && isPendingContainerScreen(screen)) {
            return true;
        }
        String key = getCurrentScreenContainerKey(screen);
        return key != null && key.startsWith(QUICK_SHULKER_CONTAINER_KEY_PREFIX);
    }

    static int getInventoryShulkerSlot(AbstractContainerScreen<?> screen) {
        String key = getCurrentScreenContainerKey(screen);
        return key != null && key.startsWith(QUICK_SHULKER_CONTAINER_KEY_PREFIX) ? Integer.parseInt(
                key.substring(QUICK_SHULKER_CONTAINER_KEY_PREFIX.length())
        ) : -1;
    }

    public static boolean isEnderChestScreen(AbstractContainerScreen<?> screen) {
        return screen.getMenu() instanceof ChestMenu chest && chest.getRowCount() == 3 && Component.translatable(
                "container.enderchest"
        ).equals(screen.getTitle());
    }

    public static void bindEnderChestScreen(AbstractContainerScreen<?> screen) {
        setCurrentScreenHandler(screen.getMenu(), ENDER_CHEST_KEY);
        clearPendingContainerOpen();
    }

    public static void bindSameContainerScreen(AbstractContainerMenu handler, AbstractContainerMenu originalHandler) {
        setCurrentScreenHandler(handler, getContainerKey(originalHandler));
    }

    public static void toggleCurrentScreenLock(Minecraft client, AbstractContainerScreen<?> screen) {
        String key = getCurrentScreenContainerKey(screen);
        if (key == null) {
            return;
        }

        toggleLock(client, key);
    }

    public static void togglePlayerInventoryLock(Minecraft client) {
        toggleLock(client, PLAYER_CONTAINER_KEY);
    }

    public static boolean isInventoryShulkerLocked(int inventorySlot) {
        return LOCKED_CONTAINERS.contains(QUICK_SHULKER_CONTAINER_KEY_PREFIX + inventorySlot);
    }

    public static int inventoryShulkerLockedCells(int inventorySlot) {
        String key = QUICK_SHULKER_CONTAINER_KEY_PREFIX + inventorySlot;
        Set<Integer> slots = LOCKED_CONTAINER_SLOTS.get(key);
        if (slots == null) {
            return 0;
        }
        int mask = 0;
        for (int cell : slots) {
            if (cell >= 0 && cell < 27 && isContainerSlotLocked(key, cell)) {
                mask |= 1 << cell;
            }
        }
        return mask;
    }

    public static boolean isInventoryShulkerSlotLocked(int inventorySlot, int boxSlot) {
        return isContainerSlotLocked(QUICK_SHULKER_CONTAINER_KEY_PREFIX + inventorySlot, boxSlot);
    }

    public static boolean isEnderChestLocked() {
        return LOCKED_CONTAINERS.contains(ENDER_CHEST_KEY);
    }

    public static boolean isEnderChestSlotLocked(int slot) {
        return isContainerSlotLocked(ENDER_CHEST_KEY, slot);
    }

    public static boolean isPlayerInventoryLocked() {
        return LOCKED_CONTAINERS.contains(PLAYER_CONTAINER_KEY);
    }

    private static void toggleLock(Minecraft client, String key) {
        if (!LOCKED_CONTAINERS.add(key)) {
            LOCKED_CONTAINERS.remove(key);
            QuickPersistentState.saveCurrentProfileState();
            return;
        }

        QuickPersistentState.saveCurrentProfileState();
    }

    public static boolean isCurrentScreenLocked(AbstractContainerScreen<?> screen) {
        String key = getCurrentScreenContainerKey(screen);
        return key != null && LOCKED_CONTAINERS.contains(key);
    }

    public static boolean handleLockedAutomationAttempt(
            Minecraft client,
            AbstractContainerScreen<?> screen,
            Component actionName
    ) {
        if (!isCurrentScreenLocked(screen)) {
            return false;
        }

        sendStatusMessage(client, Component.translatable("quickcraft.message.container_lock.blocked", actionName));
        return true;
    }

    public static boolean handleLockedSortAttempt(Minecraft client, AbstractContainerScreen<?> screen) {
        return handleLockedAutomationAttempt(client, screen, Component.translatable("quickcraft.action.sort"));
    }

    public static boolean handleLockedPlayerInventorySortAttempt(Minecraft client) {
        return handleLockedPlayerInventoryAutomationAttempt(client, Component.translatable("quickcraft.action.sort"));
    }

    static boolean handleLockedPlayerInventoryAutomationAttempt(Minecraft client, Component actionName) {
        if (!isPlayerInventoryLocked()) {
            return false;
        }

        sendStatusMessage(client, Component.translatable("quickcraft.message.container_lock.blocked", actionName));
        return true;
    }

    public static boolean handleSlotLockClick(
            AbstractContainerScreen<?> screen,
            double mouseX,
            double mouseY,
            int guiLeft,
            int guiTop
    ) {
        if (!shouldShowSlotLocks(screen)) {
            return false;
        }

        for (Slot slot : screen.getMenu().slots) {
            if (!isLockableSlot(screen, slot) || !isMouseOverSlotLock(slot, guiLeft, guiTop, mouseX, mouseY)) {
                continue;
            }

            toggleSlotLock(screen, slot);
            return true;
        }

        return false;
    }

    public static boolean handleSlotLockHotkey(Minecraft client) {
        if (!(getCurrentScreen(client) instanceof AbstractContainerScreen<?> screen)) {
            return false;
        }
        bindCurrentScreen(screen);

        double mouseX = getMouseX(client);
        double mouseY = getMouseY(client);
        return handleSlotLockHotkey(screen, mouseX, mouseY, getGuiLeft(screen), getGuiTop(screen));
    }

    public static boolean handleSlotLockHotkey(
            AbstractContainerScreen<?> screen,
            double mouseX,
            double mouseY,
            int guiLeft,
            int guiTop
    ) {
        clearSlotLockDrag();
        if (!hasAnyLockableSlot(screen)) {
            return false;
        }

        slotLockDragScreen = screen;
        toggleHoveredSlotLock(screen, mouseX, mouseY, guiLeft, guiTop);
        return true;
    }

    public static void handleSlotLockDrag(Minecraft client, double mouseX, double mouseY) {
        if (validateSlotLockDrag(client)) {
            toggleHoveredSlotLock(
                    slotLockDragScreen,
                    mouseX,
                    mouseY,
                    getGuiLeft(slotLockDragScreen),
                    getGuiTop(slotLockDragScreen)
            );
        }
    }

    private static boolean validateSlotLockDrag(Minecraft client) {
        if (slotLockDragScreen == null) {
            return false;
        }
        if (getCurrentScreen(client) != slotLockDragScreen || !QuickCraftKeyBindings.isHotkeyDown(
                QuickCraftConfigs.Hotkeys.SLOT_LOCK.getKeybind()
        ) || !hasAnyLockableSlot(slotLockDragScreen)) {
            clearSlotLockDrag();
            return false;
        }
        return true;
    }

    private static void clearSlotLockDrag() {
        slotLockDragScreen = null;
        DRAGGED_LOCK_SLOTS.clear();
    }

    private static void toggleHoveredSlotLock(
            AbstractContainerScreen<?> screen,
            double mouseX,
            double mouseY,
            int guiLeft,
            int guiTop
    ) {
        for (Slot slot : screen.getMenu().slots) {
            if (isLockableSlot(screen, slot) && isMouseOverSlot(slot, guiLeft, guiTop, mouseX, mouseY)) {
                // 创造背包的包装槽位也按真实槽位去重，避免同次滑动反复切换。
                if (DRAGGED_LOCK_SLOTS.add(unwrapCreativeSlot(slot))) {
                    toggleSlotLock(screen, slot);
                }
                return;
            }
        }
    }

    public static void renderSlotLocks(
            AbstractContainerScreen<?> screen,
            GuiGraphicsExtractor context,
            int guiLeft,
            int guiTop
    ) {
        if (!shouldShowSlotLocks(screen)) {
            if (hasSlotLockPanel(screen)) {
                slotLockPanel.render(context);
            }
            return;
        }

        for (Slot slot : screen.getMenu().slots) {
            if (!isLockableSlot(screen, slot) || !isLockedSlot(screen.getMenu(), slot)) {
                continue;
            }

            renderSlotLockIcon(context, guiLeft + slot.x + SLOT_LOCK_X_OFFSET, guiTop + slot.y + SLOT_LOCK_Y_OFFSET);
        }
        if (hasSlotLockPanel(screen)) {
            slotLockPanel.render(context);
        }
    }

    public static boolean isLockedSlot(Slot slot) {
        if (slot == null) {
            return false;
        }

        slot = unwrapCreativeSlot(slot);

        if (isPlayerStorageSlot(slot)) {
            return hasPlayerSlotLock(slot);
        }

        Minecraft client = Minecraft.getInstance();
        if (client == null || !(getCurrentScreen(client) instanceof AbstractContainerScreen<?> screen)) {
            return false;
        }

        AbstractContainerMenu handler = screen.getMenu();
        if (handler.slots.indexOf(slot) < 0) {
            return false;
        }

        return isLockedSlot(handler, slot);
    }

    public static boolean isLockedSlot(AbstractContainerMenu handler, int slotId) {
        Slot slot = getSlot(handler, slotId);
        return slot != null && isLockedSlot(handler, slot);
    }

    public static boolean isLockedSlot(AbstractContainerMenu handler, Slot slot) {
        return isLockedSlotInternal(handler, slot);
    }

    public static boolean hasLockedSlotInRange(AbstractContainerMenu handler, int startIndex, int endIndex) {
        if (handler == null) {
            return false;
        }

        int from = Math.max(0, startIndex);
        int to = Math.min(endIndex, handler.slots.size());
        for (int slotId = from; slotId < to; slotId++) {
            if (isLockedSlot(handler, slotId)) {
                return true;
            }
        }
        return false;
    }

    public static boolean isLockedHotbarSwapTarget(AbstractContainerMenu handler, int hotbarIndex) {
        if (hotbarIndex < 0 || hotbarIndex >= HOTBAR_SLOT_COUNT) {
            return false;
        }

        if (hotbarIndex == activeAutoElytraHotbarIndex || hotbarIndex == lingeringAutoElytraHotbarIndex) {
            return false;
        }

        for (Slot slot : handler.slots) {
            if (isPlayerHotbarSlot(slot) && slot.getContainerSlot() == hotbarIndex) {
                return isLockedSlot(handler, slot);
            }
        }

        return isLockedPlayerInventorySlot(hotbarIndex);
    }

    public static boolean hasLockedPlayerHotbarSlot() {
        for (int slotIndex : LOCKED_PLAYER_SLOTS) {
            if (slotIndex >= 0 && slotIndex < HOTBAR_SLOT_COUNT && isLockedPlayerInventorySlot(slotIndex)) {
                return true;
            }
        }
        return false;
    }

    public static boolean isLockedPlayerInventorySlot(int inventoryIndex) {
        return inventoryIndex >= 0 && inventoryIndex < PLAYER_STORAGE_SLOT_COUNT
                && LOCKED_PLAYER_SLOTS.contains(inventoryIndex) && blocksPlayerAction(playerSlotRule(inventoryIndex), inventoryIndex);
    }

    public static boolean isLockedPlayerHotbarSlot(int hotbarIndex) {
        return hotbarIndex >= 0 && hotbarIndex < HOTBAR_SLOT_COUNT && isLockedPlayerInventorySlot(hotbarIndex);
    }

    public static void dispatchManualSlotClick(
            AbstractContainerScreen<?> screen,
            int slotId,
            int button,
            ContainerInput actionType,
            Runnable click
    ) {
        QuickSlotLockAction action = switch (actionType) {
            case QUICK_MOVE -> QuickSlotLockAction.VANILLA_QUICK_MOVE;
            case PICKUP_ALL -> QuickSlotLockAction.VANILLA_COLLECT;
            case THROW -> QuickSlotLockAction.VANILLA_DROP;
            default -> QuickSlotLockAction.MANUAL;
        };
        runForAction(action, () -> dispatchManualSlotClickWithPolicy(screen, slotId, button, actionType, click));
    }

    private static void dispatchManualSlotClickWithPolicy(
            AbstractContainerScreen<?> screen,
            int slotId,
            int button,
            ContainerInput actionType,
            Runnable click
    ) {
        Minecraft client = Minecraft.getInstance();
        AbstractContainerMenu handler = screen.getMenu();
        boolean manual = QuickClientScreenAccess.currentScreen(client) == screen && QuickCraftConfigs.areManualLockedSlotInteractionsAllowed();
        if (QuickClientScreenAccess.currentScreen(client) == screen && !QuickCrossBoxSortSessions.INSTANCE.blocksInventoryClicks()) {
            Slot slot = getSlot(handler, slotId);
            SlotRule rule = activeSlotRule(handler, slot);
            if (rule != null && blocksAction(rule)) {
                return;
            }
            if (slot != null && actionType == ContainerInput.QUICK_MOVE
                    && QuickTransfer.handleVanillaQuickMove(client, screen, slot)) {
                return;
            }
            if (slot != null && !(screen instanceof CreativeModeInventoryScreen) && actionType == ContainerInput.PICKUP_ALL
                    && !shouldBlockClick(handler, slot, button, actionType, manual)
                    && QuickSlotTransfer.collectUnlockedStacks(client, handler, slot, button)) {
                return;
            }
        }

        ManualSlotClick previousClick = pendingManualClick;
        Boolean previousPermission = manualSlotTakePermission;
        pendingManualClick = manual ? new ManualSlotClick(handler, slotId, button, actionType) : null;
        // 创造界面直接操作菜单，只有普通容器点击会进入客户端交互管理器。
        manualSlotTakePermission = screen instanceof CreativeModeInventoryScreen ? manual : null;
        try {
            click.run();
        } finally {
            pendingManualClick = previousClick;
            manualSlotTakePermission = previousPermission;
        }
    }

    public static boolean consumeManualSlotClick(
            AbstractContainerMenu handler,
            int slotId,
            int button,
            ContainerInput actionType
    ) {
        ManualSlotClick click = pendingManualClick;
        if (click == null
                || click.handler() != handler
                || click.slotId() != slotId
                || click.button() != button
                || click.actionType() != actionType) {
            return false;
        }
        pendingManualClick = null;
        return true;
    }

    public static void runWithSlotTakePermission(boolean manual, Runnable click) {
        Boolean previous = manualSlotTakePermission;
        manualSlotTakePermission = manual;
        try {
            click.run();
        } finally {
            manualSlotTakePermission = previous;
        }
    }

    public static void runMenuSlotClick(
            AbstractContainerMenu handler,
            int slotId,
            int button,
            ContainerInput actionType,
            Player player,
            Runnable click
    ) {
        // 直接调用客户端菜单的操作没有经过交互管理器，仍然需要判锁。
        if (player instanceof LocalPlayer && manualSlotTakePermission == null) {
            if (!shouldBlockClick(handler, slotId, button, actionType, false)) {
                runWithSlotTakePermission(false, click);
            }
            return;
        }
        click.run();
    }

    public static boolean shouldProtectRecipePlacement(int containerId, RecipeDisplayId recipe) {
        return QuickContainerLock.callForAction(QuickSlotLockAction.VANILLA_RECIPE, () -> shouldProtectRecipePlacementWithSlotPolicy(containerId, recipe));
    }

    private static boolean shouldProtectRecipePlacementWithSlotPolicy(int containerId, RecipeDisplayId recipe) {
        Minecraft client = Minecraft.getInstance();
        if (client.player == null) {
            return false;
        }
        AbstractContainerMenu handler = client.player.containerMenu;
        if (handler == null || handler.containerId != containerId) {
            return false;
        }
        int inputCount = switch (handler) {
            case CraftingMenu ignored -> 9;
            case InventoryMenu ignored -> 4;
            case AbstractFurnaceMenu ignored -> 2;
            default -> 0;
        };
        if (inputCount == 0 || handler.slots.stream().noneMatch(
                slot -> isPlayerStorageSlot(slot) && isLockedSlot(handler, slot)
        )) {
            return false;
        }

        Predicate<ItemStack> ingredient = QuickCraftRecipeLockAccess.ingredients(client, recipe);
        for (Slot slot : handler.slots) {
            if (!isPlayerStorageSlot(slot) || !isLockedSlot(handler, slot)) {
                continue;
            }
            ItemStack existing = slot.getItem();
            if (!existing.isEmpty() && ingredient.test(existing)) {
                sendStatusMessage(client, Component.translatable("quickcraft.message.container_lock.recipe_blocked"));
                return true;
            }
            // 原版配方放置也可能把旧网格退回背包。熔炉归还输入或产物，保留燃料格。
            for (int i = 0; i < inputCount; i++) {
                int inputSlot = handler instanceof AbstractFurnaceMenu ? i * 2 : i + 1;
                ItemStack returned = handler.getSlot(inputSlot).getItem();
                if (!returned.isEmpty() && (existing.isEmpty() || (ItemStack.isSameItemSameComponents(returned, existing)
                        && existing.getCount() < slot.getMaxStackSize(existing)))) {
                    sendStatusMessage(client, Component.translatable("quickcraft.message.container_lock.recipe_blocked"));
                    return true;
                }
            }
        }
        return false;
    }

    public static boolean shouldBlockSlotTake(Slot slot, Player player) {
        boolean allowed = player instanceof LocalPlayer && manualSlotTakePermission != null ? manualSlotTakePermission
                : QuickCraftConfigs.areManualLockedSlotInteractionsAllowed();
        if (player instanceof LocalPlayer && isLockedSlot(slot) && ACTION.get() != null) {
            AbstractContainerMenu handler = player.containerMenu;
            if (activeSlotRule(handler, slot) != null) {
                return true;
            }
        }
        return !allowed && isLockedSlot(slot);
    }

    public static boolean shouldBlockClick(
            AbstractContainerMenu handler,
            Slot slot,
            int button,
            ContainerInput actionType,
            boolean manual
    ) {
        SlotRule rule = activeSlotRule(handler, slot);
        if (isLockedSlot(handler, slot) && (!manual || rule != null || actionType == ContainerInput.THROW)) {
            return true;
        }
        if (actionType == ContainerInput.SWAP && button >= 0 && button < HOTBAR_SLOT_COUNT) {
            SlotRule target = playerSlotRule(button);
            if (target != null && ACTION.get() == null
                    && (button == activeAutoElytraHotbarIndex || button == lingeringAutoElytraHotbarIndex)) {
                return !target.allowed().contains(QuickSlotLockAction.AUTO_ELYTRA);
            }
            return target != null ? blocksPlayerAction(target, button) : !manual && isLockedHotbarSwapTarget(handler, button);
        }
        return false;
    }

    public static boolean shouldBlockClick(
            AbstractContainerMenu handler,
            int slotId,
            int button,
            ContainerInput actionType,
            boolean manual
    ) {
        return shouldBlockClick(handler, getSlot(handler, slotId), button, actionType, manual);
    }

    private record ManualSlotClick(AbstractContainerMenu handler, int slotId, int button, ContainerInput actionType) {
    }

    public static void beginSlotClickContext(
            AbstractContainerMenu handler,
            int slotId,
            int button,
            ContainerInput actionType
    ) {
        bypassPlayerSlotLocks = scopedPlayerSlotLockBypassDepth > 0;
        activeAutoElytraPlayerSlots.clear();
        activeAutoElytraHotbarIndex = INVALID_LOCK_SLOT;

        if (continueTrustedAutoElytraSession(handler, button, actionType)) {
            return;
        }

        clearTrustedAutoElytraSession();
        if (startTrustedAutoElytraSession(handler, slotId, button, actionType)) {
            continueTrustedAutoElytraSession(handler, button, actionType);
        }
    }

    public static void endSlotClickContext() {
        bypassPlayerSlotLocks = scopedPlayerSlotLockBypassDepth > 0;
        activeAutoElytraPlayerSlots.clear();
        activeAutoElytraHotbarIndex = INVALID_LOCK_SLOT;
    }

    public static void runWithPlayerSlotLocksBypassed(Runnable action) {
        scopedPlayerSlotLockBypassDepth++;
        bypassPlayerSlotLocks = true;
        try {
            action.run();
        } finally {
            scopedPlayerSlotLockBypassDepth--;
            bypassPlayerSlotLocks = scopedPlayerSlotLockBypassDepth > 0;
        }
    }

    public static <T> T callWithPlayerSlotLocksBypassed(Supplier<T> action) {
        scopedPlayerSlotLockBypassDepth++;
        bypassPlayerSlotLocks = true;
        try {
            return action.get();
        } finally {
            scopedPlayerSlotLockBypassDepth--;
            bypassPlayerSlotLocks = scopedPlayerSlotLockBypassDepth > 0;
        }
    }

    private static boolean isLockedSlotInternal(AbstractContainerMenu handler, Slot slot) {
        if (slot == null) {
            return false;
        }

        slot = unwrapCreativeSlot(slot);

        if (isPlayerStorageSlot(slot)) {
            return hasPlayerSlotLock(slot);
        }

        int containerSlotIndex = getContainerSlotLockIndex(handler, slot);
        if (containerSlotIndex == INVALID_LOCK_SLOT) {
            return false;
        }

        return isContainerSlotLocked(getContainerKey(handler), containerSlotIndex);
    }

    private static void toggleSlotLock(AbstractContainerScreen<?> screen, Slot slot) {
        slot = unwrapCreativeSlot(slot);
        AbstractContainerMenu handler = screen.getMenu();
        if (isPlayerStorageSlot(slot)) {
            togglePlayerSlotLock(slot.getContainerSlot());
            return;
        }

        String key = getCurrentScreenContainerKey(screen);
        int containerSlotIndex = getContainerSlotLockIndex(handler, slot);
        if (key == null || containerSlotIndex == INVALID_LOCK_SLOT) {
            return;
        }

        Set<Integer> slots = LOCKED_CONTAINER_SLOTS.computeIfAbsent(key, ignored -> new HashSet<>());
        if (slots.add(containerSlotIndex)) {
            setDefaultRule(key, containerSlotIndex);
        } else {
            slots.remove(containerSlotIndex);
            if (slots.isEmpty()) {
                LOCKED_CONTAINER_SLOTS.remove(key);
            }
        }

        QuickPersistentState.saveCurrentProfileState();
    }

    private static void togglePlayerSlotLock(int inventoryIndex) {
        if (LOCKED_PLAYER_SLOTS.add(inventoryIndex)) {
            setDefaultRule(PLAYER_CONTAINER_KEY, inventoryIndex);
        } else {
            LOCKED_PLAYER_SLOTS.remove(inventoryIndex);
        }

        QuickPersistentState.saveCurrentProfileState();
    }

    private static void setDefaultRule(String key, int index) {
        SLOT_RULES.putIfAbsent(new SlotKey(key, index), DEFAULT_SLOT_RULE);
    }

    private static boolean isLockableSlot(AbstractContainerScreen<?> screen, Slot slot) {
        Slot effectiveSlot = unwrapCreativeSlot(slot);
        AbstractContainerMenu handler = screen.getMenu();
        if (isCreativePlayerInventoryScreen(screen)) {
            return slot.isActive() && slot.x >= 0 && slot.y >= 0 && handler.slots.indexOf(slot) >= 0
                    && isPlayerStorageSlot(effectiveSlot);
        }

        return slot.isActive() && slot.x >= 0 && slot.y >= 0 && handler.slots.indexOf(slot) >= 0
                && (isPlayerStorageSlot(effectiveSlot) || isContainerSlotLockable(handler, effectiveSlot));
    }

    private static boolean isContainerSlotLockable(AbstractContainerMenu handler, Slot slot) {
        return isContainerSlotLockSupportedHandler(handler) && !isPlayerStorageSlot(slot) && slot
                .getContainerSlot() >= 0;
    }

    private static boolean isPlayerStorageSlot(Slot slot) {
        return slot.container instanceof Inventory && slot.getContainerSlot() >= 0 && slot
                .getContainerSlot() < PLAYER_STORAGE_SLOT_COUNT;
    }

    private static boolean hasPlayerSlotLock(Slot slot) {
        if (!LOCKED_PLAYER_SLOTS.contains(slot.getContainerSlot())) {
            return false;
        }
        Minecraft client = Minecraft.getInstance();
        LocalPlayer localPlayer = client == null ? null : client.player;
        Player owner = ((Inventory) slot.container).player;
        SlotRule rule = playerSlotRule(slot.getContainerSlot());
        if (rule != null) {
            // 自定义权限按客户端发起的用途判断，集成端收到的原版包不携带这项信息。
            return localPlayer != null && owner == localPlayer && (
                    isAutoElytraSessionSlot(slot.getContainerSlot()) && ACTION.get() == null
                            ? !rule.allowed().contains(QuickSlotLockAction.AUTO_ELYTRA)
                            : blocksPlayerAction(rule, slot.getContainerSlot())
            );
        }
        // 保持房主的本地预测与集成端一致，LAN 客机使用自己的库存。
        return localPlayer != null && (owner == localPlayer || (owner instanceof ServerPlayer && owner.getUUID().equals(
                localPlayer.getUUID()
        ))) && !shouldBypassPlayerSlotLock(slot);
    }

    private static boolean isPlayerHotbarSlot(Slot slot) {
        return isPlayerStorageSlot(slot) && slot.getContainerSlot() < HOTBAR_SLOT_COUNT;
    }

    /**
     * tweakeroo / OMMC 的自动穿脱鞘翅都会连续发 3 次 clickSlot。
     * 这里只给这一小段确定的点击序列开后门，平时锁格子仍然完全生效。
     */
    private static boolean startTrustedAutoElytraSession(
            AbstractContainerMenu handler,
            int slotId,
            int button,
            ContainerInput actionType
    ) {
        if (!(handler instanceof InventoryMenu)) {
            return false;
        }

        Minecraft client = Minecraft.getInstance();
        if (client == null || client.player == null || getCurrentScreen(client) != null
                || client.player.containerMenu != handler) {
            return false;
        }

        Slot slot = getSlot(handler, slotId);
        if (slot == null || !isPlayerStorageSlot(slot)) {
            return false;
        }

        int caller = getTrustedAutoElytraCaller();
        if (caller == AUTO_ELYTRA_CALLER_TWEAKEROO) {
            if (actionType != ContainerInput.SWAP || button < 0 || button >= HOTBAR_SLOT_COUNT) {
                return false;
            }

            pendingAutoElytraCaller = caller;
            pendingAutoElytraActionType = actionType;
            pendingAutoElytraButton = button;
            pendingAutoElytraRemainingClicks = AUTO_ELYTRA_SESSION_CLICK_COUNT;
            pendingAutoElytraPlayerSlots.add(slot.getContainerSlot());
            pendingAutoElytraPlayerSlots.add(button);
            return true;
        }

        if (caller == AUTO_ELYTRA_CALLER_OMMC) {
            if (actionType != ContainerInput.PICKUP || button != LEFT_PICKUP_BUTTON) {
                return false;
            }

            pendingAutoElytraCaller = caller;
            pendingAutoElytraActionType = actionType;
            pendingAutoElytraButton = button;
            pendingAutoElytraRemainingClicks = AUTO_ELYTRA_SESSION_CLICK_COUNT;
            pendingAutoElytraPlayerSlots.add(slot.getContainerSlot());
            return true;
        }

        return false;
    }

    /**
     * 只给 tweakeroo / OMMC 的自动穿脱鞘翅开后门，普通无界面点击仍然照常锁死。
     */
    private static int getTrustedAutoElytraCaller() {
        for (StackTraceElement element : Thread.currentThread().getStackTrace()) {
            String className = element.getClassName();
            String methodName = element.getMethodName();
            if ((TWEAKEROO_ELYTRA_SWAP_CLASS.equals(className) && (TWEAKEROO_ELYTRA_SWAP_METHOD.equals(methodName)
                    || TWEAKEROO_EQUIP_BEST_ELYTRA_METHOD.equals(methodName)
                    || TWEAKEROO_SWAP_ITEM_TO_EQUIPMENT_SLOT_METHOD.equals(methodName) || TWEAKEROO_SWAP_SLOTS_METHOD
                            .equals(methodName)))) {
                return AUTO_ELYTRA_CALLER_TWEAKEROO;
            }

            if (OMMC_ELYTRA_SWAP_CLASS.equals(className) && OMMC_ELYTRA_SWAP_METHOD.equals(methodName)) {
                return AUTO_ELYTRA_CALLER_OMMC;
            }
        }
        return AUTO_ELYTRA_CALLER_NONE;
    }

    private static boolean continueTrustedAutoElytraSession(
            AbstractContainerMenu handler,
            int button,
            ContainerInput actionType
    ) {
        if (!(handler instanceof InventoryMenu) || pendingAutoElytraCaller == AUTO_ELYTRA_CALLER_NONE
                || pendingAutoElytraActionType != actionType || pendingAutoElytraButton != button
                || getTrustedAutoElytraCaller() != pendingAutoElytraCaller) {
            return false;
        }

        bypassPlayerSlotLocks = true;
        activeAutoElytraPlayerSlots.addAll(pendingAutoElytraPlayerSlots);
        if (actionType == ContainerInput.SWAP) {
            activeAutoElytraHotbarIndex = button;
        }

        pendingAutoElytraRemainingClicks--;
        if (pendingAutoElytraRemainingClicks <= 0) {
            beginLingeringAutoElytraSession();
            clearTrustedAutoElytraSession();
        }

        return true;
    }

    private static void clearTrustedAutoElytraSession() {
        pendingAutoElytraCaller = AUTO_ELYTRA_CALLER_NONE;
        pendingAutoElytraActionType = null;
        pendingAutoElytraButton = INVALID_LOCK_SLOT;
        pendingAutoElytraRemainingClicks = 0;
        pendingAutoElytraPlayerSlots.clear();
    }

    /**
     * 自动换鞘翅最后一次 SWAP 结束后，原版/服务端还可能再做一轮槽位校验。
     * 这里把本次会话涉及的玩家格再保留极短的一小段时间，避免回落到原锁格时被尾声校验拦下。
     */
    private static void beginLingeringAutoElytraSession() {
        lingeringAutoElytraPlayerSlots.clear();
        lingeringAutoElytraPlayerSlots.addAll(activeAutoElytraPlayerSlots);
        lingeringAutoElytraPlayerSlots.addAll(pendingAutoElytraPlayerSlots);
        lingeringAutoElytraHotbarIndex = activeAutoElytraHotbarIndex;
        lingeringAutoElytraTicks = AUTO_ELYTRA_LINGER_TICKS;
    }

    private static void tickLingeringAutoElytraSession() {
        if (lingeringAutoElytraTicks <= 0) {
            return;
        }

        lingeringAutoElytraTicks--;
        if (lingeringAutoElytraTicks <= 0) {
            clearLingeringAutoElytraSession();
        }
    }

    private static void clearLingeringAutoElytraSession() {
        lingeringAutoElytraPlayerSlots.clear();
        lingeringAutoElytraHotbarIndex = INVALID_LOCK_SLOT;
        lingeringAutoElytraTicks = 0;
    }

    private static boolean shouldBypassPlayerSlotLock(Slot slot) {
        return isPlayerStorageSlot(slot) && (bypassPlayerSlotLocks || isAutoElytraSessionSlot(slot.getContainerSlot()));
    }

    /**
     * 有些槽位校验会在客户端 clickSlot 返回后、服务端处理线程里再次触发。
     * 这里继续认这次自动鞘翅会话涉及的玩家格，避免只放行前半段点击导致回落失败。
     */
    private static boolean isAutoElytraSessionSlot(int inventoryIndex) {
        return activeAutoElytraPlayerSlots.contains(inventoryIndex) || pendingAutoElytraPlayerSlots.contains(
                inventoryIndex
        ) || lingeringAutoElytraPlayerSlots.contains(inventoryIndex);
    }

    private static boolean isMouseOverSlotLock(Slot slot, int guiLeft, int guiTop, double mouseX, double mouseY) {
        int left = guiLeft + slot.x + SLOT_LOCK_X_OFFSET;
        int top = guiTop + slot.y + SLOT_LOCK_Y_OFFSET;
        return mouseX >= left && mouseX < left + SLOT_LOCK_WIDTH && mouseY >= top && mouseY < top + SLOT_LOCK_HEIGHT;
    }

    private static boolean isMouseOverSlot(Slot slot, int guiLeft, int guiTop, double mouseX, double mouseY) {
        int slotLeft = guiLeft + slot.x;
        int slotTop = guiTop + slot.y;
        return mouseX >= slotLeft && mouseX < slotLeft + SLOT_SIZE && mouseY >= slotTop && mouseY < slotTop + SLOT_SIZE;
    }

    private static boolean isShulkerBoxItem(ItemStack stack) {
        return stack.getItem() instanceof BlockItem blockItem && blockItem.getBlock() instanceof ShulkerBoxBlock;
    }

    public static void renderHotbarLocks(GuiGraphicsExtractor context) {
        Minecraft client = Minecraft.getInstance();
        if (client == null
                || client.player == null
                || getCurrentScreen(client) != null
                || !QuickCraftConfigs.isSlotLockOverlayVisible()
                || !hasLockedPlayerHotbarSlot()) {
            return;
        }

        int hotbarLeft = context.guiWidth() / 2 - 91;
        int hotbarTop = context.guiHeight() - 22;
        for (int hotbarIndex = 0; hotbarIndex < HOTBAR_SLOT_COUNT; hotbarIndex++) {
            if (!isLockedPlayerHotbarSlot(hotbarIndex)) {
                continue;
            }

            int slotLeft = hotbarLeft + hotbarIndex * 20 + 3;
            int slotTop = hotbarTop + 3;
            renderSlotLockIcon(context, slotLeft + SLOT_LOCK_X_OFFSET, slotTop + SLOT_LOCK_Y_OFFSET);
        }
    }

    private static void renderSlotLockIcon(GuiGraphicsExtractor context, int left, int top) {
        QuickGuiAccess.blit(
                context,
                SLOT_LOCK_TEXTURE,
                left,
                top,
                0.0F,
                0.0F,
                SLOT_LOCK_WIDTH,
                SLOT_LOCK_HEIGHT,
                SLOT_LOCK_TEXTURE_WIDTH,
                SLOT_LOCK_TEXTURE_HEIGHT,
                SLOT_LOCK_TEXTURE_WIDTH,
                SLOT_LOCK_TEXTURE_HEIGHT
        );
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

    private void handleUseAttempt(Minecraft client) {
        if (client == null || client.player == null || client.level == null || getCurrentScreen(client) != null) {
            lastUseDown = false;
            return;
        }

        boolean useDown = QuickCraftKeyBindings.isVanillaKeyDown(client, client.options.keyUse);
        // 本刻已接受的手持打开操作比准星指向更能准确识别目标。
        if (useDown && !lastUseDown && !(pendingSourceHandler != null && pendingTicks == 0)
                && client.hitResult instanceof BlockHitResult blockHitResult) {
            String containerKey = getSupportedContainerKey(client, blockHitResult);
            if (containerKey != null) {
                pendingContainerKey = containerKey;
                pendingBlockPos = blockHitResult.getBlockPos().immutable();
                pendingBlockWorld = client.level;
                pendingShulkerBoxOpen = false;
                pendingSourceHandler = null;
                pendingTicks = 0;
            }
        }

        lastUseDown = useDown;
    }

    private void processPendingOpen(Minecraft client) {
        if (pendingContainerKey == null) {
            return;
        }

        pendingTicks++;
        if (getCurrentScreen(client) instanceof AbstractContainerScreen<?> screen && isPendingContainerScreen(screen)) {
            bindPendingContainer(client, screen.getMenu());
            return;
        }

        if (pendingTicks > OPEN_TIMEOUT_TICKS) {
            clearPendingContainerOpen();
        }
    }

    private void clearCurrentScreenKeyIfNeeded(Minecraft client) {
        if (!(getCurrentScreen(client) instanceof AbstractContainerScreen<?> screen)) {
            setCurrentScreenHandler(null, null);
            return;
        }

        AbstractContainerMenu handler = screen.getMenu();
        if (handler instanceof InventoryMenu) {
            setCurrentScreenHandler(handler, PLAYER_CONTAINER_KEY);
            return;
        }

        if (isContainerSlotLockSupportedHandler(handler)) {
            setCurrentScreenHandler(handler, HANDLER_CONTAINER_KEYS.get(handler));
            return;
        }

        setCurrentScreenHandler(handler, null);
    }

    private static Screen getCurrentScreen(Minecraft client) {
        return QuickClientScreenAccess.currentScreen(client);
    }

    private static String getCurrentScreenContainerKey(AbstractContainerScreen<?> screen) {
        Minecraft client = Minecraft.getInstance();
        if (client == null || getCurrentScreen(client) != screen) {
            return null;
        }

        if (screen.getMenu() instanceof InventoryMenu) {
            return PLAYER_CONTAINER_KEY;
        }

        if (!isContainerSlotLockSupportedHandler(screen.getMenu())) {
            return null;
        }

        AbstractContainerMenu handler = screen.getMenu();
        if (currentScreenHandler == handler && currentScreenContainerKey != null) {
            return currentScreenContainerKey;
        }

        return HANDLER_CONTAINER_KEYS.get(handler);
    }

    private static boolean hasAnyLockableSlot(AbstractContainerScreen<?> screen) {
        AbstractContainerMenu handler = screen.getMenu();
        for (Slot slot : handler.slots) {
            if (!slot.isActive() || slot.x < 0 || slot.y < 0) {
                continue;
            }

            Slot effectiveSlot = unwrapCreativeSlot(slot);
            if (isPlayerStorageSlot(effectiveSlot) || isContainerSlotLockable(handler, effectiveSlot)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isCreativePlayerInventoryScreen(AbstractContainerScreen<?> screen) {
        return screen instanceof CreativeModeInventoryScreen;
    }

    private static String getContainerKey(AbstractContainerMenu handler) {
        if (handler instanceof InventoryMenu) {
            return PLAYER_CONTAINER_KEY;
        }
        if (!isContainerSlotLockSupportedHandler(handler)) {
            return null;
        }

        Minecraft client = Minecraft.getInstance();
        if (client != null && getCurrentScreen(client) instanceof AbstractContainerScreen<?> screen && screen
                .getMenu() == handler) {
            String currentKey = getCurrentScreenContainerKey(screen);
            if (currentKey != null) {
                rememberHandlerKey(handler, currentKey);
                return currentKey;
            }
        }

        return HANDLER_CONTAINER_KEYS.get(handler);
    }

    private static void setCurrentScreenHandler(AbstractContainerMenu handler, String containerKey) {
        currentScreenHandler = handler;
        currentScreenContainerKey = containerKey;
        if (handler != null && containerKey != null) {
            rememberHandlerKey(handler, containerKey);
        }
    }

    private static void rememberHandlerKey(AbstractContainerMenu handler, String containerKey) {
        if (handler == null || containerKey == null) {
            return;
        }

        HANDLER_CONTAINER_KEYS.put(handler, containerKey);
    }

    private static boolean isContainerSlotLocked(String key, int slotIndex) {
        if (key == null) {
            return false;
        }

        Set<Integer> slots = LOCKED_CONTAINER_SLOTS.get(key);
        return slots != null && slots.contains(slotIndex) && blocksAction(SLOT_RULES.get(new SlotKey(key, slotIndex)));
    }

    private static int getContainerSlotLockIndex(AbstractContainerMenu handler, Slot slot) {
        if (!isContainerSlotLockable(handler, slot)) {
            return INVALID_LOCK_SLOT;
        }
        return slot.getContainerSlot();
    }

    private static Slot getSlot(AbstractContainerMenu handler, int slotId) {
        if (handler == null || slotId < 0 || slotId >= handler.slots.size()) {
            return null;
        }
        return handler.getSlot(slotId);
    }

    private static boolean isLockButtonSupportedHandler(AbstractContainerMenu handler) {
        return isContainerSlotLockSupportedHandler(handler) || handler instanceof InventoryMenu;
    }

    private static boolean isContainerSlotLockSupportedHandler(AbstractContainerMenu handler) {
        return handler instanceof ChestMenu || handler instanceof ShulkerBoxMenu;
    }

    private static boolean isPendingContainerScreen(AbstractContainerScreen<?> screen) {
        AbstractContainerMenu handler = screen.getMenu();
        return pendingContainerKey != null && isContainerSlotLockSupportedHandler(handler) && (!pendingShulkerBoxOpen
                || handler instanceof ShulkerBoxMenu) && handler != pendingSourceHandler && (ENDER_CHEST_KEY.equals(
                        pendingContainerKey
                ) == isEnderChestScreen(screen));
    }

    private static void clearPendingContainerOpen() {
        pendingContainerKey = null;
        pendingBlockPos = null;
        pendingBlockWorld = null;
        pendingShulkerBoxOpen = false;
        pendingSourceHandler = null;
        pendingTicks = 0;
    }

    private static void bindPendingContainer(Minecraft client, AbstractContainerMenu handler) {
        String key = pendingContainerKey;
        if (pendingBlockPos != null && pendingBlockWorld == client.level) {
            key = pairedContainerKey(handler, client.level, pendingBlockPos, key);
        }
        setCurrentScreenHandler(handler, key);
        clearPendingContainerOpen();
    }

    static void bindOpenedBlockContainer(Minecraft client, AbstractContainerMenu handler, BlockHitResult hit) {
        if (!isContainerSlotLockSupportedHandler(handler)) {
            return;
        }
        String key = getSupportedContainerKey(client, hit);
        if (key != null) {
            setCurrentScreenHandler(handler, pairedContainerKey(handler, client.level, hit.getBlockPos(), key));
        }
    }

    private static String pairedContainerKey(AbstractContainerMenu handler, Level world, BlockPos pos, String key) {
        if (QuickLargeBarrel.hasSixRows(handler)) {
            QuickLargeBarrel pair = QuickLargeBarrel.findPair(world, pos);
            if (pair != null) {
                String dimension = world.dimension().identifier().toString();
                key = dimension + "#double_barrel#" + pair.first().asLong() + "#" + pair.second().asLong();
                migrateLegacyPairedContainerLocks(dimension, pair.first(), pair.second(), key, true);
            }
        }
        return key;
    }

    private static String getSupportedContainerKey(Minecraft client, BlockHitResult blockHitResult) {
        Level world = client.level;
        if (world == null) {
            return null;
        }

        Block block = world.getBlockState(blockHitResult.getBlockPos()).getBlock();
        if (!(block instanceof ChestBlock) && !(block instanceof BarrelBlock) && !(block instanceof EnderChestBlock)
                && !(block instanceof ShulkerBoxBlock)) {
            return null;
        }

        String positionKey = buildContainerKey(world, blockHitResult.getBlockPos());
        if (!(block instanceof EnderChestBlock)) {
            return positionKey;
        }

        // 旧版末影箱锁使用方块坐标作为标识，玩家打开箱子时才能确认方块类型。
        Set<Integer> legacySlots = LOCKED_CONTAINER_SLOTS.remove(positionKey);
        boolean legacyContainerLock = LOCKED_CONTAINERS.remove(positionKey);
        if (legacySlots != null) {
            LOCKED_CONTAINER_SLOTS.computeIfAbsent(ENDER_CHEST_KEY, ignored -> new HashSet<>()).addAll(legacySlots);
        }
        if (legacyContainerLock) {
            LOCKED_CONTAINERS.add(ENDER_CHEST_KEY);
        }
        if (legacySlots != null || legacyContainerLock) {
            QuickPersistentState.saveCurrentProfileState();
        }
        return ENDER_CHEST_KEY;
    }

    static String buildContainerKey(Level world, BlockPos pos) {
        BlockState state = world.getBlockState(pos);
        String dimension = world.dimension().identifier().toString();
        if (!(state.getBlock() instanceof ChestBlock) || state.getValue(ChestBlock.TYPE) == ChestType.SINGLE) {
            return dimension + "#" + pos.asLong();
        }

        BlockPos pairedPos = pos.relative(ChestBlock.getConnectedDirection(state));
        BlockState pairedState = world.getBlockState(pairedPos);
        if (pairedState.getBlock() != state.getBlock() || pairedState.getValue(ChestBlock.FACING) != state.getValue(
                ChestBlock.FACING
        ) || pairedState.getValue(ChestBlock.TYPE) != state.getValue(ChestBlock.TYPE).getOpposite()) {
            return dimension + "#" + pos.asLong();
        }

        BlockPos identity = pairedPos.asLong() < pos.asLong() ? pairedPos : pos;
        String canonical = dimension + "#double#" + identity.asLong();
        migrateLegacyPairedContainerLocks(dimension, pos, pairedPos, canonical, false);
        return canonical;
    }

    private static void migrateLegacyPairedContainerLocks(
            String dimension,
            BlockPos first,
            BlockPos second,
            String canonical,
            boolean preserveWholeBarrelLocks
    ) {
        if (MIGRATED_DOUBLE_CHESTS.contains(canonical)) {
            return;
        }
        for (BlockPos half : new BlockPos[] { first, second }) {
            String legacy = dimension + "#" + half.asLong();
            Set<Integer> slots = LOCKED_CONTAINER_SLOTS.get(legacy);
            // 旧坐标键只有出现下半区索引时，才能确认曾按 54 格菜单锁定。
            boolean hasPairedSlots = slots != null && slots.stream().anyMatch(index -> index >= 27);
            boolean wholeLocked = LOCKED_CONTAINERS.contains(legacy);
            if (!hasPairedSlots && !(preserveWholeBarrelLocks && wholeLocked)) {
                continue;
            }
            // 保留旧键时必须记录已迁移，避免重开或重载后撤销用户在新键上的解锁。
            MIGRATED_DOUBLE_CHESTS.add(canonical);
            if (hasPairedSlots) {
                LOCKED_CONTAINER_SLOTS.computeIfAbsent(canonical, ignored -> new HashSet<>()).addAll(slots);
                for (int index : slots) {
                    SlotRule rule = SLOT_RULES.get(new SlotKey(legacy, index));
                    if (rule != null) {
                        SLOT_RULES.putIfAbsent(new SlotKey(canonical, index), rule);
                    }
                }
            }
            if (wholeLocked) {
                LOCKED_CONTAINERS.add(canonical);
            }
        }
    }

    private static int getGuiLeft(AbstractContainerScreen<?> screen) {
        return ((com.yiyihehe.quickcraft.mixin.HandledScreenAccessor) screen).quickcraft$getGuiLeft();
    }

    private static int getGuiTop(AbstractContainerScreen<?> screen) {
        return ((com.yiyihehe.quickcraft.mixin.HandledScreenAccessor) screen).quickcraft$getGuiTop();
    }

    private static double getMouseX(Minecraft client) {
        return client.mouseHandler.getScaledXPos(client.getWindow());
    }

    private static double getMouseY(Minecraft client) {
        return client.mouseHandler.getScaledYPos(client.getWindow());
    }

    static void sendStatusMessage(Minecraft client, Component message) {
        if (client != null && client.player != null) {
            QuickCrossBoxSortStatus.show(message);
        }
    }

    static void clearPersistentState() {
        clearSlotLockDrag();
        slotLockPanel = null;
        EDITOR_PRESSED_BUTTONS.clear();
        SLOT_RULES.clear();
        LOCKED_CONTAINERS.clear();
        MIGRATED_DOUBLE_CHESTS.clear();
        LOCKED_PLAYER_SLOTS.clear();
        LOCKED_CONTAINER_SLOTS.clear();
        HANDLER_CONTAINER_KEYS.clear();
        currentScreenHandler = null;
        currentScreenContainerKey = null;
        clearPendingContainerOpen();
        lastUseDown = false;
        bypassPlayerSlotLocks = false;
        scopedPlayerSlotLockBypassDepth = 0;
        activeAutoElytraPlayerSlots.clear();
        pendingAutoElytraPlayerSlots.clear();
        activeAutoElytraHotbarIndex = INVALID_LOCK_SLOT;
        clearLingeringAutoElytraSession();
        clearTrustedAutoElytraSession();
    }

    static void loadPersistentState(JsonObject root) {
        JsonObject state = getObject(root, "containerLock");
        if (state == null) {
            return;
        }

        readStringSet(getElement(state, "lockedContainers"), LOCKED_CONTAINERS);
        readStringSet(getElement(state, "migratedDoubleChests"), MIGRATED_DOUBLE_CHESTS);
        readIntSet(getElement(state, "lockedPlayerSlots"), LOCKED_PLAYER_SLOTS);

        JsonElement rules = getElement(state, "slotRules");
        if (rules != null && rules.isJsonArray()) {
            for (JsonElement element : rules.getAsJsonArray()) {
                if (!element.isJsonObject()) {
                    continue;
                }
                JsonObject entry = element.getAsJsonObject();
                JsonElement key = entry.get("container");
                JsonElement index = entry.get("slot");
                if (key != null && key.isJsonPrimitive() && key.getAsJsonPrimitive().isString()
                        && index != null && index.isJsonPrimitive() && index.getAsJsonPrimitive().isNumber()) {
                    JsonElement inherit = entry.get("inheritManual");
                    SLOT_RULES.put(new SlotKey(key.getAsString(), index.getAsInt()),
                            new SlotRule(readActions(entry.get("allowed")), readActions(entry.get("contentsAllowed")),
                                    inherit != null && inherit.isJsonPrimitive()
                                            && inherit.getAsJsonPrimitive().isBoolean() && inherit.getAsBoolean()));
                }
            }
        }

        JsonObject lockedContainerSlots = getObject(state, "lockedContainerSlots");
        if (lockedContainerSlots == null) {
            return;
        }

        for (Map.Entry<String, JsonElement> entry : lockedContainerSlots.entrySet()) {
            Set<Integer> slots = new HashSet<>();
            readIntSet(entry.getValue(), slots);
            if (!slots.isEmpty()) {
                LOCKED_CONTAINER_SLOTS.put(entry.getKey(), slots);
            }
        }
    }

    static void writePersistentState(JsonObject root) {
        JsonObject state = new JsonObject();
        state.add("lockedContainers", toStringArray(LOCKED_CONTAINERS));
        state.add("migratedDoubleChests", toStringArray(MIGRATED_DOUBLE_CHESTS));
        state.add("lockedPlayerSlots", toIntArray(LOCKED_PLAYER_SLOTS));

        JsonObject lockedContainerSlots = new JsonObject();
        for (Map.Entry<String, Set<Integer>> entry : LOCKED_CONTAINER_SLOTS.entrySet()) {
            lockedContainerSlots.add(entry.getKey(), toIntArray(entry.getValue()));
        }
        state.add("lockedContainerSlots", lockedContainerSlots);

        JsonArray rules = new JsonArray();
        SLOT_RULES.forEach((key, rule) -> {
            JsonObject entry = new JsonObject();
            entry.addProperty("container", key.container());
            entry.addProperty("slot", key.index());
            entry.addProperty("inheritManual", rule.inheritManual());
            entry.add("allowed", writeActions(rule.allowed()));
            entry.add("contentsAllowed", writeActions(rule.contentsAllowed()));
            rules.add(entry);
        });
        state.add("slotRules", rules);
        root.add("containerLock", state);
    }

    private static Set<QuickSlotLockAction> readActions(JsonElement value) {
        Set<String> names = new HashSet<>();
        readStringSet(value, names);
        EnumSet<QuickSlotLockAction> actions = EnumSet.noneOf(QuickSlotLockAction.class);
        for (QuickSlotLockAction action : QuickSlotLockAction.values()) {
            if (names.contains(action.key())) {
                actions.add(action);
            }
        }
        return actions;
    }

    private static JsonArray writeActions(Set<QuickSlotLockAction> actions) {
        JsonArray values = new JsonArray();
        for (QuickSlotLockAction action : QuickSlotLockAction.values()) {
            if (actions.contains(action)) {
                values.add(action.key());
            }
        }
        return values;
    }

    private static JsonObject getObject(JsonObject root, String key) {
        JsonElement element = getElement(root, key);
        return element != null && element.isJsonObject() ? element.getAsJsonObject() : null;
    }

    private static JsonElement getElement(JsonObject root, String key) {
        return root != null && root.has(key) ? root.get(key) : null;
    }

    private static void readStringSet(JsonElement element, Set<String> target) {
        if (element == null || !element.isJsonArray()) {
            return;
        }

        for (JsonElement value : element.getAsJsonArray()) {
            if (value != null && value.isJsonPrimitive()) {
                target.add(value.getAsString());
            }
        }
    }

    private static void readIntSet(JsonElement element, Set<Integer> target) {
        if (element == null || !element.isJsonArray()) {
            return;
        }

        for (JsonElement value : element.getAsJsonArray()) {
            if (value != null && value.isJsonPrimitive()) {
                // 单项类型损坏只丢弃该项，保留其余锁格，避免整份档案加载中断后被后续保存覆盖。
                try {
                    target.add(value.getAsInt());
                } catch (RuntimeException ignored) {}
            }
        }
    }

    private static JsonArray toStringArray(Set<String> values) {
        JsonArray array = new JsonArray();
        for (String value : values) {
            array.add(value);
        }
        return array;
    }

    private static JsonArray toIntArray(Set<Integer> values) {
        JsonArray array = new JsonArray();
        for (int value : values) {
            array.add(value);
        }
        return array;
    }
}
