package dev.isomorph.mc;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.isomorph.core.l2.ModelVertexCache;
import java.util.List;
import net.minecraft.client.model.Model;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.object.banner.BannerFlagModel;
import net.minecraft.client.model.object.banner.BannerModel;
import net.minecraft.client.model.object.chest.ChestModel;
import net.minecraft.client.model.object.skull.DragonHeadModel;
import net.minecraft.client.model.object.skull.PiglinHeadModel;
import net.minecraft.client.model.object.skull.SkullModel;
import net.minecraft.client.model.object.skull.SkullModelBase;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.lwjgl.system.MemoryUtil;

public final class IsomorphModelCache {
    private static final ModelVertexCache CACHE = new ModelVertexCache(2048, 4 * 1024 * 1024);
    private static final long SLAB_BASE = MemoryUtil.memAddress(CACHE.slabBuffer());

    private static final long M0 = 0xBF58476D1CE4E5B9L;
    private static final long M1 = 0x94D049BB133111EBL;
    private static final long M2 = 0x9E3779B97F4A7C15L;
    private static final long M3 = 0x517CC1B727220A95L;
    private static final Class<?> SHULKER_MODEL_CLASS = findClass(
            "net.minecraft.client.renderer.blockentity.ShulkerBoxRenderer$ShulkerBoxModel");
    private static final long[] POSE_SKIP_KEY = new long[2];
    private static long poseSkipHits;

    private static Class<?> findClass(String name) {
        try {
            return Class.forName(name, false, IsomorphModelCache.class.getClassLoader());
        } catch (Throwable t) {
            return null;
        }
    }

    static int poseSkipTag(Model<?> model, Object state, long[] outKey2) {
        Class<?> mc = model.getClass();
        if (mc == Model.Simple.class || mc == BannerModel.class) {
            outKey2[0] = 0L;
            outKey2[1] = 0L;
            return 1;
        }
        if ((mc == ChestModel.class || mc == SHULKER_MODEL_CLASS)
                && state instanceof Float f) {
            outKey2[0] = Float.floatToRawIntBits(f.floatValue()) & 0xFFFFFFFFL;
            outKey2[1] = 0L;
            return 2;
        }
        if (mc == BannerFlagModel.class && state instanceof Float f) {
            outKey2[0] = Float.floatToRawIntBits(f.floatValue()) & 0xFFFFFFFFL;
            outKey2[1] = 0L;
            return 5;
        }
        if ((mc == SkullModel.class || mc == DragonHeadModel.class || mc == PiglinHeadModel.class)
                && state instanceof SkullModelBase.State s) {
            outKey2[0] = pack2(s.animationPos, s.yRot);
            outKey2[1] = Float.floatToRawIntBits(s.xRot) & 0xFFFFFFFFL;
            return 3;
        }
        return 0;
    }

    private IsomorphModelCache() {}

    public static void invalidate() {
        CACHE.clear();
        IsomorphLocalModelCache.invalidate();
    }

    public static <S> boolean renderModelFast(
            PoseStack poseStack,
            SubmitNodeStorage.ModelSubmit<S> submit,
            VertexConsumer consumer) {
        if (!IsomorphClient.enabled
                || IsomorphClient.camPosMoved
                || Thread.currentThread() != IsomorphClient.renderThread
                || submit.outlineColor() != 0
                || submit.crumblingOverlay() != null
                || !(consumer instanceof IsomorphBulkBuffer bulk)
                || !bulk.isomorph$isEntityFormat()) {
            return false;
        }

        Model<? super S> model = submit.model();
        S state = submit.state();
        int skipTag = poseSkipTag(model, state, POSE_SKIP_KEY);
        if (skipTag == 5) {
            return false;
        }
        int boneKey;
        List<ModelPart> parts = null;
        if (skipTag > 0) {
            boneKey = -skipTag;
        } else {
            model.setupAnim(state);
            parts = model.allParts();
            boneKey = parts.size();
        }

        TextureAtlasSprite sprite = submit.sprite();
        int spriteId = sprite == null ? 0 : System.identityHashCode(sprite);
        int light = submit.lightCoords();
        int overlay = submit.overlayCoords();
        int color = submit.tintedColor();

        PoseStack.Pose pose = submit.pose();
        Matrix4f m = pose.pose();
        Matrix3f n = pose.normal();

        int modelId = System.identityHashCode(model);
        float tx = m.m30(), ty = m.m31(), tz = m.m32();

        long h0 = 0x243F6A8885A308D3L ^ (((long) modelId << 32) | (spriteId & 0xFFFFFFFFL));
        long h1 = 0x13198A2E03707344L ^ (((long) overlay << 32) | (color & 0xFFFFFFFFL));
        long h2 = 0xA4093822299F31D0L ^ pack2(tx, ty);
        long h3 = 0x082EFA98EC4E6C89L ^ (((long) Float.floatToRawIntBits(tz) << 32) | (boneKey & 0xFFFFFFFFL));

        h0 = Long.rotateLeft(h0 ^ pack2(m.m00(), m.m01()), 27) * M0;
        h1 = Long.rotateLeft(h1 ^ pack2(m.m02(), m.m03()), 29) * M1;
        h2 = Long.rotateLeft(h2 ^ pack2(m.m10(), m.m11()), 31) * M2;
        h3 = Long.rotateLeft(h3 ^ pack2(m.m12(), m.m13()), 25) * M3;

        h0 = Long.rotateLeft(h0 ^ pack2(m.m20(), m.m21()), 27) * M0;
        h1 = Long.rotateLeft(h1 ^ pack2(m.m22(), m.m23()), 29) * M1;
        h2 = Long.rotateLeft(h2 ^ pack2(m.m33(), n.m00()), 31) * M2;
        h3 = Long.rotateLeft(h3 ^ pack2(n.m01(), n.m02()), 25) * M3;

        h0 = Long.rotateLeft(h0 ^ pack2(n.m10(), n.m11()), 27) * M0;
        h1 = Long.rotateLeft(h1 ^ pack2(n.m12(), n.m20()), 29) * M1;
        h2 = Long.rotateLeft(h2 ^ pack2(n.m21(), n.m22()), 31) * M2;

        if (skipTag > 0) {
            h0 = Long.rotateLeft(h0 ^ POSE_SKIP_KEY[0], 27) * M0;
            h1 = Long.rotateLeft(h1 ^ POSE_SKIP_KEY[1], 29) * M1;
            h3 = Long.rotateLeft(h3 ^ 0x6A09E667F3BCC908L, 25) * M3;
        } else {

            for (int i = 0; i < boneKey; i++) {
                ModelPart p = parts.get(i);
                if (!p.visible) {
                    h3 = Long.rotateLeft(h3 ^ (((long) i << 32) | (p.skipDraw ? 2L : 0L)), 25) * M3;
                    continue;
                }
                int flags = p.skipDraw ? 3 : 1;
                h0 = Long.rotateLeft(h0 ^ pack2(p.x, p.y), 27) * M0;
                h1 = Long.rotateLeft(h1 ^ pack2(p.z, p.xRot), 29) * M1;
                h2 = Long.rotateLeft(h2 ^ pack2(p.yRot, p.zRot), 31) * M2;
                h3 = Long.rotateLeft(h3 ^ pack2(p.xScale, p.yScale), 25) * M3;
                h0 = Long.rotateLeft(h0 ^ (((long) Float.floatToRawIntBits(p.zScale) << 32) | flags), 27) * M0;
            }
        }

        long kA = ModelVertexCache.mixA(h0 ^ h2, h1 ^ h3);
        long kB = ModelVertexCache.mixB(h1 + h2, h0 ^ h3);
        kA = ModelVertexCache.mixA(kA, h3);
        kB = ModelVertexCache.mixB(kB, h0);

        int slot = CACHE.lookup(kA, kB, modelId, boneKey, overlay, color);
        if (slot >= 0 && tx == CACHE.baseTx(slot) && ty == CACHE.baseTy(slot) && tz == CACHE.baseTz(slot)) {
            int vCount = CACHE.vertexCount(slot);
            long dstPtr = bulk.isomorph$reserveBulk(vCount, DefaultVertexFormat.NEW_ENTITY);
            if (dstPtr != 0L) {
                if (skipTag > 0) {
                    poseSkipHits++;
                }
                long srcPtr = SLAB_BASE + CACHE.slabOffset(slot);
                long byteLen = (long) vCount * ModelVertexCache.VERTEX_STRIDE;
                MemoryUtil.memCopy(srcPtr, dstPtr, byteLen);

                if (light == CACHE.baseLight(slot)) {
                    CACHE.recordExactHit();
                    return true;
                }
                CACHE.recordDeltaHit();
                long p = dstPtr + 28L;
                long end = dstPtr + byteLen;
                for (; p < end; p += 36L) {
                    MemoryUtil.memPutInt(p, light);
                }
                return true;
            }
        }

        if (skipTag > 0) {
            model.setupAnim(state);
        }
        VertexConsumer target = sprite == null ? consumer : sprite.wrap(consumer);
        poseStack.pushPose();
        try {
            poseStack.last().set(pose);
            bulk.isomorph$flushPendingVertex();
            long ptrBefore = bulk.isomorph$bufferPointer();
            long offBefore = bulk.isomorph$writeOffset();
            int vertsBefore = bulk.isomorph$vertexCount();

            model.renderToBuffer(poseStack, target, light, overlay, color);

            bulk.isomorph$flushPendingVertex();
            long ptrAfter = bulk.isomorph$bufferPointer();
            long offAfter = bulk.isomorph$writeOffset();
            int vertsAfter = bulk.isomorph$vertexCount();
            int written = vertsAfter - vertsBefore;
            long bytesWritten = offAfter - offBefore;
            if (ptrAfter == ptrBefore && written > 0
                    && bytesWritten == (long) written * ModelVertexCache.VERTEX_STRIDE) {
                int newSlot = CACHE.allocateSlot(kA, kB, modelId, boneKey, overlay, color,
                        tx, ty, tz, light, written);
                if (newSlot >= 0) {
                    MemoryUtil.memCopy(ptrBefore + offBefore, SLAB_BASE + CACHE.slabOffset(newSlot), bytesWritten);
                }
            }
        } finally {
            poseStack.popPose();
        }
        return true;
    }

    private static long pack2(float a, float b) {
        return ((long) Float.floatToRawIntBits(a) << 32) | (Float.floatToRawIntBits(b) & 0xFFFFFFFFL);
    }

    public static long hits() { return CACHE.hits(); }
    public static long misses() { return CACHE.misses(); }
    public static long poseSkipHits() { return poseSkipHits; }

    public static void resetStats() {
        CACHE.resetStats();
        poseSkipHits = 0L;
    }
}
