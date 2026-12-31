package dev.isomorph.mc.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.SheetedDecalTextureGenerator;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.isomorph.mc.IsomorphClient;
import net.minecraft.client.model.geom.builders.UVPair;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.SpriteCoordinateExpander;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.util.ARGB;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3fc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

@Mixin(VertexConsumer.class)
public interface VertexConsumerPutBulkMixin {
    @Shadow
    void addVertex(
            float x, float y, float z, int color, float u, float v,
            int overlay, int light, float nx, float ny, float nz);

    @WrapMethod(method = "putBulkData(Lcom/mojang/blaze3d/vertex/PoseStack$Pose;Lnet/minecraft/client/renderer/block/model/BakedQuad;FFFFII)V")
    private void isomorph$zeroAllocPutBulkSimple(
            PoseStack.Pose pose, BakedQuad quad,
            float r, float g, float b, float a, int light, int overlay,
            Operation<Void> original) {
        if (!IsomorphClient.enabled) {
            original.call(pose, quad, r, g, b, a, light, overlay);
            return;
        }
        Class<?> cls = this.getClass();
        if (cls != BufferBuilder.class
                && cls != SpriteCoordinateExpander.class
                && cls != SheetedDecalTextureGenerator.class) {
            original.call(pose, quad, r, g, b, a, light, overlay);
            return;
        }
        int color = ARGB.colorFromFloat(a, r, g, b);
        int packedLight = LightTexture.lightCoordsWithEmission(light, quad.lightEmission());
        isomorph$emitQuadUniform(pose, quad, color, packedLight, overlay);
    }

    @WrapMethod(method = "putBulkData(Lcom/mojang/blaze3d/vertex/PoseStack$Pose;Lnet/minecraft/client/renderer/block/model/BakedQuad;[FFFFF[II)V")
    private void isomorph$zeroAllocPutBulkWeighted(
            PoseStack.Pose pose, BakedQuad quad,
            float[] brightness, float r, float g, float b, float a, int[] lights, int overlay,
            Operation<Void> original) {
        if (!IsomorphClient.enabled) {
            original.call(pose, quad, brightness, r, g, b, a, lights, overlay);
            return;
        }
        isomorph$emitQuadWeighted(pose, quad, brightness, r, g, b, a, lights, overlay);
    }

    @Unique
    private void isomorph$emitQuadUniform(
            PoseStack.Pose pose, BakedQuad quad, int color, int packedLight, int overlay) {
        Vector3fc dir = quad.direction().getUnitVec3f();
        Matrix3f nMat = pose.normal();
        float dx = dir.x();
        float dy = dir.y();
        float dz = dir.z();
        float nx = org.joml.Math.fma(nMat.m00(), dx, org.joml.Math.fma(nMat.m10(), dy, nMat.m20() * dz));
        float ny = org.joml.Math.fma(nMat.m01(), dx, org.joml.Math.fma(nMat.m11(), dy, nMat.m21() * dz));
        float nz = org.joml.Math.fma(nMat.m02(), dx, org.joml.Math.fma(nMat.m12(), dy, nMat.m22() * dz));
        if (!((PoseAccessor) (Object) pose).isomorph$trustedNormals()) {
            float invLen = org.joml.Math.invsqrt(
                    org.joml.Math.fma(nx, nx, org.joml.Math.fma(ny, ny, nz * nz)));
            nx *= invLen;
            ny *= invLen;
            nz *= invLen;
        }

        Matrix4f m = pose.pose();
        int props = m.properties();
        boolean identity = (props & Matrix4fc.PROPERTY_IDENTITY) != 0;
        boolean translation = !identity && (props & Matrix4fc.PROPERTY_TRANSLATION) != 0;
        float m00 = m.m00(), m10 = m.m10(), m20 = m.m20(), m30 = m.m30();
        float m01 = m.m01(), m11 = m.m11(), m21 = m.m21(), m31 = m.m31();
        float m02 = m.m02(), m12 = m.m12(), m22 = m.m22(), m32 = m.m32();

        for (int i = 0; i < 4; i++) {
            Vector3fc p = quad.position(i);
            float x = p.x();
            float y = p.y();
            float z = p.z();
            float tx;
            float ty;
            float tz;
            if (identity) {
                tx = x;
                ty = y;
                tz = z;
            } else if (translation) {
                tx = x + m30;
                ty = y + m31;
                tz = z + m32;
            } else {
                tx = org.joml.Math.fma(m00, x, org.joml.Math.fma(m10, y, org.joml.Math.fma(m20, z, m30)));
                ty = org.joml.Math.fma(m01, x, org.joml.Math.fma(m11, y, org.joml.Math.fma(m21, z, m31)));
                tz = org.joml.Math.fma(m02, x, org.joml.Math.fma(m12, y, org.joml.Math.fma(m22, z, m32)));
            }
            long uv = quad.packedUV(i);
            this.addVertex(
                    tx, ty, tz, color,
                    UVPair.unpackU(uv), UVPair.unpackV(uv),
                    overlay, packedLight, nx, ny, nz);
        }
    }

    @Unique
    private void isomorph$emitQuadWeighted(
            PoseStack.Pose pose, BakedQuad quad,
            float[] brightness, float r, float g, float b, float a, int[] lights, int overlay) {
        Vector3fc dir = quad.direction().getUnitVec3f();
        Matrix3f nMat = pose.normal();
        float dx = dir.x();
        float dy = dir.y();
        float dz = dir.z();
        float nx = org.joml.Math.fma(nMat.m00(), dx, org.joml.Math.fma(nMat.m10(), dy, nMat.m20() * dz));
        float ny = org.joml.Math.fma(nMat.m01(), dx, org.joml.Math.fma(nMat.m11(), dy, nMat.m21() * dz));
        float nz = org.joml.Math.fma(nMat.m02(), dx, org.joml.Math.fma(nMat.m12(), dy, nMat.m22() * dz));
        if (!((PoseAccessor) (Object) pose).isomorph$trustedNormals()) {
            float invLen = org.joml.Math.invsqrt(
                    org.joml.Math.fma(nx, nx, org.joml.Math.fma(ny, ny, nz * nz)));
            nx *= invLen;
            ny *= invLen;
            nz *= invLen;
        }

        int lightEmission = quad.lightEmission();
        Matrix4f m = pose.pose();
        int props = m.properties();
        boolean identity = (props & Matrix4fc.PROPERTY_IDENTITY) != 0;
        boolean translation = !identity && (props & Matrix4fc.PROPERTY_TRANSLATION) != 0;
        float m00 = m.m00(), m10 = m.m10(), m20 = m.m20(), m30 = m.m30();
        float m01 = m.m01(), m11 = m.m11(), m21 = m.m21(), m31 = m.m31();
        float m02 = m.m02(), m12 = m.m12(), m22 = m.m22(), m32 = m.m32();

        for (int i = 0; i < 4; i++) {
            Vector3fc p = quad.position(i);
            long uv = quad.packedUV(i);
            float br = brightness[i];
            int color = ARGB.colorFromFloat(a, br * r, br * g, br * b);
            int packedLight = LightTexture.lightCoordsWithEmission(lights[i], lightEmission);
            float x = p.x();
            float y = p.y();
            float z = p.z();
            float tx;
            float ty;
            float tz;
            if (identity) {
                tx = x;
                ty = y;
                tz = z;
            } else if (translation) {
                tx = x + m30;
                ty = y + m31;
                tz = z + m32;
            } else {
                tx = org.joml.Math.fma(m00, x, org.joml.Math.fma(m10, y, org.joml.Math.fma(m20, z, m30)));
                ty = org.joml.Math.fma(m01, x, org.joml.Math.fma(m11, y, org.joml.Math.fma(m21, z, m31)));
                tz = org.joml.Math.fma(m02, x, org.joml.Math.fma(m12, y, org.joml.Math.fma(m22, z, m32)));
            }
            this.addVertex(
                    tx, ty, tz, color,
                    UVPair.unpackU(uv), UVPair.unpackV(uv),
                    overlay, packedLight, nx, ny, nz);
        }
    }
}
