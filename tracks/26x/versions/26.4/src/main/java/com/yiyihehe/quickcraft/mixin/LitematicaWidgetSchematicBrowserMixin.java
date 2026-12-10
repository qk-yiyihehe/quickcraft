package com.yiyihehe.quickcraft.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import com.yiyihehe.quickcraft.config.QuickCraftConfigs;
import com.yiyihehe.quickcraft.litematica.QuickLitematicaPreview3D;
import fi.dy.masa.litematica.gui.GuiSchematicBrowserBase;
import fi.dy.masa.litematica.gui.Icons;
import fi.dy.masa.litematica.gui.widgets.WidgetSchematicBrowser;
import fi.dy.masa.litematica.util.FileType;
import fi.dy.masa.malilib.gui.interfaces.IDirectoryCache;
import fi.dy.masa.malilib.gui.interfaces.ISelectionListener;
import fi.dy.masa.malilib.gui.widgets.WidgetFileBrowserBase;
import fi.dy.masa.malilib.render.GuiContext;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.renderer.texture.TextureResources;
import net.minecraft.resources.Identifier;
import org.apache.commons.lang3.tuple.Pair;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

@Mixin(value = WidgetSchematicBrowser.class, remap = false)
public abstract class LitematicaWidgetSchematicBrowserMixin extends WidgetFileBrowserBase {
    @Shadow
    @Final
    protected GuiSchematicBrowserBase parent;

    @Shadow
    @Final
    protected int infoWidth;

    @Shadow
    @Final
    protected int infoHeight;

    @Shadow
    @Final
    protected Map<Path, Pair<Identifier, TextureResources>> cachedPreviewImageResources;

    protected LitematicaWidgetSchematicBrowserMixin(
            int x,
            int y,
            int width,
            int height,
            IDirectoryCache cache,
            String browserContext,
            Path defaultDirectory,
            @Nullable ISelectionListener<DirectoryEntry> selectionListener
    ) {
        super(
                x,
                y,
                width,
                height,
                cache,
                browserContext,
                defaultDirectory,
                selectionListener,
                Icons.FILE_ICON_LITEMATIC
        );
    }

    @Inject(
            method = "drawSelectedSchematicInfo",
            at = @At(
                    value = "FIELD",
                    target = "Lfi/dy/masa/litematica/gui/widgets/WidgetSchematicBrowser;cachedPreviewImages:Ljava/util/Map;"),
            cancellable = true,
            remap = false)
    private void quickcraft$drawSchematicPreviews(
            GuiContext drawContext,
            DirectoryEntry entry,
            CallbackInfo ci,
            @Local(ordinal = 0) int textX,
            @Local(ordinal = 1) int textBottom
    ) {
        // Litematica 0.30.0 在上传后关闭 NativeImage。说明文字已经绘制，缩略图只使用 GPU 纹理。
        var preview = this.cachedPreviewImageResources.get(entry.getFullPath());
        var texture = preview == null ? null : preview.getRight().texture();
        boolean hasEmbeddedPreview = texture != null && !texture.isClosed();
        if (hasEmbeddedPreview && !this.quickcraft$shouldReplaceNativePreview(entry)) {
            this.quickcraft$drawThumbnail(
                    drawContext, preview.getLeft(), texture.getWidth(0), textX + 4, textBottom + 12
            );
        }
        this.quickcraft$draw3DPreview(drawContext, entry, hasEmbeddedPreview, textBottom);
        ci.cancel();
    }

    @Inject(method = "drawSelectedSchematicInfo", at = @At("TAIL"), remap = false)
    private void quickcraft$updatePreviewForOtherEntries(
            GuiContext drawContext, @Nullable DirectoryEntry entry, CallbackInfo ci
    ) {
        this.quickcraft$draw3DPreview(drawContext, entry, false, this.posY);
    }

    @Unique
    private void quickcraft$drawThumbnail(
            GuiContext drawContext, Identifier texture, int textureSize, int x, int y
    ) {
        int height = Math.min(this.infoHeight, this.parent.getMaxInfoHeight());
        int size = Math.min(textureSize, Math.min(this.infoWidth - 12, this.posY + height - y - 6));
        if (size <= 0) {
            return;
        }

        drawContext.drawOutlinedBox(x, y, size, size, 0xA0000000, COLOR_HORIZONTAL_BAR);
        drawContext.blit(
                GuiPipeline.TEXTURED, texture, x, y, 0.0F, 0.0F,
                size, size, textureSize, textureSize, textureSize, textureSize
        );
    }

    @Unique
    private void quickcraft$draw3DPreview(
            GuiContext drawContext,
            @Nullable DirectoryEntry entry,
            boolean hasEmbeddedPreview,
            int textBottom
    ) {
        int infoX = this.posX + this.totalWidth - this.infoWidth;
        int infoY = this.posY;
        int height = Math.min(this.infoHeight, this.parent.getMaxInfoHeight());
        int previewTop = Math.max(infoY, textBottom) + 4;
        int size = Math.min(this.infoWidth - 32, infoY + height - previewTop - 8);
        int x = infoX + (this.infoWidth - size) / 2;
        int y = infoY + height - size - 8;

        QuickLitematicaPreview3D.render(this.parent, entry, hasEmbeddedPreview, drawContext, x, y, size);
    }

    @Unique
    private boolean quickcraft$shouldReplaceNativePreview(DirectoryEntry entry) {
        Path file = entry.getFullPath();
        return Files.isRegularFile(file)
                && FileType.fromFile(file) == FileType.LITEMATICA_SCHEMATIC
                && QuickLitematicaPreview3D.is3DPreviewAvailable()
                && QuickCraftConfigs.shouldReplaceLitematicaPreviewWith3D();
    }
}
