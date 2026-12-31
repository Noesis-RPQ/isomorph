package dev.isomorph.core.l1;

import dev.isomorph.core.l0.SimdCaps;
import java.util.Arrays;

public final class SpatialShadowCache {
    public static final float SKIP = -1.0f;

    private final int mask;
    private final long[] keys;
    private final Object[] shapes;
    private final float[] halfBrightness;
    private final int[] epochs;
    private int epoch = 1;

    private int minSx = Integer.MAX_VALUE, maxSx = Integer.MIN_VALUE;
    private int minSy = Integer.MAX_VALUE, maxSy = Integer.MIN_VALUE;
    private int minSz = Integer.MAX_VALUE, maxSz = Integer.MIN_VALUE;

    private long hits;
    private long misses;

    public SpatialShadowCache(int capacityPow2) {
        if (!SimdCaps.isPowerOfTwo(capacityPow2) || capacityPow2 < 64) {
            throw new IllegalArgumentException("capacityPow2 must be power-of-two >= 64: " + capacityPow2);
        }
        this.mask = capacityPow2 - 1;
        this.keys = new long[capacityPow2];
        this.shapes = new Object[capacityPow2];
        this.halfBrightness = new float[capacityPow2];
        this.epochs = new int[capacityPow2];
    }

    public void nextEpoch() {
        int next = this.epoch + 1;
        if (next == 0) {
            Arrays.fill(this.epochs, 0);
            Arrays.fill(this.shapes, null);
            next = 1;
        }
        this.epoch = next;
        this.minSx = Integer.MAX_VALUE; this.maxSx = Integer.MIN_VALUE;
        this.minSy = Integer.MAX_VALUE; this.maxSy = Integer.MIN_VALUE;
        this.minSz = Integer.MAX_VALUE; this.maxSz = Integer.MIN_VALUE;
    }

    public void invalidate() {
        Arrays.fill(this.shapes, null);
        nextEpoch();
    }

    public void invalidateSection(int sx, int sy, int sz) {
        if (this.minSx > this.maxSx) {
            return;
        }
        if (sx >= this.minSx - 1 && sx <= this.maxSx + 1
                && sy >= this.minSy - 1 && sy <= this.maxSy + 1
                && sz >= this.minSz - 1 && sz <= this.maxSz + 1) {
            nextEpoch();
        }
    }

    public void invalidateRegion(int minBx, int minBy, int minBz, int maxBx, int maxBy, int maxBz) {
        if (this.minSx > this.maxSx) {
            return;
        }
        if ((maxBx >> 4) >= this.minSx - 1 && (minBx >> 4) <= this.maxSx + 1
                && (maxBy >> 4) >= this.minSy - 1 && (minBy >> 4) <= this.maxSy + 1
                && (maxBz >> 4) >= this.minSz - 1 && (minBz >> 4) <= this.maxSz + 1) {
            nextEpoch();
        }
    }

    public int lookupSlot(int x, int y, int z) {
        long key = SpatialLightCache.packCoord(x, y, z);
        if (key == Long.MIN_VALUE) {
            misses++;
            return -1;
        }
        int s0 = SpatialLightCache.slotIndex(x, y, z, mask);
        if (epochs[s0] == epoch && keys[s0] == key) {
            hits++;
            return s0;
        }
        int s1 = s0 ^ 1;
        if (epochs[s1] == epoch && keys[s1] == key) {
            hits++;
            return s1;
        }
        misses++;
        return -1;
    }

    public Object shapeAt(int slot) {
        return shapes[slot];
    }

    public float halfBrightnessAt(int slot) {
        return halfBrightness[slot];
    }

    public void put(int x, int y, int z, Object shape, float halfBr) {
        long key = SpatialLightCache.packCoord(x, y, z);
        if (key == Long.MIN_VALUE) {
            return;
        }
        int s0 = SpatialLightCache.slotIndex(x, y, z, mask);
        int s1 = s0 ^ 1;
        int slot;
        if (epochs[s0] != epoch || keys[s0] == key) {
            slot = s0;
        } else if (epochs[s1] != epoch || keys[s1] == key) {
            slot = s1;
        } else {
            keys[s1] = keys[s0];
            shapes[s1] = shapes[s0];
            halfBrightness[s1] = halfBrightness[s0];
            epochs[s1] = epochs[s0];
            slot = s0;
        }
        keys[slot] = key;
        shapes[slot] = shape;
        halfBrightness[slot] = halfBr;
        epochs[slot] = epoch;
        int sx = x >> 4, sy = y >> 4, sz = z >> 4;
        if (sx < minSx) minSx = sx;
        if (sx > maxSx) maxSx = sx;
        if (sy < minSy) minSy = sy;
        if (sy > maxSy) maxSy = sy;
        if (sz < minSz) minSz = sz;
        if (sz > maxSz) maxSz = sz;
    }

    public long hits() { return hits; }
    public long misses() { return misses; }

    public void resetStats() {
        hits = 0;
        misses = 0;
    }
}
