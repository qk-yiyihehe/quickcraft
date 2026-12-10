package com.yiyihehe.quickcraft.mixin;

import com.yiyihehe.quickcraft.litematica.QuickLitematicaContainerMaterials;
import fi.dy.masa.litematica.gui.GuiSchematicBrowserBase;
import fi.dy.masa.litematica.gui.GuiSchematicLoad;
import fi.dy.masa.malilib.gui.widgets.WidgetFileBrowserBase.DirectoryEntry;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 在旧版 Litematica 初始化加载页面或重建按钮后恢复容器材料入口。
 */
@Mixin(value = GuiSchematicLoad.class, remap = false)
public abstract class LitematicaSchematicLoadMixin extends GuiSchematicBrowserBase {
    protected LitematicaSchematicLoadMixin() {
        super(12, 24);
    }

    @Inject(method = "initGui", at = @At("TAIL"), remap = false)
    private void quickcraft$addContainerMaterialButtonOnInit(CallbackInfo ci) {
        this.quickcraft$addContainerMaterialButton();
    }

    /**
     * 某些受支持的 Litematica 版本选择文件时只重建按钮，不再调用 initGui。
     * 可选注入在回调存在时恢复入口；没有该回调的版本仍由 initGui 注入负责。
     */
    @Inject(
            method = "onSelectionChange(Lfi/dy/masa/malilib/gui/widgets/WidgetFileBrowserBase$DirectoryEntry;)V",
            at = @At("TAIL"),
            remap = false,
            require = 0)
    private void quickcraft$addContainerMaterialButtonAfterSelection(DirectoryEntry entry, CallbackInfo ci) {
        this.quickcraft$addContainerMaterialButton();
    }

    @Unique
    private void quickcraft$addContainerMaterialButton() {
        GuiSchematicLoad gui = (GuiSchematicLoad) (Object) this;
        QuickLitematicaContainerMaterials.addLoadScreenButton(gui, this::getListWidget);
    }
}
