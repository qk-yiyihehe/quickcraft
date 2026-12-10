package com.yiyihehe.quickcraft.mixin;

import com.yiyihehe.quickcraft.QuickClientScreenAccess;
import com.yiyihehe.quickcraft.litematica.QuickLitematicaContainerVerifier;
import com.yiyihehe.quickcraft.litematica.QuickLitematicaContainerVerifier.SlotMismatchStatus;
import com.yiyihehe.quickcraft.litematica.QuickLitematicaContainerVerifier.SlotOverlay;
import com.yiyihehe.quickcraft.litematica.QuickLitematicaVerifierPalette;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.inventory.SlotWidget;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 26.4 的原版槽位组件负责绘制物品和提示。 */
@Mixin(SlotWidget.class)
public abstract class LitematicaHandledScreenSlotOverlayMixin {
    @Inject(method = "extractWidgetRenderState", at = @At("HEAD"))
    private void quickcraft$drawVerifierBackground(GuiGraphicsExtractor graphics, CallbackInfo ci) {
        SlotWidget widget = (SlotWidget) (Object) this;
        SlotOverlay overlay = quickcraft$findOverlay(widget);
        if (overlay != null) {
            int x = widget.getX() + 1;
            int y = widget.getY() + 1;
            graphics.fill(x, y, x + 16, y + 16, overlay.fillColor());
            quickcraft$outline(graphics, x, y, overlay.borderColor());
        }
    }

    @Inject(method = "extractWidgetRenderState", at = @At("RETURN"))
    private void quickcraft$drawVerifierGhost(GuiGraphicsExtractor graphics, CallbackInfo ci) {
        SlotWidget widget = (SlotWidget) (Object) this;
        SlotOverlay overlay = quickcraft$findOverlay(widget);
        if (!quickcraft$hasMissingGhost(widget, overlay)) {
            return;
        }

        int x = widget.getX() + 1;
        int y = widget.getY() + 1;
        QuickLitematicaContainerVerifier.drawGhostItem(
                graphics, Minecraft.getInstance(), overlay.expectedStack(), x, y, 0, 0,
                QuickLitematicaVerifierPalette.ghostItemAlpha()
        );
        graphics.fill(x, y, x + 16, y + 16, overlay.ghostMaskColor());
        quickcraft$outline(graphics, x, y, overlay.borderColor());
    }

    @Inject(method = "extractTooltipForNextRenderPass", at = @At("RETURN"))
    private void quickcraft$drawVerifierGhostTooltip(GuiGraphicsExtractor graphics, CallbackInfo ci) {
        SlotWidget widget = (SlotWidget) (Object) this;
        Minecraft client = Minecraft.getInstance();
        if (!widget.isHovered() || !(QuickClientScreenAccess.currentScreen(client) instanceof
                AbstractContainerScreen<?> screen) || !screen.getMenu().getCarried().isEmpty()) {
            return;
        }

        SlotOverlay overlay = quickcraft$findOverlay(widget);
        if (quickcraft$hasMissingGhost(widget, overlay)) {
            graphics.setTooltipForNextFrame(client.font, overlay.expectedStack(), graphics.mouseX(), graphics.mouseY());
        }
    }

    @Unique
    @Nullable
    private static SlotOverlay quickcraft$findOverlay(SlotWidget widget) {
        if (widget.slot().isActive() && QuickClientScreenAccess.currentScreen(Minecraft.getInstance()) instanceof
                AbstractContainerScreen<?> screen) {
            return QuickLitematicaContainerVerifier.getSlotOverlayForScreen(screen, widget.slot());
        }
        return null;
    }

    @Unique
    private static boolean quickcraft$hasMissingGhost(SlotWidget widget, @Nullable SlotOverlay overlay) {
        return overlay != null && overlay.status() == SlotMismatchStatus.MISSING
                && widget.slot().getItem().isEmpty() && !overlay.expectedStack().isEmpty();
    }

    @Unique
    private static void quickcraft$outline(GuiGraphicsExtractor graphics, int x, int y, int color) {
        graphics.fill(x, y, x + 16, y + 1, color);
        graphics.fill(x, y + 15, x + 16, y + 16, color);
        graphics.fill(x, y + 1, x + 1, y + 15, color);
        graphics.fill(x + 15, y + 1, x + 16, y + 15, color);
    }
}
