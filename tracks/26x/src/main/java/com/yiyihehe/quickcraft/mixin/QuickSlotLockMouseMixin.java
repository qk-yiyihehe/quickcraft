package com.yiyihehe.quickcraft.mixin;

import com.mojang.blaze3d.platform.InputConstants;
import com.yiyihehe.quickcraft.QuickContainerLock;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MouseHandler.class)
public abstract class QuickSlotLockMouseMixin {
    // REI 可以在 Screen 的鼠标回调前处理事件，因此弹层必须在原始鼠标入口截获。
    @Inject(method = "onButton", at = @At("HEAD"), cancellable = true)
    private void quickcraft$handleSlotLockButton(long window, MouseButtonInfo input, int action, CallbackInfo ci) {
        Minecraft client = Minecraft.getInstance();
        if (window == client.getWindow().handle() && QuickContainerLock.handleSlotLockEditorButton(
                client, input.button(), action == InputConstants.PRESS
        )) {
            ci.cancel();
        }
    }

    @Inject(method = "onScroll", at = @At("HEAD"), cancellable = true)
    private void quickcraft$handleSlotLockScroll(long window, double horizontal, double vertical, CallbackInfo ci) {
        Minecraft client = Minecraft.getInstance();
        if (window == client.getWindow().handle() && QuickContainerLock.handleSlotLockEditorScroll(
                client, vertical
        )) {
            ci.cancel();
        }
    }
}
