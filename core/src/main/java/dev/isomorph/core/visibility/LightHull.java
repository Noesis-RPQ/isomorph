package dev.isomorph.core.visibility;

import dev.isomorph.core.l0.SimdCaps;
import jdk.incubator.vector.FloatVector;
import jdk.incubator.vector.VectorMask;
import jdk.incubator.vector.VectorOperators;
import jdk.incubator.vector.VectorSpecies;

public final class LightHull {
    private static final int MAX_PLANES = 10;
    private static final float HULL_EPS = 1e-3f;

    private final float[] nx = new float[MAX_PLANES];
    private final float[] ny = new float[MAX_PLANES];
    private final float[] nz = new float[MAX_PLANES];
    private final float[] d = new float[MAX_PLANES];
    private final boolean[] posX = new boolean[MAX_PLANES];
    private final boolean[] posY = new boolean[MAX_PLANES];
    private final boolean[] posZ = new boolean[MAX_PLANES];
    private int planeCount;

    private final float[] pu = new float[8];
    private final float[] pv = new float[8];
    private final int[] order = new int[8];
    private final int[] hull = new int[16];

    private float ux, uy, uz;
    private float vx, vy, vz;
    private float lx, ly, lz;
    private float frustumMinL;
    private float frustumMaxL;

    public int planeCount() { return planeCount; }
    public float frustumMinL() { return frustumMinL; }
    public float frustumMaxL() { return frustumMaxL; }

    public void build(float[] corners, float lightX, float lightY, float lightZ) {
        if (corners.length < 24) {
            throw new IllegalArgumentException("Expected 8 corners (24 floats)");
        }
        float len = (float) Math.sqrt((double) lightX * lightX + (double) lightY * lightY + (double) lightZ * lightZ);
        if (len < 1e-7f) {
            planeCount = 0;
            return;
        }
        float invLen = 1.0f / len;
        lx = lightX * invLen;
        ly = lightY * invLen;
        lz = lightZ * invLen;

        if (Math.abs(ly) < 0.99f) {

            float uLen = (float) Math.sqrt((double) lz * lz + (double) lx * lx);
            ux = lz / uLen; uy = 0.0f; uz = -lx / uLen;
        } else {

            float uLen = (float) Math.sqrt((double) lz * lz + (double) ly * ly);
            ux = 0.0f; uy = -lz / uLen; uz = ly / uLen;
        }

        vx = ly * uz - lz * uy;
        vy = lz * ux - lx * uz;
        vz = lx * uy - ly * ux;

        float minL = Float.POSITIVE_INFINITY;
        float maxL = Float.NEGATIVE_INFINITY;
        for (int i = 0; i < 8; i++) {
            float x = corners[i * 3];
            float y = corners[i * 3 + 1];
            float z = corners[i * 3 + 2];
            pu[i] = ux * x + uy * y + uz * z;
            pv[i] = vx * x + vy * y + vz * z;
            float l = lx * x + ly * y + lz * z;
            if (l < minL) minL = l;
            if (l > maxL) maxL = l;
            order[i] = i;
        }
        frustumMinL = minL;
        frustumMaxL = maxL;

        for (int i = 1; i < 8; i++) {
            int idx = order[i];
            float keyU = pu[idx], keyV = pv[idx];
            int j = i - 1;
            while (j >= 0 && (pu[order[j]] > keyU || (pu[order[j]] == keyU && pv[order[j]] > keyV))) {
                order[j + 1] = order[j];
                j--;
            }
            order[j + 1] = idx;
        }

        int k = 0;
        for (int i = 0; i < 8; i++) {
            int p = order[i];
            while (k >= 2 && cross2(hull[k - 2], hull[k - 1], p) <= 0.0f) {
                k--;
            }
            hull[k++] = p;
        }
        int lowerEnd = k + 1;
        for (int i = 6; i >= 0; i--) {
            int p = order[i];
            while (k >= lowerEnd && cross2(hull[k - 2], hull[k - 1], p) <= 0.0f) {
                k--;
            }
            hull[k++] = p;
        }
        int hullVerts = k - 1;
        if (hullVerts < 3) {
            planeCount = 0;
            return;
        }

        planeCount = 0;

        addPlane(-lx, -ly, -lz, -minL + HULL_EPS);

        for (int i = 0; i < hullVerts; i++) {
            int a = hull[i];
            int b = hull[(i + 1) % hullVerts];
            float du = pu[b] - pu[a];
            float dv = pv[b] - pv[a];
            float eLen = (float) Math.sqrt((double) du * du + (double) dv * dv);
            if (eLen < 1e-6f) continue;

            float enu = dv / eLen;
            float env = -du / eLen;
            float pnx = enu * ux + env * vx;
            float pny = enu * uy + env * vy;
            float pnz = enu * uz + env * vz;
            float pd = enu * pu[a] + env * pv[a] + HULL_EPS;
            addPlane(pnx, pny, pnz, pd);
        }
    }

    public boolean canCastVisibleShadow(
            float minX, float minY, float minZ,
            float maxX, float maxY, float maxZ) {
        int pc = planeCount;
        for (int p = 0; p < pc; p++) {

            float qx = posX[p] ? minX : maxX;
            float qy = posY[p] ? minY : maxY;
            float qz = posZ[p] ? minZ : maxZ;
            if (nx[p] * qx + ny[p] * qy + nz[p] * qz > d[p]) {
                return false;
            }
        }
        return true;
    }

    public int filterShadowCastersSoA(
            float[] minX, float[] minY, float[] minZ,
            float[] maxX, float[] maxY, float[] maxZ,
            int count, byte[] outKeep) {
        int pc = planeCount;
        if (pc == 0) {
            for (int i = 0; i < count; i++) outKeep[i] = 1;
            return count;
        }
        if (SimdCaps.HAS_SIMD) {
            return VectorPath.filterSoA(this, minX, minY, minZ, maxX, maxY, maxZ, count, outKeep);
        }
        int kept = 0;
        for (int i = 0; i < count; i++) {
            boolean k = canCastVisibleShadow(minX[i], minY[i], minZ[i], maxX[i], maxY[i], maxZ[i]);
            outKeep[i] = k ? (byte) 1 : (byte) 0;
            if (k) kept++;
        }
        return kept;
    }

    private static final class VectorPath {
        private static final VectorSpecies<Float> SPECIES = SimdCaps.floatSpecies();
        private static final int LANES = SPECIES.length();

        static int filterSoA(
                LightHull h,
                float[] minX, float[] minY, float[] minZ,
                float[] maxX, float[] maxY, float[] maxZ,
                int count, byte[] outKeep) {
            int pc = h.planeCount;
            int kept = 0;
            int i = 0;
            int vecLimit = SPECIES.loopBound(count);
            for (; i < vecLimit; i += LANES) {
                VectorMask<Float> keep = SPECIES.maskAll(true);
                for (int p = 0; p < pc && keep.anyTrue(); p++) {
                    float[] ax = h.posX[p] ? minX : maxX;
                    float[] ay = h.posY[p] ? minY : maxY;
                    float[] az = h.posZ[p] ? minZ : maxZ;
                    FloatVector vx = FloatVector.fromArray(SPECIES, ax, i);
                    FloatVector vy = FloatVector.fromArray(SPECIES, ay, i);
                    FloatVector vz = FloatVector.fromArray(SPECIES, az, i);
                    FloatVector dot = FloatVector.broadcast(SPECIES, h.nx[p]).mul(vx)
                            .add(FloatVector.broadcast(SPECIES, h.ny[p]).mul(vy))
                            .add(FloatVector.broadcast(SPECIES, h.nz[p]).mul(vz));
                    keep = keep.and(dot.compare(VectorOperators.GT, h.d[p]).not());
                }
                long bits = keep.toLong();
                kept += Long.bitCount(bits);
                for (int lane = 0; lane < LANES; lane++) {
                    outKeep[i + lane] = (byte) ((bits >>> lane) & 1L);
                }
            }
            for (; i < count; i++) {
                boolean k = h.canCastVisibleShadow(minX[i], minY[i], minZ[i], maxX[i], maxY[i], maxZ[i]);
                outKeep[i] = k ? (byte) 1 : (byte) 0;
                if (k) kept++;
            }
            return kept;
        }
    }

    private void addPlane(float pnx, float pny, float pnz, float pd) {
        if (planeCount >= MAX_PLANES) return;
        int idx = planeCount++;
        nx[idx] = pnx;
        ny[idx] = pny;
        nz[idx] = pnz;
        d[idx] = pd;
        posX[idx] = pnx >= 0.0f;
        posY[idx] = pny >= 0.0f;
        posZ[idx] = pnz >= 0.0f;
    }

    private float cross2(int o, int a, int b) {
        return (pu[a] - pu[o]) * (pv[b] - pv[o]) - (pv[a] - pv[o]) * (pu[b] - pu[o]);
    }
}
