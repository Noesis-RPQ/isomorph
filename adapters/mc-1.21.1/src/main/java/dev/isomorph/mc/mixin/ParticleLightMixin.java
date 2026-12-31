package dev.isomorph.mc.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.isomorph.mc.IsomorphClient;
import dev.isomorph.mc.IsomorphLightCache;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockAndTintGetter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Particle.class)
public abstract class ParticleLightMixin {
    @WrapOperation(
            method = "getLightColor",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/core/BlockPos;containing(DDD)Lnet/minecraft/core/BlockPos;"))
    private BlockPos isomorph$probeLightAndPos(double x, double y, double z, Operation<BlockPos> original) {
        return IsomorphClient.enabled
                ? IsomorphLightCache.probeParticleScratchPos(x, y, z)
                : original.call(x, y, z);
    }

    @WrapOperation(
            method = "getLightColor",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/ClientLevel;hasChunkAt(Lnet/minecraft/core/BlockPos;)Z"))
    private boolean isomorph$skipHasChunkOnHit(ClientLevel level, BlockPos pos, Operation<Boolean> original) {
        if (IsomorphClient.enabled && IsomorphLightCache.isProbeHit(level)) {
            return true;
        }
        return original.call(level, pos);
    }

    @WrapOperation(
            method = "getLightColor",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/LevelRenderer;getLightColor(Lnet/minecraft/world/level/BlockAndTintGetter;Lnet/minecraft/core/BlockPos;)I"))
    private int isomorph$cachedParticleLight(BlockAndTintGetter getter, BlockPos pos, Operation<Integer> original) {
        return IsomorphClient.enabled
                ? IsomorphLightCache.consumeOrComputeParticleLight(getter, pos, original)
                : original.call(getter, pos);
    }
}
