package com.yiyihehe.quickcraft.mixin;

import com.yiyihehe.quickcraft.QuickContainerLock;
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
