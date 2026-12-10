package com.yiyihehe.quickcraft.litematica;

import net.minecraft.client.renderer.rendertype.PreparedRenderType;

import java.util.List;

final class QuickLitematicaPreviewScissorAccess {
    private QuickLitematicaPreviewScissorAccess() {}

    static List<Integer> materialScissor(PreparedRenderType prepared) {
        // 26.4 的裁剪由当前渲染通道管理，不属于已准备材质。
        return List.of();
    }
}
