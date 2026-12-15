package com.yiyihehe.quickcraft.mixin;

import com.yiyihehe.quickcraft.QuickContainerLock;
import com.yiyihehe.quickcraft.QuickSlotSlide;
import net.minecraft.client.input.MouseInput;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.Mouse;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Mouse.class)
public abstract class QuickSlotLockMouseMixin {
    // malilib 的移动回调可能早于原版写入新坐标，必须在写入后读取这一段轨迹。
    @Inject(method = "onCursorPos", at = @At("RETURN"))
    private void quickcraft$slideSlots(CallbackInfo ci) {
        QuickSlotSlide.onMouseMove();
    }

    // REI 可以在 Screen 的鼠标回调前处理事件，因此弹层必须在原始鼠标入口截获。
    @Inject(method = "onMouseButton", at = @At("HEAD"), cancellable = true)
    private void quickcraft$handleSlotLockButton(long window, MouseInput input, int action, CallbackInfo ci) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (window == client.getWindow().getHandle() && QuickContainerLock.handleSlotLockEditorButton(
                client, input.button(), action == GLFW.GLFW_PRESS
        )) {
            ci.cancel();
        }
    }

    @Inject(method = "onMouseScroll", at = @At("HEAD"), cancellable = true)
    private void quickcraft$handleSlotLockScroll(long window, double horizontal, double vertical, CallbackInfo ci) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (window == client.getWindow().getHandle() && QuickContainerLock.handleSlotLockEditorScroll(
                client, vertical
        )) {
            ci.cancel();
        }
    }
}
