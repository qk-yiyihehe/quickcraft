package com.yiyihehe.quickcraft.mixin;

import com.yiyihehe.quickcraft.QuickCrossBoxSort;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(InventoryScreen.class)
public abstract class InventoryRecipeBookInputMixin {
    @Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true)
    private void quickcraft$blockRecipeClicksDuringSort(
            double mouseX,
            double mouseY,
            int button,
            CallbackInfoReturnable<Boolean> cir
    ) {
        // 1.21 的配方书先处理点击，随后才调用 HandledScreen 的输入拦截。
        if (QuickCrossBoxSort.blocksInventoryInput((InventoryScreen) (Object) this)) {
            cir.setReturnValue(true);
        }
    }
}
