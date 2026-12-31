package dev.isomorph.mc;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.nio.ByteOrder;
import java.util.Arrays;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.rendertype.RenderType;
import org.lwjgl.system.MemoryUtil;

public final class IsomorphLocalTextCache {
    private static final boolean LITTLE_ENDIAN = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN;
    private static final int TABLE_SIZE = 2048;
    private static final int TABLE_MASK = TABLE_SIZE - 1;
    private static final int MAX_QUADS_PER_TEXT = 256;
    private static final int FLOATS_PER_QUAD = 11;

    private static final Template[] TABLE = new Template[TABLE_SIZE];

    public static boolean capturing;
    private static boolean captureAborted;
    private static RenderType captureRt;
    private static int captureQuadCount;
    private static boolean captureAllZeroZ;
    private static final float[] SCRATCH_GEOM = new float[MAX_QUADS_PER_TEXT * FLOATS_PER_QUAD];
    private static final int[] SCRATCH_ABGR = new int[MAX_QUADS_PER_TEXT];

    private static long hits;
    private static long misses;

    private IsomorphLocalTextCache() {}

    public static void invalidate() {
        Arrays.fill(TABLE, null);
        capturing = false;
        captureAborted = false;
        captureRt = null;
        captureQuadCount = 0;
    }

    public static long hits() { return hits; }
    public static long misses() { return misses; }

    public static void resetStats() {
        hits = 0;
        misses = 0;
    }

    public static int captureQuads() {
        return captureQuadCount;
    }

    public static void abortCapture() {
        captureAborted = true;
    }

    public static void recordRenderType(RenderType rt) {
        if (captureAborted) {
            return;
        }
        if (captureRt == null) {
            captureRt = rt;
        } else if (captureRt != rt) {
            captureAborted = true;
        }
    }

    public static void recordQuad(
            float vx0, float vx1, float vx2, float vx3,
            float vy0, float vy1, float z,
            float u0, float v0, float u1, float v1, int abgr) {
        if (captureAborted) {
            return;
        }
        int q = captureQuadCount;
        if (q >= MAX_QUADS_PER_TEXT) {
            captureAborted = true;
            return;
        }
        int off = q * FLOATS_PER_QUAD;
        SCRATCH_GEOM[off] = vx0;
        SCRATCH_GEOM[off + 1] = vx1;
        SCRATCH_GEOM[off + 2] = vx2;
        SCRATCH_GEOM[off + 3] = vx3;
        SCRATCH_GEOM[off + 4] = vy0;
        SCRATCH_GEOM[off + 5] = vy1;
        SCRATCH_GEOM[off + 6] = z;
        SCRATCH_GEOM[off + 7] = u0;
        SCRATCH_GEOM[off + 8] = v0;
        SCRATCH_GEOM[off + 9] = u1;
        SCRATCH_GEOM[off + 10] = v1;
        SCRATCH_ABGR[q] = abgr;
        if (Float.floatToRawIntBits(z) != 0) {
            captureAllZeroZ = false;
        }
        captureQuadCount = q + 1;
    }

    public static boolean tryReplayArena(
            IsomorphSubmitArena arena,
            int idx,
            IsomorphSubmitArena.ReusableGlyphVisitor visitor,
            long token,
            int outlineColor,
            Font.DisplayMode mode,
            int lightCoords) {
        if (!LITTLE_ENDIAN || token == 0L) {
            return false;
        }
        int modeOrd = mode.ordinal();
        int fontEpoch = IsomorphClient.fontReloadEpoch;
        int slot = slotOf(token, outlineColor, modeOrd);
        Template t = TABLE[slot];
        if (t == null || t.token != token || t.outlineColor != outlineColor
                || t.modeOrd != modeOrd || t.fontEpoch != fontEpoch) {
            misses++;
            return false;
        }
        int nq = t.quadCount;
        if (nq == 0) {
            hits++;
            return true;
        }
        VertexConsumer vc = visitor.getVertexBuilderCached(t.rt);
        if (!(vc instanceof IsomorphBulkBuffer bulk)) {
            misses++;
            return false;
        }
        long ptr = bulk.isomorph$reserveBulk(nq << 2, DefaultVertexFormat.POSITION_TEX_LIGHTMAP_COLOR);
        if (ptr == 0L) {
            misses++;
            return false;
        }

        int pOff = idx << 4;
        float[] tp = arena.tPose16;
        float m00 = tp[pOff],      m01 = tp[pOff + 1],  m02 = tp[pOff + 2];
        float m10 = tp[pOff + 4],  m11 = tp[pOff + 5],  m12 = tp[pOff + 6];
        float m20 = tp[pOff + 8],  m21 = tp[pOff + 9],  m22 = tp[pOff + 10];
        float m30 = tp[pOff + 12], m31 = tp[pOff + 13], m32 = tp[pOff + 14];

        float[] g = t.geom;
        int[] abgrs = t.abgrs;
        long p = ptr;

        if (t.allZeroZ) {
            float z0 = org.joml.Math.fma(m20, 0.0f, m30);
            float z1 = org.joml.Math.fma(m21, 0.0f, m31);
            float z2 = org.joml.Math.fma(m22, 0.0f, m32);
            for (int q = 0, off = 0; q < nq; q++, off += FLOATS_PER_QUAD) {
                float vx0 = g[off], vx1 = g[off + 1], vx2 = g[off + 2], vx3 = g[off + 3];
                float vy0 = g[off + 4], vy1 = g[off + 5];
                float u0 = g[off + 7], v0 = g[off + 8], u1 = g[off + 9], v1 = g[off + 10];
                int abgr = abgrs[q];

                float t0x = org.joml.Math.fma(m10, vy0, z0);
                float t0y = org.joml.Math.fma(m11, vy0, z1);
                float t0z = org.joml.Math.fma(m12, vy0, z2);
                float t1x = org.joml.Math.fma(m10, vy1, z0);
                float t1y = org.joml.Math.fma(m11, vy1, z1);
                float t1z = org.joml.Math.fma(m12, vy1, z2);

                putV(p,        org.joml.Math.fma(m00, vx0, t0x), org.joml.Math.fma(m01, vx0, t0y), org.joml.Math.fma(m02, vx0, t0z), u0, v0, lightCoords, abgr);
                putV(p + 28L,  org.joml.Math.fma(m00, vx1, t1x), org.joml.Math.fma(m01, vx1, t1y), org.joml.Math.fma(m02, vx1, t1z), u0, v1, lightCoords, abgr);
                putV(p + 56L,  org.joml.Math.fma(m00, vx2, t1x), org.joml.Math.fma(m01, vx2, t1y), org.joml.Math.fma(m02, vx2, t1z), u1, v1, lightCoords, abgr);
                putV(p + 84L,  org.joml.Math.fma(m00, vx3, t0x), org.joml.Math.fma(m01, vx3, t0y), org.joml.Math.fma(m02, vx3, t0z), u1, v0, lightCoords, abgr);
                p += 112L;
            }
        } else {
            for (int q = 0, off = 0; q < nq; q++, off += FLOATS_PER_QUAD) {
                float vx0 = g[off], vx1 = g[off + 1], vx2 = g[off + 2], vx3 = g[off + 3];
                float vy0 = g[off + 4], vy1 = g[off + 5], z = g[off + 6];
                float u0 = g[off + 7], v0 = g[off + 8], u1 = g[off + 9], v1 = g[off + 10];
                int abgr = abgrs[q];

                float z0 = org.joml.Math.fma(m20, z, m30);
                float z1 = org.joml.Math.fma(m21, z, m31);
                float z2 = org.joml.Math.fma(m22, z, m32);
                float t0x = org.joml.Math.fma(m10, vy0, z0);
                float t0y = org.joml.Math.fma(m11, vy0, z1);
                float t0z = org.joml.Math.fma(m12, vy0, z2);
                float t1x = org.joml.Math.fma(m10, vy1, z0);
                float t1y = org.joml.Math.fma(m11, vy1, z1);
                float t1z = org.joml.Math.fma(m12, vy1, z2);

                putV(p,        org.joml.Math.fma(m00, vx0, t0x), org.joml.Math.fma(m01, vx0, t0y), org.joml.Math.fma(m02, vx0, t0z), u0, v0, lightCoords, abgr);
                putV(p + 28L,  org.joml.Math.fma(m00, vx1, t1x), org.joml.Math.fma(m01, vx1, t1y), org.joml.Math.fma(m02, vx1, t1z), u0, v1, lightCoords, abgr);
                putV(p + 56L,  org.joml.Math.fma(m00, vx2, t1x), org.joml.Math.fma(m01, vx2, t1y), org.joml.Math.fma(m02, vx2, t1z), u1, v1, lightCoords, abgr);
                putV(p + 84L,  org.joml.Math.fma(m00, vx3, t0x), org.joml.Math.fma(m01, vx3, t0y), org.joml.Math.fma(m02, vx3, t0z), u1, v0, lightCoords, abgr);
                p += 112L;
            }
        }
        hits++;
        return true;
    }

    public static void captureAndStore(
            Font.PreparedText prepared,
            IsomorphSubmitArena.ReusableGlyphVisitor visitor,
            long token,
            int outlineColor,
            Font.DisplayMode mode) {
        if (!LITTLE_ENDIAN || token == 0L || capturing) {
            prepared.visit(visitor);
            return;
        }
        capturing = true;
        captureAborted = false;
        captureRt = null;
        captureQuadCount = 0;
        captureAllZeroZ = true;
        try {
            prepared.visit(visitor);
        } finally {
            capturing = false;
        }
        if (captureAborted || captureQuadCount <= 0 || captureRt == null) {
            captureRt = null;
            return;
        }
        int nq = captureQuadCount;
        float[] geomCopy = nq > 0 ? Arrays.copyOf(SCRATCH_GEOM, nq * FLOATS_PER_QUAD) : new float[0];
        int[] abgrCopy = nq > 0 ? Arrays.copyOf(SCRATCH_ABGR, nq) : new int[0];
        int modeOrd = mode.ordinal();
        int slot = slotOf(token, outlineColor, modeOrd);
        TABLE[slot] = new Template(
                token, outlineColor, modeOrd, IsomorphClient.fontReloadEpoch,
                captureRt, nq, captureAllZeroZ, geomCopy, abgrCopy);
        captureRt = null;
    }

    private static int slotOf(long token, int outlineColor, int modeOrd) {
        long h = token * 0x9E3779B97F4A7C15L;
        h ^= ((long) outlineColor << 32) | (modeOrd & 0xFFFFFFFFL);
        h ^= (h >>> 33);
        h *= 0xFF51AFD7ED558CCDL;
        return (int) (h ^ (h >>> 33)) & TABLE_MASK;
    }

    private static void putV(
            long p, float x, float y, float z, float u, float v, int light, int abgr) {
        MemoryUtil.memPutFloat(p,       x);
        MemoryUtil.memPutFloat(p + 4L,  y);
        MemoryUtil.memPutFloat(p + 8L,  z);
        MemoryUtil.memPutFloat(p + 12L, u);
        MemoryUtil.memPutFloat(p + 16L, v);
        MemoryUtil.memPutInt(p + 20L,   light);
        MemoryUtil.memPutInt(p + 24L,   abgr);
    }

    private static final class Template {
        final long token;
        final int outlineColor;
        final int modeOrd;
        final int fontEpoch;
        final RenderType rt;
        final int quadCount;
        final boolean allZeroZ;
        final float[] geom;
        final int[] abgrs;

        Template(
                long token, int outlineColor, int modeOrd, int fontEpoch,
                RenderType rt, int quadCount, boolean allZeroZ, float[] geom, int[] abgrs) {
            this.token = token;
            this.outlineColor = outlineColor;
            this.modeOrd = modeOrd;
            this.fontEpoch = fontEpoch;
            this.rt = rt;
            this.quadCount = quadCount;
            this.allZeroZ = allZeroZ;
            this.geom = geom;
            this.abgrs = abgrs;
        }
    }
}
