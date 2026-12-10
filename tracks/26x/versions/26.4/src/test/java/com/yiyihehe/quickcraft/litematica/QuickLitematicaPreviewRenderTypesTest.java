package com.yiyihehe.quickcraft.litematica;

import net.minecraft.client.renderer.rendertype.PreparedRenderType;

import java.util.List;

class QuickLitematicaPreviewRenderTypesTest extends QuickLitematicaPreviewRenderTypesChecks {
    @Override
    PreparedRenderType prepared(List<PreparedRenderType.Texture> textures) {
        return new PreparedRenderType("quickcraft_test", null, null, textures);
    }
}
