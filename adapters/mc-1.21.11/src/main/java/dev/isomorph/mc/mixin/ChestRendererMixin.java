package dev.isomorph.mc.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.math.Axis;
import dev.isomorph.mc.IsomorphClient;
import net.minecraft.client.renderer.blockentity.ChestRenderer;
import org.joml.Quaternionf;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ChestRenderer.class)
public final class ChestRendererMixin {
    @Unique private static final Quaternionf Q_0    = Axis.YP.rotationDegrees(0.0f);
    @Unique private static final Quaternionf Q_N90  = Axis.YP.rotationDegrees(-90.0f);
    @Unique private static final Quaternionf Q_N180 = Axis.YP.rotationDegrees(-180.0f);
    @Unique private static final Quaternionf Q_N270 = Axis.YP.rotationDegrees(-270.0f);
    @Unique private static final Quaternionf Q_P90  = Axis.YP.rotationDegrees(90.0f);
    @Unique private static final Quaternionf Q_P180 = Axis.YP.rotationDegrees(180.0f);

    @WrapOperation(
            method = "submit(Lnet/minecraft/client/renderer/blockentity/state/ChestRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/CameraRenderState;)V",
            at = @At(value = "INVOKE", target = "Lcom/mojang/math/Axis;rotationDegrees(F)Lorg/joml/Quaternionf;"))
    private Quaternionf isomorph$cachedCardinalRotation(Axis axis, float deg, Operation<Quaternionf> original) {
        if (IsomorphClient.enabled && axis == Axis.YP) {
            if (deg == 0.0f || deg == -0.0f) return Q_0;
            if (deg == -90.0f) return Q_N90;
            if (deg == -180.0f) return Q_N180;
            if (deg == -270.0f) return Q_N270;
            if (deg == 90.0f) return Q_P90;
            if (deg == 180.0f) return Q_P180;
        }
        return original.call(axis, deg);
    }
}
