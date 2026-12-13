package com.yiyihehe.quickcraft;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.util.Identifier;

/**
 * 1.21.3 容器快捷栏槽位访问与 RenderLayer 材质绘制适配器。
 */
public final class QuickContainerLockAccess {
    // 槽内物品和数量位于 Z=250/300；350 位于它们上方、光标物品和提示框下方。
    private static final float SLOT_OVERLAY_Z = 350.0F;

    private QuickContainerLockAccess() {}

    public static int getSelectedSlot(PlayerInventory inventory) {
        return inventory.selectedSlot;
    }

    public static void renderSlotLockIcon(
            DrawContext context,
            Identifier texture,
            int left,
            int top,
            int width,
            int height,
            int textureWidth,
            int textureHeight
    ) {
        context.getMatrices().push();
        try {
            context.getMatrices().translate(0.0F, 0.0F, SLOT_OVERLAY_Z);
            context.drawTexture(
                    RenderLayer::getGuiTextured,
                    texture,
                    left,
                    top,
                    0.0F,
                    0.0F,
                    width,
                    height,
                    textureWidth,
                    textureHeight,
                    textureWidth,
                    textureHeight
            );
        } finally {
            context.getMatrices().pop();
        }
    }

    static void renderPanel(DrawContext context, Runnable drawPanel) {
        context.getMatrices().push();
        try {
            context.getMatrices().translate(0.0F, 0.0F, SLOT_OVERLAY_Z);
            drawPanel.run();
        } finally {
            context.getMatrices().pop();
        }
    }

    public static void drawPanelSprite(DrawContext context, Identifier sprite, int x, int y, int width, int height) {
        context.drawGuiTexture(RenderLayer::getGuiTextured, sprite, x, y, width, height);
    }
}
