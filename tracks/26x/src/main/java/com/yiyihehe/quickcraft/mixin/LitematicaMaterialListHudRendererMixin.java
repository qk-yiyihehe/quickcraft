package com.yiyihehe.quickcraft.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.google.common.collect.ImmutableList;
import com.yiyihehe.quickcraft.litematica.QuickLitematicaContainerMaterials;
import com.yiyihehe.quickcraft.litematica.QuickLitematicaMaterialLists;
import fi.dy.masa.litematica.materials.MaterialListBase;
import fi.dy.masa.litematica.materials.MaterialListEntry;
import java.util.List;
import fi.dy.masa.litematica.materials.MaterialListHudRenderer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * 在容器校验接管槽位高亮时，临时关闭 Litematica 原版材料 HUD 的槽位提示。
 * 避免两套蓝色高亮叠在一起。
 */
@Mixin(value = MaterialListHudRenderer.class, remap = false)
public class LitematicaMaterialListHudRendererMixin implements QuickLitematicaMaterialLists.HudMaterialList {
    @Shadow
    @Final
    protected MaterialListBase materialList;

    @Override
    public MaterialListBase quickcraft$getMaterialList() {
        return this.materialList;
    }

    @WrapOperation(
            method = "render",
            at = @At(
                    value = "INVOKE",
                    target = "Lfi/dy/masa/litematica/materials/MaterialListBase;getMaterialsAll()Lcom/google/common/collect/ImmutableList;"))
    private ImmutableList<MaterialListEntry> quickcraft$targetHudMaterials(
            MaterialListBase list,
            Operation<ImmutableList<MaterialListEntry>> original
    ) {
        return list instanceof QuickLitematicaContainerMaterials.ContainerMaterialRequestSource source ? ImmutableList
                .copyOf(source.quickcraft$getHudMaterialsAll(true))
                : ImmutableList.copyOf(
                        com.yiyihehe.quickcraft.litematica.QuickLitematicaProjectionMaterials.hud(
                                list,
                                false,
                                false,
                                () -> original.call(list)
                        )
                );
    }

    @WrapOperation(
            method = "render",
            at = @At(
                    value = "INVOKE",
                    target = "Lfi/dy/masa/litematica/materials/MaterialListBase;getMaterialsMissingOnly(Z)Ljava/util/List;"))
    private List<MaterialListEntry> quickcraft$targetHudMissing(
            MaterialListBase list,
            boolean refresh,
            Operation<List<MaterialListEntry>> original
    ) {
        var entries = list instanceof QuickLitematicaContainerMaterials.ContainerMaterialRequestSource source ? source
                .quickcraft$getHudMaterialsMissing(refresh)
                : com.yiyihehe.quickcraft.litematica.QuickLitematicaProjectionMaterials.hud(
                        list,
                        true,
                        refresh,
                        () -> original.call(list, refresh)
                );
        return com.yiyihehe.quickcraft.litematica.QuickLitematicaEnderChestMaterials.hud(list, entries, refresh);
    }

}
