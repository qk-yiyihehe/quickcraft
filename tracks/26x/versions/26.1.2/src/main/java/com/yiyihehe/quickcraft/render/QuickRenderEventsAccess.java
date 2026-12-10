package com.yiyihehe.quickcraft.render;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.resources.Identifier;

import java.util.function.Consumer;

final class QuickRenderEventsAccess {
    private QuickRenderEventsAccess() {}

    static void attachHudAfter(Identifier after, Identifier id, Consumer<GuiGraphicsExtractor> render) {
        HudElementRegistry.attachElementAfter(after, id, (graphics, tickCounter) -> render.accept(graphics));
    }

    static void afterScreenExtract(Screen screen, Consumer<GuiGraphicsExtractor> render) {
        ScreenEvents.afterExtract(screen).register((shown, graphics, mouseX, mouseY, delta) -> render.accept(graphics));
    }
}
