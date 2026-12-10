package com.yiyihehe.quickcraft.litematica;

import net.minecraft.client.renderer.pipeline.RenderPipelines;
import net.minecraft.client.renderer.pipeline.variant.EntityRenderPipelineVariant;
import net.minecraft.client.renderer.rendertype.RenderSetup;

final class QuickLitematicaPreviewRenderTestAccess {
    private QuickLitematicaPreviewRenderTestAccess() {}

    static RenderSetup entitySolidSetup() {
        var pipeline = RenderPipelines.entity(new RenderPipelines.EntityParameters(EntityRenderPipelineVariant.SOLID, null));
        return RenderSetup.nonOitBuilder(pipeline).createRenderSetup();
    }
}
