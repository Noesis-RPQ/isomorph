package dev.isomorph.core.l5;

import dev.isomorph.core.l0.SimdCaps;
import java.nio.ByteBuffer;
import jdk.incubator.vector.FloatVector;
import jdk.incubator.vector.VectorSpecies;

public final class SimdParticles {
    public static final int VERTEX_BYTES = 28;
    public static final int QUAD_BYTES = VERTEX_BYTES * 4;
    public static final int FLOATS_PER_PARTICLE = 12;
    public static final int INTS_PER_PARTICLE = 2;

    private static final int LANES = SimdCaps.FLOAT_LANES;

    private SimdParticles() {}

    public static int argbToAbgr(int argb) {
        return Integer.reverseBytes(Integer.rotateLeft(argb, 8));
    }

    public static int emitFromInterleaved(
            float[] floatValues, int[] intValues, int count, ByteBuffer dst, int dstOffset) {
        int out = dstOffset;
        int fi = 0;
        int ii = 0;
        for (int i = 0; i < count; i++, fi += FLOATS_PER_PARTICLE, ii += INTS_PER_PARTICLE) {
            float px = floatValues[fi];
            float py = floatValues[fi + 1];
            float pz = floatValues[fi + 2];
            float qx = floatValues[fi + 3];
            float qy = floatValues[fi + 4];
            float qz = floatValues[fi + 5];
            float qw = floatValues[fi + 6];
            float s  = floatValues[fi + 7];
            float u0 = floatValues[fi + 8];
            float u1 = floatValues[fi + 9];
            float v0 = floatValues[fi + 10];
            float v1 = floatValues[fi + 11];

            int abgr  = argbToAbgr(intValues[ii]);
            int light = intValues[ii + 1];

            float xx = qx * qx, yy = qy * qy, zz = qz * qz, ww = qw * qw;
            float xy = qx * qy, xz = qx * qz, yz = qy * qz;
            float xw = qx * qw, yw = qy * qw, zw = qz * qw;

            float xy2 = xy + xy, xz2 = xz + xz, yz2 = yz + yz;
            float xw2 = xw + xw, yw2 = yw + yw, zw2 = zw + zw;
            float rx = (ww + xx - yy - zz) * s;
            float ry = (xy2 + zw2) * s;
            float rz = (xz2 - yw2) * s;

            float ux = (xy2 - zw2) * s;
            float uy = (ww - xx + yy - zz) * s;
            float uz = (yz2 + xw2) * s;

            out = writeQuad(dst, out, px, py, pz, rx, ry, rz, ux, uy, uz, u0, u1, v0, v1, abgr, light);
        }
        return out - dstOffset;
    }

    public static int emitFromSoA(
            float[] px, float[] py, float[] pz,
            float[] qx, float[] qy, float[] qz, float[] qw,
            float[] size,
            float[] u0, float[] u1, float[] v0, float[] v1,
            int[] argb, int[] light,
            int count,
            ByteBuffer dst, int dstOffset,
            float[] scratch) {
        int out = dstOffset;
        int i = 0;
        if (SimdCaps.HAS_SIMD) {
            int processed = VectorPath.emitSoAVector(
                    px, py, pz, qx, qy, qz, qw, size, u0, u1, v0, v1, argb, light, count, dst, out, scratch);
            out += processed * QUAD_BYTES;
            i = processed;
        }

        for (; i < count; i++) {
            float x = qx[i], y = qy[i], z = qz[i], w = qw[i], s = size[i];
            float xx = x * x, yy = y * y, zz = z * z, ww = w * w;
            float xy = x * y, xz = x * z, yz = y * z;
            float xw = x * w, yw = y * w, zw = z * w;

            float xy2 = xy + xy, xz2 = xz + xz, yz2 = yz + yz;
            float xw2 = xw + xw, yw2 = yw + yw, zw2 = zw + zw;

            out = writeQuad(
                    dst, out,
                    px[i], py[i], pz[i],
                    (ww + xx - yy - zz) * s, (xy2 + zw2) * s, (xz2 - yw2) * s,
                    (xy2 - zw2) * s, (ww - xx + yy - zz) * s, (yz2 + xw2) * s,
                    u0[i], u1[i], v0[i], v1[i],
                    argbToAbgr(argb[i]), light[i]);
        }
        return out - dstOffset;
    }

    public static int emitUniformQuatSoA(
            float[] px, float[] py, float[] pz,
            float qx, float qy, float qz, float qw,
            float[] size,
            float[] u0, float[] u1, float[] v0, float[] v1,
            int[] argb, int[] light,
            int count, ByteBuffer dst, int dstOffset, float[] scratch) {
        if (count <= 0) {
            return 0;
        }
        float xx = qx * qx, yy = qy * qy, zz = qz * qz, ww = qw * qw;
        float xy = qx * qy, xz = qx * qz, yz = qy * qz;
        float xw = qx * qw, yw = qy * qw, zw = qz * qw;
        float xy2 = xy + xy, xz2 = xz + xz, yz2 = yz + yz;
        float xw2 = xw + xw, yw2 = yw + yw, zw2 = zw + zw;

        float exX = ww + xx - yy - zz;
        float exY = xy2 + zw2;
        float exZ = xz2 - yw2;
        float eyX = xy2 - zw2;
        float eyY = ww - xx + yy - zz;
        float eyZ = yz2 + xw2;

        int out = dstOffset;
        int i = 0;
        if (SimdCaps.HAS_SIMD && count >= LANES && scratch != null && scratch.length >= LANES * 6) {
            int processed = VectorPath.emitUniformQuatVector(
                    px, py, pz, exX, exY, exZ, eyX, eyY, eyZ,
                    size, u0, u1, v0, v1, argb, light, count, dst, out, scratch);
            out += processed * QUAD_BYTES;
            i = processed;
        }
        for (; i < count; i++) {
            float s = size[i];
            out = writeQuad(
                    dst, out,
                    px[i], py[i], pz[i],
                    exX * s, exY * s, exZ * s,
                    eyX * s, eyY * s, eyZ * s,
                    u0[i], u1[i], v0[i], v1[i],
                    argbToAbgr(argb[i]), light[i]);
        }
        return out - dstOffset;
    }

    public static void computeUnitBasis(
            float qx, float qy, float qz, float qw, float[] outBasis6) {
        float xx = qx * qx, yy = qy * qy, zz = qz * qz, ww = qw * qw;
        float xy = qx * qy, xz = qx * qz, yz = qy * qz;
        float xw = qx * qw, yw = qy * qw, zw = qz * qw;
        float xy2 = xy + xy, xz2 = xz + xz, yz2 = yz + yz;
        float xw2 = xw + xw, yw2 = yw + yw, zw2 = zw + zw;
        outBasis6[0] = ww + xx - yy - zz;
        outBasis6[1] = xy2 + zw2;
        outBasis6[2] = xz2 - yw2;
        outBasis6[3] = xy2 - zw2;
        outBasis6[4] = ww - xx + yy - zz;
        outBasis6[5] = yz2 + xw2;
    }

    public static int computeSoABasisChunk(
            float[] qx, float[] qy, float[] qz, float[] qw, float[] size,
            int offset, int count, float[] scratch) {
        if (!SimdCaps.HAS_SIMD || offset + LANES > count) {
            return 0;
        }
        return VectorPath.computeBasisChunk(qx, qy, qz, qw, size, offset, scratch);
    }

    public static int scratchLength() {
        return LANES * 6;
    }

    public static int vectorLanes() {
        return LANES;
    }

    private static final class VectorPath {
        private static final VectorSpecies<Float> SPECIES = SimdCaps.floatSpecies();
        private static final int V_LANES = SPECIES.length();

        static int emitSoAVector(
                float[] px, float[] py, float[] pz,
                float[] qx, float[] qy, float[] qz, float[] qw,
                float[] size,
                float[] u0, float[] u1, float[] v0, float[] v1,
                int[] argb, int[] light,
                int count, ByteBuffer dst, int out, float[] scratch) {
            int upper = SPECIES.loopBound(count);
            int l1 = V_LANES, l2 = V_LANES * 2, l3 = V_LANES * 3, l4 = V_LANES * 4, l5 = V_LANES * 5;
            int i = 0;
            for (; i < upper; i += V_LANES) {
                FloatVector vqx = FloatVector.fromArray(SPECIES, qx, i);
                FloatVector vqy = FloatVector.fromArray(SPECIES, qy, i);
                FloatVector vqz = FloatVector.fromArray(SPECIES, qz, i);
                FloatVector vqw = FloatVector.fromArray(SPECIES, qw, i);
                FloatVector vs  = FloatVector.fromArray(SPECIES, size, i);

                FloatVector xx = vqx.mul(vqx);
                FloatVector yy = vqy.mul(vqy);
                FloatVector zz = vqz.mul(vqz);
                FloatVector ww = vqw.mul(vqw);

                FloatVector xy2 = vqx.mul(vqy); xy2 = xy2.add(xy2);
                FloatVector xz2 = vqx.mul(vqz); xz2 = xz2.add(xz2);
                FloatVector yz2 = vqy.mul(vqz); yz2 = yz2.add(yz2);
                FloatVector xw2 = vqx.mul(vqw); xw2 = xw2.add(xw2);
                FloatVector yw2 = vqy.mul(vqw); yw2 = yw2.add(yw2);
                FloatVector zw2 = vqz.mul(vqw); zw2 = zw2.add(zw2);

                ww.add(xx).sub(yy).sub(zz).mul(vs).intoArray(scratch, 0);
                xy2.add(zw2).mul(vs).intoArray(scratch, l1);
                xz2.sub(yw2).mul(vs).intoArray(scratch, l2);

                xy2.sub(zw2).mul(vs).intoArray(scratch, l3);
                ww.sub(xx).add(yy).sub(zz).mul(vs).intoArray(scratch, l4);
                yz2.add(xw2).mul(vs).intoArray(scratch, l5);

                for (int k = 0; k < V_LANES; k++) {
                    int idx = i + k;
                    out = writeQuad(
                            dst, out,
                            px[idx], py[idx], pz[idx],
                            scratch[k], scratch[l1 + k], scratch[l2 + k],
                            scratch[l3 + k], scratch[l4 + k], scratch[l5 + k],
                            u0[idx], u1[idx], v0[idx], v1[idx],
                            argbToAbgr(argb[idx]), light[idx]);
                }
            }
            return upper;
        }

        static int computeBasisChunk(
                float[] qx, float[] qy, float[] qz, float[] qw, float[] size,
                int i, float[] scratch) {
            int l1 = V_LANES, l2 = V_LANES * 2, l3 = V_LANES * 3, l4 = V_LANES * 4, l5 = V_LANES * 5;
            FloatVector vqx = FloatVector.fromArray(SPECIES, qx, i);
            FloatVector vqy = FloatVector.fromArray(SPECIES, qy, i);
            FloatVector vqz = FloatVector.fromArray(SPECIES, qz, i);
            FloatVector vqw = FloatVector.fromArray(SPECIES, qw, i);
            FloatVector vs  = FloatVector.fromArray(SPECIES, size, i);

            FloatVector xx = vqx.mul(vqx);
            FloatVector yy = vqy.mul(vqy);
            FloatVector zz = vqz.mul(vqz);
            FloatVector ww = vqw.mul(vqw);

            FloatVector xy2 = vqx.mul(vqy); xy2 = xy2.add(xy2);
            FloatVector xz2 = vqx.mul(vqz); xz2 = xz2.add(xz2);
            FloatVector yz2 = vqy.mul(vqz); yz2 = yz2.add(yz2);
            FloatVector xw2 = vqx.mul(vqw); xw2 = xw2.add(xw2);
            FloatVector yw2 = vqy.mul(vqw); yw2 = yw2.add(yw2);
            FloatVector zw2 = vqz.mul(vqw); zw2 = zw2.add(zw2);

            ww.add(xx).sub(yy).sub(zz).mul(vs).intoArray(scratch, 0);
            xy2.add(zw2).mul(vs).intoArray(scratch, l1);
            xz2.sub(yw2).mul(vs).intoArray(scratch, l2);
            xy2.sub(zw2).mul(vs).intoArray(scratch, l3);
            ww.sub(xx).add(yy).sub(zz).mul(vs).intoArray(scratch, l4);
            yz2.add(xw2).mul(vs).intoArray(scratch, l5);
            return V_LANES;
        }

        static int emitUniformQuatVector(
                float[] px, float[] py, float[] pz,
                float exX, float exY, float exZ,
                float eyX, float eyY, float eyZ,
                float[] size,
                float[] u0, float[] u1, float[] v0, float[] v1,
                int[] argb, int[] light,
                int count, ByteBuffer dst, int out, float[] scratch) {
            int upper = SPECIES.loopBound(count);
            int l1 = V_LANES, l2 = V_LANES * 2, l3 = V_LANES * 3, l4 = V_LANES * 4, l5 = V_LANES * 5;
            FloatVector vexX = FloatVector.broadcast(SPECIES, exX);
            FloatVector vexY = FloatVector.broadcast(SPECIES, exY);
            FloatVector vexZ = FloatVector.broadcast(SPECIES, exZ);
            FloatVector veyX = FloatVector.broadcast(SPECIES, eyX);
            FloatVector veyY = FloatVector.broadcast(SPECIES, eyY);
            FloatVector veyZ = FloatVector.broadcast(SPECIES, eyZ);
            int i = 0;
            for (; i < upper; i += V_LANES) {
                FloatVector vs = FloatVector.fromArray(SPECIES, size, i);
                vexX.mul(vs).intoArray(scratch, 0);
                vexY.mul(vs).intoArray(scratch, l1);
                vexZ.mul(vs).intoArray(scratch, l2);
                veyX.mul(vs).intoArray(scratch, l3);
                veyY.mul(vs).intoArray(scratch, l4);
                veyZ.mul(vs).intoArray(scratch, l5);

                for (int k = 0; k < V_LANES; k++) {
                    int idx = i + k;
                    out = writeQuad(
                            dst, out,
                            px[idx], py[idx], pz[idx],
                            scratch[k], scratch[l1 + k], scratch[l2 + k],
                            scratch[l3 + k], scratch[l4 + k], scratch[l5 + k],
                            u0[idx], u1[idx], v0[idx], v1[idx],
                            argbToAbgr(argb[idx]), light[idx]);
                }
            }
            return upper;
        }
    }

    private static int writeQuad(
            ByteBuffer dst, int out,
            float px, float py, float pz,
            float rx, float ry, float rz,
            float ux, float uy, float uz,
            float u0, float u1, float v0, float v1,
            int abgr, int light) {

        float pxp = px + rx, pxm = px - rx;
        float pyp = py + ry, pym = py - ry;
        float pzp = pz + rz, pzm = pz - rz;

        dst.putFloat(out,      pxp - ux);
        dst.putFloat(out + 4,  pyp - uy);
        dst.putFloat(out + 8,  pzp - uz);
        dst.putFloat(out + 12, u1);
        dst.putFloat(out + 16, v1);
        dst.putInt(out + 20,   abgr);
        dst.putInt(out + 24,   light);

        dst.putFloat(out + 28, pxp + ux);
        dst.putFloat(out + 32, pyp + uy);
        dst.putFloat(out + 36, pzp + uz);
        dst.putFloat(out + 40, u1);
        dst.putFloat(out + 44, v0);
        dst.putInt(out + 48,   abgr);
        dst.putInt(out + 52,   light);

        dst.putFloat(out + 56, pxm + ux);
        dst.putFloat(out + 60, pym + uy);
        dst.putFloat(out + 64, pzm + uz);
        dst.putFloat(out + 68, u0);
        dst.putFloat(out + 72, v0);
        dst.putInt(out + 76,   abgr);
        dst.putInt(out + 80,   light);

        dst.putFloat(out + 84,  pxm - ux);
        dst.putFloat(out + 88,  pym - uy);
        dst.putFloat(out + 92,  pzm - uz);
        dst.putFloat(out + 96,  u0);
        dst.putFloat(out + 100, v1);
        dst.putInt(out + 104,   abgr);
        dst.putInt(out + 108,   light);

        return out + QUAD_BYTES;
    }
}
