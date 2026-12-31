package dev.isomorph.mc.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.isomorph.mc.IsomorphBulkBuffer;
import dev.isomorph.mc.IsomorphClient;
import dev.isomorph.mc.IsomorphVisibility;
import java.nio.ByteOrder;
import net.minecraft.client.Camera;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.SingleQuadParticle;
import org.joml.Quaternionf;
import org.lwjgl.system.MemoryUtil;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SingleQuadParticle.class)
public abstract class SingleQuadParticleMixin extends Particle {
    @Unique private static final boolean LITTLE_ENDIAN = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN;
    @Unique private static final Quaternionf ISOMORPH_SCRATCH_QUAT = new Quaternionf();

    protected SingleQuadParticleMixin() {
        super(null, 0, 0, 0);
    }

    @Shadow public abstract float getQuadSize(float partialTick);
    @Shadow protected abstract float getU0();
    @Shadow protected abstract float getU1();
    @Shadow protected abstract float getV0();
    @Shadow protected abstract float getV1();

    @Inject(
            method = "render(Lcom/mojang/blaze3d/vertex/VertexConsumer;Lnet/minecraft/client/Camera;F)V",
            at = @At("HEAD"),
            cancellable = true)
    private void isomorph$cullOccludedParticle(VertexConsumer consumer, Camera camera, float partialTick, CallbackInfo ci) {
        if (IsomorphVisibility.isActive()
                && IsomorphVisibility.isParticleOccluded(
                        this.x, this.y, this.z, this.xo, this.yo, this.zo, this.getQuadSize(partialTick))) {
            ci.cancel();
        }
    }

    @WrapOperation(
            method = "render(Lcom/mojang/blaze3d/vertex/VertexConsumer;Lnet/minecraft/client/Camera;F)V",
            at = @At(value = "NEW", target = "org/joml/Quaternionf"))
    private Quaternionf isomorph$reuseQuat(Operation<Quaternionf> original) {
        return IsomorphClient.enabled ? ISOMORPH_SCRATCH_QUAT.identity() : original.call();
    }

    @Inject(
            method = "renderRotatedQuad(Lcom/mojang/blaze3d/vertex/VertexConsumer;Lorg/joml/Quaternionf;FFFF)V",
            at = @At("HEAD"),
            cancellable = true)
    private void isomorph$emitQuadDirect(
            VertexConsumer consumer, Quaternionf q, float x, float y, float z, float partialTick, CallbackInfo ci) {
        if (!IsomorphClient.enabled || !LITTLE_ENDIAN || !(consumer instanceof IsomorphBulkBuffer bulk)) {
            return;
        }
        long ptr = bulk.isomorph$reserveBulk(4, DefaultVertexFormat.PARTICLE);
        if (ptr == 0L) {
            return;
        }
        float size = this.getQuadSize(partialTick);
        float u0 = this.getU0();
        float u1 = this.getU1();
        float v0 = this.getV0();
        float v1 = this.getV1();
        int light = this.getLightColor(partialTick);

        float qx = q.x, qy = q.y, qz = q.z, qw = q.w;
        float xx = qx * qx, yy = qy * qy, zz = qz * qz;
        float xy = qx * qy, xz = qx * qz, yz = qy * qz;
        float wx = qw * qx, wy = qw * qy, wz = qw * qz;

        float rx = (1.0f - 2.0f * (yy + zz)) * size;
        float ry = (2.0f * (xy + wz)) * size;
        float rz = (2.0f * (xz - wy)) * size;

        float ux = (2.0f * (xy - wz)) * size;
        float uy = (1.0f - 2.0f * (xx + zz)) * size;
        float uz = (2.0f * (yz + wx)) * size;

        int r = (int) (this.rCol * 255.0f);
        int g = (int) (this.gCol * 255.0f);
        int b = (int) (this.bCol * 255.0f);
        int a = (int) (this.alpha * 255.0f);
        int abgr = (r & 0xFF) | ((g & 0xFF) << 8) | ((b & 0xFF) << 16) | ((a & 0xFF) << 24);

        writeParticleVertex(ptr,         x + rx - ux, y + ry - uy, z + rz - uz, u1, v1, abgr, light);
        writeParticleVertex(ptr + 28L,   x + rx + ux, y + ry + uy, z + rz + uz, u1, v0, abgr, light);
        writeParticleVertex(ptr + 56L,   x - rx + ux, y - ry + uy, z - rz + uz, u0, v0, abgr, light);
        writeParticleVertex(ptr + 84L,   x - rx - ux, y - ry - uy, z - rz - uz, u0, v1, abgr, light);

        if (IsomorphClient.STATS) {
            IsomorphClient.fastParticles++;
        }
        ci.cancel();
    }

    @Unique
    private static void writeParticleVertex(
            long p, float x, float y, float z, float u, float v, int abgr, int light) {
        MemoryUtil.memPutFloat(p,       x);
        MemoryUtil.memPutFloat(p + 4L,  y);
        MemoryUtil.memPutFloat(p + 8L,  z);
        MemoryUtil.memPutFloat(p + 12L, u);
        MemoryUtil.memPutFloat(p + 16L, v);
        MemoryUtil.memPutInt(p + 20L,   abgr);
        MemoryUtil.memPutInt(p + 24L,   light);
    }
}
