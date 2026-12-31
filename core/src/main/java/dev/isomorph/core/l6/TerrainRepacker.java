package dev.isomorph.core.l6;

import dev.isomorph.core.l5.AtlasRects;
import dev.isomorph.core.l5.QuadCodec16;
import dev.isomorph.core.l5.QuadCodecExtra;
import dev.isomorph.core.l5.QuadCodecFallback;
import dev.isomorph.core.l5.TerrainFace;
import java.nio.ByteBuffer;
import java.util.Arrays;

public final class TerrainRepacker implements BitmaskMesher.FaceEvaluator {
    public static final int GEOMETRY = 0;
    public static final int COLLISION = 1;
    public static final int ATLAS = TerrainFace.ATLAS;
    public static final int TINT = TerrainFace.TINT;
    public static final int LIGHT = TerrainFace.LIGHT;
    public static final int UV = TerrainFace.UV;
    public static final int ALPHA = TerrainFace.ALPHA;
    public static final int REASON_COUNT = 7;
    private static final boolean PROFILE = Boolean.getBoolean("isomorph.gpuProfile");
    private static final int FACES = 6 * 4096;
    private static final int WORDS = 12;
    private static final int STRIDE = QuadCodecFallback.QUAD_BYTES;
    private BitmaskMesher mesher;
    private final TerrainFace face = new TerrainFace();
    private final TerrainClusters clusters = new TerrainClusters();
    private int[] attributes;
    private int[] owners;
    private int[] keys;
    private final int[] unit = new int[WORDS];
    private final int[] failures = PROFILE ? new int[REASON_COUNT] : null;
    private int exactCount;
    private int exactBytes;
    private int quadB32;
    private int quadB48;
    private int compactCount;
    private long bounds;

    private void prepareSplit() {
        if (mesher != null) return;
        mesher = new BitmaskMesher();
        attributes = new int[FACES * WORDS];
        owners = new int[FACES];
        keys = new int[65_536];
    }

    public void load(byte[] padded) {
        prepareSplit();
        mesher.loadOccupancy18(padded);
        mesher.extractExposedFaces();
    }

    public void pack(AtlasRects atlas, ByteBuffer raw, int start, int quads, int exactStart,
            ByteBuffer compact, int compactStart, boolean merge) {
        if (quads > 65_536 || quads < 0 || exactStart > start) throw new IllegalArgumentException("quad range");
        prepareSplit();
        Arrays.fill(owners, -1);
        if (PROFILE) Arrays.fill(failures, 0);
        exactCount = 0;
        quadB32 = quadB48 = 0;
        bounds = TerrainBounds.measure(raw, start, quads);
        for (int i = 0; i < quads; i++) {
            int offset = start + i * STRIDE;
            int key = face.geometry(raw, offset);
            keys[i] = -1;
            if (key < 0) {
                int rejected = CoplanarFaces.rejectOverlaps(raw, offset, owners, keys);
                if (PROFILE) {
                    failures[GEOMETRY]++;
                    failures[COLLISION] += rejected;
                }
                continue;
            }
            if (owners[key] != -1) {

                if (PROFILE) failures[COLLISION] += owners[key] >= 0 ? 2 : 1;
                if (owners[key] >= 0) keys[owners[key]] = -1;
                owners[key] = -2;
                continue;
            }
            int failure = face.appearanceFailure(raw, offset, atlas, attributes, key * WORDS);
            if (failure >= 0) {
                if (PROFILE) failures[failure]++;
                owners[key] = -2;
                continue;
            }
            owners[key] = i;
            keys[i] = key;
            mesher.includeBakedFace(key & 15, (key >>> 8) & 15, (key >>> 4) & 15, key >>> 12);
        }
        for (int i = 0; i < quads; i++) {
            if (keys[i] >= 0) continue;
            int from = start + i * STRIDE;
            QuadCodecFallback.compactQuad(raw, from, exactStart + exactCount * STRIDE);
            exactCount++;
        }
        compactCount = mesher.meshExtracted(this, merge, compact, compactStart, quads);
        exactBytes = exactCount * STRIDE;
    }

    public void packOrdered(AtlasRects atlas, ByteBuffer raw, int start, int quads, int exactStart,
            ByteBuffer compact, int compactStart) {
        packOrdered(atlas, raw, start, quads, exactStart, compact, compactStart, null, 0, 0);
    }

    public void packOrdered(AtlasRects atlas, ByteBuffer raw, int start, int quads, int exactStart,
            ByteBuffer compact, int compactStart, ByteBuffer descriptors, int clusterStart, int span) {
        if (quads > 65_536 || quads < 0 || exactStart > start || (exactStart & 15) != 0) {
            throw new IllegalArgumentException("quad range");
        }
        int count = TerrainClusters.count(quads, span);
        if (count != 0 && (descriptors == null || clusterStart < 0
                || clusterStart > descriptors.limit() - count * TerrainClusters.BYTES)) {
            throw new IllegalArgumentException("cluster range");
        }
        if (PROFILE) Arrays.fill(failures, 0);
        exactCount = exactBytes = quadB32 = quadB48 = 0;
        bounds = TerrainClusters.bounds(raw, start, quads, descriptors, clusterStart, span);
        encodeOrdered(atlas, raw, start, quads, exactStart, compact, compactStart);
        if (span > 0 || PROFILE) {
            clusters.scan(atlas, raw, quads, compact, compactStart, descriptors, clusterStart, span);
        } else {
            clusters.reset();
        }
    }

    private void encodeOrdered(AtlasRects atlas, ByteBuffer raw, int start, int quads, int exactStart,
            ByteBuffer compact, int compactStart) {
        for (int i = 0; i < quads; i++) {
            int p = start + i * STRIDE;
            int header = compactStart + i * QuadCodec16.QUAD_BYTES;
            int key = face.geometry(raw, p);
            int failure = face.appearanceFailure(raw, p, atlas, unit, 0);
            if (key >= 0 && failure < 0) {
                writeUnit(key, unit, compact, header);
                continue;
            }
            if (PROFILE) failures[key < 0 ? GEOMETRY : failure]++;
            int payload = exactStart + exactBytes;
            int extra = 0;
            if (key >= 0 && failure == TINT && (payload >>> 4) < 1 << 24) {
                QuadCodecExtra.gradient(raw, p, payload, unit);
                writeUnit(key, unit, compact, header);
                extra = 16;
            } else if (failure < 0) {
                extra = QuadCodecExtra.model(raw, p, payload, compact, header, unit);
            }
            if (extra == 0) {
                compact.putInt(header, 7 << 13);
                compact.putInt(header + 4, payload >>> 4);
                compact.putLong(header + 8, 0L);
                QuadCodecFallback.compactQuad(raw, p, payload);
                extra = STRIDE;
            } else if (extra == 16) {
                quadB32++;
            } else {
                quadB48++;
            }
            exactBytes += extra;
            exactCount++;
        }
        compactCount = quads - exactCount;
    }

    private static void writeUnit(int key, int[] a, ByteBuffer compact, int header) {
        int x = key & 15, y = (key >>> 8) & 15, z = (key >>> 4) & 15;
        int dir = key >>> 12;
        int slice = dir < 2 ? x : dir < 4 ? y : z;
        int boundary = (slice + (dir & 1)) >>> 4;
        if (!QuadCodec16.encode(x, y, z, boundary, dir, a[0], a[1], a[2], a[3], a[4], a[5],
                a[6], a[7], a[8], a[9], a[10], a[11], compact, header)) {
            throw new IllegalStateException("Validated face cannot be encoded");
        }
    }

    @Override
    public boolean evaluate(int x, int y, int z, int dir, int[] out) {
        int key = (dir << 12) | (y << 8) | (z << 4) | x;
        if (owners == null || owners[key] < 0) return false;
        System.arraycopy(attributes, key * WORDS, out, 0, WORDS);
        return true;
    }

    public int compactCount() { return compactCount; }
    public TerrainClusters clusters() { return clusters; }
    public int fallbackCount(int reason) { return PROFILE ? failures[reason] : 0; }
    public int exactCount() { return exactCount; }
    public int exactBytes() { return exactBytes; }
    public int quadB32() { return quadB32; }
    public int quadB48() { return quadB48; }
    public int mergedCount() { return mesher == null ? 0 : mesher.totalMergedQuads(); }
    public long packedBounds() { return bounds; }
    public boolean unbounded() { return bounds == TerrainBounds.UNBOUNDED; }
    public int offset(int dir) { return mesher == null ? 0 : mesher.bucketOffset(dir); }
    public int count(int dir) { return mesher == null ? 0 : mesher.bucketCount(dir); }
}
