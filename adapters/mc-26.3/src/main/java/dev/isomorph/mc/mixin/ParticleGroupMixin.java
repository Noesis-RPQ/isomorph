package dev.isomorph.mc.mixin;

import dev.isomorph.mc.IsomorphParticleGroupAccess;
import java.util.Arrays;
import java.util.Queue;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleGroup;
import net.minecraft.client.particle.SingleQuadParticle;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ParticleGroup.class)
public abstract class ParticleGroupMixin<P extends Particle> implements IsomorphParticleGroupAccess {
    @Shadow @Final protected Queue<P> particles;

    @Unique private SingleQuadParticle[] isomorph$dense;
    @Unique private int isomorph$denseCount;
    @Unique private boolean isomorph$denseDirty = true;

    @Inject(method = "add", at = @At("TAIL"))
    private void isomorph$onParticleAdded(P particle, CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ()) {
            this.isomorph$denseDirty = true;
        }
    }

    @Inject(method = "tickParticles", at = @At("TAIL"))
    private void isomorph$onTickParticles(CallbackInfo ci) {
        this.isomorph$denseDirty = true;
    }

    @Override
    public SingleQuadParticle[] isomorph$denseQuadSnapshot() {
        int size = this.particles.size();
        if (size == 0) {
            if (this.isomorph$denseCount > 0 && this.isomorph$dense != null) {
                Arrays.fill(this.isomorph$dense, 0, this.isomorph$denseCount, null);
            }
            this.isomorph$denseCount = 0;
            this.isomorph$denseDirty = false;
            return this.isomorph$dense;
        }
        SingleQuadParticle[] arr = this.isomorph$dense;
        if (!this.isomorph$denseDirty && arr != null && this.isomorph$denseCount == size
                && this.particles.peek() == arr[0]) {
            return arr;
        }
        int prevCount = this.isomorph$denseCount;
        if (arr == null || arr.length < size) {
            int cap = arr == null ? 256 : arr.length;
            while (cap < size) cap <<= 1;
            arr = new SingleQuadParticle[cap];
            this.isomorph$dense = arr;
            prevCount = 0;
        }
        int i = 0;
        for (P p : this.particles) {
            if (p instanceof SingleQuadParticle sq && i < arr.length) {
                arr[i++] = sq;
            }
        }
        if (i < prevCount) {
            Arrays.fill(arr, i, prevCount, null);
        }
        this.isomorph$denseCount = i;
        this.isomorph$denseDirty = false;
        return arr;
    }

    @Override
    public int isomorph$denseQuadCount() {
        return this.isomorph$denseCount;
    }
}
