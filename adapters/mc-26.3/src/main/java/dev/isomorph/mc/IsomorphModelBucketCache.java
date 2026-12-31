package dev.isomorph.mc;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import dev.isomorph.core.l2.ArenaBucketSlab;
import dev.isomorph.core.l2.ModelVertexCache;
import java.util.Arrays;
import net.minecraft.client.model.Model;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.texture.UvMapping;
import org.lwjgl.system.MemoryUtil;

public final class IsomorphModelBucketCache {
    private static final int SNAP_CAP = 64;
    private static final int SNAP_MASK = SNAP_CAP - 1;
    private static final int SLAB_BYTES = 8 * 1024 * 1024;
    private static final int STRIDE = ModelVertexCache.VERTEX_STRIDE;

    private static final ArenaBucketSlab SLAB = new ArenaBucketSlab(SNAP_CAP, SLAB_BYTES);
    private static final long SLAB_BASE = MemoryUtil.memAddress(SLAB.slabBuffer());
    private static final BucketSnap[] SNAPS = new BucketSnap[SNAP_CAP];
    private static final long[] SK_SCRATCH = new long[2];

    private static long bucketHits;
    private static long bucketMisses;
    private static long replayedModels;

    private IsomorphModelBucketCache() {}

    public static void invalidate() {
        SLAB.reset();
        Arrays.fill(SNAPS, null);
    }

    public static boolean tryReplayBucket(
            IsomorphSubmitArena arena,
            int[] order,
            int bStart,
            int bEnd,
            RenderType rt,
            IsomorphBulkBuffer bulk) {
        int len = bEnd - bStart;
        if (len < 2 || rt == null || !IsomorphClient.enabled
                || Thread.currentThread() != IsomorphClient.renderThread
                || !bulk.isomorph$isEntityFormat()) {
            return false;
        }
        int epoch = IsomorphClient.resourceReloadEpoch;
        BucketSnap snap = findSnap(rt);
        if (snap == null || snap.epoch != epoch || snap.count != len
                || snap.slabSlot < 0 || !SLAB.isSlotValid(snap.slabSlot)) {
            bucketMisses++;
            return false;
        }

        Model<?>[] models = arena.mModels;
        Object[] states = arena.mStates;
        UvMapping[] uvs = arena.mUvMappings;
        int[] lights = arena.mLights;
        int[] overlays = arena.mOverlays;
        int[] tints = arena.mTints;
        float[] mp = arena.mPose16;
        float[] mn = arena.mNorm9;

        Model<?>[] sModels = snap.models;
        UvMapping[] sUvs = snap.uvs;
        int[] sLights = snap.lights;
        int[] sOverlays = snap.overlays;
        int[] sTints = snap.tints;
        byte[] sTags = snap.skipTags;
        long[] sSk0 = snap.sk0;
        long[] sSk1 = snap.sk1;
        int[] sPose = snap.poseBits;
        int[] sNorm = snap.normBits;
        long[] sk = SK_SCRATCH;

        for (int j = 0; j < len; j++) {
            int idx = order[bStart + j];
            Model<?> m = models[idx];
            if (m != sModels[j]
                    || uvs[idx] != sUvs[j]
                    || lights[idx] != sLights[j]
                    || overlays[idx] != sOverlays[j]
                    || tints[idx] != sTints[j]) {
                bucketMisses++;
                return false;
            }
            int tag = IsomorphModelCache.poseSkipTag(m, states[idx], sk);
            if (tag != sTags[j] || sk[0] != sSk0[j] || sk[1] != sSk1[j]) {
                bucketMisses++;
                return false;
            }
            int po = idx << 4;
            int spo = j << 4;
            for (int p = 0; p < 16; p++) {
                if (Float.floatToRawIntBits(mp[po + p]) != sPose[spo + p]) {
                    bucketMisses++;
                    return false;
                }
            }
            int no = idx * 9;
            int sno = j * 9;
            for (int p = 0; p < 9; p++) {
                if (Float.floatToRawIntBits(mn[no + p]) != sNorm[sno + p]) {
                    bucketMisses++;
                    return false;
                }
            }
        }

        int slot = snap.slabSlot;
        int vCount = SLAB.vertexCount(slot);
        long dstPtr = bulk.isomorph$reserveBulk(vCount, DefaultVertexFormat.ENTITY);
        if (dstPtr == 0L) {
            bucketMisses++;
            return false;
        }
        long byteLen = (long) vCount * STRIDE;
        MemoryUtil.memCopy(SLAB_BASE + SLAB.offsetBytes(slot), dstPtr, byteLen);
        SLAB.recordHit(len, byteLen);
        bucketHits++;
        replayedModels += len;
        return true;
    }

    public static void captureBucket(
            IsomorphSubmitArena arena,
            int[] order,
            int bStart,
            int bEnd,
            RenderType rt,
            IsomorphBulkBuffer bulk,
            long ptrBefore,
            long offBefore,
            int vertsBefore) {
        int len = bEnd - bStart;
        if (len < 2 || rt == null) {
            return;
        }
        bulk.isomorph$flushPendingVertex();
        long ptrAfter = bulk.isomorph$bufferPointer();
        long offAfter = bulk.isomorph$writeOffset();
        int written = bulk.isomorph$vertexCount() - vertsBefore;
        long bytesWritten = offAfter - offBefore;
        if (ptrAfter == 0L || written <= 0 || bytesWritten != (long) written * STRIDE) {
            return;
        }
        Model<?>[] models = arena.mModels;
        Object[] states = arena.mStates;
        long[] sk = SK_SCRATCH;
        for (int j = 0; j < len; j++) {
            int idx = order[bStart + j];
            int tag = IsomorphModelCache.poseSkipTag(models[idx], states[idx], sk);
            if (tag <= 0 || tag == 5) {
                return;
            }
        }

        int epoch = IsomorphClient.resourceReloadEpoch;
        long keyHi = ArenaBucketSlab.mixHi(System.identityHashCode(rt), ((long) len << 32) | (epoch & 0xFFFFFFFFL));
        long keyLo = ArenaBucketSlab.mixLo(System.identityHashCode(rt) ^ 0x9E3779B97F4A7C15L, written);
        int newSlot = SLAB.allocateSlot(keyHi, keyLo, len, written, STRIDE, epoch);
        if (newSlot < 0) {
            return;
        }
        MemoryUtil.memCopy(ptrAfter + offBefore, SLAB_BASE + SLAB.offsetBytes(newSlot), bytesWritten);

        BucketSnap snap = findOrCreateSnap(rt);
        snap.ensure(len);
        snap.rt = rt;
        snap.epoch = epoch;
        snap.count = len;
        snap.slabSlot = newSlot;

        UvMapping[] uvs = arena.mUvMappings;
        int[] lights = arena.mLights;
        int[] overlays = arena.mOverlays;
        int[] tints = arena.mTints;
        float[] mp = arena.mPose16;
        float[] mn = arena.mNorm9;

        for (int j = 0; j < len; j++) {
            int idx = order[bStart + j];
            Model<?> m = models[idx];
            int tag = IsomorphModelCache.poseSkipTag(m, states[idx], sk);
            if (tag <= 0) {
                snap.slabSlot = -1;
                return;
            }
            snap.models[j] = m;
            snap.uvs[j] = uvs[idx];
            snap.lights[j] = lights[idx];
            snap.overlays[j] = overlays[idx];
            snap.tints[j] = tints[idx];
            snap.skipTags[j] = (byte) tag;
            snap.sk0[j] = sk[0];
            snap.sk1[j] = sk[1];
            int po = idx << 4;
            int spo = j << 4;
            for (int p = 0; p < 16; p++) {
                snap.poseBits[spo + p] = Float.floatToRawIntBits(mp[po + p]);
            }
            int no = idx * 9;
            int sno = j * 9;
            for (int p = 0; p < 9; p++) {
                snap.normBits[sno + p] = Float.floatToRawIntBits(mn[no + p]);
            }
        }
    }

    private static BucketSnap findSnap(RenderType rt) {
        int h = System.identityHashCode(rt);
        int slot = (h ^ (h >>> 16)) & SNAP_MASK;
        for (int i = 0; i < 8; i++) {
            BucketSnap s = SNAPS[(slot + i) & SNAP_MASK];
            if (s == null) return null;
            if (s.rt == rt) return s;
        }
        return null;
    }

    private static BucketSnap findOrCreateSnap(RenderType rt) {
        int h = System.identityHashCode(rt);
        int slot = (h ^ (h >>> 16)) & SNAP_MASK;
        for (int i = 0; i < 8; i++) {
            int idx = (slot + i) & SNAP_MASK;
            BucketSnap s = SNAPS[idx];
            if (s == null) {
                s = new BucketSnap();
                SNAPS[idx] = s;
                return s;
            }
            if (s.rt == rt) return s;
        }
        BucketSnap s = SNAPS[slot];
        if (s == null) {
            s = new BucketSnap();
            SNAPS[slot] = s;
        }
        return s;
    }

    public static long hits() { return bucketHits; }
    public static long misses() { return bucketMisses; }
    public static long replayedModels() { return replayedModels; }

    public static void resetStats() {
        bucketHits = 0L;
        bucketMisses = 0L;
        replayedModels = 0L;
        SLAB.resetStats();
    }

    private static final class BucketSnap {
        RenderType rt;
        int epoch;
        int count;
        int slabSlot = -1;
        Model<?>[] models = new Model<?>[32];
        UvMapping[] uvs = new UvMapping[32];
        int[] lights = new int[32];
        int[] overlays = new int[32];
        int[] tints = new int[32];
        byte[] skipTags = new byte[32];
        long[] sk0 = new long[32];
        long[] sk1 = new long[32];
        int[] poseBits = new int[32 * 16];
        int[] normBits = new int[32 * 9];

        void ensure(int n) {
            if (n <= models.length) return;
            int cap = models.length;
            while (cap < n) cap <<= 1;
            models = new Model<?>[cap];
            uvs = new UvMapping[cap];
            lights = new int[cap];
            overlays = new int[cap];
            tints = new int[cap];
            skipTags = new byte[cap];
            sk0 = new long[cap];
            sk1 = new long[cap];
            poseBits = new int[cap * 16];
            normBits = new int[cap * 9];
        }
    }
}
