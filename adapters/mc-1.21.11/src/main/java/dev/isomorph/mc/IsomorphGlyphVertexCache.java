package dev.isomorph.mc;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.isomorph.core.l2.GlyphVertexCache;
import java.nio.ByteOrder;
import java.util.Arrays;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.font.TextRenderable;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.rendertype.RenderType;
import org.joml.Matrix4f;
import org.lwjgl.system.MemoryUtil;

public final class IsomorphGlyphVertexCache {
    private static final boolean LITTLE_ENDIAN = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN;
    private static final int TABLE_SLOTS = 4096;
    private static final int SLAB_BYTES = 4 * 1024 * 1024;
    private static final int STRIDE = 28;
    private static final long LIGHT_OFFSET = 24L;

    private static final GlyphVertexCache CACHE = new GlyphVertexCache(TABLE_SLOTS, SLAB_BYTES);
    private static final long SLAB_BASE = MemoryUtil.memAddress(CACHE.slabBuffer());
    private static final RenderType[] SLOT_RT = new RenderType[TABLE_SLOTS];
    private static final int[] SLOT_FONT_EPOCH = new int[TABLE_SLOTS];
    private static final CaptureVisitor VISITOR = new CaptureVisitor();

    private static final long M0 = 0xBF58476D1CE4E5B9L;
    private static final long M1 = 0x94D049BB133111EBL;
    private static final long M2 = 0x9E3779B97F4A7C15L;
    private static final long M3 = 0x517CC1B727220A95L;

    private IsomorphGlyphVertexCache() {}

    public static void invalidate() {
        CACHE.invalidate();
        Arrays.fill(SLOT_RT, null);
    }

    public static void renderCachedOrCapture(
            Font.PreparedText prepared,
            long textToken,
            Matrix4f pose,
            MultiBufferSource bufferSource,
            Font.DisplayMode displayMode,
            int packedLight) {
        if (!LITTLE_ENDIAN || textToken == 0L) {
            CaptureVisitor v = VISITOR;
            v.bind(bufferSource, pose, displayMode, packedLight, false);
            try {
                prepared.visit(v);
            } finally {
                v.unbind();
            }
            return;
        }

        int fontEpoch = IsomorphClient.fontReloadEpoch;
        int modeOrd = displayMode.ordinal();
        long h0 = 0x243F6A8885A308D3L ^ textToken;
        long h1 = 0x13198A2E03707344L ^ (((long) fontEpoch << 32) | (modeOrd & 0xFFFFFFFFL));
        long h2 = 0xA4093822299F31D0L ^ pack2(pose.m30(), pose.m31());
        long h3 = 0x082EFA98EC4E6C89L ^ pack2(pose.m32(), pose.m33());

        h0 = Long.rotateLeft(h0 ^ pack2(pose.m00(), pose.m01()), 27) * M0;
        h1 = Long.rotateLeft(h1 ^ pack2(pose.m02(), pose.m03()), 29) * M1;
        h2 = Long.rotateLeft(h2 ^ pack2(pose.m10(), pose.m11()), 31) * M2;
        h3 = Long.rotateLeft(h3 ^ pack2(pose.m12(), pose.m13()), 25) * M3;

        h0 = Long.rotateLeft(h0 ^ pack2(pose.m20(), pose.m21()), 27) * M0;
        h1 = Long.rotateLeft(h1 ^ pack2(pose.m22(), pose.m23()), 29) * M1;

        long kHi = GlyphVertexCache.mixHi(h0 ^ h2, h1 ^ h3);
        long kLo = GlyphVertexCache.mixLo(h1 + h2, h0 ^ h3);
        kHi = GlyphVertexCache.mixHi(kHi, h3);
        kLo = GlyphVertexCache.mixLo(kLo, h0);

        int slot = CACHE.lookupSlot(kHi, kLo, STRIDE);
        if (slot >= 0 && SLOT_FONT_EPOCH[slot] == fontEpoch) {
            RenderType rt = SLOT_RT[slot];
            if (rt != null) {
                VertexConsumer vc = bufferSource.getBuffer(rt);
                if (vc instanceof IsomorphBulkBuffer bulk) {
                    int vCount = CACHE.vertexCount(slot);
                    long dstPtr = bulk.isomorph$reserveBulk(vCount, DefaultVertexFormat.POSITION_COLOR_TEX_LIGHTMAP);
                    if (dstPtr != 0L) {
                        long srcPtr = SLAB_BASE + CACHE.offsetBytes(slot);
                        long byteLen = (long) vCount * STRIDE;
                        MemoryUtil.memCopy(srcPtr, dstPtr, byteLen);
                        if (packedLight == CACHE.baseLight(slot)) {
                            CACHE.recordExactBlit();
                            return;
                        }
                        CACHE.recordDeltaBlit();
                        long p = dstPtr + LIGHT_OFFSET;
                        long end = dstPtr + byteLen;
                        for (; p < end; p += STRIDE) {
                            MemoryUtil.memPutInt(p, packedLight);
                        }
                        return;
                    }
                }
            }
        }

        CaptureVisitor v = VISITOR;
        v.bind(bufferSource, pose, displayMode, packedLight, true);
        try {
            prepared.visit(v);
            if (!v.captureMultiRt && v.captureBulk != null && v.captureSingleRt != null) {
                IsomorphBulkBuffer bulk = v.captureBulk;
                bulk.isomorph$flushPendingVertex();
                long ptrAfter = bulk.isomorph$bufferPointer();
                long offAfter = bulk.isomorph$writeOffset();
                int written = bulk.isomorph$vertexCount() - v.captureVertsBefore;
                long bytesWritten = offAfter - v.captureOffBefore;
                if (ptrAfter == v.capturePtrBefore && written > 0
                        && bytesWritten == (long) written * STRIDE) {
                    int newSlot = CACHE.allocateSlot(kHi, kLo, STRIDE, written, 0.0f, 0.0f, packedLight);
                    if (newSlot >= 0) {
                        MemoryUtil.memCopy(
                                v.capturePtrBefore + v.captureOffBefore,
                                SLAB_BASE + CACHE.offsetBytes(newSlot),
                                bytesWritten);
                        SLOT_RT[newSlot] = v.captureSingleRt;
                        SLOT_FONT_EPOCH[newSlot] = fontEpoch;
                    }
                }
            }
        } finally {
            v.unbind();
        }
    }

    private static long pack2(float a, float b) {
        return ((long) Float.floatToRawIntBits(a) << 32) | (Float.floatToRawIntBits(b) & 0xFFFFFFFFL);
    }

    public static long hits() { return CACHE.hits(); }
    public static long misses() { return CACHE.misses(); }

    public static void resetStats() {
        CACHE.resetStats();
    }

    private static final class CaptureVisitor implements Font.GlyphVisitor {
        MultiBufferSource bufferSource;
        Matrix4f pose;
        Font.DisplayMode displayMode;
        int packedLight;
        RenderType lastRenderType;
        VertexConsumer lastConsumer;

        boolean capturing;
        boolean captureMultiRt;
        RenderType captureSingleRt;
        IsomorphBulkBuffer captureBulk;
        long capturePtrBefore;
        long captureOffBefore;
        int captureVertsBefore;

        void bind(MultiBufferSource src, Matrix4f pose, Font.DisplayMode mode, int light, boolean capture) {
            this.bufferSource = src;
            this.pose = pose;
            this.displayMode = mode;
            this.packedLight = light;
            this.lastRenderType = null;
            this.lastConsumer = null;
            this.capturing = capture;
            this.captureMultiRt = false;
            this.captureSingleRt = null;
            this.captureBulk = null;
        }

        void unbind() {
            this.bufferSource = null;
            this.pose = null;
            this.displayMode = null;
            this.lastRenderType = null;
            this.lastConsumer = null;
            this.capturing = false;
            this.captureSingleRt = null;
            this.captureBulk = null;
        }

        @Override
        public void acceptGlyph(TextRenderable.Styled glyph) {
            render(glyph);
        }

        @Override
        public void acceptEffect(TextRenderable effect) {
            render(effect);
        }

        private void render(TextRenderable r) {
            RenderType rt = r.renderType(this.displayMode);
            VertexConsumer vc = (rt == this.lastRenderType) ? this.lastConsumer : null;
            if (vc == null) {
                vc = this.bufferSource.getBuffer(rt);
                this.lastRenderType = rt;
                this.lastConsumer = vc;
            }
            if (this.capturing) {
                if (this.captureSingleRt == null) {
                    this.captureSingleRt = rt;
                    if (vc instanceof IsomorphBulkBuffer bulk
                            && bulk.isomorph$quadFormat() == DefaultVertexFormat.POSITION_COLOR_TEX_LIGHTMAP) {
                        bulk.isomorph$flushPendingVertex();
                        this.captureBulk = bulk;
                        this.capturePtrBefore = bulk.isomorph$bufferPointer();
                        this.captureOffBefore = bulk.isomorph$writeOffset();
                        this.captureVertsBefore = bulk.isomorph$vertexCount();
                    } else {
                        this.captureMultiRt = true;
                    }
                } else if (rt != this.captureSingleRt) {
                    this.captureMultiRt = true;
                }
            }
            r.render(this.pose, vc, this.packedLight, false);
        }
    }
}
