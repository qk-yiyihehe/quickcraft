package com.yiyihehe.quickcraft.mixin;

import com.yiyihehe.quickcraft.litematica.QuickLitematicaContainerMaterials;
import fi.dy.masa.litematica.gui.GuiSchematicBrowserBase;
import fi.dy.masa.litematica.gui.GuiSchematicLoad;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = GuiSchematicLoad.class, remap = false)
public abstract class LitematicaSchematicLoadMixin extends GuiSchematicBrowserBase {
    protected LitematicaSchematicLoadMixin() {
        super(12, 24);
    }

    @Inject(method = "createButtons", at = @At("TAIL"))
    private void quickcraft$addContainerMaterialButton(CallbackInfo ci) {
        GuiSchematicLoad gui = (GuiSchematicLoad) (Object) this;
        var button = QuickLitematicaContainerMaterials.addLoadScreenButton(gui, this::getListWidget);
        if (button != null) {
            // Litematica 切换文件时只移除登记在缓存里的按钮。
            this.addCachedButton(button);
        }
    }
}
