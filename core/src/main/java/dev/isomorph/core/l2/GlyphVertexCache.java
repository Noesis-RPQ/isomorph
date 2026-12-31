package dev.isomorph.core.l2;

import dev.isomorph.core.l0.SimdCaps;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

public final class GlyphVertexCache {
    public static final int DEFAULT_TABLE_SLOTS = 4096;
    public static final int DEFAULT_SLAB_BYTES = 4 * 1024 * 1024;

    public static final int STRIDE_POSITION_COLOR_TEX_LIGHT = GlyphQuadEmitter.STRIDE_POSITION_COLOR_TEX_LIGHT;
    public static final int STRIDE_POSITION_TEX_COLOR = GlyphQuadEmitter.STRIDE_POSITION_TEX_COLOR;
    public static final int STRIDE_GUI_20 = GlyphQuadEmitter.STRIDE_GUI_20;

    public static final int OFF_X = 0;
    public static final int OFF_Y = 4;
    public static final int OFF_Z = 8;

    private static final int PROBE_LEN = 8;

    private final int mask;
    private final int slabCapacityBytes;
    private final ByteBuffer slab;

    private final long[] keyHis;
    private final long[] keyLos;
    private final int[] strides;
    private final int[] physOffsets;
    private final int[] vertexCounts;
    private final int[] byteLengths;
    private final long[] virtualStarts;
    private final long[] lastUsed;
    private final float[] baseXs;
    private final float[] baseYs;
    private final int[] baseLights;
    private final int[] epochs;

    private int epoch = 1;
    private int lastHitSlot = -1;
    private int writeCursor;
    private long ringHeadBytes;
    private long minValidVirtualPos;
    private long lruClock;

    private long hits;
    private long misses;
    private long evictions;
    private long ringWraps;
    private long exactBlits;
    private long translatedBlits;
    private long deltaLightBlits;

    public GlyphVertexCache() {
        this(DEFAULT_TABLE_SLOTS, DEFAULT_SLAB_BYTES);
    }

    public GlyphVertexCache(int tableSlotsPow2, int slabCapacityBytes) {
        if (!SimdCaps.isPowerOfTwo(tableSlotsPow2) || tableSlotsPow2 < 64) {
            throw new IllegalArgumentException("tableSlotsPow2 must be power-of-two >= 64: " + tableSlotsPow2);
        }
        if (slabCapacityBytes < 65536 || (slabCapacityBytes & 63) != 0) {
            throw new IllegalArgumentException("slabCapacityBytes must be 64B-aligned >= 64KB: " + slabCapacityBytes);
        }
        this.mask = tableSlotsPow2 - 1;
        this.slabCapacityBytes = slabCapacityBytes;
        this.slab = ByteBuffer.allocateDirect(slabCapacityBytes).order(ByteOrder.nativeOrder());
        this.keyHis = new long[tableSlotsPow2];
        this.keyLos = new long[tableSlotsPow2];
        this.strides = new int[tableSlotsPow2];
        this.physOffsets = new int[tableSlotsPow2];
        this.vertexCounts = new int[tableSlotsPow2];
        this.byteLengths = new int[tableSlotsPow2];
        this.virtualStarts = new long[tableSlotsPow2];
        this.lastUsed = new long[tableSlotsPow2];
        this.baseXs = new float[tableSlotsPow2];
        this.baseYs = new float[tableSlotsPow2];
        this.baseLights = new int[tableSlotsPow2];
        this.epochs = new int[tableSlotsPow2];
    }

    public static long mixHi(long hi, long v) {
        long x = (hi ^ v) * 0xBF58476D1CE4E5B9L;
        return (x ^ (x >>> 30)) + 0x9E3779B97F4A7C15L;
    }

    public static long mixLo(long lo, long v) {
        long x = (lo + v) * 0x94D049BB133111EBL;
        return Long.rotateLeft(x ^ (x >>> 27), 19) ^ 0x517CC1B727220A95L;
    }

    private int bucketBase(long keyHi, long keyLo, int stride) {
        long h = keyHi ^ Long.rotateLeft(keyLo, 29) ^ ((long) stride * 0x9E3779B97F4A7C15L);
        h ^= h >>> 33;
        return ((int) h) & mask;
    }

    public void invalidate() {
        clear();
    }

    public void clear() {
        int next = this.epoch + 1;
        if (next == 0) {
            Arrays.fill(this.epochs, 0);
            next = 1;
        }
        this.epoch = next;
        this.lastHitSlot = -1;
        this.writeCursor = 0;
        this.ringHeadBytes = 0L;
        this.minValidVirtualPos = 0L;
    }

    public boolean lookup(long keyHi, long keyLo, int stride, int[] outOffsetLen2) {
        int slot = lookupSlot(keyHi, keyLo, stride);
        if (slot < 0) {
            return false;
        }
        outOffsetLen2[0] = physOffsets[slot];
        outOffsetLen2[1] = byteLengths[slot];
        if (outOffsetLen2.length >= 3) {
            outOffsetLen2[2] = vertexCounts[slot];
        }
        return true;
    }

    public int lookupSlot(long keyHi, long keyLo, int stride) {
        final int ep = this.epoch;
        final long minValid = this.minValidVirtualPos;
        final int mru = this.lastHitSlot;
        if (mru >= 0
                && keyHis[mru] == keyHi
                && keyLos[mru] == keyLo
                && strides[mru] == stride
                && epochs[mru] == ep
                && virtualStarts[mru] >= minValid) {
            lastUsed[mru] = ++lruClock;
            hits++;
            return mru;
        }
        int base = bucketBase(keyHi, keyLo, stride);
        for (int p = 0; p < PROBE_LEN; p++) {
            int slot = (base + p) & mask;
            if (epochs[slot] == ep
                    && virtualStarts[slot] >= minValid
                    && keyHis[slot] == keyHi
                    && keyLos[slot] == keyLo
                    && strides[slot] == stride) {
                lastUsed[slot] = ++lruClock;
                this.lastHitSlot = slot;
                hits++;
                return slot;
            }
        }
        misses++;
        return -1;
    }

    public int allocateSlot(
            long keyHi, long keyLo, int stride, int vertexCount, float baseX, float baseY) {
        return allocateSlot(keyHi, keyLo, stride, vertexCount, baseX, baseY, 0);
    }

    public int allocateSlot(
            long keyHi, long keyLo, int stride, int vertexCount,
            float baseX, float baseY, int baseLight) {
        if (vertexCount <= 0 || stride < 8 || (stride & 3) != 0) {
            return -1;
        }
        long byteLenL = (long) vertexCount * stride;
        if (byteLenL > (slabCapacityBytes >>> 2)) {
            return -1;
        }
        int byteLen = (int) byteLenL;
        int alignedLen = (byteLen + 15) & ~15;

        if (ringHeadBytes > (Long.MAX_VALUE >>> 1)) {
            clear();
        }
        if (writeCursor + alignedLen > slabCapacityBytes) {
            ringHeadBytes += (slabCapacityBytes - writeCursor);
            writeCursor = 0;
            ringWraps++;
        }
        long entryVirtualStart = ringHeadBytes;
        int physOff = writeCursor;
        writeCursor += alignedLen;
        ringHeadBytes += alignedLen;
        long newMinValid = ringHeadBytes - slabCapacityBytes;
        if (newMinValid > minValidVirtualPos) {
            minValidVirtualPos = newMinValid;
            if (lastHitSlot >= 0 && virtualStarts[lastHitSlot] < newMinValid) {
                lastHitSlot = -1;
            }
        }

        int base = bucketBase(keyHi, keyLo, stride);
        int ep = this.epoch;
        long minValid = this.minValidVirtualPos;

        int chosen = -1;
        int lruSlot = base;
        long lruMin = Long.MAX_VALUE;
        for (int p = 0; p < PROBE_LEN; p++) {
            int slot = (base + p) & mask;
            boolean live = epochs[slot] == ep && virtualStarts[slot] >= minValid;
            if (!live) {
                if (chosen < 0) {
                    chosen = slot;
                }
            } else if (keyHis[slot] == keyHi && keyLos[slot] == keyLo && strides[slot] == stride) {
                chosen = slot;
                break;
            } else if (lastUsed[slot] < lruMin) {
                lruMin = lastUsed[slot];
                lruSlot = slot;
            }
        }
        if (chosen < 0) {
            chosen = lruSlot;
            evictions++;
        }
        if (chosen == lastHitSlot) {
            lastHitSlot = -1;
        }

        keyHis[chosen] = keyHi;
        keyLos[chosen] = keyLo;
        strides[chosen] = stride;
        physOffsets[chosen] = physOff;
        vertexCounts[chosen] = vertexCount;
        byteLengths[chosen] = byteLen;
        virtualStarts[chosen] = entryVirtualStart;
        lastUsed[chosen] = ++lruClock;
        baseXs[chosen] = baseX;
        baseYs[chosen] = baseY;
        baseLights[chosen] = baseLight;
        epochs[chosen] = ep;
        return chosen;
    }

    public int put(long keyHi, long keyLo, int stride, int vertexCount, ByteBuffer src, int srcPos) {
        return put(keyHi, keyLo, stride, vertexCount, 0.0f, 0.0f, src, srcPos);
    }

    public int put(
            long keyHi, long keyLo, int stride, int vertexCount,
            float baseX, float baseY, ByteBuffer src, int srcPos) {
        int slot = allocateSlot(keyHi, keyLo, stride, vertexCount, baseX, baseY);
        if (slot < 0) {
            return -1;
        }
        int off = physOffsets[slot];
        slab.put(off, src, srcPos, byteLengths[slot]);
        return off;
    }

    public void copyTo(int offsetBytes, int byteLength, ByteBuffer dst, int dstPos) {
        dst.put(dstPos, slab, offsetBytes, byteLength);
        exactBlits++;
    }

    public void copyTranslated2D(
            int offsetBytes, int vertexCount, int stride,
            float dx, float dy, ByteBuffer dst, int dstPos) {
        int byteLen = vertexCount * stride;
        dst.put(dstPos, slab, offsetBytes, byteLen);
        if (dx == 0.0f && dy == 0.0f) {
            exactBlits++;
            return;
        }
        translatedBlits++;
        if (stride == STRIDE_POSITION_COLOR_TEX_LIGHT) {
            translate2D28(slab, offsetBytes, dst, dstPos, vertexCount, dx, dy);
        } else if (stride == STRIDE_POSITION_TEX_COLOR) {
            translate2D24(slab, offsetBytes, dst, dstPos, vertexCount, dx, dy);
        } else if (stride == STRIDE_GUI_20) {
            translate2D20(slab, offsetBytes, dst, dstPos, vertexCount, dx, dy);
        } else {
            translate2DGeneric(slab, offsetBytes, dst, dstPos, vertexCount, stride, dx, dy);
        }
    }

    public void copyTranslated2D(
            int offsetBytes, int vertexCount, int stride,
            float dx, float dy, float dz, ByteBuffer dst, int dstPos) {
        if (dz == 0.0f) {
            copyTranslated2D(offsetBytes, vertexCount, stride, dx, dy, dst, dstPos);
            return;
        }
        int byteLen = vertexCount * stride;
        dst.put(dstPos, slab, offsetBytes, byteLen);
        translatedBlits++;
        int s = offsetBytes;
        int p = dstPos;
        ByteBuffer src = slab;
        for (int v = 0; v < vertexCount; v++, s += stride, p += stride) {
            dst.putFloat(p + OFF_X, src.getFloat(s + OFF_X) + dx);
            dst.putFloat(p + OFF_Y, src.getFloat(s + OFF_Y) + dy);
            dst.putFloat(p + OFF_Z, src.getFloat(s + OFF_Z) + dz);
        }
    }

    private static void translate2D28(
            ByteBuffer src, int s, ByteBuffer dst, int p, int vertexCount, float dx, float dy) {
        for (int v = 0; v < vertexCount; v++, s += 28, p += 28) {
            dst.putFloat(p,     src.getFloat(s)     + dx);
            dst.putFloat(p + 4, src.getFloat(s + 4) + dy);
        }
    }

    private static void translate2D24(
            ByteBuffer src, int s, ByteBuffer dst, int p, int vertexCount, float dx, float dy) {
        for (int v = 0; v < vertexCount; v++, s += 24, p += 24) {
            dst.putFloat(p,     src.getFloat(s)     + dx);
            dst.putFloat(p + 4, src.getFloat(s + 4) + dy);
        }
    }

    private static void translate2D20(
            ByteBuffer src, int s, ByteBuffer dst, int p, int vertexCount, float dx, float dy) {
        for (int v = 0; v < vertexCount; v++, s += 20, p += 20) {
            dst.putFloat(p,     src.getFloat(s)     + dx);
            dst.putFloat(p + 4, src.getFloat(s + 4) + dy);
        }
    }

    private static void translate2DGeneric(
            ByteBuffer src, int s, ByteBuffer dst, int p, int vertexCount, int stride, float dx, float dy) {
        for (int v = 0; v < vertexCount; v++, s += stride, p += stride) {
            dst.putFloat(p,     src.getFloat(s)     + dx);
            dst.putFloat(p + 4, src.getFloat(s + 4) + dy);
        }
    }

    public boolean isSlotLive(int slot) {
        return slot >= 0 && slot <= mask
                && epochs[slot] == epoch
                && virtualStarts[slot] >= minValidVirtualPos;
    }

    public ByteBuffer slabBuffer() { return slab; }
    public int offsetBytes(int slot) { return physOffsets[slot]; }
    public int vertexCount(int slot) { return vertexCounts[slot]; }
    public int byteLength(int slot) { return byteLengths[slot]; }
    public int stride(int slot) { return strides[slot]; }
    public float baseX(int slot) { return baseXs[slot]; }
    public float baseY(int slot) { return baseYs[slot]; }
    public int baseLight(int slot) { return baseLights[slot]; }
    public int lastHitSlot() { return lastHitSlot; }
    public int slabCapacityBytes() { return slabCapacityBytes; }
    public long ringBytesWritten() { return ringHeadBytes; }
    public long ringWraps() { return ringWraps; }
    public long hits() { return hits; }
    public long misses() { return misses; }
    public long evictions() { return evictions; }
    public long exactBlits() { return exactBlits; }
    public long translatedBlits() { return translatedBlits; }
    public long deltaLightBlits() { return deltaLightBlits; }

    public void recordExactBlit() { exactBlits++; }

    public void recordDeltaBlit() {
        translatedBlits++;
        deltaLightBlits++;
    }

    public void resetStats() {
        hits = 0;
        misses = 0;
        evictions = 0;
        ringWraps = 0;
        exactBlits = 0;
        translatedBlits = 0;
        deltaLightBlits = 0;
    }
}
