package dev.isomorph.core.l6;

import java.nio.ByteBuffer;

final class TerrainBounds {
    static final long UNBOUNDED = -1L;

    private TerrainBounds() {}

    static long measure(ByteBuffer raw, int start, int quads) {
        if (quads == 0) return 0x00404040_00404040L;
        float minX = Float.POSITIVE_INFINITY, minY = minX, minZ = minX;
        float maxX = Float.NEGATIVE_INFINITY, maxY = maxX, maxZ = maxX;
        int end = start + quads * 128;
        for (int p = start; p < end; p += 32) {
            float x = raw.getFloat(p), y = raw.getFloat(p + 4), z = raw.getFloat(p + 8);
            minX = Math.min(minX, x);
            minY = Math.min(minY, y);
            minZ = Math.min(minZ, z);
            maxX = Math.max(maxX, x);
            maxY = Math.max(maxY, y);
            maxZ = Math.max(maxZ, z);
        }
        if (!(minX >= -8 && minY >= -8 && minZ >= -8 && maxX <= 23.875f && maxY <= 23.875f
                && maxZ <= 23.875f)) return UNBOUNDED;
        int lo = floor(minX) | (floor(minY) << 8) | (floor(minZ) << 16);
        int hi = ceil(maxX) | (ceil(maxY) << 8) | (ceil(maxZ) << 16);
        return lo | ((long) hi << 32);
    }

    private static int floor(float p) { return 64 + (int) Math.floor(p * 8.0); }
    private static int ceil(float p) { return 64 + (int) Math.ceil(p * 8.0); }
}
