package com.yiyihehe.quickcraft.litematica;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.mojang.blaze3d.vertex.CompactVectorArray;
import net.minecraft.client.renderer.RenderPassLayouts;
import net.minecraft.client.renderer.rendertype.RenderType;

import java.util.Optional;
import java.util.OptionalDouble;
import java.util.function.Supplier;

final class QuickLitematicaPreviewGpuAccess {
    private QuickLitematicaPreviewGpuAccess() {}

    static String cacheVersion() {
        return "mc26.4";
    }

    static MeshData.SortState prepareSort(MeshData mesh, ByteBufferBuilder allocator, RenderType layer) {
        // 26.4 的 sortQuads 读取区块面数据，预览缓冲仍使用普通顶点格式。
        var draw = mesh.drawState();
        var centers = new CompactVectorArray(draw.vertexCount() / 4);
        MeshData.decodeQuadCentroids(mesh.vertexBuffer(), draw.vertexCount(), layer.format(), centers, 0);
        return new MeshData.SortState(centers, draw.indexType());
    }

    static RenderPass beginPass(Supplier<String> label, GpuTextureView color, GpuTextureView depth) {
        return RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                label, RenderPassLayouts.COLOR_DEPTH, color, Optional.empty(), depth, OptionalDouble.empty()
        );
    }

    static void copyTextureToBuffer(GpuTexture texture, GpuBuffer buffer, Runnable done) {
        RenderSystem.getDevice().createCommandEncoder().copyTextureToBuffer(texture, buffer, 0L, 0);
        RenderSystem.queueFencedTask(done);
    }
}
