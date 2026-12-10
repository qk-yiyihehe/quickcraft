package com.yiyihehe.quickcraft.litematica;

import com.mojang.blaze3d.vertex.VertexConsumer;
import org.joml.Matrix4f;
import fi.dy.masa.litematica.render.schematic.ChunkCacheSchematic;
import fi.dy.masa.litematica.world.FakeLightingProvider;
import net.fabricmc.fabric.api.client.renderer.v1.mesh.QuadView;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.BlockQuadOutput;
import net.minecraft.client.renderer.block.FluidRenderer;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.FluidState;

import java.util.function.Function;

final class QuickLitematicaPreviewMeshAccess {
    private QuickLitematicaPreviewMeshAccess() {}

    static LevelLightEngine lighting(ClientLevel world) {
        return new FakeLightingProvider(new ChunkCacheSchematic(world, world, BlockPos.ZERO, 0));
    }

    static void renderFluid(
            FluidRenderer renderer,
            BlockAndTintGetter view,
            BlockPos pos,
            BlockState state,
            FluidState fluid,
            BlockPos renderPos,
            Function<ChunkSectionLayer, VertexConsumer> consumers
    ) {
        Matrix4f transform = new Matrix4f().translate(-(pos.getX() & 15), -(pos.getY() & 15), -(pos.getZ() & 15))
                .translate(renderPos.getX(), renderPos.getY(), renderPos.getZ());
        renderer.tesselate(view, pos, layer -> new FluidVertexConsumer(consumers.apply(layer), transform), state, fluid);
    }

    static BlockQuadOutput blockOutput(Function<BakedQuad, VertexConsumer> consumers) {
        return (x, y, z, quad, instance) -> consumers.apply(quad).putBlockBakedQuad(x, y, z, quad, instance);
    }

    static void bufferQuad(QuadView quad, VertexConsumer consumer) {
        quad.buffer(OverlayTexture.NO_OVERLAY, consumer);
    }

    private static final class FluidVertexConsumer implements VertexConsumer {
        private final VertexConsumer delegate;
        private final Matrix4f transform;

        private FluidVertexConsumer(VertexConsumer delegate, Matrix4f transform) {
            this.delegate = delegate;
            this.transform = transform;
        }

        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            this.delegate.addVertex(this.transform, x, y, z);
            return this;
        }

        @Override
        public VertexConsumer setColor(int red, int green, int blue, int alpha) {
            this.delegate.setColor(red, green, blue, alpha);
            return this;
        }

        @Override
        public VertexConsumer setColor(int argb) {
            this.delegate.setColor(argb);
            return this;
        }

        @Override
        public VertexConsumer setUv(float u, float v) {
            this.delegate.setUv(u, v);
            return this;
        }

        @Override
        public VertexConsumer setUv1(int u, int v) {
            this.delegate.setUv1(u, v);
            return this;
        }

        @Override
        public VertexConsumer setUv2(int u, int v) {
            this.delegate.setUv2(u, v);
            return this;
        }

        public VertexConsumer setUv3(float u, float v) {
            QuickLitematicaPreviewAccess.delegateSetUv3(this.delegate, u, v);
            return this;
        }

        @Override
        public VertexConsumer setNormal(float x, float y, float z) {
            this.delegate.setNormal(x, y, z);
            return this;
        }

        @Override
        public VertexConsumer setLineWidth(float width) {
            this.delegate.setLineWidth(width);
            return this;
        }
    }
}
