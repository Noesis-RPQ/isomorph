package dev.isomorph.mc;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.isomorph.core.l2.GlyphVertexCache;
import java.nio.ByteOrder;
import java.util.Arrays;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.rendertype.RenderType;
import org.joml.Matrix4f;
import org.lwjgl.system.MemoryUtil;

public final class IsomorphGlyphVertexCache {
    private static final boolean LITTLE_ENDIAN = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN;
    private static final int TABLE_SLOTS = 4096;
    private static final int SLAB_BYTES = 4 * 1024 * 1024;
    private static final int STRIDE = 28;
    private static final long LIGHT_OFFSET = 20L;

    private static final GlyphVertexCache CACHE = new GlyphVertexCache(TABLE_SLOTS, SLAB_BYTES);
    private static final long SLAB_BASE = MemoryUtil.memAddress(CACHE.slabBuffer());
    private static final RenderType[] SLOT_RT = new RenderType[TABLE_SLOTS];
    private static final int[] SLOT_FONT_EPOCH = new int[TABLE_SLOTS];

    private static final long M0 = 0xBF58476D1CE4E5B9L;
    private static final long M1 = 0x94D049BB133111EBL;
    private static final long M2 = 0x9E3779B97F4A7C15L;
    private static final long M3 = 0x517CC1B727220A95L;

    private IsomorphGlyphVertexCache() {}

    public static void invalidate() {
        CACHE.invalidate();
        Arrays.fill(SLOT_RT, null);
    }

    public static boolean tryReplayArena(
            IsomorphSubmitArena arena,
            int arenaIdx,
            IsomorphSubmitArena.ReusableGlyphVisitor visitor,
            long textToken,
            int outlineTag,
            Font.DisplayMode displayMode,
            int lightCoords,
            long[] outKey2) {
        if (!LITTLE_ENDIAN || !IsomorphClient.enabled
                || Thread.currentThread() != IsomorphClient.renderThread
                || textToken == 0L) {
            outKey2[0] = 0L;
            outKey2[1] = 0L;
            return false;
        }
        int fontEpoch = IsomorphClient.fontReloadEpoch;
        float[] tp = arena.tPose16;
        int po = arenaIdx << 4;
        int modeOrd = displayMode.ordinal();

        long h0 = 0x243F6A8885A308D3L ^ textToken;
        long h1 = 0x13198A2E03707344L ^ (((long) outlineTag << 32) | (modeOrd & 0xFFFFFFFFL));
        long h2 = 0xA4093822299F31D0L ^ (((long) fontEpoch << 32) | (textToken >>> 32));
        long h3 = 0x082EFA98EC4E6C89L ^ pack2(tp[po + 12], tp[po + 13]);

        h0 = Long.rotateLeft(h0 ^ pack2(tp[po], tp[po + 1]), 27) * M0;
        h1 = Long.rotateLeft(h1 ^ pack2(tp[po + 2], tp[po + 3]), 29) * M1;
        h2 = Long.rotateLeft(h2 ^ pack2(tp[po + 4], tp[po + 5]), 31) * M2;
        h3 = Long.rotateLeft(h3 ^ pack2(tp[po + 6], tp[po + 7]), 25) * M3;

        h0 = Long.rotateLeft(h0 ^ pack2(tp[po + 8], tp[po + 9]), 27) * M0;
        h1 = Long.rotateLeft(h1 ^ pack2(tp[po + 10], tp[po + 11]), 29) * M1;
        h2 = Long.rotateLeft(h2 ^ pack2(tp[po + 14], tp[po + 15]), 31) * M2;

        long kHi = GlyphVertexCache.mixHi(h0 ^ h2, h1 ^ h3);
        long kLo = GlyphVertexCache.mixLo(h1 + h2, h0 ^ h3);
        kHi = GlyphVertexCache.mixHi(kHi, h3);
        kLo = GlyphVertexCache.mixLo(kLo, h0);
        outKey2[0] = kHi;
        outKey2[1] = kLo;

        int slot = CACHE.lookupSlot(kHi, kLo, STRIDE);
        if (slot < 0 || SLOT_FONT_EPOCH[slot] != fontEpoch) {
            return false;
        }
        RenderType rt = SLOT_RT[slot];
        if (rt == null) {
            return false;
        }
        VertexConsumer vc = visitor.getVertexBuilderCached(rt);
        if (!(vc instanceof IsomorphBulkBuffer bulk)) {
            return false;
        }
        int vCount = CACHE.vertexCount(slot);
        long dstPtr = bulk.isomorph$reserveBulk(vCount, DefaultVertexFormat.POSITION_TEX_LIGHTMAP_COLOR);
        if (dstPtr == 0L) {
            return false;
        }
        long srcPtr = SLAB_BASE + CACHE.offsetBytes(slot);
        long byteLen = (long) vCount * STRIDE;
        MemoryUtil.memCopy(srcPtr, dstPtr, byteLen);
        if (lightCoords == CACHE.baseLight(slot)) {
            CACHE.recordExactBlit();
            return true;
        }
        CACHE.recordDeltaBlit();
        long p = dstPtr + LIGHT_OFFSET;
        long end = dstPtr + byteLen;
        for (; p < end; p += STRIDE) {
            MemoryUtil.memPutInt(p, lightCoords);
        }
        return true;
    }

    public static void captureAndStore(
            Font.PreparedText prepared,
            IsomorphSubmitArena.ReusableGlyphVisitor visitor,
            long keyHi,
            long keyLo,
            int lightCoords) {
        if (keyHi == 0L && keyLo == 0L) {
            prepared.visit(visitor);
            return;
        }
        visitor.beginCapture();
        try {
            prepared.visit(visitor);
        } finally {
            visitor.endCapture();
        }
        if (visitor.captureMultiRt || visitor.captureBulk == null || visitor.captureSingleRt == null) {
            return;
        }
        IsomorphBulkBuffer bulk = visitor.captureBulk;
        bulk.isomorph$flushPendingVertex();
        long ptrAfter = bulk.isomorph$bufferPointer();
        long offAfter = bulk.isomorph$writeOffset();
        int written = bulk.isomorph$vertexCount() - visitor.captureVertsBefore;
        long bytesWritten = offAfter - visitor.captureOffBefore;
        if (ptrAfter == visitor.capturePtrBefore && written > 0
                && bytesWritten == (long) written * STRIDE) {
            int newSlot = CACHE.allocateSlot(keyHi, keyLo, STRIDE, written, 0.0f, 0.0f, lightCoords);
            if (newSlot >= 0) {
                MemoryUtil.memCopy(
                        visitor.capturePtrBefore + visitor.captureOffBefore,
                        SLAB_BASE + CACHE.offsetBytes(newSlot),
                        bytesWritten);
                SLOT_RT[newSlot] = visitor.captureSingleRt;
                SLOT_FONT_EPOCH[newSlot] = IsomorphClient.fontReloadEpoch;
            }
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
}
