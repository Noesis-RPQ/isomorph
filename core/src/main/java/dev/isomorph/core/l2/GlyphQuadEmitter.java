package dev.isomorph.core.l2;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

public final class GlyphQuadEmitter {
    public static final int STRIDE_POSITION_COLOR_TEX_LIGHT = 28;
    public static final int STRIDE_POSITION_TEX_COLOR = 24;
    public static final int STRIDE_GUI_20 = 20;

    public static final int QUAD_BYTES_28 = STRIDE_POSITION_COLOR_TEX_LIGHT * 4;
    public static final int QUAD_BYTES_24 = STRIDE_POSITION_TEX_COLOR * 4;
    public static final int QUAD_BYTES_20 = STRIDE_GUI_20 * 4;

    private static final boolean LITTLE_ENDIAN = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN;
    private static final VarHandle LONG_LE_BUF =
            MethodHandles.byteBufferViewVarHandle(long[].class, ByteOrder.LITTLE_ENDIAN);

    private ByteBuffer buf;
    private int startOffset;
    private int cursor;
    private int limit;
    private int quadsEmitted;

    private float m00 = 1.0f, m01 = 0.0f;
    private float m10 = 0.0f, m11 = 1.0f;
    private float m20 = 0.0f, m21 = 0.0f;
    private float z = 0.0f;
    private boolean axisAligned = true;

    private int abgrColor = 0xFFFFFFFF;
    private int abgrShadowColor = 0xFF3F3F3F;
    private int packedLight = 0x00F000F0;
    private boolean dropShadow = false;
    private float shadowOffX = 1.0f;
    private float shadowOffY = 1.0f;
    private float shadowOffZ = 0.0f;

    public GlyphQuadEmitter() {}

    public void bind(ByteBuffer buffer, int offset, int capacity) {
        if (buffer.order() != ByteOrder.nativeOrder()) {
            throw new IllegalArgumentException("Buffer must use native byte order");
        }
        if (offset < 0 || capacity < 0 || offset + capacity > buffer.capacity()) {
            throw new IllegalArgumentException("Slice out of bounds");
        }
        this.buf = buffer;
        this.startOffset = offset;
        this.cursor = offset;
        this.limit = offset + capacity;
        this.quadsEmitted = 0;
    }

    public int bytesWritten() { return cursor - startOffset; }
    public int cursor() { return cursor; }
    public int remaining() { return limit - cursor; }
    public int quadsEmitted() { return quadsEmitted; }

    public void reset() {
        this.cursor = this.startOffset;
        this.quadsEmitted = 0;
    }

    public static int argbToAbgr(int argb) {
        return DirectVertexWriter.argbToAbgr(argb);
    }

    public static int computeDropShadowArgb(int argb) {
        return (argb & 0xFF000000) | ((argb & 0x00FCFCFC) >>> 2);
    }

    public void setTransform2D(
            float m00, float m01, float m10, float m11, float m20, float m21, float z) {
        this.m00 = m00;
        this.m01 = m01;
        this.m10 = m10;
        this.m11 = m11;
        this.m20 = m20;
        this.m21 = m21;
        this.z = z;

        this.axisAligned = Float.floatToRawIntBits(m01) == 0
                && Float.floatToRawIntBits(m10) == 0
                && Float.floatToRawIntBits(m20) != 0x80000000
                && Float.floatToRawIntBits(m21) != 0x80000000;
    }

    public void setTransformIdentity(float z) {
        setTransform2D(1.0f, 0.0f, 0.0f, 1.0f, 0.0f, 0.0f, z);
    }

    public void setStyle(
            int argbColor, int argbShadowColor, int packedLight,
            boolean dropShadow, float shadowOffX, float shadowOffY, float shadowOffZ) {
        setStyleAbgr(
                argbToAbgr(argbColor),
                argbToAbgr(argbShadowColor),
                packedLight,
                dropShadow,
                shadowOffX, shadowOffY, shadowOffZ);
    }

    public void setStyleAbgr(
            int abgrColor, int abgrShadowColor, int packedLight,
            boolean dropShadow, float shadowOffX, float shadowOffY, float shadowOffZ) {
        this.abgrColor = abgrColor;
        this.abgrShadowColor = abgrShadowColor;
        this.packedLight = packedLight;
        this.dropShadow = dropShadow;
        this.shadowOffX = shadowOffX;
        this.shadowOffY = shadowOffY;
        this.shadowOffZ = shadowOffZ;
    }

    private static long pack(int lo, int hi) {
        return ((long) hi << 32) | (lo & 0xFFFFFFFFL);
    }

    public boolean emitGlyph28(
            float x0, float y0, float x1, float y1,
            float u0, float v0, float u1, float v1) {
        return emitGlyph28Italic(x0, y0, x1, y1, 0.0f, 0.0f, u0, v0, u1, v1);
    }

    public boolean emitGlyph28Italic(
            float x0, float y0, float x1, float y1,
            float topSkew, float botSkew,
            float u0, float v0, float u1, float v1) {
        int needed = dropShadow ? (QUAD_BYTES_28 << 1) : QUAD_BYTES_28;
        int o = cursor;
        if (o + needed > limit) return false;
        ByteBuffer b = buf;
        if (dropShadow) {
            writeQuad28Scalar(
                    b, o,
                    x0 + shadowOffX, y0 + shadowOffY, x1 + shadowOffX, y1 + shadowOffY,
                    topSkew, botSkew, z + shadowOffZ,
                    u0, v0, u1, v1, abgrShadowColor, packedLight);
            o += QUAD_BYTES_28;
            quadsEmitted++;
        }
        writeQuad28Scalar(
                b, o,
                x0, y0, x1, y1,
                topSkew, botSkew, z,
                u0, v0, u1, v1, abgrColor, packedLight);
        cursor = o + QUAD_BYTES_28;
        quadsEmitted++;
        return true;
    }

    public boolean emitGlyph20(
            float x0, float y0, float x1, float y1,
            float u0, float v0, float u1, float v1) {
        int needed = dropShadow ? (QUAD_BYTES_20 << 1) : QUAD_BYTES_20;
        int o = cursor;
        if (o + needed > limit) return false;
        ByteBuffer b = buf;
        if (dropShadow) {
            writeQuad20Scalar(
                    b, o,
                    x0 + shadowOffX, y0 + shadowOffY, x1 + shadowOffX, y1 + shadowOffY,
                    u0, v0, u1, v1, abgrShadowColor);
            o += QUAD_BYTES_20;
            quadsEmitted++;
        }
        writeQuad20Scalar(b, o, x0, y0, x1, y1, u0, v0, u1, v1, abgrColor);
        cursor = o + QUAD_BYTES_20;
        quadsEmitted++;
        return true;
    }

    public boolean emitGlyph24(
            float x0, float y0, float x1, float y1,
            float u0, float v0, float u1, float v1) {
        int needed = dropShadow ? (QUAD_BYTES_24 << 1) : QUAD_BYTES_24;
        int o = cursor;
        if (o + needed > limit) return false;
        ByteBuffer b = buf;
        if (dropShadow) {
            writeQuad24Scalar(
                    b, o,
                    x0 + shadowOffX, y0 + shadowOffY, x1 + shadowOffX, y1 + shadowOffY,
                    z + shadowOffZ, u0, v0, u1, v1, abgrShadowColor);
            o += QUAD_BYTES_24;
            quadsEmitted++;
        }
        writeQuad24Scalar(b, o, x0, y0, x1, y1, z, u0, v0, u1, v1, abgrColor);
        cursor = o + QUAD_BYTES_24;
        quadsEmitted++;
        return true;
    }

    public int emitBatch28(
            float[] x0, float[] y0, float[] x1, float[] y1,
            float[] u0, float[] v0, float[] u1, float[] v1,
            int count) {
        boolean shadow = dropShadow;
        int perGlyphBytes = shadow ? (QUAD_BYTES_28 << 1) : QUAD_BYTES_28;
        int maxGlyphs = Math.min(count, (limit - cursor) / perGlyphBytes);
        if (maxGlyphs <= 0) return 0;

        ByteBuffer b = buf;
        int o = cursor;
        if (!LITTLE_ENDIAN) {
            o = emitBatch28Fallback(b, o, x0, y0, x1, y1, u0, v0, u1, v1, maxGlyphs);
        } else if (axisAligned) {
            if (shadow) {
                o = emitBatch28AxisAlignedShadow(b, o, x0, y0, x1, y1, u0, v0, u1, v1, maxGlyphs);
            } else {
                o = emitBatch28AxisAlignedNoShadow(b, o, x0, y0, x1, y1, u0, v0, u1, v1, maxGlyphs);
            }
        } else {
            o = emitBatch28AffineSwar(b, o, x0, y0, x1, y1, u0, v0, u1, v1, maxGlyphs, shadow);
        }
        cursor = o;
        quadsEmitted += shadow ? (maxGlyphs << 1) : maxGlyphs;
        return maxGlyphs;
    }

    private int emitBatch28AxisAlignedShadow(
            ByteBuffer b, int o,
            float[] x0, float[] y0, float[] x1, float[] y1,
            float[] u0, float[] v0, float[] u1, float[] v1,
            int maxGlyphs) {
        float a00 = m00, a11 = m11, a20 = m20, a21 = m21;
        float sx = shadowOffX, sy = shadowOffY;
        int mainZBits = Float.floatToRawIntBits(z);
        int shadZBits = Float.floatToRawIntBits(z + shadowOffZ);
        int mainCol = abgrColor, shadCol = abgrShadowColor, lgt = packedLight;

        long mainZAbgr = pack(mainZBits, mainCol);
        long shadZAbgr = pack(shadZBits, shadCol);
        long lightLo = lgt & 0xFFFFFFFFL;
        long mainZHi = (long) mainZBits << 32;
        long shadZHi = (long) shadZBits << 32;
        long mainColLo = mainCol & 0xFFFFFFFFL;
        long shadColLo = shadCol & 0xFFFFFFFFL;
        long lightHi = (long) lgt << 32;

        for (int i = 0; i < maxGlyphs; i++) {
            float gx0 = x0[i], gy0 = y0[i], gx1 = x1[i], gy1 = y1[i];
            int iu0 = Float.floatToRawIntBits(u0[i]);
            int iv0 = Float.floatToRawIntBits(v0[i]);
            int iu1 = Float.floatToRawIntBits(u1[i]);
            int iv1 = Float.floatToRawIntBits(v1[i]);

            long uv00 = pack(iu0, iv0);
            long uv11 = pack(iu1, iv1);
            long v1Light = (iv1 & 0xFFFFFFFFL) | lightHi;
            long v0Light = (iv0 & 0xFFFFFFFFL) | lightHi;
            long u0Hi = (long) iu0 << 32;
            long u1Hi = (long) iu1 << 32;

            int stx0 = Float.floatToRawIntBits(a00 * (gx0 + sx) + a20);
            int sty0 = Float.floatToRawIntBits(a11 * (gy0 + sy) + a21);
            int stx1 = Float.floatToRawIntBits(a00 * (gx1 + sx) + a20);
            int sty1 = Float.floatToRawIntBits(a11 * (gy1 + sy) + a21);

            LONG_LE_BUF.set(b, o,       pack(stx0, sty0));
            LONG_LE_BUF.set(b, o + 8,   shadZAbgr);
            LONG_LE_BUF.set(b, o + 16,  uv00);
            LONG_LE_BUF.set(b, o + 24,  lightLo | ((long) stx0 << 32));
            LONG_LE_BUF.set(b, o + 32,  (sty1 & 0xFFFFFFFFL) | shadZHi);
            LONG_LE_BUF.set(b, o + 40,  shadColLo | u0Hi);
            LONG_LE_BUF.set(b, o + 48,  v1Light);
            LONG_LE_BUF.set(b, o + 56,  pack(stx1, sty1));
            LONG_LE_BUF.set(b, o + 64,  shadZAbgr);
            LONG_LE_BUF.set(b, o + 72,  uv11);
            LONG_LE_BUF.set(b, o + 80,  lightLo | ((long) stx1 << 32));
            LONG_LE_BUF.set(b, o + 88,  (sty0 & 0xFFFFFFFFL) | shadZHi);
            LONG_LE_BUF.set(b, o + 96,  shadColLo | u1Hi);
            LONG_LE_BUF.set(b, o + 104, v0Light);

            int mtx0 = Float.floatToRawIntBits(a00 * gx0 + a20);
            int mty0 = Float.floatToRawIntBits(a11 * gy0 + a21);
            int mtx1 = Float.floatToRawIntBits(a00 * gx1 + a20);
            int mty1 = Float.floatToRawIntBits(a11 * gy1 + a21);

            LONG_LE_BUF.set(b, o + 112, pack(mtx0, mty0));
            LONG_LE_BUF.set(b, o + 120, mainZAbgr);
            LONG_LE_BUF.set(b, o + 128, uv00);
            LONG_LE_BUF.set(b, o + 136, lightLo | ((long) mtx0 << 32));
            LONG_LE_BUF.set(b, o + 144, (mty1 & 0xFFFFFFFFL) | mainZHi);
            LONG_LE_BUF.set(b, o + 152, mainColLo | u0Hi);
            LONG_LE_BUF.set(b, o + 160, v1Light);
            LONG_LE_BUF.set(b, o + 168, pack(mtx1, mty1));
            LONG_LE_BUF.set(b, o + 176, mainZAbgr);
            LONG_LE_BUF.set(b, o + 184, uv11);
            LONG_LE_BUF.set(b, o + 192, lightLo | ((long) mtx1 << 32));
            LONG_LE_BUF.set(b, o + 200, (mty0 & 0xFFFFFFFFL) | mainZHi);
            LONG_LE_BUF.set(b, o + 208, mainColLo | u1Hi);
            LONG_LE_BUF.set(b, o + 216, v0Light);

            o += QUAD_BYTES_28 << 1;
        }
        return o;
    }

    private int emitBatch28AxisAlignedNoShadow(
            ByteBuffer b, int o,
            float[] x0, float[] y0, float[] x1, float[] y1,
            float[] u0, float[] v0, float[] u1, float[] v1,
            int maxGlyphs) {
        float a00 = m00, a11 = m11, a20 = m20, a21 = m21;
        int mainZBits = Float.floatToRawIntBits(z);
        int mainCol = abgrColor, lgt = packedLight;
        long mainZAbgr = pack(mainZBits, mainCol);
        long lightLo = lgt & 0xFFFFFFFFL;
        long mainZHi = (long) mainZBits << 32;
        long mainColLo = mainCol & 0xFFFFFFFFL;
        long lightHi = (long) lgt << 32;

        for (int i = 0; i < maxGlyphs; i++) {
            int mtx0 = Float.floatToRawIntBits(a00 * x0[i] + a20);
            int mty0 = Float.floatToRawIntBits(a11 * y0[i] + a21);
            int mtx1 = Float.floatToRawIntBits(a00 * x1[i] + a20);
            int mty1 = Float.floatToRawIntBits(a11 * y1[i] + a21);
            int iu0 = Float.floatToRawIntBits(u0[i]);
            int iv0 = Float.floatToRawIntBits(v0[i]);
            int iu1 = Float.floatToRawIntBits(u1[i]);
            int iv1 = Float.floatToRawIntBits(v1[i]);

            LONG_LE_BUF.set(b, o,       pack(mtx0, mty0));
            LONG_LE_BUF.set(b, o + 8,   mainZAbgr);
            LONG_LE_BUF.set(b, o + 16,  pack(iu0, iv0));
            LONG_LE_BUF.set(b, o + 24,  lightLo | ((long) mtx0 << 32));
            LONG_LE_BUF.set(b, o + 32,  (mty1 & 0xFFFFFFFFL) | mainZHi);
            LONG_LE_BUF.set(b, o + 40,  mainColLo | ((long) iu0 << 32));
            LONG_LE_BUF.set(b, o + 48,  (iv1 & 0xFFFFFFFFL) | lightHi);
            LONG_LE_BUF.set(b, o + 56,  pack(mtx1, mty1));
            LONG_LE_BUF.set(b, o + 64,  mainZAbgr);
            LONG_LE_BUF.set(b, o + 72,  pack(iu1, iv1));
            LONG_LE_BUF.set(b, o + 80,  lightLo | ((long) mtx1 << 32));
            LONG_LE_BUF.set(b, o + 88,  (mty0 & 0xFFFFFFFFL) | mainZHi);
            LONG_LE_BUF.set(b, o + 96,  mainColLo | ((long) iu1 << 32));
            LONG_LE_BUF.set(b, o + 104, (iv0 & 0xFFFFFFFFL) | lightHi);
            o += QUAD_BYTES_28;
        }
        return o;
    }

    private int emitBatch28AffineSwar(
            ByteBuffer b, int o,
            float[] x0, float[] y0, float[] x1, float[] y1,
            float[] u0, float[] v0, float[] u1, float[] v1,
            int maxGlyphs, boolean shadow) {
        float a00 = m00, a01 = m01, a10 = m10, a11 = m11, a20 = m20, a21 = m21;
        float sx = shadowOffX, sy = shadowOffY;
        int mainZBits = Float.floatToRawIntBits(z);
        int shadZBits = Float.floatToRawIntBits(z + shadowOffZ);
        int mainCol = abgrColor, shadCol = abgrShadowColor, lgt = packedLight;

        long mainZAbgr = pack(mainZBits, mainCol);
        long shadZAbgr = pack(shadZBits, shadCol);
        long lightLo = lgt & 0xFFFFFFFFL;
        long mainZHi = (long) mainZBits << 32;
        long shadZHi = (long) shadZBits << 32;
        long mainColLo = mainCol & 0xFFFFFFFFL;
        long shadColLo = shadCol & 0xFFFFFFFFL;
        long lightHi = (long) lgt << 32;

        for (int i = 0; i < maxGlyphs; i++) {
            float gx0 = x0[i], gy0 = y0[i], gx1 = x1[i], gy1 = y1[i];
            int iu0 = Float.floatToRawIntBits(u0[i]);
            int iv0 = Float.floatToRawIntBits(v0[i]);
            int iu1 = Float.floatToRawIntBits(u1[i]);
            int iv1 = Float.floatToRawIntBits(v1[i]);
            long uv00 = pack(iu0, iv0);
            long uv11 = pack(iu1, iv1);
            long v1Light = (iv1 & 0xFFFFFFFFL) | lightHi;
            long v0Light = (iv0 & 0xFFFFFFFFL) | lightHi;
            long u0Hi = (long) iu0 << 32;
            long u1Hi = (long) iu1 << 32;

            if (shadow) {
                float sx0 = gx0 + sx, sy0 = gy0 + sy, sx1 = gx1 + sx, sy1 = gy1 + sy;
                float m00x0 = a00 * sx0, m01x0 = a01 * sx0, m00x1 = a00 * sx1, m01x1 = a01 * sx1;
                float m10y0 = a10 * sy0, m11y0 = a11 * sy0, m10y1 = a10 * sy1, m11y1 = a11 * sy1;
                int v0x = Float.floatToRawIntBits(m00x0 + m10y0 + a20);
                int v0y = Float.floatToRawIntBits(m01x0 + m11y0 + a21);
                int v1x = Float.floatToRawIntBits(m00x0 + m10y1 + a20);
                int v1y = Float.floatToRawIntBits(m01x0 + m11y1 + a21);
                int v2x = Float.floatToRawIntBits(m00x1 + m10y1 + a20);
                int v2y = Float.floatToRawIntBits(m01x1 + m11y1 + a21);
                int v3x = Float.floatToRawIntBits(m00x1 + m10y0 + a20);
                int v3y = Float.floatToRawIntBits(m01x1 + m11y0 + a21);

                LONG_LE_BUF.set(b, o,       pack(v0x, v0y));
                LONG_LE_BUF.set(b, o + 8,   shadZAbgr);
                LONG_LE_BUF.set(b, o + 16,  uv00);
                LONG_LE_BUF.set(b, o + 24,  lightLo | ((long) v1x << 32));
                LONG_LE_BUF.set(b, o + 32,  (v1y & 0xFFFFFFFFL) | shadZHi);
                LONG_LE_BUF.set(b, o + 40,  shadColLo | u0Hi);
                LONG_LE_BUF.set(b, o + 48,  v1Light);
                LONG_LE_BUF.set(b, o + 56,  pack(v2x, v2y));
                LONG_LE_BUF.set(b, o + 64,  shadZAbgr);
                LONG_LE_BUF.set(b, o + 72,  uv11);
                LONG_LE_BUF.set(b, o + 80,  lightLo | ((long) v3x << 32));
                LONG_LE_BUF.set(b, o + 88,  (v3y & 0xFFFFFFFFL) | shadZHi);
                LONG_LE_BUF.set(b, o + 96,  shadColLo | u1Hi);
                LONG_LE_BUF.set(b, o + 104, v0Light);
                o += QUAD_BYTES_28;
            }

            float m00x0 = a00 * gx0, m01x0 = a01 * gx0, m00x1 = a00 * gx1, m01x1 = a01 * gx1;
            float m10y0 = a10 * gy0, m11y0 = a11 * gy0, m10y1 = a10 * gy1, m11y1 = a11 * gy1;
            int v0x = Float.floatToRawIntBits(m00x0 + m10y0 + a20);
            int v0y = Float.floatToRawIntBits(m01x0 + m11y0 + a21);
            int v1x = Float.floatToRawIntBits(m00x0 + m10y1 + a20);
            int v1y = Float.floatToRawIntBits(m01x0 + m11y1 + a21);
            int v2x = Float.floatToRawIntBits(m00x1 + m10y1 + a20);
            int v2y = Float.floatToRawIntBits(m01x1 + m11y1 + a21);
            int v3x = Float.floatToRawIntBits(m00x1 + m10y0 + a20);
            int v3y = Float.floatToRawIntBits(m01x1 + m11y0 + a21);

            LONG_LE_BUF.set(b, o,       pack(v0x, v0y));
            LONG_LE_BUF.set(b, o + 8,   mainZAbgr);
            LONG_LE_BUF.set(b, o + 16,  uv00);
            LONG_LE_BUF.set(b, o + 24,  lightLo | ((long) v1x << 32));
            LONG_LE_BUF.set(b, o + 32,  (v1y & 0xFFFFFFFFL) | mainZHi);
            LONG_LE_BUF.set(b, o + 40,  mainColLo | u0Hi);
            LONG_LE_BUF.set(b, o + 48,  v1Light);
            LONG_LE_BUF.set(b, o + 56,  pack(v2x, v2y));
            LONG_LE_BUF.set(b, o + 64,  mainZAbgr);
            LONG_LE_BUF.set(b, o + 72,  uv11);
            LONG_LE_BUF.set(b, o + 80,  lightLo | ((long) v3x << 32));
            LONG_LE_BUF.set(b, o + 88,  (v3y & 0xFFFFFFFFL) | mainZHi);
            LONG_LE_BUF.set(b, o + 96,  mainColLo | u1Hi);
            LONG_LE_BUF.set(b, o + 104, v0Light);
            o += QUAD_BYTES_28;
        }
        return o;
    }

    private int emitBatch28Fallback(
            ByteBuffer b, int o,
            float[] x0, float[] y0, float[] x1, float[] y1,
            float[] u0, float[] v0, float[] u1, float[] v1,
            int maxGlyphs) {
        boolean shadow = dropShadow;
        float sx = shadowOffX, sy = shadowOffY, sz = z + shadowOffZ;
        for (int i = 0; i < maxGlyphs; i++) {
            if (shadow) {
                writeQuad28Scalar(b, o, x0[i] + sx, y0[i] + sy, x1[i] + sx, y1[i] + sy,
                        0.0f, 0.0f, sz, u0[i], v0[i], u1[i], v1[i], abgrShadowColor, packedLight);
                o += QUAD_BYTES_28;
            }
            writeQuad28Scalar(b, o, x0[i], y0[i], x1[i], y1[i],
                    0.0f, 0.0f, z, u0[i], v0[i], u1[i], v1[i], abgrColor, packedLight);
            o += QUAD_BYTES_28;
        }
        return o;
    }

    public int emitBatch28PerGlyphColor(
            float[] x0, float[] y0, float[] x1, float[] y1,
            float[] u0, float[] v0, float[] u1, float[] v1,
            int[] abgrColors, int[] abgrShadowColors,
            int count) {
        boolean shadow = dropShadow;
        int perGlyphBytes = shadow ? (QUAD_BYTES_28 << 1) : QUAD_BYTES_28;
        int maxGlyphs = Math.min(count, (limit - cursor) / perGlyphBytes);
        if (maxGlyphs <= 0) return 0;

        ByteBuffer b = buf;
        int o = cursor;
        if (LITTLE_ENDIAN && axisAligned) {
            float a00 = m00, a11 = m11, a20 = m20, a21 = m21;
            float sx = shadowOffX, sy = shadowOffY;
            int mainZBits = Float.floatToRawIntBits(z);
            int shadZBits = Float.floatToRawIntBits(z + shadowOffZ);
            int lgt = packedLight;
            long lightLo = lgt & 0xFFFFFFFFL;
            long lightHi = (long) lgt << 32;
            long mainZLo = mainZBits & 0xFFFFFFFFL;
            long shadZLo = shadZBits & 0xFFFFFFFFL;
            long mainZHi = (long) mainZBits << 32;
            long shadZHi = (long) shadZBits << 32;

            for (int i = 0; i < maxGlyphs; i++) {
                float gx0 = x0[i], gy0 = y0[i], gx1 = x1[i], gy1 = y1[i];
                int iu0 = Float.floatToRawIntBits(u0[i]);
                int iv0 = Float.floatToRawIntBits(v0[i]);
                int iu1 = Float.floatToRawIntBits(u1[i]);
                int iv1 = Float.floatToRawIntBits(v1[i]);
                long uv00 = pack(iu0, iv0);
                long uv11 = pack(iu1, iv1);
                long v1Light = (iv1 & 0xFFFFFFFFL) | lightHi;
                long v0Light = (iv0 & 0xFFFFFFFFL) | lightHi;
                long u0Hi = (long) iu0 << 32;
                long u1Hi = (long) iu1 << 32;

                if (shadow) {
                    int sc = abgrShadowColors[i];
                    long sZAbgr = shadZLo | ((long) sc << 32);
                    long sColLo = sc & 0xFFFFFFFFL;
                    int stx0 = Float.floatToRawIntBits(a00 * (gx0 + sx) + a20);
                    int sty0 = Float.floatToRawIntBits(a11 * (gy0 + sy) + a21);
                    int stx1 = Float.floatToRawIntBits(a00 * (gx1 + sx) + a20);
                    int sty1 = Float.floatToRawIntBits(a11 * (gy1 + sy) + a21);

                    b.putLong(o,       pack(stx0, sty0));
                    b.putLong(o + 8,   sZAbgr);
                    b.putLong(o + 16,  uv00);
                    b.putLong(o + 24,  lightLo | ((long) stx0 << 32));
                    b.putLong(o + 32,  (sty1 & 0xFFFFFFFFL) | shadZHi);
                    b.putLong(o + 40,  sColLo | u0Hi);
                    b.putLong(o + 48,  v1Light);
                    b.putLong(o + 56,  pack(stx1, sty1));
                    b.putLong(o + 64,  sZAbgr);
                    b.putLong(o + 72,  uv11);
                    b.putLong(o + 80,  lightLo | ((long) stx1 << 32));
                    b.putLong(o + 88,  (sty0 & 0xFFFFFFFFL) | shadZHi);
                    b.putLong(o + 96,  sColLo | u1Hi);
                    b.putLong(o + 104, v0Light);
                    o += QUAD_BYTES_28;
                }
                int mc = abgrColors[i];
                long mZAbgr = mainZLo | ((long) mc << 32);
                long mColLo = mc & 0xFFFFFFFFL;
                int mtx0 = Float.floatToRawIntBits(a00 * gx0 + a20);
                int mty0 = Float.floatToRawIntBits(a11 * gy0 + a21);
                int mtx1 = Float.floatToRawIntBits(a00 * gx1 + a20);
                int mty1 = Float.floatToRawIntBits(a11 * gy1 + a21);

                b.putLong(o,       pack(mtx0, mty0));
                b.putLong(o + 8,   mZAbgr);
                b.putLong(o + 16,  uv00);
                b.putLong(o + 24,  lightLo | ((long) mtx0 << 32));
                b.putLong(o + 32,  (mty1 & 0xFFFFFFFFL) | mainZHi);
                b.putLong(o + 40,  mColLo | u0Hi);
                b.putLong(o + 48,  v1Light);
                b.putLong(o + 56,  pack(mtx1, mty1));
                b.putLong(o + 64,  mZAbgr);
                b.putLong(o + 72,  uv11);
                b.putLong(o + 80,  lightLo | ((long) mtx1 << 32));
                b.putLong(o + 88,  (mty0 & 0xFFFFFFFFL) | mainZHi);
                b.putLong(o + 96,  mColLo | u1Hi);
                b.putLong(o + 104, v0Light);
                o += QUAD_BYTES_28;
            }
        } else {
            float sx = shadowOffX, sy = shadowOffY, sz = z + shadowOffZ;
            int lgt = packedLight;
            for (int i = 0; i < maxGlyphs; i++) {
                if (shadow) {
                    writeQuad28Scalar(b, o, x0[i] + sx, y0[i] + sy, x1[i] + sx, y1[i] + sy,
                            0.0f, 0.0f, sz, u0[i], v0[i], u1[i], v1[i], abgrShadowColors[i], lgt);
                    o += QUAD_BYTES_28;
                }
                writeQuad28Scalar(b, o, x0[i], y0[i], x1[i], y1[i],
                        0.0f, 0.0f, z, u0[i], v0[i], u1[i], v1[i], abgrColors[i], lgt);
                o += QUAD_BYTES_28;
            }
        }
        cursor = o;
        quadsEmitted += shadow ? (maxGlyphs << 1) : maxGlyphs;
        return maxGlyphs;
    }

    public int emitBatch20(
            float[] x0, float[] y0, float[] x1, float[] y1,
            float[] u0, float[] v0, float[] u1, float[] v1,
            int count) {
        boolean shadow = dropShadow;
        int perGlyphBytes = shadow ? (QUAD_BYTES_20 << 1) : QUAD_BYTES_20;
        int maxGlyphs = Math.min(count, (limit - cursor) / perGlyphBytes);
        if (maxGlyphs <= 0) return 0;

        ByteBuffer b = buf;
        int o = cursor;
        if (LITTLE_ENDIAN && axisAligned) {
            float a00 = m00, a11 = m11, a20 = m20, a21 = m21;
            float sx = shadowOffX, sy = shadowOffY;
            long mainColLo = abgrColor & 0xFFFFFFFFL;
            long mainColHi = (long) abgrColor << 32;
            long shadColLo = abgrShadowColor & 0xFFFFFFFFL;
            long shadColHi = (long) abgrShadowColor << 32;

            for (int i = 0; i < maxGlyphs; i++) {
                float gx0 = x0[i], gy0 = y0[i], gx1 = x1[i], gy1 = y1[i];
                int iu0 = Float.floatToRawIntBits(u0[i]);
                int iv0 = Float.floatToRawIntBits(v0[i]);
                int iu1 = Float.floatToRawIntBits(u1[i]);
                int iv1 = Float.floatToRawIntBits(v1[i]);
                long uv00 = pack(iu0, iv0);
                long uv11 = pack(iu1, iv1);
                long u0Hi = (long) iu0 << 32;
                long u1Hi = (long) iu1 << 32;
                long v1Lo = iv1 & 0xFFFFFFFFL;
                long v0Lo = iv0 & 0xFFFFFFFFL;

                if (shadow) {
                    int stx0 = Float.floatToRawIntBits(a00 * (gx0 + sx) + a20);
                    int sty0 = Float.floatToRawIntBits(a11 * (gy0 + sy) + a21);
                    int stx1 = Float.floatToRawIntBits(a00 * (gx1 + sx) + a20);
                    int sty1 = Float.floatToRawIntBits(a11 * (gy1 + sy) + a21);

                    LONG_LE_BUF.set(b, o,      pack(stx0, sty0));
                    LONG_LE_BUF.set(b, o + 8,  uv00);
                    LONG_LE_BUF.set(b, o + 16, shadColLo | ((long) stx0 << 32));
                    LONG_LE_BUF.set(b, o + 24, (sty1 & 0xFFFFFFFFL) | u0Hi);
                    LONG_LE_BUF.set(b, o + 32, v1Lo | shadColHi);
                    LONG_LE_BUF.set(b, o + 40, pack(stx1, sty1));
                    LONG_LE_BUF.set(b, o + 48, uv11);
                    LONG_LE_BUF.set(b, o + 56, shadColLo | ((long) stx1 << 32));
                    LONG_LE_BUF.set(b, o + 64, (sty0 & 0xFFFFFFFFL) | u1Hi);
                    LONG_LE_BUF.set(b, o + 72, v0Lo | shadColHi);
                    o += QUAD_BYTES_20;
                }
                int mtx0 = Float.floatToRawIntBits(a00 * gx0 + a20);
                int mty0 = Float.floatToRawIntBits(a11 * gy0 + a21);
                int mtx1 = Float.floatToRawIntBits(a00 * gx1 + a20);
                int mty1 = Float.floatToRawIntBits(a11 * gy1 + a21);

                LONG_LE_BUF.set(b, o,      pack(mtx0, mty0));
                LONG_LE_BUF.set(b, o + 8,  uv00);
                LONG_LE_BUF.set(b, o + 16, mainColLo | ((long) mtx0 << 32));
                LONG_LE_BUF.set(b, o + 24, (mty1 & 0xFFFFFFFFL) | u0Hi);
                LONG_LE_BUF.set(b, o + 32, v1Lo | mainColHi);
                LONG_LE_BUF.set(b, o + 40, pack(mtx1, mty1));
                LONG_LE_BUF.set(b, o + 48, uv11);
                LONG_LE_BUF.set(b, o + 56, mainColLo | ((long) mtx1 << 32));
                LONG_LE_BUF.set(b, o + 64, (mty0 & 0xFFFFFFFFL) | u1Hi);
                LONG_LE_BUF.set(b, o + 72, v0Lo | mainColHi);
                o += QUAD_BYTES_20;
            }
        } else {
            float sx = shadowOffX, sy = shadowOffY;
            for (int i = 0; i < maxGlyphs; i++) {
                if (shadow) {
                    writeQuad20Scalar(b, o, x0[i] + sx, y0[i] + sy, x1[i] + sx, y1[i] + sy,
                            u0[i], v0[i], u1[i], v1[i], abgrShadowColor);
                    o += QUAD_BYTES_20;
                }
                writeQuad20Scalar(b, o, x0[i], y0[i], x1[i], y1[i], u0[i], v0[i], u1[i], v1[i], abgrColor);
                o += QUAD_BYTES_20;
            }
        }
        cursor = o;
        quadsEmitted += shadow ? (maxGlyphs << 1) : maxGlyphs;
        return maxGlyphs;
    }

    public int emitBatch24(
            float[] x0, float[] y0, float[] x1, float[] y1,
            float[] u0, float[] v0, float[] u1, float[] v1,
            int count) {
        boolean shadow = dropShadow;
        int perGlyphBytes = shadow ? (QUAD_BYTES_24 << 1) : QUAD_BYTES_24;
        int maxGlyphs = Math.min(count, (limit - cursor) / perGlyphBytes);
        if (maxGlyphs <= 0) return 0;

        ByteBuffer b = buf;
        int o = cursor;
        if (LITTLE_ENDIAN && axisAligned) {
            float a00 = m00, a11 = m11, a20 = m20, a21 = m21;
            float sx = shadowOffX, sy = shadowOffY;
            long mainZLo = Float.floatToRawIntBits(z) & 0xFFFFFFFFL;
            long shadZLo = Float.floatToRawIntBits(z + shadowOffZ) & 0xFFFFFFFFL;
            long mainColHi = (long) abgrColor << 32;
            long shadColHi = (long) abgrShadowColor << 32;

            for (int i = 0; i < maxGlyphs; i++) {
                float gx0 = x0[i], gy0 = y0[i], gx1 = x1[i], gy1 = y1[i];
                long u0Hi = (long) Float.floatToRawIntBits(u0[i]) << 32;
                long v0Lo = Float.floatToRawIntBits(v0[i]) & 0xFFFFFFFFL;
                long u1Hi = (long) Float.floatToRawIntBits(u1[i]) << 32;
                long v1Lo = Float.floatToRawIntBits(v1[i]) & 0xFFFFFFFFL;

                if (shadow) {
                    int stx0 = Float.floatToRawIntBits(a00 * (gx0 + sx) + a20);
                    int sty0 = Float.floatToRawIntBits(a11 * (gy0 + sy) + a21);
                    int stx1 = Float.floatToRawIntBits(a00 * (gx1 + sx) + a20);
                    int sty1 = Float.floatToRawIntBits(a11 * (gy1 + sy) + a21);
                    long szU0 = shadZLo | u0Hi;
                    long szU1 = shadZLo | u1Hi;
                    long v0Col = v0Lo | shadColHi;
                    long v1Col = v1Lo | shadColHi;

                    b.putLong(o,      pack(stx0, sty0));
                    b.putLong(o + 8,  szU0);
                    b.putLong(o + 16, v0Col);
                    b.putLong(o + 24, pack(stx0, sty1));
                    b.putLong(o + 32, szU0);
                    b.putLong(o + 40, v1Col);
                    b.putLong(o + 48, pack(stx1, sty1));
                    b.putLong(o + 56, szU1);
                    b.putLong(o + 64, v1Col);
                    b.putLong(o + 72, pack(stx1, sty0));
                    b.putLong(o + 80, szU1);
                    b.putLong(o + 88, v0Col);
                    o += QUAD_BYTES_24;
                }
                int mtx0 = Float.floatToRawIntBits(a00 * gx0 + a20);
                int mty0 = Float.floatToRawIntBits(a11 * gy0 + a21);
                int mtx1 = Float.floatToRawIntBits(a00 * gx1 + a20);
                int mty1 = Float.floatToRawIntBits(a11 * gy1 + a21);
                long mzU0 = mainZLo | u0Hi;
                long mzU1 = mainZLo | u1Hi;
                long v0Col = v0Lo | mainColHi;
                long v1Col = v1Lo | mainColHi;

                b.putLong(o,      pack(mtx0, mty0));
                b.putLong(o + 8,  mzU0);
                b.putLong(o + 16, v0Col);
                b.putLong(o + 24, pack(mtx0, mty1));
                b.putLong(o + 32, mzU0);
                b.putLong(o + 40, v1Col);
                b.putLong(o + 48, pack(mtx1, mty1));
                b.putLong(o + 56, mzU1);
                b.putLong(o + 64, v1Col);
                b.putLong(o + 72, pack(mtx1, mty0));
                b.putLong(o + 80, mzU1);
                b.putLong(o + 88, v0Col);
                o += QUAD_BYTES_24;
            }
        } else {
            float sx = shadowOffX, sy = shadowOffY, sz = z + shadowOffZ;
            for (int i = 0; i < maxGlyphs; i++) {
                if (shadow) {
                    writeQuad24Scalar(b, o, x0[i] + sx, y0[i] + sy, x1[i] + sx, y1[i] + sy, sz,
                            u0[i], v0[i], u1[i], v1[i], abgrShadowColor);
                    o += QUAD_BYTES_24;
                }
                writeQuad24Scalar(b, o, x0[i], y0[i], x1[i], y1[i], z, u0[i], v0[i], u1[i], v1[i], abgrColor);
                o += QUAD_BYTES_24;
            }
        }
        cursor = o;
        quadsEmitted += shadow ? (maxGlyphs << 1) : maxGlyphs;
        return maxGlyphs;
    }

    private void writeQuad28Scalar(
            ByteBuffer b, int o,
            float x0, float y0, float x1, float y1,
            float topSkew, float botSkew, float vz,
            float u0, float v0, float u1, float v1,
            int abgr, int light) {
        float lx0t = x0 + topSkew, lx1t = x1 + topSkew;
        float lx0b = x0 + botSkew, lx1b = x1 + botSkew;
        float m10y0 = m10 * y0, m11y0 = m11 * y0;
        float m10y1 = m10 * y1, m11y1 = m11 * y1;

        b.putFloat(o,       m00 * lx0t + m10y0 + m20);
        b.putFloat(o + 4,   m01 * lx0t + m11y0 + m21);
        b.putFloat(o + 8,   vz);
        b.putInt(o + 12,    abgr);
        b.putFloat(o + 16,  u0);
        b.putFloat(o + 20,  v0);
        b.putInt(o + 24,    light);

        b.putFloat(o + 28,  m00 * lx0b + m10y1 + m20);
        b.putFloat(o + 32,  m01 * lx0b + m11y1 + m21);
        b.putFloat(o + 36,  vz);
        b.putInt(o + 40,    abgr);
        b.putFloat(o + 44,  u0);
        b.putFloat(o + 48,  v1);
        b.putInt(o + 52,    light);

        b.putFloat(o + 56,  m00 * lx1b + m10y1 + m20);
        b.putFloat(o + 60,  m01 * lx1b + m11y1 + m21);
        b.putFloat(o + 64,  vz);
        b.putInt(o + 68,    abgr);
        b.putFloat(o + 72,  u1);
        b.putFloat(o + 76,  v1);
        b.putInt(o + 80,    light);

        b.putFloat(o + 84,  m00 * lx1t + m10y0 + m20);
        b.putFloat(o + 88,  m01 * lx1t + m11y0 + m21);
        b.putFloat(o + 92,  vz);
        b.putInt(o + 96,    abgr);
        b.putFloat(o + 100, u1);
        b.putFloat(o + 104, v0);
        b.putInt(o + 108,   light);
    }

    private void writeQuad20Scalar(
            ByteBuffer b, int o,
            float x0, float y0, float x1, float y1,
            float u0, float v0, float u1, float v1, int abgr) {
        float m00x0 = m00 * x0, m01x0 = m01 * x0;
        float m00x1 = m00 * x1, m01x1 = m01 * x1;
        float m10y0 = m10 * y0, m11y0 = m11 * y0;
        float m10y1 = m10 * y1, m11y1 = m11 * y1;

        b.putFloat(o,      m00x0 + m10y0 + m20);
        b.putFloat(o + 4,  m01x0 + m11y0 + m21);
        b.putFloat(o + 8,  u0);
        b.putFloat(o + 12, v0);
        b.putInt(o + 16,   abgr);

        b.putFloat(o + 20, m00x0 + m10y1 + m20);
        b.putFloat(o + 24, m01x0 + m11y1 + m21);
        b.putFloat(o + 28, u0);
        b.putFloat(o + 32, v1);
        b.putInt(o + 36,   abgr);

        b.putFloat(o + 40, m00x1 + m10y1 + m20);
        b.putFloat(o + 44, m01x1 + m11y1 + m21);
        b.putFloat(o + 48, u1);
        b.putFloat(o + 52, v1);
        b.putInt(o + 56,   abgr);

        b.putFloat(o + 60, m00x1 + m10y0 + m20);
        b.putFloat(o + 64, m01x1 + m11y0 + m21);
        b.putFloat(o + 68, u1);
        b.putFloat(o + 72, v0);
        b.putInt(o + 76,   abgr);
    }

    private void writeQuad24Scalar(
            ByteBuffer b, int o,
            float x0, float y0, float x1, float y1, float vz,
            float u0, float v0, float u1, float v1, int abgr) {
        float m00x0 = m00 * x0, m01x0 = m01 * x0;
        float m00x1 = m00 * x1, m01x1 = m01 * x1;
        float m10y0 = m10 * y0, m11y0 = m11 * y0;
        float m10y1 = m10 * y1, m11y1 = m11 * y1;

        b.putFloat(o,      m00x0 + m10y0 + m20);
        b.putFloat(o + 4,  m01x0 + m11y0 + m21);
        b.putFloat(o + 8,  vz);
        b.putFloat(o + 12, u0);
        b.putFloat(o + 16, v0);
        b.putInt(o + 20,   abgr);

        b.putFloat(o + 24, m00x0 + m10y1 + m20);
        b.putFloat(o + 28, m01x0 + m11y1 + m21);
        b.putFloat(o + 32, vz);
        b.putFloat(o + 36, u0);
        b.putFloat(o + 40, v1);
        b.putInt(o + 44,   abgr);

        b.putFloat(o + 48, m00x1 + m10y1 + m20);
        b.putFloat(o + 52, m01x1 + m11y1 + m21);
        b.putFloat(o + 56, vz);
        b.putFloat(o + 60, u1);
        b.putFloat(o + 64, v1);
        b.putInt(o + 68,   abgr);

        b.putFloat(o + 72, m00x1 + m10y0 + m20);
        b.putFloat(o + 76, m01x1 + m11y0 + m21);
        b.putFloat(o + 80, vz);
        b.putFloat(o + 84, u1);
        b.putFloat(o + 88, v0);
        b.putInt(o + 92,   abgr);
    }
}
