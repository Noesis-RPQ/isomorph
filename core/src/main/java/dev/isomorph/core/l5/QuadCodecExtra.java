package dev.isomorph.core.l5;

import java.nio.ByteBuffer;

public final class QuadCodecExtra {
    private QuadCodecExtra() {}

    public static void gradient(ByteBuffer raw, int p, int payload, int[] attributes) {
        attributes[6] = payload >>> 4;
        for (int i = 0; i < 4; i++) {
            attributes[7 + i] = 255;
            raw.putInt(payload + i * 4, raw.getInt(p + i * 32 + 12));
        }
        attributes[11] |= 8;
    }

    public static int model(ByteBuffer raw, int p, int payload, ByteBuffer dst, int header, int[] attributes) {
        if ((payload >>> 4) >= 1 << 20) return 0;
        int color = raw.getInt(p + 12), light = raw.getInt(p + 24);
        float x0 = raw.getFloat(p), y0 = raw.getFloat(p + 4), z0 = raw.getFloat(p + 8);
        float x1 = x0, y1 = y0, z1 = z0;
        for (int i = 1; i < 4; i++) {
            int q = p + i * 32;
            if (raw.getInt(q + 12) != color || raw.getInt(q + 24) != light) return 0;
            float x = raw.getFloat(q), y = raw.getFloat(q + 4), z = raw.getFloat(q + 8);
            x0 = Math.min(x0, x);
            y0 = Math.min(y0, y);
            z0 = Math.min(z0, z);
            x1 = Math.max(x1, x);
            y1 = Math.max(y1, y);
            z1 = Math.max(z1, z);
        }
        int corners = 0;
        for (int i = 0; i < 4; i++) {
            int q = p + i * 32;
            int x = select(raw.getInt(q), x0, x1);
            int y = select(raw.getInt(q + 4), y0, y1);
            int z = select(raw.getInt(q + 8), z0, z1);
            if ((x | y | z) < 0) return 0;
            corners |= (x | (y << 1) | (z << 2)) << (3 * i);
        }
        boolean shortForm = select(Float.floatToRawIntBits(y1), y0, y0 + 1.0f) >= 0;
        int meta = corners | (6 << 13) | (attributes[0] << 16) | (attributes[1] << 28);
        dst.putInt(header, shortForm ? meta : meta | Integer.MIN_VALUE);
        dst.putInt(header + 4, (payload >>> 4) | (QuadCodec16.encodeLight12(light) << 20));
        dst.putInt(header + 8, color);
        dst.putFloat(header + 12, y0);
        return positions(raw, payload, shortForm, x0, y0, z0, x1, y1, z1);
    }

    private static int select(int bits, float lo, float hi) {
        if (!Float.isFinite(lo) || !Float.isFinite(hi)) return -1;
        if (bits == Float.floatToRawIntBits(lo)) return 0;
        return bits == Float.floatToRawIntBits(hi) ? 1 : -1;
    }

    private static int positions(ByteBuffer raw, int p, boolean shortForm,
            float x0, float y0, float z0, float x1, float y1, float z1) {
        if (shortForm) {
            raw.putFloat(p, x0).putFloat(p + 4, z0).putFloat(p + 8, x1).putFloat(p + 12, z1);
            return 16;
        }
        raw.putFloat(p, x0).putFloat(p + 4, y0).putFloat(p + 8, z0).putInt(p + 12, 0);
        raw.putFloat(p + 16, x1).putFloat(p + 20, y1).putFloat(p + 24, z1).putInt(p + 28, 0);
        return 32;
    }
}
