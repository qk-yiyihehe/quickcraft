package com.yiyihehe.quickcraft.mixin;

import com.yiyihehe.quickcraft.QuickContainerCopy;
import com.yiyihehe.quickcraft.QuickMaterialCollector;
import com.yiyihehe.quickcraft.QuickTweakerooHoldUse;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 26.2 由 Gui.setScreen 管理当前界面；连续填充期间阻止后台容器重新显示到前台。
 */
@Mixin(Gui.class)
public abstract class GuiContinuousFillScreenMixin {
    @Inject(method = "setScreen", at = @At("HEAD"), cancellable = true)
    private void quickcraft$suppressBackgroundHandledScreen(Screen screen, CallbackInfo ci) {
        if (screen instanceof AbstractContainerScreen<?> containerScreen
                && (QuickTweakerooHoldUse.INSTANCE.interceptScreen(containerScreen)
                        || QuickContainerCopy.shouldSuppressBackgroundHandledScreenOpen(containerScreen.getMenu())
                        || QuickMaterialCollector.shouldSuppressBackgroundHandledScreenOpen())) {
            ci.cancel();
        }
    }
}
