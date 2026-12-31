package dev.isomorph.core.l6;

import dev.isomorph.core.l5.AtlasRects;
import dev.isomorph.core.l5.QuadCodec16;
import java.nio.ByteBuffer;

public final class TerrainClusters {
    public static final int BYTES = 16;
    public static final int ALWAYS = 1 << 6;
    public static final int OPAQUE = 1 << 7;
    private int opaqueQuads, eligibleQuads, unknownSprites;
    private int opaqueClusters, narrowClusters, alwaysClusters;
    private int mask;

    public static int count(int quads, int size) {
        if (size < 0 || size > 65_536 || quads < 0 || quads > 65_536) throw new IllegalArgumentException("Span");
        return size == 0 ? 0 : (quads + size - 1) / size;
    }

    static long bounds(ByteBuffer raw, int start, int quads, ByteBuffer out, int offset, int size) {
        if (size == 0 || quads == 0) return TerrainBounds.measure(raw, start, quads);
        long layer = 0;
        for (int first = 0; first < quads; first += size) {
            int length = Math.min(size, quads - first);
            long box = TerrainBounds.measure(raw, start + first * 128, length);
            layer = first == 0 ? box : union(layer, box);
            out.putInt(offset, first).putInt(offset + 4, length);
            out.putInt(offset + 8, (int) box & 0xffffff);
            out.putInt(offset + 12, box == TerrainBounds.UNBOUNDED ? 1 << 24 : (int) (box >>> 32));
            offset += BYTES;
        }
        return layer;
    }

    private static long union(long left, long right) {
        if (left == TerrainBounds.UNBOUNDED || right == TerrainBounds.UNBOUNDED) return TerrainBounds.UNBOUNDED;
        long result = 0;
        for (int axis = 0; axis < 24; axis += 8) {
            result |= Math.min((left >>> axis) & 255, (right >>> axis) & 255) << axis;
            int high = 32 + axis;
            result |= Math.max((left >>> high) & 255, (right >>> high) & 255) << high;
        }
        return result;
    }

    void reset() {
        opaqueQuads = eligibleQuads = unknownSprites = mask = 0;
        opaqueClusters = narrowClusters = alwaysClusters = 0;
    }

    void scan(AtlasRects atlas, ByteBuffer raw, int quads, ByteBuffer headers, int start,
            ByteBuffer out, int offset, int size) {
        reset();
        int span = size == 0 ? 65_536 : size;
        for (int first = 0; first < quads; first += span) {
            int end = Math.min(quads, first + span);
            int opaqueBefore = eligibleQuads;
            int directions = 0;
            for (int i = first; i < end; i++) {
                int p = start + i * QuadCodec16.QUAD_BYTES;
                int header = headers.getInt(p);
                int dir = QuadCodec16.direction(header);

                if (dir == 7) rawSprite(atlas, raw, headers.getInt(p + 4) * 16);
                else if (atlas.opaque(QuadCodec16.spriteId(header))) {
                    opaqueQuads++;
                    eligibleQuads++;
                }
                directions |= 1 << Math.min(dir, 6);
            }
            mask |= directions;
            if (size == 0) break;
            if ((directions & ALWAYS) != 0) alwaysClusters++;
            else if (Integer.bitCount(directions) <= 3) narrowClusters++;
            if (eligibleQuads - opaqueBefore == end - first) {
                directions |= OPAQUE;
                opaqueClusters++;
            }
            out.putInt(offset + 8, out.getInt(offset + 8) | directions << 24);
            offset += BYTES;
        }
    }

    private void rawSprite(AtlasRects atlas, ByteBuffer raw, int p) {
        float loU = Float.POSITIVE_INFINITY, loV = loU;
        float hiU = Float.NEGATIVE_INFINITY, hiV = hiU;
        int color = -1;
        for (int i = p; i < p + 128; i += 32) {
            float u = raw.getFloat(i + 16), v = raw.getFloat(i + 20);
            loU = Math.min(loU, u);
            loV = Math.min(loV, v);
            hiU = Math.max(hiU, u);
            hiV = Math.max(hiV, v);
            color &= raw.getInt(i + 12);
        }
        int id = atlas.covering(loU, loV, hiU, hiV);
        if (id < 0) unknownSprites++;
        if (!atlas.opaque(id)) return;
        opaqueQuads++;
        if ((color >>> 24) == 255) eligibleQuads++;
    }

    public int mask() { return mask; }
    public int opaqueQuads() { return opaqueQuads; }
    public int eligibleQuads() { return eligibleQuads; }
    public int unknownSprites() { return unknownSprites; }
    public int opaqueClusters() { return opaqueClusters; }
    public int narrowClusters() { return narrowClusters; }
    public int alwaysClusters() { return alwaysClusters; }
}
