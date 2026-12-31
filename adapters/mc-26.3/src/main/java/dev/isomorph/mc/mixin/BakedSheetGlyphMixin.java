package dev.isomorph.mc.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.isomorph.core.l2.DirectVertexWriter;
import dev.isomorph.mc.IsomorphBulkBuffer;
import dev.isomorph.mc.IsomorphClient;
import java.nio.ByteOrder;
import net.minecraft.client.gui.font.glyphs.BakedSheetGlyph;
import org.joml.Matrix4fc;
import org.lwjgl.system.MemoryUtil;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(BakedSheetGlyph.class)
public final class BakedSheetGlyphMixin {
    @Unique private static final boolean LITTLE_ENDIAN = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN;

    @Shadow @Final private float u0;
    @Shadow @Final private float u1;
    @Shadow @Final private float v0;
    @Shadow @Final private float v1;
    @Shadow @Final private float left;
    @Shadow @Final private float right;
    @Shadow @Final private float up;
    @Shadow @Final private float down;

    @Shadow
    private void render(
            boolean italic, float x, float y, float z,
            Matrix4fc pose, VertexConsumer consumer,
            int color, boolean bold, int light) {}

    @WrapOperation(
            method = "renderChar",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/gui/font/glyphs/BakedSheetGlyph;render(ZFFFLorg/joml/Matrix4fc;Lcom/mojang/blaze3d/vertex/VertexConsumer;IZI)V"))
    private void isomorph$directGlyphQuad(
            BakedSheetGlyph self,
            boolean italic, float x, float y, float z,
            Matrix4fc pose, VertexConsumer consumer,
            int color, boolean bold, int light,
            Operation<Void> original) {
        if (self != (Object) this) {
            original.call(self, italic, x, y, z, pose, consumer, color, bold, light);
            return;
        }
        if (!LITTLE_ENDIAN || !IsomorphClient.enabled || !(consumer instanceof IsomorphBulkBuffer bulk)) {
            this.render(italic, x, y, z, pose, consumer, color, bold, light);
            return;
        }
        int layout;
        long ptr = bulk.isomorph$reserveBulk(4, DefaultVertexFormat.POSITION_TEX_LIGHTMAP_COLOR);
        if (ptr != 0L) {
            layout = 0;
        } else {
            ptr = bulk.isomorph$reserveBulk(4, DefaultVertexFormat.POSITION_TEX_COLOR);
            if (ptr != 0L) {
                layout = 1;
            } else {
                ptr = bulk.isomorph$reserveBulk(4, DefaultVertexFormat.POSITION_COLOR_TEX_LIGHTMAP);
                if (ptr == 0L) {
                    this.render(italic, x, y, z, pose, consumer, color, bold, light);
                    return;
                }
                layout = 2;
            }
        }

        float extra = bold ? 0.1f : 0.0f;
        float x0 = x + this.left;
        float x1 = x + this.right;
        float y0 = y + this.up;
        float y1 = y + this.down;
        float shearTop = italic ? (1.0f - 0.25f * this.up) : 0.0f;
        float shearBot = italic ? (1.0f - 0.25f * this.down) : 0.0f;

        float vx0 = x0 + shearTop - extra;
        float vy0 = y0 - extra;
        float vx1 = x0 + shearBot - extra;
        float vy1 = y1 + extra;
        float vx2 = x1 + shearBot + extra;
        float vx3 = x1 + shearTop + extra;

        float ox0, oy0, oz0, ox1, oy1, oz1, ox2, oy2, oz2, ox3, oy3, oz3;
        int props = pose.properties();
        if ((props & Matrix4fc.PROPERTY_IDENTITY) != 0) {
            ox0 = vx0; oy0 = vy0; oz0 = z;
            ox1 = vx1; oy1 = vy1; oz1 = z;
            ox2 = vx2; oy2 = vy1; oz2 = z;
            ox3 = vx3; oy3 = vy0; oz3 = z;
        } else if ((props & Matrix4fc.PROPERTY_TRANSLATION) != 0) {
            float tx = pose.m30(), ty = pose.m31(), pz = z + pose.m32();
            ox0 = vx0 + tx; oy0 = vy0 + ty; oz0 = pz;
            ox1 = vx1 + tx; oy1 = vy1 + ty; oz1 = pz;
            ox2 = vx2 + tx; oy2 = vy1 + ty; oz2 = pz;
            ox3 = vx3 + tx; oy3 = vy0 + ty; oz3 = pz;
        } else {
            float m00 = pose.m00(), m01 = pose.m01(), m02 = pose.m02();
            float m10 = pose.m10(), m11 = pose.m11(), m12 = pose.m12();
            float z0 = org.joml.Math.fma(pose.m20(), z, pose.m30());
            float z1 = org.joml.Math.fma(pose.m21(), z, pose.m31());
            float z2 = org.joml.Math.fma(pose.m22(), z, pose.m32());
            ox0 = org.joml.Math.fma(m00, vx0, org.joml.Math.fma(m10, vy0, z0));
            oy0 = org.joml.Math.fma(m01, vx0, org.joml.Math.fma(m11, vy0, z1));
            oz0 = org.joml.Math.fma(m02, vx0, org.joml.Math.fma(m12, vy0, z2));
            ox1 = org.joml.Math.fma(m00, vx1, org.joml.Math.fma(m10, vy1, z0));
            oy1 = org.joml.Math.fma(m01, vx1, org.joml.Math.fma(m11, vy1, z1));
            oz1 = org.joml.Math.fma(m02, vx1, org.joml.Math.fma(m12, vy1, z2));
            ox2 = org.joml.Math.fma(m00, vx2, org.joml.Math.fma(m10, vy1, z0));
            oy2 = org.joml.Math.fma(m01, vx2, org.joml.Math.fma(m11, vy1, z1));
            oz2 = org.joml.Math.fma(m02, vx2, org.joml.Math.fma(m12, vy1, z2));
            ox3 = org.joml.Math.fma(m00, vx3, org.joml.Math.fma(m10, vy0, z0));
            oy3 = org.joml.Math.fma(m01, vx3, org.joml.Math.fma(m11, vy0, z1));
            oz3 = org.joml.Math.fma(m02, vx3, org.joml.Math.fma(m12, vy0, z2));
        }

        int abgr = DirectVertexWriter.argbToAbgr(color);
        if (dev.isomorph.mc.IsomorphLocalTextCache.capturing) {
            if (layout == 0) {
                dev.isomorph.mc.IsomorphLocalTextCache.recordQuad(
                        vx0, vx1, vx2, vx3, vy0, vy1, z, this.u0, this.v0, this.u1, this.v1, abgr);
            } else {
                dev.isomorph.mc.IsomorphLocalTextCache.abortCapture();
            }
        }
        if (layout == 0) {
            putPosTexLmCol(ptr,        ox0, oy0, oz0, this.u0, this.v0, light, abgr);
            putPosTexLmCol(ptr + 28L,  ox1, oy1, oz1, this.u0, this.v1, light, abgr);
            putPosTexLmCol(ptr + 56L,  ox2, oy2, oz2, this.u1, this.v1, light, abgr);
            putPosTexLmCol(ptr + 84L,  ox3, oy3, oz3, this.u1, this.v0, light, abgr);
        } else if (layout == 1) {
            putPosTexCol(ptr,        ox0, oy0, oz0, this.u0, this.v0, abgr);
            putPosTexCol(ptr + 24L,  ox1, oy1, oz1, this.u0, this.v1, abgr);
            putPosTexCol(ptr + 48L,  ox2, oy2, oz2, this.u1, this.v1, abgr);
            putPosTexCol(ptr + 72L,  ox3, oy3, oz3, this.u1, this.v0, abgr);
        } else {
            putPosColTexLm(ptr,        ox0, oy0, oz0, abgr, this.u0, this.v0, light);
            putPosColTexLm(ptr + 28L,  ox1, oy1, oz1, abgr, this.u0, this.v1, light);
            putPosColTexLm(ptr + 56L,  ox2, oy2, oz2, abgr, this.u1, this.v1, light);
            putPosColTexLm(ptr + 84L,  ox3, oy3, oz3, abgr, this.u1, this.v0, light);
        }
        if (IsomorphClient.STATS) IsomorphClient.fastGlyphQuads++;
    }

    @Unique
    private static void putPosTexLmCol(
            long p, float x, float y, float z, float u, float v, int light, int abgr) {
        MemoryUtil.memPutFloat(p,       x);
        MemoryUtil.memPutFloat(p + 4L,  y);
        MemoryUtil.memPutFloat(p + 8L,  z);
        MemoryUtil.memPutFloat(p + 12L, u);
        MemoryUtil.memPutFloat(p + 16L, v);
        MemoryUtil.memPutInt(p + 20L,   light);
        MemoryUtil.memPutInt(p + 24L,   abgr);
    }

    @Unique
    private static void putPosTexCol(
            long p, float x, float y, float z, float u, float v, int abgr) {
        MemoryUtil.memPutFloat(p,       x);
        MemoryUtil.memPutFloat(p + 4L,  y);
        MemoryUtil.memPutFloat(p + 8L,  z);
        MemoryUtil.memPutFloat(p + 12L, u);
        MemoryUtil.memPutFloat(p + 16L, v);
        MemoryUtil.memPutInt(p + 20L,   abgr);
    }

    @Unique
    private static void putPosColTexLm(
            long p, float x, float y, float z, int abgr, float u, float v, int light) {
        MemoryUtil.memPutFloat(p,       x);
        MemoryUtil.memPutFloat(p + 4L,  y);
        MemoryUtil.memPutFloat(p + 8L,  z);
        MemoryUtil.memPutInt(p + 12L,   abgr);
        MemoryUtil.memPutFloat(p + 16L, u);
        MemoryUtil.memPutFloat(p + 20L, v);
        MemoryUtil.memPutInt(p + 24L,   light);
    }
}
