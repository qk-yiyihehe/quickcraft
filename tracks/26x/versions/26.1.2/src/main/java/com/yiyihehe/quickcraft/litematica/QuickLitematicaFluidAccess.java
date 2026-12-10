package com.yiyihehe.quickcraft.litematica;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.LiquidBlockContainer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;

final class QuickLitematicaFluidAccess {
    private QuickLitematicaFluidAccess() {}

    static boolean isSameFluid(FluidState state, Fluid fluid) {
        return state.getType().isSame(fluid);
    }

    static boolean canPlaceWater(LiquidBlockContainer block, Minecraft client, BlockPos pos, BlockState state) {
        return block.canPlaceLiquid(client.player, client.level, pos, state, Fluids.WATER);
    }
}
