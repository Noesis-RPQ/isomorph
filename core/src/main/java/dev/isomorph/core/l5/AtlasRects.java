package dev.isomorph.core.l5;

import java.nio.ByteBuffer;

public final class AtlasRects {
    private static final int MASK = QuadCodec16.MAX_SPRITES * 2 - 1;
    private static final int GRID = 128;
    private final int[] slots = new int[MASK + 1];
    private final float[] bounds = new float[QuadCodec16.MAX_SPRITES * 4];
    private final boolean[] opaque = new boolean[QuadCodec16.MAX_SPRITES];
    private final short[] cells = new short[GRID * GRID];
    private int count;

    public int size() { return count; }

    public static boolean opaqueRgba(ByteBuffer pixels) {
        if (!pixels.hasRemaining() || (pixels.remaining() & 3) != 0) return false;
        for (int p = pixels.position(); p < pixels.limit(); p += 4) {
            if (pixels.get(p + 3) != (byte) 255) return false;
        }
        return true;
    }

    public int add(float u0, float v0, float u1, float v1) {
        return add(u0, v0, u1, v1, false);
    }

    public int add(float u0, float v0, float u1, float v1, boolean fullyOpaque) {
        if (!(u0 >= 0 && v0 >= 0 && u1 > u0 && v1 > v0 && u1 <= 1 && v1 <= 1)
                || u0 + (u1 - u0) != u1 || v0 + (v1 - v0) != v1) return -1;
        int i = probe(u0, v0, u1, v1);
        if (slots[i] != 0) {
            int index = slots[i] - 1;
            opaque[index] &= fullyOpaque;
            return index;
        }
        if (count == QuadCodec16.MAX_SPRITES) return -1;
        int base = count * 4;
        bounds[base] = u0;
        bounds[base + 1] = v0;
        bounds[base + 2] = u1;
        bounds[base + 3] = v1;
        opaque[count] = fullyOpaque;
        index(u0, v0, u1, v1, count);
        slots[i] = ++count;
        return count - 1;
    }

    public int find(float u0, float v0, float u1, float v1) {
        return slots[probe(u0, v0, u1, v1)] - 1;
    }

    public boolean opaque(int id) {
        return id >= 0 && id < count && opaque[id];
    }

    public int covering(float u0, float v0, float u1, float v1) {
        if (!(u0 >= 0 && v0 >= 0 && u1 > u0 && v1 > v0 && u1 <= 1 && v1 <= 1)) return -1;
        int candidate = cells[(int) (v0 * GRID) * GRID + (int) (u0 * GRID)];
        if (candidate == 0) return -1;
        if (candidate > 0) return contains(candidate - 1, u0, v0, u1, v1) ? candidate - 1 : -1;
        int found = -1;
        for (int i = 0; i < count; i++) {
            if (!contains(i, u0, v0, u1, v1)) continue;
            if (found >= 0) return -1;
            found = i;
        }
        return found;
    }

    private boolean contains(int id, float u0, float v0, float u1, float v1) {
        int b = id * 4;
        return u0 >= bounds[b] && v0 >= bounds[b + 1] && u1 <= bounds[b + 2] && v1 <= bounds[b + 3];
    }

    private void index(float u0, float v0, float u1, float v1, int id) {
        int xEnd = (int) Math.ceil(u1 * GRID);
        int yEnd = (int) Math.ceil(v1 * GRID);
        for (int y = (int) (v0 * GRID); y < yEnd; y++) {
            for (int x = (int) (u0 * GRID); x < xEnd; x++) {
                int cell = y * GRID + x;
                cells[cell] = cells[cell] == 0 ? (short) (id + 1) : (short) -1;
            }
        }
    }

    private int probe(float u0, float v0, float u1, float v1) {
        int hash = Float.floatToRawIntBits(u0) * 31 + Float.floatToRawIntBits(v0);
        int i = ((hash ^ (hash >>> 16)) * 0x9E3779B9) >>> 19;
        while (slots[i] != 0) {
            int b = (slots[i] - 1) * 4;
            if (bounds[b] == u0 && bounds[b + 1] == v0 && bounds[b + 2] == u1 && bounds[b + 3] == v1) break;
            i = (i + 1) & MASK;
        }
        return i;
    }

    public int write(ByteBuffer dst) {
        for (int i = 0; i < count * 4; i += 4) {
            dst.putFloat(i * 4, bounds[i]);
            dst.putFloat(i * 4 + 4, bounds[i + 1]);
            dst.putFloat(i * 4 + 8, bounds[i + 2] - bounds[i]);
            dst.putFloat(i * 4 + 12, bounds[i + 3] - bounds[i + 1]);
        }
        return count * 16;
    }
}
