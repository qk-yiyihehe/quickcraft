package com.yiyihehe.quickcraft.litematica;

import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;

final class QuickLitematicaPreviewFluidTestAccess {
    private QuickLitematicaPreviewFluidTestAccess() {}

    static FluidState flowingWater() {
        return Fluids.FLOWING_WATER.defaultFluidState();
    }
}
