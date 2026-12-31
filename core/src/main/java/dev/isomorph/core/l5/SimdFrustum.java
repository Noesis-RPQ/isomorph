package dev.isomorph.core.l5;

import dev.isomorph.core.l0.SimdCaps;
import dev.isomorph.core.visibility.OctantVisibilityGraph;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.nio.ByteOrder;
import jdk.incubator.vector.FloatVector;
import jdk.incubator.vector.IntVector;
import jdk.incubator.vector.VectorMask;
import jdk.incubator.vector.VectorOperators;
import jdk.incubator.vector.VectorSpecies;

public final class SimdFrustum {
    public static final byte OUTSIDE = 0;
    public static final byte INTERSECT = 1;
    public static final byte INSIDE = 2;

    private final float[] nx = new float[6];
    private final float[] ny = new float[6];
    private final float[] nz = new float[6];
    private final float[] d = new float[6];
    private final boolean[] negX = new boolean[6];
    private final boolean[] negY = new boolean[6];
    private final boolean[] negZ = new boolean[6];

    private static final VarHandle LONG_LE_VIEW =
            MethodHandles.byteArrayViewVarHandle(long[].class, ByteOrder.LITTLE_ENDIAN);
    private static final VarHandle INT_LE_VIEW =
            MethodHandles.byteArrayViewVarHandle(int[].class, ByteOrder.LITTLE_ENDIAN);
    private static final long[] MASK8_TO_BYTES8 = new long[256];

    static {
        for (int m = 0; m < 256; m++) {
            long v = 0L;
            for (int b = 0; b < 8; b++) {
                if (((m >>> b) & 1) != 0) {
                    v |= 1L << (b << 3);
                }
            }
            MASK8_TO_BYTES8[m] = v;
        }
    }

    public void setFromMatrix(float[] m, boolean zeroToOneDepth) {
        if (m.length < 16) {
            throw new IllegalArgumentException("Expected 16 floats for 4x4 matrix");
        }
        float m00 = m[0],  m01 = m[1],  m02 = m[2],  m03 = m[3];
        float m10 = m[4],  m11 = m[5],  m12 = m[6],  m13 = m[7];
        float m20 = m[8],  m21 = m[9],  m22 = m[10], m23 = m[11];
        float m30 = m[12], m31 = m[13], m32 = m[14], m33 = m[15];

        setPlane(0, m03 + m00, m13 + m10, m23 + m20, m33 + m30);
        setPlane(1, m03 - m00, m13 - m10, m23 - m20, m33 - m30);
        setPlane(2, m03 + m01, m13 + m11, m23 + m21, m33 + m31);
        setPlane(3, m03 - m01, m13 - m11, m23 - m21, m33 - m31);
        if (zeroToOneDepth) {
            setPlane(4, m02, m12, m22, m32);
        } else {
            setPlane(4, m03 + m02, m13 + m12, m23 + m22, m33 + m32);
        }
        setPlane(5, m03 - m02, m13 - m12, m23 - m22, m33 - m32);
    }

    public void setPlane(int idx, float pnx, float pny, float pnz, float pd) {
        nx[idx] = pnx;
        ny[idx] = pny;
        nz[idx] = pnz;
        d[idx] = pd;
        negX[idx] = pnx < 0.0f;
        negY[idx] = pny < 0.0f;
        negZ[idx] = pnz < 0.0f;
    }

    public void translateOrigin(double camX, double camY, double camZ) {
        for (int p = 0; p < 6; p++) {
            d[p] = (float) ((double) d[p] - ((double) nx[p] * camX + (double) ny[p] * camY + (double) nz[p] * camZ));
        }
    }

    public boolean testPoint(float x, float y, float z) {
        return nx[0] * x + ny[0] * y + nz[0] * z + d[0] >= 0.0f
                && nx[1] * x + ny[1] * y + nz[1] * z + d[1] >= 0.0f
                && nx[2] * x + ny[2] * y + nz[2] * z + d[2] >= 0.0f
                && nx[3] * x + ny[3] * y + nz[3] * z + d[3] >= 0.0f
                && nx[4] * x + ny[4] * y + nz[4] * z + d[4] >= 0.0f
                && nx[5] * x + ny[5] * y + nz[5] * z + d[5] >= 0.0f;
    }

    public boolean testBox(float minX, float minY, float minZ, float maxX, float maxY, float maxZ) {
        for (int p = 0; p < 6; p++) {
            float px = negX[p] ? minX : maxX;
            float py = negY[p] ? minY : maxY;
            float pz = negZ[p] ? minZ : maxZ;
            if (nx[p] * px + ny[p] * py + nz[p] * pz + d[p] < 0.0f) {
                return false;
            }
        }
        return true;
    }

    public byte classifyBox(float minX, float minY, float minZ, float maxX, float maxY, float maxZ) {
        boolean allInside = true;
        for (int p = 0; p < 6; p++) {
            float pnx = nx[p], pny = ny[p], pnz = nz[p], pd = d[p];
            boolean sx = negX[p], sy = negY[p], sz = negZ[p];
            float px = sx ? minX : maxX;
            float py = sy ? minY : maxY;
            float pz = sz ? minZ : maxZ;
            if (pnx * px + pny * py + pnz * pz + pd < 0.0f) {
                return OUTSIDE;
            }
            if (allInside) {
                float qx = sx ? maxX : minX;
                float qy = sy ? maxY : minY;
                float qz = sz ? maxZ : minZ;
                if (pnx * qx + pny * qy + pnz * qz + pd < 0.0f) {
                    allInside = false;
                }
            }
        }
        return allInside ? INSIDE : INTERSECT;
    }

    public int testBoxesSoA(
            float[] minX, float[] minY, float[] minZ,
            float[] maxX, float[] maxY, float[] maxZ,
            int count, byte[] outVisible) {
        if (SimdCaps.HAS_SIMD && count >= SimdCaps.FLOAT_LANES) {
            return VectorPath.testBoxesSoA(this, minX, minY, minZ, maxX, maxY, maxZ, count, outVisible);
        }
        int visibleCount = 0;
        for (int i = 0; i < count; i++) {
            boolean v = testBox(minX[i], minY[i], minZ[i], maxX[i], maxY[i], maxZ[i]);
            outVisible[i] = v ? (byte) 1 : (byte) 0;
            if (v) visibleCount++;
        }
        return visibleCount;
    }

    public int compactVisibleSoA(
            float[] minX, float[] minY, float[] minZ,
            float[] maxX, float[] maxY, float[] maxZ,
            int count, int[] outIndices) {
        if (SimdCaps.HAS_SIMD && count >= SimdCaps.FLOAT_LANES) {
            return VectorPath.compactVisibleSoA(this, minX, minY, minZ, maxX, maxY, maxZ, count, outIndices);
        }
        int out = 0;
        for (int i = 0; i < count; i++) {
            if (testBox(minX[i], minY[i], minZ[i], maxX[i], maxY[i], maxZ[i])) {
                outIndices[out++] = i;
            }
        }
        return out;
    }

    public void classifyBoxesSoA(
            float[] minX, float[] minY, float[] minZ,
            float[] maxX, float[] maxY, float[] maxZ,
            int count, byte[] outState) {
        if (SimdCaps.HAS_SIMD && count >= SimdCaps.FLOAT_LANES) {
            VectorPath.classifyBoxesSoA(this, minX, minY, minZ, maxX, maxY, maxZ, count, outState);
            return;
        }
        for (int i = 0; i < count; i++) {
            outState[i] = classifyBox(minX[i], minY[i], minZ[i], maxX[i], maxY[i], maxZ[i]);
        }
    }

    public boolean testSection(
            int sx, int sy, int sz,
            double camX, double camY, double camZ,
            boolean cameraRelativeFrustum) {
        float bx, by, bz;
        if (cameraRelativeFrustum) {
            if (Math.abs(camX) <= 1_000_000_000.0
                    && Math.abs(camY) <= 1_000_000_000.0
                    && Math.abs(camZ) <= 1_000_000_000.0) {
                int cfx = (int) Math.floor(camX);
                int cfy = (int) Math.floor(camY);
                int cfz = (int) Math.floor(camZ);
                bx = (float) ((sx << 4) - cfx) - (float) (camX - cfx);
                by = (float) ((sy << 4) - cfy) - (float) (camY - cfy);
                bz = (float) ((sz << 4) - cfz) - (float) (camZ - cfz);
            } else {
                bx = (float) ((sx << 4) - camX);
                by = (float) ((sy << 4) - camY);
                bz = (float) ((sz << 4) - camZ);
            }
        } else {
            bx = (float) (sx << 4);
            by = (float) (sy << 4);
            bz = (float) (sz << 4);
        }
        return testBox(bx, by, bz, bx + 16.0f, by + 16.0f, bz + 16.0f);
    }

    public int testSectionsWithFaceMasksSoA(
            int[] secX, int[] secY, int[] secZ, int count,
            double camX, double camY, double camZ,
            boolean cameraRelativeFrustum,
            int[] outVisibleIndices, byte[] outFaceMasks) {
        if (count <= 0) return 0;
        boolean safe = Math.abs(camX) <= 1_000_000_000.0
                && Math.abs(camY) <= 1_000_000_000.0
                && Math.abs(camZ) <= 1_000_000_000.0;
        if (SimdCaps.HAS_SIMD && count >= SimdCaps.FLOAT_LANES && safe) {
            return VectorPath.testSectionsWithFaceMasksSoA(
                    this, secX, secY, secZ, count, camX, camY, camZ,
                    cameraRelativeFrustum, outVisibleIndices, outFaceMasks);
        }
        int out = 0;
        if (safe) {
            int maxSecX = ((int) Math.floor(camX)) >> 4;
            int minSecX = (((int) Math.ceil(camX)) - 1) >> 4;
            int maxSecY = ((int) Math.floor(camY)) >> 4;
            int minSecY = (((int) Math.ceil(camY)) - 1) >> 4;
            int maxSecZ = ((int) Math.floor(camZ)) >> 4;
            int minSecZ = (((int) Math.ceil(camZ)) - 1) >> 4;
            int cfx = (int) Math.floor(camX), cfy = (int) Math.floor(camY), cfz = (int) Math.floor(camZ);
            float frx = (float) (camX - cfx), fry = (float) (camY - cfy), frz = (float) (camZ - cfz);
            for (int i = 0; i < count; i++) {
                int sx = secX[i], sy = secY[i], sz = secZ[i];
                float bx = cameraRelativeFrustum ? (float) ((sx << 4) - cfx) - frx : (float) (sx << 4);
                float by = cameraRelativeFrustum ? (float) ((sy << 4) - cfy) - fry : (float) (sy << 4);
                float bz = cameraRelativeFrustum ? (float) ((sz << 4) - cfz) - frz : (float) (sz << 4);
                if (testBox(bx, by, bz, bx + 16.0f, by + 16.0f, bz + 16.0f)) {
                    outVisibleIndices[out] = i;
                    if (outFaceMasks != null) {
                        outFaceMasks[out] = (byte) ((sy >= minSecY ? 1 : 0)
                                | (sy <= maxSecY ? 2 : 0)
                                | (sz >= minSecZ ? 4 : 0)
                                | (sz <= maxSecZ ? 8 : 0)
                                | (sx >= minSecX ? 16 : 0)
                                | (sx <= maxSecX ? 32 : 0));
                    }
                    out++;
                }
            }
            return out;
        }
        for (int i = 0; i < count; i++) {
            int sx = secX[i], sy = secY[i], sz = secZ[i];
            if (testSection(sx, sy, sz, camX, camY, camZ, cameraRelativeFrustum)) {
                outVisibleIndices[out] = i;
                if (outFaceMasks != null) {
                    outFaceMasks[out] = (byte) OctantVisibilityGraph.computeSectionFaceVisibilityMask(
                            camX, camY, camZ, sx, sy, sz);
                }
                out++;
            }
        }
        return out;
    }

    public int testBoxesWithFaceMasksSoA(
            int[] minX, int[] minY, int[] minZ,
            int[] maxX, int[] maxY, int[] maxZ,
            int count,
            double camX, double camY, double camZ,
            boolean cameraRelativeFrustum,
            int[] outVisibleIndices, byte[] outFaceMasks) {
        if (count <= 0) return 0;
        boolean safe = Math.abs(camX) <= 1_000_000_000.0
                && Math.abs(camY) <= 1_000_000_000.0
                && Math.abs(camZ) <= 1_000_000_000.0;
        if (SimdCaps.HAS_SIMD && count >= SimdCaps.FLOAT_LANES && safe) {
            return VectorPath.testBoxesWithFaceMasksSoA(
                    this, minX, minY, minZ, maxX, maxY, maxZ, count,
                    camX, camY, camZ, cameraRelativeFrustum, outVisibleIndices, outFaceMasks);
        }
        int out = 0;
        int cfx = safe ? (int) Math.floor(camX) : 0;
        int cfy = safe ? (int) Math.floor(camY) : 0;
        int cfz = safe ? (int) Math.floor(camZ) : 0;
        float frx = safe ? (float) (camX - cfx) : 0.0f;
        float fry = safe ? (float) (camY - cfy) : 0.0f;
        float frz = safe ? (float) (camZ - cfz) : 0.0f;
        for (int i = 0; i < count; i++) {
            float bx0, by0, bz0, bx1, by1, bz1;
            if (cameraRelativeFrustum) {
                if (safe) {
                    bx0 = (float) (minX[i] - cfx) - frx;
                    by0 = (float) (minY[i] - cfy) - fry;
                    bz0 = (float) (minZ[i] - cfz) - frz;
                    bx1 = (float) (maxX[i] - cfx) - frx;
                    by1 = (float) (maxY[i] - cfy) - fry;
                    bz1 = (float) (maxZ[i] - cfz) - frz;
                } else {
                    bx0 = (float) (minX[i] - camX);
                    by0 = (float) (minY[i] - camY);
                    bz0 = (float) (minZ[i] - camZ);
                    bx1 = (float) (maxX[i] - camX);
                    by1 = (float) (maxY[i] - camY);
                    bz1 = (float) (maxZ[i] - camZ);
                }
            } else {
                bx0 = (float) minX[i]; by0 = (float) minY[i]; bz0 = (float) minZ[i];
                bx1 = (float) maxX[i]; by1 = (float) maxY[i]; bz1 = (float) maxZ[i];
            }
            if (testBox(bx0, by0, bz0, bx1, by1, bz1)) {
                outVisibleIndices[out] = i;
                if (outFaceMasks != null) {
                    outFaceMasks[out] = (byte) OctantVisibilityGraph.computeFaceVisibilityMask(
                            camX, camY, camZ,
                            minX[i], minY[i], minZ[i],
                            maxX[i], maxY[i], maxZ[i]);
                }
                out++;
            }
        }
        return out;
    }

    private static void scatterMaskBits(byte[] dst, int offset, long bits, int lanes) {
        if (lanes == 16) {
            LONG_LE_VIEW.set(dst, offset,     MASK8_TO_BYTES8[(int) (bits & 0xFFL)]);
            LONG_LE_VIEW.set(dst, offset + 8, MASK8_TO_BYTES8[(int) ((bits >>> 8) & 0xFFL)]);
        } else if (lanes == 8) {
            LONG_LE_VIEW.set(dst, offset, MASK8_TO_BYTES8[(int) (bits & 0xFFL)]);
        } else if (lanes == 4) {
            INT_LE_VIEW.set(dst, offset, (int) MASK8_TO_BYTES8[(int) (bits & 0x0FL)]);
        } else {
            for (int lane = 0; lane < lanes; lane++) {
                dst[offset + lane] = (byte) ((bits >>> lane) & 1L);
            }
        }
    }

    private static final class VectorPath {
        private static final VectorSpecies<Float> SPECIES = SimdCaps.floatSpecies();
        private static final VectorSpecies<Integer> INT_SPECIES =
                VectorSpecies.of(int.class, SPECIES.vectorShape());
        private static final int LANES = SPECIES.length();

        static int testBoxesSoA(
                SimdFrustum f,
                float[] minX, float[] minY, float[] minZ,
                float[] maxX, float[] maxY, float[] maxZ,
                int count, byte[] outVisible) {

            float nx0 = f.nx[0], ny0 = f.ny[0], nz0 = f.nz[0], d0 = f.d[0];
            float nx1 = f.nx[1], ny1 = f.ny[1], nz1 = f.nz[1], d1 = f.d[1];
            float nx2 = f.nx[2], ny2 = f.ny[2], nz2 = f.nz[2], d2 = f.d[2];
            float nx3 = f.nx[3], ny3 = f.ny[3], nz3 = f.nz[3], d3 = f.d[3];
            float nx4 = f.nx[4], ny4 = f.ny[4], nz4 = f.nz[4], d4 = f.d[4];
            float nx5 = f.nx[5], ny5 = f.ny[5], nz5 = f.nz[5], d5 = f.d[5];
            boolean sx0 = f.negX[0], sy0 = f.negY[0], sz0 = f.negZ[0];
            boolean sx1 = f.negX[1], sy1 = f.negY[1], sz1 = f.negZ[1];
            boolean sx2 = f.negX[2], sy2 = f.negY[2], sz2 = f.negZ[2];
            boolean sx3 = f.negX[3], sy3 = f.negY[3], sz3 = f.negZ[3];
            boolean sx4 = f.negX[4], sy4 = f.negY[4], sz4 = f.negZ[4];
            boolean sx5 = f.negX[5], sy5 = f.negY[5], sz5 = f.negZ[5];

            int visibleCount = 0;
            int i = 0;
            int vecLimit = SPECIES.loopBound(count);
            for (; i < vecLimit; i += LANES) {
                FloatVector vMinX = FloatVector.fromArray(SPECIES, minX, i);
                FloatVector vMaxX = FloatVector.fromArray(SPECIES, maxX, i);
                FloatVector vMinY = FloatVector.fromArray(SPECIES, minY, i);
                FloatVector vMaxY = FloatVector.fromArray(SPECIES, maxY, i);
                FloatVector vMinZ = FloatVector.fromArray(SPECIES, minZ, i);
                FloatVector vMaxZ = FloatVector.fromArray(SPECIES, maxZ, i);

                VectorMask<Float> vis = (sx0 ? vMinX : vMaxX).mul(nx0)
                        .add((sy0 ? vMinY : vMaxY).mul(ny0))
                        .add((sz0 ? vMinZ : vMaxZ).mul(nz0))
                        .add(d0).compare(VectorOperators.LT, 0.0f).not();
                vis = vis.and((sx1 ? vMinX : vMaxX).mul(nx1)
                        .add((sy1 ? vMinY : vMaxY).mul(ny1))
                        .add((sz1 ? vMinZ : vMaxZ).mul(nz1))
                        .add(d1).compare(VectorOperators.LT, 0.0f).not());
                vis = vis.and((sx2 ? vMinX : vMaxX).mul(nx2)
                        .add((sy2 ? vMinY : vMaxY).mul(ny2))
                        .add((sz2 ? vMinZ : vMaxZ).mul(nz2))
                        .add(d2).compare(VectorOperators.LT, 0.0f).not());
                vis = vis.and((sx3 ? vMinX : vMaxX).mul(nx3)
                        .add((sy3 ? vMinY : vMaxY).mul(ny3))
                        .add((sz3 ? vMinZ : vMaxZ).mul(nz3))
                        .add(d3).compare(VectorOperators.LT, 0.0f).not());
                vis = vis.and((sx4 ? vMinX : vMaxX).mul(nx4)
                        .add((sy4 ? vMinY : vMaxY).mul(ny4))
                        .add((sz4 ? vMinZ : vMaxZ).mul(nz4))
                        .add(d4).compare(VectorOperators.LT, 0.0f).not());
                vis = vis.and((sx5 ? vMinX : vMaxX).mul(nx5)
                        .add((sy5 ? vMinY : vMaxY).mul(ny5))
                        .add((sz5 ? vMinZ : vMaxZ).mul(nz5))
                        .add(d5).compare(VectorOperators.LT, 0.0f).not());

                long bits = vis.toLong();
                scatterMaskBits(outVisible, i, bits, LANES);
                visibleCount += Long.bitCount(bits);
            }
            for (; i < count; i++) {
                boolean v = f.testBox(minX[i], minY[i], minZ[i], maxX[i], maxY[i], maxZ[i]);
                outVisible[i] = v ? (byte) 1 : (byte) 0;
                if (v) visibleCount++;
            }
            return visibleCount;
        }

        static int compactVisibleSoA(
                SimdFrustum f,
                float[] minX, float[] minY, float[] minZ,
                float[] maxX, float[] maxY, float[] maxZ,
                int count, int[] outIndices) {
            float nx0 = f.nx[0], ny0 = f.ny[0], nz0 = f.nz[0], d0 = f.d[0];
            float nx1 = f.nx[1], ny1 = f.ny[1], nz1 = f.nz[1], d1 = f.d[1];
            float nx2 = f.nx[2], ny2 = f.ny[2], nz2 = f.nz[2], d2 = f.d[2];
            float nx3 = f.nx[3], ny3 = f.ny[3], nz3 = f.nz[3], d3 = f.d[3];
            float nx4 = f.nx[4], ny4 = f.ny[4], nz4 = f.nz[4], d4 = f.d[4];
            float nx5 = f.nx[5], ny5 = f.ny[5], nz5 = f.nz[5], d5 = f.d[5];
            boolean sx0 = f.negX[0], sy0 = f.negY[0], sz0 = f.negZ[0];
            boolean sx1 = f.negX[1], sy1 = f.negY[1], sz1 = f.negZ[1];
            boolean sx2 = f.negX[2], sy2 = f.negY[2], sz2 = f.negZ[2];
            boolean sx3 = f.negX[3], sy3 = f.negY[3], sz3 = f.negZ[3];
            boolean sx4 = f.negX[4], sy4 = f.negY[4], sz4 = f.negZ[4];
            boolean sx5 = f.negX[5], sy5 = f.negY[5], sz5 = f.negZ[5];

            int out = 0;
            int i = 0;
            int vecLimit = SPECIES.loopBound(count);
            for (; i < vecLimit; i += LANES) {
                FloatVector vMinX = FloatVector.fromArray(SPECIES, minX, i);
                FloatVector vMaxX = FloatVector.fromArray(SPECIES, maxX, i);
                FloatVector vMinY = FloatVector.fromArray(SPECIES, minY, i);
                FloatVector vMaxY = FloatVector.fromArray(SPECIES, maxY, i);
                FloatVector vMinZ = FloatVector.fromArray(SPECIES, minZ, i);
                FloatVector vMaxZ = FloatVector.fromArray(SPECIES, maxZ, i);

                VectorMask<Float> vis = (sx0 ? vMinX : vMaxX).mul(nx0)
                        .add((sy0 ? vMinY : vMaxY).mul(ny0))
                        .add((sz0 ? vMinZ : vMaxZ).mul(nz0))
                        .add(d0).compare(VectorOperators.LT, 0.0f).not();
                vis = vis.and((sx1 ? vMinX : vMaxX).mul(nx1)
                        .add((sy1 ? vMinY : vMaxY).mul(ny1))
                        .add((sz1 ? vMinZ : vMaxZ).mul(nz1))
                        .add(d1).compare(VectorOperators.LT, 0.0f).not());
                vis = vis.and((sx2 ? vMinX : vMaxX).mul(nx2)
                        .add((sy2 ? vMinY : vMaxY).mul(ny2))
                        .add((sz2 ? vMinZ : vMaxZ).mul(nz2))
                        .add(d2).compare(VectorOperators.LT, 0.0f).not());
                vis = vis.and((sx3 ? vMinX : vMaxX).mul(nx3)
                        .add((sy3 ? vMinY : vMaxY).mul(ny3))
                        .add((sz3 ? vMinZ : vMaxZ).mul(nz3))
                        .add(d3).compare(VectorOperators.LT, 0.0f).not());
                vis = vis.and((sx4 ? vMinX : vMaxX).mul(nx4)
                        .add((sy4 ? vMinY : vMaxY).mul(ny4))
                        .add((sz4 ? vMinZ : vMaxZ).mul(nz4))
                        .add(d4).compare(VectorOperators.LT, 0.0f).not());
                vis = vis.and((sx5 ? vMinX : vMaxX).mul(nx5)
                        .add((sy5 ? vMinY : vMaxY).mul(ny5))
                        .add((sz5 ? vMinZ : vMaxZ).mul(nz5))
                        .add(d5).compare(VectorOperators.LT, 0.0f).not());

                long bits = vis.toLong();
                while (bits != 0L) {
                    int lane = Long.numberOfTrailingZeros(bits);
                    bits &= bits - 1L;
                    outIndices[out++] = i + lane;
                }
            }
            for (; i < count; i++) {
                if (f.testBox(minX[i], minY[i], minZ[i], maxX[i], maxY[i], maxZ[i])) {
                    outIndices[out++] = i;
                }
            }
            return out;
        }

        static void classifyBoxesSoA(
                SimdFrustum f,
                float[] minX, float[] minY, float[] minZ,
                float[] maxX, float[] maxY, float[] maxZ,
                int count, byte[] outState) {
            float nx0 = f.nx[0], ny0 = f.ny[0], nz0 = f.nz[0], d0 = f.d[0];
            float nx1 = f.nx[1], ny1 = f.ny[1], nz1 = f.nz[1], d1 = f.d[1];
            float nx2 = f.nx[2], ny2 = f.ny[2], nz2 = f.nz[2], d2 = f.d[2];
            float nx3 = f.nx[3], ny3 = f.ny[3], nz3 = f.nz[3], d3 = f.d[3];
            float nx4 = f.nx[4], ny4 = f.ny[4], nz4 = f.nz[4], d4 = f.d[4];
            float nx5 = f.nx[5], ny5 = f.ny[5], nz5 = f.nz[5], d5 = f.d[5];
            boolean sx0 = f.negX[0], sy0 = f.negY[0], sz0 = f.negZ[0];
            boolean sx1 = f.negX[1], sy1 = f.negY[1], sz1 = f.negZ[1];
            boolean sx2 = f.negX[2], sy2 = f.negY[2], sz2 = f.negZ[2];
            boolean sx3 = f.negX[3], sy3 = f.negY[3], sz3 = f.negZ[3];
            boolean sx4 = f.negX[4], sy4 = f.negY[4], sz4 = f.negZ[4];
            boolean sx5 = f.negX[5], sy5 = f.negY[5], sz5 = f.negZ[5];

            int i = 0;
            int vecLimit = SPECIES.loopBound(count);
            for (; i < vecLimit; i += LANES) {
                FloatVector vMinX = FloatVector.fromArray(SPECIES, minX, i);
                FloatVector vMaxX = FloatVector.fromArray(SPECIES, maxX, i);
                FloatVector vMinY = FloatVector.fromArray(SPECIES, minY, i);
                FloatVector vMaxY = FloatVector.fromArray(SPECIES, maxY, i);
                FloatVector vMinZ = FloatVector.fromArray(SPECIES, minZ, i);
                FloatVector vMaxZ = FloatVector.fromArray(SPECIES, maxZ, i);

                VectorMask<Float> vis = (sx0 ? vMinX : vMaxX).mul(nx0)
                        .add((sy0 ? vMinY : vMaxY).mul(ny0))
                        .add((sz0 ? vMinZ : vMaxZ).mul(nz0))
                        .add(d0).compare(VectorOperators.LT, 0.0f).not();
                vis = vis.and((sx1 ? vMinX : vMaxX).mul(nx1)
                        .add((sy1 ? vMinY : vMaxY).mul(ny1))
                        .add((sz1 ? vMinZ : vMaxZ).mul(nz1))
                        .add(d1).compare(VectorOperators.LT, 0.0f).not());
                vis = vis.and((sx2 ? vMinX : vMaxX).mul(nx2)
                        .add((sy2 ? vMinY : vMaxY).mul(ny2))
                        .add((sz2 ? vMinZ : vMaxZ).mul(nz2))
                        .add(d2).compare(VectorOperators.LT, 0.0f).not());
                vis = vis.and((sx3 ? vMinX : vMaxX).mul(nx3)
                        .add((sy3 ? vMinY : vMaxY).mul(ny3))
                        .add((sz3 ? vMinZ : vMaxZ).mul(nz3))
                        .add(d3).compare(VectorOperators.LT, 0.0f).not());
                vis = vis.and((sx4 ? vMinX : vMaxX).mul(nx4)
                        .add((sy4 ? vMinY : vMaxY).mul(ny4))
                        .add((sz4 ? vMinZ : vMaxZ).mul(nz4))
                        .add(d4).compare(VectorOperators.LT, 0.0f).not());
                vis = vis.and((sx5 ? vMinX : vMaxX).mul(nx5)
                        .add((sy5 ? vMinY : vMaxY).mul(ny5))
                        .add((sz5 ? vMinZ : vMaxZ).mul(nz5))
                        .add(d5).compare(VectorOperators.LT, 0.0f).not());

                long visBits = vis.toLong();
                if (visBits == 0L) {
                    scatterMaskBits(outState, i, 0L, LANES);
                    continue;
                }
                VectorMask<Float> ins = vis;
                ins = ins.and((sx0 ? vMaxX : vMinX).mul(nx0)
                        .add((sy0 ? vMaxY : vMinY).mul(ny0))
                        .add((sz0 ? vMaxZ : vMinZ).mul(nz0))
                        .add(d0).compare(VectorOperators.LT, 0.0f).not());
                ins = ins.and((sx1 ? vMaxX : vMinX).mul(nx1)
                        .add((sy1 ? vMaxY : vMinY).mul(ny1))
                        .add((sz1 ? vMaxZ : vMinZ).mul(nz1))
                        .add(d1).compare(VectorOperators.LT, 0.0f).not());
                ins = ins.and((sx2 ? vMaxX : vMinX).mul(nx2)
                        .add((sy2 ? vMaxY : vMinY).mul(ny2))
                        .add((sz2 ? vMaxZ : vMinZ).mul(nz2))
                        .add(d2).compare(VectorOperators.LT, 0.0f).not());
                ins = ins.and((sx3 ? vMaxX : vMinX).mul(nx3)
                        .add((sy3 ? vMaxY : vMinY).mul(ny3))
                        .add((sz3 ? vMaxZ : vMinZ).mul(nz3))
                        .add(d3).compare(VectorOperators.LT, 0.0f).not());
                ins = ins.and((sx4 ? vMaxX : vMinX).mul(nx4)
                        .add((sy4 ? vMaxY : vMinY).mul(ny4))
                        .add((sz4 ? vMaxZ : vMinZ).mul(nz4))
                        .add(d4).compare(VectorOperators.LT, 0.0f).not());
                ins = ins.and((sx5 ? vMaxX : vMinX).mul(nx5)
                        .add((sy5 ? vMaxY : vMinY).mul(ny5))
                        .add((sz5 ? vMaxZ : vMinZ).mul(nz5))
                        .add(d5).compare(VectorOperators.LT, 0.0f).not());
                long insBits = ins.toLong();
                for (int lane = 0; lane < LANES; lane++) {
                    long bit = 1L << lane;
                    outState[i + lane] = (visBits & bit) == 0L ? OUTSIDE : ((insBits & bit) != 0L ? INSIDE : INTERSECT);
                }
            }
            for (; i < count; i++) {
                outState[i] = f.classifyBox(minX[i], minY[i], minZ[i], maxX[i], maxY[i], maxZ[i]);
            }
        }

        static int testSectionsWithFaceMasksSoA(
                SimdFrustum f,
                int[] secX, int[] secY, int[] secZ, int count,
                double camX, double camY, double camZ,
                boolean cameraRelativeFrustum,
                int[] outVisibleIndices, byte[] outFaceMasks) {
            int cfx = (int) Math.floor(camX);
            int cfy = (int) Math.floor(camY);
            int cfz = (int) Math.floor(camZ);
            float frx = (float) (camX - cfx);
            float fry = (float) (camY - cfy);
            float frz = (float) (camZ - cfz);

            int maxSecX = cfx >> 4;
            int minSecX = (((int) Math.ceil(camX)) - 1) >> 4;
            int maxSecY = cfy >> 4;
            int minSecY = (((int) Math.ceil(camY)) - 1) >> 4;
            int maxSecZ = cfz >> 4;
            int minSecZ = (((int) Math.ceil(camZ)) - 1) >> 4;

            float nx0 = f.nx[0], ny0 = f.ny[0], nz0 = f.nz[0], d0 = f.d[0];
            float nx1 = f.nx[1], ny1 = f.ny[1], nz1 = f.nz[1], d1 = f.d[1];
            float nx2 = f.nx[2], ny2 = f.ny[2], nz2 = f.nz[2], d2 = f.d[2];
            float nx3 = f.nx[3], ny3 = f.ny[3], nz3 = f.nz[3], d3 = f.d[3];
            float nx4 = f.nx[4], ny4 = f.ny[4], nz4 = f.nz[4], d4 = f.d[4];
            float nx5 = f.nx[5], ny5 = f.ny[5], nz5 = f.nz[5], d5 = f.d[5];
            boolean sx0 = f.negX[0], sy0 = f.negY[0], sz0 = f.negZ[0];
            boolean sx1 = f.negX[1], sy1 = f.negY[1], sz1 = f.negZ[1];
            boolean sx2 = f.negX[2], sy2 = f.negY[2], sz2 = f.negZ[2];
            boolean sx3 = f.negX[3], sy3 = f.negY[3], sz3 = f.negZ[3];
            boolean sx4 = f.negX[4], sy4 = f.negY[4], sz4 = f.negZ[4];
            boolean sx5 = f.negX[5], sy5 = f.negY[5], sz5 = f.negZ[5];

            int out = 0;
            int i = 0;
            int vecLimit = SPECIES.loopBound(count);
            for (; i < vecLimit; i += LANES) {
                IntVector isx = IntVector.fromArray(INT_SPECIES, secX, i);
                IntVector isy = IntVector.fromArray(INT_SPECIES, secY, i);
                IntVector isz = IntVector.fromArray(INT_SPECIES, secZ, i);

                FloatVector vMinX, vMinY, vMinZ;
                if (cameraRelativeFrustum) {
                    vMinX = ((FloatVector) isx.lanewise(VectorOperators.LSHL, 4).sub(cfx)
                            .convertShape(VectorOperators.I2F, SPECIES, 0)).sub(frx);
                    vMinY = ((FloatVector) isy.lanewise(VectorOperators.LSHL, 4).sub(cfy)
                            .convertShape(VectorOperators.I2F, SPECIES, 0)).sub(fry);
                    vMinZ = ((FloatVector) isz.lanewise(VectorOperators.LSHL, 4).sub(cfz)
                            .convertShape(VectorOperators.I2F, SPECIES, 0)).sub(frz);
                } else {
                    vMinX = (FloatVector) isx.lanewise(VectorOperators.LSHL, 4)
                            .convertShape(VectorOperators.I2F, SPECIES, 0);
                    vMinY = (FloatVector) isy.lanewise(VectorOperators.LSHL, 4)
                            .convertShape(VectorOperators.I2F, SPECIES, 0);
                    vMinZ = (FloatVector) isz.lanewise(VectorOperators.LSHL, 4)
                            .convertShape(VectorOperators.I2F, SPECIES, 0);
                }
                FloatVector vMaxX = vMinX.add(16.0f);
                FloatVector vMaxY = vMinY.add(16.0f);
                FloatVector vMaxZ = vMinZ.add(16.0f);

                VectorMask<Float> vis = (sx0 ? vMinX : vMaxX).mul(nx0)
                        .add((sy0 ? vMinY : vMaxY).mul(ny0))
                        .add((sz0 ? vMinZ : vMaxZ).mul(nz0))
                        .add(d0).compare(VectorOperators.LT, 0.0f).not();
                vis = vis.and((sx1 ? vMinX : vMaxX).mul(nx1)
                        .add((sy1 ? vMinY : vMaxY).mul(ny1))
                        .add((sz1 ? vMinZ : vMaxZ).mul(nz1))
                        .add(d1).compare(VectorOperators.LT, 0.0f).not());
                vis = vis.and((sx2 ? vMinX : vMaxX).mul(nx2)
                        .add((sy2 ? vMinY : vMaxY).mul(ny2))
                        .add((sz2 ? vMinZ : vMaxZ).mul(nz2))
                        .add(d2).compare(VectorOperators.LT, 0.0f).not());
                vis = vis.and((sx3 ? vMinX : vMaxX).mul(nx3)
                        .add((sy3 ? vMinY : vMaxY).mul(ny3))
                        .add((sz3 ? vMinZ : vMaxZ).mul(nz3))
                        .add(d3).compare(VectorOperators.LT, 0.0f).not());
                vis = vis.and((sx4 ? vMinX : vMaxX).mul(nx4)
                        .add((sy4 ? vMinY : vMaxY).mul(ny4))
                        .add((sz4 ? vMinZ : vMaxZ).mul(nz4))
                        .add(d4).compare(VectorOperators.LT, 0.0f).not());
                vis = vis.and((sx5 ? vMinX : vMaxX).mul(nx5)
                        .add((sy5 ? vMinY : vMaxY).mul(ny5))
                        .add((sz5 ? vMinZ : vMaxZ).mul(nz5))
                        .add(d5).compare(VectorOperators.LT, 0.0f).not());

                long bits = vis.toLong();
                if (outFaceMasks != null) {
                    while (bits != 0L) {
                        int lane = Long.numberOfTrailingZeros(bits);
                        bits &= bits - 1L;
                        int idx = i + lane;
                        int sx = secX[idx], sy = secY[idx], sz = secZ[idx];
                        outVisibleIndices[out] = idx;
                        outFaceMasks[out] = (byte) ((sy >= minSecY ? 1 : 0)
                                | (sy <= maxSecY ? 2 : 0)
                                | (sz >= minSecZ ? 4 : 0)
                                | (sz <= maxSecZ ? 8 : 0)
                                | (sx >= minSecX ? 16 : 0)
                                | (sx <= maxSecX ? 32 : 0));
                        out++;
                    }
                } else {
                    while (bits != 0L) {
                        int lane = Long.numberOfTrailingZeros(bits);
                        bits &= bits - 1L;
                        outVisibleIndices[out++] = i + lane;
                    }
                }
            }
            for (; i < count; i++) {
                int sx = secX[i], sy = secY[i], sz = secZ[i];
                float bx = cameraRelativeFrustum ? (float) ((sx << 4) - cfx) - frx : (float) (sx << 4);
                float by = cameraRelativeFrustum ? (float) ((sy << 4) - cfy) - fry : (float) (sy << 4);
                float bz = cameraRelativeFrustum ? (float) ((sz << 4) - cfz) - frz : (float) (sz << 4);
                if (f.testBox(bx, by, bz, bx + 16.0f, by + 16.0f, bz + 16.0f)) {
                    outVisibleIndices[out] = i;
                    if (outFaceMasks != null) {
                        outFaceMasks[out] = (byte) ((sy >= minSecY ? 1 : 0)
                                | (sy <= maxSecY ? 2 : 0)
                                | (sz >= minSecZ ? 4 : 0)
                                | (sz <= maxSecZ ? 8 : 0)
                                | (sx >= minSecX ? 16 : 0)
                                | (sx <= maxSecX ? 32 : 0));
                    }
                    out++;
                }
            }
            return out;
        }

        static int testBoxesWithFaceMasksSoA(
                SimdFrustum f,
                int[] minX, int[] minY, int[] minZ,
                int[] maxX, int[] maxY, int[] maxZ,
                int count,
                double camX, double camY, double camZ,
                boolean cameraRelativeFrustum,
                int[] outVisibleIndices, byte[] outFaceMasks) {
            int cfx = (int) Math.floor(camX), ccx = (int) Math.ceil(camX);
            int cfy = (int) Math.floor(camY), ccy = (int) Math.ceil(camY);
            int cfz = (int) Math.floor(camZ), ccz = (int) Math.ceil(camZ);
            float frx = (float) (camX - cfx);
            float fry = (float) (camY - cfy);
            float frz = (float) (camZ - cfz);

            float nx0 = f.nx[0], ny0 = f.ny[0], nz0 = f.nz[0], d0 = f.d[0];
            float nx1 = f.nx[1], ny1 = f.ny[1], nz1 = f.nz[1], d1 = f.d[1];
            float nx2 = f.nx[2], ny2 = f.ny[2], nz2 = f.nz[2], d2 = f.d[2];
            float nx3 = f.nx[3], ny3 = f.ny[3], nz3 = f.nz[3], d3 = f.d[3];
            float nx4 = f.nx[4], ny4 = f.ny[4], nz4 = f.nz[4], d4 = f.d[4];
            float nx5 = f.nx[5], ny5 = f.ny[5], nz5 = f.nz[5], d5 = f.d[5];
            boolean sx0 = f.negX[0], sy0 = f.negY[0], sz0 = f.negZ[0];
            boolean sx1 = f.negX[1], sy1 = f.negY[1], sz1 = f.negZ[1];
            boolean sx2 = f.negX[2], sy2 = f.negY[2], sz2 = f.negZ[2];
            boolean sx3 = f.negX[3], sy3 = f.negY[3], sz3 = f.negZ[3];
            boolean sx4 = f.negX[4], sy4 = f.negY[4], sz4 = f.negZ[4];
            boolean sx5 = f.negX[5], sy5 = f.negY[5], sz5 = f.negZ[5];

            int out = 0;
            int i = 0;
            int vecLimit = SPECIES.loopBound(count);
            for (; i < vecLimit; i += LANES) {
                IntVector imnX = IntVector.fromArray(INT_SPECIES, minX, i);
                IntVector imnY = IntVector.fromArray(INT_SPECIES, minY, i);
                IntVector imnZ = IntVector.fromArray(INT_SPECIES, minZ, i);
                IntVector imxX = IntVector.fromArray(INT_SPECIES, maxX, i);
                IntVector imxY = IntVector.fromArray(INT_SPECIES, maxY, i);
                IntVector imxZ = IntVector.fromArray(INT_SPECIES, maxZ, i);

                FloatVector vMinX, vMinY, vMinZ, vMaxX, vMaxY, vMaxZ;
                if (cameraRelativeFrustum) {
                    vMinX = ((FloatVector) imnX.sub(cfx).convertShape(VectorOperators.I2F, SPECIES, 0)).sub(frx);
                    vMinY = ((FloatVector) imnY.sub(cfy).convertShape(VectorOperators.I2F, SPECIES, 0)).sub(fry);
                    vMinZ = ((FloatVector) imnZ.sub(cfz).convertShape(VectorOperators.I2F, SPECIES, 0)).sub(frz);
                    vMaxX = ((FloatVector) imxX.sub(cfx).convertShape(VectorOperators.I2F, SPECIES, 0)).sub(frx);
                    vMaxY = ((FloatVector) imxY.sub(cfy).convertShape(VectorOperators.I2F, SPECIES, 0)).sub(fry);
                    vMaxZ = ((FloatVector) imxZ.sub(cfz).convertShape(VectorOperators.I2F, SPECIES, 0)).sub(frz);
                } else {
                    vMinX = (FloatVector) imnX.convertShape(VectorOperators.I2F, SPECIES, 0);
                    vMinY = (FloatVector) imnY.convertShape(VectorOperators.I2F, SPECIES, 0);
                    vMinZ = (FloatVector) imnZ.convertShape(VectorOperators.I2F, SPECIES, 0);
                    vMaxX = (FloatVector) imxX.convertShape(VectorOperators.I2F, SPECIES, 0);
                    vMaxY = (FloatVector) imxY.convertShape(VectorOperators.I2F, SPECIES, 0);
                    vMaxZ = (FloatVector) imxZ.convertShape(VectorOperators.I2F, SPECIES, 0);
                }

                VectorMask<Float> vis = (sx0 ? vMinX : vMaxX).mul(nx0)
                        .add((sy0 ? vMinY : vMaxY).mul(ny0))
                        .add((sz0 ? vMinZ : vMaxZ).mul(nz0))
                        .add(d0).compare(VectorOperators.LT, 0.0f).not();
                vis = vis.and((sx1 ? vMinX : vMaxX).mul(nx1)
                        .add((sy1 ? vMinY : vMaxY).mul(ny1))
                        .add((sz1 ? vMinZ : vMaxZ).mul(nz1))
                        .add(d1).compare(VectorOperators.LT, 0.0f).not());
                vis = vis.and((sx2 ? vMinX : vMaxX).mul(nx2)
                        .add((sy2 ? vMinY : vMaxY).mul(ny2))
                        .add((sz2 ? vMinZ : vMaxZ).mul(nz2))
                        .add(d2).compare(VectorOperators.LT, 0.0f).not());
                vis = vis.and((sx3 ? vMinX : vMaxX).mul(nx3)
                        .add((sy3 ? vMinY : vMaxY).mul(ny3))
                        .add((sz3 ? vMinZ : vMaxZ).mul(nz3))
                        .add(d3).compare(VectorOperators.LT, 0.0f).not());
                vis = vis.and((sx4 ? vMinX : vMaxX).mul(nx4)
                        .add((sy4 ? vMinY : vMaxY).mul(ny4))
                        .add((sz4 ? vMinZ : vMaxZ).mul(nz4))
                        .add(d4).compare(VectorOperators.LT, 0.0f).not());
                vis = vis.and((sx5 ? vMinX : vMaxX).mul(nx5)
                        .add((sy5 ? vMinY : vMaxY).mul(ny5))
                        .add((sz5 ? vMinZ : vMaxZ).mul(nz5))
                        .add(d5).compare(VectorOperators.LT, 0.0f).not());

                long bits = vis.toLong();
                if (outFaceMasks != null) {
                    while (bits != 0L) {
                        int lane = Long.numberOfTrailingZeros(bits);
                        bits &= bits - 1L;
                        int idx = i + lane;
                        outVisibleIndices[out] = idx;
                        outFaceMasks[out] = (byte) ((maxY[idx] >= ccy ? 1 : 0)
                                | (minY[idx] <= cfy ? 2 : 0)
                                | (maxZ[idx] >= ccz ? 4 : 0)
                                | (minZ[idx] <= cfz ? 8 : 0)
                                | (maxX[idx] >= ccx ? 16 : 0)
                                | (minX[idx] <= cfx ? 32 : 0));
                        out++;
                    }
                } else {
                    while (bits != 0L) {
                        int lane = Long.numberOfTrailingZeros(bits);
                        bits &= bits - 1L;
                        outVisibleIndices[out++] = i + lane;
                    }
                }
            }
            for (; i < count; i++) {
                float bx0 = cameraRelativeFrustum ? (float) (minX[i] - cfx) - frx : (float) minX[i];
                float by0 = cameraRelativeFrustum ? (float) (minY[i] - cfy) - fry : (float) minY[i];
                float bz0 = cameraRelativeFrustum ? (float) (minZ[i] - cfz) - frz : (float) minZ[i];
                float bx1 = cameraRelativeFrustum ? (float) (maxX[i] - cfx) - frx : (float) maxX[i];
                float by1 = cameraRelativeFrustum ? (float) (maxY[i] - cfy) - fry : (float) maxY[i];
                float bz1 = cameraRelativeFrustum ? (float) (maxZ[i] - cfz) - frz : (float) maxZ[i];
                if (f.testBox(bx0, by0, bz0, bx1, by1, bz1)) {
                    outVisibleIndices[out] = i;
                    if (outFaceMasks != null) {
                        outFaceMasks[out] = (byte) ((maxY[i] >= ccy ? 1 : 0)
                                | (minY[i] <= cfy ? 2 : 0)
                                | (maxZ[i] >= ccz ? 4 : 0)
                                | (minZ[i] <= cfz ? 8 : 0)
                                | (maxX[i] >= ccx ? 16 : 0)
                                | (minX[i] <= cfx ? 32 : 0));
                    }
                    out++;
                }
            }
            return out;
        }
    }

    public float nx(int plane) { return nx[plane]; }
    public float ny(int plane) { return ny[plane]; }
    public float nz(int plane) { return nz[plane]; }
    public float d(int plane)  { return d[plane]; }
}
