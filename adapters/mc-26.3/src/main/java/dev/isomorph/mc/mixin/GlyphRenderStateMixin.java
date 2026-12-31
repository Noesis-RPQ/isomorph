package dev.isomorph.mc.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import dev.isomorph.mc.IsomorphClient;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.state.gui.GlyphRenderState;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(GlyphRenderState.class)
public final class GlyphRenderStateMixin {
    @Unique private static final Matrix4f ISOMORPH_GLYPH_MAT = new Matrix4f();
    @Unique private static GpuTextureView isomorph$lastView;
    @Unique private static GpuSampler isomorph$lastSampler;
    @Unique private static TextureSetup isomorph$lastSetup;

    @WrapOperation(
            method = "buildVertices",
            at = @At(value = "NEW", target = "org/joml/Matrix4f"))
    private Matrix4f isomorph$reuseGlyphMatrix(Operation<Matrix4f> original) {
        if (IsomorphClient.enabled && Thread.currentThread() == IsomorphClient.renderThread) {
            return ISOMORPH_GLYPH_MAT.identity();
        }
        return original.call();
    }

    @WrapOperation(
            method = "textureSetup",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/gui/render/TextureSetup;singleTextureWithLightmap(Lcom/mojang/renderpearl/api/textures/GpuTextureView;Lcom/mojang/renderpearl/api/textures/GpuSampler;)Lnet/minecraft/client/gui/render/TextureSetup;"))
    private TextureSetup isomorph$cacheGlyphTextureSetup(
            GpuTextureView view, GpuSampler sampler, Operation<TextureSetup> original) {
        if (IsomorphClient.enabled && Thread.currentThread() == IsomorphClient.renderThread) {
            if (view == isomorph$lastView && sampler == isomorph$lastSampler && isomorph$lastSetup != null) {
                return isomorph$lastSetup;
            }
            TextureSetup setup = original.call(view, sampler);
            isomorph$lastView = view;
            isomorph$lastSampler = sampler;
            isomorph$lastSetup = setup;
            return setup;
        }
        return original.call(view, sampler);
    }
}
