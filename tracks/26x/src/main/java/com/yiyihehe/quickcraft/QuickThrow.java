package com.yiyihehe.quickcraft;

import com.yiyihehe.quickcraft.config.QuickCraftConfigs;
import com.yiyihehe.quickcraft.gui.QuickCraftConfigScreen;
import com.yiyihehe.quickcraft.mixin.CreativeSlotAccessor;
import fi.dy.masa.malilib.event.InputEventHandler;
import fi.dy.masa.malilib.hotkeys.IKeybind;
import fi.dy.masa.malilib.hotkeys.IKeyboardInputHandler;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.inventory.AnvilScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.network.HashedStack;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static com.yiyihehe.quickcraft.QuickSlotSlide.findHoveredSlot;
import static com.yiyihehe.quickcraft.QuickSlotSlide.getMouseX;
import static com.yiyihehe.quickcraft.QuickSlotSlide.getMouseY;
import static com.yiyihehe.quickcraft.QuickSlotSlide.isSlideHotkeyDown;
import static com.yiyihehe.quickcraft.QuickSlotSlide.isVisibleSlot;

/**
 * 通用丢弃逻辑：
 * - Q：保留原版行为
 * - 自定义组合键 A：整组丢弃鼠标指向槽位
 * - 自定义组合键 B：丢弃鼠标当前所在容器区域内，与鼠标指向物品相同的全部可见物品
 * - 短按只执行一次；进入系统键盘重复后才持续处理当前槽位
 */
public final class QuickThrow implements ClientModInitializer, IKeyboardInputHandler {
    private static final Set<Integer> pressedKeyboardKeys = new HashSet<>();

    private static QuickSlotSlide<ThrowMode> slide;

    @Override
    public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(this::onClientTick);
        InputEventHandler.getInputManager().registerKeyboardInputHandler(this);
    }

    @Override
    public boolean onKeyInput(KeyEvent input, boolean eventKeyState) {
        int keyCode = input.key();
        if (keyCode < 0) {
            return false;
        }

        boolean repeatedEvent = eventKeyState && !pressedKeyboardKeys.add(keyCode);
        if (!eventKeyState) {
            pressedKeyboardKeys.remove(keyCode);
            if (getHeldThrowMode() == ThrowMode.NONE) {
                slide = null;
            }
            return false;
        }

        Minecraft client = Minecraft.getInstance();
        if (!(getCurrentScreen(client) instanceof AbstractContainerScreen<?> screen) || !canUseQuickThrow(
                client,
                screen
        )) {
            return false;
        }

        return handleActiveThrowKeyEvent(
                QuickCraftConfigs.Hotkeys.DROP_MATCHING.getKeybind(),
                keyCode,
                repeatedEvent,
                ThrowMode.MATCHING,
                screen
        ) || handleActiveThrowKeyEvent(
                QuickCraftConfigs.Hotkeys.DROP_WHOLE_STACK.getKeybind(),
                keyCode,
                repeatedEvent,
                ThrowMode.WHOLE_STACK,
                screen
        );
    }

    private static boolean handleActiveThrowKeyEvent(
            IKeybind keybind,
            int keyCode,
            boolean repeatedEvent,
            ThrowMode mode,
            AbstractContainerScreen<?> screen
    ) {
        if (!QuickCraftKeyBindings.isHotkeyDown(keybind) || !isRepeatTriggerKey(keybind, keyCode)) {
            return false;
        }

        Minecraft client = Minecraft.getInstance();
        Slot hoveredSlot = findHoveredSlot(screen, getMouseX(client), getMouseY(client));
        if (shouldUseVanillaCreativeThrow(screen, hoveredSlot)) {
            return false;
        }

        if (repeatedEvent && hoveredSlot != null) {
            processHoveredSlot(screen, hoveredSlot, mode);
        }

        // 首次按下由热键回调执行；QuickCraft 接管的槽位统一吞掉 PRESS/REPEAT，避免回退到原版 Q。
        return true;
    }

    private static boolean isRepeatTriggerKey(IKeybind keybind, int keyCode) {
        List<Integer> keys = keybind.getKeys();
        return !keys.isEmpty() && keys.get(keys.size() - 1) == keyCode;
    }

    public static boolean handleDropMatchingHotkey() {
        return handleBoundThrow(ThrowMode.MATCHING);
    }

    public static boolean handleDropWholeStackHotkey() {
        return handleBoundThrow(ThrowMode.WHOLE_STACK);
    }

    public static boolean shouldConsumeAnvilThrowHotkeyInput() {
        Minecraft client = Minecraft.getInstance();
        return QuickCraftConfigs.isQuickThrowEnabled() && client != null && getCurrentScreen(
                client
        ) instanceof AnvilScreen && (QuickCraftKeyBindings.isHotkeyDown(
                QuickCraftConfigs.Hotkeys.DROP_MATCHING.getKeybind()
        ) || QuickCraftKeyBindings.isHotkeyDown(QuickCraftConfigs.Hotkeys.DROP_WHOLE_STACK.getKeybind()));
    }

    private void onClientTick(Minecraft client) {
        if (!client.getWindow().isFocused()) {
            pressedKeyboardKeys.clear();
        }
        QuickContainerLock.runForAction(QuickSlotLockAction.QUICK_THROW, () -> updateSlide(client));
    }

    static void handleSlide(Minecraft client) {
        if (slide != null) {
            QuickContainerLock.runForAction(QuickSlotLockAction.QUICK_THROW, () -> updateSlide(client));
        }
    }

    private static void updateSlide(Minecraft client) {
        ThrowMode mode = getHeldThrowMode();
        if (mode == ThrowMode.NONE || !client.getWindow().isFocused()
                || !(getCurrentScreen(client) instanceof AbstractContainerScreen<?> screen)
                || QuickContainerLock.hasSlotLockPanel(screen) || !canUseQuickThrow(client, screen)) {
            slide = null;
            return;
        }

        if (slide == null || !slide.matches(screen, mode)) {
            startSlide(client, screen, mode);
            return;
        }
        slide.move(getMouseX(client), getMouseY(client), slot -> processHoveredSlot(screen, slot, mode));
    }

    private static ThrowMode getHeldThrowMode() {
        if (isSlideHotkeyDown(QuickCraftConfigs.Hotkeys.DROP_MATCHING.getKeybind())) {
            return ThrowMode.MATCHING;
        }
        if (isSlideHotkeyDown(QuickCraftConfigs.Hotkeys.DROP_WHOLE_STACK.getKeybind())) {
            return ThrowMode.WHOLE_STACK;
        }
        return ThrowMode.NONE;
    }

    private static boolean handleBoundThrow(ThrowMode mode) {
        return QuickContainerLock.callForAction(QuickSlotLockAction.QUICK_THROW, () -> handleBoundThrowWithSlotPolicy(mode));
    }

    private static boolean handleBoundThrowWithSlotPolicy(ThrowMode mode) {
        Minecraft client = Minecraft.getInstance();
        if (!(getCurrentScreen(client) instanceof AbstractContainerScreen<?> screen) || !canUseQuickThrow(
                client,
                screen
        )) {
            return false;
        }

        return startSlide(client, screen, mode);
    }

    private static Screen getCurrentScreen(Minecraft client) {
        return QuickClientScreenAccess.currentScreen(client);
    }

    private static boolean canUseQuickThrow(Minecraft client, AbstractContainerScreen<?> screen) {
        return QuickCraftConfigs.isQuickThrowEnabled() && !QuickCraftConfigScreen.isOpen(client)
                && (!isTextInputFocused(screen) || screen instanceof AnvilScreen) && client.player != null
                && client.gameMode != null;
    }

    private static boolean startSlide(Minecraft client, AbstractContainerScreen<?> screen, ThrowMode mode) {
        slide = new QuickSlotSlide<>(screen, mode, getMouseX(client), getMouseY(client));
        Slot slot = slide.currentSlot();
        return slot != null && processHoveredSlot(screen, slot, mode);
    }

    private static boolean processHoveredSlot(
            AbstractContainerScreen<?> screen,
            Slot hoveredSlot,
            ThrowMode mode
    ) {
        ThrowTarget target = getQuickThrowTarget(screen, hoveredSlot);
        if (target == null) {
            return false;
        }

        if (mode == ThrowMode.MATCHING) {
            return dropAllMatchingStacks(screen, target);
        }

        dropWholeStack(target);
        return true;
    }

    private static boolean dropAllMatchingStacks(AbstractContainerScreen<?> screen, ThrowTarget hoveredTarget) {
        ItemStack template = hoveredTarget.visibleSlot().getItem();
        if (template.isEmpty()) {
            return false;
        }

        Container targetInventory = hoveredTarget.effectiveSlot().container;

        List<ThrowTarget> matchingTargets = new ArrayList<>();
        for (Slot slot : screen.getMenu().slots) {
            ThrowTarget target = getQuickThrowTarget(screen, slot);
            if (target == null || target.effectiveSlot().container != targetInventory) {
                continue;
            }
            if (!ItemStack.isSameItemSameComponents(target.visibleSlot().getItem(), template)) {
                continue;
            }
            matchingTargets.add(target);
        }

        // 先拍快照再点击，避免边遍历边修改槽位集合时影响本轮决策。
        for (ThrowTarget target : matchingTargets) {
            dropWholeStack(target);
        }

        return !matchingTargets.isEmpty();
    }

    private static void dropWholeStack(ThrowTarget target) {
        Minecraft client = Minecraft.getInstance();
        if (client.player == null || client.gameMode == null) {
            return;
        }

        if (target.screen() instanceof CreativeModeInventoryScreen) {
            sendCreativePlayerThrowPacket(target, client);
            return;
        }

        client.gameMode.handleContainerInput(
                target.handler().containerId,
                target.clickSlotId(),
                1,
                ContainerInput.THROW,
                client.player
        );
    }

    private static void sendCreativePlayerThrowPacket(ThrowTarget target, Minecraft client) {
        if (client.getConnection() == null) {
            return;
        }

        // 1.21.2+ 的创造丢弃包有服务端限流；原版 clickSlot 又会在创造客户端本地先生成掉落。
        // 这里直接给玩家真实背包发 THROW 包，只让服务端执行一次丢弃。
        target.visibleSlot().set(ItemStack.EMPTY);
        target.effectiveSlot().set(ItemStack.EMPTY);
        Int2ObjectMap<HashedStack> modifiedStacks = new Int2ObjectOpenHashMap<>();
        modifiedStacks.put(target.clickSlotId(), HashedStack.EMPTY);
        client.getConnection().send(
                new ServerboundContainerClickPacket(
                        target.handler().containerId,
                        target.handler().getStateId(),
                        (short) target.clickSlotId(),
                        (byte) 1,
                        ContainerInput.THROW,
                        modifiedStacks,
                        HashedStack.EMPTY
                )
        );
    }

    private static ThrowTarget getQuickThrowTarget(AbstractContainerScreen<?> screen, Slot slot) {
        Minecraft client = Minecraft.getInstance();
        if (client.player == null) {
            return null;
        }
        if (!isVisibleSlot(slot) || !slot.hasItem() || !slot.mayPickup(client.player)) {
            return null;
        }

        Slot effectiveSlot = unwrapCreativeSlot(slot);
        AbstractContainerMenu handler = screen.getMenu();
        int clickSlotId;
        if (screen instanceof CreativeModeInventoryScreen) {
            if (!(effectiveSlot.container instanceof Inventory) || !isPlayerStorageIndex(
                    effectiveSlot.getContainerSlot()
            )) {
                return null;
            }
            // 创造界面只允许处理解包后的玩家真实背包槽，避免误碰上方创造物品列表。
            handler = client.player.inventoryMenu;
            clickSlotId = getMatchingInventorySlotId(handler, effectiveSlot);
        } else {
            clickSlotId = getClickSlotId(handler, effectiveSlot);
        }

        if (clickSlotId < 0 || QuickContainerLock.isLockedSlot(handler, effectiveSlot)) {
            return null;
        }
        return new ThrowTarget(screen, handler, slot, effectiveSlot, clickSlotId);
    }

    private static boolean shouldUseVanillaCreativeThrow(AbstractContainerScreen<?> screen, Slot slot) {
        if (!(screen instanceof CreativeModeInventoryScreen) || slot == null) {
            return false;
        }

        Slot effectiveSlot = unwrapCreativeSlot(slot);
        return !(effectiveSlot.container instanceof Inventory) || !isPlayerStorageIndex(
                effectiveSlot.getContainerSlot()
        );
    }

    private static int getClickSlotId(AbstractContainerMenu handler, Slot slot) {
        int slotIndex = handler.slots.indexOf(slot);
        return slotIndex >= 0 ? slotIndex : -1;
    }

    private static int getMatchingInventorySlotId(AbstractContainerMenu handler, Slot slot) {
        for (int i = 0; i < handler.slots.size(); i++) {
            Slot candidate = handler.slots.get(i);
            if (candidate.container == slot.container && candidate.getContainerSlot() == slot.getContainerSlot()) {
                return i;
            }
        }
        return -1;
    }

    private static boolean isPlayerStorageIndex(int inventoryIndex) {
        return inventoryIndex >= 0 && inventoryIndex < 36;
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

    private static boolean isTextInputFocused(AbstractContainerScreen<?> screen) {
        GuiEventListener focused = screen.getFocused();
        return focused instanceof EditBox;
    }

    private enum ThrowMode {
        NONE, MATCHING, WHOLE_STACK
    }

    private record ThrowTarget(
            AbstractContainerScreen<?> screen,
            AbstractContainerMenu handler,
            Slot visibleSlot,
            Slot effectiveSlot,
            int clickSlotId
    ) {
    }
}
