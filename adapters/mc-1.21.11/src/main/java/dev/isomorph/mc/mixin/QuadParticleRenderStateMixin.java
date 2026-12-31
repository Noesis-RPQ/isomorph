package dev.isomorph.mc.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.isomorph.core.l2.ArenaRing;
import dev.isomorph.core.l5.SimdParticles;
import dev.isomorph.mc.IsomorphClient;
import dev.isomorph.mc.QuadParticleStorageAccess;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.renderer.feature.ParticleFeatureRenderer;
import net.minecraft.client.renderer.state.QuadParticleRenderState;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.lwjgl.system.MemoryUtil;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = QuadParticleRenderState.class, priority = 900)
public final class QuadParticleRenderStateMixin {
    @Unique private static final boolean LITTLE_ENDIAN = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN;
    @Unique private static final ArenaRing ISOMORPH_RING = new ArenaRing(3, 2 * 1024 * 1024);
    @Unique private static final int MAX_WORKERS = dev.isomorph.mc.IsomorphParallelExtract.maxThreads();
    @Unique private static final float[][] ISOMORPH_SCRATCH_PER_WORKER = new float[MAX_WORKERS][SimdParticles.scratchLength()];
    @Unique private static final float[] ISOMORPH_SCRATCH = ISOMORPH_SCRATCH_PER_WORKER[0];
    @Unique private static final float[][] ISOMORPH_BASIS6_PER_WORKER = new float[MAX_WORKERS][6];
    @Unique private static final float[] ISOMORPH_BASIS6 = ISOMORPH_BASIS6_PER_WORKER[0];

    @Unique private static float[] pPx, pPy, pPz, pSize, pU0, pU1, pV0, pV1, pQx, pQy, pQz, pQw;
    @Unique private static int[] pArgb, pLight;
    @Unique private static float pExX, pExY, pExZ, pEyX, pEyY, pEyZ;
    @Unique private static long pPtr;
    @Unique private static final dev.isomorph.mc.IsomorphParallelExtract.RangeTask UNIFORM_EMIT_TASK =
            (workerId, start, end) -> {
                long out = pPtr + (long) start * 112L;
                float exX = pExX, exY = pExY, exZ = pExZ;
                float eyX = pEyX, eyY = pEyY, eyZ = pEyZ;
                float[] px = pPx, py = pPy, pz = pPz, size = pSize;
                float[] u0 = pU0, u1 = pU1, v0 = pV0, v1 = pV1;
                int[] argb = pArgb, light = pLight;
                for (int i = start; i < end; i++, out += 112L) {
                    float s = size[i];
                    isomorph$writeQuadRaw(
                            out, px[i], py[i], pz[i],
                            exX * s, exY * s, exZ * s,
                            eyX * s, eyY * s, eyZ * s,
                            u0[i], u1[i], v0[i], v1[i],
                            SimdParticles.argbToAbgr(argb[i]), light[i]);
                }
            };
    @Unique private static final dev.isomorph.mc.IsomorphParallelExtract.RangeTask GENERAL_EMIT_TASK =
            (workerId, start, end) -> {
                long out = pPtr + (long) start * 112L;
                float[] scratch = ISOMORPH_SCRATCH_PER_WORKER[workerId];
                float[] basis6 = ISOMORPH_BASIS6_PER_WORKER[workerId];
                float[] px = pPx, py = pPy, pz = pPz, size = pSize;
                float[] u0 = pU0, u1 = pU1, v0 = pV0, v1 = pV1;
                float[] qx = pQx, qy = pQy, qz = pQz, qw = pQw;
                int[] argb = pArgb, light = pLight;
                int lanes = SimdParticles.vectorLanes();
                int l1 = lanes, l2 = lanes * 2, l3 = lanes * 3, l4 = lanes * 4, l5 = lanes * 5;
                int i = start;
                while (i + lanes <= end) {
                    int n = SimdParticles.computeSoABasisChunk(qx, qy, qz, qw, size, i, end, scratch);
                    if (n == 0) break;
                    for (int k = 0; k < n; k++, out += 112L) {
                        int idx = i + k;
                        isomorph$writeQuadRaw(
                                out, px[idx], py[idx], pz[idx],
                                scratch[k], scratch[l1 + k], scratch[l2 + k],
                                scratch[l3 + k], scratch[l4 + k], scratch[l5 + k],
                                u0[idx], u1[idx], v0[idx], v1[idx],
                                SimdParticles.argbToAbgr(argb[idx]), light[idx]);
                    }
                    i += n;
                }
                for (; i < end; i++, out += 112L) {
                    SimdParticles.computeUnitBasis(qx[i], qy[i], qz[i], qw[i], basis6);
                    float s = size[i];
                    isomorph$writeQuadRaw(
                            out, px[i], py[i], pz[i],
                            basis6[0] * s, basis6[1] * s, basis6[2] * s,
                            basis6[3] * s, basis6[4] * s, basis6[5] * s,
                            u0[i], u1[i], v0[i], v1[i],
                            SimdParticles.argbToAbgr(argb[i]), light[i]);
                }
            };
    @Unique private static final Vector4f ISOMORPH_UNIT_COLOR = new Vector4f(1.0f, 1.0f, 1.0f, 1.0f);
    @Unique private static final Vector3f ISOMORPH_ZERO_VEC = new Vector3f();
    @Unique private static final Matrix4f ISOMORPH_IDENTITY_MAT = new Matrix4f();

    @Shadow @Final private Map<SingleQuadParticle.Layer, ?> particles;
    @Shadow private int particleCount;

    @Unique private Object isomorph$lastLayer;
    @Unique private Object isomorph$lastStorage;

    @WrapOperation(
            method = "add",
            at = @At(value = "INVOKE", target = "Ljava/util/Map;computeIfAbsent(Ljava/lang/Object;Ljava/util/function/Function;)Ljava/lang/Object;"))
    private Object isomorph$mruLayerLookup(
            Map<?, ?> map, Object key, Function<?, ?> mappingFunction, Operation<Object> original) {
        if (IsomorphClient.enabled && key == this.isomorph$lastLayer && this.isomorph$lastStorage != null) {
            return this.isomorph$lastStorage;
        }
        Object storage = original.call(map, key, mappingFunction);
        this.isomorph$lastLayer = key;
        this.isomorph$lastStorage = storage;
        return storage;
    }

    @WrapOperation(
            method = "add",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/state/QuadParticleRenderState$Storage;add(FFFFFFFFFFFFII)V"))
    private void isomorph$redirectStorageAdd(
            @Coerce Object storageObj,
            float px, float py, float pz,
            float qx, float qy, float qz, float qw,
            float size, float u0, float u1, float v0, float v1,
            int argb, int light, Operation<Void> original) {
        if (storageObj instanceof QuadParticleStorageAccess access && access.isomorph$addParticle(
                px, py, pz, qx, qy, qz, qw, size, u0, u1, v0, v1, argb, light)) {
            return;
        }
        original.call(storageObj, px, py, pz, qx, qy, qz, qw, size, u0, u1, v0, v1, argb, light);
    }

    @Inject(method = "clear", at = @At("HEAD"))
    private void isomorph$clearMruLayer(CallbackInfo ci) {
        this.isomorph$lastLayer = null;
        this.isomorph$lastStorage = null;
    }

    @Inject(method = "prepare", at = @At("HEAD"), cancellable = true)
    private void isomorph$prepareArenaSimd(
            ParticleFeatureRenderer.ParticleBufferCache cache,
            CallbackInfoReturnable<QuadParticleRenderState.PreparedBuffers> cir) {
        if (!IsomorphClient.enabled) {
            return;
        }
        int totalParticles = this.particleCount;
        if (totalParticles <= 0) {
            cir.setReturnValue(null);
            return;
        }
        int totalBytes = totalParticles * SimdParticles.QUAD_BYTES;
        if (totalBytes <= 0 || totalBytes > ISOMORPH_RING.slotCapacity()) {
            return;
        }

        ISOMORPH_RING.beginFrame();
        int baseOff = ISOMORPH_RING.reserve(totalBytes);
        if (baseOff < 0) {
            return;
        }
        ByteBuffer ringBuf = ISOMORPH_RING.backingBuffer();
        long ringBaseAddr = MemoryUtil.memAddress(ringBuf);
        Map<SingleQuadParticle.Layer, QuadParticleRenderState.PreparedLayer> layers =
                new HashMap<>(Math.max(4, this.particles.size() * 2));

        int writePos = baseOff;
        int vertexOffset = 0;
        int emittedParticles = 0;

        for (Map.Entry<SingleQuadParticle.Layer, ?> entry : this.particles.entrySet()) {
            QuadParticleStorageAccess storage = (QuadParticleStorageAccess) entry.getValue();
            int count = storage.isomorph$count();
            if (count <= 0) {
                continue;
            }
            int written;
            if (storage.isomorph$usedSoa() && LITTLE_ENDIAN) {
                written = isomorph$emitSoaRaw(storage, count, ringBaseAddr + writePos);
            } else if (storage.isomorph$usedSoa()) {
                if (storage.isomorph$uniformQuat()) {
                    written = SimdParticles.emitUniformQuatSoA(
                            storage.isomorph$px(), storage.isomorph$py(), storage.isomorph$pz(),
                            storage.isomorph$uqx(), storage.isomorph$uqy(), storage.isomorph$uqz(), storage.isomorph$uqw(),
                            storage.isomorph$size(),
                            storage.isomorph$u0(), storage.isomorph$u1(), storage.isomorph$v0(), storage.isomorph$v1(),
                            storage.isomorph$argb(), storage.isomorph$light(),
                            count, ringBuf, writePos, ISOMORPH_SCRATCH);
                } else {
                    written = SimdParticles.emitFromSoA(
                            storage.isomorph$px(), storage.isomorph$py(), storage.isomorph$pz(),
                            storage.isomorph$qx(), storage.isomorph$qy(), storage.isomorph$qz(), storage.isomorph$qw(),
                            storage.isomorph$size(),
                            storage.isomorph$u0(), storage.isomorph$u1(), storage.isomorph$v0(), storage.isomorph$v1(),
                            storage.isomorph$argb(), storage.isomorph$light(),
                            count, ringBuf, writePos, ISOMORPH_SCRATCH);
                }
            } else {
                written = SimdParticles.emitFromInterleaved(
                        storage.isomorph$floats(), storage.isomorph$ints(), count, ringBuf, writePos);
            }
            writePos += written;
            layers.put(entry.getKey(), new QuadParticleRenderState.PreparedLayer(vertexOffset, count * 6));
            vertexOffset += count * 4;
            emittedParticles += count;
        }

        if (emittedParticles == 0) {
            cir.setReturnValue(null);
            return;
        }

        if (IsomorphClient.STATS) {
            IsomorphClient.fastParticles += emittedParticles;
        }

        ringBuf.limit(writePos).position(baseOff);
        cache.write(ringBuf);
        ringBuf.clear();

        int indexCount = emittedParticles * 6;
        RenderSystem.getSequentialBuffer(VertexFormat.Mode.QUADS).getBuffer(indexCount);
        GpuBufferSlice transform = RenderSystem.getDynamicUniforms().writeTransform(
                RenderSystem.getModelViewMatrix(),
                ISOMORPH_UNIT_COLOR,
                ISOMORPH_ZERO_VEC,
                ISOMORPH_IDENTITY_MAT);

        cir.setReturnValue(new QuadParticleRenderState.PreparedBuffers(indexCount, transform, layers));
    }

    @Unique
    private static int isomorph$emitSoaRaw(QuadParticleStorageAccess storage, int count, long ptr) {
        float[] px = storage.isomorph$px(), py = storage.isomorph$py(), pz = storage.isomorph$pz();
        float[] size = storage.isomorph$size();
        float[] u0 = storage.isomorph$u0(), u1 = storage.isomorph$u1();
        float[] v0 = storage.isomorph$v0(), v1 = storage.isomorph$v1();
        int[] argb = storage.isomorph$argb(), light = storage.isomorph$light();

        long out = ptr;
        if (storage.isomorph$uniformQuat()) {
            SimdParticles.computeUnitBasis(
                    storage.isomorph$uqx(), storage.isomorph$uqy(), storage.isomorph$uqz(), storage.isomorph$uqw(),
                    ISOMORPH_BASIS6);
            float exX = ISOMORPH_BASIS6[0], exY = ISOMORPH_BASIS6[1], exZ = ISOMORPH_BASIS6[2];
            float eyX = ISOMORPH_BASIS6[3], eyY = ISOMORPH_BASIS6[4], eyZ = ISOMORPH_BASIS6[5];
            if (count >= 1024) {
                pPx = px; pPy = py; pPz = pz; pSize = size;
                pU0 = u0; pU1 = u1; pV0 = v0; pV1 = v1;
                pArgb = argb; pLight = light;
                pExX = exX; pExY = exY; pExZ = exZ;
                pEyX = eyX; pEyY = eyY; pEyZ = eyZ;
                pPtr = ptr;
                dev.isomorph.mc.IsomorphParallelExtract.parallelFor(count, 512, UNIFORM_EMIT_TASK);
                return count * SimdParticles.QUAD_BYTES;
            }
            for (int i = 0; i < count; i++, out += 112L) {
                float s = size[i];
                isomorph$writeQuadRaw(
                        out, px[i], py[i], pz[i],
                        exX * s, exY * s, exZ * s,
                        eyX * s, eyY * s, eyZ * s,
                        u0[i], u1[i], v0[i], v1[i],
                        SimdParticles.argbToAbgr(argb[i]), light[i]);
            }
            return count * SimdParticles.QUAD_BYTES;
        }

        float[] qx = storage.isomorph$qx(), qy = storage.isomorph$qy();
        float[] qz = storage.isomorph$qz(), qw = storage.isomorph$qw();
        if (count >= 1024) {
            pPx = px; pPy = py; pPz = pz; pSize = size;
            pU0 = u0; pU1 = u1; pV0 = v0; pV1 = v1;
            pQx = qx; pQy = qy; pQz = qz; pQw = qw;
            pArgb = argb; pLight = light;
            pPtr = ptr;
            dev.isomorph.mc.IsomorphParallelExtract.parallelFor(count, 512, GENERAL_EMIT_TASK);
            return count * SimdParticles.QUAD_BYTES;
        }
        float[] scratch = ISOMORPH_SCRATCH_PER_WORKER[0];
        int lanes = SimdParticles.vectorLanes();
        int l1 = lanes, l2 = lanes * 2, l3 = lanes * 3, l4 = lanes * 4, l5 = lanes * 5;
        int i = 0;
        while (i + lanes <= count) {
            int n = SimdParticles.computeSoABasisChunk(qx, qy, qz, qw, size, i, count, scratch);
            if (n == 0) break;
            for (int k = 0; k < n; k++, out += 112L) {
                int idx = i + k;
                isomorph$writeQuadRaw(
                        out, px[idx], py[idx], pz[idx],
                        scratch[k], scratch[l1 + k], scratch[l2 + k],
                        scratch[l3 + k], scratch[l4 + k], scratch[l5 + k],
                        u0[idx], u1[idx], v0[idx], v1[idx],
                        SimdParticles.argbToAbgr(argb[idx]), light[idx]);
            }
            i += n;
        }
        for (; i < count; i++, out += 112L) {
            SimdParticles.computeUnitBasis(qx[i], qy[i], qz[i], qw[i], ISOMORPH_BASIS6);
            float s = size[i];
            isomorph$writeQuadRaw(
                    out, px[i], py[i], pz[i],
                    ISOMORPH_BASIS6[0] * s, ISOMORPH_BASIS6[1] * s, ISOMORPH_BASIS6[2] * s,
                    ISOMORPH_BASIS6[3] * s, ISOMORPH_BASIS6[4] * s, ISOMORPH_BASIS6[5] * s,
                    u0[i], u1[i], v0[i], v1[i],
                    SimdParticles.argbToAbgr(argb[i]), light[i]);
        }
        return count * SimdParticles.QUAD_BYTES;
    }

    @Unique
    private static void isomorph$writeQuadRaw(
            long out,
            float px, float py, float pz,
            float rx, float ry, float rz,
            float ux, float uy, float uz,
            float u0, float u1, float v0, float v1,
            int abgr, int light) {

        float pxp = px + rx, pxm = px - rx;
        float pyp = py + ry, pym = py - ry;
        float pzp = pz + rz, pzm = pz - rz;

        long u0i = Float.floatToRawIntBits(u0) & 0xFFFFFFFFL;
        long u1i = Float.floatToRawIntBits(u1) & 0xFFFFFFFFL;
        long v0s = (long) Float.floatToRawIntBits(v0) << 32;
        long v1s = (long) Float.floatToRawIntBits(v1) << 32;
        long colLight = (abgr & 0xFFFFFFFFL) | ((long) light << 32);

        MemoryUtil.memPutFloat(out,        pxp - ux);
        MemoryUtil.memPutFloat(out + 4L,   pyp - uy);
        MemoryUtil.memPutFloat(out + 8L,   pzp - uz);
        MemoryUtil.memPutLong(out + 12L,   u1i | v1s);
        MemoryUtil.memPutLong(out + 20L,   colLight);

        MemoryUtil.memPutFloat(out + 28L,  pxp + ux);
        MemoryUtil.memPutFloat(out + 32L,  pyp + uy);
        MemoryUtil.memPutFloat(out + 36L,  pzp + uz);
        MemoryUtil.memPutLong(out + 40L,   u1i | v0s);
        MemoryUtil.memPutLong(out + 48L,   colLight);

        MemoryUtil.memPutFloat(out + 56L,  pxm + ux);
        MemoryUtil.memPutFloat(out + 60L,  pym + uy);
        MemoryUtil.memPutFloat(out + 64L,  pzm + uz);
        MemoryUtil.memPutLong(out + 68L,   u0i | v0s);
        MemoryUtil.memPutLong(out + 76L,   colLight);

        MemoryUtil.memPutFloat(out + 84L,  pxm - ux);
        MemoryUtil.memPutFloat(out + 88L,  pym - uy);
        MemoryUtil.memPutFloat(out + 92L,  pzm - uz);
        MemoryUtil.memPutLong(out + 96L,   u0i | v1s);
        MemoryUtil.memPutLong(out + 104L,  colLight);
    }
}
