package dev.isomorph.core.render;

import dev.isomorph.core.l0.SimdCaps;
import jdk.incubator.vector.FloatVector;
import jdk.incubator.vector.VectorSpecies;

public final class SimdParticleBillboard {
    private static final int LANES = SimdCaps.FLOAT_LANES;

    private SimdParticleBillboard() {}

    public static int vectorLanes() {
        return LANES;
    }

    public static void basisFromQuaternion(
            float qx, float qy, float qz, float qw, float[] outBasis6) {
        float xx = qx * qx;
        float yy = qy * qy;
        float zz = qz * qz;
        float ww = qw * qw;
        float xy = qx * qy;
        float xz = qx * qz;
        float yz = qy * qz;
        float xw = qx * qw;
        float zw = qz * qw;
        float yw = qy * qw;
        float invNorm = 1.0f / (xx + yy + zz + ww);

        outBasis6[0] = (xx - yy - zz + ww) * invNorm;
        outBasis6[1] = (2.0f * (xy + zw)) * invNorm;
        outBasis6[2] = (2.0f * (xz - yw)) * invNorm;

        outBasis6[3] = (2.0f * (xy - zw)) * invNorm;
        outBasis6[4] = (yy - xx - zz + ww) * invNorm;
        outBasis6[5] = (2.0f * (yz + xw)) * invNorm;
    }

    public static void computeAlignedBatch(
            float rx, float ry, float rz,
            float ux, float uy, float uz,
            float[] px, float[] py, float[] pz, float[] size,
            int count,
            float[] x0, float[] y0, float[] z0,
            float[] x1, float[] y1, float[] z1,
            float[] x2, float[] y2, float[] z2,
            float[] x3, float[] y3, float[] z3) {
        if (count <= 0) {
            return;
        }

        final float d0x = rx + (-ux), d0y = ry + (-uy), d0z = rz + (-uz);
        final float d1x = rx + ux,    d1y = ry + uy,    d1z = rz + uz;
        final float d2x = -rx + ux,   d2y = -ry + uy,   d2z = -rz + uz;
        final float d3x = -rx + (-ux), d3y = -ry + (-uy), d3z = -rz + (-uz);

        int i = 0;
        if (SimdCaps.HAS_SIMD && count >= LANES) {
            i = VectorPath.computeAlignedExact(
                    d0x, d0y, d0z, d1x, d1y, d1z, d2x, d2y, d2z, d3x, d3y, d3z,
                    px, py, pz, size, count,
                    x0, y0, z0, x1, y1, z1, x2, y2, z2, x3, y3, z3);
        }
        computeAlignedScalarTail(
                d0x, d0y, d0z, d1x, d1y, d1z, d2x, d2y, d2z, d3x, d3y, d3z,
                px, py, pz, size, i, count,
                x0, y0, z0, x1, y1, z1, x2, y2, z2, x3, y3, z3);
    }

    public static void computeAlignedScalar(
            float rx, float ry, float rz,
            float ux, float uy, float uz,
            float[] px, float[] py, float[] pz, float[] size,
            int count,
            float[] x0, float[] y0, float[] z0,
            float[] x1, float[] y1, float[] z1,
            float[] x2, float[] y2, float[] z2,
            float[] x3, float[] y3, float[] z3) {
        if (count <= 0) {
            return;
        }
        final float d0x = rx + (-ux), d0y = ry + (-uy), d0z = rz + (-uz);
        final float d1x = rx + ux,    d1y = ry + uy,    d1z = rz + uz;
        final float d2x = -rx + ux,   d2y = -ry + uy,   d2z = -rz + uz;
        final float d3x = -rx + (-ux), d3y = -ry + (-uy), d3z = -rz + (-uz);
        computeAlignedScalarTail(
                d0x, d0y, d0z, d1x, d1y, d1z, d2x, d2y, d2z, d3x, d3y, d3z,
                px, py, pz, size, 0, count,
                x0, y0, z0, x1, y1, z1, x2, y2, z2, x3, y3, z3);
    }

    public static void computeAlignedBatchFma(
            float rx, float ry, float rz,
            float ux, float uy, float uz,
            float[] px, float[] py, float[] pz, float[] size,
            int count,
            float[] x0, float[] y0, float[] z0,
            float[] x1, float[] y1, float[] z1,
            float[] x2, float[] y2, float[] z2,
            float[] x3, float[] y3, float[] z3) {
        if (count <= 0) {
            return;
        }
        final float d0x = rx - ux,  d0y = ry - uy,  d0z = rz - uz;
        final float d1x = rx + ux,  d1y = ry + uy,  d1z = rz + uz;
        final float d2x = -rx + ux, d2y = -ry + uy, d2z = -rz + uz;
        final float d3x = -rx - ux, d3y = -ry - uy, d3z = -rz - uz;

        int i = 0;
        if (SimdCaps.HAS_SIMD && count >= LANES) {
            i = VectorPath.computeAlignedFma(
                    d0x, d0y, d0z, d1x, d1y, d1z, d2x, d2y, d2z, d3x, d3y, d3z,
                    px, py, pz, size, count,
                    x0, y0, z0, x1, y1, z1, x2, y2, z2, x3, y3, z3);
        }
        for (; i < count; i++) {
            float s = size[i], bx = px[i], by = py[i], bz = pz[i];
            x0[i] = Math.fma(d0x, s, bx); y0[i] = Math.fma(d0y, s, by); z0[i] = Math.fma(d0z, s, bz);
            x1[i] = Math.fma(d1x, s, bx); y1[i] = Math.fma(d1y, s, by); z1[i] = Math.fma(d1z, s, bz);
            x2[i] = Math.fma(d2x, s, bx); y2[i] = Math.fma(d2y, s, by); z2[i] = Math.fma(d2z, s, bz);
            x3[i] = Math.fma(d3x, s, bx); y3[i] = Math.fma(d3y, s, by); z3[i] = Math.fma(d3z, s, bz);
        }
    }

    public static void computeRolledBatch(
            float rx, float ry, float rz,
            float ux, float uy, float uz,
            float[] px, float[] py, float[] pz, float[] size, float[] roll,
            int count,
            float[] x0, float[] y0, float[] z0,
            float[] x1, float[] y1, float[] z1,
            float[] x2, float[] y2, float[] z2,
            float[] x3, float[] y3, float[] z3,
            float[] scratchCos, float[] scratchSin) {
        if (count <= 0) {
            return;
        }
        final float d0x = rx + (-ux), d0y = ry + (-uy), d0z = rz + (-uz);
        final float d1x = rx + ux,    d1y = ry + uy,    d1z = rz + uz;
        final float d2x = -rx + ux,   d2y = -ry + uy,   d2z = -rz + uz;
        final float d3x = -rx + (-ux), d3y = -ry + (-uy), d3z = -rz + (-uz);

        int i = 0;
        if (SimdCaps.HAS_SIMD && count >= LANES
                && scratchCos != null && scratchSin != null
                && scratchCos.length >= LANES && scratchSin.length >= LANES) {
            int limit = count - (count % LANES);
            for (; i < limit; i += LANES) {
                boolean anyRoll = false;
                for (int k = 0; k < LANES; k++) {
                    if (roll[i + k] != 0.0f) {
                        anyRoll = true;
                        break;
                    }
                }
                if (!anyRoll) {
                    VectorPath.computeAlignedExactChunk(
                            d0x, d0y, d0z, d1x, d1y, d1z, d2x, d2y, d2z, d3x, d3y, d3z,
                            px, py, pz, size, i,
                            x0, y0, z0, x1, y1, z1, x2, y2, z2, x3, y3, z3);
                } else {
                    for (int k = 0; k < LANES; k++) {
                        float a = roll[i + k];
                        if (a == 0.0f) {
                            scratchCos[k] = 1.0f;
                            scratchSin[k] = 0.0f;
                        } else {
                            scratchCos[k] = (float) Math.cos(a);
                            scratchSin[k] = (float) Math.sin(a);
                        }
                    }
                    VectorPath.computeRolledChunk(
                            rx, ry, rz, ux, uy, uz,
                            px, py, pz, size, scratchCos, scratchSin, i,
                            x0, y0, z0, x1, y1, z1, x2, y2, z2, x3, y3, z3);
                }
            }
        }

        for (; i < count; i++) {
            float a = roll[i];
            float s = size[i], bx = px[i], by = py[i], bz = pz[i];
            if (a == 0.0f) {
                x0[i] = d0x * s + bx; y0[i] = d0y * s + by; z0[i] = d0z * s + bz;
                x1[i] = d1x * s + bx; y1[i] = d1y * s + by; z1[i] = d1z * s + bz;
                x2[i] = d2x * s + bx; y2[i] = d2y * s + by; z2[i] = d2z * s + bz;
                x3[i] = d3x * s + bx; y3[i] = d3y * s + by; z3[i] = d3z * s + bz;
            } else {
                float c = (float) Math.cos(a);
                float sn = (float) Math.sin(a);
                float rrx = rx * c + ux * sn;
                float rry = ry * c + uy * sn;
                float rrz = rz * c + uz * sn;
                float rux = ux * c - rx * sn;
                float ruy = uy * c - ry * sn;
                float ruz = uz * c - rz * sn;

                x0[i] = (rrx - rux) * s + bx; y0[i] = (rry - ruy) * s + by; z0[i] = (rrz - ruz) * s + bz;
                x1[i] = (rrx + rux) * s + bx; y1[i] = (rry + ruy) * s + by; z1[i] = (rrz + ruz) * s + bz;
                x2[i] = (rux - rrx) * s + bx; y2[i] = (ruy - rry) * s + by; z2[i] = (ruz - rrz) * s + bz;
                x3[i] = (-rrx - rux) * s + bx; y3[i] = (-rry - ruy) * s + by; z3[i] = (-rrz - ruz) * s + bz;
            }
        }
    }

    public static void computeRolledScalar(
            float rx, float ry, float rz,
            float ux, float uy, float uz,
            float[] px, float[] py, float[] pz, float[] size, float[] roll,
            int count,
            float[] x0, float[] y0, float[] z0,
            float[] x1, float[] y1, float[] z1,
            float[] x2, float[] y2, float[] z2,
            float[] x3, float[] y3, float[] z3) {
        final float d0x = rx + (-ux), d0y = ry + (-uy), d0z = rz + (-uz);
        final float d1x = rx + ux,    d1y = ry + uy,    d1z = rz + uz;
        final float d2x = -rx + ux,   d2y = -ry + uy,   d2z = -rz + uz;
        final float d3x = -rx + (-ux), d3y = -ry + (-uy), d3z = -rz + (-uz);
        for (int i = 0; i < count; i++) {
            float a = roll[i];
            float s = size[i], bx = px[i], by = py[i], bz = pz[i];
            if (a == 0.0f) {
                x0[i] = d0x * s + bx; y0[i] = d0y * s + by; z0[i] = d0z * s + bz;
                x1[i] = d1x * s + bx; y1[i] = d1y * s + by; z1[i] = d1z * s + bz;
                x2[i] = d2x * s + bx; y2[i] = d2y * s + by; z2[i] = d2z * s + bz;
                x3[i] = d3x * s + bx; y3[i] = d3y * s + by; z3[i] = d3z * s + bz;
            } else {
                float c = (float) Math.cos(a);
                float sn = (float) Math.sin(a);
                float rrx = rx * c + ux * sn;
                float rry = ry * c + uy * sn;
                float rrz = rz * c + uz * sn;
                float rux = ux * c - rx * sn;
                float ruy = uy * c - ry * sn;
                float ruz = uz * c - rz * sn;

                x0[i] = (rrx - rux) * s + bx; y0[i] = (rry - ruy) * s + by; z0[i] = (rrz - ruz) * s + bz;
                x1[i] = (rrx + rux) * s + bx; y1[i] = (rry + ruy) * s + by; z1[i] = (rrz + ruz) * s + bz;
                x2[i] = (rux - rrx) * s + bx; y2[i] = (ruy - rry) * s + by; z2[i] = (ruz - rrz) * s + bz;
                x3[i] = (-rrx - rux) * s + bx; y3[i] = (-rry - ruy) * s + by; z3[i] = (-rrz - ruz) * s + bz;
            }
        }
    }

    public static void computeJomlQuaternionReference(
            float qx, float qy, float qz, float qw,
            float px, float py, float pz, float size, float roll,
            float[] out12) {
        float rqX = qx, rqY = qy, rqZ = qz, rqW = qw;
        if (roll != 0.0f) {
            float half = roll * 0.5f;
            float s = (float) Math.sin(half);
            float c = (float) Math.cos(half);
            rqX = qx * c + qy * s;
            rqY = qy * c - qx * s;
            rqZ = qw * s + qz * c;
            rqW = qw * c - qz * s;
        }
        float xx = rqX * rqX, yy = rqY * rqY, zz = rqZ * rqZ, ww = rqW * rqW;
        float xy = rqX * rqY, xz = rqX * rqZ, yz = rqY * rqZ;
        float xw = rqX * rqW, zw = rqZ * rqW, yw = rqY * rqW;
        float invNorm = 1.0f / (xx + yy + zz + ww);

        float m00 = (xx - yy - zz + ww) * invNorm;
        float m01 = (2.0f * (xy + zw)) * invNorm;
        float m02 = (2.0f * (xz - yw)) * invNorm;
        float m10 = (2.0f * (xy - zw)) * invNorm;
        float m11 = (yy - xx - zz + ww) * invNorm;
        float m12 = (2.0f * (yz + xw)) * invNorm;

        out12[0]  = (m00 *  1.0f + m10 * -1.0f) * size + px;
        out12[1]  = (m01 *  1.0f + m11 * -1.0f) * size + py;
        out12[2]  = (m02 *  1.0f + m12 * -1.0f) * size + pz;

        out12[3]  = (m00 *  1.0f + m10 *  1.0f) * size + px;
        out12[4]  = (m01 *  1.0f + m11 *  1.0f) * size + py;
        out12[5]  = (m02 *  1.0f + m12 *  1.0f) * size + pz;

        out12[6]  = (m00 * -1.0f + m10 *  1.0f) * size + px;
        out12[7]  = (m01 * -1.0f + m11 *  1.0f) * size + py;
        out12[8]  = (m02 * -1.0f + m12 *  1.0f) * size + pz;

        out12[9]  = (m00 * -1.0f + m10 * -1.0f) * size + px;
        out12[10] = (m01 * -1.0f + m11 * -1.0f) * size + py;
        out12[11] = (m02 * -1.0f + m12 * -1.0f) * size + pz;
    }

    private static void computeAlignedScalarTail(
            float d0x, float d0y, float d0z,
            float d1x, float d1y, float d1z,
            float d2x, float d2y, float d2z,
            float d3x, float d3y, float d3z,
            float[] px, float[] py, float[] pz, float[] size,
            int start, int count,
            float[] x0, float[] y0, float[] z0,
            float[] x1, float[] y1, float[] z1,
            float[] x2, float[] y2, float[] z2,
            float[] x3, float[] y3, float[] z3) {
        for (int i = start; i < count; i++) {
            float s = size[i], bx = px[i], by = py[i], bz = pz[i];
            x0[i] = d0x * s + bx; y0[i] = d0y * s + by; z0[i] = d0z * s + bz;
            x1[i] = d1x * s + bx; y1[i] = d1y * s + by; z1[i] = d1z * s + bz;
            x2[i] = d2x * s + bx; y2[i] = d2y * s + by; z2[i] = d2z * s + bz;
            x3[i] = d3x * s + bx; y3[i] = d3y * s + by; z3[i] = d3z * s + bz;
        }
    }

    private static final class VectorPath {
        private static final VectorSpecies<Float> SPECIES = FloatVector.SPECIES_PREFERRED;
        private static final int V_LANES = SPECIES.length();

        private VectorPath() {}

        static int computeAlignedExact(
                float d0x, float d0y, float d0z,
                float d1x, float d1y, float d1z,
                float d2x, float d2y, float d2z,
                float d3x, float d3y, float d3z,
                float[] px, float[] py, float[] pz, float[] size,
                int count,
                float[] x0, float[] y0, float[] z0,
                float[] x1, float[] y1, float[] z1,
                float[] x2, float[] y2, float[] z2,
                float[] x3, float[] y3, float[] z3) {
            int limit = SPECIES.loopBound(count);
            for (int i = 0; i < limit; i += V_LANES) {
                computeAlignedExactChunk(
                        d0x, d0y, d0z, d1x, d1y, d1z, d2x, d2y, d2z, d3x, d3y, d3z,
                        px, py, pz, size, i,
                        x0, y0, z0, x1, y1, z1, x2, y2, z2, x3, y3, z3);
            }
            return limit;
        }

        static void computeAlignedExactChunk(
                float d0x, float d0y, float d0z,
                float d1x, float d1y, float d1z,
                float d2x, float d2y, float d2z,
                float d3x, float d3y, float d3z,
                float[] px, float[] py, float[] pz, float[] size, int i,
                float[] x0, float[] y0, float[] z0,
                float[] x1, float[] y1, float[] z1,
                float[] x2, float[] y2, float[] z2,
                float[] x3, float[] y3, float[] z3) {
            FloatVector vs = FloatVector.fromArray(SPECIES, size, i);
            FloatVector vx = FloatVector.fromArray(SPECIES, px, i);
            FloatVector vy = FloatVector.fromArray(SPECIES, py, i);
            FloatVector vz = FloatVector.fromArray(SPECIES, pz, i);

            vs.mul(d0x).add(vx).intoArray(x0, i);
            vs.mul(d0y).add(vy).intoArray(y0, i);
            vs.mul(d0z).add(vz).intoArray(z0, i);

            vs.mul(d1x).add(vx).intoArray(x1, i);
            vs.mul(d1y).add(vy).intoArray(y1, i);
            vs.mul(d1z).add(vz).intoArray(z1, i);

            vs.mul(d2x).add(vx).intoArray(x2, i);
            vs.mul(d2y).add(vy).intoArray(y2, i);
            vs.mul(d2z).add(vz).intoArray(z2, i);

            vs.mul(d3x).add(vx).intoArray(x3, i);
            vs.mul(d3y).add(vy).intoArray(y3, i);
            vs.mul(d3z).add(vz).intoArray(z3, i);
        }

        static int computeAlignedFma(
                float d0x, float d0y, float d0z,
                float d1x, float d1y, float d1z,
                float d2x, float d2y, float d2z,
                float d3x, float d3y, float d3z,
                float[] px, float[] py, float[] pz, float[] size,
                int count,
                float[] x0, float[] y0, float[] z0,
                float[] x1, float[] y1, float[] z1,
                float[] x2, float[] y2, float[] z2,
                float[] x3, float[] y3, float[] z3) {
            int limit = SPECIES.loopBound(count);
            for (int i = 0; i < limit; i += V_LANES) {
                computeAlignedFmaChunk(
                        d0x, d0y, d0z, d1x, d1y, d1z, d2x, d2y, d2z, d3x, d3y, d3z,
                        px, py, pz, size, i,
                        x0, y0, z0, x1, y1, z1, x2, y2, z2, x3, y3, z3);
            }
            return limit;
        }

        private static void computeAlignedFmaChunk(
                float d0x, float d0y, float d0z,
                float d1x, float d1y, float d1z,
                float d2x, float d2y, float d2z,
                float d3x, float d3y, float d3z,
                float[] px, float[] py, float[] pz, float[] size, int i,
                float[] x0, float[] y0, float[] z0,
                float[] x1, float[] y1, float[] z1,
                float[] x2, float[] y2, float[] z2,
                float[] x3, float[] y3, float[] z3) {
            FloatVector vs = FloatVector.fromArray(SPECIES, size, i);
            FloatVector vx = FloatVector.fromArray(SPECIES, px, i);
            FloatVector vy = FloatVector.fromArray(SPECIES, py, i);
            FloatVector vz = FloatVector.fromArray(SPECIES, pz, i);

            vs.fma(FloatVector.broadcast(SPECIES, d0x), vx).intoArray(x0, i);
            vs.fma(FloatVector.broadcast(SPECIES, d0y), vy).intoArray(y0, i);
            vs.fma(FloatVector.broadcast(SPECIES, d0z), vz).intoArray(z0, i);

            vs.fma(FloatVector.broadcast(SPECIES, d1x), vx).intoArray(x1, i);
            vs.fma(FloatVector.broadcast(SPECIES, d1y), vy).intoArray(y1, i);
            vs.fma(FloatVector.broadcast(SPECIES, d1z), vz).intoArray(z1, i);

            vs.fma(FloatVector.broadcast(SPECIES, d2x), vx).intoArray(x2, i);
            vs.fma(FloatVector.broadcast(SPECIES, d2y), vy).intoArray(y2, i);
            vs.fma(FloatVector.broadcast(SPECIES, d2z), vz).intoArray(z2, i);

            vs.fma(FloatVector.broadcast(SPECIES, d3x), vx).intoArray(x3, i);
            vs.fma(FloatVector.broadcast(SPECIES, d3y), vy).intoArray(y3, i);
            vs.fma(FloatVector.broadcast(SPECIES, d3z), vz).intoArray(z3, i);
        }

        static void computeRolledChunk(
                float rx, float ry, float rz,
                float ux, float uy, float uz,
                float[] px, float[] py, float[] pz, float[] size,
                float[] cosBuf, float[] sinBuf, int i,
                float[] x0, float[] y0, float[] z0,
                float[] x1, float[] y1, float[] z1,
                float[] x2, float[] y2, float[] z2,
                float[] x3, float[] y3, float[] z3) {
            FloatVector vc = FloatVector.fromArray(SPECIES, cosBuf, 0);
            FloatVector vsn = FloatVector.fromArray(SPECIES, sinBuf, 0);
            FloatVector vs = FloatVector.fromArray(SPECIES, size, i);

            FloatVector vx = FloatVector.fromArray(SPECIES, px, i);
            FloatVector rrx = vc.mul(rx).add(vsn.mul(ux));
            FloatVector rux = vc.mul(ux).sub(vsn.mul(rx));
            rrx.sub(rux).mul(vs).add(vx).intoArray(x0, i);
            rrx.add(rux).mul(vs).add(vx).intoArray(x1, i);
            rux.sub(rrx).mul(vs).add(vx).intoArray(x2, i);
            rrx.neg().sub(rux).mul(vs).add(vx).intoArray(x3, i);

            FloatVector vy = FloatVector.fromArray(SPECIES, py, i);
            FloatVector rry = vc.mul(ry).add(vsn.mul(uy));
            FloatVector ruy = vc.mul(uy).sub(vsn.mul(ry));
            rry.sub(ruy).mul(vs).add(vy).intoArray(y0, i);
            rry.add(ruy).mul(vs).add(vy).intoArray(y1, i);
            ruy.sub(rry).mul(vs).add(vy).intoArray(y2, i);
            rry.neg().sub(ruy).mul(vs).add(vy).intoArray(y3, i);

            FloatVector vz = FloatVector.fromArray(SPECIES, pz, i);
            FloatVector rrz = vc.mul(rz).add(vsn.mul(uz));
            FloatVector ruz = vc.mul(uz).sub(vsn.mul(rz));
            rrz.sub(ruz).mul(vs).add(vz).intoArray(z0, i);
            rrz.add(ruz).mul(vs).add(vz).intoArray(z1, i);
            ruz.sub(rrz).mul(vs).add(vz).intoArray(z2, i);
            rrz.neg().sub(ruz).mul(vs).add(vz).intoArray(z3, i);
        }
    }
}
