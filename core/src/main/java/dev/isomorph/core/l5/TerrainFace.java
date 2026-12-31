package dev.isomorph.core.l5;

import java.nio.ByteBuffer;

public final class TerrainFace {
    public static final int ATLAS = 2;
    public static final int TINT = 3;
    public static final int LIGHT = 4;
    public static final int UV = 5;
    public static final int ALPHA = 6;
    private final int[] x = new int[4];
    private final int[] y = new int[4];
    private final int[] z = new int[4];
    private final float[] u = new float[4];
    private final float[] v = new float[4];
    private final int[] colors = new int[4];
    private final TintResolver tints = new TintResolver();
    private int orientation;

    public int geometry(ByteBuffer data, int offset) {
        for (int i = 0; i < 4; i++) {
            float px = QuadCodecFallback.vertexX(data, offset, i);
            float py = QuadCodecFallback.vertexY(data, offset, i);
            float pz = QuadCodecFallback.vertexZ(data, offset, i);
            if (px != (int) px || py != (int) py || pz != (int) pz
                    || px < 0 || px > 16 || py < 0 || py > 16 || pz < 0 || pz > 16) return -1;
            x[i] = (int) px;
            y[i] = (int) py;
            z[i] = (int) pz;
        }
        int ax = x[1] - x[0], ay = y[1] - y[0], az = z[1] - z[0];
        int bx = x[3] - x[0], by = y[3] - y[0], bz = z[3] - z[0];
        if (ax * ax + ay * ay + az * az != 1 || bx * bx + by * by + bz * bz != 1
                || ax * bx + ay * by + az * bz != 0
                || x[0] + ax + bx != x[2] || y[0] + ay + by != y[2] || z[0] + az + bz != z[2]) return -1;
        int nx = ay * bz - az * by, ny = az * bx - ax * bz, nz = ax * by - ay * bx;
        int dir = nx != 0 ? (nx + 1) / 2 : ny != 0 ? 2 + (ny + 1) / 2 : 4 + (nz + 1) / 2;
        int vx = Math.min(x[0], x[2]) - Math.max(0, nx);
        int vy = Math.min(y[0], y[2]) - Math.max(0, ny);
        int vz = Math.min(z[0], z[2]) - Math.max(0, nz);
        if (((vx | vy | vz) & ~15) != 0) return -1;
        int firstU = nx != 0 ? z[0] - vz : x[0] - vx;
        int firstV = ny != 0 ? z[0] - vz : y[0] - vy;
        boolean swap = (nx != 0 ? az : ax) == 0;
        orientation = firstU | (firstV << 1) | (swap ? 4 : 0);
        return (dir << 12) | (vy << 8) | (vz << 4) | vx;
    }

    public boolean appearance(ByteBuffer data, int offset, AtlasRects atlas, int[] out, int base) {
        return appearanceFailure(data, offset, atlas, out, base) < 0;
    }

    public int appearanceFailure(ByteBuffer data, int offset, AtlasRects atlas, int[] out, int base) {
        for (int i = 0; i < 4; i++) {
            u[i] = QuadCodecFallback.vertexU(data, offset, i);
            v[i] = QuadCodecFallback.vertexV(data, offset, i);
            colors[i] = QuadCodecFallback.vertexAbgr(data, offset, i);
            int light = QuadCodecFallback.vertexLight(data, offset, i);
            if (colors[i] >>> 24 != 255) return ALPHA;
            if (QuadCodec16.encodeLight12(light) < 0) return LIGHT;
            out[base + 2 + i] = light;
        }
        boolean swap = u[0] == u[1];
        if (u[0] == u[2] || v[0] == v[2] || !isRectangle(u, swap) || !isRectangle(v, !swap)) return UV;
        int id = atlas.find(Math.min(u[0], u[2]), Math.min(v[0], v[2]),
                Math.max(u[0], u[2]), Math.max(v[0], v[2]));
        if (id < 0) return ATLAS;
        out[base] = id;
        out[base + 1] = (u[0] > u[2] ? 1 : 0) | (v[0] > v[2] ? 2 : 0) | (swap ? 4 : 0);
        out[base + 11] = orientation;
        return tintAndShade(out, base) ? -1 : TINT;
    }

    private static boolean isRectangle(float[] a, boolean firstEdgeConstant) {
        return firstEdgeConstant ? a[0] == a[1] && a[2] == a[3] : a[0] == a[3] && a[1] == a[2];
    }

    private boolean tintAndShade(int[] out, int base) {
        int first = colors[0];
        if (first == colors[1] && first == colors[2] && first == colors[3]) {
            out[base + 6] = first & 0xFFFFFF;
            for (int i = 0; i < 4; i++) out[base + 7 + i] = 255;
            return true;
        }
        return tints.resolve(colors, out, base);
    }
}
