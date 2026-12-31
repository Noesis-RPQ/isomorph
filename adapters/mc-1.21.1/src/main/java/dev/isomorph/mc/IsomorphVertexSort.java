package dev.isomorph.mc;

import com.google.common.primitives.Floats;
import com.mojang.blaze3d.vertex.VertexSorting;
import dev.isomorph.core.l5.VoronoiOrderCell;
import dev.isomorph.core.sort.RadixSort;
import it.unimi.dsi.fastutil.ints.IntArrays;
import java.lang.ref.WeakReference;
import org.joml.Vector3f;

public final class IsomorphVertexSort {
    private static final int VORONOI_SLOTS = 64;
    private static final ThreadLocal<Scratch> SCRATCH = ThreadLocal.withInitial(Scratch::new);
    private static final int[] EMPTY = new int[0];
    private static final int[] SINGLE = new int[]{0};

    private IsomorphVertexSort() {}

    public interface DirectSorting extends VertexSorting {
        int[] sortZeroAlloc(Vector3f[] centroids);
    }

    public static VertexSorting create(VertexSorting.DistanceFunction fn) {
        return new FnSorting(fn);
    }

    public static VertexSorting byPoint(float cx, float cy, float cz) {
        return new PointSorting(cx, cy, cz);
    }

    private static int[] sortPoint(float cx, float cy, float cz, Vector3f[] centroids, boolean zeroAlloc) {
        int n = centroids.length;
        if (n == 0) {
            return zeroAlloc ? EMPTY : new int[0];
        }
        if (n == 1) {
            return zeroAlloc ? SINGLE : new int[]{0};
        }
        Scratch s = SCRATCH.get();
        int slot = (System.identityHashCode(centroids) >>> 3) & (VORONOI_SLOTS - 1);
        VoronoiEntry entry = s.ring[slot];
        if (IsomorphClient.enabled && n >= 4 && entry != null
                && entry.ref.get() == centroids && entry.count == n
                && VoronoiOrderCell.isInsideCell(entry.cx, entry.cy, entry.cz, entry.radiusSq, cx, cy, cz)
                && fingerprint(centroids, n) == entry.fp) {
            IsomorphClient.voronoiHits++;
            return zeroAlloc ? entry.order : entry.order.clone();
        }
        s.ensure(n);
        int[] indices = zeroAlloc ? s.indices : new int[n];
        float[] keys = s.keys;
        float[] xs = s.xs;
        float[] ys = s.ys;
        float[] zs = s.zs;
        boolean hasNaN = false;
        long fp = 0x9E3779B97F4A7C15L * n;
        for (int i = 0; i < n; i++) {
            Vector3f v = centroids[i];
            float vx = v.x, vy = v.y, vz = v.z;
            xs[i] = vx;
            ys[i] = vy;
            zs[i] = vz;
            fp = Long.rotateLeft(fp ^ (((long) Float.floatToRawIntBits(vx) << 32) ^ (Float.floatToRawIntBits(vy) & 0xFFFFFFFFL)), 7)
                    ^ Float.floatToRawIntBits(vz);
            float dx = cx - vx;
            float dy = cy - vy;
            float dz = cz - vz;
            float d = org.joml.Math.fma(dx, dx, org.joml.Math.fma(dy, dy, dz * dz));
            keys[i] = d;
            indices[i] = i;
            if (d != d) {
                hasNaN = true;
            }
        }
        if (!IsomorphClient.enabled || n < 32 || hasNaN) {
            IntArrays.mergeSort(indices, 0, n, (a, b) -> Floats.compare(keys[b], keys[a]));
        } else {
            RadixSort.sortDescendingFloat(keys, indices, n, s.tmpKeys, s.tmpIdx, s.hist, true);
        }
        if (IsomorphClient.enabled && !hasNaN && n >= 4) {
            IsomorphClient.voronoiMisses++;
            float rSq = VoronoiOrderCell.computeExactRadiusSq(xs, ys, zs, indices, n, cx, cy, cz);
            if (rSq > 0.0f) {
                int[] saved = new int[n];
                System.arraycopy(indices, 0, saved, 0, n);
                s.ring[slot] = new VoronoiEntry(new WeakReference<>(centroids), n, fp, cx, cy, cz, rSq, saved);
            }
        }
        return indices;
    }

    private static long fingerprint(Vector3f[] centroids, int n) {
        long fp = 0x9E3779B97F4A7C15L * n;
        for (int i = 0; i < n; i++) {
            Vector3f v = centroids[i];
            fp = Long.rotateLeft(fp ^ (((long) Float.floatToRawIntBits(v.x) << 32) ^ (Float.floatToRawIntBits(v.y) & 0xFFFFFFFFL)), 7)
                    ^ Float.floatToRawIntBits(v.z);
        }
        return fp;
    }

    private static int[] sort(VertexSorting.DistanceFunction fn, Vector3f[] centroids, boolean zeroAlloc) {
        int n = centroids.length;
        if (n == 0) {
            return zeroAlloc ? EMPTY : new int[0];
        }
        if (n == 1) {
            return zeroAlloc ? SINGLE : new int[]{0};
        }
        Scratch s = SCRATCH.get();
        s.ensure(n);
        int[] indices = zeroAlloc ? s.indices : new int[n];
        float[] keys = s.keys;
        boolean hasNaN = false;
        for (int i = 0; i < n; i++) {
            float d = fn.apply(centroids[i]);
            keys[i] = d;
            indices[i] = i;
            if (d != d) {
                hasNaN = true;
            }
        }
        if (!IsomorphClient.enabled || n < 32 || hasNaN) {
            IntArrays.mergeSort(indices, 0, n, (a, b) -> Floats.compare(keys[b], keys[a]));
            return indices;
        }
        RadixSort.sortDescendingFloat(keys, indices, n, s.tmpKeys, s.tmpIdx, s.hist, true);
        return indices;
    }

    private record PointSorting(float cx, float cy, float cz) implements DirectSorting {
        @Override
        public int[] sort(Vector3f[] centroids) {
            return sortPoint(this.cx, this.cy, this.cz, centroids, false);
        }

        @Override
        public int[] sortZeroAlloc(Vector3f[] centroids) {
            return sortPoint(this.cx, this.cy, this.cz, centroids, true);
        }
    }

    private record FnSorting(VertexSorting.DistanceFunction fn) implements DirectSorting {
        @Override
        public int[] sort(Vector3f[] centroids) {
            return IsomorphVertexSort.sort(this.fn, centroids, false);
        }

        @Override
        public int[] sortZeroAlloc(Vector3f[] centroids) {
            return IsomorphVertexSort.sort(this.fn, centroids, true);
        }
    }

    private record VoronoiEntry(
            WeakReference<Vector3f[]> ref, int count, long fp,
            float cx, float cy, float cz, float radiusSq, int[] order) {}

    private static final class Scratch {
        final VoronoiEntry[] ring = new VoronoiEntry[VORONOI_SLOTS];
        final int[] hist = new int[RadixSort.FUSED_HIST_LENGTH];
        float[] keys = new float[512];
        int[] indices = new int[512];
        float[] xs = new float[512];
        float[] ys = new float[512];
        float[] zs = new float[512];
        int[] tmpKeys = new int[1024];
        int[] tmpIdx = new int[512];

        void ensure(int n) {
            if (n <= keys.length) return;
            int cap = keys.length;
            while (cap < n) cap <<= 1;
            keys = new float[cap];
            indices = new int[cap];
            xs = new float[cap];
            ys = new float[cap];
            zs = new float[cap];
            tmpKeys = new int[cap << 1];
            tmpIdx = new int[cap];
        }
    }
}
