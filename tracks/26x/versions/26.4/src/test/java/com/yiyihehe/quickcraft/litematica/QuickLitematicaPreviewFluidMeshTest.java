package com.yiyihehe.quickcraft.litematica;

import com.mojang.blaze3d.vertex.VertexConsumer;
import com.yiyihehe.quickcraft.QuickCraftMinecraftTestBootstrap;
import net.minecraft.client.model.geom.builders.UVPair;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.FluidRenderer;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.ARGB;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.material.FluidState;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;

@ExtendWith(QuickCraftMinecraftTestBootstrap.class)
class QuickLitematicaPreviewFluidMeshTest {
    @Test
    void recordsVanillaFluidQuadWithoutMaterialInfo() {
        FluidRenderer renderer = mock(FluidRenderer.class);
        BlockAndTintGetter world = mock(BlockAndTintGetter.class);
        var state = Blocks.WATER.defaultBlockState();
        var fluid = state.getFluidState();
        VertexConsumer vertices = mock(VertexConsumer.class, CALLS_REAL_METHODS);
        BlockPos pos = new BlockPos(-15, 19, 34);
        BlockPos renderPos = new BlockPos(20, 30, 40);
        var quad = new BakedQuad(
                new Vector3f(0, 0, 0), new Vector3f(0, 1, 0),
                new Vector3f(0, 1, 1), new Vector3f(0, 0, 1),
                UVPair.pack(0.25f, 0.25f), UVPair.pack(0.25f, 0.5f),
                UVPair.pack(0.5f, 0.5f), UVPair.pack(0.5f, 0.25f), Direction.WEST, null
        );
        int color = 0xFF4080C0;
        int brightness = 128;
        int light = 0x00B00050;
        doAnswer(invocation -> {
            FluidRenderer.Output output = invocation.getArgument(2);
            output.put(ChunkSectionLayer.TRANSLUCENT, 1, 3, 2, quad, color, brightness, light);
            return null;
        }).when(renderer).tesselate(eq(world), eq(pos), any(FluidRenderer.Output.class), eq(state), eq(fluid));

        QuickLitematicaPreviewMeshAccess.renderFluid(renderer, world, pos, state, fluid, renderPos, layer -> vertices);

        int shaded = ARGB.scaleRGB(color, brightness);
        int overlay = OverlayTexture.NO_OVERLAY;
        var order = inOrder(vertices);
        order.verify(vertices).addVertex(20, 30, 40, shaded, 0.25f, 0.25f, overlay, light, -1, 0, 0);
        order.verify(vertices).addVertex(20, 31, 40, shaded, 0.25f, 0.5f, overlay, light, -1, 0, 0);
        order.verify(vertices).addVertex(20, 31, 41, shaded, 0.5f, 0.5f, overlay, light, -1, 0, 0);
        order.verify(vertices).addVertex(20, 30, 41, shaded, 0.5f, 0.25f, overlay, light, -1, 0, 0);
    }
}
