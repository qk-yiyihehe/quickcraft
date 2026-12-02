package com.yiyihehe.quickcraft.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.yiyihehe.quickcraft.QuickCrossBoxSort;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;
import net.minecraft.client.gui.screen.recipebook.AnimatedResultButton;
import net.minecraft.screen.ScreenHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(AnimatedResultButton.class)
public abstract class AnimatedResultButtonMixin {
    @ModifyExpressionValue(
            method = "showResultCollection",
            at = @At(
                    value = "FIELD",
                    target = "Lnet/minecraft/client/network/ClientPlayerEntity;currentScreenHandler:Lnet/minecraft/screen/ScreenHandler;"
            )
    )
    private ScreenHandler quickcraft$useInventoryRecipeMenu(ScreenHandler handler) {
        // 后台开盒会切换玩家菜单，前台背包的配方书仍属于背包菜单。
        if (MinecraftClient.getInstance().currentScreen instanceof InventoryScreen screen
                && QuickCrossBoxSort.blocksInventoryInput(screen)) {
            return screen.getScreenHandler();
        }
        return handler;
    }
}
