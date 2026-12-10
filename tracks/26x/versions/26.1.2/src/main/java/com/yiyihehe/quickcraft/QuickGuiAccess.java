package com.yiyihehe.quickcraft;

import com.yiyihehe.quickcraft.mixin.CreativeInventoryScreenInvoker;

import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;

import java.util.function.BiConsumer;

public final class QuickGuiAccess {
    private QuickGuiAccess() {}

    public static void clickCreativeSlot(
            CreativeModeInventoryScreen screen, Slot slot, int slotId, int button, ContainerInput actionType
    ) {
        ((CreativeInventoryScreenInvoker) screen).quickcraft$invokeOnMouseClick(slot, slotId, button, actionType);
    }

    public static void blit(
            GuiGraphicsExtractor graphics,
            Identifier texture,
            int x,
            int y,
            float u,
            float v,
            int width,
            int height,
            int textureWidth,
            int textureHeight
    ) {
        blit(graphics, texture, x, y, u, v, width, height, width, height, textureWidth, textureHeight);
    }

    public static void blit(
            GuiGraphicsExtractor graphics,
            Identifier texture,
            int x,
            int y,
            float u,
            float v,
            int width,
            int height,
            int regionWidth,
            int regionHeight,
            int textureWidth,
            int textureHeight
    ) {
        graphics.blit(RenderPipelines.GUI_TEXTURED, texture, x, y, u, v, width, height, regionWidth, regionHeight,
                textureWidth, textureHeight);
    }

    public static void blitSprite(
            GuiGraphicsExtractor graphics, Identifier sprite, int x, int y, int width, int height
    ) {
        graphics.blitSprite(RenderPipelines.GUI_TEXTURED, sprite, x, y, width, height);
    }

    public static boolean isVisible(AbstractWidget widget) {
        return widget.visible;
    }

    public static void setVisible(AbstractWidget widget, boolean visible) {
        widget.visible = visible;
    }

    public static void extractWidget(
            AbstractWidget widget, GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta
    ) {
        widget.extractRenderState(graphics, mouseX, mouseY, delta);
    }

    public static void beforeScreenExtract(Screen screen, BiConsumer<Integer, Integer> hook) {
        ScreenEvents.beforeExtract(screen).register((shown, graphics, x, y, delta) -> hook.accept(x, y));
    }

    public abstract static class ExtractingScreen extends Screen {
        protected ExtractingScreen(Component title) {
            super(title);
        }

        @Override
        public final void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
            this.extractQuickCraft(graphics, mouseX, mouseY, delta);
        }

        protected abstract void extractQuickCraft(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta);

        protected final void extractVanilla(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
            super.extractRenderState(graphics, mouseX, mouseY, delta);
        }
    }

    public abstract static class CustomButton extends Button {
        protected CustomButton(
                int x, int y, int width, int height, Component message, OnPress onPress, CreateNarration narration
        ) {
            super(x, y, width, height, message, onPress, narration);
        }

        @Override
        protected final void extractContents(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
            this.extractQuickCraft(graphics, mouseX, mouseY);
        }

        protected abstract void extractQuickCraft(GuiGraphicsExtractor graphics, int mouseX, int mouseY);
    }

    public abstract static class PlainButton extends Button.Plain {
        protected PlainButton(
                int x, int y, int width, int height, Component message, OnPress onPress, CreateNarration narration
        ) {
            super(x, y, width, height, message, onPress, narration);
        }

        @Override
        protected final void extractContents(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
            super.extractContents(graphics, mouseX, mouseY, delta);
            this.extractQuickCraft(graphics, mouseX, mouseY);
        }

        protected abstract void extractQuickCraft(GuiGraphicsExtractor graphics, int mouseX, int mouseY);
    }
}
