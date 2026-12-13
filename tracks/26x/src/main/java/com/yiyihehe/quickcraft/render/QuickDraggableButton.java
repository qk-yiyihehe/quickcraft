package com.yiyihehe.quickcraft.render;

import com.mojang.blaze3d.platform.InputConstants;
import com.yiyihehe.quickcraft.QuickCraftKeyBindings;
import com.yiyihehe.quickcraft.QuickClientScreenAccess;
import com.yiyihehe.quickcraft.config.QuickCraftConfigs;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/** 保留正常点击，把 Shift 配合鼠标的操作用于调整布局。 */
public class QuickDraggableButton extends QuickPositionedButton {
    public QuickDraggableButton(
            int x,
            int y,
            int width,
            int height,
            Component message,
            OnPress onPress,
            PositionKey positionKey
    ) {
        super(x, y, width, height, message, onPress, positionKey);
    }

    public static boolean isEditGestureOverCurrentButton() {
        Minecraft client = Minecraft.getInstance();
        if (!QuickCraftConfigs.isActionButtonDraggingEnabled() || !QuickCraftKeyBindings.isShiftDown()
                || !(currentScreen(client) instanceof AbstractContainerScreen<?> screen)) {
            return false;
        }
        double mouseX = client.mouseHandler.getScaledXPos(client.getWindow());
        double mouseY = client.mouseHandler.getScaledYPos(client.getWindow());
        for (GuiEventListener child : screen.children()) {
            if (child instanceof QuickDraggableButton button && button.isMouseOver(mouseX, mouseY)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (!QuickCraftConfigs.isActionButtonDraggingEnabled() || !QuickCraftKeyBindings.isShiftDown() || !this
                .isMouseOver(event.x(), event.y())) {
            return super.mouseClicked(event, doubleClick);
        }
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            this.beginDrag(event.x(), event.y());
            return true;
        }
        if (event.button() == InputConstants.MOUSE_BUTTON_RIGHT) {
            this.resetPosition();
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double deltaX, double deltaY) {
        if (this.isPositionDragging() && event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            this.dragTo(event.x(), event.y());
            return true;
        }
        return super.mouseDragged(event, deltaX, deltaY);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (this.isPositionDragging() && event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            this.finishDrag();
            return true;
        }
        return super.mouseReleased(event);
    }

    @Override
    protected void extractQuickCraft(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
        this.extractDefaultSprite(graphics);
        this.extractDefaultLabel(graphics.textRendererForWidget(this, GuiGraphicsExtractor.HoveredTextEffects.NONE));
    }

    private static Screen currentScreen(Minecraft client) {
        return QuickClientScreenAccess.currentScreen(client);
    }
}
