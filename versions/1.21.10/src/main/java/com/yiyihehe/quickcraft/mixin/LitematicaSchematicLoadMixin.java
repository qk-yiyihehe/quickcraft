package com.yiyihehe.quickcraft.mixin;

import com.yiyihehe.quickcraft.litematica.QuickLitematicaContainerMaterials;
import com.yiyihehe.quickcraft.litematica.QuickLitematicaMaterialButtons;
import com.yiyihehe.quickcraft.malilib.QuickCraftMovableButton;
import fi.dy.masa.litematica.gui.GuiSchematicBrowserBase;
import fi.dy.masa.litematica.gui.GuiSchematicLoad;
import fi.dy.masa.litematica.gui.widgets.WidgetSchematicBrowser;
import fi.dy.masa.malilib.gui.widgets.WidgetFileBrowserBase.DirectoryEntry;
import fi.dy.masa.malilib.util.StringUtils;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 在 Litematica 加载原理图页面追加“容器材料列表”入口按钮。
 * 点击后把当前选中的原理图交给 QuickLitematicaContainerMaterials 打开。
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
     * 新版 Litematica 会在选择文件时重建按钮栏，必须在回调结束后恢复入口。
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
        if (!QuickLitematicaMaterialButtons.shouldShowContainerLoadButton(gui)) {
            return;
        }

        String label = StringUtils.translate(QuickLitematicaContainerMaterials.BUTTON_KEY);
        int buttonWidth = gui.getStringWidth(label) + 10;
        QuickLitematicaContainerMaterials.ButtonPlacement placement = QuickLitematicaContainerMaterials
                .getButtonPlacement(gui, buttonWidth);
        var button = new QuickCraftMovableButton(
                "litematica.schematicLoad.containerMaterials",
                placement.x(),
                placement.y(),
                buttonWidth,
                20,
                label
        );
        button.place(gui, placement.x(), placement.y());
        button.setHoverStrings(StringUtils.translate(QuickLitematicaContainerMaterials.BUTTON_HOVER_KEY));

        gui.addButton(button, (clickedButton, mouseButton) -> {
            WidgetSchematicBrowser listWidget = this.getListWidget();
            QuickLitematicaContainerMaterials.openForEntry(
                    gui,
                    listWidget != null ? listWidget.getLastSelectedEntry() : null
            );
        });
    }
}
