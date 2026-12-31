package dev.isomorph.core.l5;

import java.nio.ByteBuffer;

public final class BoxAffineCompiler {
    public static final int ENTITY_VERTEX_BYTES = 36;
    public static final int ENTITY_QUAD_BYTES = ENTITY_VERTEX_BYTES * 4;

    public static final int FACE_NEG_X = 1 << 0;
    public static final int FACE_POS_X = 1 << 1;
    public static final int FACE_NEG_Y = 1 << 2;
    public static final int FACE_POS_Y = 1 << 3;
    public static final int FACE_NEG_Z = 1 << 4;
    public static final int FACE_POS_Z = 1 << 5;
    public static final int ALL_FACES  = 0x3F;

    private BoxAffineCompiler() {}

    public static int packNormal(float nx, float ny, float nz) {
        int bx = ((int) (Math.clamp(nx, -1f, 1f) * 127f)) & 0xFF;
        int by = ((int) (Math.clamp(ny, -1f, 1f) * 127f)) & 0xFF;
        int bz = ((int) (Math.clamp(nz, -1f, 1f) * 127f)) & 0xFF;
        return bx | (by << 8) | (bz << 16);
    }

    public static int emitBox(
            float minX, float minY, float minZ,
            float maxX, float maxY, float maxZ,
            int faceMask, float[] faceUvs,
            float m00, float m01, float m02,
            float m10, float m11, float m12,
            float m20, float m21, float m22,
            float m30, float m31, float m32,
            float n00, float n01, float n02,
            float n10, float n11, float n12,
            float n20, float n21, float n22,
            int abgr, int overlay, int light,
            ByteBuffer dst, int dstOffset) {
        float dx = maxX - minX;
        float dy = maxY - minY;
        float dz = maxZ - minZ;

        float p0x = (m00 * minX) + ((m10 * minY) + ((m20 * minZ) + m30));
        float p0y = (m01 * minX) + ((m11 * minY) + ((m21 * minZ) + m31));
        float p0z = (m02 * minX) + ((m12 * minY) + ((m22 * minZ) + m32));

        float exx = m00 * dx, exy = m01 * dx, exz = m02 * dx;
        float eyx = m10 * dy, eyy = m11 * dy, eyz = m12 * dy;
        float ezx = m20 * dz, ezy = m21 * dz, ezz = m22 * dz;

        float p1x = p0x + exx, p1y = p0y + exy, p1z = p0z + exz;
        float p2x = p0x + eyx, p2y = p0y + eyy, p2z = p0z + eyz;
        float p3x = p1x + eyx, p3y = p1y + eyy, p3z = p1z + eyz;
        float p4x = p0x + ezx, p4y = p0y + ezy, p4z = p0z + ezz;
        float p5x = p1x + ezx, p5y = p1y + ezy, p5z = p1z + ezz;
        float p6x = p2x + ezx, p6y = p2y + ezy, p6z = p2z + ezz;
        float p7x = p3x + ezx, p7y = p3y + ezy, p7z = p3z + ezz;

        int out = dstOffset;
        if ((faceMask & FACE_NEG_X) != 0) {
            int n = packNormal(-n00, -n01, -n02);
            out = writeFace(dst, out, p0x, p0y, p0z, p4x, p4y, p4z, p6x, p6y, p6z, p2x, p2y, p2z,
                    faceUvs[0], faceUvs[1], faceUvs[2], faceUvs[3], abgr, overlay, light, n);
        }
        if ((faceMask & FACE_POS_X) != 0) {
            int n = packNormal(n00, n01, n02);
            out = writeFace(dst, out, p5x, p5y, p5z, p1x, p1y, p1z, p3x, p3y, p3z, p7x, p7y, p7z,
                    faceUvs[4], faceUvs[5], faceUvs[6], faceUvs[7], abgr, overlay, light, n);
        }
        if ((faceMask & FACE_NEG_Y) != 0) {
            int n = packNormal(-n10, -n11, -n12);
            out = writeFace(dst, out, p5x, p5y, p5z, p4x, p4y, p4z, p0x, p0y, p0z, p1x, p1y, p1z,
                    faceUvs[8], faceUvs[9], faceUvs[10], faceUvs[11], abgr, overlay, light, n);
        }
        if ((faceMask & FACE_POS_Y) != 0) {
            int n = packNormal(n10, n11, n12);
            out = writeFace(dst, out, p3x, p3y, p3z, p2x, p2y, p2z, p6x, p6y, p6z, p7x, p7y, p7z,
                    faceUvs[12], faceUvs[13], faceUvs[14], faceUvs[15], abgr, overlay, light, n);
        }
        if ((faceMask & FACE_NEG_Z) != 0) {
            int n = packNormal(-n20, -n21, -n22);
            out = writeFace(dst, out, p1x, p1y, p1z, p0x, p0y, p0z, p2x, p2y, p2z, p3x, p3y, p3z,
                    faceUvs[16], faceUvs[17], faceUvs[18], faceUvs[19], abgr, overlay, light, n);
        }
        if ((faceMask & FACE_POS_Z) != 0) {
            int n = packNormal(n20, n21, n22);
            out = writeFace(dst, out, p4x, p4y, p4z, p5x, p5y, p5z, p7x, p7y, p7z, p6x, p6y, p6z,
                    faceUvs[20], faceUvs[21], faceUvs[22], faceUvs[23], abgr, overlay, light, n);
        }
        return out - dstOffset;
    }

    public static void computeAffineCornersAndNormals(
            float minX, float minY, float minZ,
            float maxX, float maxY, float maxZ,
            float m00, float m01, float m02,
            float m10, float m11, float m12,
            float m20, float m21, float m22,
            float m30, float m31, float m32,
            float n00, float n01, float n02,
            float n10, float n11, float n12,
            float n20, float n21, float n22,
            boolean trustedNormals, boolean rightAssocOrigin,
            float[] outX, float[] outY, float[] outZ, int[] outNormals) {
        float dx = maxX - minX, dy = maxY - minY, dz = maxZ - minZ;

        float p0x, p0y, p0z;
        if (rightAssocOrigin) {
            p0x = (m00 * minX) + ((m10 * minY) + ((m20 * minZ) + m30));
            p0y = (m01 * minX) + ((m11 * minY) + ((m21 * minZ) + m31));
            p0z = (m02 * minX) + ((m12 * minY) + ((m22 * minZ) + m32));
        } else {
            p0x = Math.fma(m00, minX, Math.fma(m10, minY, Math.fma(m20, minZ, m30)));
            p0y = Math.fma(m01, minX, Math.fma(m11, minY, Math.fma(m21, minZ, m31)));
            p0z = Math.fma(m02, minX, Math.fma(m12, minY, Math.fma(m22, minZ, m32)));
        }

        float exx = m00 * dx, exy = m01 * dx, exz = m02 * dx;
        float eyx = m10 * dy, eyy = m11 * dy, eyz = m12 * dy;
        float ezx = m20 * dz, ezy = m21 * dz, ezz = m22 * dz;

        float p1x = p0x + exx, p1y = p0y + exy, p1z = p0z + exz;
        float p2x = p0x + eyx, p2y = p0y + eyy, p2z = p0z + eyz;
        float p3x = p1x + eyx, p3y = p1y + eyy, p3z = p1z + eyz;

        outX[0] = p0x;       outY[0] = p0y;       outZ[0] = p0z;
        outX[1] = p1x;       outY[1] = p1y;       outZ[1] = p1z;
        outX[2] = p2x;       outY[2] = p2y;       outZ[2] = p2z;
        outX[3] = p3x;       outY[3] = p3y;       outZ[3] = p3z;
        outX[4] = p0x + ezx; outY[4] = p0y + ezy; outZ[4] = p0z + ezz;
        outX[5] = p1x + ezx; outY[5] = p1y + ezy; outZ[5] = p1z + ezz;
        outX[6] = p2x + ezx; outY[6] = p2y + ezy; outZ[6] = p2z + ezz;
        outX[7] = p3x + ezx; outY[7] = p3y + ezy; outZ[7] = p3z + ezz;

        if (!trustedNormals) {
            float l0 = invLen(n00, n01, n02); n00 *= l0; n01 *= l0; n02 *= l0;
            float l1 = invLen(n10, n11, n12); n10 *= l1; n11 *= l1; n12 *= l1;
            float l2 = invLen(n20, n21, n22); n20 *= l2; n21 *= l2; n22 *= l2;
        }
        outNormals[0] = packNormal(-n00, -n01, -n02);
        outNormals[1] = packNormal( n00,  n01,  n02);
        outNormals[2] = packNormal(-n10, -n11, -n12);
        outNormals[3] = packNormal( n10,  n11,  n12);
        outNormals[4] = packNormal(-n20, -n21, -n22);
        outNormals[5] = packNormal( n20,  n21,  n22);
    }

    public static int emitIndexedCube(
            float minX, float minY, float minZ,
            float maxX, float maxY, float maxZ,
            int polyCount, byte[] cornerIdx, byte[] normalIdx, float[] uvs,
            float m00, float m01, float m02,
            float m10, float m11, float m12,
            float m20, float m21, float m22,
            float m30, float m31, float m32,
            float n00, float n01, float n02,
            float n10, float n11, float n12,
            float n20, float n21, float n22,
            boolean trustedNormals,
            int abgr, int overlay, int light,
            ByteBuffer dst, int dstOffset) {
        return emitIndexedCube(
                minX, minY, minZ, maxX, maxY, maxZ,
                polyCount, cornerIdx, normalIdx, uvs,
                m00, m01, m02, m10, m11, m12, m20, m21, m22, m30, m31, m32,
                n00, n01, n02, n10, n11, n12, n20, n21, n22,
                trustedNormals, false, abgr, overlay, light, dst, dstOffset);
    }

    public static int emitIndexedCube(
            float minX, float minY, float minZ,
            float maxX, float maxY, float maxZ,
            int polyCount, byte[] cornerIdx, byte[] normalIdx, float[] uvs,
            float m00, float m01, float m02,
            float m10, float m11, float m12,
            float m20, float m21, float m22,
            float m30, float m31, float m32,
            float n00, float n01, float n02,
            float n10, float n11, float n12,
            float n20, float n21, float n22,
            boolean trustedNormals, boolean rightAssocOrigin,
            int abgr, int overlay, int light,
            ByteBuffer dst, int dstOffset) {
        float dx = maxX - minX, dy = maxY - minY, dz = maxZ - minZ;

        float p0x, p0y, p0z;
        if (rightAssocOrigin) {
            p0x = (m00 * minX) + ((m10 * minY) + ((m20 * minZ) + m30));
            p0y = (m01 * minX) + ((m11 * minY) + ((m21 * minZ) + m31));
            p0z = (m02 * minX) + ((m12 * minY) + ((m22 * minZ) + m32));
        } else {
            p0x = Math.fma(m00, minX, Math.fma(m10, minY, Math.fma(m20, minZ, m30)));
            p0y = Math.fma(m01, minX, Math.fma(m11, minY, Math.fma(m21, minZ, m31)));
            p0z = Math.fma(m02, minX, Math.fma(m12, minY, Math.fma(m22, minZ, m32)));
        }

        float exx = m00 * dx, exy = m01 * dx, exz = m02 * dx;
        float eyx = m10 * dy, eyy = m11 * dy, eyz = m12 * dy;
        float ezx = m20 * dz, ezy = m21 * dz, ezz = m22 * dz;

        float p1x = p0x + exx, p1y = p0y + exy, p1z = p0z + exz;
        float p2x = p0x + eyx, p2y = p0y + eyy, p2z = p0z + eyz;
        float p3x = p1x + eyx, p3y = p1y + eyy, p3z = p1z + eyz;
        float p4x = p0x + ezx, p4y = p0y + ezy, p4z = p0z + ezz;
        float p5x = p1x + ezx, p5y = p1y + ezy, p5z = p1z + ezz;
        float p6x = p2x + ezx, p6y = p2y + ezy, p6z = p2z + ezz;
        float p7x = p3x + ezx, p7y = p3y + ezy, p7z = p3z + ezz;

        if (!trustedNormals) {
            float l0 = invLen(n00, n01, n02); n00 *= l0; n01 *= l0; n02 *= l0;
            float l1 = invLen(n10, n11, n12); n10 *= l1; n11 *= l1; n12 *= l1;
            float l2 = invLen(n20, n21, n22); n20 *= l2; n21 *= l2; n22 *= l2;
        }
        int pnNegX = packNormal(-n00, -n01, -n02), pnPosX = packNormal(n00, n01, n02);
        int pnNegY = packNormal(-n10, -n11, -n12), pnPosY = packNormal(n10, n11, n12);
        int pnNegZ = packNormal(-n20, -n21, -n22), pnPosZ = packNormal(n20, n21, n22);

        int out = dstOffset;
        int ci = 0;
        int ui = 0;
        for (int p = 0; p < polyCount; p++) {
            int packedNormal = switch (normalIdx[p]) {
                case 0 -> pnNegX;
                case 1 -> pnPosX;
                case 2 -> pnNegY;
                case 3 -> pnPosY;
                case 4 -> pnNegZ;
                default -> pnPosZ;
            };
            for (int v = 0; v < 4; v++) {
                float vx, vy, vz;
                switch (cornerIdx[ci++]) {
                    case 0 -> { vx = p0x; vy = p0y; vz = p0z; }
                    case 1 -> { vx = p1x; vy = p1y; vz = p1z; }
                    case 2 -> { vx = p2x; vy = p2y; vz = p2z; }
                    case 3 -> { vx = p3x; vy = p3y; vz = p3z; }
                    case 4 -> { vx = p4x; vy = p4y; vz = p4z; }
                    case 5 -> { vx = p5x; vy = p5y; vz = p5z; }
                    case 6 -> { vx = p6x; vy = p6y; vz = p6z; }
                    default -> { vx = p7x; vy = p7y; vz = p7z; }
                }
                writeVertex(dst, out, vx, vy, vz, abgr, uvs[ui], uvs[ui + 1], overlay, light, packedNormal);
                ui += 2;
                out += ENTITY_VERTEX_BYTES;
            }
        }
        return out - dstOffset;
    }

    private static float invLen(float x, float y, float z) {
        float lenSq = x * x + y * y + z * z;
        return lenSq > 1e-12f ? (float) (1.0 / Math.sqrt(lenSq)) : 1.0f;
    }

    private static int writeFace(
            ByteBuffer dst, int out,
            float x0, float y0, float z0,
            float x1, float y1, float z1,
            float x2, float y2, float z2,
            float x3, float y3, float z3,
            float u0, float v0, float u1, float v1,
            int abgr, int overlay, int light, int packedNormal) {
        writeVertex(dst, out,       x0, y0, z0, abgr, u1, v0, overlay, light, packedNormal);
        writeVertex(dst, out + 36,  x1, y1, z1, abgr, u0, v0, overlay, light, packedNormal);
        writeVertex(dst, out + 72,  x2, y2, z2, abgr, u0, v1, overlay, light, packedNormal);
        writeVertex(dst, out + 108, x3, y3, z3, abgr, u1, v1, overlay, light, packedNormal);
        return out + ENTITY_QUAD_BYTES;
    }

    private static void writeVertex(
            ByteBuffer dst, int off,
            float x, float y, float z, int abgr,
            float u, float v, int overlay, int light, int packedNormal) {
        dst.putFloat(off,      x);
        dst.putFloat(off + 4,  y);
        dst.putFloat(off + 8,  z);
        dst.putInt(off + 12,   abgr);
        dst.putFloat(off + 16, u);
        dst.putFloat(off + 20, v);
        dst.putInt(off + 24,   overlay);
        dst.putInt(off + 28,   light);
        dst.putInt(off + 32,   packedNormal);
    }
}
