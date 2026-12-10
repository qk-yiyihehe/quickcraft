package com.yiyihehe.quickcraft.litematica;

import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.rendertype.RenderSetup;

final class QuickLitematicaPreviewRenderTestAccess {
    private QuickLitematicaPreviewRenderTestAccess() {}

    static RenderSetup entitySolidSetup() {
        return RenderSetup.builder(RenderPipelines.ENTITY_SOLID).createRenderSetup();
    }
}
