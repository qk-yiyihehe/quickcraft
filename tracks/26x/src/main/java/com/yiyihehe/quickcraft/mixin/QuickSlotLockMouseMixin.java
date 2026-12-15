package com.yiyihehe.quickcraft.mixin;

import com.mojang.blaze3d.platform.InputConstants;
import com.yiyihehe.quickcraft.QuickContainerLock;
import com.yiyihehe.quickcraft.QuickSlotSlide;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MouseHandler.class)
public abstract class QuickSlotLockMouseMixin {
    // malilib 的移动回调可能早于原版写入新坐标，必须在写入后读取这一段轨迹。
    @Inject(method = "onMove", at = @At("RETURN"))
    private void quickcraft$slideSlots(CallbackInfo ci) {
        QuickSlotSlide.onMouseMove();
    }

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
