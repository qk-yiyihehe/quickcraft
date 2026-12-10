package com.yiyihehe.quickcraft.litematica;

import net.minecraft.client.renderer.rendertype.PreparedRenderType;
import net.minecraft.client.renderer.rendertype.RenderType;
import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.assertj.core.api.Assertions.assertThat;

abstract class QuickLitematicaPreviewRenderTypesChecks {
    abstract PreparedRenderType prepared(List<PreparedRenderType.Texture> textures);

    PreparedRenderType prepared() {
        return prepared(List.of());
    }

    @Test
    void keepsDifferentMaterialsAndTextureBindingsSeparate() {
        var setup = QuickLitematicaPreviewRenderTestAccess.entitySolidSetup();
        var material = RenderType.create("quickcraft_first", setup);
        var otherMaterial = RenderType.create("quickcraft_second", setup);
        var first = prepared();
        var other = prepared();
        var texture = prepared(List.of(new PreparedRenderType.Texture("Sampler0", null, null)));
        try (var scope = QuickLitematicaPreviewRenderTypes.beginCapture()) {
            scope.canonicalize(material, first, new Matrix4f());
            assertThat(scope.canonicalize(otherMaterial, other, new Matrix4f())).isSameAs(other);
            assertThat(scope.canonicalize(material, texture, new Matrix4f())).isSameAs(texture);
            assertThat(scope.size()).isEqualTo(3);
            assertThat(scope.reused()).isZero();
        }
    }

    @Test
    void retainsDifferentModelTransformsAndDoesNotKeepMutableInputMatrix() {
        var first = prepared();
        var other = prepared();
        var input = new Matrix4f();
        try (var scope = QuickLitematicaPreviewRenderTypes.beginCapture()) {
            scope.canonicalize(null, first, input);
            input.translate(1.0F, 0.0F, 0.0F);
            assertThat(scope.canonicalize(null, other, input)).isSameAs(other);
            assertThat(scope.canonicalize(null, prepared(), new Matrix4f())).isSameAs(first);
            assertThat(scope.size()).isEqualTo(2);
        }
    }

    @Test
    void releasesCachedMaterialStates() {
        try (var scope = QuickLitematicaPreviewRenderTypes.beginCapture()) {
            scope.canonicalize(null, prepared(), new Matrix4f());
            scope.release();
            assertThat(scope.size()).isZero();
        }
    }
}
