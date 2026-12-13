package com.yiyihehe.quickcraft.render;

import com.yiyihehe.quickcraft.QuickCraftKeyBindings;
import com.yiyihehe.quickcraft.config.QuickCraftConfigs;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.Element;
import net.minecraft.client.gui.screen.ingame.HandledScreen;

/**
 * 1.21.11 可拖拽按钮基础类（drawIcon 渲染与 Click 鼠标输入）。
 */
public class QuickDraggableButton extends QuickPositionedButton {
    public QuickDraggableButton(
            int x,
            int y,
            int width,
            int height,
            net.minecraft.text.Text message,
            PressAction onPress,
            PositionKey positionKey
    ) {
        super(x, y, width, height, message, onPress, positionKey);
    }

    public static boolean isEditGestureOverCurrentButton() {
        MinecraftClient client = MinecraftClient.getInstance();
        if (!QuickCraftConfigs.isActionButtonDraggingEnabled() || !QuickCraftKeyBindings.isShiftDown()
                || !(client.currentScreen instanceof HandledScreen<?> screen)) {
            return false;
        }
        double mouseX = client.mouse.getX() * client.getWindow().getScaledWidth() / client.getWindow().getWidth();
        double mouseY = client.mouse.getY() * client.getWindow().getScaledHeight() / client.getWindow().getHeight();
        for (Element child : screen.children()) {
            if (child instanceof QuickDraggableButton button && button.isMouseOver(mouseX, mouseY)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean mouseClicked(Click click, boolean doubled) {
        double mouseX = click.x();
        double mouseY = click.y();
        int button = click.button();
        if (!QuickCraftConfigs.isActionButtonDraggingEnabled() || !QuickCraftKeyBindings.isShiftDown() || !this
                .isMouseOver(mouseX, mouseY)) {
            return super.mouseClicked(click, doubled);
        }
        if (button == 0) {
            this.beginDrag(mouseX, mouseY);
            return true;
        }
        if (button == 1) {
            this.resetPosition();
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseDragged(Click click, double deltaX, double deltaY) {
        double mouseX = click.x();
        double mouseY = click.y();
        int button = click.button();
        if (this.isPositionDragging() && button == 0) {
            this.dragTo(mouseX, mouseY);
            return true;
        }
        return super.mouseDragged(click, deltaX, deltaY);
    }

    @Override
    public boolean mouseReleased(Click click) {
        int button = click.button();
        if (this.isPositionDragging() && button == 0) {
            this.finishDrag();
            return true;
        }
        return super.mouseReleased(click);
    }

    @Override
    protected void drawIcon(DrawContext context, int mouseX, int mouseY, float deltaTicks) {
        this.renderButtonContent(context, mouseX, mouseY, deltaTicks);
    }

    protected void renderButtonContent(DrawContext context, int mouseX, int mouseY, float delta) {
        this.drawButton(context);
        this.drawLabel(context.getHoverListener(this, DrawContext.HoverType.NONE));
    }
}
