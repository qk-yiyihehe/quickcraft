package com.yiyihehe.quickcraft.litematica;

import net.minecraft.client.renderer.rendertype.PreparedRenderType;

import java.util.List;

final class QuickLitematicaPreviewScissorAccess {
    private QuickLitematicaPreviewScissorAccess() {}

    static List<Integer> materialScissor(PreparedRenderType prepared) {
        var scissor = prepared.scissorState();
        return scissor.enabled() ? List.of(scissor.x(), scissor.y(), scissor.width(), scissor.height()) : List.of();
    }
}
