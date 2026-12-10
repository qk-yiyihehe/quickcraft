package com.yiyihehe.quickcraft.litematica;

import com.mojang.blaze3d.systems.ScissorState;
import net.minecraft.client.renderer.rendertype.PreparedRenderType;
import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

abstract class QuickLitematicaPreviewLegacyScissorChecks extends QuickLitematicaPreviewRenderTypesChecks {
    abstract PreparedRenderType prepared(ScissorState scissor, List<PreparedRenderType.Texture> textures);

    PreparedRenderType prepared(ScissorState scissor) {
        return prepared(scissor, List.of());
    }

    @Override
    PreparedRenderType prepared(List<PreparedRenderType.Texture> textures) {
        return prepared(new ScissorState(), textures);
    }

    @Test
    void reusesNonconsecutiveMaterialStatesWithEquivalentScissorValues() {
        var firstClip = new ScissorState();
        firstClip.enable(10, 20, 100, 200);
        var sameClip = new ScissorState(firstClip);
        var otherClip = new ScissorState();
        otherClip.enable(10, 21, 100, 200);
        var first = prepared(firstClip);
        var same = prepared(sameClip);
        var other = prepared(otherClip);
        try (var scope = QuickLitematicaPreviewRenderTypes.beginCapture()) {
            assertThat(scope.canonicalize(null, first, new Matrix4f())).isSameAs(first);
            assertThat(scope.canonicalize(null, other, new Matrix4f())).isSameAs(other);
            assertThat(scope.canonicalize(null, same, new Matrix4f())).isSameAs(first);
            assertThat(scope.size()).isEqualTo(2);
            assertThat(scope.reused()).isEqualTo(1);
        }
    }

    @Test
    void ignoresStaleCoordinatesWhileScissorIsDisabledAndReleasesStates() {
        var disabled = new ScissorState();
        disabled.enable(1, 2, 3, 4);
        disabled.disable();
        var first = prepared(disabled);
        try (var scope = QuickLitematicaPreviewRenderTypes.beginCapture()) {
            scope.canonicalize(null, first, new Matrix4f());
            assertThat(scope.canonicalize(null, prepared(new ScissorState()), new Matrix4f())).isSameAs(first);
            scope.release();
            assertThat(scope.size()).isZero();
        }
    }
}
