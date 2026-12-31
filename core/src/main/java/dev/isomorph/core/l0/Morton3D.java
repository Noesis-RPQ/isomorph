package dev.isomorph.core.l0;

public final class Morton3D {
    private static final int MASK_10 = 0x3FF;

    private Morton3D() {}

    public static int part1By2(int v) {
        int x = v & MASK_10;
        x = (x | (x << 16)) & 0x030000FF;
        x = (x | (x << 8))  & 0x0300F00F;
        x = (x | (x << 4))  & 0x030C30C3;
        x = (x | (x << 2))  & 0x09249249;
        return x;
    }

    public static int compact1By2(int code) {
        int x = code & 0x09249249;
        x = (x | (x >>> 2))  & 0x030C30C3;
        x = (x | (x >>> 4))  & 0x0300F00F;
        x = (x | (x >>> 8))  & 0x030000FF;
        x = (x | (x >>> 16)) & MASK_10;
        return x;
    }

    public static int encode(int x, int y, int z) {
        return part1By2(x) | (part1By2(y) << 1) | (part1By2(z) << 2);
    }

    public static int decodeX(int code) { return compact1By2(code); }
    public static int decodeY(int code) { return compact1By2(code >>> 1); }
    public static int decodeZ(int code) { return compact1By2(code >>> 2); }
}
