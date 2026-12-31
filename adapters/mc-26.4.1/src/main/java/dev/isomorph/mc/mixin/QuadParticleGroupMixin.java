package dev.isomorph.mc.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.isomorph.mc.IsomorphClient;
import dev.isomorph.mc.IsomorphParticleGroupAccess;
import dev.isomorph.mc.IsomorphVisibility;
import net.minecraft.client.Camera;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.client.particle.ParticleGroup;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.QuadParticleGroup;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.state.level.ParticleGroupRenderState;
import net.minecraft.client.renderer.state.level.QuadParticleRenderState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(QuadParticleGroup.class)
public abstract class QuadParticleGroupMixin extends ParticleGroup<SingleQuadParticle> {
    @Shadow @Final private ParticleRenderType particleType;
    @Shadow @Final private QuadParticleRenderState particleTypeRenderState;

    protected QuadParticleGroupMixin(ParticleEngine engine) {
        super(engine);
    }

    @WrapMethod(method = "extractRenderState")
    private ParticleGroupRenderState isomorph$batchExtractRenderState(
            Frustum frustum, Camera camera, float partialTick,
            Operation<ParticleGroupRenderState> original) {
        if (!IsomorphClient.enabled || Thread.currentThread() != IsomorphClient.renderThread) {
            return original.call(frustum, camera, partialTick);
        }
        if ((Object) this instanceof IsomorphParticleGroupAccess access) {
            SingleQuadParticle[] dense = access.isomorph$denseQuadSnapshot();
            int count = access.isomorph$denseQuadCount();
            return IsomorphVisibility.extractQuadParticlesDense(
                    dense, count, this.particleTypeRenderState, this.particleType,
                    frustum, camera, partialTick);
        }
        return IsomorphVisibility.extractQuadParticlesBatch(
                this.particles, this.particleTypeRenderState, this.particleType,
                frustum, camera, partialTick);
    }
}
