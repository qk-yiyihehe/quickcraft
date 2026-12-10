package com.yiyihehe.quickcraft.render;

import com.yiyihehe.quickcraft.QuickGuiAccess;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

public final class QuickSortButton extends QuickCompactIconButton {
    private static final Identifier ICON = Identifier.fromNamespaceAndPath("quickcraft", "textures/gui/quick_sort.png");

    public QuickSortButton(int x, int y, OnPress onPress, PositionKey positionKey, Component tooltip) {
        super(x, y, tooltip, onPress, positionKey);
    }

    @Override
    protected void extractIcon(GuiGraphicsExtractor context, int x, int y, boolean hovered) {
        QuickGuiAccess.blit(context, ICON, x, y, 0.0F, 0.0F, 10, 10, 10, 10);
    }
}
