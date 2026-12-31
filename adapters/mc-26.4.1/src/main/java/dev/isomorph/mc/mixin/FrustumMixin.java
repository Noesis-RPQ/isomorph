package dev.isomorph.mc.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.isomorph.mc.IsomorphClient;
import net.minecraft.client.renderer.culling.Frustum;
import org.joml.FrustumIntersection;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Frustum.class)
public final class FrustumMixin {

    @Unique private static final float ISOMORPH_PLANE_EPS = 0.004f;

    @Shadow @Final private Matrix4f matrix;
    @Shadow private double camX;
    @Shadow private double camY;
    @Shadow private double camZ;

    @Unique private float isomorph$p0x, isomorph$p0y, isomorph$p0z, isomorph$p0w, isomorph$p0wVis, isomorph$a0x, isomorph$a0y, isomorph$a0z;
    @Unique private float isomorph$p1x, isomorph$p1y, isomorph$p1z, isomorph$p1w, isomorph$p1wVis, isomorph$a1x, isomorph$a1y, isomorph$a1z;
    @Unique private float isomorph$p2x, isomorph$p2y, isomorph$p2z, isomorph$p2w, isomorph$p2wVis, isomorph$a2x, isomorph$a2y, isomorph$a2z;
    @Unique private float isomorph$p3x, isomorph$p3y, isomorph$p3z, isomorph$p3w, isomorph$p3wVis, isomorph$a3x, isomorph$a3y, isomorph$a3z;
    @Unique private float isomorph$p4x, isomorph$p4y, isomorph$p4z, isomorph$p4w, isomorph$p4wVis, isomorph$a4x, isomorph$a4y, isomorph$a4z;
    @Unique private float isomorph$p5x, isomorph$p5y, isomorph$p5z, isomorph$p5w, isomorph$p5wVis, isomorph$a5x, isomorph$a5y, isomorph$a5z;
    @Unique private boolean isomorph$planesReady;

    @Inject(method = "calculateFrustum", at = @At("TAIL"))
    private void isomorph$syncPlanes(Matrix4fc modelView, Matrix4f projection, CallbackInfo ci) {
        isomorph$extractPlanes(this.matrix);
    }

    @Inject(method = "set", at = @At("TAIL"))
    private void isomorph$syncSetPlanes(Frustum other, CallbackInfo ci) {
        isomorph$extractPlanes(this.matrix);
    }

    @Inject(method = "<init>(Lnet/minecraft/client/renderer/culling/Frustum;)V", at = @At("TAIL"))
    private void isomorph$syncCopyPlanes(Frustum other, CallbackInfo ci) {
        isomorph$extractPlanes(this.matrix);
    }

    @Unique
    private void isomorph$extractPlanes(Matrix4f m) {
        float m00 = m.m00(), m01 = m.m01(), m02 = m.m02(), m03 = m.m03();
        float m10 = m.m10(), m11 = m.m11(), m12 = m.m12(), m13 = m.m13();
        float m20 = m.m20(), m21 = m.m21(), m22 = m.m22(), m23 = m.m23();
        float m30 = m.m30(), m31 = m.m31(), m32 = m.m32(), m33 = m.m33();

        float x = m03 + m00, y = m13 + m10, z = m23 + m20, w = m33 + m30;
        float inv = org.joml.Math.invsqrt(x * x + y * y + z * z);
        isomorph$p0x = x * inv; isomorph$p0y = y * inv; isomorph$p0z = z * inv; isomorph$p0w = w * inv;
        isomorph$p0wVis = isomorph$p0w + ISOMORPH_PLANE_EPS;
        isomorph$a0x = Math.abs(isomorph$p0x); isomorph$a0y = Math.abs(isomorph$p0y); isomorph$a0z = Math.abs(isomorph$p0z);

        x = m03 - m00; y = m13 - m10; z = m23 - m20; w = m33 - m30;
        inv = org.joml.Math.invsqrt(x * x + y * y + z * z);
        isomorph$p1x = x * inv; isomorph$p1y = y * inv; isomorph$p1z = z * inv; isomorph$p1w = w * inv;
        isomorph$p1wVis = isomorph$p1w + ISOMORPH_PLANE_EPS;
        isomorph$a1x = Math.abs(isomorph$p1x); isomorph$a1y = Math.abs(isomorph$p1y); isomorph$a1z = Math.abs(isomorph$p1z);

        x = m03 + m01; y = m13 + m11; z = m23 + m21; w = m33 + m31;
        inv = org.joml.Math.invsqrt(x * x + y * y + z * z);
        isomorph$p2x = x * inv; isomorph$p2y = y * inv; isomorph$p2z = z * inv; isomorph$p2w = w * inv;
        isomorph$p2wVis = isomorph$p2w + ISOMORPH_PLANE_EPS;
        isomorph$a2x = Math.abs(isomorph$p2x); isomorph$a2y = Math.abs(isomorph$p2y); isomorph$a2z = Math.abs(isomorph$p2z);

        x = m03 - m01; y = m13 - m11; z = m23 - m21; w = m33 - m31;
        inv = org.joml.Math.invsqrt(x * x + y * y + z * z);
        isomorph$p3x = x * inv; isomorph$p3y = y * inv; isomorph$p3z = z * inv; isomorph$p3w = w * inv;
        isomorph$p3wVis = isomorph$p3w + ISOMORPH_PLANE_EPS;
        isomorph$a3x = Math.abs(isomorph$p3x); isomorph$a3y = Math.abs(isomorph$p3y); isomorph$a3z = Math.abs(isomorph$p3z);

        x = m03 + m02; y = m13 + m12; z = m23 + m22; w = m33 + m32;
        inv = org.joml.Math.invsqrt(x * x + y * y + z * z);
        isomorph$p4x = x * inv; isomorph$p4y = y * inv; isomorph$p4z = z * inv; isomorph$p4w = w * inv;
        isomorph$p4wVis = isomorph$p4w + ISOMORPH_PLANE_EPS;
        isomorph$a4x = Math.abs(isomorph$p4x); isomorph$a4y = Math.abs(isomorph$p4y); isomorph$a4z = Math.abs(isomorph$p4z);

        x = m03 - m02; y = m13 - m12; z = m23 - m22; w = m33 - m32;
        inv = org.joml.Math.invsqrt(x * x + y * y + z * z);
        isomorph$p5x = x * inv; isomorph$p5y = y * inv; isomorph$p5z = z * inv; isomorph$p5w = w * inv;
        isomorph$p5wVis = isomorph$p5w + ISOMORPH_PLANE_EPS;
        isomorph$a5x = Math.abs(isomorph$p5x); isomorph$a5y = Math.abs(isomorph$p5y); isomorph$a5z = Math.abs(isomorph$p5z);

        this.isomorph$planesReady = true;
    }

    @WrapOperation(
            method = "isVisible",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/culling/Frustum;cubeInFrustum(DDDDDD)I"))
    private int isomorph$fastIsVisible(Frustum self,
            double minX, double minY, double minZ, double maxX, double maxY, double maxZ,
            Operation<Integer> original) {
        if (!IsomorphClient.enabled || !this.isomorph$planesReady) {
            return original.call(self, minX, minY, minZ, maxX, maxY, maxZ);
        }
        double dex = (maxX - minX) * 0.5;
        double dey = (maxY - minY) * 0.5;
        double dez = (maxZ - minZ) * 0.5;
        float cx = (float) (minX + dex - this.camX);
        float cy = (float) (minY + dey - this.camY);
        float cz = (float) (minZ + dez - this.camZ);
        float ex = (float) dex;
        float ey = (float) dey;
        float ez = (float) dez;
        if (isomorph$p0x * cx + isomorph$p0y * cy + isomorph$p0z * cz + isomorph$p0wVis
                + isomorph$a0x * ex + isomorph$a0y * ey + isomorph$a0z * ez < 0.0f) return 0;
        if (isomorph$p1x * cx + isomorph$p1y * cy + isomorph$p1z * cz + isomorph$p1wVis
                + isomorph$a1x * ex + isomorph$a1y * ey + isomorph$a1z * ez < 0.0f) return 1;
        if (isomorph$p2x * cx + isomorph$p2y * cy + isomorph$p2z * cz + isomorph$p2wVis
                + isomorph$a2x * ex + isomorph$a2y * ey + isomorph$a2z * ez < 0.0f) return 2;
        if (isomorph$p3x * cx + isomorph$p3y * cy + isomorph$p3z * cz + isomorph$p3wVis
                + isomorph$a3x * ex + isomorph$a3y * ey + isomorph$a3z * ez < 0.0f) return 3;
        if (isomorph$p4x * cx + isomorph$p4y * cy + isomorph$p4z * cz + isomorph$p4wVis
                + isomorph$a4x * ex + isomorph$a4y * ey + isomorph$a4z * ez < 0.0f) return 4;
        if (isomorph$p5x * cx + isomorph$p5y * cy + isomorph$p5z * cz + isomorph$p5wVis
                + isomorph$a5x * ex + isomorph$a5y * ey + isomorph$a5z * ez < 0.0f) return 5;
        return FrustumIntersection.INTERSECT;
    }

    @WrapOperation(
            method = "cubeInFrustum(DDDDDD)I",
            at = @At(value = "INVOKE", target = "Lorg/joml/FrustumIntersection;intersectAab(FFFFFF)I"))
    private int isomorph$fastCubeInFrustum(FrustumIntersection inst,
            float minX, float minY, float minZ, float maxX, float maxY, float maxZ,
            Operation<Integer> original) {
        if (!IsomorphClient.enabled || !this.isomorph$planesReady) {
            return original.call(inst, minX, minY, minZ, maxX, maxY, maxZ);
        }
        float ex = (maxX - minX) * 0.5f;
        float ey = (maxY - minY) * 0.5f;
        float ez = (maxZ - minZ) * 0.5f;
        float cx = minX + ex;
        float cy = minY + ey;
        float cz = minZ + ez;

        float d = isomorph$p0x * cx + isomorph$p0y * cy + isomorph$p0z * cz + isomorph$p0w;
        float r = isomorph$a0x * ex + isomorph$a0y * ey + isomorph$a0z * ez;
        if (d + r < -ISOMORPH_PLANE_EPS) return 0;
        boolean inside = d - r >= ISOMORPH_PLANE_EPS;

        d = isomorph$p1x * cx + isomorph$p1y * cy + isomorph$p1z * cz + isomorph$p1w;
        r = isomorph$a1x * ex + isomorph$a1y * ey + isomorph$a1z * ez;
        if (d + r < -ISOMORPH_PLANE_EPS) return 1;
        inside &= d - r >= ISOMORPH_PLANE_EPS;

        d = isomorph$p2x * cx + isomorph$p2y * cy + isomorph$p2z * cz + isomorph$p2w;
        r = isomorph$a2x * ex + isomorph$a2y * ey + isomorph$a2z * ez;
        if (d + r < -ISOMORPH_PLANE_EPS) return 2;
        inside &= d - r >= ISOMORPH_PLANE_EPS;

        d = isomorph$p3x * cx + isomorph$p3y * cy + isomorph$p3z * cz + isomorph$p3w;
        r = isomorph$a3x * ex + isomorph$a3y * ey + isomorph$a3z * ez;
        if (d + r < -ISOMORPH_PLANE_EPS) return 3;
        inside &= d - r >= ISOMORPH_PLANE_EPS;

        d = isomorph$p4x * cx + isomorph$p4y * cy + isomorph$p4z * cz + isomorph$p4w;
        r = isomorph$a4x * ex + isomorph$a4y * ey + isomorph$a4z * ez;
        if (d + r < -ISOMORPH_PLANE_EPS) return 4;
        inside &= d - r >= ISOMORPH_PLANE_EPS;

        d = isomorph$p5x * cx + isomorph$p5y * cy + isomorph$p5z * cz + isomorph$p5w;
        r = isomorph$a5x * ex + isomorph$a5y * ey + isomorph$a5z * ez;
        if (d + r < -ISOMORPH_PLANE_EPS) return 5;
        inside &= d - r >= ISOMORPH_PLANE_EPS;

        return inside ? FrustumIntersection.INSIDE : FrustumIntersection.INTERSECT;
    }

    @WrapOperation(
            method = "pointInFrustum",
            at = @At(value = "INVOKE", target = "Lorg/joml/FrustumIntersection;testPoint(FFF)Z"))
    private boolean isomorph$fastPointInFrustum(FrustumIntersection inst, float x, float y, float z, Operation<Boolean> original) {
        if (!IsomorphClient.enabled || !this.isomorph$planesReady) {
            return original.call(inst, x, y, z);
        }
        return isomorph$p0x * x + isomorph$p0y * y + isomorph$p0z * z + isomorph$p0w >= 0.0f
                && isomorph$p1x * x + isomorph$p1y * y + isomorph$p1z * z + isomorph$p1w >= 0.0f
                && isomorph$p2x * x + isomorph$p2y * y + isomorph$p2z * z + isomorph$p2w >= 0.0f
                && isomorph$p3x * x + isomorph$p3y * y + isomorph$p3z * z + isomorph$p3w >= 0.0f
                && isomorph$p4x * x + isomorph$p4y * y + isomorph$p4z * z + isomorph$p4w >= 0.0f
                && isomorph$p5x * x + isomorph$p5y * y + isomorph$p5z * z + isomorph$p5w >= 0.0f;
    }
}
