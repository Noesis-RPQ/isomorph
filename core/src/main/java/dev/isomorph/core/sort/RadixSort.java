package dev.isomorph.core.sort;

import java.util.Arrays;

public final class RadixSort {
    public static final int HIST_SIZE_11 = 1 << 11;
    public static final int HIST_SIZE_10 = 1 << 10;
    public static final int HIST_SIZE_8 = 1 << 8;
    public static final int FUSED_HIST_8_LENGTH = HIST_SIZE_8 << 2;
    public static final int RADIX_8_MAX_COUNT = 512;
    public static final int MIN_HIST_LENGTH = HIST_SIZE_11;
    public static final int FUSED_HIST_LENGTH = HIST_SIZE_11 + HIST_SIZE_11 + HIST_SIZE_10;

    private static final int MASK_8 = HIST_SIZE_8 - 1;
    private static final int MASK_11 = HIST_SIZE_11 - 1;
    private static final int MASK_10 = HIST_SIZE_10 - 1;
    private static final int INSERTION_THRESHOLD = 32;

    private RadixSort() {}

    public static int floatToDescendingKey(float f) {
        int bits = Float.floatToRawIntBits(f == 0.0f ? 0.0f : f);
        int mask = (bits >> 31) | 0x8000_0000;
        return ~(bits ^ mask);
    }

    public static int floatToDescendingKeySignedZero(float f) {
        int bits = Float.floatToRawIntBits(f);
        int mask = (bits >> 31) | 0x8000_0000;
        return ~(bits ^ mask);
    }

    public static int floatToAscendingKey(float f) {
        int bits = Float.floatToRawIntBits(f == 0.0f ? 0.0f : f);
        int mask = (bits >> 31) | 0x8000_0000;
        return bits ^ mask;
    }

    public static void sortDescendingFloat(
            float[] keys, int[] indices, int count,
            int[] tmpKeys, int[] tmpIdx, int[] hist) {
        sortDescendingFloat(keys, indices, count, tmpKeys, tmpIdx, hist, false);
    }

    public static void sortDescendingFloat(
            float[] keys, int[] indices, int count,
            int[] tmpKeys, int[] tmpIdx, int[] hist,
            boolean distinguishSignedZero) {
        if (count <= 1) {
            return;
        }

        if (isSortedDescending(keys, count, distinguishSignedZero)) {
            return;
        }
        if (count <= INSERTION_THRESHOLD) {
            insertionSortDescending(keys, indices, count, tmpKeys, distinguishSignedZero);
            return;
        }

        if (count <= RADIX_8_MAX_COUNT) {
            sortDescendingFloat8(keys, indices, count, tmpKeys, tmpIdx, hist, distinguishSignedZero);
            return;
        }

        final boolean fusedHist = hist.length >= FUSED_HIST_LENGTH;
        final boolean doPass0;
        final boolean doPass1;
        final boolean doPass2;

        if (fusedHist) {
            Arrays.fill(hist, 0, FUSED_HIST_LENGTH, 0);
            if (distinguishSignedZero) {
                for (int i = 0; i < count; i++) {
                    int ord = floatToDescendingKeySignedZero(keys[i]);
                    tmpKeys[i] = ord;
                    hist[ord & MASK_11]++;
                    hist[HIST_SIZE_11 + ((ord >>> 11) & MASK_11)]++;
                    hist[(HIST_SIZE_11 << 1) + (ord >>> 22)]++;
                }
            } else {
                for (int i = 0; i < count; i++) {
                    int ord = floatToDescendingKey(keys[i]);
                    tmpKeys[i] = ord;
                    hist[ord & MASK_11]++;
                    hist[HIST_SIZE_11 + ((ord >>> 11) & MASK_11)]++;
                    hist[(HIST_SIZE_11 << 1) + (ord >>> 22)]++;
                }
            }

            int first = tmpKeys[0];
            doPass0 = hist[first & MASK_11] != count;
            doPass1 = hist[HIST_SIZE_11 + ((first >>> 11) & MASK_11)] != count;
            doPass2 = hist[(HIST_SIZE_11 << 1) + (first >>> 22)] != count;
        } else {
            int orAll = 0;
            int andAll = -1;
            if (distinguishSignedZero) {
                for (int i = 0; i < count; i++) {
                    int ord = floatToDescendingKeySignedZero(keys[i]);
                    tmpKeys[i] = ord;
                    orAll |= ord;
                    andAll &= ord;
                }
            } else {
                for (int i = 0; i < count; i++) {
                    int ord = floatToDescendingKey(keys[i]);
                    tmpKeys[i] = ord;
                    orAll |= ord;
                    andAll &= ord;
                }
            }
            int diffBits = orAll ^ andAll;
            doPass0 = (diffBits & MASK_11) != 0;
            doPass1 = ((diffBits >>> 11) & MASK_11) != 0;
            doPass2 = (diffBits >>> 22) != 0;
        }

        if (!doPass0 && !doPass1 && !doPass2) {
            return;
        }

        if (tmpKeys.length >= (count << 1)) {
            if (fusedHist) {
                sortDoubleKeyBufferFused11(indices, count, tmpKeys, tmpIdx, hist, doPass0, doPass1, doPass2);
            } else {
                sortDoubleKeyBufferUnfused11(indices, count, tmpKeys, tmpIdx, hist, doPass0, doPass1, doPass2);
            }
        } else {
            sortSingleKeyBuffer(indices, count, tmpKeys, tmpIdx, hist, fusedHist, doPass0, doPass1, doPass2);
        }
    }

    public static void sortDescendingFloatIndirect(
            float[] keysByQuadId, int[] indices, int count,
            int[] tmpKeys, int[] tmpIdx, int[] hist) {
        sortDescendingFloatIndirect(keysByQuadId, indices, count, tmpKeys, tmpIdx, hist, false);
    }

    public static void sortDescendingFloatIndirect(
            float[] keysByQuadId, int[] indices, int count,
            int[] tmpKeys, int[] tmpIdx, int[] hist,
            boolean distinguishSignedZero) {
        if (count <= 1) {
            return;
        }
        if (isSortedDescendingIndirect(keysByQuadId, indices, count, distinguishSignedZero)) {
            return;
        }
        if (count <= INSERTION_THRESHOLD) {
            for (int i = 0; i < count; i++) {
                float f = keysByQuadId[indices[i]];
                tmpKeys[i] = distinguishSignedZero
                        ? floatToDescendingKeySignedZero(f)
                        : floatToDescendingKey(f);
            }
            insertionSortEncoded(tmpKeys, indices, count);
            return;
        }
        if (count <= RADIX_8_MAX_COUNT) {
            sortDescendingFloatIndirect8(
                    keysByQuadId, indices, count, tmpKeys, tmpIdx, hist, distinguishSignedZero);
            return;
        }

        final boolean fusedHist = hist.length >= FUSED_HIST_LENGTH;
        final boolean doPass0;
        final boolean doPass1;
        final boolean doPass2;

        if (fusedHist) {
            Arrays.fill(hist, 0, FUSED_HIST_LENGTH, 0);
            if (distinguishSignedZero) {
                for (int i = 0; i < count; i++) {
                    int ord = floatToDescendingKeySignedZero(keysByQuadId[indices[i]]);
                    tmpKeys[i] = ord;
                    hist[ord & MASK_11]++;
                    hist[HIST_SIZE_11 + ((ord >>> 11) & MASK_11)]++;
                    hist[(HIST_SIZE_11 << 1) + (ord >>> 22)]++;
                }
            } else {
                for (int i = 0; i < count; i++) {
                    int ord = floatToDescendingKey(keysByQuadId[indices[i]]);
                    tmpKeys[i] = ord;
                    hist[ord & MASK_11]++;
                    hist[HIST_SIZE_11 + ((ord >>> 11) & MASK_11)]++;
                    hist[(HIST_SIZE_11 << 1) + (ord >>> 22)]++;
                }
            }
            int first = tmpKeys[0];
            doPass0 = hist[first & MASK_11] != count;
            doPass1 = hist[HIST_SIZE_11 + ((first >>> 11) & MASK_11)] != count;
            doPass2 = hist[(HIST_SIZE_11 << 1) + (first >>> 22)] != count;
        } else {
            int orAll = 0;
            int andAll = -1;
            if (distinguishSignedZero) {
                for (int i = 0; i < count; i++) {
                    int ord = floatToDescendingKeySignedZero(keysByQuadId[indices[i]]);
                    tmpKeys[i] = ord;
                    orAll |= ord;
                    andAll &= ord;
                }
            } else {
                for (int i = 0; i < count; i++) {
                    int ord = floatToDescendingKey(keysByQuadId[indices[i]]);
                    tmpKeys[i] = ord;
                    orAll |= ord;
                    andAll &= ord;
                }
            }
            int diffBits = orAll ^ andAll;
            doPass0 = (diffBits & MASK_11) != 0;
            doPass1 = ((diffBits >>> 11) & MASK_11) != 0;
            doPass2 = (diffBits >>> 22) != 0;
        }

        if (!doPass0 && !doPass1 && !doPass2) {
            return;
        }

        if (tmpKeys.length >= (count << 1)) {
            if (fusedHist) {
                sortDoubleKeyBufferFused11(indices, count, tmpKeys, tmpIdx, hist, doPass0, doPass1, doPass2);
            } else {
                sortDoubleKeyBufferUnfused11(indices, count, tmpKeys, tmpIdx, hist, doPass0, doPass1, doPass2);
            }
        } else {
            sortSingleKeyBufferIndirect(keysByQuadId, indices, count, tmpKeys, tmpIdx, hist, fusedHist,
                    distinguishSignedZero, doPass0, doPass1, doPass2);
        }
    }

    private static void sortDescendingFloat8(
            float[] keys, int[] indices, int count,
            int[] tmpKeys, int[] tmpIdx, int[] hist,
            boolean distinguishSignedZero) {
        Arrays.fill(hist, 0, FUSED_HIST_8_LENGTH, 0);
        int orAll = 0;
        int andAll = -1;
        if (distinguishSignedZero) {
            for (int i = 0; i < count; i++) {
                int ord = floatToDescendingKeySignedZero(keys[i]);
                tmpKeys[i] = ord;
                orAll |= ord;
                andAll &= ord;
                hist[ord & MASK_8]++;
                hist[HIST_SIZE_8 + ((ord >>> 8) & MASK_8)]++;
                hist[(HIST_SIZE_8 << 1) + ((ord >>> 16) & MASK_8)]++;
                hist[(HIST_SIZE_8 * 3) + (ord >>> 24)]++;
            }
        } else {
            for (int i = 0; i < count; i++) {
                int ord = floatToDescendingKey(keys[i]);
                tmpKeys[i] = ord;
                orAll |= ord;
                andAll &= ord;
                hist[ord & MASK_8]++;
                hist[HIST_SIZE_8 + ((ord >>> 8) & MASK_8)]++;
                hist[(HIST_SIZE_8 << 1) + ((ord >>> 16) & MASK_8)]++;
                hist[(HIST_SIZE_8 * 3) + (ord >>> 24)]++;
            }
        }

        int diffBits = orAll ^ andAll;
        if (diffBits == 0) {
            return;
        }
        boolean do0 = (diffBits & MASK_8) != 0;
        boolean do1 = ((diffBits >>> 8) & MASK_8) != 0;
        boolean do2 = ((diffBits >>> 16) & MASK_8) != 0;
        boolean do3 = (diffBits >>> 24) != 0;

        if (tmpKeys.length >= (count << 1)) {
            sortDoubleKeyBuffer8(indices, count, tmpKeys, tmpIdx, hist, do0, do1, do2, do3);
        } else {
            sortSingleKeyBuffer8(indices, count, tmpKeys, tmpIdx, hist, do0, do1, do2, do3);
        }
    }

    private static void sortDescendingFloatIndirect8(
            float[] keysByQuadId, int[] indices, int count,
            int[] tmpKeys, int[] tmpIdx, int[] hist,
            boolean distinguishSignedZero) {
        Arrays.fill(hist, 0, FUSED_HIST_8_LENGTH, 0);
        int orAll = 0;
        int andAll = -1;
        if (distinguishSignedZero) {
            for (int i = 0; i < count; i++) {
                int ord = floatToDescendingKeySignedZero(keysByQuadId[indices[i]]);
                tmpKeys[i] = ord;
                orAll |= ord;
                andAll &= ord;
                hist[ord & MASK_8]++;
                hist[HIST_SIZE_8 + ((ord >>> 8) & MASK_8)]++;
                hist[(HIST_SIZE_8 << 1) + ((ord >>> 16) & MASK_8)]++;
                hist[(HIST_SIZE_8 * 3) + (ord >>> 24)]++;
            }
        } else {
            for (int i = 0; i < count; i++) {
                int ord = floatToDescendingKey(keysByQuadId[indices[i]]);
                tmpKeys[i] = ord;
                orAll |= ord;
                andAll &= ord;
                hist[ord & MASK_8]++;
                hist[HIST_SIZE_8 + ((ord >>> 8) & MASK_8)]++;
                hist[(HIST_SIZE_8 << 1) + ((ord >>> 16) & MASK_8)]++;
                hist[(HIST_SIZE_8 * 3) + (ord >>> 24)]++;
            }
        }

        int diffBits = orAll ^ andAll;
        if (diffBits == 0) {
            return;
        }
        boolean do0 = (diffBits & MASK_8) != 0;
        boolean do1 = ((diffBits >>> 8) & MASK_8) != 0;
        boolean do2 = ((diffBits >>> 16) & MASK_8) != 0;
        boolean do3 = (diffBits >>> 24) != 0;

        if (tmpKeys.length >= (count << 1)) {
            sortDoubleKeyBuffer8(indices, count, tmpKeys, tmpIdx, hist, do0, do1, do2, do3);
        } else {
            sortSingleKeyBufferIndirect8(keysByQuadId, indices, count, tmpKeys, tmpIdx, hist,
                    distinguishSignedZero, do0, do1, do2, do3);
        }
    }

    private static void sortDoubleKeyBuffer8(
            int[] indices, int count, int[] tmpKeys, int[] tmpIdx, int[] hist,
            boolean do0, boolean do1, boolean do2, boolean do3) {
        if (hist.length < FUSED_HIST_8_LENGTH) {
            throw new ArrayIndexOutOfBoundsException("hist.length < " + FUSED_HIST_8_LENGTH);
        }

        if (do0 && do1 && do2 && do3) {
            prefixSum(hist, 0, HIST_SIZE_8);
            for (int i = 0; i < count; i++) {
                int k = tmpKeys[i];
                int pos = hist[k & MASK_8]++;
                tmpKeys[count + pos] = k;
                tmpIdx[pos] = indices[i];
            }
            prefixSum(hist, HIST_SIZE_8, HIST_SIZE_8);
            for (int i = 0; i < count; i++) {
                int k = tmpKeys[count + i];
                int pos = hist[HIST_SIZE_8 + ((k >>> 8) & MASK_8)]++;
                tmpKeys[pos] = k;
                indices[pos] = tmpIdx[i];
            }
            prefixSum(hist, HIST_SIZE_8 << 1, HIST_SIZE_8);
            for (int i = 0; i < count; i++) {
                int k = tmpKeys[i];
                int pos = hist[(HIST_SIZE_8 << 1) + ((k >>> 16) & MASK_8)]++;
                tmpKeys[count + pos] = k;
                tmpIdx[pos] = indices[i];
            }
            prefixSum(hist, HIST_SIZE_8 * 3, HIST_SIZE_8);
            for (int i = 0; i < count; i++) {
                indices[hist[(HIST_SIZE_8 * 3) + (tmpKeys[count + i] >>> 24)]++] = tmpIdx[i];
            }
            return;
        }

        if (do0 && do1 && do2) {
            prefixSum(hist, 0, HIST_SIZE_8);
            for (int i = 0; i < count; i++) {
                int k = tmpKeys[i];
                int pos = hist[k & MASK_8]++;
                tmpKeys[count + pos] = k;
                tmpIdx[pos] = indices[i];
            }
            prefixSum(hist, HIST_SIZE_8, HIST_SIZE_8);
            for (int i = 0; i < count; i++) {
                int k = tmpKeys[count + i];
                int pos = hist[HIST_SIZE_8 + ((k >>> 8) & MASK_8)]++;
                tmpKeys[pos] = k;
                indices[pos] = tmpIdx[i];
            }
            prefixSum(hist, HIST_SIZE_8 << 1, HIST_SIZE_8);
            for (int i = 0; i < count; i++) {
                tmpIdx[hist[(HIST_SIZE_8 << 1) + ((tmpKeys[i] >>> 16) & MASK_8)]++] = indices[i];
            }
            System.arraycopy(tmpIdx, 0, indices, 0, count);
            return;
        }

        int srcKeyOff = 0;
        int dstKeyOff = count;
        int[] srcIdx = indices;
        int[] dstIdx = tmpIdx;
        int passes = 0;

        if (do0) {
            prefixSum(hist, 0, HIST_SIZE_8);
            if (do1 || do2 || do3) {
                for (int i = 0; i < count; i++) {
                    int k = tmpKeys[i];
                    int pos = hist[k & MASK_8]++;
                    tmpKeys[count + pos] = k;
                    dstIdx[pos] = srcIdx[i];
                }
                srcKeyOff = count;
                dstKeyOff = 0;
            } else {
                for (int i = 0; i < count; i++) {
                    dstIdx[hist[tmpKeys[i] & MASK_8]++] = srcIdx[i];
                }
            }
            int[] ti = srcIdx; srcIdx = dstIdx; dstIdx = ti;
            passes++;
        }

        if (do1) {
            prefixSum(hist, HIST_SIZE_8, HIST_SIZE_8);
            if (do2 || do3) {
                for (int i = 0; i < count; i++) {
                    int k = tmpKeys[srcKeyOff + i];
                    int pos = hist[HIST_SIZE_8 + ((k >>> 8) & MASK_8)]++;
                    tmpKeys[dstKeyOff + pos] = k;
                    dstIdx[pos] = srcIdx[i];
                }
                int tk = srcKeyOff; srcKeyOff = dstKeyOff; dstKeyOff = tk;
            } else {
                for (int i = 0; i < count; i++) {
                    dstIdx[hist[HIST_SIZE_8 + ((tmpKeys[srcKeyOff + i] >>> 8) & MASK_8)]++] = srcIdx[i];
                }
            }
            int[] ti = srcIdx; srcIdx = dstIdx; dstIdx = ti;
            passes++;
        }

        if (do2) {
            prefixSum(hist, HIST_SIZE_8 << 1, HIST_SIZE_8);
            if (do3) {
                for (int i = 0; i < count; i++) {
                    int k = tmpKeys[srcKeyOff + i];
                    int pos = hist[(HIST_SIZE_8 << 1) + ((k >>> 16) & MASK_8)]++;
                    tmpKeys[dstKeyOff + pos] = k;
                    dstIdx[pos] = srcIdx[i];
                }
                int tk = srcKeyOff; srcKeyOff = dstKeyOff; dstKeyOff = tk;
            } else {
                for (int i = 0; i < count; i++) {
                    dstIdx[hist[(HIST_SIZE_8 << 1) + ((tmpKeys[srcKeyOff + i] >>> 16) & MASK_8)]++] = srcIdx[i];
                }
            }
            int[] ti = srcIdx; srcIdx = dstIdx; dstIdx = ti;
            passes++;
        }

        if (do3) {
            prefixSum(hist, HIST_SIZE_8 * 3, HIST_SIZE_8);
            for (int i = 0; i < count; i++) {
                dstIdx[hist[(HIST_SIZE_8 * 3) + (tmpKeys[srcKeyOff + i] >>> 24)]++] = srcIdx[i];
            }
            int[] ti = srcIdx; srcIdx = dstIdx; dstIdx = ti;
            passes++;
        }

        if ((passes & 1) != 0) {
            System.arraycopy(srcIdx, 0, indices, 0, count);
        }
    }

    private static void sortSingleKeyBuffer8(
            int[] indices, int count, int[] tmpKeys, int[] tmpIdx, int[] hist,
            boolean do0, boolean do1, boolean do2, boolean do3) {
        int activePasses = (do0 ? 1 : 0) + (do1 ? 1 : 0) + (do2 ? 1 : 0) + (do3 ? 1 : 0);
        if (activePasses == 1) {
            int shift = do0 ? 0 : (do1 ? 8 : (do2 ? 16 : 24));
            int hOff = shift << 5;
            prefixSum(hist, hOff, HIST_SIZE_8);
            for (int i = 0; i < count; i++) {
                int pos = hist[hOff + ((tmpKeys[i] >>> shift) & MASK_8)]++;
                tmpIdx[pos] = indices[i];
            }
            System.arraycopy(tmpIdx, 0, indices, 0, count);
            return;
        }
        boolean isIdentity = true;
        for (int i = 0; i < count; i++) {
            if (indices[i] != i) {
                isIdentity = false;
                break;
            }
        }
        if (isIdentity) {
            sortPermIdentity8(indices, count, tmpKeys, tmpIdx, hist, do0, do1, do2, do3);
            return;
        }
        stableMergeSortPairs(tmpKeys, indices, 0, count, tmpIdx);
    }

    private static void sortPermIdentity8(
            int[] indices, int count, int[] tmpKeys, int[] tmpIdx, int[] hist,
            boolean do0, boolean do1, boolean do2, boolean do3) {
        int[] srcIdx = indices;
        int[] dstIdx = tmpIdx;
        int passes = 0;

        if (do0) {
            prefixSum(hist, 0, HIST_SIZE_8);
            for (int i = 0; i < count; i++) {
                dstIdx[hist[tmpKeys[i] & MASK_8]++] = i;
            }
            int[] ti = srcIdx; srcIdx = dstIdx; dstIdx = ti;
            passes++;
        }
        if (do1) {
            prefixSum(hist, HIST_SIZE_8, HIST_SIZE_8);
            if (passes == 0) {
                for (int i = 0; i < count; i++) {
                    dstIdx[hist[HIST_SIZE_8 + ((tmpKeys[i] >>> 8) & MASK_8)]++] = i;
                }
            } else {
                for (int i = 0; i < count; i++) {
                    int id = srcIdx[i];
                    dstIdx[hist[HIST_SIZE_8 + ((tmpKeys[id] >>> 8) & MASK_8)]++] = id;
                }
            }
            int[] ti = srcIdx; srcIdx = dstIdx; dstIdx = ti;
            passes++;
        }
        if (do2) {
            prefixSum(hist, HIST_SIZE_8 << 1, HIST_SIZE_8);
            if (passes == 0) {
                for (int i = 0; i < count; i++) {
                    dstIdx[hist[(HIST_SIZE_8 << 1) + ((tmpKeys[i] >>> 16) & MASK_8)]++] = i;
                }
            } else {
                for (int i = 0; i < count; i++) {
                    int id = srcIdx[i];
                    dstIdx[hist[(HIST_SIZE_8 << 1) + ((tmpKeys[id] >>> 16) & MASK_8)]++] = id;
                }
            }
            int[] ti = srcIdx; srcIdx = dstIdx; dstIdx = ti;
            passes++;
        }
        if (do3) {
            prefixSum(hist, HIST_SIZE_8 * 3, HIST_SIZE_8);
            if (passes == 0) {
                for (int i = 0; i < count; i++) {
                    dstIdx[hist[(HIST_SIZE_8 * 3) + (tmpKeys[i] >>> 24)]++] = i;
                }
            } else {
                for (int i = 0; i < count; i++) {
                    int id = srcIdx[i];
                    dstIdx[hist[(HIST_SIZE_8 * 3) + (tmpKeys[id] >>> 24)]++] = id;
                }
            }
            int[] ti = srcIdx; srcIdx = dstIdx; dstIdx = ti;
            passes++;
        }
        if ((passes & 1) != 0) {
            System.arraycopy(srcIdx, 0, indices, 0, count);
        }
    }

    private static void sortSingleKeyBufferIndirect8(
            float[] keysByQuadId, int[] indices, int count, int[] tmpKeys, int[] tmpIdx, int[] hist,
            boolean distinguishSignedZero, boolean do0, boolean do1, boolean do2, boolean do3) {
        int[] srcIdx = indices;
        int[] dstIdx = tmpIdx;
        int passes = 0;

        if (do0) {
            prefixSum(hist, 0, HIST_SIZE_8);
            for (int i = 0; i < count; i++) {
                dstIdx[hist[tmpKeys[i] & MASK_8]++] = srcIdx[i];
            }
            int[] ti = srcIdx; srcIdx = dstIdx; dstIdx = ti;
            passes++;
        }
        if (do1) {
            prefixSum(hist, HIST_SIZE_8, HIST_SIZE_8);
            if (passes == 0) {
                for (int i = 0; i < count; i++) {
                    dstIdx[hist[HIST_SIZE_8 + ((tmpKeys[i] >>> 8) & MASK_8)]++] = srcIdx[i];
                }
            } else if (distinguishSignedZero) {
                for (int i = 0; i < count; i++) {
                    int id = srcIdx[i];
                    int ord = floatToDescendingKeySignedZero(keysByQuadId[id]);
                    dstIdx[hist[HIST_SIZE_8 + ((ord >>> 8) & MASK_8)]++] = id;
                }
            } else {
                for (int i = 0; i < count; i++) {
                    int id = srcIdx[i];
                    int ord = floatToDescendingKey(keysByQuadId[id]);
                    dstIdx[hist[HIST_SIZE_8 + ((ord >>> 8) & MASK_8)]++] = id;
                }
            }
            int[] ti = srcIdx; srcIdx = dstIdx; dstIdx = ti;
            passes++;
        }
        if (do2) {
            prefixSum(hist, HIST_SIZE_8 << 1, HIST_SIZE_8);
            if (passes == 0) {
                for (int i = 0; i < count; i++) {
                    dstIdx[hist[(HIST_SIZE_8 << 1) + ((tmpKeys[i] >>> 16) & MASK_8)]++] = srcIdx[i];
                }
            } else if (distinguishSignedZero) {
                for (int i = 0; i < count; i++) {
                    int id = srcIdx[i];
                    int ord = floatToDescendingKeySignedZero(keysByQuadId[id]);
                    dstIdx[hist[(HIST_SIZE_8 << 1) + ((ord >>> 16) & MASK_8)]++] = id;
                }
            } else {
                for (int i = 0; i < count; i++) {
                    int id = srcIdx[i];
                    int ord = floatToDescendingKey(keysByQuadId[id]);
                    dstIdx[hist[(HIST_SIZE_8 << 1) + ((ord >>> 16) & MASK_8)]++] = id;
                }
            }
            int[] ti = srcIdx; srcIdx = dstIdx; dstIdx = ti;
            passes++;
        }
        if (do3) {
            prefixSum(hist, HIST_SIZE_8 * 3, HIST_SIZE_8);
            if (passes == 0) {
                for (int i = 0; i < count; i++) {
                    dstIdx[hist[(HIST_SIZE_8 * 3) + (tmpKeys[i] >>> 24)]++] = srcIdx[i];
                }
            } else if (distinguishSignedZero) {
                for (int i = 0; i < count; i++) {
                    int id = srcIdx[i];
                    int ord = floatToDescendingKeySignedZero(keysByQuadId[id]);
                    dstIdx[hist[(HIST_SIZE_8 * 3) + (ord >>> 24)]++] = id;
                }
            } else {
                for (int i = 0; i < count; i++) {
                    int id = srcIdx[i];
                    int ord = floatToDescendingKey(keysByQuadId[id]);
                    dstIdx[hist[(HIST_SIZE_8 * 3) + (ord >>> 24)]++] = id;
                }
            }
            int[] ti = srcIdx; srcIdx = dstIdx; dstIdx = ti;
            passes++;
        }
        if ((passes & 1) != 0) {
            System.arraycopy(srcIdx, 0, indices, 0, count);
        }
    }

    private static boolean isSortedDescending(float[] keys, int count, boolean distinguishSignedZero) {
        float prev = keys[0];
        if (!distinguishSignedZero) {
            for (int i = 1; i < count; i++) {
                float cur = keys[i];
                if (!(prev >= cur)) {
                    return false;
                }
                prev = cur;
            }
            return true;
        }
        for (int i = 1; i < count; i++) {
            float cur = keys[i];
            if (!(prev >= cur)) {
                return false;
            }
            if (prev == 0.0f && cur == 0.0f
                    && Float.floatToRawIntBits(prev) < Float.floatToRawIntBits(cur)) {
                return false;
            }
            prev = cur;
        }
        return true;
    }

    private static boolean isSortedDescendingIndirect(
            float[] keysByQuadId, int[] indices, int count, boolean distinguishSignedZero) {
        float prev = keysByQuadId[indices[0]];
        if (!distinguishSignedZero) {
            for (int i = 1; i < count; i++) {
                float cur = keysByQuadId[indices[i]];
                if (!(prev >= cur)) {
                    return false;
                }
                prev = cur;
            }
            return true;
        }
        for (int i = 1; i < count; i++) {
            float cur = keysByQuadId[indices[i]];
            if (!(prev >= cur)) {
                return false;
            }
            if (prev == 0.0f && cur == 0.0f
                    && Float.floatToRawIntBits(prev) < Float.floatToRawIntBits(cur)) {
                return false;
            }
            prev = cur;
        }
        return true;
    }

    private static void sortDoubleKeyBufferFused11(
            int[] indices, int count, int[] tmpKeys, int[] tmpIdx, int[] hist,
            boolean doPass0, boolean doPass1, boolean doPass2) {
        if (hist.length < FUSED_HIST_LENGTH) {
            throw new ArrayIndexOutOfBoundsException("hist.length < " + FUSED_HIST_LENGTH);
        }

        if (doPass0 && doPass1 && doPass2) {
            prefixSum(hist, 0, HIST_SIZE_11);
            for (int i = 0; i < count; i++) {
                int k = tmpKeys[i];
                int pos = hist[k & MASK_11]++;
                tmpKeys[count + pos] = k;
                tmpIdx[pos] = indices[i];
            }
            prefixSum(hist, HIST_SIZE_11, HIST_SIZE_11);
            for (int i = 0; i < count; i++) {
                int k = tmpKeys[count + i];
                int pos = hist[HIST_SIZE_11 + ((k >>> 11) & MASK_11)]++;
                tmpKeys[pos] = k;
                indices[pos] = tmpIdx[i];
            }
            prefixSum(hist, HIST_SIZE_11 << 1, HIST_SIZE_10);
            for (int i = 0; i < count; i++) {
                tmpIdx[hist[(HIST_SIZE_11 << 1) + (tmpKeys[i] >>> 22)]++] = indices[i];
            }
            System.arraycopy(tmpIdx, 0, indices, 0, count);
            return;
        }

        if (doPass0 && doPass1) {
            prefixSum(hist, 0, HIST_SIZE_11);
            for (int i = 0; i < count; i++) {
                int k = tmpKeys[i];
                int pos = hist[k & MASK_11]++;
                tmpKeys[count + pos] = k;
                tmpIdx[pos] = indices[i];
            }
            prefixSum(hist, HIST_SIZE_11, HIST_SIZE_11);
            for (int i = 0; i < count; i++) {
                indices[hist[HIST_SIZE_11 + ((tmpKeys[count + i] >>> 11) & MASK_11)]++] = tmpIdx[i];
            }
            return;
        }

        int srcKeyOff = 0;
        int dstKeyOff = count;
        int[] srcIdx = indices;
        int[] dstIdx = tmpIdx;
        int passes = 0;

        if (doPass0) {
            prefixSum(hist, 0, HIST_SIZE_11);
            if (doPass1 || doPass2) {
                for (int i = 0; i < count; i++) {
                    int k = tmpKeys[i];
                    int pos = hist[k & MASK_11]++;
                    tmpKeys[count + pos] = k;
                    dstIdx[pos] = srcIdx[i];
                }
                srcKeyOff = count;
                dstKeyOff = 0;
            } else {
                for (int i = 0; i < count; i++) {
                    dstIdx[hist[tmpKeys[i] & MASK_11]++] = srcIdx[i];
                }
            }
            int[] ti = srcIdx; srcIdx = dstIdx; dstIdx = ti;
            passes++;
        }

        if (doPass1) {
            prefixSum(hist, HIST_SIZE_11, HIST_SIZE_11);
            if (doPass2) {
                for (int i = 0; i < count; i++) {
                    int k = tmpKeys[srcKeyOff + i];
                    int pos = hist[HIST_SIZE_11 + ((k >>> 11) & MASK_11)]++;
                    tmpKeys[dstKeyOff + pos] = k;
                    dstIdx[pos] = srcIdx[i];
                }
                int tk = srcKeyOff; srcKeyOff = dstKeyOff; dstKeyOff = tk;
            } else {
                for (int i = 0; i < count; i++) {
                    dstIdx[hist[HIST_SIZE_11 + ((tmpKeys[srcKeyOff + i] >>> 11) & MASK_11)]++] = srcIdx[i];
                }
            }
            int[] ti = srcIdx; srcIdx = dstIdx; dstIdx = ti;
            passes++;
        }

        if (doPass2) {
            prefixSum(hist, HIST_SIZE_11 << 1, HIST_SIZE_10);
            for (int i = 0; i < count; i++) {
                dstIdx[hist[(HIST_SIZE_11 << 1) + (tmpKeys[srcKeyOff + i] >>> 22)]++] = srcIdx[i];
            }
            int[] ti = srcIdx; srcIdx = dstIdx; dstIdx = ti;
            passes++;
        }

        if ((passes & 1) != 0) {
            System.arraycopy(srcIdx, 0, indices, 0, count);
        }
    }

    private static void sortDoubleKeyBufferUnfused11(
            int[] indices, int count, int[] tmpKeys, int[] tmpIdx, int[] hist,
            boolean doPass0, boolean doPass1, boolean doPass2) {
        if (hist.length < HIST_SIZE_11) {
            throw new ArrayIndexOutOfBoundsException("hist.length < " + HIST_SIZE_11);
        }
        int srcKeyOff = 0;
        int dstKeyOff = count;
        int[] srcIdx = indices;
        int[] dstIdx = tmpIdx;
        int passes = 0;

        if (doPass0) {
            Arrays.fill(hist, 0, HIST_SIZE_11, 0);
            for (int i = 0; i < count; i++) {
                hist[tmpKeys[i] & MASK_11]++;
            }
            prefixSum(hist, 0, HIST_SIZE_11);
            if (doPass1 || doPass2) {
                for (int i = 0; i < count; i++) {
                    int k = tmpKeys[i];
                    int pos = hist[k & MASK_11]++;
                    tmpKeys[count + pos] = k;
                    dstIdx[pos] = srcIdx[i];
                }
                srcKeyOff = count;
                dstKeyOff = 0;
            } else {
                for (int i = 0; i < count; i++) {
                    dstIdx[hist[tmpKeys[i] & MASK_11]++] = srcIdx[i];
                }
            }
            int[] ti = srcIdx; srcIdx = dstIdx; dstIdx = ti;
            passes++;
        }

        if (doPass1) {
            Arrays.fill(hist, 0, HIST_SIZE_11, 0);
            for (int i = 0; i < count; i++) {
                hist[(tmpKeys[srcKeyOff + i] >>> 11) & MASK_11]++;
            }
            prefixSum(hist, 0, HIST_SIZE_11);
            if (doPass2) {
                for (int i = 0; i < count; i++) {
                    int k = tmpKeys[srcKeyOff + i];
                    int pos = hist[(k >>> 11) & MASK_11]++;
                    tmpKeys[dstKeyOff + pos] = k;
                    dstIdx[pos] = srcIdx[i];
                }
                int tk = srcKeyOff; srcKeyOff = dstKeyOff; dstKeyOff = tk;
            } else {
                for (int i = 0; i < count; i++) {
                    dstIdx[hist[(tmpKeys[srcKeyOff + i] >>> 11) & MASK_11]++] = srcIdx[i];
                }
            }
            int[] ti = srcIdx; srcIdx = dstIdx; dstIdx = ti;
            passes++;
        }

        if (doPass2) {
            Arrays.fill(hist, 0, HIST_SIZE_10, 0);
            for (int i = 0; i < count; i++) {
                hist[tmpKeys[srcKeyOff + i] >>> 22]++;
            }
            prefixSum(hist, 0, HIST_SIZE_10);
            for (int i = 0; i < count; i++) {
                dstIdx[hist[tmpKeys[srcKeyOff + i] >>> 22]++] = srcIdx[i];
            }
            int[] ti = srcIdx; srcIdx = dstIdx; dstIdx = ti;
            passes++;
        }

        if ((passes & 1) != 0) {
            System.arraycopy(srcIdx, 0, indices, 0, count);
        }
    }

    private static void sortSingleKeyBuffer(
            int[] indices, int count, int[] tmpKeys, int[] tmpIdx, int[] hist,
            boolean fusedHist, boolean doPass0, boolean doPass1, boolean doPass2) {
        int activePasses = (doPass0 ? 1 : 0) + (doPass1 ? 1 : 0) + (doPass2 ? 1 : 0);
        if (activePasses == 1) {
            int shift = doPass0 ? 0 : (doPass1 ? 11 : 22);
            int size = doPass2 ? HIST_SIZE_10 : HIST_SIZE_11;
            int mask = size - 1;
            int hOff = fusedHist ? (doPass0 ? 0 : (doPass1 ? HIST_SIZE_11 : (HIST_SIZE_11 << 1))) : 0;
            if (!fusedHist) {
                Arrays.fill(hist, 0, size, 0);
                for (int i = 0; i < count; i++) {
                    hist[(tmpKeys[i] >>> shift) & mask]++;
                }
            }
            prefixSum(hist, hOff, size);
            for (int i = 0; i < count; i++) {
                int pos = hist[hOff + ((tmpKeys[i] >>> shift) & mask)]++;
                tmpIdx[pos] = indices[i];
            }
            System.arraycopy(tmpIdx, 0, indices, 0, count);
            return;
        }

        boolean isIdentity = true;
        for (int i = 0; i < count; i++) {
            if (indices[i] != i) {
                isIdentity = false;
                break;
            }
        }
        if (isIdentity) {
            sortPermIdentity(indices, count, tmpKeys, tmpIdx, hist, fusedHist, doPass0, doPass1, doPass2);
            return;
        }
        stableMergeSortPairs(tmpKeys, indices, 0, count, tmpIdx);
    }

    private static void sortSingleKeyBufferIndirect(
            float[] keysByQuadId, int[] indices, int count, int[] tmpKeys, int[] tmpIdx, int[] hist,
            boolean fusedHist, boolean distinguishSignedZero,
            boolean doPass0, boolean doPass1, boolean doPass2) {
        int[] srcIdx = indices;
        int[] dstIdx = tmpIdx;
        int passes = 0;

        if (doPass0) {
            int hOff = 0;
            if (!fusedHist) {
                Arrays.fill(hist, 0, HIST_SIZE_11, 0);
                for (int i = 0; i < count; i++) {
                    hist[tmpKeys[i] & MASK_11]++;
                }
            }
            prefixSum(hist, hOff, HIST_SIZE_11);
            for (int i = 0; i < count; i++) {
                int pos = hist[tmpKeys[i] & MASK_11]++;
                dstIdx[pos] = srcIdx[i];
            }
            int[] ti = srcIdx; srcIdx = dstIdx; dstIdx = ti;
            passes++;
        }

        if (doPass1) {
            int hOff = fusedHist ? HIST_SIZE_11 : 0;
            if (passes > 0) {
                for (int i = 0; i < count; i++) {
                    float f = keysByQuadId[srcIdx[i]];
                    tmpKeys[i] = distinguishSignedZero
                            ? floatToDescendingKeySignedZero(f)
                            : floatToDescendingKey(f);
                }
            }
            if (!fusedHist) {
                Arrays.fill(hist, 0, HIST_SIZE_11, 0);
                for (int i = 0; i < count; i++) {
                    hist[(tmpKeys[i] >>> 11) & MASK_11]++;
                }
            }
            prefixSum(hist, hOff, HIST_SIZE_11);
            for (int i = 0; i < count; i++) {
                int pos = hist[hOff + ((tmpKeys[i] >>> 11) & MASK_11)]++;
                dstIdx[pos] = srcIdx[i];
            }
            int[] ti = srcIdx; srcIdx = dstIdx; dstIdx = ti;
            passes++;
        }

        if (doPass2) {
            int hOff = fusedHist ? (HIST_SIZE_11 << 1) : 0;
            if (passes > 0) {
                for (int i = 0; i < count; i++) {
                    float f = keysByQuadId[srcIdx[i]];
                    tmpKeys[i] = distinguishSignedZero
                            ? floatToDescendingKeySignedZero(f)
                            : floatToDescendingKey(f);
                }
            }
            if (!fusedHist) {
                Arrays.fill(hist, 0, HIST_SIZE_10, 0);
                for (int i = 0; i < count; i++) {
                    hist[tmpKeys[i] >>> 22]++;
                }
            }
            prefixSum(hist, hOff, HIST_SIZE_10);
            for (int i = 0; i < count; i++) {
                int pos = hist[hOff + (tmpKeys[i] >>> 22)]++;
                dstIdx[pos] = srcIdx[i];
            }
            int[] ti = srcIdx; srcIdx = dstIdx; dstIdx = ti;
            passes++;
        }

        if ((passes & 1) != 0) {
            System.arraycopy(srcIdx, 0, indices, 0, count);
        }
    }

    private static void sortPermIdentity(
            int[] indices, int count, int[] tmpKeys, int[] tmpIdx, int[] hist,
            boolean fusedHist, boolean doPass0, boolean doPass1, boolean doPass2) {
        int[] srcIdx = indices;
        int[] dstIdx = tmpIdx;
        int passes = 0;

        if (doPass0) {
            int hOff = 0;
            if (!fusedHist) {
                Arrays.fill(hist, 0, HIST_SIZE_11, 0);
                for (int i = 0; i < count; i++) {
                    hist[tmpKeys[i] & MASK_11]++;
                }
            }
            prefixSum(hist, hOff, HIST_SIZE_11);
            for (int i = 0; i < count; i++) {
                int pos = hist[tmpKeys[i] & MASK_11]++;
                dstIdx[pos] = i;
            }
            int[] ti = srcIdx; srcIdx = dstIdx; dstIdx = ti;
            passes++;
        }

        if (doPass1) {
            int hOff = fusedHist ? HIST_SIZE_11 : 0;
            if (!fusedHist) {
                Arrays.fill(hist, 0, HIST_SIZE_11, 0);
                for (int i = 0; i < count; i++) {
                    hist[(tmpKeys[srcIdx[i]] >>> 11) & MASK_11]++;
                }
            }
            prefixSum(hist, hOff, HIST_SIZE_11);
            for (int i = 0; i < count; i++) {
                int id = srcIdx[i];
                int pos = hist[hOff + ((tmpKeys[id] >>> 11) & MASK_11)]++;
                dstIdx[pos] = id;
            }
            int[] ti = srcIdx; srcIdx = dstIdx; dstIdx = ti;
            passes++;
        }

        if (doPass2) {
            int hOff = fusedHist ? (HIST_SIZE_11 << 1) : 0;
            if (!fusedHist) {
                Arrays.fill(hist, 0, HIST_SIZE_10, 0);
                for (int i = 0; i < count; i++) {
                    hist[tmpKeys[srcIdx[i]] >>> 22]++;
                }
            }
            prefixSum(hist, hOff, HIST_SIZE_10);
            for (int i = 0; i < count; i++) {
                int id = srcIdx[i];
                int pos = hist[hOff + (tmpKeys[id] >>> 22)]++;
                dstIdx[pos] = id;
            }
            int[] ti = srcIdx; srcIdx = dstIdx; dstIdx = ti;
            passes++;
        }

        if ((passes & 1) != 0) {
            System.arraycopy(srcIdx, 0, indices, 0, count);
        }
    }

    private static void prefixSum(int[] hist, int offset, int length) {
        int sum = 0;
        int end = offset + length;
        for (int b = offset; b < end; b++) {
            int c = hist[b];
            hist[b] = sum;
            sum += c;
        }
    }

    private static void insertionSortDescending(
            float[] keys, int[] indices, int count, int[] tmpKeys, boolean distinguishSignedZero) {
        for (int i = 0; i < count; i++) {
            tmpKeys[i] = distinguishSignedZero
                    ? floatToDescendingKeySignedZero(keys[i])
                    : floatToDescendingKey(keys[i]);
        }
        insertionSortEncoded(tmpKeys, indices, count);
    }

    private static void insertionSortEncoded(int[] ordKeys, int[] indices, int count) {
        for (int i = 1; i < count; i++) {
            int k = ordKeys[i];
            int v = indices[i];
            int j = i - 1;
            while (j >= 0 && Integer.compareUnsigned(ordKeys[j], k) > 0) {
                ordKeys[j + 1] = ordKeys[j];
                indices[j + 1] = indices[j];
                j--;
            }
            ordKeys[j + 1] = k;
            indices[j + 1] = v;
        }
    }

    private static void stableMergeSortPairs(int[] ordKeys, int[] indices, int lo, int hi, int[] scratch) {
        int len = hi - lo;
        if (len <= 24) {
            for (int i = lo + 1; i < hi; i++) {
                int k = ordKeys[i];
                int v = indices[i];
                int j = i - 1;
                while (j >= lo && Integer.compareUnsigned(ordKeys[j], k) > 0) {
                    ordKeys[j + 1] = ordKeys[j];
                    indices[j + 1] = indices[j];
                    j--;
                }
                ordKeys[j + 1] = k;
                indices[j + 1] = v;
            }
            return;
        }
        int mid = (lo + hi) >>> 1;
        stableMergeSortPairs(ordKeys, indices, lo, mid, scratch);
        stableMergeSortPairs(ordKeys, indices, mid, hi, scratch);
        if (Integer.compareUnsigned(ordKeys[mid - 1], ordKeys[mid]) <= 0) {
            return;
        }
        int leftLen = mid - lo;
        for (int j = 0; j < leftLen; j++) {
            int p = j << 1;
            scratch[p] = ordKeys[lo + j];
            scratch[p + 1] = indices[lo + j];
        }
        int l = 0;
        int r = mid;
        int out = lo;
        while (l < leftLen && r < hi) {
            int lk = scratch[l << 1];
            int rk = ordKeys[r];
            if (Integer.compareUnsigned(lk, rk) <= 0) {
                ordKeys[out] = lk;
                indices[out] = scratch[(l << 1) + 1];
                l++;
            } else {
                ordKeys[out] = rk;
                indices[out] = indices[r];
                r++;
            }
            out++;
        }
        while (l < leftLen) {
            int p = l << 1;
            ordKeys[out] = scratch[p];
            indices[out] = scratch[p + 1];
            l++;
            out++;
        }
    }
}
