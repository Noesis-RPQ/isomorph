package dev.isomorph.mc.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.isomorph.mc.IsomorphClient;
import net.minecraft.client.particle.SingleQuadParticle;
import org.joml.Quaternionf;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(SingleQuadParticle.class)
public final class SingleQuadParticleMixin {
    @Unique private static final Quaternionf ISOMORPH_SCRATCH_QUAT = new Quaternionf();

    @WrapOperation(
            method = "extract(Lnet/minecraft/client/renderer/state/QuadParticleRenderState;Lnet/minecraft/client/Camera;F)V",
            at = @At(value = "NEW", target = "org/joml/Quaternionf"))
    private Quaternionf isomorph$reuseScratchQuat(Operation<Quaternionf> original) {
        return IsomorphClient.enabled ? ISOMORPH_SCRATCH_QUAT.identity() : original.call();
    }
}
