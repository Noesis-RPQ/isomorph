package dev.isomorph.mc;

import com.mojang.blaze3d.font.GlyphInfo;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.isomorph.mc.mixin.BakedGlyphAccessor;
import java.util.Arrays;
import java.util.function.Function;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.font.FontSet;
import net.minecraft.client.gui.font.glyphs.BakedGlyph;
import net.minecraft.client.gui.font.glyphs.EmptyGlyph;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.FormattedCharSink;
import org.joml.Matrix4f;
import org.lwjgl.system.MemoryUtil;

public final class IsomorphTextFastPath {
    private static final int SEQ_CACHE_SIZE = 512;
    private static final int SEQ_CACHE_MASK = SEQ_CACHE_SIZE - 1;
    private static final int MAX_CACHED_QUADS = 128;

    private static final CompiledSeq[] SEQ_SLOTS = new CompiledSeq[SEQ_CACHE_SIZE];
    private static final SeqRecorder RECORDER = new SeqRecorder();
    private static int cachedEpoch = -1;

    private static long asciiHits;
    private static long seqHits;
    private static long seqMisses;

    private IsomorphTextFastPath() {}

    public static long asciiHits() { return asciiHits; }
    public static long seqHits() { return seqHits; }
    public static long seqMisses() { return seqMisses; }

    public static void resetStats() {
        asciiHits = 0;
        seqHits = 0;
        seqMisses = 0;
    }

    public static void invalidate() {
        Arrays.fill(SEQ_SLOTS, null);
        cachedEpoch = IsomorphClient.fontReloadEpoch;
    }

    public static float tryRenderAsciiString(
            FontSet defaultFontSet, boolean filterFishy, String text,
            float x, float y, int color, boolean dropShadow, Matrix4f pose,
            MultiBufferSource bufferSource, Font.DisplayMode mode, int bgColor, int packedLight) {
        int len = text != null ? text.length() : 0;
        if (len == 0) {
            return Float.NaN;
        }
        IsomorphAsciiGlyphTable tab = ((IsomorphAsciiFontSet) defaultFontSet).isomorph$glyphTable(filterFishy);
        byte[] states = tab.state;
        float[] advances = tab.advance;
        RenderType[] rts = tab.renderTypes(mode);

        RenderType sharedRt = null;
        int visibleCount = 0;
        float endX = x;
        for (int i = 0; i < len; i++) {
            char c = text.charAt(i);
            if (c < 32 || c >= 127) {
                return Float.NaN;
            }
            byte st = states[c];
            if (st == IsomorphAsciiGlyphTable.UNSET) {
                st = tab.populate(c, defaultFontSet, filterFishy);
            }
            if (st == IsomorphAsciiGlyphTable.VISIBLE) {
                RenderType rt = rts[c];
                if (sharedRt == null) {
                    sharedRt = rt;
                } else if (sharedRt != rt) {
                    return Float.NaN;
                }
                visibleCount++;
            }
            endX += advances[c];
        }

        if (visibleCount > 0) {
            float dim = dropShadow ? 0.25F : 1.0F;
            int ri = (int) (((float) (color >> 16 & 0xFF) / 255.0F * dim) * 255.0F);
            int gi = (int) (((float) (color >> 8 & 0xFF) / 255.0F * dim) * 255.0F);
            int bi = (int) (((float) (color & 0xFF) / 255.0F * dim) * 255.0F);
            int ai = (int) (((float) (color >> 24 & 0xFF) / 255.0F) * 255.0F);
            int abgr = (ri & 0xFF) | ((gi & 0xFF) << 8) | ((bi & 0xFF) << 16) | ((ai & 0xFF) << 24);

            VertexConsumer vc = bufferSource.getBuffer(sharedRt);
            float m00 = pose.m00(), m01 = pose.m01(), m02 = pose.m02();
            float m10 = pose.m10(), m11 = pose.m11(), m12 = pose.m12();
            float m30 = pose.m30(), m31 = pose.m31(), m32 = pose.m32();
            boolean pure2D = m01 == 0.0F && m10 == 0.0F && m02 == 0.0F && m12 == 0.0F;

            float[] lefts = tab.left;
            float[] rights = tab.right;
            float[] ups = tab.up;
            float[] downs = tab.down;
            float[] u0s = tab.u0;
            float[] v0s = tab.v0;
            float[] u1s = tab.u1;
            float[] v1s = tab.v1;
            float[] shadowOffs = tab.shadowOff;

            long ptr = (IsomorphClient.LITTLE_ENDIAN && vc instanceof IsomorphBulkBuffer bulk)
                    ? bulk.isomorph$reserveBulk(visibleCount * 4, DefaultVertexFormat.POSITION_COLOR_TEX_LIGHTMAP)
                    : 0L;

            float curX = x;
            if (ptr != 0L) {
                if (pure2D) {
                    for (int i = 0; i < len; i++) {
                        int c = text.charAt(i);
                        if (states[c] == IsomorphAsciiGlyphTable.VISIBLE) {
                            float off = dropShadow ? shadowOffs[c] : 0.0F;
                            float gx = curX + off;
                            float gy = y + off;
                            float vx0 = m00 * (gx + lefts[c]) + m30;
                            float vx1 = m00 * (gx + rights[c]) + m30;
                            float vy0 = m11 * (gy + ups[c]) + m31;
                            float vy1 = m11 * (gy + downs[c]) + m31;
                            float gu0 = u0s[c], gv0 = v0s[c], gu1 = u1s[c], gv1 = v1s[c];
                            putGlyphVert(ptr,        vx0, vy0, m32, abgr, gu0, gv0, packedLight);
                            putGlyphVert(ptr + 28L,  vx0, vy1, m32, abgr, gu0, gv1, packedLight);
                            putGlyphVert(ptr + 56L,  vx1, vy1, m32, abgr, gu1, gv1, packedLight);
                            putGlyphVert(ptr + 84L,  vx1, vy0, m32, abgr, gu1, gv0, packedLight);
                            ptr += 112L;
                        }
                        curX += advances[c];
                    }
                } else {
                    for (int i = 0; i < len; i++) {
                        int c = text.charAt(i);
                        if (states[c] == IsomorphAsciiGlyphTable.VISIBLE) {
                            float off = dropShadow ? shadowOffs[c] : 0.0F;
                            float gx = curX + off;
                            float gy = y + off;
                            float lx0 = gx + lefts[c], lx1 = gx + rights[c];
                            float ly0 = gy + ups[c], ly1 = gy + downs[c];
                            float gu0 = u0s[c], gv0 = v0s[c], gu1 = u1s[c], gv1 = v1s[c];
                            putTransformedVert(ptr,        m00, m01, m02, m10, m11, m12, m30, m31, m32, lx0, ly0, abgr, gu0, gv0, packedLight);
                            putTransformedVert(ptr + 28L,  m00, m01, m02, m10, m11, m12, m30, m31, m32, lx0, ly1, abgr, gu0, gv1, packedLight);
                            putTransformedVert(ptr + 56L,  m00, m01, m02, m10, m11, m12, m30, m31, m32, lx1, ly1, abgr, gu1, gv1, packedLight);
                            putTransformedVert(ptr + 84L,  m00, m01, m02, m10, m11, m12, m30, m31, m32, lx1, ly0, abgr, gu1, gv0, packedLight);
                            ptr += 112L;
                        }
                        curX += advances[c];
                    }
                }
            } else {
                for (int i = 0; i < len; i++) {
                    int c = text.charAt(i);
                    if (states[c] == IsomorphAsciiGlyphTable.VISIBLE) {
                        float off = dropShadow ? shadowOffs[c] : 0.0F;
                        float gx = curX + off;
                        float gy = y + off;
                        float lx0 = gx + lefts[c], lx1 = gx + rights[c];
                        float ly0 = gy + ups[c], ly1 = gy + downs[c];
                        float gu0 = u0s[c], gv0 = v0s[c], gu1 = u1s[c], gv1 = v1s[c];
                        emitFallbackQuad(vc, pose, lx0, ly0, lx1, ly1, 0.0F, 0.0F,
                                ri, gi, bi, ai, gu0, gv0, gu1, gv1, packedLight);
                    }
                    curX += advances[c];
                }
            }
        }

        if (bgColor != 0) {
            emitBackgroundQuad(defaultFontSet, mode, pose, bufferSource, x - 1.0F, y + 9.0F, endX + 1.0F, y - 1.0F, bgColor, packedLight);
        }
        if (IsomorphClient.STATS) {
            asciiHits++;
        }
        return endX;
    }

    public static float tryRenderSequence(
            Font font, Function<ResourceLocation, FontSet> fontLookup, boolean filterFishy,
            FormattedCharSequence seq, float x, float y, int color, boolean dropShadow,
            Matrix4f pose, MultiBufferSource bufferSource, Font.DisplayMode mode, int bgColor, int packedLight) {
        if (seq == null || Thread.currentThread() != IsomorphClient.renderThread) {
            return Float.NaN;
        }
        int epoch = IsomorphClient.fontReloadEpoch;
        if (epoch != cachedEpoch) {
            Arrays.fill(SEQ_SLOTS, null);
            cachedEpoch = epoch;
        }
        int h = System.identityHashCode(seq);
        h = h * 31 + System.identityHashCode(font);
        h = h * 31 + color;
        h = h * 31 + (dropShadow ? 1231 : 1237);
        h = h * 31 + mode.ordinal();
        h = h * 31 + Float.floatToRawIntBits(x);
        h = h * 31 + Float.floatToRawIntBits(y);
        int idx = (h ^ (h >>> 16)) & SEQ_CACHE_MASK;

        CompiledSeq entry = SEQ_SLOTS[idx];
        if (entry != null
                && entry.seq == seq
                && entry.font == font
                && entry.color == color
                && entry.dropShadow == dropShadow
                && entry.mode == mode
                && entry.startX == x
                && entry.startY == y) {
            emitCompiledSeq(entry, pose, bufferSource, packedLight);
            if (bgColor != 0) {
                emitBackgroundQuad(fontLookup.apply(Style.DEFAULT_FONT), mode, pose, bufferSource,
                        x - 1.0F, y + 9.0F, entry.endX + 1.0F, y - 1.0F, bgColor, packedLight);
            }
            if (IsomorphClient.STATS) {
                seqHits++;
            }
            return entry.endX;
        }

        RECORDER.reset(fontLookup, filterFishy, x, y, color, dropShadow, mode);
        seq.accept(RECORDER);
        if (RECORDER.aborted) {
            return Float.NaN;
        }
        CompiledSeq compiled = RECORDER.build(seq, font, color, dropShadow, mode, x, y);
        SEQ_SLOTS[idx] = compiled;
        emitCompiledSeq(compiled, pose, bufferSource, packedLight);
        if (bgColor != 0) {
            emitBackgroundQuad(fontLookup.apply(Style.DEFAULT_FONT), mode, pose, bufferSource,
                    x - 1.0F, y + 9.0F, compiled.endX + 1.0F, y - 1.0F, bgColor, packedLight);
        }
        if (IsomorphClient.STATS) {
            seqMisses++;
        }
        return compiled.endX;
    }

    private static void emitCompiledSeq(
            CompiledSeq run, Matrix4f pose, MultiBufferSource bufferSource, int packedLight) {
        int qCount = run.quadCount;
        if (qCount == 0) {
            return;
        }
        VertexConsumer vc = bufferSource.getBuffer(run.renderType);
        float[] geom = run.geom;
        int[] colors = run.abgrs;
        float m00 = pose.m00(), m01 = pose.m01(), m02 = pose.m02();
        float m10 = pose.m10(), m11 = pose.m11(), m12 = pose.m12();
        float m30 = pose.m30(), m31 = pose.m31(), m32 = pose.m32();
        boolean pure2D = m01 == 0.0F && m10 == 0.0F && m02 == 0.0F && m12 == 0.0F;

        long ptr = (IsomorphClient.LITTLE_ENDIAN && vc instanceof IsomorphBulkBuffer bulk)
                ? bulk.isomorph$reserveBulk(qCount * 4, DefaultVertexFormat.POSITION_COLOR_TEX_LIGHTMAP)
                : 0L;

        if (ptr != 0L) {
            if (pure2D) {
                for (int q = 0, g = 0; q < qCount; q++, g += 10, ptr += 112L) {
                    float x0Top = geom[g], x0Bot = geom[g + 1], x1Top = geom[g + 2], x1Bot = geom[g + 3];
                    float y0 = geom[g + 4], y1 = geom[g + 5];
                    float u0 = geom[g + 6], v0 = geom[g + 7], u1 = geom[g + 8], v1 = geom[g + 9];
                    int abgr = colors[q];
                    float vy0 = m11 * y0 + m31, vy1 = m11 * y1 + m31;
                    putGlyphVert(ptr,        m00 * x0Top + m30, vy0, m32, abgr, u0, v0, packedLight);
                    putGlyphVert(ptr + 28L,  m00 * x0Bot + m30, vy1, m32, abgr, u0, v1, packedLight);
                    putGlyphVert(ptr + 56L,  m00 * x1Bot + m30, vy1, m32, abgr, u1, v1, packedLight);
                    putGlyphVert(ptr + 84L,  m00 * x1Top + m30, vy0, m32, abgr, u1, v0, packedLight);
                }
            } else {
                for (int q = 0, g = 0; q < qCount; q++, g += 10, ptr += 112L) {
                    float x0Top = geom[g], x0Bot = geom[g + 1], x1Top = geom[g + 2], x1Bot = geom[g + 3];
                    float y0 = geom[g + 4], y1 = geom[g + 5];
                    float u0 = geom[g + 6], v0 = geom[g + 7], u1 = geom[g + 8], v1 = geom[g + 9];
                    int abgr = colors[q];
                    putTransformedVert(ptr,        m00, m01, m02, m10, m11, m12, m30, m31, m32, x0Top, y0, abgr, u0, v0, packedLight);
                    putTransformedVert(ptr + 28L,  m00, m01, m02, m10, m11, m12, m30, m31, m32, x0Bot, y1, abgr, u0, v1, packedLight);
                    putTransformedVert(ptr + 56L,  m00, m01, m02, m10, m11, m12, m30, m31, m32, x1Bot, y1, abgr, u1, v1, packedLight);
                    putTransformedVert(ptr + 84L,  m00, m01, m02, m10, m11, m12, m30, m31, m32, x1Top, y0, abgr, u1, v0, packedLight);
                }
            }
        } else {
            for (int q = 0, g = 0; q < qCount; q++, g += 10) {
                float x0Top = geom[g], x0Bot = geom[g + 1], x1Top = geom[g + 2], x1Bot = geom[g + 3];
                float y0 = geom[g + 4], y1 = geom[g + 5];
                float u0 = geom[g + 6], v0 = geom[g + 7], u1 = geom[g + 8], v1 = geom[g + 9];
                int abgr = colors[q];
                int r = abgr & 0xFF, gr = (abgr >>> 8) & 0xFF, b = (abgr >>> 16) & 0xFF, a = (abgr >>> 24) & 0xFF;
                vc.addVertex(m00 * x0Top + m10 * y0 + m30, m01 * x0Top + m11 * y0 + m31, m02 * x0Top + m12 * y0 + m32)
                        .setColor(r, gr, b, a).setUv(u0, v0).setLight(packedLight);
                vc.addVertex(m00 * x0Bot + m10 * y1 + m30, m01 * x0Bot + m11 * y1 + m31, m02 * x0Bot + m12 * y1 + m32)
                        .setColor(r, gr, b, a).setUv(u0, v1).setLight(packedLight);
                vc.addVertex(m00 * x1Bot + m10 * y1 + m30, m01 * x1Bot + m11 * y1 + m31, m02 * x1Bot + m12 * y1 + m32)
                        .setColor(r, gr, b, a).setUv(u1, v1).setLight(packedLight);
                vc.addVertex(m00 * x1Top + m10 * y0 + m30, m01 * x1Top + m11 * y0 + m31, m02 * x1Top + m12 * y0 + m32)
                        .setColor(r, gr, b, a).setUv(u1, v0).setLight(packedLight);
            }
        }
    }

    private static void emitBackgroundQuad(
            FontSet defaultFontSet, Font.DisplayMode mode, Matrix4f pose, MultiBufferSource bufferSource,
            float x0, float y0, float x1, float y1, int bgColor, int packedLight) {
        BakedGlyph white = defaultFontSet.whiteGlyph();
        BakedGlyphAccessor acc = (BakedGlyphAccessor) white;
        VertexConsumer vc = bufferSource.getBuffer(white.renderType(mode));
        int r = bgColor >> 16 & 0xFF;
        int g = bgColor >> 8 & 0xFF;
        int b = bgColor & 0xFF;
        int a = bgColor >> 24 & 0xFF;
        float u0 = acc.isomorph$u0(), v0 = acc.isomorph$v0(), u1 = acc.isomorph$u1(), v1 = acc.isomorph$v1();
        float z = 0.01F;
        float m00 = pose.m00(), m01 = pose.m01(), m02 = pose.m02();
        float m10 = pose.m10(), m11 = pose.m11(), m12 = pose.m12();
        float m20 = pose.m20(), m21 = pose.m21(), m22 = pose.m22();
        float m30 = pose.m30(), m31 = pose.m31(), m32 = pose.m32();

        vc.addVertex(m00 * x0 + m10 * y0 + m20 * z + m30, m01 * x0 + m11 * y0 + m21 * z + m31, m02 * x0 + m12 * y0 + m22 * z + m32)
                .setColor(r, g, b, a).setUv(u0, v0).setLight(packedLight);
        vc.addVertex(m00 * x1 + m10 * y0 + m20 * z + m30, m01 * x1 + m11 * y0 + m21 * z + m31, m02 * x1 + m12 * y0 + m22 * z + m32)
                .setColor(r, g, b, a).setUv(u0, v1).setLight(packedLight);
        vc.addVertex(m00 * x1 + m10 * y1 + m20 * z + m30, m01 * x1 + m11 * y1 + m21 * z + m31, m02 * x1 + m12 * y1 + m22 * z + m32)
                .setColor(r, g, b, a).setUv(u1, v1).setLight(packedLight);
        vc.addVertex(m00 * x0 + m10 * y1 + m20 * z + m30, m01 * x0 + m11 * y1 + m21 * z + m31, m02 * x0 + m12 * y1 + m22 * z + m32)
                .setColor(r, g, b, a).setUv(u1, v0).setLight(packedLight);
    }

    private static void emitFallbackQuad(
            VertexConsumer vc, Matrix4f pose, float lx0, float ly0, float lx1, float ly1,
            float slantTop, float slantBot, int r, int g, int b, int a,
            float u0, float v0, float u1, float v1, int packedLight) {
        float m00 = pose.m00(), m01 = pose.m01(), m02 = pose.m02();
        float m10 = pose.m10(), m11 = pose.m11(), m12 = pose.m12();
        float m30 = pose.m30(), m31 = pose.m31(), m32 = pose.m32();
        float x0t = lx0 + slantTop, x0b = lx0 + slantBot, x1t = lx1 + slantTop, x1b = lx1 + slantBot;
        vc.addVertex(m00 * x0t + m10 * ly0 + m30, m01 * x0t + m11 * ly0 + m31, m02 * x0t + m12 * ly0 + m32)
                .setColor(r, g, b, a).setUv(u0, v0).setLight(packedLight);
        vc.addVertex(m00 * x0b + m10 * ly1 + m30, m01 * x0b + m11 * ly1 + m31, m02 * x0b + m12 * ly1 + m32)
                .setColor(r, g, b, a).setUv(u0, v1).setLight(packedLight);
        vc.addVertex(m00 * x1b + m10 * ly1 + m30, m01 * x1b + m11 * ly1 + m31, m02 * x1b + m12 * ly1 + m32)
                .setColor(r, g, b, a).setUv(u1, v1).setLight(packedLight);
        vc.addVertex(m00 * x1t + m10 * ly0 + m30, m01 * x1t + m11 * ly0 + m31, m02 * x1t + m12 * ly0 + m32)
                .setColor(r, g, b, a).setUv(u1, v0).setLight(packedLight);
    }

    private static void putTransformedVert(
            long p, float m00, float m01, float m02, float m10, float m11, float m12,
            float m30, float m31, float m32, float x, float y, int abgr, float u, float v, int light) {
        float vx, vy, vz;
        if (IsomorphClient.HAS_SODIUM) {

            vx = m00 * x + (m10 * y + m30);
            vy = m01 * x + (m11 * y + m31);
            vz = m02 * x + (m12 * y + m32);
        } else {
            vx = (m00 * x + m10 * y) + m30;
            vy = (m01 * x + m11 * y) + m31;
            vz = (m02 * x + m12 * y) + m32;
        }
        putGlyphVert(p, vx, vy, vz, abgr, u, v, light);
    }

    private static void putGlyphVert(
            long p, float x, float y, float z, int abgr, float u, float v, int light) {
        MemoryUtil.memPutFloat(p,       x);
        MemoryUtil.memPutFloat(p + 4L,  y);
        MemoryUtil.memPutFloat(p + 8L,  z);
        MemoryUtil.memPutInt(p + 12L,   abgr);
        MemoryUtil.memPutFloat(p + 16L, u);
        MemoryUtil.memPutFloat(p + 20L, v);
        MemoryUtil.memPutInt(p + 24L,   light);
    }

    private static final class CompiledSeq {
        final FormattedCharSequence seq;
        final Font font;
        final int color;
        final boolean dropShadow;
        final Font.DisplayMode mode;
        final float startX;
        final float startY;
        final float endX;
        final RenderType renderType;
        final int quadCount;
        final float[] geom;
        final int[] abgrs;

        CompiledSeq(FormattedCharSequence seq, Font font, int color, boolean dropShadow,
                Font.DisplayMode mode, float startX, float startY, float endX,
                RenderType renderType, int quadCount, float[] geom, int[] abgrs) {
            this.seq = seq;
            this.font = font;
            this.color = color;
            this.dropShadow = dropShadow;
            this.mode = mode;
            this.startX = startX;
            this.startY = startY;
            this.endX = endX;
            this.renderType = renderType;
            this.quadCount = quadCount;
            this.geom = geom;
            this.abgrs = abgrs;
        }
    }

    private static final class SeqRecorder implements FormattedCharSink {
        private final float[] geomBuf = new float[MAX_CACHED_QUADS * 10];
        private final int[] colorBuf = new int[MAX_CACHED_QUADS];

        private Function<ResourceLocation, FontSet> fontLookup;
        private boolean filterFishy;
        private float curX;
        private float baseY;
        private boolean dropShadow;
        private float dimFactor;
        private int defaultAbgr;
        private int defaultAlpha;
        private Font.DisplayMode mode;
        private RenderType sharedRt;
        private int quadCount;
        boolean aborted;

        void reset(Function<ResourceLocation, FontSet> fontLookup, boolean filterFishy,
                float x, float y, int color, boolean dropShadow, Font.DisplayMode mode) {
            this.fontLookup = fontLookup;
            this.filterFishy = filterFishy;
            this.curX = x;
            this.baseY = y;
            this.dropShadow = dropShadow;
            this.dimFactor = dropShadow ? 0.25F : 1.0F;
            int ri = (int) (((float) (color >> 16 & 0xFF) / 255.0F * this.dimFactor) * 255.0F);
            int gi = (int) (((float) (color >> 8 & 0xFF) / 255.0F * this.dimFactor) * 255.0F);
            int bi = (int) (((float) (color & 0xFF) / 255.0F * this.dimFactor) * 255.0F);
            int ai = (int) (((float) (color >> 24 & 0xFF) / 255.0F) * 255.0F);
            this.defaultAlpha = ai;
            this.defaultAbgr = (ri & 0xFF) | ((gi & 0xFF) << 8) | ((bi & 0xFF) << 16) | ((ai & 0xFF) << 24);
            this.mode = mode;
            this.sharedRt = null;
            this.quadCount = 0;
            this.aborted = false;
        }

        @Override
        public boolean accept(int index, Style style, int codePoint) {
            if ((style.isObfuscated() && codePoint != 32)
                    || style.isStrikethrough()
                    || style.isUnderlined()) {
                this.aborted = true;
                return false;
            }
            FontSet fontSet = this.fontLookup.apply(style.getFont());
            GlyphInfo info = fontSet.getGlyphInfo(codePoint, this.filterFishy);
            BakedGlyph glyph = fontSet.getGlyph(codePoint);
            boolean bold = style.isBold();
            if (!(glyph instanceof EmptyGlyph)) {
                int needed = bold ? 2 : 1;
                if (this.quadCount + needed > MAX_CACHED_QUADS) {
                    this.aborted = true;
                    return false;
                }
                RenderType rt = glyph.renderType(this.mode);
                if (this.sharedRt == null) {
                    this.sharedRt = rt;
                } else if (this.sharedRt != rt) {
                    this.aborted = true;
                    return false;
                }
                int abgr = this.defaultAbgr;
                TextColor tc = style.getColor();
                if (tc != null) {
                    int rgb = tc.getValue();
                    int ri = (int) (((float) (rgb >> 16 & 0xFF) / 255.0F * this.dimFactor) * 255.0F);
                    int gi = (int) (((float) (rgb >> 8 & 0xFF) / 255.0F * this.dimFactor) * 255.0F);
                    int bi = (int) (((float) (rgb & 0xFF) / 255.0F * this.dimFactor) * 255.0F);
                    abgr = (ri & 0xFF) | ((gi & 0xFF) << 8) | ((bi & 0xFF) << 16) | ((this.defaultAlpha & 0xFF) << 24);
                }
                float shadowOff = this.dropShadow ? info.getShadowOffset() : 0.0F;
                float gx = this.curX + shadowOff;
                float gy = this.baseY + shadowOff;
                BakedGlyphAccessor acc = (BakedGlyphAccessor) glyph;
                boolean italic = style.isItalic();
                float up = acc.isomorph$up();
                float down = acc.isomorph$down();
                float slantTop = italic ? 1.0F - 0.25F * up : 0.0F;
                float slantBot = italic ? 1.0F - 0.25F * down : 0.0F;
                recordQuad(gx + acc.isomorph$left(), gx + acc.isomorph$right(),
                        gy + up, gy + down, slantTop, slantBot,
                        acc.isomorph$u0(), acc.isomorph$v0(), acc.isomorph$u1(), acc.isomorph$v1(), abgr);
                if (bold) {
                    float boldGx = gx + info.getBoldOffset();
                    recordQuad(boldGx + acc.isomorph$left(), boldGx + acc.isomorph$right(),
                            gy + up, gy + down, slantTop, slantBot,
                            acc.isomorph$u0(), acc.isomorph$v0(), acc.isomorph$u1(), acc.isomorph$v1(), abgr);
                }
            }
            this.curX += info.getAdvance(bold);
            return true;
        }

        private void recordQuad(
                float x0, float x1, float y0, float y1, float slantTop, float slantBot,
                float u0, float v0, float u1, float v1, int abgr) {
            int q = this.quadCount++;
            int g = q * 10;
            this.geomBuf[g]     = x0 + slantTop;
            this.geomBuf[g + 1] = x0 + slantBot;
            this.geomBuf[g + 2] = x1 + slantTop;
            this.geomBuf[g + 3] = x1 + slantBot;
            this.geomBuf[g + 4] = y0;
            this.geomBuf[g + 5] = y1;
            this.geomBuf[g + 6] = u0;
            this.geomBuf[g + 7] = v0;
            this.geomBuf[g + 8] = u1;
            this.geomBuf[g + 9] = v1;
            this.colorBuf[q] = abgr;
        }

        CompiledSeq build(FormattedCharSequence seq, Font font, int color, boolean dropShadow,
                Font.DisplayMode mode, float startX, float startY) {
            int q = this.quadCount;
            float[] geom = q > 0 ? Arrays.copyOf(this.geomBuf, q * 10) : new float[0];
            int[] abgrs = q > 0 ? Arrays.copyOf(this.colorBuf, q) : new int[0];
            return new CompiledSeq(seq, font, color, dropShadow, mode, startX, startY, this.curX,
                    this.sharedRt, q, geom, abgrs);
        }
    }
}
