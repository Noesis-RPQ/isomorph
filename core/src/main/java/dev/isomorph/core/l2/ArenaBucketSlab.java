package dev.isomorph.core.l2;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

public final class ArenaBucketSlab {
    private static final int MIN_SLAB_BYTES = 65_536;
    private static final int MAX_BUCKETS_CAP = 1 << 28;

    private final int capacity;
    private final int mask;
    private final int slabBytes;
    private final ByteBuffer slab;

    private final long[] meta;
    private final int[] offsets;
    private final int[] vertexCounts;
    private final int[] byteLengths;
    private final int[] strides;

    private long gen = 1L;
    private int slabUsedBytes;
    private int slotCount;
    private int lastHitSlot = -1;
    private int evictCursor;

    private long hits;
    private long misses;
    private long replayedItems;
    private long replayedBytes;

    public ArenaBucketSlab(int maxBuckets, int slabBytes) {
        if (maxBuckets <= 0 || maxBuckets > MAX_BUCKETS_CAP) {
            throw new IllegalArgumentException(
                    "maxBuckets must be in [1.." + MAX_BUCKETS_CAP + "]: " + maxBuckets);
        }
        if (slabBytes < MIN_SLAB_BYTES) {
            throw new IllegalArgumentException(
                    "slabBytes must be >= " + MIN_SLAB_BYTES + ": " + slabBytes);
        }
        int cap = 1;
        while (cap < maxBuckets) {
            cap <<= 1;
        }
        this.capacity = cap;
        this.mask = cap - 1;
        this.slabBytes = slabBytes;
        this.slab = ByteBuffer.allocateDirect(slabBytes).order(ByteOrder.nativeOrder());
        this.meta = new long[cap << 2];
        this.offsets = new int[cap];
        this.vertexCounts = new int[cap];
        this.byteLengths = new int[cap];
        this.strides = new int[cap];
    }

    public static long mixHi(long a, long b) {
        long x = (a ^ b) * 0xBF58476D1CE4E5B9L;
        return (x ^ (x >>> 30)) + 0x9E3779B97F4A7C15L;
    }

    public static long mixLo(long a, long b) {
        long x = (a + b) * 0x94D049BB133111EBL;
        return Long.rotateLeft(x ^ (x >>> 27), 19) ^ 0x517CC1B727220A95L;
    }

    private int bucketBase(long keyHi, long keyLo, long itemEpoch) {
        long h = keyHi ^ Long.rotateLeft(keyLo, 29) ^ (itemEpoch * 0x9E3779B97F4A7C15L);
        h ^= h >>> 33;
        return ((int) h) & this.mask;
    }

    private static long packItemEpoch(int itemCount, int epoch) {
        return ((long) epoch << 32) | (itemCount & 0xFFFFFFFFL);
    }

    public ByteBuffer slabBuffer() {
        return this.slab;
    }

    public int capacity() {
        return this.capacity;
    }

    public int slabBytes() {
        return this.slabBytes;
    }

    public int slabUsedBytes() {
        return this.slabUsedBytes;
    }

    public void reset() {
        long nextGen = this.gen + 1L;
        if (nextGen == 0L) {
            Arrays.fill(this.meta, 0L);
            nextGen = 1L;
        }
        this.gen = nextGen;
        this.slabUsedBytes = 0;
        this.slotCount = 0;
        this.lastHitSlot = -1;
        this.evictCursor = 0;
    }

    public int lookupHint(int hintSlot, long keyHi, long keyLo, int itemCount, int epoch) {
        if ((hintSlot & ~this.mask) == 0) {
            int b = hintSlot << 2;
            long[] m = this.meta;
            if (m[b] == keyHi
                    && m[b + 1] == keyLo
                    && m[b + 2] == packItemEpoch(itemCount, epoch)
                    && m[b + 3] == this.gen) {
                return hintSlot;
            }
        }
        return lookupSlot(keyHi, keyLo, itemCount, epoch);
    }

    public int lookupSlot(long keyHi, long keyLo, int itemCount, int epoch) {
        final long itemEpoch = packItemEpoch(itemCount, epoch);
        final long curGen = this.gen;
        final long[] m = this.meta;

        final int mru = this.lastHitSlot;
        if (mru >= 0) {
            int b = mru << 2;
            if (m[b] == keyHi
                    && m[b + 1] == keyLo
                    && m[b + 2] == itemEpoch
                    && m[b + 3] == curGen) {
                return mru;
            }
        }

        final int cap = this.capacity;
        final int msk = this.mask;
        int slot = bucketBase(keyHi, keyLo, itemEpoch);
        for (int p = 0; p < cap; p++) {
            int b = slot << 2;
            if (m[b + 3] != curGen) {
                this.misses++;
                return -1;
            }
            if (m[b] == keyHi && m[b + 1] == keyLo && m[b + 2] == itemEpoch) {
                this.lastHitSlot = slot;
                return slot;
            }
            slot = (slot + 1) & msk;
        }
        this.misses++;
        return -1;
    }

    public int allocateSlot(
            long keyHi, long keyLo, int itemCount, int vertexCount, int stride, int epoch) {
        if (vertexCount <= 0 || stride <= 0) {
            return -1;
        }
        long rawBytesL = (long) vertexCount * (long) stride;
        if (rawBytesL > this.slabBytes) {
            return -1;
        }
        int rawBytes = (int) rawBytesL;
        long alignedBytesL = (rawBytesL + 63L) & ~63L;
        if ((long) this.slabUsedBytes + rawBytesL > this.slabBytes) {
            reset();
        }
        int offset = this.slabUsedBytes;
        long nextUsed = (long) offset + alignedBytesL;
        this.slabUsedBytes = nextUsed > this.slabBytes ? this.slabBytes : (int) nextUsed;

        final long itemEpoch = packItemEpoch(itemCount, epoch);
        final long curGen = this.gen;
        final long[] m = this.meta;
        final int cap = this.capacity;
        final int msk = this.mask;

        int base = bucketBase(keyHi, keyLo, itemEpoch);
        int chosen = -1;
        int slot = base;
        for (int p = 0; p < cap; p++) {
            int b = slot << 2;
            if (m[b + 3] != curGen) {
                chosen = slot;
                this.slotCount++;
                break;
            }
            if (m[b] == keyHi && m[b + 1] == keyLo && m[b + 2] == itemEpoch) {
                chosen = slot;
                break;
            }
            slot = (slot + 1) & msk;
        }
        if (chosen < 0) {
            chosen = (base + (this.evictCursor++ & msk)) & msk;
        }

        int cb = chosen << 2;
        m[cb] = keyHi;
        m[cb + 1] = keyLo;
        m[cb + 2] = itemEpoch;
        m[cb + 3] = curGen;
        this.offsets[chosen] = offset;
        this.vertexCounts[chosen] = vertexCount;
        this.byteLengths[chosen] = rawBytes;
        this.strides[chosen] = stride;
        this.lastHitSlot = chosen;
        return chosen;
    }

    public int offsetBytes(int slot) {
        return this.offsets[slot];
    }

    public int vertexCount(int slot) {
        return this.vertexCounts[slot];
    }

    public int byteLength(int slot) {
        return this.byteLengths[slot];
    }

    public int itemCount(int slot) {
        return (int) this.meta[(slot << 2) + 2];
    }

    public int epoch(int slot) {
        return (int) (this.meta[(slot << 2) + 2] >>> 32);
    }

    public int stride(int slot) {
        return this.strides[slot];
    }

    public boolean isSlotValid(int slot) {
        return (slot & ~this.mask) == 0 && this.meta[(slot << 2) + 3] == this.gen;
    }

    public int lastHitSlot() {
        return this.lastHitSlot;
    }

    public long hits() {
        return this.hits;
    }

    public long misses() {
        return this.misses;
    }

    public long replayedItems() {
        return this.replayedItems;
    }

    public long replayedBytes() {
        return this.replayedBytes;
    }

    public void recordHit(int items, long bytes) {
        this.hits++;
        this.replayedItems += items;
        this.replayedBytes += bytes;
    }

    public void resetStats() {
        this.hits = 0L;
        this.misses = 0L;
        this.replayedItems = 0L;
        this.replayedBytes = 0L;
    }
}
