package com.yiyihehe.quickcraft.mixin;

import com.yiyihehe.quickcraft.QuickBackgroundContainerOpen;
import com.yiyihehe.quickcraft.QuickContainerCopy;
import com.yiyihehe.quickcraft.QuickContainerToolSync;
import com.yiyihehe.quickcraft.QuickTweakerooHoldUse;
import com.yiyihehe.quickcraft.litematica.QuickLitematicaContainerVerifier;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.network.ClientPlayerInteractionManager;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.EntityHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 记录玩家最近一次成功打开的容器位置。
 * 让容器校验能在真正打开容器后回填实时库存内容。
 */
@Mixin(ClientPlayerInteractionManager.class)
public class LitematicaClientPlayerInteractionManagerMixin {
    @Inject(method = "interactBlock", at = @At("HEAD"))
    private void quickcraft$clearPendingContainerUses(
            ClientPlayerEntity player,
            Hand hand,
            BlockHitResult hitResult,
            CallbackInfoReturnable<ActionResult> cir
    ) {
        quickcraft$clearPendingContainerUsesStatic();
    }

    @Inject(method = "interactEntityAtLocation", at = @At("HEAD"))
    private void quickcraft$clearPendingContainerUsesAtLocation(
            PlayerEntity player,
            Entity entity,
            EntityHitResult hitResult,
            Hand hand,
            CallbackInfoReturnable<ActionResult> cir
    ) {
        quickcraft$clearPendingContainerUsesStatic();
    }

    @Inject(method = "interactEntity", at = @At("HEAD"))
    private void quickcraft$clearPendingContainerUsesOnEntity(
            PlayerEntity player,
            Entity entity,
            Hand hand,
            CallbackInfoReturnable<ActionResult> cir
    ) {
        quickcraft$clearPendingContainerUsesStatic();
    }

    @Inject(method = "interactEntity", at = @At("RETURN"))
    private void quickcraft$rememberHopperMinecart(
            PlayerEntity player,
            Entity entity,
            Hand hand,
            CallbackInfoReturnable<ActionResult> cir
    ) {
        var result = cir.getReturnValue();
        if (entity instanceof net.minecraft.entity.vehicle.HopperMinecartEntity && result != null && result.isAccepted()) {
            QuickContainerToolSync.INSTANCE.rememberUse(MinecraftClient.getInstance(), new EntityHitResult(entity));
        }
    }

    private static void quickcraft$clearPendingContainerUsesStatic() {
        QuickBackgroundContainerOpen.INSTANCE.clear();
        QuickLitematicaContainerVerifier.clearPendingContainerUses();
    }

    @Inject(method = "interactBlock", at = @At("RETURN"))
    private void quickcraft$rememberOpenedContainer(
            ClientPlayerEntity player,
            Hand hand,
            BlockHitResult hitResult,
            CallbackInfoReturnable<ActionResult> cir
    ) {
        ActionResult result = cir.getReturnValue();

        if (result != null && result.isAccepted()) {
            QuickContainerToolSync.INSTANCE.rememberUse(MinecraftClient.getInstance(), hitResult);
            QuickTweakerooHoldUse.INSTANCE.rememberUse(MinecraftClient.getInstance(), hitResult);
            com.yiyihehe.quickcraft.litematica.QuickLitematicaContainerFillState.rememberContainerUse(
                    MinecraftClient.getInstance(),
                    hitResult
            );
            com.yiyihehe.quickcraft.litematica.QuickLitematicaEnderChestMaterials.rememberContainerUse(
                    MinecraftClient.getInstance(),
                    hitResult
            );
        }

        if (result != null && result.isAccepted() && !QuickContainerCopy.shouldSuppressContainerVerifierRemember()) {
            QuickLitematicaContainerVerifier.rememberContainerUse(MinecraftClient.getInstance(), hitResult);
        }
    }
}
