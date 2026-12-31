package dev.isomorph.core.l1;

import dev.isomorph.core.l0.SimdCaps;
import java.util.Arrays;

public final class SpatialLightCache {
    public static final int MISS = Integer.MIN_VALUE;

    private static final int XY_MIN = -(1 << 21);
    private static final int Y_MIN  = -(1 << 19);

    private final int mask;

    private final long[] table;
    private int epoch = 1;

    private int lastX;
    private int lastY;
    private int lastZ;
    private int lastVal;
    private int lastEpoch;

    private int minSx = Integer.MAX_VALUE, maxSx = Integer.MIN_VALUE;
    private int minSy = Integer.MAX_VALUE, maxSy = Integer.MIN_VALUE;
    private int minSz = Integer.MAX_VALUE, maxSz = Integer.MIN_VALUE;

    private long hits;
    private long misses;

    public SpatialLightCache(int capacityPow2) {
        if (!SimdCaps.isPowerOfTwo(capacityPow2) || capacityPow2 < 64) {
            throw new IllegalArgumentException("capacityPow2 must be power of two >= 64: " + capacityPow2);
        }
        this.mask = capacityPow2 - 1;
        this.table = new long[capacityPow2 << 1];
    }

    public void nextFrame() {
        int next = this.epoch + 1;
        if (next == 0) {
            Arrays.fill(this.table, 0L);
            this.lastEpoch = 0;
            next = 1;
        }
        this.epoch = next;
        this.minSx = Integer.MAX_VALUE; this.maxSx = Integer.MIN_VALUE;
        this.minSy = Integer.MAX_VALUE; this.maxSy = Integer.MIN_VALUE;
        this.minSz = Integer.MAX_VALUE; this.maxSz = Integer.MIN_VALUE;
    }

    public void invalidate() {
        nextFrame();
    }

    public void invalidateSection(int sx, int sy, int sz) {
        if (this.minSx > this.maxSx) {
            return;
        }
        if (sx >= this.minSx - 1 && sx <= this.maxSx + 1
                && sy >= this.minSy - 1 && sy <= this.maxSy + 1
                && sz >= this.minSz - 1 && sz <= this.maxSz + 1) {
            nextFrame();
        }
    }

    public void invalidateRegion(int minBx, int minBy, int minBz, int maxBx, int maxBy, int maxBz) {
        if (this.minSx > this.maxSx) {
            return;
        }
        if ((maxBx >> 4) >= this.minSx - 1 && (minBx >> 4) <= this.maxSx + 1
                && (maxBy >> 4) >= this.minSy - 1 && (minBy >> 4) <= this.maxSy + 1
                && (maxBz >> 4) >= this.minSz - 1 && (minBz >> 4) <= this.maxSz + 1) {
            nextFrame();
        }
    }

    public static long packCoord(int x, int y, int z) {
        int ux = x - XY_MIN;
        int uy = y - Y_MIN;
        int uz = z - XY_MIN;
        if ((((ux | uz) >>> 22) | (uy >>> 20)) != 0) {
            return Long.MIN_VALUE;
        }
        return ((long) ux << 42) | ((long) uy << 22) | (long) uz;
    }

    public static int slotIndex(int x, int y, int z, int mask) {
        int local = (x & 15) | ((z & 15) << 4) | ((y & 15) << 8);
        int sec = ((x >> 4) * 0x9E3779B1) ^ ((y >> 4) * 0x85EBCA77) ^ ((z >> 4) * 0xC2B2AE3D);
        return (local ^ (sec ^ (sec >>> 16))) & mask;
    }

    public int get(int x, int y, int z) {
        int curEpoch = this.epoch;
        if (((x ^ this.lastX) | (y ^ this.lastY) | (z ^ this.lastZ) | (curEpoch ^ this.lastEpoch)) == 0) {
            this.hits++;
            return this.lastVal;
        }
        int ux = x - XY_MIN;
        int uy = y - Y_MIN;
        int uz = z - XY_MIN;
        if ((((ux | uz) >>> 22) | (uy >>> 20)) != 0) {
            this.misses++;
            return MISS;
        }
        long key = ((long) ux << 42) | ((long) uy << 22) | (long) uz;
        long epochU = curEpoch & 0xFFFFFFFFL;
        int o0 = slotIndex(x, y, z, this.mask) << 1;
        long[] tbl = this.table;
        int val;
        long meta = tbl[o0 + 1];
        if (((tbl[o0] ^ key) | ((meta >>> 32) ^ epochU)) == 0L) {
            val = (int) meta;
        } else {
            int o1 = o0 ^ 2;
            meta = tbl[o1 + 1];
            if (((tbl[o1] ^ key) | ((meta >>> 32) ^ epochU)) == 0L) {
                val = (int) meta;
            } else {
                this.misses++;
                return MISS;
            }
        }
        this.lastX = x;
        this.lastY = y;
        this.lastZ = z;
        this.lastVal = val;
        this.lastEpoch = curEpoch;
        this.hits++;
        return val;
    }

    public int getNoMruWrite(int x, int y, int z) {
        int ux = x - XY_MIN;
        int uy = y - Y_MIN;
        int uz = z - XY_MIN;
        if ((((ux | uz) >>> 22) | (uy >>> 20)) != 0) {
            this.misses++;
            return MISS;
        }
        long key = ((long) ux << 42) | ((long) uy << 22) | (long) uz;
        long epochU = this.epoch & 0xFFFFFFFFL;
        int o0 = slotIndex(x, y, z, this.mask) << 1;
        long[] tbl = this.table;
        long meta = tbl[o0 + 1];
        if (((tbl[o0] ^ key) | ((meta >>> 32) ^ epochU)) == 0L) {
            this.hits++;
            return (int) meta;
        }
        int o1 = o0 ^ 2;
        meta = tbl[o1 + 1];
        if (((tbl[o1] ^ key) | ((meta >>> 32) ^ epochU)) == 0L) {
            this.hits++;
            return (int) meta;
        }
        this.misses++;
        return MISS;
    }

    public int getReadOnly(int x, int y, int z) {
        int ux = x - XY_MIN;
        int uy = y - Y_MIN;
        int uz = z - XY_MIN;
        if ((((ux | uz) >>> 22) | (uy >>> 20)) != 0) {
            return MISS;
        }
        long key = ((long) ux << 42) | ((long) uy << 22) | (long) uz;
        long epochU = this.epoch & 0xFFFFFFFFL;
        int o0 = slotIndex(x, y, z, this.mask) << 1;
        long[] tbl = this.table;
        long meta = tbl[o0 + 1];
        if (((tbl[o0] ^ key) | ((meta >>> 32) ^ epochU)) == 0L) {
            return (int) meta;
        }
        int o1 = o0 ^ 2;
        meta = tbl[o1 + 1];
        if (((tbl[o1] ^ key) | ((meta >>> 32) ^ epochU)) == 0L) {
            return (int) meta;
        }
        return MISS;
    }

    public int getBatch(int[] xs, int[] ys, int[] zs, int count, int[] outValues) {
        if (count <= 0) {
            return 0;
        }
        if (count > xs.length || count > ys.length || count > zs.length || count > outValues.length) {
            throw new IndexOutOfBoundsException("count=" + count);
        }
        final long[] tbl = this.table;
        final int m = this.mask;
        final long epochU = this.epoch & 0xFFFFFFFFL;
        int localHits = 0;

        for (int i = 0; i < count; i++) {
            int x = xs[i];
            int y = ys[i];
            int z = zs[i];
            int ux = x - XY_MIN;
            int uy = y - Y_MIN;
            int uz = z - XY_MIN;
            if ((((ux | uz) >>> 22) | (uy >>> 20)) != 0) {
                outValues[i] = MISS;
                continue;
            }
            long key = ((long) ux << 42) | ((long) uy << 22) | (long) uz;
            int o0 = slotIndex(x, y, z, m) << 1;
            long meta = tbl[o0 + 1];
            if (((tbl[o0] ^ key) | ((meta >>> 32) ^ epochU)) == 0L) {
                outValues[i] = (int) meta;
                localHits++;
            } else {
                int o1 = o0 ^ 2;
                meta = tbl[o1 + 1];
                if (((tbl[o1] ^ key) | ((meta >>> 32) ^ epochU)) == 0L) {
                    outValues[i] = (int) meta;
                    localHits++;
                } else {
                    outValues[i] = MISS;
                }
            }
        }
        this.hits += localHits;
        this.misses += (count - localHits);
        return localHits;
    }

    public void put(int x, int y, int z, int value) {
        if (value == MISS) {
            return;
        }
        int ux = x - XY_MIN;
        int uy = y - Y_MIN;
        int uz = z - XY_MIN;
        if ((((ux | uz) >>> 22) | (uy >>> 20)) != 0) {
            return;
        }
        long key = ((long) ux << 42) | ((long) uy << 22) | (long) uz;
        int curEpoch = this.epoch;
        long packedMeta = ((long) curEpoch << 32) | (value & 0xFFFFFFFFL);
        int o0 = slotIndex(x, y, z, this.mask) << 1;
        int o1 = o0 ^ 2;
        long[] tbl = this.table;

        long meta0 = tbl[o0 + 1];
        int dstOff;
        if ((int) (meta0 >>> 32) != curEpoch || tbl[o0] == key) {
            dstOff = o0;
        } else if ((int) (tbl[o1 + 1] >>> 32) != curEpoch || tbl[o1] == key) {
            dstOff = o1;
        } else {

            tbl[o1] = tbl[o0];
            tbl[o1 + 1] = meta0;
            dstOff = o0;
        }
        tbl[dstOff] = key;
        tbl[dstOff + 1] = packedMeta;

        this.lastX = x; this.lastY = y; this.lastZ = z;
        this.lastVal = value; this.lastEpoch = curEpoch;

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

    public void recordBatchStats(long addHits, long addMisses) {
        this.hits += addHits;
        this.misses += addMisses;
    }

    public void resetStats() {
        hits = 0;
        misses = 0;
    }
}
