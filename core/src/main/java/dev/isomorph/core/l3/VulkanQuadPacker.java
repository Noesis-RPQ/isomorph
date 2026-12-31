package dev.isomorph.core.l3;

import java.nio.ByteBuffer;
import java.util.Arrays;

public final class VulkanQuadPacker {
    public static final int QUAD_BYTES = 16;
    public static final int QUAD_INTS = 4;
    public static final int VANILLA_QUAD_BYTES = 128;

    public static final int DIR_NEG_X = 0;
    public static final int DIR_POS_X = 1;
    public static final int DIR_NEG_Y = 2;
    public static final int DIR_POS_Y = 3;
    public static final int DIR_NEG_Z = 4;
    public static final int DIR_POS_Z = 5;

    public static final int MAX_SPRITE_ID = 0xFFFF;
    private static final int TOTAL_SLICES = 6 * 17;
    private static final int DEFAULT_SCRATCH_QUADS = 4096;

    private static final int SHIFT_Y = 5;
    private static final int SHIFT_Z = 10;
    private static final int SHIFT_W = 15;
    private static final int SHIFT_H = 19;
    private static final int SHIFT_DIR = 23;
    private static final int SHIFT_FLIP = 26;
    private static final int SHIFT_SHADE = 27;
    private static final int SHIFT_UV_PERM = 28;
    private static final int BIT_SMOOTH_LIGHT = 1 << 31;

    private static final int[] NORMAL_X = {-1, 1, 0, 0, 0, 0};
    private static final int[] NORMAL_Y = {0, 0, -1, 1, 0, 0};
    private static final int[] NORMAL_Z = {0, 0, 0, 0, -1, 1};
    private static final int[] PACKED_NORMALS = {
        0x00000081,
        0x0000007F,
        0x00008100,
        0x00007F00,
        0x00810000,
        0x007F0000
    };

    private final int[] sliceCounts = new int[TOTAL_SLICES];
    private final int[] sliceOffsets = new int[TOTAL_SLICES + 1];
    private final int[] sliceCursors = new int[TOTAL_SLICES];
    private final int[] rowOccupied = new int[16];
    private final int[] cellW0 = new int[256];
    private final int[] cellW1 = new int[256];
    private final int[] cellW2 = new int[256];
    private final int[] cellW3 = new int[256];
    private int[] sortedIdx;
    private int[] mergeW0;
    private int[] mergeW1;
    private int[] mergeW2;
    private int[] mergeW3;

    public VulkanQuadPacker() {
        this(DEFAULT_SCRATCH_QUADS);
    }

    public VulkanQuadPacker(int initialQuadCapacity) {
        int cap = Math.max(64, initialQuadCapacity);
        this.sortedIdx = new int[cap];
        this.mergeW0 = new int[cap];
        this.mergeW1 = new int[cap];
        this.mergeW2 = new int[cap];
        this.mergeW3 = new int[cap];
    }

    private void ensureScratchCapacity(int needed) {
        if (sortedIdx.length < needed) {
            int next = Math.max(needed, sortedIdx.length << 1);
            sortedIdx = new int[next];
            mergeW0 = new int[next];
            mergeW1 = new int[next];
            mergeW2 = new int[next];
            mergeW3 = new int[next];
        }
    }

    public static int packAoQuad(int ao0, int ao1, int ao2, int ao3) {
        return (ao0 & 0xF) | ((ao1 & 0xF) << 4) | ((ao2 & 0xF) << 8) | ((ao3 & 0xF) << 12);
    }

    public static int packUniformAo(int ao4) {
        return (ao4 & 0xF) * 0x1111;
    }

    public static boolean isUniformAo(int aoQuad) {
        int a0 = aoQuad & 0xF;
        return (aoQuad & 0xFFFF) == a0 * 0x1111;
    }

    public static int unpackAoCorner(int aoQuad, int corner) {
        return (aoQuad >>> (corner << 2)) & 0xF;
    }

    public static boolean isPackableSmoothLight(int packedLight) {
        return (packedLight & ~0x00F0_00F0) == 0;
    }

    public static int packSmoothLight4(int l0, int l1, int l2, int l3) {
        int c0 = ((l0 >>> 4) & 0xF) | (((l0 >>> 20) & 0xF) << 4);
        int c1 = ((l1 >>> 4) & 0xF) | (((l1 >>> 20) & 0xF) << 4);
        int c2 = ((l2 >>> 4) & 0xF) | (((l2 >>> 20) & 0xF) << 4);
        int c3 = ((l3 >>> 4) & 0xF) | (((l3 >>> 20) & 0xF) << 4);
        return c0 | (c1 << 8) | (c2 << 16) | (c3 << 24);
    }

    public static int unpackSmoothLightCorner(int w2, int corner) {
        int b = (w2 >>> (corner << 3)) & 0xFF;
        return ((b & 0xF) << 4) | ((b >>> 4) << 20);
    }

    private static boolean validateGeometry(int x, int y, int z, int width, int height, int faceDir) {
        if (x < 0 || x > 16 || y < 0 || y > 16 || z < 0 || z > 16
                || width < 1 || width > 16 || height < 1 || height > 16
                || faceDir < 0 || faceDir > 5) {
            return false;
        }
        if (faceDir <= DIR_POS_X) {
            return z + width <= 16 && y + height <= 16;
        }
        if (faceDir <= DIR_POS_Y) {
            return x + width <= 16 && z + height <= 16;
        }
        return x + width <= 16 && y + height <= 16;
    }

    public static boolean packQuad(
            int x, int y, int z, int width, int height,
            int faceDir, boolean flipDiag, boolean shadeFlag, int uvPerm,
            int spriteId, int aoQuad, int uniformLight, int argb,
            ByteBuffer dst, int dstByteOffset) {
        if (!validateGeometry(x, y, z, width, height, faceDir)
                || (spriteId & ~0xFFFF) != 0 || (uvPerm & ~7) != 0 || (aoQuad & ~0xFFFF) != 0) {
            return false;
        }
        int w0 = buildW0(x, y, z, width, height, faceDir, flipDiag, shadeFlag, uvPerm, false);
        int w1 = (spriteId & 0xFFFF) | ((aoQuad & 0xFFFF) << 16);
        dst.putInt(dstByteOffset, w0);
        dst.putInt(dstByteOffset + 4, w1);
        dst.putInt(dstByteOffset + 8, uniformLight);
        dst.putInt(dstByteOffset + 12, argb);
        return true;
    }

    public static boolean packQuad(
            int x, int y, int z, int width, int height,
            int faceDir, boolean flipDiag, boolean shadeFlag, int uvPerm,
            int spriteId, int aoQuad, int uniformLight, int argb,
            int[] dstWords, int dstIntOffset) {
        if (!validateGeometry(x, y, z, width, height, faceDir)
                || (spriteId & ~0xFFFF) != 0 || (uvPerm & ~7) != 0 || (aoQuad & ~0xFFFF) != 0) {
            return false;
        }
        dstWords[dstIntOffset]     = buildW0(x, y, z, width, height, faceDir, flipDiag, shadeFlag, uvPerm, false);
        dstWords[dstIntOffset + 1] = (spriteId & 0xFFFF) | ((aoQuad & 0xFFFF) << 16);
        dstWords[dstIntOffset + 2] = uniformLight;
        dstWords[dstIntOffset + 3] = argb;
        return true;
    }

    public static boolean packSmoothUnitQuad(
            int x, int y, int z,
            int faceDir, boolean flipDiag, boolean shadeFlag, int uvPerm,
            int spriteId,
            int ao0, int ao1, int ao2, int ao3,
            int l0, int l1, int l2, int l3,
            int argb,
            ByteBuffer dst, int dstByteOffset) {
        if (!validateGeometry(x, y, z, 1, 1, faceDir)
                || (spriteId & ~0xFFFF) != 0 || (uvPerm & ~7) != 0
                || ((ao0 | ao1 | ao2 | ao3) & ~0xF) != 0) {
            return false;
        }
        int aoQuad = packAoQuad(ao0, ao1, ao2, ao3);
        if (l0 == l1 && l0 == l2 && l0 == l3) {
            return packQuad(x, y, z, 1, 1, faceDir, flipDiag, shadeFlag, uvPerm,
                    spriteId, aoQuad, l0, argb, dst, dstByteOffset);
        }
        if (!isPackableSmoothLight(l0) || !isPackableSmoothLight(l1)
                || !isPackableSmoothLight(l2) || !isPackableSmoothLight(l3)) {
            return false;
        }
        int w0 = buildW0(x, y, z, 1, 1, faceDir, flipDiag, shadeFlag, uvPerm, true);
        int w1 = (spriteId & 0xFFFF) | (aoQuad << 16);
        int w2 = packSmoothLight4(l0, l1, l2, l3);
        dst.putInt(dstByteOffset, w0);
        dst.putInt(dstByteOffset + 4, w1);
        dst.putInt(dstByteOffset + 8, w2);
        dst.putInt(dstByteOffset + 12, argb);
        return true;
    }

    public static boolean packSmoothUnitQuad(
            int x, int y, int z,
            int faceDir, boolean flipDiag, boolean shadeFlag, int uvPerm,
            int spriteId,
            int ao0, int ao1, int ao2, int ao3,
            int l0, int l1, int l2, int l3,
            int argb,
            int[] dstWords, int dstIntOffset) {
        if (!validateGeometry(x, y, z, 1, 1, faceDir)
                || (spriteId & ~0xFFFF) != 0 || (uvPerm & ~7) != 0
                || ((ao0 | ao1 | ao2 | ao3) & ~0xF) != 0) {
            return false;
        }
        int aoQuad = packAoQuad(ao0, ao1, ao2, ao3);
        if (l0 == l1 && l0 == l2 && l0 == l3) {
            return packQuad(x, y, z, 1, 1, faceDir, flipDiag, shadeFlag, uvPerm,
                    spriteId, aoQuad, l0, argb, dstWords, dstIntOffset);
        }
        if (!isPackableSmoothLight(l0) || !isPackableSmoothLight(l1)
                || !isPackableSmoothLight(l2) || !isPackableSmoothLight(l3)) {
            return false;
        }
        dstWords[dstIntOffset]     = buildW0(x, y, z, 1, 1, faceDir, flipDiag, shadeFlag, uvPerm, true);
        dstWords[dstIntOffset + 1] = (spriteId & 0xFFFF) | (aoQuad << 16);
        dstWords[dstIntOffset + 2] = packSmoothLight4(l0, l1, l2, l3);
        dstWords[dstIntOffset + 3] = argb;
        return true;
    }

    private static int buildW0(
            int x, int y, int z, int width, int height,
            int faceDir, boolean flipDiag, boolean shadeFlag, int uvPerm, boolean smoothLight) {
        return (x & 0x1F)
                | ((y & 0x1F) << SHIFT_Y)
                | ((z & 0x1F) << SHIFT_Z)
                | (((width - 1) & 0xF) << SHIFT_W)
                | (((height - 1) & 0xF) << SHIFT_H)
                | ((faceDir & 7) << SHIFT_DIR)
                | (flipDiag ? (1 << SHIFT_FLIP) : 0)
                | (shadeFlag ? (1 << SHIFT_SHADE) : 0)
                | ((uvPerm & 7) << SHIFT_UV_PERM)
                | (smoothLight ? BIT_SMOOTH_LIGHT : 0);
    }

    public static int x(int w0) { return w0 & 0x1F; }
    public static int y(int w0) { return (w0 >>> SHIFT_Y) & 0x1F; }
    public static int z(int w0) { return (w0 >>> SHIFT_Z) & 0x1F; }
    public static int width(int w0) { return ((w0 >>> SHIFT_W) & 0xF) + 1; }
    public static int height(int w0) { return ((w0 >>> SHIFT_H) & 0xF) + 1; }
    public static int faceDir(int w0) { return (w0 >>> SHIFT_DIR) & 7; }
    public static boolean flipDiag(int w0) { return ((w0 >>> SHIFT_FLIP) & 1) != 0; }
    public static boolean shadeFlag(int w0) { return ((w0 >>> SHIFT_SHADE) & 1) != 0; }
    public static int uvPerm(int w0) { return (w0 >>> SHIFT_UV_PERM) & 7; }
    public static boolean isSmoothLight(int w0) { return (w0 & BIT_SMOOTH_LIGHT) != 0; }

    public static int spriteId(int w1) { return w1 & 0xFFFF; }
    public static int aoQuad(int w1) { return (w1 >>> 16) & 0xFFFF; }
    public static int argb(int w3) { return w3; }

    public static int planeCoord(int w0) {
        int dir = faceDir(w0);
        return dir <= DIR_POS_X ? x(w0) : dir <= DIR_POS_Y ? y(w0) : z(w0);
    }

    public static int uOrigin(int w0) {
        int dir = faceDir(w0);
        return dir <= DIR_POS_X ? z(w0) : x(w0);
    }

    public static int vOrigin(int w0) {
        int dir = faceDir(w0);
        return (dir == DIR_NEG_Y || dir == DIR_POS_Y) ? z(w0) : y(w0);
    }

    public static int normalX(int faceDir) { return NORMAL_X[faceDir]; }
    public static int normalY(int faceDir) { return NORMAL_Y[faceDir]; }
    public static int normalZ(int faceDir) { return NORMAL_Z[faceDir]; }
    public static int packedNormal(int faceDir) { return PACKED_NORMALS[faceDir]; }

    public static int cornerLight(int w0, int w2, int corner) {
        return isSmoothLight(w0) ? unpackSmoothLightCorner(w2, corner) : w2;
    }

    public static int cornerAo(int w1, int corner) {
        return unpackAoCorner(aoQuad(w1), corner);
    }

    public static void expandQuad(
            ByteBuffer src, int byteOffset,
            float[] outPos12, float[] outUv8, int[] outLight4, int[] outAo4, int[] outTriIdx6) {
        expandQuad(
                src.getInt(byteOffset),
                src.getInt(byteOffset + 4),
                src.getInt(byteOffset + 8),
                src.getInt(byteOffset + 12),
                outPos12, outUv8, outLight4, outAo4, outTriIdx6);
    }

    public static void expandQuad(
            int w0, int w1, int w2, int w3,
            float[] outPos12, float[] outUv8, int[] outLight4, int[] outAo4, int[] outTriIdx6) {
        int qx = x(w0);
        int qy = y(w0);
        int qz = z(w0);
        int w = width(w0);
        int h = height(w0);
        int dir = faceDir(w0);
        int perm = uvPerm(w0);
        boolean smooth = isSmoothLight(w0);
        int aoQ = aoQuad(w1);

        boolean altWinding = (dir == DIR_POS_X || dir == DIR_POS_Y || dir == DIR_NEG_Z);
        int du0 = 0, dv0 = 0;
        int du1 = altWinding ? 0 : w, dv1 = altWinding ? h : 0;
        int du2 = w, dv2 = h;
        int du3 = altWinding ? w : 0, dv3 = altWinding ? 0 : h;

        if (outPos12 != null) {
            writeCornerPos(outPos12, 0, dir, qx, qy, qz, du0, dv0);
            writeCornerPos(outPos12, 3, dir, qx, qy, qz, du1, dv1);
            writeCornerPos(outPos12, 6, dir, qx, qy, qz, du2, dv2);
            writeCornerPos(outPos12, 9, dir, qx, qy, qz, du3, dv3);
        }
        if (outUv8 != null) {
            writeCornerUv(outUv8, 0, du0, dv0, w, h, perm);
            writeCornerUv(outUv8, 2, du1, dv1, w, h, perm);
            writeCornerUv(outUv8, 4, du2, dv2, w, h, perm);
            writeCornerUv(outUv8, 6, du3, dv3, w, h, perm);
        }
        if (outLight4 != null) {
            if (smooth) {
                outLight4[0] = unpackSmoothLightCorner(w2, 0);
                outLight4[1] = unpackSmoothLightCorner(w2, 1);
                outLight4[2] = unpackSmoothLightCorner(w2, 2);
                outLight4[3] = unpackSmoothLightCorner(w2, 3);
            } else {
                outLight4[0] = w2;
                outLight4[1] = w2;
                outLight4[2] = w2;
                outLight4[3] = w2;
            }
        }
        if (outAo4 != null) {
            outAo4[0] = aoQ & 0xF;
            outAo4[1] = (aoQ >>> 4) & 0xF;
            outAo4[2] = (aoQ >>> 8) & 0xF;
            outAo4[3] = (aoQ >>> 12) & 0xF;
        }
        if (outTriIdx6 != null) {
            if (flipDiag(w0)) {
                outTriIdx6[0] = 1; outTriIdx6[1] = 2; outTriIdx6[2] = 3;
                outTriIdx6[3] = 1; outTriIdx6[4] = 3; outTriIdx6[5] = 0;
            } else {
                outTriIdx6[0] = 0; outTriIdx6[1] = 1; outTriIdx6[2] = 2;
                outTriIdx6[3] = 0; outTriIdx6[4] = 2; outTriIdx6[5] = 3;
            }
        }
    }

    private static void writeCornerPos(
            float[] outPos12, int off, int dir, int qx, int qy, int qz, int du, int dv) {
        if (dir <= DIR_POS_X) {
            outPos12[off]     = qx;
            outPos12[off + 1] = qy + dv;
            outPos12[off + 2] = qz + du;
        } else if (dir <= DIR_POS_Y) {
            outPos12[off]     = qx + du;
            outPos12[off + 1] = qy;
            outPos12[off + 2] = qz + dv;
        } else {
            outPos12[off]     = qx + du;
            outPos12[off + 1] = qy + dv;
            outPos12[off + 2] = qz;
        }
    }

    private static void writeCornerUv(
            float[] outUv8, int off, int du, int dv, int w, int h, int uvPerm) {
        int u = (uvPerm & 1) != 0 ? (w - du) : du;
        int v = (uvPerm & 2) != 0 ? (h - dv) : dv;
        if ((uvPerm & 4) != 0) {
            outUv8[off]     = v;
            outUv8[off + 1] = u;
        } else {
            outUv8[off]     = u;
            outUv8[off + 1] = v;
        }
    }

    public int greedyMergeAxisAlignedQuads(
            ByteBuffer srcQuads, int srcByteOffset, int quadCount,
            ByteBuffer dstQuads, int dstByteOffset) {
        if (quadCount <= 0) {
            return 0;
        }
        ensureScratchCapacity(quadCount);
        Arrays.fill(sliceCounts, 0);

        int emitted = 0;
        int mergeableCount = 0;

        for (int i = 0; i < quadCount; i++) {
            int p = srcByteOffset + (i << 4);
            int w0 = srcQuads.getInt(p);
            int w1 = srcQuads.getInt(p + 4);
            int w2 = srcQuads.getInt(p + 8);
            int w3 = srcQuads.getInt(p + 12);
            if (!isMergeableUnitQuad(w0, w1)) {
                emitQuad(dstQuads, dstByteOffset + (emitted << 4), w0, w1, w2, w3);
                emitted++;
                continue;
            }
            int slice = faceDir(w0) * 17 + planeCoord(w0);
            sliceCounts[slice]++;
            mergeW0[mergeableCount] = w0;
            mergeW1[mergeableCount] = w1;
            mergeW2[mergeableCount] = w2;
            mergeW3[mergeableCount] = w3;
            mergeableCount++;
        }

        if (mergeableCount == 0) {
            return emitted;
        }

        int sum = 0;
        for (int s = 0; s < TOTAL_SLICES; s++) {
            sliceOffsets[s] = sum;
            sliceCursors[s] = sum;
            sum += sliceCounts[s];
        }
        sliceOffsets[TOTAL_SLICES] = sum;

        for (int i = 0; i < mergeableCount; i++) {
            int w0 = mergeW0[i];
            int slice = faceDir(w0) * 17 + planeCoord(w0);
            sortedIdx[sliceCursors[slice]++] = i;
        }

        for (int s = 0; s < TOTAL_SLICES; s++) {
            int start = sliceOffsets[s];
            int end = sliceOffsets[s + 1];
            if (start == end) {
                continue;
            }
            if (end - start == 1) {
                int q = sortedIdx[start];
                emitQuad(dstQuads, dstByteOffset + (emitted << 4),
                        mergeW0[q], mergeW1[q], mergeW2[q], mergeW3[q]);
                emitted++;
                continue;
            }

            Arrays.fill(rowOccupied, 0);
            for (int k = start; k < end; k++) {
                int q = sortedIdx[k];
                int w0 = mergeW0[q];
                int u = uOrigin(w0);
                int v = vOrigin(w0);
                int bit = 1 << u;
                if ((rowOccupied[v] & bit) != 0) {

                    emitQuad(dstQuads, dstByteOffset + (emitted << 4),
                            w0, mergeW1[q], mergeW2[q], mergeW3[q]);
                    emitted++;
                } else {
                    rowOccupied[v] |= bit;
                    int cell = (v << 4) | u;
                    cellW0[cell] = w0;
                    cellW1[cell] = mergeW1[q];
                    cellW2[cell] = mergeW2[q];
                    cellW3[cell] = mergeW3[q];
                }
            }

            for (int v = 0; v < 16; v++) {
                int rowMask;
                while ((rowMask = rowOccupied[v]) != 0) {
                    int u = Integer.numberOfTrailingZeros(rowMask);
                    int seedCell = (v << 4) | u;
                    int sw0 = cellW0[seedCell];
                    int sw1 = cellW1[seedCell];
                    int sw2 = cellW2[seedCell];
                    int sw3 = cellW3[seedCell];
                    int seedMeta = sw0 >>> SHIFT_DIR;

                    int w = 1;
                    while (u + w < 16 && ((rowMask >>> (u + w)) & 1) != 0) {
                        int cIdx = seedCell + w;
                        if ((cellW0[cIdx] >>> SHIFT_DIR) != seedMeta
                                || cellW1[cIdx] != sw1
                                || cellW2[cIdx] != sw2
                                || cellW3[cIdx] != sw3) {
                            break;
                        }
                        w++;
                    }

                    int runMask = ((1 << w) - 1) << u;

                    int h = 1;
                    while (v + h < 16 && (rowOccupied[v + h] & runMask) == runMask) {
                        int rowBase = ((v + h) << 4) | u;
                        boolean allMatch = true;
                        for (int dx = 0; dx < w; dx++) {
                            int cIdx = rowBase + dx;
                            if ((cellW0[cIdx] >>> SHIFT_DIR) != seedMeta
                                    || cellW1[cIdx] != sw1
                                    || cellW2[cIdx] != sw2
                                    || cellW3[cIdx] != sw3) {
                                allMatch = false;
                                break;
                            }
                        }
                        if (!allMatch) {
                            break;
                        }
                        h++;
                    }

                    for (int dy = 0; dy < h; dy++) {
                        rowOccupied[v + dy] &= ~runMask;
                    }

                    int mergedW0 = (sw0 & ~(0xFF << SHIFT_W))
                            | (((w - 1) & 0xF) << SHIFT_W)
                            | (((h - 1) & 0xF) << SHIFT_H);
                    emitQuad(dstQuads, dstByteOffset + (emitted << 4), mergedW0, sw1, sw2, sw3);
                    emitted++;
                }
            }
        }
        return emitted;
    }

    public int greedyMergeAxisAlignedQuads(
            int[] srcWords, int srcIntOffset, int quadCount,
            int[] dstWords, int dstIntOffset) {
        if (quadCount <= 0) {
            return 0;
        }
        ensureScratchCapacity(quadCount);
        Arrays.fill(sliceCounts, 0);

        int emitted = 0;
        int mergeableCount = 0;

        for (int i = 0; i < quadCount; i++) {
            int p = srcIntOffset + (i << 2);
            int w0 = srcWords[p];
            int w1 = srcWords[p + 1];
            int w2 = srcWords[p + 2];
            int w3 = srcWords[p + 3];
            if (!isMergeableUnitQuad(w0, w1)) {
                emitQuad(dstWords, dstIntOffset + (emitted << 2), w0, w1, w2, w3);
                emitted++;
                continue;
            }
            int slice = faceDir(w0) * 17 + planeCoord(w0);
            sliceCounts[slice]++;
            mergeW0[mergeableCount] = w0;
            mergeW1[mergeableCount] = w1;
            mergeW2[mergeableCount] = w2;
            mergeW3[mergeableCount] = w3;
            mergeableCount++;
        }

        if (mergeableCount == 0) {
            return emitted;
        }

        int sum = 0;
        for (int s = 0; s < TOTAL_SLICES; s++) {
            sliceOffsets[s] = sum;
            sliceCursors[s] = sum;
            sum += sliceCounts[s];
        }
        sliceOffsets[TOTAL_SLICES] = sum;

        for (int i = 0; i < mergeableCount; i++) {
            int w0 = mergeW0[i];
            int slice = faceDir(w0) * 17 + planeCoord(w0);
            sortedIdx[sliceCursors[slice]++] = i;
        }

        for (int s = 0; s < TOTAL_SLICES; s++) {
            int start = sliceOffsets[s];
            int end = sliceOffsets[s + 1];
            if (start == end) {
                continue;
            }
            if (end - start == 1) {
                int q = sortedIdx[start];
                emitQuad(dstWords, dstIntOffset + (emitted << 2),
                        mergeW0[q], mergeW1[q], mergeW2[q], mergeW3[q]);
                emitted++;
                continue;
            }

            Arrays.fill(rowOccupied, 0);
            for (int k = start; k < end; k++) {
                int q = sortedIdx[k];
                int w0 = mergeW0[q];
                int u = uOrigin(w0);
                int v = vOrigin(w0);
                int bit = 1 << u;
                if ((rowOccupied[v] & bit) != 0) {
                    emitQuad(dstWords, dstIntOffset + (emitted << 2),
                            w0, mergeW1[q], mergeW2[q], mergeW3[q]);
                    emitted++;
                } else {
                    rowOccupied[v] |= bit;
                    int cell = (v << 4) | u;
                    cellW0[cell] = w0;
                    cellW1[cell] = mergeW1[q];
                    cellW2[cell] = mergeW2[q];
                    cellW3[cell] = mergeW3[q];
                }
            }

            for (int v = 0; v < 16; v++) {
                int rowMask;
                while ((rowMask = rowOccupied[v]) != 0) {
                    int u = Integer.numberOfTrailingZeros(rowMask);
                    int seedCell = (v << 4) | u;
                    int sw0 = cellW0[seedCell];
                    int sw1 = cellW1[seedCell];
                    int sw2 = cellW2[seedCell];
                    int sw3 = cellW3[seedCell];
                    int seedMeta = sw0 >>> SHIFT_DIR;

                    int w = 1;
                    while (u + w < 16 && ((rowMask >>> (u + w)) & 1) != 0) {
                        int cIdx = seedCell + w;
                        if ((cellW0[cIdx] >>> SHIFT_DIR) != seedMeta
                                || cellW1[cIdx] != sw1
                                || cellW2[cIdx] != sw2
                                || cellW3[cIdx] != sw3) {
                            break;
                        }
                        w++;
                    }

                    int runMask = ((1 << w) - 1) << u;
                    int h = 1;
                    while (v + h < 16 && (rowOccupied[v + h] & runMask) == runMask) {
                        int rowBase = ((v + h) << 4) | u;
                        boolean allMatch = true;
                        for (int dx = 0; dx < w; dx++) {
                            int cIdx = rowBase + dx;
                            if ((cellW0[cIdx] >>> SHIFT_DIR) != seedMeta
                                    || cellW1[cIdx] != sw1
                                    || cellW2[cIdx] != sw2
                                    || cellW3[cIdx] != sw3) {
                                allMatch = false;
                                break;
                            }
                        }
                        if (!allMatch) {
                            break;
                        }
                        h++;
                    }

                    for (int dy = 0; dy < h; dy++) {
                        rowOccupied[v + dy] &= ~runMask;
                    }

                    int mergedW0 = (sw0 & ~(0xFF << SHIFT_W))
                            | (((w - 1) & 0xF) << SHIFT_W)
                            | (((h - 1) & 0xF) << SHIFT_H);
                    emitQuad(dstWords, dstIntOffset + (emitted << 2), mergedW0, sw1, sw2, sw3);
                    emitted++;
                }
            }
        }
        return emitted;
    }

    private static boolean isMergeableUnitQuad(int w0, int w1) {
        return !isSmoothLight(w0)
                && ((w0 >>> SHIFT_W) & 0xFF) == 0
                && isUniformAo(aoQuad(w1));
    }

    private static void emitQuad(ByteBuffer dst, int off, int w0, int w1, int w2, int w3) {
        dst.putInt(off, w0);
        dst.putInt(off + 4, w1);
        dst.putInt(off + 8, w2);
        dst.putInt(off + 12, w3);
    }

    private static void emitQuad(int[] dst, int off, int w0, int w1, int w2, int w3) {
        dst[off]     = w0;
        dst[off + 1] = w1;
        dst[off + 2] = w2;
        dst[off + 3] = w3;
    }
}
