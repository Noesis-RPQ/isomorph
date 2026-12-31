package dev.isomorph.mc.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.isomorph.mc.IsomorphClient;
import dev.isomorph.mc.IsomorphLocalModelCache;
import dev.isomorph.mc.IsomorphModelCache;
import dev.isomorph.mc.IsomorphSubmitArena;
import java.util.List;
import net.minecraft.client.model.Model;
import net.minecraft.client.renderer.feature.FeatureFrameContext;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.feature.RenderTypeFeatureRenderer;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.texture.UvMapping;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ModelFeatureRenderer.class)
public abstract class ModelFeatureRendererMixin extends RenderTypeFeatureRenderer<ModelFeatureRenderer.Submit<?>> {
    @Shadow @Final private PoseStack poseStack;

    @Shadow
    private <S> void prepareModel(ModelFeatureRenderer.Submit<S> submit) {
        throw new AssertionError();
    }

    @Inject(method = "buildGroup", at = @At("HEAD"), cancellable = true)
    @SuppressWarnings({"rawtypes", "unchecked"})
    private void isomorph$drainModelArena(
            FeatureFrameContext ctx, List<ModelFeatureRenderer.Submit<?>> submits, CallbackInfo ci) {
        int size = submits.size();
        if (size == 0) {
            return;
        }
        List raw = submits;
        if (size == 1 && raw.get(0) instanceof IsomorphSubmitArena.ModelSentinel sentinel) {
            isomorph$renderArena(sentinel.arena);
            ci.cancel();
            return;
        }
        boolean hasSentinel = false;
        for (int i = 0; i < size; i++) {
            if (raw.get(i) instanceof IsomorphSubmitArena.ModelSentinel) {
                hasSentinel = true;
                break;
            }
        }
        if (!hasSentinel) {
            return;
        }
        for (int i = 0; i < size; i++) {
            Object obj = raw.get(i);
            if (obj instanceof IsomorphSubmitArena.ModelSentinel sentinel) {
                isomorph$renderArena(sentinel.arena);
            } else if (obj instanceof ModelFeatureRenderer.Submit sub) {
                prepareModel(sub);
            }
        }
        ci.cancel();
    }

    @Unique
    @SuppressWarnings({"rawtypes", "unchecked"})
    private void isomorph$renderArena(IsomorphSubmitArena arena) {
        try {
            int n = arena.prepareModelDrainOrder();
            int bCount = arena.modelBucketCount;
            int[] bEnds = arena.modelBucketEnds();
            int[] order = arena.modelDrainOrder;
            RenderType[] rts = arena.mRenderTypes;
            Model<?>[] models = arena.mModels;
            Object[] states = arena.mStates;
            UvMapping[] uvs = arena.mUvMappings;
            int[] lights = arena.mLights;
            int[] overlays = arena.mOverlays;
            int[] tints = arena.mTints;
            PoseStack ps = this.poseStack;
            PoseStack.Pose last = ps.last();
            boolean forceLocal = IsomorphLocalModelCache.FORCE_LOCAL_MODEL;
            boolean bucketEnabled = IsomorphClient.enabled && !IsomorphClient.camPosMoved && !forceLocal;

            int bStart = 0;
            for (int b = 0; b < bCount; b++) {
                int bEnd = bEnds[b];
                if (bEnd <= bStart) {
                    continue;
                }
                RenderType rt = rts[order[bStart]];
                VertexConsumer vc = this.getVertexBuilder(rt);
                int len = bEnd - bStart;
                dev.isomorph.mc.IsomorphBulkBuffer bulk =
                        (bucketEnabled && len >= 2
                                && IsomorphModelCache.isBucketEligible(models[order[bStart]], states[order[bStart]])
                                && vc instanceof dev.isomorph.mc.IsomorphBulkBuffer bk
                                && bk.isomorph$isEntityFormat())
                                ? bk
                                : null;
                if (bulk != null
                        && dev.isomorph.mc.IsomorphModelBucketCache.tryReplayBucket(arena, order, bStart, bEnd, rt, bulk)) {
                    bStart = bEnd;
                    continue;
                }
                long ptrBefore = 0L;
                long offBefore = 0L;
                int vertsBefore = 0;
                if (bulk != null) {
                    bulk.isomorph$flushPendingVertex();
                    ptrBefore = bulk.isomorph$bufferPointer();
                    offBefore = bulk.isomorph$writeOffset();
                    vertsBefore = bulk.isomorph$vertexCount();
                }

                for (int k = bStart; k < bEnd; k++) {
                    int i = order[k];
                    Model model = models[i];
                    Object state = states[i];
                    UvMapping uv = uvs[i];
                    int light = lights[i];
                    int overlay = overlays[i];
                    int tint = tints[i];

                    if (!forceLocal && IsomorphModelCache.prepareModelFastArena(
                            arena, i, ps, last, rt, model, state, light, overlay, tint, uv, vc)) {
                        continue;
                    }
                    if (IsomorphLocalModelCache.tryEmitArena(
                            arena, i, model, state, light, overlay, tint, uv, vc)) {
                        continue;
                    }
                    arena.loadModelPose(i, last);
                    VertexConsumer target = uv == null ? vc : uv.wrap(vc);
                    model.setupAnim(state);
                    model.renderToBuffer(ps, target, light, overlay, tint);
                }
                if (bulk != null) {
                    dev.isomorph.mc.IsomorphModelBucketCache.captureBucket(
                            arena, order, bStart, bEnd, rt, bulk, ptrBefore, offBefore, vertsBefore);
                }
                bStart = bEnd;
            }
        } finally {
            arena.clearModels();
        }
    }

    @Inject(method = "prepareModel", at = @At("HEAD"), cancellable = true)
    private <S> void isomorph$prepareModelCached(ModelFeatureRenderer.Submit<S> submit, CallbackInfo ci) {
        if (!IsomorphClient.enabled) {
            return;
        }
        VertexConsumer consumer = this.getVertexBuilder(submit.renderType());
        if (!IsomorphClient.camPosMoved && !IsomorphLocalModelCache.FORCE_LOCAL_MODEL
                && IsomorphModelCache.prepareModelFast(this.poseStack, submit, consumer)) {
            ci.cancel();
            return;
        }
        if (submit.sheetedDecalPose() == null
                && IsomorphLocalModelCache.tryEmitDirect(
                        submit.pose(), submit.model(), submit.state(),
                        submit.lightCoords(), submit.overlayCoords(), submit.tintedColor(),
                        submit.uvMapping(), consumer)) {
            ci.cancel();
        }
    }
}
