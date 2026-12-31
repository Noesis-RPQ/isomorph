package dev.isomorph.mc.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.isomorph.mc.IsomorphLocalModelCache;
import dev.isomorph.mc.IsomorphModelCache;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.OutlineBufferSource;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.rendertype.RenderType;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ModelFeatureRenderer.class)
public final class ModelFeatureRendererMixin {
    @Shadow @Final private PoseStack poseStack;

    @Inject(method = "renderModel", at = @At("HEAD"), cancellable = true)
    private <S> void isomorph$fastRenderModel(
            SubmitNodeStorage.ModelSubmit<S> submit,
            RenderType renderType,
            VertexConsumer consumer,
            OutlineBufferSource outlineBufferSource,
            MultiBufferSource.BufferSource crumblingBufferSource,
            CallbackInfo ci) {
        if (!IsomorphLocalModelCache.FORCE_LOCAL_MODEL
                && IsomorphModelCache.renderModelFast(this.poseStack, submit, consumer)) {
            ci.cancel();
            return;
        }
        if (IsomorphLocalModelCache.tryEmitSubmit(submit, consumer)) {
            ci.cancel();
        }
    }
}
