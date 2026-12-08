package com.yiyihehe.quickcraft.portablestorage;

import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.text.Text;

import java.util.List;

final class QuickPortableStorageTooltip {
    private QuickPortableStorageTooltip() {
    }

    static void draw(DrawContext graphics, TextRenderer renderer, List<Text> lines, int x, int y) {
        graphics.drawTooltip(renderer, lines, x, y);
    }
}
