package dev.isomorph.core.l5;

import java.nio.ByteBuffer;

public final class QuadCodecFallback {
    public static final int VERTEX_BYTES = 32;
    public static final int QUAD_BYTES = VERTEX_BYTES * 4;

    private QuadCodecFallback() {}

    public static void compactQuad(ByteBuffer stream, int src, int dst) {
        if (src != dst) {
            for (int i = 0; i < QUAD_BYTES; i += Long.BYTES) {
                stream.putLong(dst + i, stream.getLong(src + i));
            }
        }
    }

    public static void putVertex(
            ByteBuffer dst, int dstOffset,
            float x, float y, float z,
            int abgrColor, float u, float v,
            int packedLight, int packedNormalAndFlags) {
        dst.putFloat(dstOffset, x);
        dst.putFloat(dstOffset + 4, y);
        dst.putFloat(dstOffset + 8, z);
        dst.putInt(dstOffset + 12, abgrColor);
        dst.putFloat(dstOffset + 16, u);
        dst.putFloat(dstOffset + 20, v);
        dst.putInt(dstOffset + 24, packedLight);
        dst.putInt(dstOffset + 28, packedNormalAndFlags);
    }

    public static void encodeQuad(
            ByteBuffer dst, int dstOffset,
            float[] x, float[] y, float[] z,
            int[] abgr, float[] u, float[] v,
            int[] light, int[] normalAndFlags) {
        int off = dstOffset;
        for (int c = 0; c < 4; c++, off += VERTEX_BYTES) {
            putVertex(dst, off, x[c], y[c], z[c], abgr[c], u[c], v[c], light[c], normalAndFlags[c]);
        }
    }

    public static float vertexX(ByteBuffer src, int quadOffset, int corner) {
        return src.getFloat(quadOffset + corner * VERTEX_BYTES);
    }

    public static float vertexY(ByteBuffer src, int quadOffset, int corner) {
        return src.getFloat(quadOffset + corner * VERTEX_BYTES + 4);
    }

    public static float vertexZ(ByteBuffer src, int quadOffset, int corner) {
        return src.getFloat(quadOffset + corner * VERTEX_BYTES + 8);
    }

    public static int vertexAbgr(ByteBuffer src, int quadOffset, int corner) {
        return src.getInt(quadOffset + corner * VERTEX_BYTES + 12);
    }

    public static float vertexU(ByteBuffer src, int quadOffset, int corner) {
        return src.getFloat(quadOffset + corner * VERTEX_BYTES + 16);
    }

    public static float vertexV(ByteBuffer src, int quadOffset, int corner) {
        return src.getFloat(quadOffset + corner * VERTEX_BYTES + 20);
    }

    public static int vertexLight(ByteBuffer src, int quadOffset, int corner) {
        return src.getInt(quadOffset + corner * VERTEX_BYTES + 24);
    }

    public static int vertexNormalAndFlags(ByteBuffer src, int quadOffset, int corner) {
        return src.getInt(quadOffset + corner * VERTEX_BYTES + 28);
    }
}
