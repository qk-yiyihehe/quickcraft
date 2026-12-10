package com.yiyihehe.quickcraft.litematica;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.yiyihehe.quickcraft.QuickCraftMinecraftTestBootstrap;
import com.yiyihehe.quickcraft.config.QuickCraftConfigs;
import fi.dy.masa.litematica.gui.GuiSchematicBrowserBase;
import fi.dy.masa.litematica.gui.widgets.WidgetSchematicBrowser;
import fi.dy.masa.litematica.schematic.SchematicMetadata;
import fi.dy.masa.malilib.gui.widgets.WidgetFileBrowserBase.DirectoryEntry;
import fi.dy.masa.malilib.gui.widgets.WidgetFileBrowserBase.DirectoryEntryType;
import fi.dy.masa.malilib.render.GuiContext;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.renderer.texture.TextureResources;
import net.minecraft.resources.Identifier;
import org.apache.commons.lang3.tuple.Pair;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(QuickCraftMinecraftTestBootstrap.class)
class QuickLitematicaSchematicBrowserPreviewTest {
    @TempDir
    Path directory;

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void browserKeepsRenderingAfterThumbnailPixelsAreReleased(boolean replaceWith3D) throws Exception {
        Path file = Files.createFile(this.directory.resolve("preview.litematic"));
        DirectoryEntry entry = new DirectoryEntry(
                DirectoryEntryType.FILE, this.directory, file.getFileName().toString(), "preview", false
        );
        var parent = mock(GuiSchematicBrowserBase.class);
        when(parent.getMaxInfoHeight()).thenReturn(280);
        when(parent.getScreenHeight()).thenReturn(340);
        var browser = mock(WidgetSchematicBrowser.class, invocation -> {
            if (invocation.getMethod().getName().equals("drawString")) {
                return null;
            }
            return invocation.callRealMethod();
        });
        var metadata = new SchematicMetadata();
        metadata.setPreviewImagePixelData(new int[16 * 16]);
        var texture = mock(GpuTexture.class);
        when(texture.getWidth(0)).thenReturn(16);
        var resources = mock(TextureResources.class);
        when(resources.texture()).thenReturn(texture);
        var id = Identifier.fromNamespaceAndPath("litematica", "preview_test");
        var image = new NativeImage(16, 16, false);
        image.close();

        setField(browser, "parent", parent);
        setField(browser, "infoWidth", 170);
        setField(browser, "infoHeight", 310);
        setField(browser, "cachedMetadata", Map.of(file, metadata));
        setField(browser, "cachedVersion", Map.of());
        setField(browser, "cachedPreviewImages", Map.of(file, Pair.of(id, image)));
        setField(browser, "cachedPreviewImageResources", Map.of(file, Pair.of(id, resources)));

        var context = mock(GuiContext.class);
        var draw = WidgetSchematicBrowser.class.getDeclaredMethod(
                "drawSelectedSchematicInfo", GuiContext.class, DirectoryEntry.class
        );
        draw.setAccessible(true);
        try (var configs = mockStatic(QuickCraftConfigs.class); var preview = mockStatic(QuickLitematicaPreview3D.class)) {
            configs.when(QuickCraftConfigs::shouldReplaceLitematicaPreviewWith3D).thenReturn(replaceWith3D);
            preview.when(QuickLitematicaPreview3D::is3DPreviewAvailable).thenReturn(true);
            draw.invoke(browser, context, entry);

            verify(context, replaceWith3D ? never() : times(1)).blit(
                    eq(GuiPipeline.TEXTURED), eq(id), anyInt(), anyInt(), eq(0.0F), eq(0.0F),
                    eq(16), eq(16), eq(16), eq(16), eq(16), eq(16)
            );
            preview.verify(() -> QuickLitematicaPreview3D.render(
                    eq(parent), eq(entry), eq(true), eq(context), anyInt(), anyInt(), anyInt()
            ));
        }
    }

    private static void setField(WidgetSchematicBrowser browser, String name, Object value) throws Exception {
        var field = WidgetSchematicBrowser.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(browser, value);
    }
}
