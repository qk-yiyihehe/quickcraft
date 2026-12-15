package com.yiyihehe.quickcraft;

import com.yiyihehe.quickcraft.config.QuickCraftConfigs;
import com.yiyihehe.quickcraft.gui.QuickCraftConfigScreen;
import com.yiyihehe.quickcraft.mixin.CreativeSlotAccessor;
import fi.dy.masa.malilib.hotkeys.IKeybind;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.Element;
import net.minecraft.client.gui.screen.ingame.AnvilScreen;
import net.minecraft.client.gui.screen.ingame.CreativeInventoryScreen;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.inventory.Inventory;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.Slot;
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
public final class QuickThrow implements ClientModInitializer {
    private static final Set<Integer> pressedKeyboardKeys = new HashSet<>();

    private static QuickSlotSlide<ThrowMode> slide;

    @Override
    public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(this::onClientTick);
        QuickThrowAccess.registerInputHandler();
    }

    public static boolean handleKeyInput(int keyCode, boolean eventKeyState) {
        return QuickContainerLock.callForAction(QuickSlotLockAction.QUICK_THROW, () -> handleKeyInputWithSlotPolicy(keyCode, eventKeyState));
    }

    private static boolean handleKeyInputWithSlotPolicy(int keyCode, boolean eventKeyState) {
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

        MinecraftClient client = MinecraftClient.getInstance();
        if (!(client.currentScreen instanceof HandledScreen<?> screen) || !canUseQuickThrow(client, screen)) {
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
            HandledScreen<?> screen
    ) {
        if (!QuickCraftKeyBindings.isHotkeyDown(keybind) || !isRepeatTriggerKey(keybind, keyCode)) {
            return false;
        }

        MinecraftClient client = MinecraftClient.getInstance();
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
        MinecraftClient client = MinecraftClient.getInstance();
        return QuickCraftConfigs.isQuickThrowEnabled() && client != null && client.currentScreen instanceof AnvilScreen
                && (QuickCraftKeyBindings.isHotkeyDown(QuickCraftConfigs.Hotkeys.DROP_MATCHING.getKeybind())
                        || QuickCraftKeyBindings.isHotkeyDown(QuickCraftConfigs.Hotkeys.DROP_WHOLE_STACK.getKeybind()));
    }

    private void onClientTick(MinecraftClient client) {
        if (!client.isWindowFocused()) {
            pressedKeyboardKeys.clear();
        }
        QuickContainerLock.runForAction(QuickSlotLockAction.QUICK_THROW, () -> updateSlide(client));
    }

    static void handleSlide(MinecraftClient client) {
        if (slide != null) {
            QuickContainerLock.runForAction(QuickSlotLockAction.QUICK_THROW, () -> updateSlide(client));
        }
    }

    private static void updateSlide(MinecraftClient client) {
        ThrowMode mode = getHeldThrowMode();
        if (mode == ThrowMode.NONE || !client.isWindowFocused()
                || !(client.currentScreen instanceof HandledScreen<?> screen)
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
        MinecraftClient client = MinecraftClient.getInstance();
        if (!(client.currentScreen instanceof HandledScreen<?> screen) || !canUseQuickThrow(client, screen)) {
            return false;
        }

        return startSlide(client, screen, mode);
    }

    private static boolean canUseQuickThrow(MinecraftClient client, HandledScreen<?> screen) {
        return QuickCraftConfigs.isQuickThrowEnabled() && !QuickCraftConfigScreen.isOpen(client)
                && (!isTextInputFocused(screen) || screen instanceof AnvilScreen) && client.player != null
                && client.interactionManager != null;
    }

    private static boolean startSlide(MinecraftClient client, HandledScreen<?> screen, ThrowMode mode) {
        slide = new QuickSlotSlide<>(screen, mode, getMouseX(client), getMouseY(client));
        Slot slot = slide.currentSlot();
        return slot != null && processHoveredSlot(screen, slot, mode);
    }

    private static boolean processHoveredSlot(
            HandledScreen<?> screen,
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

    private static boolean dropAllMatchingStacks(HandledScreen<?> screen, ThrowTarget hoveredTarget) {
        ItemStack template = hoveredTarget.visibleSlot().getStack();
        if (template.isEmpty()) {
            return false;
        }

        Inventory targetInventory = hoveredTarget.effectiveSlot().inventory;

        List<ThrowTarget> matchingTargets = new ArrayList<>();
        for (Slot slot : screen.getScreenHandler().slots) {
            ThrowTarget target = getQuickThrowTarget(screen, slot);
            if (target == null || target.effectiveSlot().inventory != targetInventory) {
                continue;
            }
            if (!ItemStack.areItemsAndComponentsEqual(target.visibleSlot().getStack(), template)) {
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
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player == null || client.interactionManager == null) {
            return;
        }

        QuickThrowAccess.dropWholeStack(client, target);
    }

    private static ThrowTarget getQuickThrowTarget(HandledScreen<?> screen, Slot slot) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player == null) {
            return null;
        }
        if (!isVisibleSlot(slot) || !slot.hasStack() || !slot.canTakeItems(client.player)) {
            return null;
        }

        Slot effectiveSlot = unwrapCreativeSlot(slot);
        ScreenHandler handler = screen.getScreenHandler();
        int clickSlotId;
        if (screen instanceof CreativeInventoryScreen) {
            if (!(effectiveSlot.inventory instanceof PlayerInventory) || !isPlayerStorageIndex(
                    effectiveSlot.getIndex()
            )) {
                return null;
            }
            // 创造界面只允许处理解包后的玩家真实背包槽，避免误碰上方创造物品列表。
            handler = client.player.playerScreenHandler;
            clickSlotId = getMatchingInventorySlotId(handler, effectiveSlot);
        } else {
            clickSlotId = getClickSlotId(handler, effectiveSlot);
        }

        if (clickSlotId < 0 || QuickContainerLock.isLockedSlot(handler, effectiveSlot)) {
            return null;
        }
        return new ThrowTarget(screen, handler, slot, effectiveSlot, clickSlotId);
    }

    private static boolean shouldUseVanillaCreativeThrow(HandledScreen<?> screen, Slot slot) {
        if (!(screen instanceof CreativeInventoryScreen) || slot == null) {
            return false;
        }

        Slot effectiveSlot = unwrapCreativeSlot(slot);
        return !(effectiveSlot.inventory instanceof PlayerInventory) || !isPlayerStorageIndex(effectiveSlot.getIndex());
    }

    private static int getClickSlotId(ScreenHandler handler, Slot slot) {
        int slotIndex = handler.slots.indexOf(slot);
        return slotIndex >= 0 ? slotIndex : -1;
    }

    private static int getMatchingInventorySlotId(ScreenHandler handler, Slot slot) {
        for (int i = 0; i < handler.slots.size(); i++) {
            Slot candidate = handler.slots.get(i);
            if (candidate.inventory == slot.inventory && candidate.getIndex() == slot.getIndex()) {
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

    private static boolean isTextInputFocused(HandledScreen<?> screen) {
        Element focused = screen.getFocused();
        return focused instanceof TextFieldWidget;
    }

    private enum ThrowMode {
        NONE, MATCHING, WHOLE_STACK
    }

    public record ThrowTarget(
            HandledScreen<?> screen,
            ScreenHandler handler,
            Slot visibleSlot,
            Slot effectiveSlot,
            int clickSlotId
    ) {
    }
}
