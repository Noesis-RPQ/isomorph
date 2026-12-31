package dev.isomorph.core.geometry;

import java.util.Arrays;

public final class SubSectionClusters {
    public static final int DIR_NEG_X = 0;
    public static final int DIR_POS_X = 1;
    public static final int DIR_NEG_Y = 2;
    public static final int DIR_POS_Y = 3;
    public static final int DIR_NEG_Z = 4;
    public static final int DIR_POS_Z = 5;
    public static final int DIR_UNALIGNED = 6;

    public static final int DIR_COUNT = 7;
    public static final int OCTANT_COUNT = 8;
    public static final int BUCKET_COUNT = OCTANT_COUNT * DIR_COUNT;

    public static final int MASK_NEG_X = 1 << DIR_NEG_X;
    public static final int MASK_POS_X = 1 << DIR_POS_X;
    public static final int MASK_NEG_Y = 1 << DIR_NEG_Y;
    public static final int MASK_POS_Y = 1 << DIR_POS_Y;
    public static final int MASK_NEG_Z = 1 << DIR_NEG_Z;
    public static final int MASK_POS_Z = 1 << DIR_POS_Z;
    public static final int MASK_UNALIGNED = 1 << DIR_UNALIGNED;
    public static final int MASK_ALL_DIRS = 0x7F;

    public static final int PACKED_EMPTY = -1;
    public static final int PACKED_UNBOUNDED = 0x4000_0000;

    private static final int FIELD_MASK = 0x1F;
    private static final int SHIFT_MIN_X = 0;
    private static final int SHIFT_MIN_Y = 5;
    private static final int SHIFT_MIN_Z = 10;
    private static final int SHIFT_MAX_X = 15;
    private static final int SHIFT_MAX_Y = 20;
    private static final int SHIFT_MAX_Z = 25;

    private SubSectionClusters() {}

    public static int octantOf(float cx, float cy, float cz) {
        return (cx >= 8.0f ? 1 : 0) | (cy >= 8.0f ? 2 : 0) | (cz >= 8.0f ? 4 : 0);
    }

    public static int bucketIndex(int octant, int dir) {
        return octant * DIR_COUNT + dir;
    }

    public static int packBounds(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        return (minX & FIELD_MASK)
                | ((minY & FIELD_MASK) << SHIFT_MIN_Y)
                | ((minZ & FIELD_MASK) << SHIFT_MIN_Z)
                | ((maxX & FIELD_MASK) << SHIFT_MAX_X)
                | ((maxY & FIELD_MASK) << SHIFT_MAX_Y)
                | ((maxZ & FIELD_MASK) << SHIFT_MAX_Z);
    }

    public static int quantizeBounds(
            float minX, float minY, float minZ,
            float maxX, float maxY, float maxZ) {
        if (!(minX >= 0.0f && minY >= 0.0f && minZ >= 0.0f
                && maxX <= 16.0f && maxY <= 16.0f && maxZ <= 16.0f)) {
            return PACKED_UNBOUNDED;
        }
        int ix0 = (int) Math.floor(minX);
        int iy0 = (int) Math.floor(minY);
        int iz0 = (int) Math.floor(minZ);
        int ix1 = (int) Math.ceil(maxX);
        int iy1 = (int) Math.ceil(maxY);
        int iz1 = (int) Math.ceil(maxZ);
        return packBounds(ix0, iy0, iz0, ix1, iy1, iz1);
    }

    public static int unpackMinX(int packed) { return (packed >>> SHIFT_MIN_X) & FIELD_MASK; }
    public static int unpackMinY(int packed) { return (packed >>> SHIFT_MIN_Y) & FIELD_MASK; }
    public static int unpackMinZ(int packed) { return (packed >>> SHIFT_MIN_Z) & FIELD_MASK; }
    public static int unpackMaxX(int packed) { return (packed >>> SHIFT_MAX_X) & FIELD_MASK; }
    public static int unpackMaxY(int packed) { return (packed >>> SHIFT_MAX_Y) & FIELD_MASK; }
    public static int unpackMaxZ(int packed) { return (packed >>> SHIFT_MAX_Z) & FIELD_MASK; }

    public static int visibleDirMaskFloat(
            double camLocalX, double camLocalY, double camLocalZ,
            float minX, float minY, float minZ,
            float maxX, float maxY, float maxZ) {
        int mask = MASK_UNALIGNED;
        if (camLocalX <= maxX) mask |= MASK_NEG_X;
        if (camLocalX >= minX) mask |= MASK_POS_X;
        if (camLocalY <= maxY) mask |= MASK_NEG_Y;
        if (camLocalY >= minY) mask |= MASK_POS_Y;
        if (camLocalZ <= maxZ) mask |= MASK_NEG_Z;
        if (camLocalZ >= minZ) mask |= MASK_POS_Z;
        return mask;
    }

    public static int visibleDirMaskPacked(
            double camLocalX, double camLocalY, double camLocalZ, int packedMinMax) {
        if (packedMinMax == PACKED_EMPTY) {
            return 0;
        }
        if (packedMinMax == PACKED_UNBOUNDED) {
            return MASK_ALL_DIRS;
        }
        int mask = MASK_UNALIGNED;
        if (camLocalX <= unpackMaxX(packedMinMax)) mask |= MASK_NEG_X;
        if (camLocalX >= unpackMinX(packedMinMax)) mask |= MASK_POS_X;
        if (camLocalY <= unpackMaxY(packedMinMax)) mask |= MASK_NEG_Y;
        if (camLocalY >= unpackMinY(packedMinMax)) mask |= MASK_POS_Y;
        if (camLocalZ <= unpackMaxZ(packedMinMax)) mask |= MASK_NEG_Z;
        if (camLocalZ >= unpackMinZ(packedMinMax)) mask |= MASK_POS_Z;
        return mask;
    }

    public static int buildSectionBuckets(
            float[] qMinX, float[] qMinY, float[] qMinZ,
            float[] qMaxX, float[] qMaxY, float[] qMaxZ,
            byte[] qDir, int quadCount,
            int[] outBucketOffsets, int[] outBucketCounts,
            int[] outOctantPacked, float[] outOctantFloatBounds,
            int[] outReorderedQuadIdx) {
        Arrays.fill(outBucketCounts, 0, BUCKET_COUNT, 0);
        Arrays.fill(outOctantPacked, 0, OCTANT_COUNT, PACKED_EMPTY);

        float[] fBounds = outOctantFloatBounds != null ? outOctantFloatBounds : new float[OCTANT_COUNT * 6];
        for (int o = 0; o < OCTANT_COUNT; o++) {
            int b = o * 6;
            fBounds[b]     = Float.POSITIVE_INFINITY;
            fBounds[b + 1] = Float.POSITIVE_INFINITY;
            fBounds[b + 2] = Float.POSITIVE_INFINITY;
            fBounds[b + 3] = Float.NEGATIVE_INFINITY;
            fBounds[b + 4] = Float.NEGATIVE_INFINITY;
            fBounds[b + 5] = Float.NEGATIVE_INFINITY;
        }

        int nonEmptyMask = 0;
        for (int i = 0; i < quadCount; i++) {
            float x0 = qMinX[i], y0 = qMinY[i], z0 = qMinZ[i];
            float x1 = qMaxX[i], y1 = qMaxY[i], z1 = qMaxZ[i];
            int oct = octantOf((x0 + x1) * 0.5f, (y0 + y1) * 0.5f, (z0 + z1) * 0.5f);
            int dir = qDir[i] & 0xFF;
            if (dir > DIR_UNALIGNED) {
                dir = DIR_UNALIGNED;
            }
            outBucketCounts[oct * DIR_COUNT + dir]++;
            nonEmptyMask |= (1 << oct);

            int b = oct * 6;
            if (x0 < fBounds[b])     fBounds[b] = x0;
            if (y0 < fBounds[b + 1]) fBounds[b + 1] = y0;
            if (z0 < fBounds[b + 2]) fBounds[b + 2] = z0;
            if (x1 > fBounds[b + 3]) fBounds[b + 3] = x1;
            if (y1 > fBounds[b + 4]) fBounds[b + 4] = y1;
            if (z1 > fBounds[b + 5]) fBounds[b + 5] = z1;
        }

        for (int o = 0; o < OCTANT_COUNT; o++) {
            if (((nonEmptyMask >>> o) & 1) != 0) {
                int b = o * 6;
                outOctantPacked[o] = quantizeBounds(
                        fBounds[b], fBounds[b + 1], fBounds[b + 2],
                        fBounds[b + 3], fBounds[b + 4], fBounds[b + 5]);
            }
        }

        int offset = 0;
        for (int bucket = 0; bucket < BUCKET_COUNT; bucket++) {
            outBucketOffsets[bucket] = offset;
            offset += outBucketCounts[bucket];
        }

        if (outReorderedQuadIdx != null && quadCount > 0) {

            for (int i = 0; i < quadCount; i++) {
                float cx = (qMinX[i] + qMaxX[i]) * 0.5f;
                float cy = (qMinY[i] + qMaxY[i]) * 0.5f;
                float cz = (qMinZ[i] + qMaxZ[i]) * 0.5f;
                int oct = octantOf(cx, cy, cz);
                int dir = qDir[i] & 0xFF;
                if (dir > DIR_UNALIGNED) {
                    dir = DIR_UNALIGNED;
                }
                int bucket = oct * DIR_COUNT + dir;
                int dst = outBucketOffsets[bucket]++;
                outReorderedQuadIdx[dst] = i;
            }
            for (int bucket = 0; bucket < BUCKET_COUNT; bucket++) {
                outBucketOffsets[bucket] -= outBucketCounts[bucket];
            }
        }
        return nonEmptyMask;
    }

    public static int buildSectionBucketsZeroAlloc(
            float[] qMinX, float[] qMinY, float[] qMinZ,
            float[] qMaxX, float[] qMaxY, float[] qMaxZ,
            byte[] qDir, int quadCount,
            int[] outBucketOffsets, int[] outBucketCounts,
            int[] outOctantPacked, float[] outOctantFloatBounds,
            int[] outReorderedQuadIdx) {
        if (outOctantFloatBounds == null || outOctantFloatBounds.length < OCTANT_COUNT * 6) {
            throw new IllegalArgumentException("outOctantFloatBounds must have length >= 48");
        }
        return buildSectionBuckets(
                qMinX, qMinY, qMinZ, qMaxX, qMaxY, qMaxZ, qDir, quadCount,
                outBucketOffsets, outBucketCounts, outOctantPacked, outOctantFloatBounds,
                outReorderedQuadIdx);
    }

    public static int coalesceVisibleIntervals(
            double camLocalX, double camLocalY, double camLocalZ,
            int octantVisibilityMask,
            int[] octantPacked, float[] octantFloatBounds,
            int[] bucketOffsets, int[] bucketCounts,
            int[] outIntervalStarts, int[] outIntervalCounts) {
        int intervalCount = 0;
        int curStart = 0;
        int curEnd = 0;
        boolean open = false;

        for (int o = 0; o < OCTANT_COUNT; o++) {
            if (((octantVisibilityMask >>> o) & 1) == 0) {
                continue;
            }
            int packed = octantPacked[o];
            if (packed == PACKED_EMPTY) {
                continue;
            }
            int dirMask;
            if (octantFloatBounds != null) {
                int b = o * 6;
                dirMask = visibleDirMaskFloat(
                        camLocalX, camLocalY, camLocalZ,
                        octantFloatBounds[b], octantFloatBounds[b + 1], octantFloatBounds[b + 2],
                        octantFloatBounds[b + 3], octantFloatBounds[b + 4], octantFloatBounds[b + 5]);
            } else {
                dirMask = visibleDirMaskPacked(camLocalX, camLocalY, camLocalZ, packed);
            }
            int baseBucket = o * DIR_COUNT;
            for (int d = 0; d < DIR_COUNT; d++) {
                int cnt = bucketCounts[baseBucket + d];
                if (cnt == 0 || ((dirMask >>> d) & 1) == 0) {
                    continue;
                }
                int start = bucketOffsets[baseBucket + d];
                if (open && start == curEnd) {
                    curEnd = start + cnt;
                } else {
                    if (open) {
                        outIntervalStarts[intervalCount] = curStart;
                        outIntervalCounts[intervalCount] = curEnd - curStart;
                        intervalCount++;
                    }
                    curStart = start;
                    curEnd = start + cnt;
                    open = true;
                }
            }
        }
        if (open) {
            outIntervalStarts[intervalCount] = curStart;
            outIntervalCounts[intervalCount] = curEnd - curStart;
            intervalCount++;
        }
        return intervalCount;
    }

    public static int coalesceVisibleIntervalsPacked(
            double camLocalX, double camLocalY, double camLocalZ,
            int octantVisibilityMask,
            int[] octantPacked,
            int[] bucketOffsets, int[] bucketCounts,
            int[] outIntervalStarts, int[] outIntervalCounts) {
        return coalesceVisibleIntervals(
                camLocalX, camLocalY, camLocalZ, octantVisibilityMask,
                octantPacked, null, bucketOffsets, bucketCounts,
                outIntervalStarts, outIntervalCounts);
    }

    public static int computeSectionLevelDirMask(
            double camLocalX, double camLocalY, double camLocalZ,
            int[] octantPacked, float[] octantFloatBounds) {
        float minX = Float.POSITIVE_INFINITY, minY = minX, minZ = minX;
        float maxX = Float.NEGATIVE_INFINITY, maxY = maxX, maxZ = maxX;
        boolean any = false;
        for (int o = 0; o < OCTANT_COUNT; o++) {
            int p = octantPacked[o];
            if (p == PACKED_EMPTY) continue;
            any = true;
            if (octantFloatBounds != null) {
                int b = o * 6;
                minX = Math.min(minX, octantFloatBounds[b]);
                minY = Math.min(minY, octantFloatBounds[b + 1]);
                minZ = Math.min(minZ, octantFloatBounds[b + 2]);
                maxX = Math.max(maxX, octantFloatBounds[b + 3]);
                maxY = Math.max(maxY, octantFloatBounds[b + 4]);
                maxZ = Math.max(maxZ, octantFloatBounds[b + 5]);
            } else if (p == PACKED_UNBOUNDED) {
                return MASK_ALL_DIRS;
            } else {
                minX = Math.min(minX, unpackMinX(p));
                minY = Math.min(minY, unpackMinY(p));
                minZ = Math.min(minZ, unpackMinZ(p));
                maxX = Math.max(maxX, unpackMaxX(p));
                maxY = Math.max(maxY, unpackMaxY(p));
                maxZ = Math.max(maxZ, unpackMaxZ(p));
            }
        }
        if (!any) {
            return 0;
        }
        return visibleDirMaskFloat(camLocalX, camLocalY, camLocalZ, minX, minY, minZ, maxX, maxY, maxZ);
    }
}
