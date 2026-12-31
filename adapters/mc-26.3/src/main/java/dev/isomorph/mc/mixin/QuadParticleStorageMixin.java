package dev.isomorph.mc.mixin;

import dev.isomorph.mc.IsomorphClient;
import dev.isomorph.mc.QuadParticleStorageAccess;
import java.util.Arrays;
import net.minecraft.client.renderer.state.level.QuadParticleRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "net.minecraft.client.renderer.state.level.QuadParticleRenderState$Storage")
public abstract class QuadParticleStorageMixin implements QuadParticleStorageAccess {
    @Shadow private float[] floatValues;
    @Shadow private int[] intValues;
    @Shadow private int currentParticleIndex;
    @Shadow public abstract void add(
            float px, float py, float pz,
            float qx, float qy, float qz, float qw,
            float size, float u0, float u1, float v0, float v1,
            int argb, int light);
    @Shadow public abstract void forEachParticle(QuadParticleRenderState.ParticleConsumer consumer);

    @Unique private boolean isomorph$usedSoa;
    @Unique private boolean isomorph$uniformQuat = true;
    @Unique private float isomorph$uqx, isomorph$uqy, isomorph$uqz, isomorph$uqw;
    @Unique private int isomorph$soaCap;

    @Unique private float[] isomorph$px;
    @Unique private float[] isomorph$py;
    @Unique private float[] isomorph$pz;
    @Unique private float[] isomorph$qx;
    @Unique private float[] isomorph$qy;
    @Unique private float[] isomorph$qz;
    @Unique private float[] isomorph$qw;
    @Unique private float[] isomorph$size;
    @Unique private float[] isomorph$u0;
    @Unique private float[] isomorph$u1;
    @Unique private float[] isomorph$v0;
    @Unique private float[] isomorph$v1;
    @Unique private int[] isomorph$argb;
    @Unique private int[] isomorph$light;

    @Override
    public boolean isomorph$addParticle(
            float px, float py, float pz,
            float qx, float qy, float qz, float qw,
            float size, float u0, float u1, float v0, float v1,
            int argb, int light) {
        int idx = this.currentParticleIndex;
        if (idx == 0) {
            this.isomorph$usedSoa = IsomorphClient.enabled;
            if (!this.isomorph$usedSoa) {
                return false;
            }
            this.isomorph$uniformQuat = true;
            this.isomorph$uqx = qx;
            this.isomorph$uqy = qy;
            this.isomorph$uqz = qz;
            this.isomorph$uqw = qw;
        } else if (!this.isomorph$usedSoa) {
            return false;
        } else if (this.isomorph$uniformQuat
                && (qx != this.isomorph$uqx || qy != this.isomorph$uqy
                        || qz != this.isomorph$uqz || qw != this.isomorph$uqw)) {
            this.isomorph$uniformQuat = false;
        }

        if (idx >= this.isomorph$soaCap) {
            isomorph$growSoA(idx + 1);
        }
        this.isomorph$px[idx] = px;
        this.isomorph$py[idx] = py;
        this.isomorph$pz[idx] = pz;
        this.isomorph$qx[idx] = qx;
        this.isomorph$qy[idx] = qy;
        this.isomorph$qz[idx] = qz;
        this.isomorph$qw[idx] = qw;
        this.isomorph$size[idx] = size;
        this.isomorph$u0[idx] = u0;
        this.isomorph$u1[idx] = u1;
        this.isomorph$v0[idx] = v0;
        this.isomorph$v1[idx] = v1;
        this.isomorph$argb[idx] = argb;
        this.isomorph$light[idx] = light;
        this.currentParticleIndex = idx + 1;
        return true;
    }

    @Override
    public boolean isomorph$appendSoaBulk(
            float[] px, float[] py, float[] pz,
            float[] qx, float[] qy, float[] qz, float[] qw,
            float[] size, float[] u0, float[] u1, float[] v0, float[] v1,
            int[] argb, int[] light,
            int srcOff, int count,
            boolean sliceUniformQuat, float uqx, float uqy, float uqz, float uqw) {
        if (count <= 0) {
            return true;
        }
        int idx = this.currentParticleIndex;
        if (idx == 0) {
            this.isomorph$usedSoa = IsomorphClient.enabled;
            if (!this.isomorph$usedSoa) {
                return false;
            }
            this.isomorph$uniformQuat = sliceUniformQuat;
            this.isomorph$uqx = uqx;
            this.isomorph$uqy = uqy;
            this.isomorph$uqz = uqz;
            this.isomorph$uqw = uqw;
        } else if (!this.isomorph$usedSoa) {
            return false;
        } else if (this.isomorph$uniformQuat
                && (!sliceUniformQuat || uqx != this.isomorph$uqx || uqy != this.isomorph$uqy
                        || uqz != this.isomorph$uqz || uqw != this.isomorph$uqw)) {
            this.isomorph$uniformQuat = false;
        }

        int needed = idx + count;
        if (needed > this.isomorph$soaCap) {
            isomorph$growSoA(needed);
        }
        System.arraycopy(px, srcOff, this.isomorph$px, idx, count);
        System.arraycopy(py, srcOff, this.isomorph$py, idx, count);
        System.arraycopy(pz, srcOff, this.isomorph$pz, idx, count);
        System.arraycopy(qx, srcOff, this.isomorph$qx, idx, count);
        System.arraycopy(qy, srcOff, this.isomorph$qy, idx, count);
        System.arraycopy(qz, srcOff, this.isomorph$qz, idx, count);
        System.arraycopy(qw, srcOff, this.isomorph$qw, idx, count);
        System.arraycopy(size, srcOff, this.isomorph$size, idx, count);
        System.arraycopy(u0, srcOff, this.isomorph$u0, idx, count);
        System.arraycopy(u1, srcOff, this.isomorph$u1, idx, count);
        System.arraycopy(v0, srcOff, this.isomorph$v0, idx, count);
        System.arraycopy(v1, srcOff, this.isomorph$v1, idx, count);
        System.arraycopy(argb, srcOff, this.isomorph$argb, idx, count);
        System.arraycopy(light, srcOff, this.isomorph$light, idx, count);
        this.currentParticleIndex = needed;
        return true;
    }

    @Override
    public void isomorph$vanillaAdd(
            float px, float py, float pz,
            float qx, float qy, float qz, float qw,
            float size, float u0, float u1, float v0, float v1,
            int argb, int light) {
        this.add(px, py, pz, qx, qy, qz, qw, size, u0, u1, v0, v1, argb, light);
    }

    @Inject(method = "clear", at = @At("HEAD"))
    private void isomorph$clearSoA(CallbackInfo ci) {
        this.isomorph$usedSoa = false;
        this.isomorph$uniformQuat = true;
    }

    @Inject(method = "forEachParticle", require = 1, at = @At("HEAD"), cancellable = true)
    private void isomorph$forEachFromSoA(QuadParticleRenderState.ParticleConsumer consumer, CallbackInfo ci) {
        if (!this.isomorph$usedSoa) {
            return;
        }
        int n = this.currentParticleIndex;
        for (int i = 0; i < n; i++) {
            consumer.consume(
                    this.isomorph$px[i], this.isomorph$py[i], this.isomorph$pz[i],
                    this.isomorph$qx[i], this.isomorph$qy[i], this.isomorph$qz[i], this.isomorph$qw[i],
                    this.isomorph$size[i],
                    this.isomorph$u0[i], this.isomorph$u1[i], this.isomorph$v0[i], this.isomorph$v1[i],
                    this.isomorph$argb[i], this.isomorph$light[i]);
        }
        ci.cancel();
    }

    @Unique
    private void isomorph$growSoA(int minCap) {
        int newCap = Math.max(1024, this.isomorph$soaCap << 1);
        while (newCap < minCap) newCap <<= 1;
        if (this.isomorph$px == null) {
            this.isomorph$px = new float[newCap];
            this.isomorph$py = new float[newCap];
            this.isomorph$pz = new float[newCap];
            this.isomorph$qx = new float[newCap];
            this.isomorph$qy = new float[newCap];
            this.isomorph$qz = new float[newCap];
            this.isomorph$qw = new float[newCap];
            this.isomorph$size = new float[newCap];
            this.isomorph$u0 = new float[newCap];
            this.isomorph$u1 = new float[newCap];
            this.isomorph$v0 = new float[newCap];
            this.isomorph$v1 = new float[newCap];
            this.isomorph$argb = new int[newCap];
            this.isomorph$light = new int[newCap];
        } else {
            this.isomorph$px = Arrays.copyOf(this.isomorph$px, newCap);
            this.isomorph$py = Arrays.copyOf(this.isomorph$py, newCap);
            this.isomorph$pz = Arrays.copyOf(this.isomorph$pz, newCap);
            this.isomorph$qx = Arrays.copyOf(this.isomorph$qx, newCap);
            this.isomorph$qy = Arrays.copyOf(this.isomorph$qy, newCap);
            this.isomorph$qz = Arrays.copyOf(this.isomorph$qz, newCap);
            this.isomorph$qw = Arrays.copyOf(this.isomorph$qw, newCap);
            this.isomorph$size = Arrays.copyOf(this.isomorph$size, newCap);
            this.isomorph$u0 = Arrays.copyOf(this.isomorph$u0, newCap);
            this.isomorph$u1 = Arrays.copyOf(this.isomorph$u1, newCap);
            this.isomorph$v0 = Arrays.copyOf(this.isomorph$v0, newCap);
            this.isomorph$v1 = Arrays.copyOf(this.isomorph$v1, newCap);
            this.isomorph$argb = Arrays.copyOf(this.isomorph$argb, newCap);
            this.isomorph$light = Arrays.copyOf(this.isomorph$light, newCap);
        }
        this.isomorph$soaCap = newCap;
    }

    @Override public float[] isomorph$floats() { return this.floatValues; }
    @Override public int[] isomorph$ints() { return this.intValues; }
    @Override public int isomorph$count() { return this.currentParticleIndex; }

    @Override
    public void isomorph$forEachVanilla(QuadParticleRenderState.ParticleConsumer consumer) {
        this.forEachParticle(consumer);
    }

    @Override public boolean isomorph$usedSoa() { return this.isomorph$usedSoa; }
    @Override public boolean isomorph$uniformQuat() { return this.isomorph$uniformQuat; }
    @Override public float isomorph$uqx() { return this.isomorph$uqx; }
    @Override public float isomorph$uqy() { return this.isomorph$uqy; }
    @Override public float isomorph$uqz() { return this.isomorph$uqz; }
    @Override public float isomorph$uqw() { return this.isomorph$uqw; }

    @Override public float[] isomorph$px() { return this.isomorph$px; }
    @Override public float[] isomorph$py() { return this.isomorph$py; }
    @Override public float[] isomorph$pz() { return this.isomorph$pz; }
    @Override public float[] isomorph$qx() { return this.isomorph$qx; }
    @Override public float[] isomorph$qy() { return this.isomorph$qy; }
    @Override public float[] isomorph$qz() { return this.isomorph$qz; }
    @Override public float[] isomorph$qw() { return this.isomorph$qw; }
    @Override public float[] isomorph$size() { return this.isomorph$size; }
    @Override public float[] isomorph$u0() { return this.isomorph$u0; }
    @Override public float[] isomorph$u1() { return this.isomorph$u1; }
    @Override public float[] isomorph$v0() { return this.isomorph$v0; }
    @Override public float[] isomorph$v1() { return this.isomorph$v1; }
    @Override public int[] isomorph$argb() { return this.isomorph$argb; }
    @Override public int[] isomorph$light() { return this.isomorph$light; }
}
