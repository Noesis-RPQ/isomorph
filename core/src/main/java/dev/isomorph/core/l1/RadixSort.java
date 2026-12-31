package dev.isomorph.core.l1;

import java.util.Arrays;

public final class RadixSort {
    private static final int RADIX_BITS = 8;
    private static final int RADIX = 1 << RADIX_BITS;
    private static final int MASK = RADIX - 1;

    private final int[] counts = new int[RADIX];
    private long[] scratchKeys;
    private int[] scratchVals;

    public RadixSort(int initialCapacity) {
        int cap = Math.max(16, initialCapacity);
        this.scratchKeys = new long[cap];
        this.scratchVals = new int[cap];
    }

    public void sortUnsigned64(long[] keys, int[] values, int count) {
        if (count <= 1) return;
        if (count <= 24) {
            insertionSortUnsigned(keys, values, count);
            return;
        }
        ensureScratch(count);

        long orAll = 0L;
        long andAll = -1L;
        for (int i = 0; i < count; i++) {
            long k = keys[i];
            orAll |= k;
            andAll &= k;
        }
        long diffBits = orAll ^ andAll;
        if (diffBits == 0L) return;

        long[] srcK = keys, dstK = scratchKeys;
        int[] srcV = values, dstV = scratchVals;
        int passes = 0;

        for (int shift = 0; shift < 64; shift += RADIX_BITS) {
            if (((diffBits >>> shift) & MASK) == 0L) continue;
            Arrays.fill(counts, 0);
            for (int i = 0; i < count; i++) {
                counts[(int) ((srcK[i] >>> shift) & MASK)]++;
            }
            int sum = 0;
            for (int b = 0; b < RADIX; b++) {
                int c = counts[b];
                counts[b] = sum;
                sum += c;
            }
            for (int i = 0; i < count; i++) {
                long k = srcK[i];
                int pos = counts[(int) ((k >>> shift) & MASK)]++;
                dstK[pos] = k;
                dstV[pos] = srcV[i];
            }
            long[] tk = srcK; srcK = dstK; dstK = tk;
            int[] tv = srcV; srcV = dstV; dstV = tv;
            passes++;
        }

        if ((passes & 1) != 0) {
            System.arraycopy(srcK, 0, keys, 0, count);
            System.arraycopy(srcV, 0, values, 0, count);
        }
    }

    public static void sortDescendingFloat(
            float[] keys, int[] indices, int count,
            int[] tmpKeys, int[] tmpIdx, int[] hist) {
        dev.isomorph.core.sort.RadixSort.sortDescendingFloat(keys, indices, count, tmpKeys, tmpIdx, hist);
    }

    public static void sortDescendingFloatIndirect(
            float[] keysByQuadId, int[] indices, int count,
            int[] tmpKeys, int[] tmpIdx, int[] hist) {
        dev.isomorph.core.sort.RadixSort.sortDescendingFloatIndirect(
                keysByQuadId, indices, count, tmpKeys, tmpIdx, hist);
    }

    private void ensureScratch(int count) {
        if (scratchKeys.length < count) {
            int next = Math.max(count, scratchKeys.length << 1);
            scratchKeys = new long[next];
            scratchVals = new int[next];
        }
    }

    private static void insertionSortUnsigned(long[] keys, int[] values, int count) {
        for (int i = 1; i < count; i++) {
            long k = keys[i];
            int v = values[i];
            int j = i - 1;
            while (j >= 0 && Long.compareUnsigned(keys[j], k) > 0) {
                keys[j + 1] = keys[j];
                values[j + 1] = values[j];
                j--;
            }
            keys[j + 1] = k;
            values[j + 1] = v;
        }
    }
}
