package dev.isomorph.core.l2;

import dev.isomorph.core.l0.SimdCaps;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

public final class DirectVertexWriter {
    public static final int STRIDE_POSITION_COLOR = 16;
    public static final int STRIDE_POSITION_TEX_COLOR = 24;
    public static final int STRIDE_PARTICLE = 28;
    public static final int STRIDE_BLOCK = 32;
    public static final int STRIDE_NEW_ENTITY = 36;

    private ByteBuffer buf;
    private int startOffset;
    private int cursor;
    private int limit;

    public DirectVertexWriter() {}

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
    }

    public int bytesWritten() {
        return cursor - startOffset;
    }

    public int cursor() {
        return cursor;
    }

    public int remaining() {
        return limit - cursor;
    }

    public void reset() {
        this.cursor = this.startOffset;
    }

    public static int argbToAbgr(int argb) {
        return (argb & 0xFF00FF00) | ((argb & 0xFF) << 16) | ((argb >>> 16) & 0xFF);
    }

    public static int packNormal(float nx, float ny, float nz) {
        int bx = ((int) (SimdCaps.clamp(nx, -1.0f, 1.0f) * 127.0f)) & 0xFF;
        int by = ((int) (SimdCaps.clamp(ny, -1.0f, 1.0f) * 127.0f)) & 0xFF;
        int bz = ((int) (SimdCaps.clamp(nz, -1.0f, 1.0f) * 127.0f)) & 0xFF;
        return bx | (by << 8) | (bz << 16);
    }

    public boolean putPositionColor(float x, float y, float z, int abgr) {
        int o = cursor;
        if (o + STRIDE_POSITION_COLOR > limit) return false;
        ByteBuffer b = buf;
        b.putFloat(o, x);
        b.putFloat(o + 4, y);
        b.putFloat(o + 8, z);
        b.putInt(o + 12, abgr);
        cursor = o + STRIDE_POSITION_COLOR;
        return true;
    }

    public boolean putPositionTexColor(float x, float y, float z, float u, float v, int abgr) {
        int o = cursor;
        if (o + STRIDE_POSITION_TEX_COLOR > limit) return false;
        ByteBuffer b = buf;
        b.putFloat(o, x);
        b.putFloat(o + 4, y);
        b.putFloat(o + 8, z);
        b.putFloat(o + 12, u);
        b.putFloat(o + 16, v);
        b.putInt(o + 20, abgr);
        cursor = o + STRIDE_POSITION_TEX_COLOR;
        return true;
    }

    public boolean putBlock(float x, float y, float z, int abgr, float u, float v, int light, int packedNormal) {
        int o = cursor;
        if (o + STRIDE_BLOCK > limit) return false;
        ByteBuffer b = buf;
        b.putFloat(o, x);
        b.putFloat(o + 4, y);
        b.putFloat(o + 8, z);
        b.putInt(o + 12, abgr);
        b.putFloat(o + 16, u);
        b.putFloat(o + 20, v);
        b.putInt(o + 24, light);
        b.putInt(o + 28, packedNormal);
        cursor = o + STRIDE_BLOCK;
        return true;
    }

    public boolean putNewEntity(
            float x, float y, float z, int abgr, float u, float v,
            int overlay, int light, int packedNormal) {
        int o = cursor;
        if (o + STRIDE_NEW_ENTITY > limit) return false;
        ByteBuffer b = buf;
        b.putFloat(o, x);
        b.putFloat(o + 4, y);
        b.putFloat(o + 8, z);
        b.putInt(o + 12, abgr);
        b.putFloat(o + 16, u);
        b.putFloat(o + 20, v);
        b.putInt(o + 24, overlay);
        b.putInt(o + 28, light);
        b.putInt(o + 32, packedNormal);
        cursor = o + STRIDE_NEW_ENTITY;
        return true;
    }

    public boolean putGuiQuadTexColor(
            float m00, float m01, float m10, float m11, float m20, float m21,
            float x0, float y0, float x1, float y1, float z,
            float u0, float v0, float u1, float v1, int abgr) {
        int o = cursor;
        if (o + STRIDE_POSITION_TEX_COLOR * 4 > limit) return false;

        float m00x0 = m00 * x0, m01x0 = m01 * x0;
        float m00x1 = m00 * x1, m01x1 = m01 * x1;
        float m10y0 = m10 * y0, m11y0 = m11 * y0;
        float m10y1 = m10 * y1, m11y1 = m11 * y1;

        ByteBuffer b = buf;

        b.putFloat(o,      m00x0 + m10y0 + m20);
        b.putFloat(o + 4,  m01x0 + m11y0 + m21);
        b.putFloat(o + 8,  z);
        b.putFloat(o + 12, u0);
        b.putFloat(o + 16, v0);
        b.putInt(o + 20,   abgr);

        b.putFloat(o + 24, m00x0 + m10y1 + m20);
        b.putFloat(o + 28, m01x0 + m11y1 + m21);
        b.putFloat(o + 32, z);
        b.putFloat(o + 36, u0);
        b.putFloat(o + 40, v1);
        b.putInt(o + 44,   abgr);

        b.putFloat(o + 48, m00x1 + m10y1 + m20);
        b.putFloat(o + 52, m01x1 + m11y1 + m21);
        b.putFloat(o + 56, z);
        b.putFloat(o + 60, u1);
        b.putFloat(o + 64, v1);
        b.putInt(o + 68,   abgr);

        b.putFloat(o + 72, m00x1 + m10y0 + m20);
        b.putFloat(o + 76, m01x1 + m11y0 + m21);
        b.putFloat(o + 80, z);
        b.putFloat(o + 84, u1);
        b.putFloat(o + 88, v0);
        b.putInt(o + 92,   abgr);

        cursor = o + STRIDE_POSITION_TEX_COLOR * 4;
        return true;
    }

    public boolean putGuiQuadColor(
            float m00, float m01, float m10, float m11, float m20, float m21,
            float x0, float y0, float x1, float y1, float z,
            int abgrTop, int abgrBottom) {
        int o = cursor;
        if (o + STRIDE_POSITION_COLOR * 4 > limit) return false;
        float m00x0 = m00 * x0, m01x0 = m01 * x0;
        float m00x1 = m00 * x1, m01x1 = m01 * x1;
        float m10y0 = m10 * y0, m11y0 = m11 * y0;
        float m10y1 = m10 * y1, m11y1 = m11 * y1;

        ByteBuffer b = buf;
        b.putFloat(o,      m00x0 + m10y0 + m20);
        b.putFloat(o + 4,  m01x0 + m11y0 + m21);
        b.putFloat(o + 8,  z);
        b.putInt(o + 12,   abgrTop);

        b.putFloat(o + 16, m00x0 + m10y1 + m20);
        b.putFloat(o + 20, m01x0 + m11y1 + m21);
        b.putFloat(o + 24, z);
        b.putInt(o + 28,   abgrBottom);

        b.putFloat(o + 32, m00x1 + m10y1 + m20);
        b.putFloat(o + 36, m01x1 + m11y1 + m21);
        b.putFloat(o + 40, z);
        b.putInt(o + 44,   abgrBottom);

        b.putFloat(o + 48, m00x1 + m10y0 + m20);
        b.putFloat(o + 52, m01x1 + m11y0 + m21);
        b.putFloat(o + 56, z);
        b.putInt(o + 60,   abgrTop);

        cursor = o + STRIDE_POSITION_COLOR * 4;
        return true;
    }
}
