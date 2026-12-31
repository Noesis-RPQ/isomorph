package dev.isomorph.core.l1;

import java.util.Arrays;

public final class GuiFrameCache {
    public enum Status {
        HIT,
        MISS,
        UNCACHEABLE
    }

    private static final int TAG_BLIT = 0x1101;
    private static final int TAG_RECT = 0x1102;
    private static final int TAG_GLYPH = 0x1103;
    private static final int TAG_CUSTOM = 0x1104;
    private static final int TAG_TEXT_HEADER = 0x1105;
    private static final int TAG_GLYPH_QUAD = 0x1106;
    private static final int TAG_GLYPH_QUAD_EXT = 0x1107;

    private static final long DIGEST_SEED_LO = 0x9E3779B97F4A7C15L;
    private static final long DIGEST_SEED_HI = 0xBF58476D1CE4E5B9L;
    private static final long MIX_MUL_LO = 0x94D049BB133111EBL;
    private static final long MIX_MUL_HI = 0xC4CEB9FE1A85EC53L;

    private static final int MAX_STRATUM_WORDS = 1 << 18;

    private final Stratum[] strata;
    private int activeStratum = -1;
    private Stratum activeStratumObj;
    private long totalHits;
    private long totalMisses;
    private long totalUncacheable;

    public GuiFrameCache(int maxStrata, int initialWordsPerStratum) {
        if (maxStrata <= 0) {
            throw new IllegalArgumentException("maxStrata must be > 0");
        }
        this.strata = new Stratum[maxStrata];
        int cap = Math.max(64, initialWordsPerStratum);
        for (int i = 0; i < maxStrata; i++) {
            this.strata[i] = new Stratum(cap);
        }
    }

    public int maxStrata() {
        return strata.length;
    }

    public void invalidateAll() {
        for (Stratum s : strata) {
            s.invalidate();
        }
    }

    public void invalidateStratum(int stratumId) {
        if (stratumId >= 0 && stratumId < strata.length) {
            strata[stratumId].invalidate();
        }
    }

    public boolean beginStratum(int stratumId) {
        if (stratumId < 0 || stratumId >= strata.length) {
            activeStratum = -1;
            activeStratumObj = null;
            return false;
        }
        activeStratum = stratumId;
        Stratum s = strata[stratumId];
        activeStratumObj = s;
        s.resetCurrent();
        return true;
    }

    public void markUncacheable() {
        Stratum s = activeStratumObj;
        if (s != null) {
            s.uncacheable = true;
        }
    }

    public void recordBlit(
            int pipelineId, int textureId, int scissorPack,
            float m00, float m01, float m10, float m11, float m20, float m21,
            int x0, int y0, int x1, int y1,
            float u0, float u1, float v0, float v1, int argb) {
        Stratum s = activeStratumObj;
        if (s == null || s.uncacheable) return;
        int pos = s.reserve(19);
        if (pos < 0) return;
        int[] w = s.curWords;
        w[pos]      = TAG_BLIT;
        w[pos + 1]  = pipelineId;
        w[pos + 2]  = textureId;
        w[pos + 3]  = scissorPack;
        w[pos + 4]  = Float.floatToRawIntBits(m00);
        w[pos + 5]  = Float.floatToRawIntBits(m01);
        w[pos + 6]  = Float.floatToRawIntBits(m10);
        w[pos + 7]  = Float.floatToRawIntBits(m11);
        w[pos + 8]  = Float.floatToRawIntBits(m20);
        w[pos + 9]  = Float.floatToRawIntBits(m21);
        w[pos + 10] = x0;
        w[pos + 11] = y0;
        w[pos + 12] = x1;
        w[pos + 13] = y1;
        w[pos + 14] = Float.floatToRawIntBits(u0);
        w[pos + 15] = Float.floatToRawIntBits(u1);
        w[pos + 16] = Float.floatToRawIntBits(v0);
        w[pos + 17] = Float.floatToRawIntBits(v1);
        w[pos + 18] = argb;
        s.mixWordsParallel(pos, 19);
    }

    public void recordRect(
            int pipelineId, int scissorPack,
            float m00, float m01, float m10, float m11, float m20, float m21,
            int x0, int y0, int x1, int y1, int col1, int col2) {
        Stratum s = activeStratumObj;
        if (s == null || s.uncacheable) return;
        int pos = s.reserve(15);
        if (pos < 0) return;
        int[] w = s.curWords;
        w[pos]      = TAG_RECT;
        w[pos + 1]  = pipelineId;
        w[pos + 2]  = scissorPack;
        w[pos + 3]  = Float.floatToRawIntBits(m00);
        w[pos + 4]  = Float.floatToRawIntBits(m01);
        w[pos + 5]  = Float.floatToRawIntBits(m10);
        w[pos + 6]  = Float.floatToRawIntBits(m11);
        w[pos + 7]  = Float.floatToRawIntBits(m20);
        w[pos + 8]  = Float.floatToRawIntBits(m21);
        w[pos + 9]  = x0;
        w[pos + 10] = y0;
        w[pos + 11] = x1;
        w[pos + 12] = y1;
        w[pos + 13] = col1;
        w[pos + 14] = col2;
        s.mixWordsParallel(pos, 15);
    }

    public void recordGlyph(
            int pipelineId, int textureId, int scissorPack, int glyphId,
            float m00, float m01, float m10, float m11, float m20, float m21,
            float x, float y, int color, int shadowColor, int light) {
        Stratum s = activeStratumObj;
        if (s == null || s.uncacheable) return;
        int pos = s.reserve(16);
        if (pos < 0) return;
        int[] w = s.curWords;
        w[pos]      = TAG_GLYPH;
        w[pos + 1]  = pipelineId;
        w[pos + 2]  = textureId;
        w[pos + 3]  = scissorPack;
        w[pos + 4]  = glyphId;
        w[pos + 5]  = Float.floatToRawIntBits(m00);
        w[pos + 6]  = Float.floatToRawIntBits(m01);
        w[pos + 7]  = Float.floatToRawIntBits(m10);
        w[pos + 8]  = Float.floatToRawIntBits(m11);
        w[pos + 9]  = Float.floatToRawIntBits(m20);
        w[pos + 10] = Float.floatToRawIntBits(m21);
        w[pos + 11] = Float.floatToRawIntBits(x);
        w[pos + 12] = Float.floatToRawIntBits(y);
        w[pos + 13] = color;
        w[pos + 14] = shadowColor;
        w[pos + 15] = light;
        s.mixWordsParallel(pos, 16);
    }

    public void recordTextHeader(
            int fontId, int pipelineId, int scissorPack,
            float m00, float m01, float m10, float m11, float m20, float m21,
            float x, float y, int color, int backgroundColor, int flags, int glyphCount) {
        Stratum s = activeStratumObj;
        if (s == null || s.uncacheable) return;
        int pos = s.reserve(16);
        if (pos < 0) return;
        int b00 = Float.floatToRawIntBits(m00), b01 = Float.floatToRawIntBits(m01);
        int b10 = Float.floatToRawIntBits(m10), b11 = Float.floatToRawIntBits(m11);
        int b20 = Float.floatToRawIntBits(m20), b21 = Float.floatToRawIntBits(m21);
        int bx  = Float.floatToRawIntBits(x),   by  = Float.floatToRawIntBits(y);
        int[] w = s.curWords;
        w[pos]      = TAG_TEXT_HEADER;
        w[pos + 1]  = fontId;
        w[pos + 2]  = pipelineId;
        w[pos + 3]  = scissorPack;
        w[pos + 4]  = b00;
        w[pos + 5]  = b01;
        w[pos + 6]  = b10;
        w[pos + 7]  = b11;
        w[pos + 8]  = b20;
        w[pos + 9]  = b21;
        w[pos + 10] = bx;
        w[pos + 11] = by;
        w[pos + 12] = color;
        w[pos + 13] = backgroundColor;
        w[pos + 14] = flags;
        w[pos + 15] = glyphCount;

        long lo = s.curDigestLo;
        long hi = s.curDigestHi;
        lo = Long.rotateLeft(lo ^ pack2(TAG_TEXT_HEADER, fontId), 27) * MIX_MUL_LO;
        hi = Long.rotateLeft(hi ^ pack2(pipelineId, scissorPack), 31) * MIX_MUL_HI;
        lo = Long.rotateLeft(lo ^ pack2(b00, b01), 27) * MIX_MUL_LO;
        hi = Long.rotateLeft(hi ^ pack2(b10, b11), 31) * MIX_MUL_HI;
        lo = Long.rotateLeft(lo ^ pack2(b20, b21), 27) * MIX_MUL_LO;
        hi = Long.rotateLeft(hi ^ pack2(bx, by), 31) * MIX_MUL_HI;
        lo = Long.rotateLeft(lo ^ pack2(color, backgroundColor), 27) * MIX_MUL_LO;
        hi = Long.rotateLeft(hi ^ pack2(flags, glyphCount), 31) * MIX_MUL_HI;
        s.curDigestLo = lo ^ Long.rotateLeft(hi, 17);
        s.curDigestHi = hi ^ Long.rotateLeft(lo, 23);
    }

    public void recordTextHeader(
            int fontId, int pipelineId, int scissorPack,
            float m00, float m01, float m10, float m11, float m20, float m21,
            float x, float y, int color, int backgroundColor, boolean dropShadow, int glyphCount) {
        recordTextHeader(
                fontId, pipelineId, scissorPack,
                m00, m01, m10, m11, m20, m21,
                x, y, color, backgroundColor, dropShadow ? 1 : 0, glyphCount);
    }

    public void recordGlyphQuad(
            int textureId,
            float x0, float y0, float x1, float y1,
            float u0, float v0, float u1, float v1,
            int color, int shadowColor, int light) {
        Stratum s = activeStratumObj;
        if (s == null || s.uncacheable) return;
        int pos = s.reserve(13);
        if (pos < 0) return;
        int ix0 = Float.floatToRawIntBits(x0), iy0 = Float.floatToRawIntBits(y0);
        int ix1 = Float.floatToRawIntBits(x1), iy1 = Float.floatToRawIntBits(y1);
        int iu0 = Float.floatToRawIntBits(u0), iv0 = Float.floatToRawIntBits(v0);
        int iu1 = Float.floatToRawIntBits(u1), iv1 = Float.floatToRawIntBits(v1);
        int[] w = s.curWords;
        w[pos]      = TAG_GLYPH_QUAD;
        w[pos + 1]  = textureId;
        w[pos + 2]  = ix0;
        w[pos + 3]  = iy0;
        w[pos + 4]  = ix1;
        w[pos + 5]  = iy1;
        w[pos + 6]  = iu0;
        w[pos + 7]  = iv0;
        w[pos + 8]  = iu1;
        w[pos + 9]  = iv1;
        w[pos + 10] = color;
        w[pos + 11] = shadowColor;
        w[pos + 12] = light;

        long lo = s.curDigestLo;
        long hi = s.curDigestHi;
        lo = Long.rotateLeft(lo ^ pack2(TAG_GLYPH_QUAD, textureId), 27) * MIX_MUL_LO;
        hi = Long.rotateLeft(hi ^ pack2(ix0, iy0), 31) * MIX_MUL_HI;
        lo = Long.rotateLeft(lo ^ pack2(ix1, iy1), 27) * MIX_MUL_LO;
        hi = Long.rotateLeft(hi ^ pack2(iu0, iv0), 31) * MIX_MUL_HI;
        lo = Long.rotateLeft(lo ^ pack2(iu1, iv1), 27) * MIX_MUL_LO;
        hi = Long.rotateLeft(hi ^ pack2(color, shadowColor), 31) * MIX_MUL_HI;
        lo = Long.rotateLeft(lo ^ pack2(light, 13), 27) * MIX_MUL_LO;
        s.curDigestLo = lo ^ Long.rotateLeft(hi, 17);
        s.curDigestHi = hi ^ Long.rotateLeft(lo, 23);
    }

    public void recordGlyphQuad(
            int textureId,
            float x0, float y0, float x1, float y1,
            float z, float italicSkew,
            float u0, float v0, float u1, float v1,
            int color, int shadowColor, int light) {
        Stratum s = activeStratumObj;
        if (s == null || s.uncacheable) return;
        int pos = s.reserve(15);
        if (pos < 0) return;
        int ix0 = Float.floatToRawIntBits(x0), iy0 = Float.floatToRawIntBits(y0);
        int ix1 = Float.floatToRawIntBits(x1), iy1 = Float.floatToRawIntBits(y1);
        int iz  = Float.floatToRawIntBits(z),  isk = Float.floatToRawIntBits(italicSkew);
        int iu0 = Float.floatToRawIntBits(u0), iv0 = Float.floatToRawIntBits(v0);
        int iu1 = Float.floatToRawIntBits(u1), iv1 = Float.floatToRawIntBits(v1);
        int[] w = s.curWords;
        w[pos]      = TAG_GLYPH_QUAD_EXT;
        w[pos + 1]  = textureId;
        w[pos + 2]  = ix0;
        w[pos + 3]  = iy0;
        w[pos + 4]  = ix1;
        w[pos + 5]  = iy1;
        w[pos + 6]  = iz;
        w[pos + 7]  = isk;
        w[pos + 8]  = iu0;
        w[pos + 9]  = iv0;
        w[pos + 10] = iu1;
        w[pos + 11] = iv1;
        w[pos + 12] = color;
        w[pos + 13] = shadowColor;
        w[pos + 14] = light;

        long lo = s.curDigestLo;
        long hi = s.curDigestHi;
        lo = Long.rotateLeft(lo ^ pack2(TAG_GLYPH_QUAD_EXT, textureId), 27) * MIX_MUL_LO;
        hi = Long.rotateLeft(hi ^ pack2(ix0, iy0), 31) * MIX_MUL_HI;
        lo = Long.rotateLeft(lo ^ pack2(ix1, iy1), 27) * MIX_MUL_LO;
        hi = Long.rotateLeft(hi ^ pack2(iz, isk), 31) * MIX_MUL_HI;
        lo = Long.rotateLeft(lo ^ pack2(iu0, iv0), 27) * MIX_MUL_LO;
        hi = Long.rotateLeft(hi ^ pack2(iu1, iv1), 31) * MIX_MUL_HI;
        lo = Long.rotateLeft(lo ^ pack2(color, shadowColor), 27) * MIX_MUL_LO;
        hi = Long.rotateLeft(hi ^ pack2(light, 15), 31) * MIX_MUL_HI;
        s.curDigestLo = lo ^ Long.rotateLeft(hi, 17);
        s.curDigestHi = hi ^ Long.rotateLeft(lo, 23);
    }

    public void recordCustomToken(int pipelineId, int textureId, int scissorPack, long token0, long token1) {
        Stratum s = activeStratumObj;
        if (s == null || s.uncacheable) return;
        int pos = s.reserve(8);
        if (pos < 0) return;
        int[] w = s.curWords;
        w[pos]     = TAG_CUSTOM;
        w[pos + 1] = pipelineId;
        w[pos + 2] = textureId;
        w[pos + 3] = scissorPack;
        w[pos + 4] = (int) token0;
        w[pos + 5] = (int) (token0 >>> 32);
        w[pos + 6] = (int) token1;
        w[pos + 7] = (int) (token1 >>> 32);
        s.mixWordsParallel(pos, 8);
    }

    private static long pack2(int a, int b) {
        return ((long) b << 32) | (a & 0xFFFFFFFFL);
    }

    public Status endStratum() {
        Stratum s = activeStratumObj;
        activeStratum = -1;
        activeStratumObj = null;
        if (s == null || s.uncacheable) {
            if (s != null) s.invalidate();
            totalUncacheable++;
            return Status.UNCACHEABLE;
        }
        if (s.valid
                && s.curLen == s.prevLen
                && s.curDigestLo == s.prevDigestLo
                && s.curDigestHi == s.prevDigestHi
                && Arrays.equals(s.curWords, 0, s.curLen, s.prevWords, 0, s.prevLen)) {
            totalHits++;
            return Status.HIT;
        }
        s.commitSwap();
        totalMisses++;
        return Status.MISS;
    }

    public long generation(int stratumId) {
        return strata[stratumId].generation;
    }

    public long digestLo(int stratumId) {
        return strata[stratumId].prevDigestLo;
    }

    public long digestHi(int stratumId) {
        return strata[stratumId].prevDigestHi;
    }

    public int wordCount(int stratumId) {
        Stratum s = strata[stratumId];
        return s.valid ? s.prevLen : 0;
    }

    public long totalHits() { return totalHits; }
    public long totalMisses() { return totalMisses; }
    public long totalUncacheable() { return totalUncacheable; }

    private static final class Stratum {
        int[] curWords;
        int[] prevWords;
        int curLen;
        int prevLen;
        long curDigestLo;
        long curDigestHi;
        long prevDigestLo;
        long prevDigestHi;
        boolean valid;
        boolean uncacheable;
        long generation;

        Stratum(int cap) {
            this.curWords = new int[cap];
            this.prevWords = new int[cap];
        }

        void invalidate() {
            valid = false;
            prevLen = -1;
            prevDigestLo = 0L;
            prevDigestHi = 0L;
        }

        void resetCurrent() {
            curLen = 0;
            curDigestLo = DIGEST_SEED_LO;
            curDigestHi = DIGEST_SEED_HI;
            uncacheable = false;
        }

        void mixWordsParallel(int start, int count) {
            int[] w = curWords;
            long lo = curDigestLo;
            long hi = curDigestHi;
            int end = start + count;
            int i = start;
            for (; i + 3 < end; i += 4) {
                long p0 = ((long) w[i + 1] << 32) | (w[i] & 0xFFFFFFFFL);
                long p1 = ((long) w[i + 3] << 32) | (w[i + 2] & 0xFFFFFFFFL);
                lo = Long.rotateLeft(lo ^ p0, 27) * MIX_MUL_LO;
                hi = Long.rotateLeft(hi ^ p1, 31) * MIX_MUL_HI;
            }
            for (; i + 1 < end; i += 2) {
                long p = ((long) w[i + 1] << 32) | (w[i] & 0xFFFFFFFFL);
                lo = Long.rotateLeft(lo ^ p, 27) * MIX_MUL_LO;
            }
            if (i < end) {
                long last = (w[i] & 0xFFFFFFFFL) | ((long) count << 32);
                hi = Long.rotateLeft(hi ^ last, 31) * MIX_MUL_HI;
            }
            curDigestLo = lo ^ Long.rotateLeft(hi, 17);
            curDigestHi = hi ^ Long.rotateLeft(lo, 23);
        }

        int reserve(int words) {
            int pos = curLen;
            int needed = pos + words;
            if (needed > MAX_STRATUM_WORDS) {
                uncacheable = true;
                return -1;
            }
            if (needed > curWords.length) {
                int next = Math.min(MAX_STRATUM_WORDS, Math.max(needed, curWords.length << 1));
                curWords = Arrays.copyOf(curWords, next);
            }
            curLen = needed;
            return pos;
        }

        void commitSwap() {
            int[] tmp = prevWords;
            prevWords = curWords;
            curWords = tmp;
            prevLen = curLen;
            prevDigestLo = curDigestLo;
            prevDigestHi = curDigestHi;
            valid = true;
            generation++;
        }
    }
}
