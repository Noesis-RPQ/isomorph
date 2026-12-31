package dev.isomorph.core.l5;

final class TintResolver {
    private static final int[] RANGES = new int[32 * 256];
    private static final int[] MASKS = new int[256 * 256];
    private static final int SIZE = 4096;
    private final int[] keys = new int[SIZE * 4];
    private final long[] results = new long[SIZE];

    static {
        for (int code = 0; code < 32; code++) {
            int ao = QuadCodec16.AO_LUT[code];
            for (int tint = 0; tint < 256; tint++) {
                int value = QuadCodec16.shadeAbgr(tint, ao) & 255;
                int index = (code << 8) | value;
                int first = RANGES[index] == 0 ? tint : RANGES[index] & 255;
                RANGES[index] = first | ((tint + 1) << 8);
                MASKS[(tint << 8) | value] |= 1 << code;
            }
        }
    }

    boolean resolve(int[] colors, int[] out, int base) {
        int a = colors[0], b = colors[1], c = colors[2], d = colors[3];
        int hash = ((a * 31 + b) * 31 + c) * 31 + d;
        int slot = ((hash ^ (hash >>> 16)) * 0x9E3779B9) >>> 20;
        int p = slot << 2;
        if (keys[p] != a || keys[p + 1] != b || keys[p + 2] != c || keys[p + 3] != d) {
            keys[p] = a;
            keys[p + 1] = b;
            keys[p + 2] = c;
            keys[p + 3] = d;
            results[slot] = find(colors, Math.max(Math.max(a, b), Math.max(c, d)));
        }
        long packed = results[slot];
        if (packed < 0) return false;
        out[base + 6] = (int) packed & 0xFFFFFF;
        for (int i = 0; i < 4; i++) out[base + 7 + i] = (int) (packed >>> (24 + 8 * i)) & 255;
        return true;
    }

    private static long find(int[] colors, int brightest) {

        for (int code = 31; code >= 0; code--) {
            int offset = code << 8;
            int red = RANGES[offset | (brightest & 255)];
            int green = RANGES[offset | ((brightest >>> 8) & 255)];
            int blue = RANGES[offset | ((brightest >>> 16) & 255)];
            if (red == 0 || green == 0 || blue == 0) continue;
            for (int r = red & 255; r < red >>> 8; r++) {
                for (int g = green & 255; g < green >>> 8; g++) {
                    for (int b = blue & 255; b < blue >>> 8; b++) {
                        long result = match(colors, r, g, b);
                        if (result >= 0) return result;
                    }
                }
            }
        }
        return -1;
    }

    private static long match(int[] colors, int r, int g, int b) {
        long packed = r | (g << 8) | (b << 16);
        for (int i = 0; i < 4; i++) {
            int rgb = colors[i];
            int mask = MASKS[(r << 8) | (rgb & 255)]
                    & MASKS[(g << 8) | ((rgb >>> 8) & 255)]
                    & MASKS[(b << 8) | ((rgb >>> 16) & 255)];
            if (mask == 0) return -1;
            packed |= (long) QuadCodec16.AO_LUT[Integer.numberOfTrailingZeros(mask)] << (24 + 8 * i);
        }
        return packed;
    }
}
