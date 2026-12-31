package dev.isomorph.core.l2;

import dev.isomorph.core.l0.SimdCaps;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

public final class ModelVertexCache {
    public static final int VERTEX_STRIDE = 36;
    public static final int VERTEX_BYTES = 36;
    public static final int STRIDE_NEW_ENTITY_36 = 36;
    public static final int STRIDE_BLOCK_32 = 32;

    public static final int OFF_X = 0;
    public static final int OFF_Y = 4;
    public static final int OFF_Z = 8;
    public static final int OFF_LIGHT = 28;
    public static final int OFF_LIGHT_36 = 28;
    public static final int OFF_LIGHT_32 = 24;

    private static final int PROBE_LEN = 4;
    private static final boolean LITTLE_ENDIAN = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN;
    private static final VarHandle FLOAT_NATIVE_ARRAY =
            MethodHandles.byteArrayViewVarHandle(float[].class, ByteOrder.nativeOrder());
    private static final VarHandle INT_NATIVE_ARRAY =
            MethodHandles.byteArrayViewVarHandle(int[].class, ByteOrder.nativeOrder());

    private final int mask;
    private final int slabCapacityBytes;
    private final int defaultStride;
    private final int defaultLightOffset;
    private final ByteBuffer slab;

    private final long[] lookupMeta;

    private final long[] boneAndStride;
    private final float[] baseTx;
    private final float[] baseTy;
    private final float[] baseTz;
    private final int[] baseLights;
    private final int[] slabOffsets;
    private final int[] vertexCounts;
    private final byte[] entryLightOffsets;

    private int epoch = 1;
    private int lastHitSlot = -1;
    private int slabWritePos;
    private int evictCursor;

    private long exactHits;
    private long deltaHits;
    private long misses;

    public ModelVertexCache(int tableSlotsPow2, int slabCapacityBytes) {
        this(tableSlotsPow2, slabCapacityBytes, VERTEX_STRIDE, OFF_LIGHT);
    }

    public ModelVertexCache(int tableSlotsPow2, int slabCapacityBytes, int defaultVertexStride) {
        this(tableSlotsPow2, slabCapacityBytes, defaultVertexStride, inferLightOffset(defaultVertexStride));
    }

    public ModelVertexCache(
            int tableSlotsPow2, int slabCapacityBytes, int defaultVertexStride, int defaultLightOffset) {
        if (!SimdCaps.isPowerOfTwo(tableSlotsPow2) || tableSlotsPow2 < 64 || tableSlotsPow2 > (1 << 28)) {
            throw new IllegalArgumentException("tableSlotsPow2 must be power-of-two in [64..2^28]: " + tableSlotsPow2);
        }
        if (slabCapacityBytes < 65536 || (slabCapacityBytes & 63) != 0) {
            throw new IllegalArgumentException("slabCapacityBytes must be 64B-aligned >= 64KB");
        }
        validateStrideAndLight(defaultVertexStride, defaultLightOffset);
        this.mask = tableSlotsPow2 - 1;
        this.slabCapacityBytes = slabCapacityBytes;
        this.defaultStride = defaultVertexStride;
        this.defaultLightOffset = defaultLightOffset;
        this.slab = ByteBuffer.allocateDirect(slabCapacityBytes).order(ByteOrder.nativeOrder());
        this.lookupMeta = new long[tableSlotsPow2 << 2];
        this.boneAndStride = new long[tableSlotsPow2];
        this.baseTx = new float[tableSlotsPow2];
        this.baseTy = new float[tableSlotsPow2];
        this.baseTz = new float[tableSlotsPow2];
        this.baseLights = new int[tableSlotsPow2];
        this.slabOffsets = new int[tableSlotsPow2];
        this.vertexCounts = new int[tableSlotsPow2];
        this.entryLightOffsets = new byte[tableSlotsPow2];
    }

    public static int inferLightOffset(int vertexStride) {
        if (vertexStride == STRIDE_NEW_ENTITY_36) return OFF_LIGHT_36;
        if (vertexStride == STRIDE_BLOCK_32) return OFF_LIGHT_32;
        return -1;
    }

    private static void validateStrideAndLight(int stride, int lightOff) {
        if (stride < 12 || (stride & 3) != 0 || stride > 124) {
            throw new IllegalArgumentException("vertexStride must be 4B-aligned in [12..124]: " + stride);
        }
        if (lightOff != -1 && (lightOff < 12 || (lightOff & 3) != 0 || lightOff + 4 > stride)) {
            throw new IllegalArgumentException(
                    "lightOffset must be -1 or 4B-aligned in [12..stride-4]: " + lightOff + " (stride=" + stride + ")");
        }
    }

    public static long mixA(long h, long v) {
        long x = (h ^ v) * 0xBF58476D1CE4E5B9L;
        return (x ^ (x >>> 31)) + 0x9E3779B97F4A7C15L;
    }

    public static long mixB(long h, long v) {
        long x = (h + v) * 0x94D049BB133111EBL;
        return Long.rotateLeft(x ^ (x >>> 29), 17) ^ 0x517CC1B727220A95L;
    }

    private int bucketBase(long kA, long kB, int stride) {
        long h = kA ^ Long.rotateLeft(kB, 23) ^ ((long) stride * 0x9E3779B97F4A7C15L);
        return ((int) (h ^ (h >>> 32))) & mask;
    }

    public void clear() {
        int next = this.epoch + 1;
        if (next == 0) {
            Arrays.fill(this.lookupMeta, 0L);
            next = 1;
        }
        this.epoch = next;
        this.lastHitSlot = -1;
        this.slabWritePos = 0;
    }

    public void invalidate() {
        clear();
    }

    public boolean invalidateSlot(int slot) {
        if (slot < 0 || slot > mask) {
            return false;
        }
        int mb = slot << 2;
        if ((int) (lookupMeta[mb + 2] >>> 32) != epoch) {
            return false;
        }
        lookupMeta[mb + 2] = 0L;
        if (lastHitSlot == slot) {
            lastHitSlot = -1;
        }
        return true;
    }

    public int lookup(long kA, long kB, int modelId, int boneCount, int overlay, int color) {
        return lookup(kA, kB, modelId, boneCount, overlay, color, defaultStride, true);
    }

    public int lookup(
            long kA, long kB, int modelId, int boneCount, int overlay, int color, boolean countMiss) {
        return lookup(kA, kB, modelId, boneCount, overlay, color, defaultStride, countMiss);
    }

    public int lookup(
            long kA, long kB, int modelId, int boneCount, int overlay, int color, int vertexStride) {
        return lookup(kA, kB, modelId, boneCount, overlay, color, vertexStride, true);
    }

    public int lookup(
            long kA, long kB, int modelId, int boneCount, int overlay, int color,
            int vertexStride, boolean countMiss) {
        final int ep = this.epoch;
        final long epModel = ((long) ep << 32) | (modelId & 0xFFFFFFFFL);
        final long ovColor = ((long) overlay << 32) | (color & 0xFFFFFFFFL);
        final long boneStride = ((long) boneCount << 32) | (vertexStride & 0xFFFFFFFFL);
        final long[] meta = this.lookupMeta;

        final int mru = this.lastHitSlot;
        if (mru >= 0) {
            int mb = mru << 2;
            if (meta[mb + 2] == epModel
                    && meta[mb] == kA
                    && meta[mb + 1] == kB
                    && meta[mb + 3] == ovColor
                    && boneAndStride[mru] == boneStride) {
                return mru;
            }
        }

        int base = bucketBase(kA, kB, vertexStride);
        int m = this.mask;
        for (int p = 0; p < PROBE_LEN; p++) {
            int slot = (base + p) & m;
            int mb = slot << 2;
            if (meta[mb + 2] == epModel
                    && meta[mb] == kA
                    && meta[mb + 1] == kB
                    && meta[mb + 3] == ovColor
                    && boneAndStride[slot] == boneStride) {
                this.lastHitSlot = slot;
                return slot;
            }
        }
        if (countMiss) {
            misses++;
        }
        return -1;
    }

    public int allocateSlot(
            long kA, long kB, int modelId, int boneCount, int overlay, int color,
            float tx, float ty, float tz, int light, int vertexCount) {
        return allocateSlot(
                kA, kB, modelId, boneCount, overlay, color,
                tx, ty, tz, light, vertexCount, defaultStride, defaultLightOffset);
    }

    public int allocateSlot(
            long kA, long kB, int modelId, int boneCount, int overlay, int color,
            float tx, float ty, float tz, int light, int vertexCount, int vertexStride) {
        return allocateSlot(
                kA, kB, modelId, boneCount, overlay, color,
                tx, ty, tz, light, vertexCount, vertexStride, inferLightOffset(vertexStride));
    }

    public int allocateSlot(
            long kA, long kB, int modelId, int boneCount, int overlay, int color,
            float tx, float ty, float tz, int light, int vertexCount,
            int vertexStride, int lightOffset) {
        if (vertexCount <= 0) {
            return -1;
        }
        validateStrideAndLight(vertexStride, lightOffset);
        long byteLenL = (long) vertexCount * vertexStride;
        if (byteLenL > (slabCapacityBytes >>> 2)) {
            return -1;
        }
        int byteLen = (int) byteLenL;

        int alignedLen = (byteLen + 15) & ~15;
        if (slabWritePos + alignedLen > slabCapacityBytes) {
            clear();
        }
        int offset = slabWritePos;
        slabWritePos += alignedLen;

        int base = bucketBase(kA, kB, vertexStride);
        int ep = this.epoch;
        long epModel = ((long) ep << 32) | (modelId & 0xFFFFFFFFL);
        long ovColor = ((long) overlay << 32) | (color & 0xFFFFFFFFL);
        long boneStride = ((long) boneCount << 32) | (vertexStride & 0xFFFFFFFFL);
        long[] meta = this.lookupMeta;
        int chosen = -1;
        for (int p = 0; p < PROBE_LEN; p++) {
            int slot = (base + p) & mask;
            int mb = slot << 2;
            long m2 = meta[mb + 2];
            if ((int) (m2 >>> 32) != ep) {
                if (chosen < 0) chosen = slot;
            } else if (m2 == epModel
                    && meta[mb] == kA
                    && meta[mb + 1] == kB
                    && meta[mb + 3] == ovColor
                    && boneAndStride[slot] == boneStride) {
                chosen = slot;
                break;
            }
        }
        if (chosen < 0) {
            chosen = (base + (evictCursor++ & (PROBE_LEN - 1))) & mask;
        }

        int cb = chosen << 2;
        meta[cb] = kA;
        meta[cb + 1] = kB;
        meta[cb + 2] = epModel;
        meta[cb + 3] = ovColor;
        boneAndStride[chosen] = boneStride;
        baseTx[chosen] = tx;
        baseTy[chosen] = ty;
        baseTz[chosen] = tz;
        baseLights[chosen] = light;
        slabOffsets[chosen] = offset;
        vertexCounts[chosen] = vertexCount;
        entryLightOffsets[chosen] = (byte) lightOffset;
        this.lastHitSlot = chosen;
        return chosen;
    }

    public void putVertices(int slot, ByteBuffer src, int srcOffset) {
        int byteLen = vertexCounts[slot] * (int) boneAndStride[slot];
        slab.put(slabOffsets[slot], src, srcOffset, byteLen);
    }

    public void putVertices(int slot, byte[] src, int srcOffset) {
        int byteLen = vertexCounts[slot] * (int) boneAndStride[slot];
        slab.put(slabOffsets[slot], src, srcOffset, byteLen);
    }

    public void putVertices(int slot, long[] src, int srcLongOffset) {
        int byteLen = vertexCounts[slot] * (int) boneAndStride[slot];
        if ((byteLen & 7) != 0) {
            throw new IllegalArgumentException("byteLen must be 8-byte aligned for long[] upload: " + byteLen);
        }
        int off = slabOffsets[slot];
        int longs = byteLen >>> 3;
        for (int i = 0; i < longs; i++) {
            slab.putLong(off + (i << 3), src[srcLongOffset + i]);
        }
    }

    public void blitToByteBuffer(
            int slot, float tx, float ty, float tz, int light, ByteBuffer dst, int dstOffset) {
        int off = slabOffsets[slot];
        int vCount = vertexCounts[slot];
        int stride = (int) boneAndStride[slot];
        int lightOff = entryLightOffsets[slot];
        int byteLen = vCount * stride;
        dst.put(dstOffset, slab, off, byteLen);

        float dx = tx - baseTx[slot];
        float dy = ty - baseTy[slot];
        float dz = tz - baseTz[slot];
        boolean patchLight = (lightOff >= 0 && light != baseLights[slot]);
        if (dx == 0.0f && dy == 0.0f && dz == 0.0f && !patchLight) {
            exactHits++;
            return;
        }
        deltaHits++;
        if (stride == STRIDE_NEW_ENTITY_36) {
            patchByteBufferConstStride(slab, off, dst, dstOffset, vCount, STRIDE_NEW_ENTITY_36, lightOff, dx, dy, dz, light, patchLight);
        } else if (stride == STRIDE_BLOCK_32) {
            patchByteBufferConstStride(slab, off, dst, dstOffset, vCount, STRIDE_BLOCK_32, lightOff, dx, dy, dz, light, patchLight);
        } else {
            patchByteBufferConstStride(slab, off, dst, dstOffset, vCount, stride, lightOff, dx, dy, dz, light, patchLight);
        }
    }

    private static void patchByteBufferConstStride(
            ByteBuffer srcSlab, int srcOffset, ByteBuffer dst, int dstOffset,
            int vCount, int stride, int lightOff,
            float dx, float dy, float dz, int light, boolean patchLight) {
        int s = srcOffset;
        int p = dstOffset;

        if (patchLight) {
            for (int v = 0; v < vCount; v++, s += stride, p += stride) {
                dst.putFloat(p + OFF_X, srcSlab.getFloat(s + OFF_X) + dx);
                dst.putFloat(p + OFF_Y, srcSlab.getFloat(s + OFF_Y) + dy);
                dst.putFloat(p + OFF_Z, srcSlab.getFloat(s + OFF_Z) + dz);
                dst.putInt(p + lightOff, light);
            }
        } else {
            for (int v = 0; v < vCount; v++, s += stride, p += stride) {
                dst.putFloat(p + OFF_X, srcSlab.getFloat(s + OFF_X) + dx);
                dst.putFloat(p + OFF_Y, srcSlab.getFloat(s + OFF_Y) + dy);
                dst.putFloat(p + OFF_Z, srcSlab.getFloat(s + OFF_Z) + dz);
            }
        }
    }

    public int blitBatchToByteBuffer(
            int[] slots, float[] tx, float[] ty, float[] tz, int[] lights, int count,
            ByteBuffer dst, int dstOffset) {
        int cursor = dstOffset;
        for (int i = 0; i < count; i++) {
            int slot = slots[i];
            blitToByteBuffer(slot, tx[i], ty[i], tz[i], lights[i], dst, cursor);
            cursor += vertexCounts[slot] * (int) boneAndStride[slot];
        }
        return cursor - dstOffset;
    }

    public int blitToByteArray(
            int slot, float tx, float ty, float tz, int light, byte[] dst, int dstOffset) {
        int off = slabOffsets[slot];
        int vCount = vertexCounts[slot];
        int stride = (int) boneAndStride[slot];
        int lightOff = entryLightOffsets[slot];
        int byteLen = vCount * stride;
        slab.get(off, dst, dstOffset, byteLen);

        float dx = tx - baseTx[slot];
        float dy = ty - baseTy[slot];
        float dz = tz - baseTz[slot];
        boolean patchLight = (lightOff >= 0 && light != baseLights[slot]);
        if (dx == 0.0f && dy == 0.0f && dz == 0.0f && !patchLight) {
            exactHits++;
            return byteLen;
        }
        deltaHits++;
        int p = dstOffset;
        if (patchLight) {
            for (int v = 0; v < vCount; v++, p += stride) {
                FLOAT_NATIVE_ARRAY.set(dst, p + OFF_X, (float) FLOAT_NATIVE_ARRAY.get(dst, p + OFF_X) + dx);
                FLOAT_NATIVE_ARRAY.set(dst, p + OFF_Y, (float) FLOAT_NATIVE_ARRAY.get(dst, p + OFF_Y) + dy);
                FLOAT_NATIVE_ARRAY.set(dst, p + OFF_Z, (float) FLOAT_NATIVE_ARRAY.get(dst, p + OFF_Z) + dz);
                INT_NATIVE_ARRAY.set(dst, p + lightOff, light);
            }
        } else {
            for (int v = 0; v < vCount; v++, p += stride) {
                FLOAT_NATIVE_ARRAY.set(dst, p + OFF_X, (float) FLOAT_NATIVE_ARRAY.get(dst, p + OFF_X) + dx);
                FLOAT_NATIVE_ARRAY.set(dst, p + OFF_Y, (float) FLOAT_NATIVE_ARRAY.get(dst, p + OFF_Y) + dy);
                FLOAT_NATIVE_ARRAY.set(dst, p + OFF_Z, (float) FLOAT_NATIVE_ARRAY.get(dst, p + OFF_Z) + dz);
            }
        }
        return byteLen;
    }

    public int blitBatchToByteArray(
            int[] slots, float[] tx, float[] ty, float[] tz, int[] lights, int count,
            byte[] dst, int dstOffset) {
        int cursor = dstOffset;
        for (int i = 0; i < count; i++) {
            cursor += blitToByteArray(slots[i], tx[i], ty[i], tz[i], lights[i], dst, cursor);
        }
        return cursor - dstOffset;
    }

    public int blitToLongArray(
            int slot, float tx, float ty, float tz, int light, long[] dst, int dstLongOffset) {
        int off = slabOffsets[slot];
        int vCount = vertexCounts[slot];
        int stride = (int) boneAndStride[slot];
        int lightOff = entryLightOffsets[slot];
        int byteLen = vCount * stride;
        if ((byteLen & 7) != 0) {
            throw new IllegalArgumentException("byteLen must be 8-byte aligned for long[] blit: " + byteLen);
        }
        int longCount = byteLen >>> 3;
        for (int i = 0; i < longCount; i++) {
            dst[dstLongOffset + i] = slab.getLong(off + (i << 3));
        }

        float dx = tx - baseTx[slot];
        float dy = ty - baseTy[slot];
        float dz = tz - baseTz[slot];
        boolean patchLight = (lightOff >= 0 && light != baseLights[slot]);
        if (dx == 0.0f && dy == 0.0f && dz == 0.0f && !patchLight) {
            exactHits++;
            return longCount;
        }
        deltaHits++;
        int p = 0;
        if (patchLight) {
            for (int v = 0; v < vCount; v++, p += stride) {
                addFloatInLongs(dst, dstLongOffset, p + OFF_X, dx);
                addFloatInLongs(dst, dstLongOffset, p + OFF_Y, dy);
                addFloatInLongs(dst, dstLongOffset, p + OFF_Z, dz);
                putIntInLongs(dst, dstLongOffset, p + lightOff, light);
            }
        } else {
            for (int v = 0; v < vCount; v++, p += stride) {
                addFloatInLongs(dst, dstLongOffset, p + OFF_X, dx);
                addFloatInLongs(dst, dstLongOffset, p + OFF_Y, dy);
                addFloatInLongs(dst, dstLongOffset, p + OFF_Z, dz);
            }
        }
        return longCount;
    }

    private static void addFloatInLongs(long[] dst, int baseLong, int byteOff, float delta) {
        int bits = getIntInLongs(dst, baseLong, byteOff);
        float updated = Float.intBitsToFloat(bits) + delta;
        putIntInLongs(dst, baseLong, byteOff, Float.floatToRawIntBits(updated));
    }

    private static int getIntInLongs(long[] dst, int baseLong, int byteOff) {
        long w = dst[baseLong + (byteOff >>> 3)];
        boolean upper = ((byteOff & 4) != 0) == LITTLE_ENDIAN;
        return upper ? (int) (w >>> 32) : (int) w;
    }

    private static void putIntInLongs(long[] dst, int baseLong, int byteOff, int val) {
        int idx = baseLong + (byteOff >>> 3);
        long w = dst[idx];
        boolean upper = ((byteOff & 4) != 0) == LITTLE_ENDIAN;
        if (upper) {
            dst[idx] = (w & 0x00000000FFFFFFFFL) | ((long) val << 32);
        } else {
            dst[idx] = (w & 0xFFFFFFFF00000000L) | (val & 0xFFFFFFFFL);
        }
    }

    public ByteBuffer slabBuffer() { return slab; }
    public int slabOffset(int slot) { return slabOffsets[slot]; }
    public int vertexCount(int slot) { return vertexCounts[slot]; }
    public int vertexStride(int slot) { return (int) boneAndStride[slot]; }
    public int lightOffset(int slot) { return entryLightOffsets[slot]; }
    public int byteLength(int slot) { return vertexCounts[slot] * (int) boneAndStride[slot]; }
    public int defaultStride() { return defaultStride; }
    public int slabCapacityBytes() { return slabCapacityBytes; }
    public int slabUsedBytes() { return slabWritePos; }
    public float baseTx(int slot) { return baseTx[slot]; }
    public float baseTy(int slot) { return baseTy[slot]; }
    public float baseTz(int slot) { return baseTz[slot]; }
    public int baseLight(int slot) { return baseLights[slot]; }

    public void recordExactHit() { exactHits++; }
    public void recordDeltaHit() { deltaHits++; }

    public long exactHits() { return exactHits; }
    public long deltaHits() { return deltaHits; }
    public long hits() { return exactHits + deltaHits; }
    public long misses() { return misses; }

    public void resetStats() {
        exactHits = 0;
        deltaHits = 0;
        misses = 0;
    }
}
