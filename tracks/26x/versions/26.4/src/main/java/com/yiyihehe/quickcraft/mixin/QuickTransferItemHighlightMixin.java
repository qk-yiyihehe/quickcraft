package com.yiyihehe.quickcraft.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import com.yiyihehe.quickcraft.QuickTransfer;
import com.yiyihehe.quickcraft.config.QuickCraftConfigs;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.inventory.SlotGroup;
import net.minecraft.client.gui.components.inventory.SlotWidget;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.Slot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(AbstractContainerScreen.class)
public abstract class QuickTransferItemHighlightMixin {
    @WrapOperation(
            method = "extractSlots",
            at = @At(value = "INVOKE", target =
                    "Lnet/minecraft/client/gui/components/inventory/SlotGroup;extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V"))
    private void quickcraft$drawMatchingTransferHighlight(
            SlotGroup group,
            GuiGraphicsExtractor graphics,
            Operation<Void> original,
            @Share("matchingTransferResolved") LocalBooleanRef resolved,
            @Share("matchingTransferHovered") LocalRef<Slot> hovered
    ) {
        AbstractContainerScreen<?> screen = (AbstractContainerScreen<?>) (Object) this;
        if (!resolved.get()) {
            hovered.set(QuickTransfer.resolveHighlightSlot(screen));
            resolved.set(true);
        }

        for (SlotWidget widget : group.children()) {
            if (widget.slot().isActive() && QuickTransfer.shouldHighlightMatchingSlot(screen, widget.slot(), hovered.get())) {
                int x = widget.getX() + 1;
                int y = widget.getY() + 1;
                graphics.fill(x, y, x + 16, y + 16,
                        QuickCraftConfigs.ContainerTools.MATCHING_TRANSFER_HIGHLIGHT_COLOR.getIntegerValue());
            }
        }
        original.call(group, graphics);
    }
}
