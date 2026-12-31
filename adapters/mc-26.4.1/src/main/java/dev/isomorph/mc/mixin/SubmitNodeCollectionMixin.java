package dev.isomorph.mc.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.isomorph.mc.IsomorphClient;
import dev.isomorph.mc.IsomorphEntityPool;
import net.minecraft.client.renderer.SubmitNodeCollection;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(SubmitNodeCollection.class)
public final class SubmitNodeCollectionMixin {
    @WrapOperation(
            method = {
                "submitModel",
                "submitCrumblingOverlay",
                "submitMovingBlock",
                "submitBlockModel",
                "submitBreakingBlockModel",
                "submitItem",
                "submitCustomGeometry"
            },
            at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack$Pose;copy()Lcom/mojang/blaze3d/vertex/PoseStack$Pose;"))
    private PoseStack.Pose isomorph$poolPoseCopy(PoseStack.Pose src, Operation<PoseStack.Pose> original) {
        if (!IsomorphClient.enabled) {
            return original.call(src);
        }
        PoseStack.Pose pooled = IsomorphEntityPool.borrowPose(src);
        if (pooled != null) {
            return pooled;
        }
        PoseStack.Pose fresh = original.call(src);
        IsomorphEntityPool.recordPose(fresh);
        return fresh;
    }

    @WrapOperation(
            method = "submitTextPart",
            at = @At(value = "NEW", target = "(Lorg/joml/Matrix4fc;)Lorg/joml/Matrix4f;"))
    private Matrix4f isomorph$poolTextMatrix(Matrix4fc src, Operation<Matrix4f> original) {
        if (!IsomorphClient.enabled) {
            return original.call(src);
        }
        Matrix4f pooled = IsomorphEntityPool.borrowMatrix4f(src);
        if (pooled != null) {
            return pooled;
        }
        Matrix4f fresh = original.call(src);
        IsomorphEntityPool.recordMatrix4f(fresh);
        return fresh;
    }
}
