package dev.isomorph.core.visibility;

import dev.isomorph.core.l0.SimdCaps;
import dev.isomorph.core.l5.SimdFrustum;
import java.util.Arrays;
import jdk.incubator.vector.ByteVector;
import jdk.incubator.vector.IntVector;
import jdk.incubator.vector.VectorMask;
import jdk.incubator.vector.VectorOperators;
import jdk.incubator.vector.VectorSpecies;

public final class OctantVisibilityGraph {
    public static final int DIR_DOWN  = 0;
    public static final int DIR_UP    = 1;
    public static final int DIR_NORTH = 2;
    public static final int DIR_SOUTH = 3;
    public static final int DIR_WEST  = 4;
    public static final int DIR_EAST  = 5;

    public static final int ALL_FACES_MASK = 0x3F;
    public static final long VIS_ALL_OPEN = 0xFFFFFFFFFL;
    public static final long VIS_ALL_OPAQUE = 0L;

    public static final int[] DX = {0, 0, 0, 0, -1, 1};
    public static final int[] DY = {-1, 1, 0, 0, 0, 0};
    public static final int[] DZ = {0, 0, -1, 1, 0, 0};

    private static final long PRESENT_BIT = 1L << 63;
    private static final long VIS_MASK_36 = 0xFFFFFFFFFL;
    private static final double SAFE_INT_COORD = 2_000_000_000.0;

    private static final byte[] OCTANT_ALLOWED_LUT = new byte[64];

    static {
        for (int src = 0; src < 64; src++) {
            int rev = ((src & 0x15) << 1) | ((src & 0x2A) >>> 1);
            OCTANT_ALLOWED_LUT[src] = (byte) ((~rev) & ALL_FACES_MASK);
        }
    }

    private int originSx, originSy, originSz;
    private int sizeX, sizeY, sizeZ;
    private int strideY;
    private int totalSections;

    private long[] sectionVis = new long[0];

    private byte[] inMaskArr = new byte[0];
    private byte[] emittedOutMask = new byte[0];

    private int[] queueIdx = new int[0];
    private int[] queueCoord = new int[0];
    private int[] candIdx = new int[0];
    private int[] candCoord = new int[0];
    private int[] candSecX = new int[0];
    private int[] candSecY = new int[0];
    private int[] candSecZ = new int[0];
    private int[] candVisPos = new int[0];
    private byte[] candFaceMasks = new byte[0];
    private final int[] stepStride = new int[6];
    private static final int[] COORD_DELTA = {-(1 << 20), 1 << 20, -(1 << 10), 1 << 10, -1, 1};

    private int lastVisibleCount;
    private int lastFrustumTestedCount;

    public OctantVisibilityGraph() {}

    public OctantVisibilityGraph(int sizeX, int sizeY, int sizeZ) {
        configureGrid(0, 0, 0, sizeX, sizeY, sizeZ);
    }

    public static int opposite(int dir) {
        return dir ^ 1;
    }

    public static long setVisibility(long visBits, int faceA, int faceB, boolean visible) {
        long pair = (1L << (faceA * 6 + faceB)) | (1L << (faceB * 6 + faceA));
        return visible ? (visBits | pair) : (visBits & ~pair);
    }

    public static long setDirectedVisibility(long visBits, int inFace, int outFace, boolean visible) {
        long bit = 1L << (inFace * 6 + outFace);
        return visible ? (visBits | bit) : (visBits & ~bit);
    }

    public static int outgoingMask(long visBits, int inFace) {
        return (int) ((visBits >>> (inFace * 6)) & ALL_FACES_MASK);
    }

    public static boolean canTraverse(long visBits, int inFace, int outFace) {
        return ((visBits >>> (inFace * 6 + outFace)) & 1L) != 0L;
    }

    public static long packFrom6x6(boolean[] matrix36) {
        if (matrix36.length < 36) {
            throw new IllegalArgumentException("Expected at least 36 booleans");
        }
        long bits = 0L;
        for (int i = 0; i < 36; i++) {
            if (matrix36[i]) {
                bits |= (1L << i);
            }
        }
        return bits;
    }

    public static int reverseOctantMask(int dx, int dy, int dz) {
        return ((-dy) >>> 31)
                | ((dy >>> 31) << 1)
                | (((-dz) >>> 31) << 2)
                | ((dz >>> 31) << 3)
                | (((-dx) >>> 31) << 4)
                | ((dx >>> 31) << 5);
    }

    public static int octantAllowedMask(int dx, int dy, int dz) {
        return (~reverseOctantMask(dx, dy, dz)) & ALL_FACES_MASK;
    }

    public static int octantAllowedMaskFromSourceDirs(int sourceDirs) {
        return OCTANT_ALLOWED_LUT[sourceDirs & ALL_FACES_MASK] & ALL_FACES_MASK;
    }

    public static int allowedOutgoingMask(long visBits, int inFace, int sourceDirs) {
        return outgoingMask(visBits, inFace) & (OCTANT_ALLOWED_LUT[sourceDirs & ALL_FACES_MASK] & ALL_FACES_MASK);
    }

    public static int unionOutgoingMask(long visBits, int inFacesMask) {
        int m = inFacesMask & ALL_FACES_MASK;
        if (m == 0) return 0;
        int f0 = Integer.numberOfTrailingZeros(m);
        int out = (int) ((visBits >>> (f0 * 6)) & ALL_FACES_MASK);
        m &= m - 1;
        while (m != 0) {
            int f = Integer.numberOfTrailingZeros(m);
            m &= m - 1;
            out |= (int) ((visBits >>> (f * 6)) & ALL_FACES_MASK);
        }
        return out;
    }

    public static int computeFaceVisibilityMask(
            double camX, double camY, double camZ,
            int minX, int minY, int minZ,
            int maxX, int maxY, int maxZ) {
        int mask = 0;
        if (camY <= maxY) mask |= (1 << DIR_DOWN);
        if (camY >= minY) mask |= (1 << DIR_UP);
        if (camZ <= maxZ) mask |= (1 << DIR_NORTH);
        if (camZ >= minZ) mask |= (1 << DIR_SOUTH);
        if (camX <= maxX) mask |= (1 << DIR_WEST);
        if (camX >= minX) mask |= (1 << DIR_EAST);
        return mask;
    }

    public static int computeSectionFaceVisibilityMask(
            double camX, double camY, double camZ,
            int sx, int sy, int sz) {
        int minX = sx << 4, minY = sy << 4, minZ = sz << 4;
        return computeFaceVisibilityMask(
                camX, camY, camZ,
                minX, minY, minZ,
                minX + 16, minY + 16, minZ + 16);
    }

    public static void computeFaceVisibilityMaskBatch(
            double camX, double camY, double camZ,
            int[] minX, int[] minY, int[] minZ,
            int[] maxX, int[] maxY, int[] maxZ,
            int count, byte[] outMasks) {
        if (SimdCaps.HAS_SIMD && count >= SimdCaps.INT_LANES && isSafeIntCamera(camX, camY, camZ)) {
            VectorPath.computeFaceMasksBoxes(
                    camX, camY, camZ, minX, minY, minZ, maxX, maxY, maxZ, count, outMasks);
            return;
        }
        for (int i = 0; i < count; i++) {
            outMasks[i] = (byte) computeFaceVisibilityMask(
                    camX, camY, camZ,
                    minX[i], minY[i], minZ[i],
                    maxX[i], maxY[i], maxZ[i]);
        }
    }

    public static void computeSectionFaceVisibilityMaskBatch(
            double camX, double camY, double camZ,
            int[] secX, int[] secY, int[] secZ,
            int count, byte[] outMasks) {
        if (SimdCaps.HAS_SIMD && count >= SimdCaps.INT_LANES && isSafeIntCamera(camX, camY, camZ)) {
            VectorPath.computeFaceMasksSections(camX, camY, camZ, secX, secY, secZ, count, outMasks);
            return;
        }
        for (int i = 0; i < count; i++) {
            outMasks[i] = (byte) computeSectionFaceVisibilityMask(
                    camX, camY, camZ, secX[i], secY[i], secZ[i]);
        }
    }

    private static boolean isSafeIntCamera(double camX, double camY, double camZ) {
        return Math.abs(camX) <= SAFE_INT_COORD
                && Math.abs(camY) <= SAFE_INT_COORD
                && Math.abs(camZ) <= SAFE_INT_COORD;
    }

    public void configureGrid(int originSx, int originSy, int originSz, int sizeX, int sizeY, int sizeZ) {
        if (sizeX <= 0 || sizeY <= 0 || sizeZ <= 0 || sizeX > 1024 || sizeY > 1024 || sizeZ > 1024) {
            throw new IllegalArgumentException("Grid dimensions must be in [1, 1024]");
        }
        long totalLong = (long) sizeX * (long) sizeY * (long) sizeZ;
        if (totalLong > Integer.MAX_VALUE / 2) {
            throw new IllegalArgumentException("Grid too large");
        }
        int total = (int) totalLong;
        this.originSx = originSx;
        this.originSy = originSy;
        this.originSz = originSz;
        this.sizeX = sizeX;
        this.sizeY = sizeY;
        this.sizeZ = sizeZ;
        this.strideY = sizeX * sizeZ;
        this.totalSections = total;
        this.stepStride[DIR_DOWN] = -strideY;
        this.stepStride[DIR_UP] = strideY;
        this.stepStride[DIR_NORTH] = -sizeX;
        this.stepStride[DIR_SOUTH] = sizeX;
        this.stepStride[DIR_WEST] = -1;
        this.stepStride[DIR_EAST] = 1;

        if (sectionVis.length < total) {
            sectionVis = new long[total];
            inMaskArr = new byte[total];
            emittedOutMask = new byte[total];
            queueIdx = new int[total];
            queueCoord = new int[total];
            candIdx = new int[total];
            candCoord = new int[total];
            candSecX = new int[total];
            candSecY = new int[total];
            candSecZ = new int[total];
            candVisPos = new int[total];
            candFaceMasks = new byte[total];
        }
        Arrays.fill(sectionVis, 0, total, 0L);
        Arrays.fill(inMaskArr, 0, total, (byte) 0);
    }

    public int totalSections() { return totalSections; }
    public int sizeX() { return sizeX; }
    public int sizeY() { return sizeY; }
    public int sizeZ() { return sizeZ; }
    public int originSx() { return originSx; }
    public int originSy() { return originSy; }
    public int originSz() { return originSz; }
    public int lastVisibleCount() { return lastVisibleCount; }
    public int lastFrustumTestedCount() { return lastFrustumTestedCount; }

    public int sectionIndex(int sx, int sy, int sz) {
        int lx = sx - originSx;
        int ly = sy - originSy;
        int lz = sz - originSz;
        if ((lx | ly | lz) < 0 || lx >= sizeX || ly >= sizeY || lz >= sizeZ) {
            return -1;
        }
        return ly * strideY + lz * sizeX + lx;
    }

    public void setSectionVisibility(int sx, int sy, int sz, long visBits) {
        int idx = sectionIndex(sx, sy, sz);
        if (idx >= 0) {
            sectionVis[idx] = PRESENT_BIT | (visBits & VIS_MASK_36);
        }
    }

    public void setSectionVisibilityByIndex(int idx, long visBits) {
        sectionVis[idx] = PRESENT_BIT | (visBits & VIS_MASK_36);
    }

    public void clearSection(int sx, int sy, int sz) {
        int idx = sectionIndex(sx, sy, sz);
        if (idx >= 0) {
            sectionVis[idx] = 0L;
        }
    }

    public long sectionVisibilityByIndex(int idx) {
        return sectionVis[idx] & VIS_MASK_36;
    }

    public boolean isSectionPresent(int idx) {
        return (sectionVis[idx] & PRESENT_BIT) != 0L;
    }

    public int sectionX(int idx) { return originSx + (idx % sizeX); }
    public int sectionY(int idx) { return originSy + (idx / strideY); }
    public int sectionZ(int idx) { return originSz + ((idx % strideY) / sizeX); }

    public int traverse(
            double camX, double camY, double camZ,
            SimdFrustum frustum,
            boolean cameraRelativeFrustum,
            int[] outVisibleIndices,
            byte[] outFaceMasks) {
        int total = totalSections;
        lastVisibleCount = 0;
        lastFrustumTestedCount = 0;
        if (total == 0) {
            return 0;
        }

        int camSx = (int) Math.floor(camX) >> 4;
        int camSy = (int) Math.floor(camY) >> 4;
        int camSz = (int) Math.floor(camZ) >> 4;

        int rLx = camSx - originSx;
        int rLy = camSy - originSy;
        int rLz = camSz - originSz;
        if ((rLx | rLy | rLz) >= 0 && rLx < sizeX && rLy < sizeY && rLz < sizeZ) {
            int rootIdx = rLy * strideY + rLz * sizeX + rLx;
            return traverseSingleRootV2(
                    camX, camY, camZ, camSx, camSy, camSz,
                    rootIdx, rLx, rLy, rLz,
                    frustum, cameraRelativeFrustum, outVisibleIndices, outFaceMasks);
        }
        return traverseOutsideGrid(
                camX, camY, camZ, camSx, camSy, camSz,
                frustum, cameraRelativeFrustum, outVisibleIndices, outFaceMasks);
    }

    private int traverseSingleRootV2(
            double camX, double camY, double camZ,
            int camSx, int camSy, int camSz,
            int rootIdx, int rLx, int rLy, int rLz,
            SimdFrustum frustum,
            boolean cameraRelativeFrustum,
            int[] outVisibleIndices,
            byte[] outFaceMasks) {
        long[] vis = sectionVis;
        byte[] inMasks = inMaskArr;
        int[] qIdx = queueIdx;
        int[] qCoord = queueCoord;
        int[] cIdx = candIdx;
        int[] cCoord = candCoord;
        int[] cSx = candSecX, cSy = candSecY, cSz = candSecZ;
        int[] cVisPos = candVisPos;
        byte[] cMasks = candFaceMasks;
        int[] strides = stepStride;
        int[] cDelta = COORD_DELTA;
        int[] dxArr = DX, dyArr = DY, dzArr = DZ;

        int sxSize = sizeX, sySize = sizeY, szSize = sizeZ;
        int oSx = originSx, oSy = originSy, oSz = originSz;
        int relCamLx = camSx - oSx, relCamLy = camSy - oSy, relCamLz = camSz - oSz;

        int outCount = 0;
        int qHead = 0;
        int qTail = 0;

        inMasks[rootIdx] = (byte) 0x40;
        qIdx[qTail] = rootIdx;
        qCoord[qTail] = (rLy << 20) | (rLz << 10) | rLx;
        qTail++;
        if ((vis[rootIdx] & PRESENT_BIT) != 0L) {
            outVisibleIndices[outCount] = rootIdx;
            if (outFaceMasks != null) {
                outFaceMasks[outCount] = (byte) computeSectionFaceVisibilityMask(
                        camX, camY, camZ, camSx, camSy, camSz);
            }
            outCount++;
        }

        int tested = 0;
        while (qHead < qTail) {
            int waveEnd = qTail;
            int candCount = 0;

            for (int qi = qHead; qi < waveEnd; qi++) {
                int u = qIdx[qi];
                int inM = inMasks[u] & 0x7F;
                inMasks[u] = 0;
                int outM;
                if ((inM & 0x40) != 0) {
                    outM = ALL_FACES_MASK;
                } else {
                    long uVis = vis[u];
                    if ((uVis & PRESENT_BIT) == 0L) continue;
                    int f0 = Integer.numberOfTrailingZeros(inM);
                    outM = (int) ((uVis >>> (f0 * 6)) & ALL_FACES_MASK);
                    int remM = inM & (inM - 1);
                    while (remM != 0) {
                        int f = Integer.numberOfTrailingZeros(remM);
                        remM &= remM - 1;
                        outM |= (int) ((uVis >>> (f * 6)) & ALL_FACES_MASK);
                    }
                    if (outM == 0) continue;
                }

                int coord = qCoord[qi];
                int lx = coord & 0x3FF;
                int lz = (coord >>> 10) & 0x3FF;
                int ly = coord >>> 20;

                outM &= octantAllowedMask(lx - relCamLx, ly - relCamLy, lz - relCamLz);
                while (outM != 0) {
                    int dir = Integer.numberOfTrailingZeros(outM);
                    outM &= outM - 1;
                    int nlx = lx + dxArr[dir];
                    int nly = ly + dyArr[dir];
                    int nlz = lz + dzArr[dir];
                    if ((nlx | nly | nlz) < 0 || nlx >= sxSize || nly >= sySize || nlz >= szSize) {
                        continue;
                    }
                    int v = u + strides[dir];
                    if ((vis[v] & PRESENT_BIT) == 0L) {
                        continue;
                    }
                    byte prev = inMasks[v];
                    byte enterBit = (byte) (1 << (dir ^ 1));
                    if (prev == 0) {
                        inMasks[v] = enterBit;
                        cIdx[candCount] = v;
                        cCoord[candCount] = coord + cDelta[dir];
                        cSx[candCount] = oSx + nlx;
                        cSy[candCount] = oSy + nly;
                        cSz[candCount] = oSz + nlz;
                        candCount++;
                    } else {
                        inMasks[v] = (byte) (prev | enterBit);
                    }
                }
            }
            qHead = waveEnd;

            if (candCount == 0) {
                break;
            }
            tested += candCount;

            if (frustum != null) {
                int visN = frustum.testSectionsWithFaceMasksSoA(
                        cSx, cSy, cSz, candCount,
                        camX, camY, camZ, cameraRelativeFrustum,
                        cVisPos, outFaceMasks != null ? cMasks : null);

                int prevCi = 0;
                for (int k = 0; k < visN; k++) {
                    int ci = cVisPos[k];
                    for (int r = prevCi; r < ci; r++) {
                        inMasks[cIdx[r]] = 0;
                    }
                    prevCi = ci + 1;
                    int v = cIdx[ci];
                    qIdx[qTail] = v;
                    qCoord[qTail] = cCoord[ci];
                    qTail++;
                    outVisibleIndices[outCount] = v;
                    if (outFaceMasks != null) {
                        outFaceMasks[outCount] = cMasks[k];
                    }
                    outCount++;
                }
                for (int r = prevCi; r < candCount; r++) {
                    inMasks[cIdx[r]] = 0;
                }
            } else {
                if (outFaceMasks != null) {
                    computeSectionFaceVisibilityMaskBatch(camX, camY, camZ, cSx, cSy, cSz, candCount, cMasks);
                }
                for (int ci = 0; ci < candCount; ci++) {
                    int v = cIdx[ci];
                    qIdx[qTail] = v;
                    qCoord[qTail] = cCoord[ci];
                    qTail++;
                    outVisibleIndices[outCount] = v;
                    if (outFaceMasks != null) {
                        outFaceMasks[outCount] = cMasks[ci];
                    }
                    outCount++;
                }
            }
        }

        lastVisibleCount = outCount;
        lastFrustumTestedCount = tested;
        return outCount;
    }

    private int traverseOutsideGrid(
            double camX, double camY, double camZ,
            int camSx, int camSy, int camSz,
            SimdFrustum frustum,
            boolean cameraRelativeFrustum,
            int[] outVisibleIndices,
            byte[] outFaceMasks) {
        long[] vis = sectionVis;
        byte[] inMasks = inMaskArr;
        byte[] emitted = emittedOutMask;
        Arrays.fill(emitted, 0, totalSections, (byte) 0);

        int[] q = queueIdx;
        int[] qC = queueCoord;
        int sxSize = sizeX, sySize = sizeY, szSize = sizeZ, yStride = strideY;
        int oSx = originSx, oSy = originSy, oSz = originSz;

        int outCount = 0;
        int qHead = 0;
        int qTail = 0;
        int tested = 0;

        for (int ly = 0; ly < sySize; ly++) {
            int sy = oSy + ly;
            for (int lz = 0; lz < szSize; lz++) {
                int sz = oSz + lz;
                for (int lx = 0; lx < sxSize; lx++) {
                    int sx = oSx + lx;
                    int entryMask = 0;
                    if (ly == sySize - 1 && camSy > sy) entryMask |= (1 << DIR_UP);
                    if (ly == 0 && camSy < sy)          entryMask |= (1 << DIR_DOWN);
                    if (lz == szSize - 1 && camSz > sz) entryMask |= (1 << DIR_SOUTH);
                    if (lz == 0 && camSz < sz)          entryMask |= (1 << DIR_NORTH);
                    if (lx == sxSize - 1 && camSx > sx) entryMask |= (1 << DIR_EAST);
                    if (lx == 0 && camSx < sx)          entryMask |= (1 << DIR_WEST);
                    if (entryMask == 0) continue;

                    int idx = ly * yStride + lz * sxSize + lx;
                    if ((vis[idx] & PRESENT_BIT) == 0L) continue;
                    tested++;
                    if (frustum != null && !frustum.testSection(sx, sy, sz, camX, camY, camZ, cameraRelativeFrustum)) {
                        continue;
                    }
                    inMasks[idx] = (byte) entryMask;
                    q[qTail] = idx;
                    qC[qTail] = (ly << 20) | (lz << 10) | lx;
                    qTail++;
                    outVisibleIndices[outCount] = idx;
                    if (outFaceMasks != null) {
                        outFaceMasks[outCount] = (byte) computeSectionFaceVisibilityMask(camX, camY, camZ, sx, sy, sz);
                    }
                    outCount++;
                }
            }
        }

        int qCap = q.length;
        int qSize = qTail;
        while (qSize > 0) {
            int u = q[qHead];
            int coord = qC[qHead];
            qHead++;
            if (qHead == qCap) qHead = 0;
            qSize--;

            int lx = coord & 0x3FF;
            int lz = (coord >>> 10) & 0x3FF;
            int ly = coord >>> 20;
            int usx = oSx + lx, usy = oSy + ly, usz = oSz + lz;

            int inM = inMasks[u] & ALL_FACES_MASK;
            int allOut = unionOutgoingMask(vis[u], inM) & octantAllowedMask(usx - camSx, usy - camSy, usz - camSz);
            int prevEmitted = emitted[u] & ALL_FACES_MASK;
            int newOut = allOut & ~prevEmitted;
            if (newOut == 0) continue;
            emitted[u] = (byte) (prevEmitted | newOut);

            while (newOut != 0) {
                int dir = Integer.numberOfTrailingZeros(newOut);
                newOut &= newOut - 1;
                int nlx = lx + DX[dir], nly = ly + DY[dir], nlz = lz + DZ[dir];
                if ((nlx | nly | nlz) < 0 || nlx >= sxSize || nly >= sySize || nlz >= szSize) {
                    continue;
                }
                int v = u + stepStride[dir];
                if ((vis[v] & PRESENT_BIT) == 0L) continue;

                int vsx = oSx + nlx, vsy = oSy + nly, vsz = oSz + nlz;
                byte enterBit = (byte) (1 << (dir ^ 1));
                byte prevIn = inMasks[v];
                if (prevIn == 0) {
                    tested++;
                    if (frustum != null && !frustum.testSection(vsx, vsy, vsz, camX, camY, camZ, cameraRelativeFrustum)) {
                        inMasks[v] = (byte) 0x80;
                        continue;
                    }
                    inMasks[v] = enterBit;
                    outVisibleIndices[outCount] = v;
                    if (outFaceMasks != null) {
                        outFaceMasks[outCount] = (byte) computeSectionFaceVisibilityMask(camX, camY, camZ, vsx, vsy, vsz);
                    }
                    outCount++;
                    q[qTail] = v;
                    qC[qTail] = coord + COORD_DELTA[dir];
                    qTail++;
                    if (qTail == qCap) qTail = 0;
                    qSize++;
                } else if ((prevIn & 0x80) == 0 && (prevIn & enterBit) == 0) {
                    inMasks[v] = (byte) (prevIn | enterBit);
                    q[qTail] = v;
                    qC[qTail] = coord + COORD_DELTA[dir];
                    qTail++;
                    if (qTail == qCap) qTail = 0;
                    qSize++;
                }
            }
        }

        Arrays.fill(inMasks, 0, totalSections, (byte) 0);
        lastVisibleCount = outCount;
        lastFrustumTestedCount = tested;
        return outCount;
    }

    private static final class VectorPath {
        private static final VectorSpecies<Integer> SPECIES = SimdCaps.intSpecies();
        private static final int LANES = SPECIES.length();
        private static final VectorSpecies<Byte> BYTE_SPECIES =
                LANES == 16 ? ByteVector.SPECIES_128
                : (LANES == 8 ? ByteVector.SPECIES_64 : null);

        private VectorPath() {}

        static void computeFaceMasksBoxes(
                double camX, double camY, double camZ,
                int[] minX, int[] minY, int[] minZ,
                int[] maxX, int[] maxY, int[] maxZ,
                int count, byte[] outMasks) {
            IntVector vFloorX = IntVector.broadcast(SPECIES, (int) Math.floor(camX));
            IntVector vCeilX  = IntVector.broadcast(SPECIES, (int) Math.ceil(camX));
            IntVector vFloorY = IntVector.broadcast(SPECIES, (int) Math.floor(camY));
            IntVector vCeilY  = IntVector.broadcast(SPECIES, (int) Math.ceil(camY));
            IntVector vFloorZ = IntVector.broadcast(SPECIES, (int) Math.floor(camZ));
            IntVector vCeilZ  = IntVector.broadcast(SPECIES, (int) Math.ceil(camZ));

            IntVector zero = IntVector.zero(SPECIES);
            IntVector bitDown  = IntVector.broadcast(SPECIES, 1 << DIR_DOWN);
            IntVector bitUp    = IntVector.broadcast(SPECIES, 1 << DIR_UP);
            IntVector bitNorth = IntVector.broadcast(SPECIES, 1 << DIR_NORTH);
            IntVector bitSouth = IntVector.broadcast(SPECIES, 1 << DIR_SOUTH);
            IntVector bitWest  = IntVector.broadcast(SPECIES, 1 << DIR_WEST);
            IntVector bitEast  = IntVector.broadcast(SPECIES, 1 << DIR_EAST);

            int[] scratch = BYTE_SPECIES == null ? new int[LANES] : null;
            int limit = SPECIES.loopBound(count);
            int i = 0;
            for (; i < limit; i += LANES) {
                VectorMask<Integer> mDown  = IntVector.fromArray(SPECIES, maxY, i).compare(VectorOperators.GE, vCeilY);
                VectorMask<Integer> mUp    = IntVector.fromArray(SPECIES, minY, i).compare(VectorOperators.LE, vFloorY);
                VectorMask<Integer> mNorth = IntVector.fromArray(SPECIES, maxZ, i).compare(VectorOperators.GE, vCeilZ);
                VectorMask<Integer> mSouth = IntVector.fromArray(SPECIES, minZ, i).compare(VectorOperators.LE, vFloorZ);
                VectorMask<Integer> mWest  = IntVector.fromArray(SPECIES, maxX, i).compare(VectorOperators.GE, vCeilX);
                VectorMask<Integer> mEast  = IntVector.fromArray(SPECIES, minX, i).compare(VectorOperators.LE, vFloorX);

                IntVector acc = zero.blend(bitDown, mDown);
                acc = acc.lanewise(VectorOperators.OR, bitUp, mUp);
                acc = acc.lanewise(VectorOperators.OR, bitNorth, mNorth);
                acc = acc.lanewise(VectorOperators.OR, bitSouth, mSouth);
                acc = acc.lanewise(VectorOperators.OR, bitWest, mWest);
                acc = acc.lanewise(VectorOperators.OR, bitEast, mEast);
                if (BYTE_SPECIES != null) {
                    ((ByteVector) acc.castShape(BYTE_SPECIES, 0)).intoArray(outMasks, i);
                } else {
                    acc.intoArray(scratch, 0);
                    for (int k = 0; k < LANES; k++) outMasks[i + k] = (byte) scratch[k];
                }
            }
            for (; i < count; i++) {
                outMasks[i] = (byte) computeFaceVisibilityMask(
                        camX, camY, camZ,
                        minX[i], minY[i], minZ[i],
                        maxX[i], maxY[i], maxZ[i]);
            }
        }

        static void computeFaceMasksSections(
                double camX, double camY, double camZ,
                int[] secX, int[] secY, int[] secZ,
                int count, byte[] outMasks) {
            IntVector vMaxSX = IntVector.broadcast(SPECIES, ((int) Math.floor(camX)) >> 4);
            IntVector vMinSX = IntVector.broadcast(SPECIES, (((int) Math.ceil(camX)) - 1) >> 4);
            IntVector vMaxSY = IntVector.broadcast(SPECIES, ((int) Math.floor(camY)) >> 4);
            IntVector vMinSY = IntVector.broadcast(SPECIES, (((int) Math.ceil(camY)) - 1) >> 4);
            IntVector vMaxSZ = IntVector.broadcast(SPECIES, ((int) Math.floor(camZ)) >> 4);
            IntVector vMinSZ = IntVector.broadcast(SPECIES, (((int) Math.ceil(camZ)) - 1) >> 4);

            IntVector zero = IntVector.zero(SPECIES);
            IntVector bitDown  = IntVector.broadcast(SPECIES, 1 << DIR_DOWN);
            IntVector bitUp    = IntVector.broadcast(SPECIES, 1 << DIR_UP);
            IntVector bitNorth = IntVector.broadcast(SPECIES, 1 << DIR_NORTH);
            IntVector bitSouth = IntVector.broadcast(SPECIES, 1 << DIR_SOUTH);
            IntVector bitWest  = IntVector.broadcast(SPECIES, 1 << DIR_WEST);
            IntVector bitEast  = IntVector.broadcast(SPECIES, 1 << DIR_EAST);

            int[] scratch = BYTE_SPECIES == null ? new int[LANES] : null;
            int limit = SPECIES.loopBound(count);
            int i = 0;
            for (; i < limit; i += LANES) {
                IntVector vy = IntVector.fromArray(SPECIES, secY, i);
                IntVector vz = IntVector.fromArray(SPECIES, secZ, i);
                IntVector vx = IntVector.fromArray(SPECIES, secX, i);

                IntVector acc = zero.blend(bitDown, vy.compare(VectorOperators.GE, vMinSY));
                acc = acc.lanewise(VectorOperators.OR, bitUp,    vy.compare(VectorOperators.LE, vMaxSY));
                acc = acc.lanewise(VectorOperators.OR, bitNorth, vz.compare(VectorOperators.GE, vMinSZ));
                acc = acc.lanewise(VectorOperators.OR, bitSouth, vz.compare(VectorOperators.LE, vMaxSZ));
                acc = acc.lanewise(VectorOperators.OR, bitWest,  vx.compare(VectorOperators.GE, vMinSX));
                acc = acc.lanewise(VectorOperators.OR, bitEast,  vx.compare(VectorOperators.LE, vMaxSX));
                if (BYTE_SPECIES != null) {
                    ((ByteVector) acc.castShape(BYTE_SPECIES, 0)).intoArray(outMasks, i);
                } else {
                    acc.intoArray(scratch, 0);
                    for (int k = 0; k < LANES; k++) outMasks[i + k] = (byte) scratch[k];
                }
            }
            for (; i < count; i++) {
                outMasks[i] = (byte) computeSectionFaceVisibilityMask(
                        camX, camY, camZ, secX[i], secY[i], secZ[i]);
            }
        }
    }
}
