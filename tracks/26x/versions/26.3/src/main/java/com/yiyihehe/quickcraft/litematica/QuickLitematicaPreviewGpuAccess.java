package com.yiyihehe.quickcraft.litematica;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minecraft.client.renderer.rendertype.RenderType;

import java.util.Optional;
import java.util.OptionalDouble;
import java.util.function.Supplier;

final class QuickLitematicaPreviewGpuAccess {
    private QuickLitematicaPreviewGpuAccess() {}

    static String cacheVersion() {
        return "mc26.3";
    }

    static MeshData.SortState prepareSort(MeshData mesh, ByteBufferBuilder allocator, RenderType layer) {
        return mesh.sortQuads(allocator, points -> QuickLitematicaPreviewIndices.initialOrder(points.size()));
    }

    static RenderPass beginPass(Supplier<String> label, GpuTextureView color, GpuTextureView depth) {
        return RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                label, color, Optional.empty(), depth, OptionalDouble.empty()
        );
    }

    static void copyTextureToBuffer(GpuTexture texture, GpuBuffer buffer, Runnable done) {
        RenderSystem.getDevice().createCommandEncoder().copyTextureToBuffer(texture, buffer, 0L, done, 0);
    }
}
