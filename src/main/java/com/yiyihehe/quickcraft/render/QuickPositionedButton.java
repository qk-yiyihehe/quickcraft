package com.yiyihehe.quickcraft.render;

import com.yiyihehe.quickcraft.config.QuickCraftConfigs;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.widget.ButtonWidget;

public abstract class QuickPositionedButton extends ButtonWidget {
    public enum PositionKey {
        CONTAINER_LOCK("containerLock"), INVENTORY_LOCK("inventoryLock"), BACKPACK_LOCK("backpackLock"), QUICK_STASH(
                "quickStash"), PORTABLE_STORAGE("portableStorage"), INVENTORY_SHULKER_STASH("inventoryShulkerStash"),
        CONTAINER_SORT("containerSort"), INVENTORY_SORT("inventorySort"), BACKPACK_SORT("backpackSort"),
        BACKPACK_CROSS_BOX_SORT_PURE("backpackCrossBoxSortPure"), BACKPACK_CROSS_BOX_SORT_COMPACT(
                "backpackCrossBoxSortCompact"), CONTAINER_CROSS_BOX_SORT_PURE("containerCrossBoxSortPure"),
        CONTAINER_CROSS_BOX_SORT_COMPACT("containerCrossBoxSortCompact"), INVENTORY_CROSS_BOX_SORT_PURE(
                "inventoryCrossBoxSortPure"), INVENTORY_CROSS_BOX_SORT_COMPACT("inventoryCrossBoxSortCompact"),
        QUICK_RETRIEVE("quickRetrieve"), WORKBENCH_CRAFT("workbenchCraft"), WORKBENCH_MODE("workbenchMode"),
        WORKBENCH_OUTPUT("workbenchOutput"), BACKPACK_CRAFT("backpackCraft"), STONECUTTER_CRAFT("stonecutterCraft"),
        STONECUTTER_MODE("stonecutterMode"), STONECUTTER_OUTPUT("stonecutterOutput");

        private final String configKey;

        PositionKey(String configKey) {
            this.configKey = configKey;
        }
    }

    private final PositionKey positionKey;
    private int defaultX;
    private int defaultY;
    private int otherRowOffset;
    private double grabOffsetX;
    private double grabOffsetY;
    private boolean dragging;
    private boolean consumeRightRelease;

    protected QuickPositionedButton(
            int x,
            int y,
            int width,
            int height,
            net.minecraft.text.Text message,
            PressAction onPress,
            PositionKey positionKey
    ) {
        super(x, y, width, height, message, onPress, DEFAULT_NARRATION_SUPPLIER);
        this.positionKey = positionKey;
        this.setDefaultPosition(x, y);
    }

    void setOtherRowOffset(int offset) {
        this.otherRowOffset = offset;
    }

    public void setDefaultPosition(int x, int y) {
        this.defaultX = x;
        // 给槽位上沿留出一像素间隔，两排共用同一个修正。
        this.defaultY = y - 1;
        if (!this.dragging) {
            QuickCraftConfigs.ButtonOffset offset = QuickCraftConfigs.getActionButtonOffset(this.positionKey.configKey);
            int dy = QuickContainerButtons.resolveOffsetY(offset, this.otherRowOffset);
            this.setClampedPosition(x + offset.x(), this.defaultY + dy);
        }
    }

    protected void beginDrag(double mouseX, double mouseY) {
        this.dragging = true;
        this.grabOffsetX = mouseX - this.getX();
        this.grabOffsetY = mouseY - this.getY();
    }

    protected void dragTo(double mouseX, double mouseY) {
        this.setClampedPosition(
                (int) Math.round(mouseX - this.grabOffsetX),
                (int) Math.round(mouseY - this.grabOffsetY)
        );
    }

    protected void finishDrag() {
        this.dragging = false;
        QuickCraftConfigs.setActionButtonOffset(
                this.positionKey.configKey,
                this.getX() - this.defaultX,
                this.getY() - this.defaultY,
                Math.abs(this.otherRowOffset)
        );
        QuickCraftConfigs.saveToFile();
    }

    protected void resetPosition() {
        QuickCraftConfigs.resetActionButtonOffset(this.positionKey.configKey);
        this.setClampedPosition(this.defaultX, this.defaultY);
        QuickCraftConfigs.saveToFile();
        this.consumeRightRelease = true;
    }

    public boolean isPositionDragging() {
        return this.dragging;
    }

    public boolean consumeRightRelease() {
        if (!this.consumeRightRelease) {
            return false;
        }
        this.consumeRightRelease = false;
        return true;
    }

    private void setClampedPosition(int x, int y) {
        MinecraftClient client = MinecraftClient.getInstance();
        int screenWidth = client.getWindow().getScaledWidth();
        int screenHeight = client.getWindow().getScaledHeight();
        int minX = 2;
        int maxX = Math.max(minX, screenWidth - this.getWidth() - 2);
        int minY = 2;
        int maxY = Math.max(minY, screenHeight - this.getHeight() - 2);
        this.setX(Math.max(minX, Math.min(x, maxX)));
        this.setY(Math.max(minY, Math.min(y, maxY)));
    }
}
