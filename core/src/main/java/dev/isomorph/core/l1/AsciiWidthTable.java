package dev.isomorph.core.l1;

import java.util.Arrays;

public final class AsciiWidthTable {
    private static final int ASCII_COUNT = 128;

    private final float[] normal = new float[ASCII_COUNT];
    private final float[] bold = new float[ASCII_COUNT];

    public AsciiWidthTable() {
        clear();
    }

    public void clear() {
        Arrays.fill(normal, Float.NaN);
        Arrays.fill(bold, Float.NaN);
    }

    public float get(int codePoint, boolean isBold) {
        if ((codePoint & ~127) != 0) {
            return Float.NaN;
        }
        return isBold ? bold[codePoint] : normal[codePoint];
    }

    public void put(int codePoint, boolean isBold, float advance) {
        if ((codePoint & ~127) == 0 && !Float.isNaN(advance)) {
            (isBold ? bold : normal)[codePoint] = advance;
        }
    }

    public float sumAsciiWidth(String s) {
        return sumWithTable(s, this.normal);
    }

    public float sumAsciiWidth(String s, boolean isBold) {
        return sumWithTable(s, isBold ? this.bold : this.normal);
    }

    private static float sumWithTable(String s, float[] tbl) {
        if (s == null) {
            return 0.0f;
        }
        int len = s.length();
        if (len == 0) {
            return 0.0f;
        }
        float sum = 0.0f;
        for (int i = 0; i < len; i++) {
            char c = s.charAt(i);
            if (c >= ASCII_COUNT) {
                return Float.NaN;
            }
            float w = tbl[c];
            if (Float.isNaN(w)) {
                return Float.NaN;
            }
            sum += w;
        }
        return sum;
    }
}
