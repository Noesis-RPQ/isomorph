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
import org.joml.Matrix4f;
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

    @WrapOperation(
            method = "renderChar",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/gui/font/glyphs/BakedSheetGlyph;render(ZFFFLorg/joml/Matrix4f;Lcom/mojang/blaze3d/vertex/VertexConsumer;IZI)V"))
    private void isomorph$directGlyphQuad(
            BakedSheetGlyph self,
            boolean italic, float x, float y, float z,
            Matrix4f pose, VertexConsumer consumer,
            int color, boolean bold, int light,
            Operation<Void> original) {
        if (self != (Object) this || !LITTLE_ENDIAN || !IsomorphClient.enabled
                || !(consumer instanceof IsomorphBulkBuffer bulk)) {
            original.call(self, italic, x, y, z, pose, consumer, color, bold, light);
            return;
        }
        long ptr = bulk.isomorph$reserveBulk(4, DefaultVertexFormat.POSITION_COLOR_TEX_LIGHTMAP);
        if (ptr == 0L) {
            original.call(self, italic, x, y, z, pose, consumer, color, bold, light);
            return;
        }

        float x0 = x + this.left;
        float x1 = x + this.right;
        float y0 = y + this.up;
        float y1 = y + this.down;
        float sTop = italic ? (1.0f - 0.25f * this.up) : 0.0f;
        float sBot = italic ? (1.0f - 0.25f * this.down) : 0.0f;
        float extra = bold ? 0.1f : 0.0f;

        float vx0 = x0 + sTop - extra;
        float vy0 = y0 - extra;
        float vx1 = x0 + sBot - extra;
        float vy1 = y1 + extra;
        float vx2 = x1 + sBot + extra;
        float vx3 = x1 + sTop + extra;

        int abgr = DirectVertexWriter.argbToAbgr(color);
        int props = pose.properties();
        float m30 = pose.m30(), m31 = pose.m31(), m32 = pose.m32();
        if ((props & Matrix4f.PROPERTY_IDENTITY) != 0) {
            putGlyphVertex(ptr,        vx0, vy0, z, abgr, this.u0, this.v0, light);
            putGlyphVertex(ptr + 28L,  vx1, vy1, z, abgr, this.u0, this.v1, light);
            putGlyphVertex(ptr + 56L,  vx2, vy1, z, abgr, this.u1, this.v1, light);
            putGlyphVertex(ptr + 84L,  vx3, vy0, z, abgr, this.u1, this.v0, light);
        } else if ((props & Matrix4f.PROPERTY_TRANSLATION) != 0) {
            float tz = z + m32;
            putGlyphVertex(ptr,        vx0 + m30, vy0 + m31, tz, abgr, this.u0, this.v0, light);
            putGlyphVertex(ptr + 28L,  vx1 + m30, vy1 + m31, tz, abgr, this.u0, this.v1, light);
            putGlyphVertex(ptr + 56L,  vx2 + m30, vy1 + m31, tz, abgr, this.u1, this.v1, light);
            putGlyphVertex(ptr + 84L,  vx3 + m30, vy0 + m31, tz, abgr, this.u1, this.v0, light);
        } else {
            float m00 = pose.m00(), m01 = pose.m01(), m02 = pose.m02();
            float m10 = pose.m10(), m11 = pose.m11(), m12 = pose.m12();
            float m20 = pose.m20(), m21 = pose.m21(), m22 = pose.m22();
            float z0 = org.joml.Math.fma(m20, z, m30);
            float z1 = org.joml.Math.fma(m21, z, m31);
            float z2 = org.joml.Math.fma(m22, z, m32);
            putGlyphVertex(ptr,
                    org.joml.Math.fma(m00, vx0, org.joml.Math.fma(m10, vy0, z0)),
                    org.joml.Math.fma(m01, vx0, org.joml.Math.fma(m11, vy0, z1)),
                    org.joml.Math.fma(m02, vx0, org.joml.Math.fma(m12, vy0, z2)),
                    abgr, this.u0, this.v0, light);
            putGlyphVertex(ptr + 28L,
                    org.joml.Math.fma(m00, vx1, org.joml.Math.fma(m10, vy1, z0)),
                    org.joml.Math.fma(m01, vx1, org.joml.Math.fma(m11, vy1, z1)),
                    org.joml.Math.fma(m02, vx1, org.joml.Math.fma(m12, vy1, z2)),
                    abgr, this.u0, this.v1, light);
            putGlyphVertex(ptr + 56L,
                    org.joml.Math.fma(m00, vx2, org.joml.Math.fma(m10, vy1, z0)),
                    org.joml.Math.fma(m01, vx2, org.joml.Math.fma(m11, vy1, z1)),
                    org.joml.Math.fma(m02, vx2, org.joml.Math.fma(m12, vy1, z2)),
                    abgr, this.u1, this.v1, light);
            putGlyphVertex(ptr + 84L,
                    org.joml.Math.fma(m00, vx3, org.joml.Math.fma(m10, vy0, z0)),
                    org.joml.Math.fma(m01, vx3, org.joml.Math.fma(m11, vy0, z1)),
                    org.joml.Math.fma(m02, vx3, org.joml.Math.fma(m12, vy0, z2)),
                    abgr, this.u1, this.v0, light);
        }
        if (IsomorphClient.STATS) IsomorphClient.fastGlyphQuads++;
    }

    @Unique
    private static void putGlyphVertex(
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
