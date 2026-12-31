package dev.isomorph.mc.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.isomorph.mc.IsomorphClient;
import java.util.ArrayList;
import net.minecraft.client.renderer.SubmitNodeCollection;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SubmitNodeCollection.class)
public final class SubmitNodeCollectionMixin {
    @Unique private final ArrayList<PoseStack.Pose> isomorph$posePool = new ArrayList<>(256);
    @Unique private int isomorph$posePoolIndex;
    @Unique private final ArrayList<Matrix4f> isomorph$textMatPool = new ArrayList<>(256);
    @Unique private int isomorph$textMatIndex;

    @WrapOperation(
            method = "submitModel",
            at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack$Pose;copy()Lcom/mojang/blaze3d/vertex/PoseStack$Pose;"))
    private PoseStack.Pose isomorph$borrowPoseCopy(PoseStack.Pose src, Operation<PoseStack.Pose> original) {
        if (!IsomorphClient.enabled) {
            return original.call(src);
        }
        int idx = this.isomorph$posePoolIndex++;
        PoseStack.Pose pooled;
        if (idx < this.isomorph$posePool.size()) {
            pooled = this.isomorph$posePool.get(idx);
            pooled.set(src);
        } else {
            pooled = original.call(src);
            this.isomorph$posePool.add(pooled);
        }
        return pooled;
    }

    @WrapOperation(
            method = "submitText",
            at = @At(value = "NEW", target = "(Lorg/joml/Matrix4fc;)Lorg/joml/Matrix4f;"))
    private Matrix4f isomorph$borrowTextMatrix(Matrix4fc src, Operation<Matrix4f> original) {
        if (!IsomorphClient.enabled) {
            return original.call(src);
        }
        int idx = this.isomorph$textMatIndex++;
        Matrix4f pooled;
        if (idx < this.isomorph$textMatPool.size()) {
            pooled = this.isomorph$textMatPool.get(idx);
            pooled.set(src);
        } else {
            pooled = original.call(src);
            this.isomorph$textMatPool.add(pooled);
        }
        return pooled;
    }

    @Inject(method = "clear", at = @At("HEAD"))
    private void isomorph$resetPosePool(CallbackInfo ci) {
        this.isomorph$posePoolIndex = 0;
        this.isomorph$textMatIndex = 0;
    }
}
