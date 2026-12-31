package dev.isomorph.core.l5;

import java.nio.ByteBuffer;

public final class QuadCodec16 {
    public static final int QUAD_BYTES = 16;
    public static final int MAX_SPRITES = 4096;

    public static final int[] AO_LUT = {
        62, 63, 64, 84, 85, 101, 102, 125,
        126, 127, 128, 152, 153, 169, 170, 171,
        190, 191, 203, 204, 205, 255, 0, 51,
        76, 114, 140, 165, 178, 216, 229, 242
    };

    private static final byte[] AO_REVERSE = new byte[256];

    static {
        for (int i = 0; i < 256; i++) {
            AO_REVERSE[i] = -1;
        }
        for (int i = 0; i < AO_LUT.length; i++) {
            AO_REVERSE[AO_LUT[i]] = (byte) i;
        }
    }

    private QuadCodec16() {}

    public static int encodeAo(int aoByte) {
        return (aoByte & ~0xFF) == 0 ? AO_REVERSE[aoByte] : -1;
    }

    public static int encodeLight12(int packedLight) {
        int lo = packedLight & 0xFFFF;
        int hi = (packedLight >>> 16) & 0xFFFF;
        if ((lo & 3) != 0 || (hi & 3) != 0 || lo > 240 || hi > 240) {
            return -1;
        }
        return (lo >>> 2) | ((hi >>> 2) << 6);
    }

    public static int decodeLight12(int code12) {
        int lo = (code12 & 0x3F) << 2;
        int hi = ((code12 >>> 6) & 0x3F) << 2;
        return lo | (hi << 16);
    }

    public static boolean encode(
            int vx, int vy, int vz, int boundaryBit, int dir,
            int spriteId, int uvPerm,
            int light0, int light1, int light2, int light3,
            int baseRgb24,
            int ao0, int ao1, int ao2, int ao3,
            int flags4,
            ByteBuffer dst, int dstOffset) {
        if (((vx | vy | vz) & ~15) != 0 || (dir & ~7) != 0 || dir > 5 || (spriteId & ~0xFFF) != 0) {
            return false;
        }
        int l0 = encodeLight12(light0);
        int l1 = encodeLight12(light1);
        int l2 = encodeLight12(light2);
        int l3 = encodeLight12(light3);
        if ((l0 | l1 | l2 | l3) < 0) {
            return false;
        }
        int a0 = encodeAo(ao0);
        int a1 = encodeAo(ao1);
        int a2 = encodeAo(ao2);
        int a3 = encodeAo(ao3);
        if ((a0 | a1 | a2 | a3) < 0) {
            return false;
        }

        long voxel = (vx & 15L) | ((vz & 15L) << 4) | ((vy & 15L) << 8)
                | ((boundaryBit & 1L) << 12) | ((dir & 7L) << 13);
        long meta = ((spriteId & 0xFFFL) << 16) | ((uvPerm & 7L) << 28);
        long light48 = ((long) l0) | ((long) l1 << 12) | ((long) l2 << 24) | ((long) l3 << 36);

        long lo = voxel | meta | (light48 << 32);
        long hi = (light48 >>> 32)
                | ((baseRgb24 & 0xFFFFFFL) << 16)
                | ((long) a0 << 40) | ((long) a1 << 45) | ((long) a2 << 50) | ((long) a3 << 55)
                | ((flags4 & 0xFL) << 60);

        dst.putLong(dstOffset, lo);
        dst.putLong(dstOffset + 8, hi);
        return true;
    }

    public static boolean encodeMerged(
            int vx, int vy, int vz, int boundaryBit, int dir,
            int width, int height,
            int spriteId, int uvPerm,
            int uniformLight, int baseRgb24, int uniformAo,
            int flags4,
            ByteBuffer dst, int dstOffset) {
        if (((vx | vy | vz) & ~15) != 0 || (dir & ~7) != 0 || dir > 5 || (spriteId & ~0xFFF) != 0
                || width < 1 || width > 16 || height < 1 || height > 16) {
            return false;
        }
        int l0 = encodeLight12(uniformLight);
        int a0 = encodeAo(uniformAo);
        if ((l0 | a0) < 0) {
            return false;
        }
        long voxel = (vx & 15L) | ((vz & 15L) << 4) | ((vy & 15L) << 8)
                | ((boundaryBit & 1L) << 12) | ((dir & 7L) << 13);
        long meta = ((spriteId & 0xFFFL) << 16) | ((uvPerm & 7L) << 28) | (1L << 31);
        long lo = voxel | meta
                | ((long) l0 << 32)
                | ((long) (width - 1) << 44)
                | ((long) (height - 1) << 48);
        long hi = ((baseRgb24 & 0xFFFFFFL) << 16)
                | ((long) a0 << 40)
                | ((flags4 & 0xFL) << 60);
        dst.putLong(dstOffset, lo);
        dst.putLong(dstOffset + 8, hi);
        return true;
    }

    public static int voxelX(long lo) { return (int) (lo & 15L); }
    public static int voxelZ(long lo) { return (int) ((lo >>> 4) & 15L); }
    public static int voxelY(long lo) { return (int) ((lo >>> 8) & 15L); }
    public static int boundaryBit(long lo) { return (int) ((lo >>> 12) & 1L); }
    public static int direction(long lo) { return (int) ((lo >>> 13) & 7L); }
    public static int spriteId(long lo) { return (int) ((lo >>> 16) & 0xFFFL); }
    public static int uvPerm(long lo) { return (int) ((lo >>> 28) & 7L); }
    public static boolean isMerged(long lo) { return ((lo >>> 31) & 1L) != 0L; }
    public static int quadWidth(long lo) { return isMerged(lo) ? ((int) ((lo >>> 44) & 15L) + 1) : 1; }
    public static int quadHeight(long lo) { return isMerged(lo) ? ((int) ((lo >>> 48) & 15L) + 1) : 1; }
    public static int baseRgb24(long hi) { return (int) ((hi >>> 16) & 0xFFFFFFL); }
    public static int flags4(long hi) { return (int) ((hi >>> 60) & 0xFL); }

    public static int cornerLight(long lo, long hi, int corner) {
        if (isMerged(lo)) {
            return decodeLight12((int) ((lo >>> 32) & 0xFFFL));
        }
        long light48 = (lo >>> 32) | ((hi & 0xFFFFL) << 32);
        return decodeLight12((int) ((light48 >>> (corner * 12)) & 0xFFFL));
    }

    public static int cornerAo(long lo, long hi, int corner) {
        int c = isMerged(lo) ? 0 : corner;
        return AO_LUT[(int) ((hi >>> (40 + c * 5)) & 0x1FL)];
    }

    public static int cornerAo(long hi, int corner) {
        return AO_LUT[(int) ((hi >>> (40 + corner * 5)) & 0x1FL)];
    }

    public static int cornerAbgr(long lo, long hi, int corner) {
        return cornerAbgr(hi, isMerged(lo) ? 0 : corner);
    }

    public static int cornerAbgr(long hi, int corner) {
        return shadeAbgr(baseRgb24(hi), cornerAo(hi, corner));
    }

    public static int shadeAbgr(int rgb, int ao) {
        int r = (rgb & 0xFF) * ao;
        int g = ((rgb >>> 8) & 0xFF) * ao;
        int b = ((rgb >>> 16) & 0xFF) * ao;

        int ro = (r + 128 + ((r + 128) >>> 8)) >>> 8;
        int go = (g + 128 + ((g + 128) >>> 8)) >>> 8;
        int bo = (b + 128 + ((b + 128) >>> 8)) >>> 8;
        return 0xFF000000 | (bo << 16) | (go << 8) | ro;
    }
}
