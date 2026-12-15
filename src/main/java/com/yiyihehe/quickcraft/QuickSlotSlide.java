package com.yiyihehe.quickcraft;

import com.yiyihehe.quickcraft.litematica.QuickLitematicaSelectionDrag;
import com.yiyihehe.quickcraft.mixin.HandledScreenAccessor;
import com.yiyihehe.quickcraft.portablestorage.QuickPortableStoragePanel;
import fi.dy.masa.malilib.hotkeys.IKeybind;
import fi.dy.masa.malilib.hotkeys.KeybindMulti;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.screen.slot.Slot;

import java.util.function.Consumer;

public final class QuickSlotSlide<M extends Enum<M>> {
    private static final int SLOT_SIZE = 18;

    private final HandledScreen<?> screen;
    private final M mode;
    private final QuickSlidePath path;
    private Slot lastSlot;

    QuickSlotSlide(HandledScreen<?> screen, M mode, double x, double y) {
        this.screen = screen;
        this.mode = mode;
        path = new QuickSlidePath(x, y);
        lastSlot = findHoveredSlot(screen, x, y);
    }

    boolean matches(HandledScreen<?> screen, M mode) {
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
        MinecraftClient client = MinecraftClient.getInstance();
        var current = client.currentScreen;
        if (current == null || !client.isWindowFocused()) {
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
        if (current instanceof HandledScreen<?> screen) {
            QuickContainerLock.handleSlotLockDrag(client, x, y);
            QuickPortableStoragePanel.handleSlide(screen, x, y);
            QuickTransfer.handleSlide(client);
            QuickThrow.handleSlide(client);
        }
    }

    static Slot findHoveredSlot(HandledScreen<?> screen, double mouseX, double mouseY) {
        HandledScreenAccessor accessor = (HandledScreenAccessor) screen;
        int guiLeft = accessor.quickcraft$getGuiLeft();
        int guiTop = accessor.quickcraft$getGuiTop();

        for (Slot slot : screen.getScreenHandler().slots) {
            if (isMouseOverSlot(slot, guiLeft, guiTop, mouseX, mouseY) && isVisibleSlot(slot)) {
                return slot;
            }
        }

        return null;
    }

    static boolean isVisibleSlot(Slot slot) {
        return slot.isEnabled() && slot.x >= 0 && slot.y >= 0;
    }

    private static boolean isMouseOverSlot(Slot slot, int guiLeft, int guiTop, double mouseX, double mouseY) {
        int slotLeft = guiLeft + slot.x;
        int slotTop = guiTop + slot.y;
        return mouseX >= slotLeft && mouseX < slotLeft + SLOT_SIZE && mouseY >= slotTop && mouseY < slotTop + SLOT_SIZE;
    }

    static double getMouseX(MinecraftClient client) {
        return client.mouse.getX() * client.getWindow().getScaledWidth() / client.getWindow().getWidth();
    }

    static double getMouseY(MinecraftClient client) {
        return client.mouse.getY() * client.getWindow().getScaledHeight() / client.getWindow().getHeight();
    }
}
