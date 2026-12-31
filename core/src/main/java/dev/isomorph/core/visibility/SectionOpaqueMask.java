package dev.isomorph.core.visibility;

import java.util.Arrays;

public final class SectionOpaqueMask {
    public static final int WORDS = 64;
    public static final int VOXELS = 4096;

    public static final int SUMMARY_EMPTY = 0;
    public static final int SUMMARY_MIXED = 1;
    public static final int SUMMARY_ALL_SOLID = 2;

    public static final int FACE_NEG_X = 1;
    public static final int FACE_POS_X = 2;
    public static final int FACE_NEG_Y = 4;
    public static final int FACE_POS_Y = 8;
    public static final int FACE_NEG_Z = 16;
    public static final int FACE_POS_Z = 32;
    public static final int FULL_FACE_MASK = 63;

    private static final long Z4_LANE_MASK = 0x0001_0001_0001_0001L;
    private static final long Z4_HI_LANE_MASK = 0x8000_8000_8000_8000L;
    private static final long Z4_GATHER_MUL = 0x0001_0002_0004_0008L;

    private SectionOpaqueMask() {}

    public static int voxelIndex(int lx, int ly, int lz) {
        return (ly << 8) | (lz << 4) | lx;
    }

    public static int wordIndex(int ly, int lz) {
        return (ly << 2) | (lz >>> 2);
    }

    public static int bitIndex(int lx, int lz) {
        return ((lz & 3) << 4) | lx;
    }

    public static int index27(int rx, int rsy, int rz) {
        return (rsy * 3 + rz) * 3 + rx;
    }

    public static void setBit(long[] mask64, int lx, int ly, int lz, boolean solid) {
        int w = (ly << 2) | (lz >>> 2);
        long bit = 1L << (((lz & 3) << 4) | lx);
        if (solid) {
            mask64[w] |= bit;
        } else {
            mask64[w] &= ~bit;
        }
    }

    public static boolean getBit(long[] mask64, int lx, int ly, int lz) {
        int w = (ly << 2) | (lz >>> 2);
        int b = ((lz & 3) << 4) | lx;
        return ((mask64[w] >>> b) & 1L) != 0L;
    }

    public static void fillEmpty(long[] mask64) {
        Arrays.fill(mask64, 0, WORDS, 0L);
    }

    public static void fillAllSolid(long[] mask64) {
        Arrays.fill(mask64, 0, WORDS, -1L);
    }

    public static long[] createAllSolidMask() {
        long[] m = new long[WORDS];
        Arrays.fill(m, -1L);
        return m;
    }

    public static boolean isEmpty(long[] mask64) {
        if (mask64 == null) {
            return true;
        }
        long acc = 0L;
        for (int i = 0; i < WORDS; i++) {
            acc |= mask64[i];
        }
        return acc == 0L;
    }

    public static boolean isFull(long[] mask64) {
        if (mask64 == null) {
            return false;
        }
        long acc = -1L;
        for (int i = 0; i < WORDS; i++) {
            acc &= mask64[i];
        }
        return acc == -1L;
    }

    public static int classify(long[] mask64) {
        if (mask64 == null) {
            return SUMMARY_EMPTY;
        }
        long orAcc = 0L;
        long andAcc = -1L;
        for (int i = 0; i < WORDS; i++) {
            long w = mask64[i];
            orAcc |= w;
            andAcc &= w;
        }
        if (orAcc == 0L) {
            return SUMMARY_EMPTY;
        }
        return andAcc == -1L ? SUMMARY_ALL_SOLID : SUMMARY_MIXED;
    }

    public static int popCount(long[] mask64) {
        if (mask64 == null) {
            return 0;
        }
        int sum = 0;
        for (int i = 0; i < WORDS; i++) {
            sum += Long.bitCount(mask64[i]);
        }
        return sum;
    }

    public static int computeFullFaceMask(long[] mask) {
        if (mask == null || mask.length < WORDS) {
            return 0;
        }
        long xAnd = -1L;
        long negZAnd = -1L;
        long posZAnd = -1L;
        for (int w = 0; w < WORDS; w += 4) {
            long w0 = mask[w];
            long w1 = mask[w + 1];
            long w2 = mask[w + 2];
            long w3 = mask[w + 3];
            negZAnd &= w0;
            posZAnd &= w3;
            xAnd &= w0 & w1 & w2 & w3;
        }
        long negYAnd = mask[0] & mask[1] & mask[2] & mask[3];
        long posYAnd = mask[60] & mask[61] & mask[62] & mask[63];

        int faces = 0;
        if ((xAnd & Z4_LANE_MASK) == Z4_LANE_MASK) {
            faces |= FACE_NEG_X;
        }
        if ((xAnd & Z4_HI_LANE_MASK) == Z4_HI_LANE_MASK) {
            faces |= FACE_POS_X;
        }
        if (negYAnd == -1L) {
            faces |= FACE_NEG_Y;
        }
        if (posYAnd == -1L) {
            faces |= FACE_POS_Y;
        }
        if ((negZAnd & 0xFFFFL) == 0xFFFFL) {
            faces |= FACE_NEG_Z;
        }
        if ((posZAnd >>> 48) == 0xFFFFL) {
            faces |= FACE_POS_Z;
        }
        return faces;
    }

    public static int buildFromPalette(int[] unpacked4096, long[] paletteSolidBits, long[] outMask64) {
        int palWords = paletteSolidBits.length;
        if (palWords == 0) {
            fillEmpty(outMask64);
            return SUMMARY_EMPTY;
        }
        if (palWords == 1) {
            long pal0 = paletteSolidBits[0];
            if (pal0 == 0L) {
                fillEmpty(outMask64);
                return SUMMARY_EMPTY;
            }
            if (pal0 == -1L) {
                fillAllSolid(outMask64);
                return SUMMARY_ALL_SOLID;
            }
            return buildFromSingleWordPalette(unpacked4096, pal0, outMask64);
        }
        long palOr = 0L;
        long palAnd = -1L;
        for (int i = 0; i < palWords; i++) {
            long pw = paletteSolidBits[i];
            palOr |= pw;
            palAnd &= pw;
        }
        if (palOr == 0L) {
            fillEmpty(outMask64);
            return SUMMARY_EMPTY;
        }
        if (palAnd == -1L) {
            fillAllSolid(outMask64);
            return SUMMARY_ALL_SOLID;
        }
        return buildFromMultiWordPalette(unpacked4096, paletteSolidBits, outMask64);
    }

    public static int buildFromPalette(
            int[] unpacked4096, long[] paletteSolidBits, int paletteSize, long[] outMask64) {
        if (paletteSize <= 0 || paletteSolidBits.length == 0) {
            fillEmpty(outMask64);
            return SUMMARY_EMPTY;
        }
        int fullWords = paletteSize >>> 6;
        int remBits = paletteSize & 63;
        boolean anyOne = false;
        boolean anyZero = false;
        for (int i = 0; i < fullWords; i++) {
            long pw = paletteSolidBits[i];
            if (pw != 0L) anyOne = true;
            if (pw != -1L) anyZero = true;
        }
        if (remBits != 0) {
            long mask = (1L << remBits) - 1L;
            long pw = paletteSolidBits[fullWords] & mask;
            if (pw != 0L) anyOne = true;
            if (pw != mask) anyZero = true;
        }
        if (!anyOne) {
            fillEmpty(outMask64);
            return SUMMARY_EMPTY;
        }
        if (!anyZero) {
            fillAllSolid(outMask64);
            return SUMMARY_ALL_SOLID;
        }
        if (paletteSize <= 64) {
            return buildFromSingleWordPalette(unpacked4096, paletteSolidBits[0], outMask64);
        }
        return buildFromMultiWordPalette(unpacked4096, paletteSolidBits, outMask64);
    }

    public static int buildFromPalette(int[] unpacked4096, boolean[] paletteSolid, long[] outMask64) {
        int palLen = paletteSolid.length;
        if (palLen == 0) {
            fillEmpty(outMask64);
            return SUMMARY_EMPTY;
        }
        if (palLen <= 64) {
            long pal0 = 0L;
            for (int i = 0; i < palLen; i++) {
                if (paletteSolid[i]) {
                    pal0 |= 1L << i;
                }
            }
            if (pal0 == 0L) {
                fillEmpty(outMask64);
                return SUMMARY_EMPTY;
            }
            long allMask = palLen == 64 ? -1L : ((1L << palLen) - 1L);
            if (pal0 == allMask) {
                fillAllSolid(outMask64);
                return SUMMARY_ALL_SOLID;
            }
            return buildFromSingleWordPalette(unpacked4096, pal0, outMask64);
        }
        boolean anyOne = false;
        boolean anyZero = false;
        for (int i = 0; i < palLen; i++) {
            if (paletteSolid[i]) {
                anyOne = true;
            } else {
                anyZero = true;
            }
        }
        if (!anyOne) {
            fillEmpty(outMask64);
            return SUMMARY_EMPTY;
        }
        if (!anyZero) {
            fillAllSolid(outMask64);
            return SUMMARY_ALL_SOLID;
        }
        long orAcc = 0L;
        long andAcc = -1L;
        for (int w = 0; w < WORDS; w++) {
            int base = w << 6;
            long word = 0L;
            for (int b = 0; b < 64; b += 4) {
                if (paletteSolid[unpacked4096[base + b]])     word |= 1L << b;
                if (paletteSolid[unpacked4096[base + b + 1]]) word |= 1L << (b + 1);
                if (paletteSolid[unpacked4096[base + b + 2]]) word |= 1L << (b + 2);
                if (paletteSolid[unpacked4096[base + b + 3]]) word |= 1L << (b + 3);
            }
            outMask64[w] = word;
            orAcc |= word;
            andAcc &= word;
        }
        if (orAcc == 0L) return SUMMARY_EMPTY;
        return andAcc == -1L ? SUMMARY_ALL_SOLID : SUMMARY_MIXED;
    }

    private static int buildFromSingleWordPalette(int[] unpacked4096, long pal0, long[] outMask64) {
        long orAcc = 0L;
        long andAcc = -1L;
        for (int w = 0; w < WORDS; w++) {
            int base = w << 6;
            long word = 0L;
            for (int b = 0; b < 64; b += 4) {
                word |= ((pal0 >>> unpacked4096[base + b]) & 1L) << b;
                word |= ((pal0 >>> unpacked4096[base + b + 1]) & 1L) << (b + 1);
                word |= ((pal0 >>> unpacked4096[base + b + 2]) & 1L) << (b + 2);
                word |= ((pal0 >>> unpacked4096[base + b + 3]) & 1L) << (b + 3);
            }
            outMask64[w] = word;
            orAcc |= word;
            andAcc &= word;
        }
        if (orAcc == 0L) return SUMMARY_EMPTY;
        return andAcc == -1L ? SUMMARY_ALL_SOLID : SUMMARY_MIXED;
    }

    private static int buildFromMultiWordPalette(
            int[] unpacked4096, long[] paletteSolidBits, long[] outMask64) {
        long orAcc = 0L;
        long andAcc = -1L;
        for (int w = 0; w < WORDS; w++) {
            int base = w << 6;
            long word = 0L;
            for (int b = 0; b < 64; b += 4) {
                int p0 = unpacked4096[base + b];
                int p1 = unpacked4096[base + b + 1];
                int p2 = unpacked4096[base + b + 2];
                int p3 = unpacked4096[base + b + 3];
                word |= ((paletteSolidBits[p0 >>> 6] >>> p0) & 1L) << b;
                word |= ((paletteSolidBits[p1 >>> 6] >>> p1) & 1L) << (b + 1);
                word |= ((paletteSolidBits[p2 >>> 6] >>> p2) & 1L) << (b + 2);
                word |= ((paletteSolidBits[p3 >>> 6] >>> p3) & 1L) << (b + 3);
            }
            outMask64[w] = word;
            orAcc |= word;
            andAcc &= word;
        }
        if (orAcc == 0L) return SUMMARY_EMPTY;
        return andAcc == -1L ? SUMMARY_ALL_SOLID : SUMMARY_MIXED;
    }

    private static long[] readyMask(long[][] masks27, byte[] ready27, int rx, int rsy, int rz) {
        int idx = (rsy * 3 + rz) * 3 + rx;
        if (ready27 != null && ready27[idx] == 0) {
            return null;
        }
        return masks27[idx];
    }

    public static int extractExposedZSlice(
            long[][] masks27,
            int camBaseChunkX, int camBaseSecY, int camBaseChunkZ,
            int wz, int frontZ,
            int minX, int spanX, int minY, int height,
            boolean[] outSlice) {
        return extractExposedZSlice(
                masks27, null, camBaseChunkX, camBaseSecY, camBaseChunkZ,
                wz, frontZ, minX, spanX, minY, height, outSlice);
    }

    public static int extractExposedZSlice(
            long[][] masks27, byte[] ready27,
            int camBaseChunkX, int camBaseSecY, int camBaseChunkZ,
            int wz, int frontZ,
            int minX, int spanX, int minY, int height,
            boolean[] outSlice) {
        int total = spanX * height;
        if (total <= 0) {
            return 0;
        }
        int rz = (wz >> 4) - camBaseChunkZ;
        if (rz < 0 || rz >= 3) {
            Arrays.fill(outSlice, 0, total, false);
            return 0;
        }
        int frz = (frontZ >> 4) - camBaseChunkZ;
        boolean frontInZ = frz >= 0 && frz < 3;
        int lz = wz & 15;
        int flz = frontZ & 15;
        int zWordOff = lz >>> 2;
        int zShift = (lz & 3) << 4;
        int fzWordOff = flz >>> 2;
        int fzShift = (flz & 3) << 4;

        int solidCount = 0;
        int r = 0;
        while (r < height) {
            int wy0 = minY + r;
            int rsy = (wy0 >> 4) - camBaseSecY;
            int ly0 = wy0 & 15;
            int ySeg = Math.min(16 - ly0, height - r);

            if (rsy < 0 || rsy >= 3) {
                Arrays.fill(outSlice, r * spanX, (r + ySeg) * spanX, false);
                r += ySeg;
                continue;
            }

            long[] m0 = readyMask(masks27, ready27, 0, rsy, rz);
            long[] m1 = readyMask(masks27, ready27, 1, rsy, rz);
            long[] m2 = readyMask(masks27, ready27, 2, rsy, rz);
            if (m0 == null && m1 == null && m2 == null) {
                Arrays.fill(outSlice, r * spanX, (r + ySeg) * spanX, false);
                r += ySeg;
                continue;
            }
            long[] fm0 = frontInZ ? readyMask(masks27, ready27, 0, rsy, frz) : null;
            long[] fm1 = frontInZ ? readyMask(masks27, ready27, 1, rsy, frz) : null;
            long[] fm2 = frontInZ ? readyMask(masks27, ready27, 2, rsy, frz) : null;

            for (int dy = 0; dy < ySeg; dy++) {
                int ly = ly0 + dy;
                int w = (ly << 2) | zWordOff;
                int fw = (ly << 2) | fzWordOff;
                int rowOff = (r + dy) * spanX;
                int c = 0;
                while (c < spanX) {
                    int wx = minX + c;
                    int rx = (wx >> 4) - camBaseChunkX;
                    int lx = wx & 15;
                    int segLen = Math.min(16 - lx, spanX - c);
                    long[] m = rx == 0 ? m0 : rx == 1 ? m1 : rx == 2 ? m2 : null;
                    if (m == null) {
                        Arrays.fill(outSlice, rowOff + c, rowOff + c + segLen, false);
                    } else {
                        int row16 = (int) ((m[w] >>> zShift) & 0xFFFFL);
                        if (row16 == 0) {
                            Arrays.fill(outSlice, rowOff + c, rowOff + c + segLen, false);
                        } else {
                            long[] fm = rx == 0 ? fm0 : rx == 1 ? fm1 : fm2;
                            int front16 = fm != null ? (int) ((fm[fw] >>> fzShift) & 0xFFFFL) : 0;
                            int segMask = (1 << segLen) - 1;
                            int exposed = ((row16 & ~front16) >>> lx) & segMask;
                            if (exposed == 0) {
                                Arrays.fill(outSlice, rowOff + c, rowOff + c + segLen, false);
                            } else if (exposed == segMask) {
                                Arrays.fill(outSlice, rowOff + c, rowOff + c + segLen, true);
                                solidCount += segLen;
                            } else {
                                solidCount += Integer.bitCount(exposed);
                                int dst = rowOff + c;
                                for (int k = 0; k < segLen; k++) {
                                    outSlice[dst + k] = ((exposed >>> k) & 1) != 0;
                                }
                            }
                        }
                    }
                    c += segLen;
                }
            }
            r += ySeg;
        }
        return solidCount;
    }

    public static int extractExposedXSlice(
            long[][] masks27,
            int camBaseChunkX, int camBaseSecY, int camBaseChunkZ,
            int wx, int frontX,
            int minY, int height, int minZ, int spanZ,
            boolean[] outSlice) {
        return extractExposedXSlice(
                masks27, null, camBaseChunkX, camBaseSecY, camBaseChunkZ,
                wx, frontX, minY, height, minZ, spanZ, outSlice);
    }

    public static int extractExposedXSlice(
            long[][] masks27, byte[] ready27,
            int camBaseChunkX, int camBaseSecY, int camBaseChunkZ,
            int wx, int frontX,
            int minY, int height, int minZ, int spanZ,
            boolean[] outSlice) {
        int total = height * spanZ;
        if (total <= 0) {
            return 0;
        }
        int rx = (wx >> 4) - camBaseChunkX;
        if (rx < 0 || rx >= 3) {
            Arrays.fill(outSlice, 0, total, false);
            return 0;
        }
        int frx = (frontX >> 4) - camBaseChunkX;
        boolean frontInX = frx >= 0 && frx < 3;
        int lx = wx & 15;
        int flx = frontX & 15;

        int solidCount = 0;
        int r = 0;
        while (r < spanZ) {
            int wz0 = minZ + r;
            int rz = (wz0 >> 4) - camBaseChunkZ;
            int lz0 = wz0 & 15;
            int zSeg = Math.min(16 - lz0, spanZ - r);

            if (rz < 0 || rz >= 3) {
                Arrays.fill(outSlice, r * height, (r + zSeg) * height, false);
                r += zSeg;
                continue;
            }

            int dz = 0;
            while (dz < zSeg) {
                int lzStart = lz0 + dz;
                int zWordOff = lzStart >>> 2;
                int laneStart = lzStart & 3;
                int zRun = Math.min(4 - laneStart, zSeg - dz);
                int rBase = r + dz;

                int c = 0;
                while (c < height) {
                    int wy0 = minY + c;
                    int rsy = (wy0 >> 4) - camBaseSecY;
                    int ly0 = wy0 & 15;
                    int ySeg = Math.min(16 - ly0, height - c);

                    long[] m = (rsy >= 0 && rsy < 3) ? readyMask(masks27, ready27, rx, rsy, rz) : null;
                    if (m == null) {
                        for (int lane = 0; lane < zRun; lane++) {
                            int rowOff = (rBase + lane) * height;
                            Arrays.fill(outSlice, rowOff + c, rowOff + c + ySeg, false);
                        }
                    } else {
                        long[] fm = frontInX ? readyMask(masks27, ready27, frx, rsy, rz) : null;
                        if (fm == null) {
                            for (int dy = 0; dy < ySeg; dy++) {
                                long exp4 = (m[((ly0 + dy) << 2) | zWordOff] >>> lx) & Z4_LANE_MASK;
                                int col = c + dy;
                                for (int lane = 0; lane < zRun; lane++) {
                                    boolean e = ((exp4 >>> ((laneStart + lane) << 4)) & 1L) != 0L;
                                    outSlice[(rBase + lane) * height + col] = e;
                                    if (e) solidCount++;
                                }
                            }
                        } else if (fm == m) {

                            for (int dy = 0; dy < ySeg; dy++) {
                                long word = m[((ly0 + dy) << 2) | zWordOff];
                                long exp4 = ((word >>> lx) & ~(word >>> flx)) & Z4_LANE_MASK;
                                int col = c + dy;
                                for (int lane = 0; lane < zRun; lane++) {
                                    boolean e = ((exp4 >>> ((laneStart + lane) << 4)) & 1L) != 0L;
                                    outSlice[(rBase + lane) * height + col] = e;
                                    if (e) solidCount++;
                                }
                            }
                        } else {

                            for (int dy = 0; dy < ySeg; dy++) {
                                int w = ((ly0 + dy) << 2) | zWordOff;
                                long exp4 = ((m[w] >>> lx) & ~(fm[w] >>> flx)) & Z4_LANE_MASK;
                                int col = c + dy;
                                for (int lane = 0; lane < zRun; lane++) {
                                    boolean e = ((exp4 >>> ((laneStart + lane) << 4)) & 1L) != 0L;
                                    outSlice[(rBase + lane) * height + col] = e;
                                    if (e) solidCount++;
                                }
                            }
                        }
                    }
                    c += ySeg;
                }
                dz += zRun;
            }
            r += zSeg;
        }
        return solidCount;
    }

    public static int extractExposedYSlice(
            long[][] masks27,
            int camBaseChunkX, int camBaseSecY, int camBaseChunkZ,
            int wy, int frontY,
            int minZ, int spanZ, int minX, int spanX,
            boolean[] outSlice) {
        return extractExposedYSlice(
                masks27, null, camBaseChunkX, camBaseSecY, camBaseChunkZ,
                wy, frontY, minZ, spanZ, minX, spanX, outSlice);
    }

    public static int extractExposedYSlice(
            long[][] masks27, byte[] ready27,
            int camBaseChunkX, int camBaseSecY, int camBaseChunkZ,
            int wy, int frontY,
            int minZ, int spanZ, int minX, int spanX,
            boolean[] outSlice) {
        int total = spanX * spanZ;
        if (total <= 0) {
            return 0;
        }
        int rsy = (wy >> 4) - camBaseSecY;
        if (rsy < 0 || rsy >= 3) {
            Arrays.fill(outSlice, 0, total, false);
            return 0;
        }
        int frsy = (frontY >> 4) - camBaseSecY;
        boolean frontInY = frsy >= 0 && frsy < 3;
        int wBase = (wy & 15) << 2;
        int fwBase = (frontY & 15) << 2;

        int solidCount = 0;
        int r = 0;
        while (r < spanX) {
            int wx0 = minX + r;
            int rx = (wx0 >> 4) - camBaseChunkX;
            int lx0 = wx0 & 15;
            int xSeg = Math.min(16 - lx0, spanX - r);

            if (rx < 0 || rx >= 3) {
                Arrays.fill(outSlice, r * spanZ, (r + xSeg) * spanZ, false);
                r += xSeg;
                continue;
            }

            int c = 0;
            while (c < spanZ) {
                int wz0 = minZ + c;
                int rz = (wz0 >> 4) - camBaseChunkZ;
                int lz0 = wz0 & 15;
                int zSeg = Math.min(16 - lz0, spanZ - c);

                long[] m = (rz >= 0 && rz < 3) ? readyMask(masks27, ready27, rx, rsy, rz) : null;
                if (m == null) {
                    for (int dx = 0; dx < xSeg; dx++) {
                        int rowOff = (r + dx) * spanZ;
                        Arrays.fill(outSlice, rowOff + c, rowOff + c + zSeg, false);
                    }
                } else {
                    long[] fm = frontInY ? readyMask(masks27, ready27, rx, frsy, rz) : null;
                    long e0, e1, e2, e3;
                    if (fm == null) {
                        e0 = m[wBase];
                        e1 = m[wBase + 1];
                        e2 = m[wBase + 2];
                        e3 = m[wBase + 3];
                    } else {
                        e0 = m[wBase]     & ~fm[fwBase];
                        e1 = m[wBase + 1] & ~fm[fwBase + 1];
                        e2 = m[wBase + 2] & ~fm[fwBase + 2];
                        e3 = m[wBase + 3] & ~fm[fwBase + 3];
                    }
                    if ((e0 | e1 | e2 | e3) == 0L) {
                        for (int dx = 0; dx < xSeg; dx++) {
                            int rowOff = (r + dx) * spanZ;
                            Arrays.fill(outSlice, rowOff + c, rowOff + c + zSeg, false);
                        }
                    } else if ((e0 & e1 & e2 & e3) == -1L) {
                        for (int dx = 0; dx < xSeg; dx++) {
                            int rowOff = (r + dx) * spanZ;
                            Arrays.fill(outSlice, rowOff + c, rowOff + c + zSeg, true);
                        }
                        solidCount += xSeg * zSeg;
                    } else {
                        int zMask = (1 << zSeg) - 1;
                        for (int dx = 0; dx < xSeg; dx++) {
                            int lx = lx0 + dx;
                            int zBits = gatherZ16(e0, e1, e2, e3, lx);
                            int exposed = (zBits >>> lz0) & zMask;
                            int dst = (r + dx) * spanZ + c;
                            if (exposed == 0) {
                                Arrays.fill(outSlice, dst, dst + zSeg, false);
                            } else if (exposed == zMask) {
                                Arrays.fill(outSlice, dst, dst + zSeg, true);
                                solidCount += zSeg;
                            } else {
                                solidCount += Integer.bitCount(exposed);
                                for (int k = 0; k < zSeg; k++) {
                                    outSlice[dst + k] = ((exposed >>> k) & 1) != 0;
                                }
                            }
                        }
                    }
                }
                c += zSeg;
            }
            r += xSeg;
        }
        return solidCount;
    }

    private static int gatherZ16(long e0, long e1, long e2, long e3, int lx) {
        int b0 = (int) ((((e0 >>> lx) & Z4_LANE_MASK) * Z4_GATHER_MUL) >>> 48) & 0xF;
        int b1 = (int) ((((e1 >>> lx) & Z4_LANE_MASK) * Z4_GATHER_MUL) >>> 48) & 0xF;
        int b2 = (int) ((((e2 >>> lx) & Z4_LANE_MASK) * Z4_GATHER_MUL) >>> 48) & 0xF;
        int b3 = (int) ((((e3 >>> lx) & Z4_LANE_MASK) * Z4_GATHER_MUL) >>> 48) & 0xF;
        return b0 | (b1 << 4) | (b2 << 8) | (b3 << 12);
    }

    private static void scatterYWordBits(
            long word, int zBase, int lz0, int zEnd, int lx0, int xSegMask,
            int rBase, int cBase, long[] outRowMasks) {
        if (word == 0L || zBase + 4 <= lz0 || zBase >= zEnd) {
            return;
        }
        int laneStart = Math.max(0, lz0 - zBase);
        int laneEnd = Math.min(4, zEnd - zBase);
        for (int lane = laneStart; lane < laneEnd; lane++) {
            int rowX = ((int) (word >>> (lane << 4)) >>> lx0) & xSegMask;
            if (rowX == 0) {
                continue;
            }
            long bit = 1L << (cBase + (zBase + lane - lz0));
            while (rowX != 0) {
                int dx = Integer.numberOfTrailingZeros(rowX);
                outRowMasks[rBase + dx] |= bit;
                rowX &= rowX - 1;
            }
        }
    }

    public static int extractExposedZSliceBits(
            long[][] masks27, byte[] ready27,
            int camBaseChunkX, int camBaseSecY, int camBaseChunkZ,
            int wz, int frontZ,
            int minX, int spanX, int minY, int height,
            long[] outRowMasks) {
        if (spanX > 64) {
            throw new IllegalArgumentException("spanX exceeds 64-bit row mask: " + spanX);
        }
        if (spanX <= 0 || height <= 0) {
            return 0;
        }
        int rz = (wz >> 4) - camBaseChunkZ;
        if (rz < 0 || rz >= 3) {
            Arrays.fill(outRowMasks, 0, height, 0L);
            return 0;
        }
        int frz = (frontZ >> 4) - camBaseChunkZ;
        boolean frontInZ = frz >= 0 && frz < 3;
        int lz = wz & 15;
        int flz = frontZ & 15;
        int zWordOff = lz >>> 2;
        int zShift = (lz & 3) << 4;
        int fzWordOff = flz >>> 2;
        int fzShift = (flz & 3) << 4;

        int baseX0 = camBaseChunkX << 4;
        int endX = minX + spanX;
        int s0Lo = Math.max(minX, baseX0),       s0Hi = Math.min(endX, baseX0 + 16);
        int s1Lo = Math.max(minX, baseX0 + 16),  s1Hi = Math.min(endX, baseX0 + 32);
        int s2Lo = Math.max(minX, baseX0 + 32),  s2Hi = Math.min(endX, baseX0 + 48);
        boolean has0 = s0Hi > s0Lo;
        boolean has1 = s1Hi > s1Lo;
        boolean has2 = s2Hi > s2Lo;
        int lx0 = has0 ? (s0Lo & 15) : 0, c0 = has0 ? (s0Lo - minX) : 0;
        long mask0 = has0 ? ((1L << (s0Hi - s0Lo)) - 1L) : 0L;
        int lx1 = has1 ? (s1Lo & 15) : 0, c1 = has1 ? (s1Lo - minX) : 0;
        long mask1 = has1 ? ((1L << (s1Hi - s1Lo)) - 1L) : 0L;
        int lx2 = has2 ? (s2Lo & 15) : 0, c2 = has2 ? (s2Lo - minX) : 0;
        long mask2 = has2 ? ((1L << (s2Hi - s2Lo)) - 1L) : 0L;

        int solidCount = 0;
        int r = 0;
        while (r < height) {
            int wy0 = minY + r;
            int rsy = (wy0 >> 4) - camBaseSecY;
            int ly0 = wy0 & 15;
            int ySeg = Math.min(16 - ly0, height - r);

            if (rsy < 0 || rsy >= 3) {
                Arrays.fill(outRowMasks, r, r + ySeg, 0L);
                r += ySeg;
                continue;
            }

            long[] m0 = has0 ? readyMask(masks27, ready27, 0, rsy, rz) : null;
            long[] m1 = has1 ? readyMask(masks27, ready27, 1, rsy, rz) : null;
            long[] m2 = has2 ? readyMask(masks27, ready27, 2, rsy, rz) : null;
            if (m0 == null && m1 == null && m2 == null) {
                Arrays.fill(outRowMasks, r, r + ySeg, 0L);
                r += ySeg;
                continue;
            }
            long[] fm0 = (m0 != null && frontInZ) ? readyMask(masks27, ready27, 0, rsy, frz) : null;
            long[] fm1 = (m1 != null && frontInZ) ? readyMask(masks27, ready27, 1, rsy, frz) : null;
            long[] fm2 = (m2 != null && frontInZ) ? readyMask(masks27, ready27, 2, rsy, frz) : null;

            boolean sameWord = (zWordOff == fzWordOff);
            for (int dy = 0; dy < ySeg; dy++) {
                int ly = ly0 + dy;
                int w = (ly << 2) | zWordOff;
                int fw = (ly << 2) | fzWordOff;
                long rowMask = 0L;
                if (m0 != null) {
                    long mw = m0[w];
                    long r0 = fm0 == null ? (mw >>> zShift)
                            : ((mw >>> zShift) & ~((sameWord && fm0 == m0 ? mw : fm0[fw]) >>> fzShift));
                    rowMask |= ((r0 >>> lx0) & mask0) << c0;
                }
                if (m1 != null) {
                    long mw = m1[w];
                    long r1 = fm1 == null ? (mw >>> zShift)
                            : ((mw >>> zShift) & ~((sameWord && fm1 == m1 ? mw : fm1[fw]) >>> fzShift));
                    rowMask |= ((r1 >>> lx1) & mask1) << c1;
                }
                if (m2 != null) {
                    long mw = m2[w];
                    long r2 = fm2 == null ? (mw >>> zShift)
                            : ((mw >>> zShift) & ~((sameWord && fm2 == m2 ? mw : fm2[fw]) >>> fzShift));
                    rowMask |= ((r2 >>> lx2) & mask2) << c2;
                }
                outRowMasks[r + dy] = rowMask;
                solidCount += Long.bitCount(rowMask);
            }
            r += ySeg;
        }
        return solidCount;
    }

    public static int extractExposedXSliceBits(
            long[][] masks27, byte[] ready27,
            int camBaseChunkX, int camBaseSecY, int camBaseChunkZ,
            int wx, int frontX,
            int minY, int height, int minZ, int spanZ,
            long[] outRowMasks) {
        if (height > 64) {
            throw new IllegalArgumentException("height exceeds 64-bit row mask: " + height);
        }
        if (height <= 0 || spanZ <= 0) {
            return 0;
        }
        Arrays.fill(outRowMasks, 0, spanZ, 0L);
        int rx = (wx >> 4) - camBaseChunkX;
        if (rx < 0 || rx >= 3) {
            return 0;
        }
        int frx = (frontX >> 4) - camBaseChunkX;
        boolean frontInX = frx >= 0 && frx < 3;
        int lx = wx & 15;
        int flx = frontX & 15;

        int baseY0 = camBaseSecY << 4;
        int endY = minY + height;
        int y0Lo = Math.max(minY, baseY0),       y0Hi = Math.min(endY, baseY0 + 16);
        int y1Lo = Math.max(minY, baseY0 + 16),  y1Hi = Math.min(endY, baseY0 + 32);
        int y2Lo = Math.max(minY, baseY0 + 32),  y2Hi = Math.min(endY, baseY0 + 48);
        boolean hasY0 = y0Hi > y0Lo;
        boolean hasY1 = y1Hi > y1Lo;
        boolean hasY2 = y2Hi > y2Lo;

        int solidCount = 0;
        int r = 0;
        while (r < spanZ) {
            int wz0 = minZ + r;
            int rz = (wz0 >> 4) - camBaseChunkZ;
            int lz0 = wz0 & 15;
            int zSeg = Math.min(16 - lz0, spanZ - r);
            if (rz < 0 || rz >= 3) {
                r += zSeg;
                continue;
            }
            long[] my0 = hasY0 ? readyMask(masks27, ready27, rx, 0, rz) : null;
            long[] my1 = hasY1 ? readyMask(masks27, ready27, rx, 1, rz) : null;
            long[] my2 = hasY2 ? readyMask(masks27, ready27, rx, 2, rz) : null;
            if (my0 == null && my1 == null && my2 == null) {
                r += zSeg;
                continue;
            }
            long[] fmy0 = (my0 != null && frontInX) ? readyMask(masks27, ready27, frx, 0, rz) : null;
            long[] fmy1 = (my1 != null && frontInX) ? readyMask(masks27, ready27, frx, 1, rz) : null;
            long[] fmy2 = (my2 != null && frontInX) ? readyMask(masks27, ready27, frx, 2, rz) : null;

            int zMask = (1 << zSeg) - 1;
            int zwStart = lz0 >>> 2;
            int zwEnd = (lz0 + zSeg - 1) >>> 2;
            if (my0 != null) {
                accumXSectionBits(my0, fmy0, lx, flx, lz0, zMask, zwStart, zwEnd, y0Lo & 15, y0Hi - y0Lo, y0Lo - minY, r, outRowMasks);
            }
            if (my1 != null) {
                accumXSectionBits(my1, fmy1, lx, flx, lz0, zMask, zwStart, zwEnd, y1Lo & 15, y1Hi - y1Lo, y1Lo - minY, r, outRowMasks);
            }
            if (my2 != null) {
                accumXSectionBits(my2, fmy2, lx, flx, lz0, zMask, zwStart, zwEnd, y2Lo & 15, y2Hi - y2Lo, y2Lo - minY, r, outRowMasks);
            }
            for (int k = 0; k < zSeg; k++) {
                solidCount += Long.bitCount(outRowMasks[r + k]);
            }
            r += zSeg;
        }
        return solidCount;
    }

    private static void accumXSectionBits(
            long[] m, long[] fm, int lx, int flx, int lz0, int zMask, int zwStart, int zwEnd,
            int ly0, int ySeg, int colBase, int rBase, long[] outRowMasks) {
        if (zwStart == zwEnd) {

            int laneStart = lz0 & 3;
            if (fm == null) {
                for (int dy = 0; dy < ySeg; dy++) {
                    long e = (m[((ly0 + dy) << 2) | zwStart] >>> lx) & Z4_LANE_MASK;
                    if (e != 0L) {
                        int active = ((((int) ((e * Z4_GATHER_MUL) >>> 48)) & 0xF) >>> laneStart) & zMask;
                        if (active != 0) {
                            long colBit = 1L << (colBase + dy);
                            do {
                                outRowMasks[rBase + Integer.numberOfTrailingZeros(active)] |= colBit;
                                active &= active - 1;
                            } while (active != 0);
                        }
                    }
                }
            } else if (fm == m) {
                for (int dy = 0; dy < ySeg; dy++) {
                    long mw = m[((ly0 + dy) << 2) | zwStart];
                    long e = ((mw >>> lx) & ~(mw >>> flx)) & Z4_LANE_MASK;
                    if (e != 0L) {
                        int active = ((((int) ((e * Z4_GATHER_MUL) >>> 48)) & 0xF) >>> laneStart) & zMask;
                        if (active != 0) {
                            long colBit = 1L << (colBase + dy);
                            do {
                                outRowMasks[rBase + Integer.numberOfTrailingZeros(active)] |= colBit;
                                active &= active - 1;
                            } while (active != 0);
                        }
                    }
                }
            } else {
                for (int dy = 0; dy < ySeg; dy++) {
                    int w = ((ly0 + dy) << 2) | zwStart;
                    long e = ((m[w] >>> lx) & ~(fm[w] >>> flx)) & Z4_LANE_MASK;
                    if (e != 0L) {
                        int active = ((((int) ((e * Z4_GATHER_MUL) >>> 48)) & 0xF) >>> laneStart) & zMask;
                        if (active != 0) {
                            long colBit = 1L << (colBase + dy);
                            do {
                                outRowMasks[rBase + Integer.numberOfTrailingZeros(active)] |= colBit;
                                active &= active - 1;
                            } while (active != 0);
                        }
                    }
                }
            }
            return;
        }
        if (fm == null) {
            for (int dy = 0; dy < ySeg; dy++) {
                int wb = (ly0 + dy) << 2;
                long e0 = (m[wb]     >>> lx) & Z4_LANE_MASK;
                long e1 = (m[wb + 1] >>> lx) & Z4_LANE_MASK;
                long e2 = (m[wb + 2] >>> lx) & Z4_LANE_MASK;
                long e3 = (m[wb + 3] >>> lx) & Z4_LANE_MASK;
                if ((e0 | e1 | e2 | e3) == 0L) {
                    continue;
                }
                int z16 = gatherZ16Masked(e0, e1, e2, e3);
                int active = (z16 >>> lz0) & zMask;
                if (active != 0) {
                    long colBit = 1L << (colBase + dy);
                    do {
                        outRowMasks[rBase + Integer.numberOfTrailingZeros(active)] |= colBit;
                        active &= active - 1;
                    } while (active != 0);
                }
            }
        } else if (fm == m) {
            for (int dy = 0; dy < ySeg; dy++) {
                int wb = (ly0 + dy) << 2;
                long w0 = m[wb], w1 = m[wb + 1], w2 = m[wb + 2], w3 = m[wb + 3];
                long e0 = ((w0 >>> lx) & ~(w0 >>> flx)) & Z4_LANE_MASK;
                long e1 = ((w1 >>> lx) & ~(w1 >>> flx)) & Z4_LANE_MASK;
                long e2 = ((w2 >>> lx) & ~(w2 >>> flx)) & Z4_LANE_MASK;
                long e3 = ((w3 >>> lx) & ~(w3 >>> flx)) & Z4_LANE_MASK;
                if ((e0 | e1 | e2 | e3) == 0L) {
                    continue;
                }
                int z16 = gatherZ16Masked(e0, e1, e2, e3);
                int active = (z16 >>> lz0) & zMask;
                if (active != 0) {
                    long colBit = 1L << (colBase + dy);
                    do {
                        outRowMasks[rBase + Integer.numberOfTrailingZeros(active)] |= colBit;
                        active &= active - 1;
                    } while (active != 0);
                }
            }
        } else {
            for (int dy = 0; dy < ySeg; dy++) {
                int wb = (ly0 + dy) << 2;
                long e0 = ((m[wb]     >>> lx) & ~(fm[wb]     >>> flx)) & Z4_LANE_MASK;
                long e1 = ((m[wb + 1] >>> lx) & ~(fm[wb + 1] >>> flx)) & Z4_LANE_MASK;
                long e2 = ((m[wb + 2] >>> lx) & ~(fm[wb + 2] >>> flx)) & Z4_LANE_MASK;
                long e3 = ((m[wb + 3] >>> lx) & ~(fm[wb + 3] >>> flx)) & Z4_LANE_MASK;
                if ((e0 | e1 | e2 | e3) == 0L) {
                    continue;
                }
                int z16 = gatherZ16Masked(e0, e1, e2, e3);
                int active = (z16 >>> lz0) & zMask;
                if (active != 0) {
                    long colBit = 1L << (colBase + dy);
                    do {
                        outRowMasks[rBase + Integer.numberOfTrailingZeros(active)] |= colBit;
                        active &= active - 1;
                    } while (active != 0);
                }
            }
        }
    }

    private static int gatherZ16Masked(long e0, long e1, long e2, long e3) {
        int b0 = (int) ((e0 * Z4_GATHER_MUL) >>> 48) & 0xF;
        int b1 = (int) ((e1 * Z4_GATHER_MUL) >>> 48) & 0xF;
        int b2 = (int) ((e2 * Z4_GATHER_MUL) >>> 48) & 0xF;
        int b3 = (int) ((e3 * Z4_GATHER_MUL) >>> 48) & 0xF;
        return b0 | (b1 << 4) | (b2 << 8) | (b3 << 12);
    }

    public static int extractExposedYSliceBits(
            long[][] masks27, byte[] ready27,
            int camBaseChunkX, int camBaseSecY, int camBaseChunkZ,
            int wy, int frontY,
            int minZ, int spanZ, int minX, int spanX,
            long[] outRowMasks) {
        if (spanZ > 64) {
            throw new IllegalArgumentException("spanZ exceeds 64-bit row mask: " + spanZ);
        }
        if (spanZ <= 0 || spanX <= 0) {
            return 0;
        }
        Arrays.fill(outRowMasks, 0, spanX, 0L);
        int rsy = (wy >> 4) - camBaseSecY;
        if (rsy < 0 || rsy >= 3) {
            return 0;
        }
        int frsy = (frontY >> 4) - camBaseSecY;
        boolean frontInY = frsy >= 0 && frsy < 3;
        int wBase = (wy & 15) << 2;
        int fwBase = (frontY & 15) << 2;

        int r = 0;
        while (r < spanX) {
            int wx0 = minX + r;
            int rx = (wx0 >> 4) - camBaseChunkX;
            int lx0 = wx0 & 15;
            int xSeg = Math.min(16 - lx0, spanX - r);
            if (rx < 0 || rx >= 3) {
                r += xSeg;
                continue;
            }
            int c = 0;
            while (c < spanZ) {
                int wz0 = minZ + c;
                int rz = (wz0 >> 4) - camBaseChunkZ;
                int lz0 = wz0 & 15;
                int zSeg = Math.min(16 - lz0, spanZ - c);
                long[] m = (rz >= 0 && rz < 3) ? readyMask(masks27, ready27, rx, rsy, rz) : null;
                if (m != null) {
                    long[] fm = frontInY ? readyMask(masks27, ready27, rx, frsy, rz) : null;
                    int zwStart = lz0 >>> 2;
                    int zwEnd = (lz0 + zSeg - 1) >>> 2;
                    int zEnd = lz0 + zSeg;
                    int xSegMask = (1 << xSeg) - 1;
                    if (zwStart == zwEnd) {
                        long ew = fm == null ? m[wBase + zwStart] : (m[wBase + zwStart] & ~fm[fwBase + zwStart]);
                        if (ew == -1L) {
                            long segBits = ((1L << zSeg) - 1L) << c;
                            for (int dx = 0; dx < xSeg; dx++) {
                                outRowMasks[r + dx] |= segBits;
                            }
                        } else if (ew != 0L) {
                            scatterYWordBits(ew, zwStart << 2, lz0, zEnd, lx0, xSegMask, r, c, outRowMasks);
                        }
                    } else {
                        long e0 = fm == null ? m[wBase]     : (m[wBase]     & ~fm[fwBase]);
                        long e1 = fm == null ? m[wBase + 1] : (m[wBase + 1] & ~fm[fwBase + 1]);
                        long e2 = fm == null ? m[wBase + 2] : (m[wBase + 2] & ~fm[fwBase + 2]);
                        long e3 = fm == null ? m[wBase + 3] : (m[wBase + 3] & ~fm[fwBase + 3]);
                        if ((e0 | e1 | e2 | e3) != 0L) {
                            if ((e0 & e1 & e2 & e3) == -1L) {
                                long segBits = ((1L << zSeg) - 1L) << c;
                                for (int dx = 0; dx < xSeg; dx++) {
                                    outRowMasks[r + dx] |= segBits;
                                }
                            } else {
                                scatterYWordBits(e0, 0, lz0, zEnd, lx0, xSegMask, r, c, outRowMasks);
                                scatterYWordBits(e1, 4, lz0, zEnd, lx0, xSegMask, r, c, outRowMasks);
                                scatterYWordBits(e2, 8, lz0, zEnd, lx0, xSegMask, r, c, outRowMasks);
                                scatterYWordBits(e3, 12, lz0, zEnd, lx0, xSegMask, r, c, outRowMasks);
                            }
                        }
                    }
                }
                c += zSeg;
            }
            r += xSeg;
        }
        int solidCount = 0;
        for (int i = 0; i < spanX; i++) {
            solidCount += Long.bitCount(outRowMasks[i]);
        }
        return solidCount;
    }

    public static int findMaxRect(
            boolean[] slice, int w, int h, int[] hist, int[] stack, int[] outRect4) {
        if (w <= 0 || h <= 0) {
            outRect4[0] = 0; outRect4[1] = 0; outRect4[2] = 0; outRect4[3] = 0;
            return 0;
        }
        Arrays.fill(hist, 0, w + 1, 0);
        int bestArea = 0;
        int bestX0 = 0, bestX1 = 0, bestY0 = 0, bestY1 = 0;
        for (int y = 0; y < h; y++) {
            int rowOff = y * w;
            int top = 0;
            for (int x = 0; x <= w; x++) {
                int curH = (x < w && slice[rowOff + x]) ? hist[x] + 1 : 0;
                hist[x] = curH;
                while (top > 0 && hist[stack[top - 1]] > curH) {
                    int rectH = hist[stack[--top]];
                    int left = top == 0 ? 0 : stack[top - 1] + 1;
                    int area = (x - left) * rectH;
                    if (area > bestArea) {
                        bestArea = area;
                        bestX0 = left;
                        bestX1 = x;
                        bestY0 = y + 1 - rectH;
                        bestY1 = y + 1;
                    }
                }
                stack[top++] = x;
            }
        }
        outRect4[0] = bestX0;
        outRect4[1] = bestX1;
        outRect4[2] = bestY0;
        outRect4[3] = bestY1;
        return bestArea;
    }

    public static int findMaxRectBits(long[] rowMasks, int w, int h, int[] outRect4) {
        if (w <= 0 || h <= 0) {
            outRect4[0] = 0; outRect4[1] = 0; outRect4[2] = 0; outRect4[3] = 0;
            return 0;
        }
        long validMask = w == 64 ? -1L : ((1L << w) - 1L);
        int bestArea = 0;
        int bestX0 = 0, bestX1 = 0, bestY0 = 0, bestY1 = 0;
        for (int y0 = 0; y0 < h; y0++) {
            int maxHFromY0 = h - y0;
            if (maxHFromY0 * w <= bestArea) {
                break;
            }
            long m = rowMasks[y0] & validMask;
            if (m == 0L) {
                continue;
            }
            for (int y1 = y0; y1 < h; y1++) {
                m &= rowMasks[y1];
                if (m == 0L) {
                    break;
                }
                int pop = Long.bitCount(m);
                if (pop * maxHFromY0 <= bestArea) {
                    break;
                }
                int rectH = y1 - y0 + 1;
                if (pop * rectH <= bestArea) {
                    continue;
                }
                long rem = m;
                while (rem != 0L) {
                    long lowBit = rem & -rem;
                    int start = Long.numberOfTrailingZeros(lowBit);
                    long plus = rem + lowBit;
                    int end = Long.numberOfTrailingZeros(plus);
                    int area = (end - start) * rectH;
                    if (area > bestArea) {
                        bestArea = area;
                        bestX0 = start;
                        bestX1 = end;
                        bestY0 = y0;
                        bestY1 = y1 + 1;
                    }
                    rem &= plus;
                }
            }
        }
        outRect4[0] = bestX0;
        outRect4[1] = bestX1;
        outRect4[2] = bestY0;
        outRect4[3] = bestY1;
        return bestArea;
    }

    public static int findMaxRectBits(
            long[] rowMasks, int w, int h, int[] hist, int[] stack, int[] outRect4) {
        if (h <= 48) {
            return findMaxRectBits(rowMasks, w, h, outRect4);
        }
        if (w <= 0 || h <= 0) {
            outRect4[0] = 0; outRect4[1] = 0; outRect4[2] = 0; outRect4[3] = 0;
            return 0;
        }
        Arrays.fill(hist, 0, w + 1, 0);
        long validMask = w == 64 ? -1L : ((1L << w) - 1L);
        int bestArea = 0;
        int bestX0 = 0, bestX1 = 0, bestY0 = 0, bestY1 = 0;
        boolean prevAny = false;
        for (int y = 0; y < h; y++) {
            long row = rowMasks[y] & validMask;
            if (row == 0L) {
                if (prevAny) {
                    Arrays.fill(hist, 0, w, 0);
                    prevAny = false;
                }
                continue;
            }
            prevAny = true;
            int top = 0;
            for (int x = 0; x <= w; x++) {
                int curH = (x < w && ((row >>> x) & 1L) != 0L) ? hist[x] + 1 : 0;
                hist[x] = curH;
                while (top > 0 && hist[stack[top - 1]] > curH) {
                    int rectH = hist[stack[--top]];
                    int left = top == 0 ? 0 : stack[top - 1] + 1;
                    int area = (x - left) * rectH;
                    if (area > bestArea) {
                        bestArea = area;
                        bestX0 = left;
                        bestX1 = x;
                        bestY0 = y + 1 - rectH;
                        bestY1 = y + 1;
                    }
                }
                stack[top++] = x;
            }
        }
        outRect4[0] = bestX0;
        outRect4[1] = bestX1;
        outRect4[2] = bestY0;
        outRect4[3] = bestY1;
        return bestArea;
    }
}
