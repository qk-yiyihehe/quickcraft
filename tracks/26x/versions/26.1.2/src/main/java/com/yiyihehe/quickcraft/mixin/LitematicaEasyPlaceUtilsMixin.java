package com.yiyihehe.quickcraft.mixin;

import com.yiyihehe.quickcraft.config.QuickCraftConfigs;
import com.yiyihehe.quickcraft.litematica.QuickLitematicaEasyPlaceInteractions;
import fi.dy.masa.litematica.util.EasyPlaceUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.world.InteractionResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 26.1.2 扩展重写后的轻松放置入口，并调整持续放置的同位置缓存。
 */
@Mixin(value = EasyPlaceUtils.class, remap = false)
public abstract class LitematicaEasyPlaceUtilsMixin {
    @Inject(method = "handleEasyPlace", at = @At("HEAD"), cancellable = true, remap = false)
    private static void quickcraft$placeProjectedSourceWater(CallbackInfoReturnable<InteractionResult> cir) {
        InteractionResult result = QuickLitematicaEasyPlaceInteractions.placeProjectedSourceWater(
                Minecraft.getInstance(),
                false
        );
        if (result != null) {
            cir.setReturnValue(result);
        }
    }

    @ModifyConstant(method = "cacheEasyPlacePosition", constant = @Constant(longValue = 2_000_000_000L), remap = false)
    private static long quickcraft$useConfiguredCacheTime(long timeout) {
        return QuickCraftConfigs.isHoldEasyPlaceEnabled() ? 1_000_000L * QuickCraftConfigs.getHoldEasyPlaceCacheTimeMs()
                : timeout;
    }
}
