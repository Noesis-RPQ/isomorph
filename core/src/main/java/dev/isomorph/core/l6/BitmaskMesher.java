package dev.isomorph.core.l6;

import dev.isomorph.core.l5.QuadCodec16;
import java.nio.ByteBuffer;
import java.util.Arrays;

public final class BitmaskMesher {
    public static final int DIR_NEG_X = 0;
    public static final int DIR_POS_X = 1;
    public static final int DIR_NEG_Y = 2;
    public static final int DIR_POS_Y = 3;
    public static final int DIR_NEG_Z = 4;
    public static final int DIR_POS_Z = 5;

    public interface FaceEvaluator {
        boolean evaluate(int x, int y, int z, int dir, int[] out);
    }

    private final int[] colX = new int[18 * 18];

    private final int[] faceMasks = new int[6 * 16 * 16];

    private final int[] mergeRows = new int[16];
    private final long[] mergeKeys = new long[256];
    private final int[] evalOut = new int[12];

    private final int[] bucketOffsets = new int[6];
    private final int[] bucketCounts = new int[6];
    private int totalExposedFaces;
    private int totalUnitQuads;
    private int totalMergedQuads;
    private int totalFallbackFaces;

    public void resetOccupancy() {
        Arrays.fill(colX, 0);
    }

    public void setOpaquePadded(int px, int py, int pz) {
        colX[py * 18 + pz] |= (1 << px);
    }

    public void setOpaqueRowX(int py, int pz, int rowMask18) {
        colX[py * 18 + pz] = rowMask18;
    }

    public void loadOccupancy18(byte[] occ18) {
        int idx = 0;
        for (int row = 0; row < 324; row++) {
            int bits = 0;
            for (int px = 0; px < 18; px++, idx++) {
                if (occ18[idx] != 0) {
                    bits |= (1 << px);
                }
            }
            colX[row] = bits;
        }
    }

    public int extractExposedFaces() {

        Arrays.fill(faceMasks, 0, 2 * 256, 0);
        int exposed = 0;

        for (int y = 0; y < 16; y++) {
            int py = y + 1;
            int rowBase = py * 18;
            int rowBelow = (py - 1) * 18;
            int rowAbove = (py + 1) * 18;
            int negYBase = (DIR_NEG_Y * 16 + y) * 16;
            int posYBase = (DIR_POS_Y * 16 + y) * 16;

            for (int z = 0; z < 16; z++) {
                int pz = z + 1;
                int c = colX[rowBase + pz];
                if (c == 0) {
                    faceMasks[negYBase + z] = 0;
                    faceMasks[posYBase + z] = 0;
                    faceMasks[(DIR_NEG_Z * 16 + z) * 16 + y] = 0;
                    faceMasks[(DIR_POS_Z * 16 + z) * 16 + y] = 0;
                    continue;
                }

                int negY = ((c & ~colX[rowBelow + pz]) >>> 1) & 0xFFFF;
                int posY = ((c & ~colX[rowAbove + pz]) >>> 1) & 0xFFFF;
                int negZ = ((c & ~colX[rowBase + pz - 1]) >>> 1) & 0xFFFF;
                int posZ = ((c & ~colX[rowBase + pz + 1]) >>> 1) & 0xFFFF;

                faceMasks[negYBase + z] = negY;
                faceMasks[posYBase + z] = posY;
                faceMasks[(DIR_NEG_Z * 16 + z) * 16 + y] = negZ;
                faceMasks[(DIR_POS_Z * 16 + z) * 16 + y] = posZ;

                exposed += Integer.bitCount(negY) + Integer.bitCount(posY)
                        + Integer.bitCount(negZ) + Integer.bitCount(posZ);

                int negX = ((c & ~(c << 1)) >>> 1) & 0xFFFF;
                int posX = ((c & ~(c >>> 1)) >>> 1) & 0xFFFF;
                if ((negX | posX) != 0) {
                    int uBit = 1 << z;
                    for (int m = negX; m != 0; m &= m - 1) {
                        int x = Integer.numberOfTrailingZeros(m);
                        faceMasks[(DIR_NEG_X * 16 + x) * 16 + y] |= uBit;
                        exposed++;
                    }
                    for (int m = posX; m != 0; m &= m - 1) {
                        int x = Integer.numberOfTrailingZeros(m);
                        faceMasks[(DIR_POS_X * 16 + x) * 16 + y] |= uBit;
                        exposed++;
                    }
                }
            }
        }

        this.totalExposedFaces = exposed;
        return exposed;
    }

    public int meshSection(
            FaceEvaluator evaluator, boolean enableGreedyMerge,
            ByteBuffer dst, int dstByteOffset, int maxQuads) {
        extractExposedFaces();
        return meshExtracted(evaluator, enableGreedyMerge, dst, dstByteOffset, maxQuads);
    }

    public void includeBakedFace(int x, int y, int z, int dir) {
        int slice = dir < 2 ? x : dir < 4 ? y : z;
        int u = dir < 2 ? z : x;
        int v = dir == 2 || dir == 3 ? z : y;
        int index = (dir * 16 + slice) * 16 + v;
        int bit = 1 << u;
        if ((faceMasks[index] & bit) == 0) {
            faceMasks[index] |= bit;
            totalExposedFaces++;
        }
    }

    public int meshExtracted(
            FaceEvaluator evaluator, boolean enableGreedyMerge,
            ByteBuffer dst, int dstByteOffset, int maxQuads) {
        totalUnitQuads = 0;
        totalMergedQuads = 0;
        totalFallbackFaces = 0;
        Arrays.fill(bucketOffsets, 0);
        Arrays.fill(bucketCounts, 0);
        if (totalExposedFaces == 0) {
            return 0;
        }

        int emitted = 0;
        int[] out = this.evalOut;

        for (int dir = 0; dir < 6; dir++) {
            bucketOffsets[dir] = emitted;
            int dirStart = emitted;
            int dirBase = dir * 256;

            for (int slice = 0; slice < 16; slice++) {
                int sliceBase = dirBase + slice * 16;
                int sliceUnion = 0;
                for (int v = 0; v < 16; v++) {
                    sliceUnion |= faceMasks[sliceBase + v];
                }
                if (sliceUnion == 0) {
                    continue;
                }

                int mergeableAny = 0;
                Arrays.fill(mergeRows, 0);

                for (int v = 0; v < 16; v++) {
                    int rowBits = faceMasks[sliceBase + v];
                    if (rowBits == 0) continue;
                    int mRow = 0;
                    for (int m = rowBits; m != 0; m &= m - 1) {
                        int u = Integer.numberOfTrailingZeros(m);
                        int x, y, z;
                        if (dir <= DIR_POS_X) {
                            x = slice; y = v; z = u;
                        } else if (dir <= DIR_POS_Y) {
                            x = u; y = slice; z = v;
                        } else {
                            x = u; y = v; z = slice;
                        }

                        if (!evaluator.evaluate(x, y, z, dir, out)) {
                            totalFallbackFaces++;
                            continue;
                        }
                        int spriteId = out[0], uvPerm = out[1];
                        int l0 = out[2], l1 = out[3], l2 = out[4], l3 = out[5];
                        int rgb24 = out[6];
                        int a0 = out[7], a1 = out[8], a2 = out[9], a3 = out[10];
                        int flags4 = out[11];

                        boolean uniform = enableGreedyMerge
                                && l0 == l1 && l0 == l2 && l0 == l3
                                && a0 == a1 && a0 == a2 && a0 == a3;
                        if (uniform) {
                            int lCode = QuadCodec16.encodeLight12(l0);
                            int aCode = QuadCodec16.encodeAo(a0);
                            if ((lCode | aCode) >= 0 && (spriteId & ~0xFFF) == 0) {

                                long eqKey = (spriteId & 0xFFFL)
                                        | ((uvPerm & 7L) << 12)
                                        | ((rgb24 & 0xFFFFFFL) << 15)
                                        | ((lCode & 0xFFFL) << 39)
                                        | ((aCode & 0x1FL) << 51)
                                        | ((flags4 & 0xFL) << 56);
                                mergeKeys[(v << 4) | u] = eqKey;
                                mRow |= (1 << u);
                                continue;
                            }
                        }

                        if (emitted < maxQuads && QuadCodec16.encode(
                                x, y, z, boundary(x, y, z, dir), dir, spriteId, uvPerm,
                                l0, l1, l2, l3, rgb24, a0, a1, a2, a3, flags4,
                                dst, dstByteOffset + emitted * QuadCodec16.QUAD_BYTES)) {
                            emitted++;
                            totalUnitQuads++;
                        } else {
                            totalFallbackFaces++;
                        }
                    }
                    mergeRows[v] = mRow;
                    mergeableAny |= mRow;
                }

                if (mergeableAny == 0) {
                    continue;
                }

                for (int v = 0; v < 16; v++) {
                    while (mergeRows[v] != 0) {
                        int row = mergeRows[v];
                        int u0 = Integer.numberOfTrailingZeros(row);
                        long key = mergeKeys[(v << 4) | u0];

                        int w = 1;
                        while (u0 + w < 16 && ((row >>> (u0 + w)) & 1) != 0
                                && mergeKeys[(v << 4) | (u0 + w)] == key) {
                            w++;
                        }
                        int spanMask = ((1 << w) - 1) << u0;

                        int h = 1;
                        outerH:
                        while (v + h < 16 && (mergeRows[v + h] & spanMask) == spanMask) {
                            int rowOff = (v + h) << 4;
                            for (int du = 0; du < w; du++) {
                                if (mergeKeys[rowOff | (u0 + du)] != key) {
                                    break outerH;
                                }
                            }
                            h++;
                        }

                        for (int dv = 0; dv < h; dv++) {
                            mergeRows[v + dv] &= ~spanMask;
                        }

                        int x, y, z;
                        if (dir <= DIR_POS_X) {
                            x = slice; y = v; z = u0;
                        } else if (dir <= DIR_POS_Y) {
                            x = u0; y = slice; z = v;
                        } else {
                            x = u0; y = v; z = slice;
                        }

                        int spriteId = (int) (key & 0xFFFL);
                        int uvPerm = (int) ((key >>> 12) & 7L);
                        int rgb24 = (int) ((key >>> 15) & 0xFFFFFFL);
                        int lCode = (int) ((key >>> 39) & 0xFFFL);
                        int aCode = (int) ((key >>> 51) & 0x1FL);
                        int flags4 = (int) ((key >>> 56) & 0xFL);
                        int light = QuadCodec16.decodeLight12(lCode);
                        int ao = QuadCodec16.AO_LUT[aCode];

                        if (emitted < maxQuads) {
                            boolean ok = (w == 1 && h == 1)
                                    ? QuadCodec16.encode(
                                            x, y, z, boundary(x, y, z, dir), dir, spriteId, uvPerm,
                                            light, light, light, light, rgb24, ao, ao, ao, ao, flags4,
                                            dst, dstByteOffset + emitted * QuadCodec16.QUAD_BYTES)
                                    : QuadCodec16.encodeMerged(
                                            x, y, z, boundary(x, y, z, dir), dir, w, h, spriteId, uvPerm,
                                            light, rgb24, ao, flags4,
                                            dst, dstByteOffset + emitted * QuadCodec16.QUAD_BYTES);
                            if (ok) {
                                emitted++;
                                if (w == 1 && h == 1) totalUnitQuads++;
                                else totalMergedQuads++;
                            } else {
                                totalFallbackFaces += w * h;
                            }
                        } else {
                            totalFallbackFaces += w * h;
                        }
                    }
                }
            }
            bucketCounts[dir] = emitted - dirStart;
        }
        return emitted;
    }

    private static int boundary(int x, int y, int z, int dir) {
        int axis = dir < 2 ? x : dir < 4 ? y : z;
        return (axis + (dir & 1)) >>> 4;
    }

    public int bucketOffset(int dir) { return bucketOffsets[dir]; }
    public int bucketCount(int dir) { return bucketCounts[dir]; }
    public int totalExposedFaces() { return totalExposedFaces; }
    public int totalUnitQuads() { return totalUnitQuads; }
    public int totalMergedQuads() { return totalMergedQuads; }
    public int totalFallbackFaces() { return totalFallbackFaces; }

    public int faceRowMask(int dir, int slice, int v) {
        return faceMasks[(dir * 16 + slice) * 16 + v];
    }
}
