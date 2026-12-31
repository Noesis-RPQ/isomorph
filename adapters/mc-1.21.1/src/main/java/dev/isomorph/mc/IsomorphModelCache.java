package dev.isomorph.mc;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.isomorph.core.l2.ModelVertexCache;
import dev.isomorph.mc.mixin.PoseAccessor;
import dev.isomorph.mc.mixin.SpriteCoordinateExpanderAccessor;
import java.util.Arrays;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.SpriteCoordinateExpander;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.lwjgl.system.MemoryUtil;

public final class IsomorphModelCache {
    private static final int CAPACITY = 4096;
    private static final int SEEN_SIZE = 4096;
    private static final int SEEN_MASK = SEEN_SIZE - 1;
    private static final ModelVertexCache CACHE = new ModelVertexCache(CAPACITY, 8 * 1024 * 1024);
    private static final long SLAB_BASE = MemoryUtil.memAddress(CACHE.slabBuffer());

    private static final long M0 = 0xBF58476D1CE4E5B9L;
    private static final long M1 = 0x94D049BB133111EBL;
    private static final long M2 = 0x9E3779B97F4A7C15L;
    private static final long M3 = 0x517CC1B727220A95L;

    private static final ModelPart[] SLOT_ROOT = new ModelPart[CAPACITY];
    private static final TextureAtlasSprite[] SLOT_SPRITE = new TextureAtlasSprite[CAPACITY];
    private static final long[] SEEN_KEY = new long[SEEN_SIZE];
    private static final long[] BONE_HASH = new long[2];

    private static int renderDepth;
    private static boolean capturing;
    public static final int RESULT_SKIP = 0;
    public static final int RESULT_HIT = 1;
    public static final int RESULT_MISS = 2;
    private static IsomorphBulkBuffer capBulk;
    private static ModelPart capRoot;
    private static TextureAtlasSprite capSprite;
    private static long capKA;
    private static long capKB;
    private static int capModelId;
    private static int capBoneCount;
    private static int capOverlay;
    private static int capColor;
    private static float capTx;
    private static float capTy;
    private static float capTz;
    private static int capLight;
    private static long capStartPtr;
    private static long capStartOffset;
    private static int capStartVerts;

    private IsomorphModelCache() {}

    public static long hits() { return CACHE.hits(); }
    public static long misses() { return CACHE.misses(); }

    public static void resetStats() {
        CACHE.resetStats();
    }

    public static void resetDepth() {
        renderDepth = 0;
        clearCapture();
    }

    public static void invalidate() {
        CACHE.invalidate();
        Arrays.fill(SLOT_ROOT, null);
        Arrays.fill(SLOT_SPRITE, null);
        Arrays.fill(SEEN_KEY, 0L);
        resetDepth();
    }

    public static boolean isAtRoot() {
        return renderDepth == 0;
    }

    public static void enterRender() {
        renderDepth++;
    }

    public static void exitRender() {
        int d = --renderDepth;
        if (d <= 0) {
            renderDepth = 0;
            if (capturing) {
                finishCapture();
            }
        }
    }

    public static int tryReplayOrBeginCapture(
            ModelPart root, PoseStack poseStack, VertexConsumer consumer,
            int packedLight, int packedOverlay, int color) {
        if (!IsomorphClient.enabled
                || !IsomorphClient.LITTLE_ENDIAN
                || renderDepth != 0
                || Thread.currentThread() != IsomorphClient.renderThread) {
            return RESULT_SKIP;
        }

        IsomorphBulkBuffer bulk;
        TextureAtlasSprite sprite;
        if (consumer instanceof IsomorphBulkBuffer b) {
            bulk = b;
            sprite = null;
        } else if (consumer instanceof SpriteCoordinateExpander exp) {
            SpriteCoordinateExpanderAccessor acc = (SpriteCoordinateExpanderAccessor) exp;
            VertexConsumer del = acc.isomorph$delegate();
            if (!(del instanceof IsomorphBulkBuffer b)) {
                return RESULT_SKIP;
            }
            bulk = b;
            sprite = acc.isomorph$sprite();
        } else {
            return RESULT_SKIP;
        }

        if (!bulk.isomorph$isEntityFormat()) {
            return RESULT_SKIP;
        }

        int boneCount = ((ModelPartAccess) (Object) root).isomorph$hashSubtree(BONE_HASH);
        if (boneCount <= 0) {
            return RESULT_SKIP;
        }

        PoseStack.Pose last = poseStack.last();
        Matrix4f m = last.pose();
        Matrix3f n = last.normal();
        boolean trusted = ((PoseAccessor) (Object) last).isomorph$trustedNormals();

        float tx = m.m30();
        float ty = m.m31();
        float tz = m.m32();

        long h0 = pack2(m.m00(), m.m01()) * M0 ^ pack2(m.m02(), m.m10()) * M1;
        long h1 = pack2(m.m11(), m.m12()) * M2 ^ pack2(m.m20(), m.m21()) * M3;
        long h2 = pack2(m.m22(), n.m00()) * M0 ^ pack2(n.m01(), n.m02()) * M1;
        long h3 = pack2(n.m10(), n.m11()) * M2 ^ pack2(n.m12(), n.m20()) * M3;
        long t0 = pack2(tx, ty) * M0;
        long t1 = (((long) Float.floatToRawIntBits(tz)) << 32) ^ (System.identityHashCode(sprite) & 0xFFFFFFFFL);
        long tail = pack2(n.m21(), n.m22()) ^ (trusted ? 0x100000001L : 0L) ^ t0;

        long kA = ModelVertexCache.mixA(h0 ^ h2, BONE_HASH[0] ^ tail);
        long kB = ModelVertexCache.mixB(h1 ^ h3 ^ t1, BONE_HASH[1] ^ h0);
        int modelId = System.identityHashCode(root);

        int slot = CACHE.lookup(kA, kB, modelId, boneCount, packedOverlay, color);
        if (slot >= 0
                && SLOT_ROOT[slot] == root
                && SLOT_SPRITE[slot] == sprite
                && tx == CACHE.baseTx(slot)
                && ty == CACHE.baseTy(slot)
                && tz == CACHE.baseTz(slot)) {
            int vCount = CACHE.vertexCount(slot);
            long dstPtr = bulk.isomorph$reserveBulk(vCount, DefaultVertexFormat.NEW_ENTITY);
            if (dstPtr != 0L) {
                long srcPtr = SLAB_BASE + CACHE.slabOffset(slot);
                long byteLen = (long) vCount * ModelVertexCache.VERTEX_STRIDE;
                MemoryUtil.memCopy(srcPtr, dstPtr, byteLen);
                if (packedLight == CACHE.baseLight(slot)) {
                    CACHE.recordExactHit();
                } else {
                    CACHE.recordDeltaHit();
                    for (long p = dstPtr + ModelVertexCache.OFF_LIGHT_36, end = dstPtr + byteLen;
                            p < end; p += ModelVertexCache.VERTEX_STRIDE) {
                        MemoryUtil.memPutInt(p, packedLight);
                    }
                }
                return RESULT_HIT;
            }
        }

        long seenTag = (kA ^ (kB * M1)) | 1L;
        int seenIdx = (int) (kA ^ (kA >>> 32)) & SEEN_MASK;
        if (SEEN_KEY[seenIdx] != seenTag) {
            SEEN_KEY[seenIdx] = seenTag;
            return RESULT_MISS;
        }

        bulk.isomorph$flushPendingVertex();
        capBulk = bulk;
        capRoot = root;
        capSprite = sprite;
        capKA = kA;
        capKB = kB;
        capModelId = modelId;
        capBoneCount = boneCount;
        capOverlay = packedOverlay;
        capColor = color;
        capTx = tx;
        capTy = ty;
        capTz = tz;
        capLight = packedLight;
        capStartPtr = bulk.isomorph$bufferPointer();
        capStartOffset = bulk.isomorph$writeOffset();
        capStartVerts = bulk.isomorph$vertexCount();
        capturing = true;
        return RESULT_MISS;
    }

    private static void finishCapture() {
        IsomorphBulkBuffer bulk = capBulk;
        try {
            if (bulk != null && bulk.isomorph$isEntityFormat()) {
                bulk.isomorph$flushPendingVertex();
                long ptrAfter = bulk.isomorph$bufferPointer();
                int vCount = bulk.isomorph$vertexCount() - capStartVerts;
                long endOffset = bulk.isomorph$writeOffset();
                long byteLen = endOffset - capStartOffset;
                if (ptrAfter == capStartPtr && vCount > 0 && vCount <= 4096
                        && byteLen == (long) vCount * ModelVertexCache.VERTEX_STRIDE) {
                    int slot = CACHE.allocateSlot(
                            capKA, capKB, capModelId, capBoneCount, capOverlay, capColor,
                            capTx, capTy, capTz, capLight, vCount);
                    if (slot >= 0) {
                        long srcPtr = ptrAfter + capStartOffset;
                        MemoryUtil.memCopy(srcPtr, SLAB_BASE + CACHE.slabOffset(slot), byteLen);
                        SLOT_ROOT[slot] = capRoot;
                        SLOT_SPRITE[slot] = capSprite;
                    }
                }
            }
        } finally {
            clearCapture();
        }
    }

    private static void clearCapture() {
        capturing = false;
        capBulk = null;
        capRoot = null;
        capSprite = null;
    }

    private static long pack2(float a, float b) {
        return ((long) Float.floatToRawIntBits(a) << 32) | (Float.floatToRawIntBits(b) & 0xFFFFFFFFL);
    }
}
