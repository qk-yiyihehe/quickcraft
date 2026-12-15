package com.yiyihehe.quickcraft;

import com.yiyihehe.quickcraft.litematica.QuickLitematicaSelectionDrag;
import com.yiyihehe.quickcraft.mixin.HandledScreenAccessor;
import com.yiyihehe.quickcraft.portablestorage.QuickPortableStoragePanel;
import fi.dy.masa.malilib.hotkeys.IKeybind;
import fi.dy.masa.malilib.hotkeys.KeybindMulti;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.Slot;

import java.util.function.Consumer;

public final class QuickSlotSlide<M extends Enum<M>> {
    private static final int SLOT_SIZE = 18;

    private final AbstractContainerScreen<?> screen;
    private final M mode;
    private final QuickSlidePath path;
    private Slot lastSlot;

    QuickSlotSlide(AbstractContainerScreen<?> screen, M mode, double x, double y) {
        this.screen = screen;
        this.mode = mode;
        path = new QuickSlidePath(x, y);
        lastSlot = findHoveredSlot(screen, x, y);
    }

    boolean matches(AbstractContainerScreen<?> screen, M mode) {
        return this.screen == screen && this.mode == mode;
    }

    Slot currentSlot() {
        return lastSlot;
    }

    void move(double x, double y, Consumer<Slot> action) {
        path.move(x, y, (px, py) -> {
            Slot slot = findHoveredSlot(screen, px, py);
            if (slot != lastSlot) {
                lastSlot = slot;
                if (slot != null) {
                    action.accept(slot);
                }
            }
        });
    }

    static boolean isSlideHotkeyDown(IKeybind keybind) {
        // 热键缓存可能在松键后仍为按下，滑动操作前核对实际按键。
        if (!QuickCraftKeyBindings.isHotkeyDown(keybind)) {
            return false;
        }
        for (int key : keybind.getKeys()) {
            if (!KeybindMulti.isKeyDown(key)) {
                return false;
            }
        }
        return true;
    }

    public static void onMouseMove() {
        Minecraft client = Minecraft.getInstance();
        var current = QuickClientScreenAccess.currentScreen(client);
        if (current == null || !client.getWindow().isFocused()) {
            QuickLitematicaSelectionDrag.stop();
            return;
        }
        double x = getMouseX(client);
        double y = getMouseY(client);
        if (QuickContainerLock.hasSlotLockPanel(current)) {
            QuickContainerLock.handleSlotLockEditorMove(client, y);
            return;
        }
        QuickLitematicaSelectionDrag.move(current, x, y);
        if (current instanceof AbstractContainerScreen<?> screen) {
            QuickContainerLock.handleSlotLockDrag(client, x, y);
            QuickPortableStoragePanel.handleSlide(screen, x, y);
            QuickTransfer.handleSlide(client);
            QuickThrow.handleSlide(client);
        }
    }

    static Slot findHoveredSlot(AbstractContainerScreen<?> screen, double mouseX, double mouseY) {
        HandledScreenAccessor accessor = (HandledScreenAccessor) screen;
        int guiLeft = accessor.quickcraft$getGuiLeft();
        int guiTop = accessor.quickcraft$getGuiTop();

        for (Slot slot : screen.getMenu().slots) {
            if (isMouseOverSlot(slot, guiLeft, guiTop, mouseX, mouseY) && isVisibleSlot(slot)) {
                return slot;
            }
        }

        return null;
    }

    static boolean isVisibleSlot(Slot slot) {
        return slot.isActive() && slot.x >= 0 && slot.y >= 0;
    }

    private static boolean isMouseOverSlot(Slot slot, int guiLeft, int guiTop, double mouseX, double mouseY) {
        int slotLeft = guiLeft + slot.x;
        int slotTop = guiTop + slot.y;
        return mouseX >= slotLeft && mouseX < slotLeft + SLOT_SIZE && mouseY >= slotTop && mouseY < slotTop + SLOT_SIZE;
    }

    static double getMouseX(Minecraft client) {
        return client.mouseHandler.getScaledXPos(client.getWindow());
    }

    static double getMouseY(Minecraft client) {
        return client.mouseHandler.getScaledYPos(client.getWindow());
    }
}
