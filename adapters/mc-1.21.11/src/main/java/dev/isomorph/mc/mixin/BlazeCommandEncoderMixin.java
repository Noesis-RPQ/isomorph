package dev.isomorph.mc.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.opengl.GlCommandEncoder;
import com.mojang.blaze3d.opengl.GlRenderPass;
import com.mojang.blaze3d.systems.RenderPass;
import dev.isomorph.mc.IsomorphClient;
import java.util.function.BiConsumer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(GlCommandEncoder.class)
public final class BlazeCommandEncoderMixin {
    @WrapOperation(
            method = "executeDrawMultiple",
            at = @At(
                    value = "INVOKE",
                    target = "Lcom/mojang/blaze3d/systems/RenderPass$Draw;uniformUploaderConsumer()Ljava/util/function/BiConsumer;"))
    private <T> BiConsumer<T, RenderPass.UniformUploader> isomorph$zeroAllocUniformUpload(
            RenderPass.Draw<T> draw,
            Operation<BiConsumer<T, RenderPass.UniformUploader>> original,
            @Local(argsOnly = true) GlRenderPass pass,
            @Local(argsOnly = true) T uniformData) {
        BiConsumer<T, RenderPass.UniformUploader> consumer = original.call(draw);
        if (IsomorphClient.enabled && consumer != null && pass instanceof RenderPass.UniformUploader uploader) {
            consumer.accept(uniformData, uploader);
            return null;
        }
        return consumer;
    }
}
