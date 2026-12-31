package dev.isomorph.mc;

import com.google.common.primitives.Floats;
import com.mojang.blaze3d.vertex.CompactVectorArray;
import com.mojang.blaze3d.vertex.VertexSorting;
import dev.isomorph.core.l5.VoronoiOrderCell;
import dev.isomorph.core.sort.RadixSort;
import it.unimi.dsi.fastutil.ints.IntArrays;
import org.joml.Vector3f;

public final class IsomorphVertexSort {
    private static final ThreadLocal<Scratch> SCRATCH = ThreadLocal.withInitial(Scratch::new);
    private static final int[] EMPTY = new int[0];
    private static final int[] SINGLE = new int[]{0};

    private IsomorphVertexSort() {}

    public interface DirectSorting extends VertexSorting {
        int[] sortZeroAlloc(CompactVectorArray centroids);
    }

    public static VertexSorting create(VertexSorting.DistanceFunction fn) {
        return new FnSorting(fn);
    }

    public static VertexSorting byPoint(float cx, float cy, float cz) {
        return new PointSorting(cx, cy, cz);
    }

    private static int[] sortPoint(float cx, float cy, float cz, CompactVectorArray centroids, boolean zeroAlloc) {
        int n = centroids.size();
        if (n == 0) {
            return zeroAlloc ? EMPTY : new int[0];
        }
        if (n == 1) {
            return zeroAlloc ? SINGLE : new int[]{0};
        }
        IsomorphCompactArrayAccess acc = (IsomorphCompactArrayAccess) (Object) centroids;
        boolean cacheable = IsomorphClient.enabled && !acc.isomorph$isScratch() && n >= 4;
        if (cacheable) {
            VoronoiCert cert = (VoronoiCert) acc.isomorph$getVoronoi();
            if (cert != null && cert.count == n
                    && VoronoiOrderCell.isInsideCell(cert.cx, cert.cy, cert.cz, cert.radiusSq, cx, cy, cz)) {
                IsomorphClient.voronoiHits++;
                return zeroAlloc ? cert.order : cert.order.clone();
            }
        }
        Scratch s = SCRATCH.get();
        s.ensure(n);
        int[] indices = zeroAlloc ? s.indices : new int[n];
        float[] keys = s.keys;
        float[] xyz = acc.isomorph$contents();
        boolean hasNaN = false;
        for (int i = 0, j = 0; i < n; i++, j += 3) {
            float dx = cx - xyz[j];
            float dy = cy - xyz[j + 1];
            float dz = cz - xyz[j + 2];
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
        if (cacheable && !hasNaN) {
            IsomorphClient.voronoiMisses++;
            float rSq = VoronoiOrderCell.computeExactRadiusSqPacked(xyz, indices, n, cx, cy, cz);
            if (rSq > 0.0f) {
                int[] saved = new int[n];
                System.arraycopy(indices, 0, saved, 0, n);
                acc.isomorph$setVoronoi(new VoronoiCert(cx, cy, cz, rSq, n, saved));
            }
        }
        return indices;
    }

    private static int[] sort(VertexSorting.DistanceFunction fn, CompactVectorArray centroids, boolean zeroAlloc) {
        int n = centroids.size();
        if (n == 0) {
            return zeroAlloc ? EMPTY : new int[0];
        }
        if (n == 1) {
            return zeroAlloc ? SINGLE : new int[]{0};
        }
        Scratch s = SCRATCH.get();
        s.ensure(n);
        int[] indices = zeroAlloc ? s.indices : new int[n];
        Vector3f vec = s.vec;
        float[] keys = s.keys;
        boolean hasNaN = false;
        for (int i = 0; i < n; i++) {
            float d = fn.apply(centroids.get(i, vec));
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
        public int[] sort(CompactVectorArray centroids) {
            return sortPoint(this.cx, this.cy, this.cz, centroids, false);
        }

        @Override
        public int[] sortZeroAlloc(CompactVectorArray centroids) {
            return sortPoint(this.cx, this.cy, this.cz, centroids, true);
        }
    }

    private record FnSorting(VertexSorting.DistanceFunction fn) implements DirectSorting {
        @Override
        public int[] sort(CompactVectorArray centroids) {
            return IsomorphVertexSort.sort(this.fn, centroids, false);
        }

        @Override
        public int[] sortZeroAlloc(CompactVectorArray centroids) {
            return IsomorphVertexSort.sort(this.fn, centroids, true);
        }
    }

    private record VoronoiCert(float cx, float cy, float cz, float radiusSq, int count, int[] order) {}

    private static final class Scratch {
        final Vector3f vec = new Vector3f();
        final int[] hist = new int[RadixSort.FUSED_HIST_LENGTH];
        float[] keys = new float[512];
        int[] indices = new int[512];
        int[] tmpKeys = new int[1024];
        int[] tmpIdx = new int[512];

        void ensure(int n) {
            if (n <= keys.length) return;
            int cap = keys.length;
            while (cap < n) cap <<= 1;
            keys = new float[cap];
            indices = new int[cap];
            tmpKeys = new int[cap << 1];
            tmpIdx = new int[cap];
        }
    }
}
