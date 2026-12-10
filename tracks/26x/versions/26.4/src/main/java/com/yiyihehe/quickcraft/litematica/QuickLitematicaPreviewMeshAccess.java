package com.yiyihehe.quickcraft.litematica;

import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.QuadInstance;
import fi.dy.masa.litematica.render.schematic.cache.ChunkCacheSchematic;
import fi.dy.masa.litematica.world.FakeLightingProvider;
import net.fabricmc.fabric.api.client.renderer.v1.mesh.QuadView;
import net.minecraft.client.model.geom.builders.UVPair;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.BlockQuadOutput;
import net.minecraft.client.renderer.block.FluidRenderer;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.util.ARGB;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.FluidState;

import java.util.function.Function;

final class QuickLitematicaPreviewMeshAccess {
    private static final PoseStack.Pose IDENTITY_POSE = new PoseStack.Pose();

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
        int xOffset = renderPos.getX() - (pos.getX() & 15);
        int yOffset = renderPos.getY() - (pos.getY() & 15);
        int zOffset = renderPos.getZ() - (pos.getZ() & 15);
        PoseStack.Pose pose = new PoseStack.Pose();
        QuadInstance instance = new QuadInstance();
        instance.setOverlayCoords(OverlayTexture.NO_OVERLAY);
        renderer.tesselate(view, pos, (layer, x, y, z, quad, color, brightness, light) -> {
            VertexConsumer consumer = consumers.apply(layer);
            float worldX = x + xOffset;
            float worldY = y + yOffset;
            float worldZ = z + zOffset;
            if (quad.materialInfo() != null) {
                pose.pose().translation(worldX, worldY, worldZ);
                instance.setColor(color);
                instance.setBrightness((short) brightness);
                instance.setLightCoords(light);
                consumer.putBakedQuad(pose, quad, instance);
                return;
            }

            // 26.4 原版流体面没有 MaterialInfo，亮度和光照由 FluidRenderer 的回调提供。
            int shadedColor = ARGB.scaleRGB(color, brightness);
            var normal = quad.direction().getUnitVec3f();
            for (int vertex = 0; vertex < BakedQuad.VERTEX_COUNT; vertex++) {
                var position = quad.position(vertex);
                long uv = quad.packedUV(vertex);
                consumer.addVertex(
                        worldX + position.x(), worldY + position.y(), worldZ + position.z(),
                        shadedColor, UVPair.unpackU(uv), UVPair.unpackV(uv), OverlayTexture.NO_OVERLAY, light,
                        normal.x(), normal.y(), normal.z()
                );
            }
        }, state, fluid);
    }

    static BlockQuadOutput blockOutput(Function<BakedQuad, VertexConsumer> consumers) {
        PoseStack.Pose pose = new PoseStack.Pose();
        return (x, y, z, quad, instance) -> {
            pose.pose().translation(x, y, z);
            consumers.apply(quad).putBakedQuad(pose, quad, instance);
        };
    }

    static void bufferQuad(QuadView quad, VertexConsumer consumer) {
        quad.buffer(OverlayTexture.NO_OVERLAY, IDENTITY_POSE, consumer);
    }
}
