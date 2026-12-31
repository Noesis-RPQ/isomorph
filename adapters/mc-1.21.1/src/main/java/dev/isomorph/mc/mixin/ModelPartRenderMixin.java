package dev.isomorph.mc.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.isomorph.core.l0.PooledIterators;
import dev.isomorph.mc.CubeFastAccess;
import dev.isomorph.mc.IsomorphClient;
import dev.isomorph.mc.IsomorphModelCache;
import dev.isomorph.mc.ModelPartAccess;
import it.unimi.dsi.fastutil.objects.Object2ObjectArrayMap;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.util.Collection;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.RandomAccess;
import net.minecraft.client.model.geom.ModelPart;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ModelPart.class)
public final class ModelPartRenderMixin implements ModelPartAccess {
    @Unique private static final VarHandle O2OAM_VALUE;
    @Unique private static final VarHandle O2OAM_SIZE;

    static {
        VarHandle val = null;
        VarHandle sz = null;
        try {
            MethodHandles.Lookup lookup = MethodHandles.privateLookupIn(
                    Object2ObjectArrayMap.class, MethodHandles.lookup());
            val = lookup.findVarHandle(Object2ObjectArrayMap.class, "value", Object[].class);
            sz = lookup.findVarHandle(Object2ObjectArrayMap.class, "size", int.class);
        } catch (Throwable ignored) {
            val = null;
            sz = null;
        }
        O2OAM_VALUE = val;
        O2OAM_SIZE = sz;
    }

    @Shadow public float x;
    @Shadow public float y;
    @Shadow public float z;
    @Shadow public float xRot;
    @Shadow public float yRot;
    @Shadow public float zRot;
    @Shadow public float xScale;
    @Shadow public float yScale;
    @Shadow public float zScale;
    @Shadow public boolean visible;
    @Shadow public boolean skipDraw;
    @Shadow @Final private Map<String, ModelPart> children;

    @Unique private ModelPart[] isomorph$immutableChildren;
    @Unique private Map<String, ModelPart> isomorph$cachedImmutableMap;
    @Unique private int isomorph$cacheHits;
    @Unique private int isomorph$cacheMisses;
    @Unique private int isomorph$cacheCooldown;

    @Inject(
            method = "render(Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;III)V",
            at = @At("HEAD"),
            cancellable = true)
    private void isomorph$modelCacheHead(
            PoseStack poseStack, VertexConsumer consumer, int packedLight, int packedOverlay, int color,
            CallbackInfo ci) {
        if (this.visible && IsomorphModelCache.isAtRoot()) {
            int cd = this.isomorph$cacheCooldown;
            if (cd > 0) {
                this.isomorph$cacheCooldown = cd - 1;
            } else {
                int res = IsomorphModelCache.tryReplayOrBeginCapture(
                        (ModelPart) (Object) this, poseStack, consumer, packedLight, packedOverlay, color);
                if (res == IsomorphModelCache.RESULT_HIT) {
                    this.isomorph$cacheHits++;
                    ci.cancel();
                    return;
                }
                if (res == IsomorphModelCache.RESULT_MISS) {
                    int m = ++this.isomorph$cacheMisses;
                    if (m >= 128) {
                        if ((this.isomorph$cacheHits << 2) < m) {
                            this.isomorph$cacheCooldown = 1024;
                        }
                        this.isomorph$cacheHits = 0;
                        this.isomorph$cacheMisses = 0;
                    }
                }
            }
        }
        IsomorphModelCache.enterRender();
    }

    @Inject(
            method = "render(Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;III)V",
            at = @At("RETURN"))
    private void isomorph$modelCacheReturn(
            PoseStack poseStack, VertexConsumer consumer, int packedLight, int packedOverlay, int color,
            CallbackInfo ci) {
        IsomorphModelCache.exitRender();
    }

    @Override
    public int isomorph$hashSubtree(long[] outHash) {
        if (!this.visible) {
            return 0;
        }
        long p0 = ((long) Float.floatToRawIntBits(this.x) << 32) | (Float.floatToRawIntBits(this.y) & 0xFFFFFFFFL);
        long p1 = ((long) Float.floatToRawIntBits(this.z) << 32) | (Float.floatToRawIntBits(this.xRot) & 0xFFFFFFFFL);
        long p2 = ((long) Float.floatToRawIntBits(this.yRot) << 32) | (Float.floatToRawIntBits(this.zRot) & 0xFFFFFFFFL);
        long p3 = ((long) Float.floatToRawIntBits(this.xScale) << 32) | (Float.floatToRawIntBits(this.yScale) & 0xFFFFFFFFL);
        long p4 = ((long) Float.floatToRawIntBits(this.zScale) << 32) | (this.skipDraw ? 1L : 0L);
        long a = (0x9E3779B97F4A7C15L ^ p0 ^ (p2 * 0x94D049BB133111EBL)) * 0xBF58476D1CE4E5B9L;
        a ^= a >>> 30;
        long b = (0xBF58476D1CE4E5B9L ^ p1 ^ p3 ^ (p4 * 0x9E3779B97F4A7C15L)) * 0x94D049BB133111EBL;
        b ^= b >>> 27;
        outHash[0] = a;
        outHash[1] = b;
        Map<String, ModelPart> map = this.children;
        if (map.isEmpty()) {
            return 1;
        }
        return this.isomorph$hashChildren(map, outHash, 1);
    }

    @Unique
    private int isomorph$hashChildren(Map<String, ModelPart> map, long[] h, int next) {
        if (O2OAM_VALUE != null && map.getClass() == Object2ObjectArrayMap.class) {
            Object[] arr = (Object[]) O2OAM_VALUE.get(map);
            int n = (int) O2OAM_SIZE.get(map);
            for (int i = 0; i < n; i++) {
                next = ((ModelPartRenderMixin) arr[i]).isomorph$hashRec(h, next);
                if (next < 0) return -1;
            }
            return next;
        }
        if (isGuaranteedImmutableMap(map)) {
            ModelPart[] cached = this.isomorph$immutableChildren;
            if (cached == null || this.isomorph$cachedImmutableMap != map) {
                cached = map.values().toArray(new ModelPart[0]);
                this.isomorph$immutableChildren = cached;
                this.isomorph$cachedImmutableMap = map;
            }
            for (int i = 0; i < cached.length; i++) {
                next = ((ModelPartRenderMixin) (Object) cached[i]).isomorph$hashRec(h, next);
                if (next < 0) return -1;
            }
            return next;
        }
        return -1;
    }

    @Unique
    private int isomorph$hashRec(long[] h, int count) {
        if (!this.visible) {
            return count;
        }
        if (count >= 64) {
            return -1;
        }
        long a = h[0];
        long b = h[1];
        long p0 = ((long) Float.floatToRawIntBits(this.x) << 32) | (Float.floatToRawIntBits(this.y) & 0xFFFFFFFFL);
        long p1 = ((long) Float.floatToRawIntBits(this.z) << 32) | (Float.floatToRawIntBits(this.xRot) & 0xFFFFFFFFL);
        long p2 = ((long) Float.floatToRawIntBits(this.yRot) << 32) | (Float.floatToRawIntBits(this.zRot) & 0xFFFFFFFFL);
        long p3 = ((long) Float.floatToRawIntBits(this.xScale) << 32) | (Float.floatToRawIntBits(this.yScale) & 0xFFFFFFFFL);
        long p4 = ((long) Float.floatToRawIntBits(this.zScale) << 32)
                | (this.skipDraw ? 1L : 0L) | (((long) count) << 8);
        a = (a ^ p0 ^ (p2 * 0x94D049BB133111EBL)) * 0xBF58476D1CE4E5B9L;
        a ^= a >>> 30;
        b = (b ^ p1 ^ p3 ^ (p4 * 0x9E3779B97F4A7C15L)) * 0x94D049BB133111EBL;
        b ^= b >>> 27;
        h[0] = a;
        h[1] = b;
        int next = count + 1;

        Map<String, ModelPart> map = this.children;
        if (map.isEmpty()) {
            return next;
        }
        return this.isomorph$hashChildren(map, h, next);
    }

    @WrapOperation(
            method = "render(Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;III)V",
            at = @At(value = "INVOKE", target = "Ljava/util/Collection;iterator()Ljava/util/Iterator;"))
    private Iterator<ModelPart> isomorph$zeroAllocChildRender(
            Collection<ModelPart> values, Operation<Iterator<ModelPart>> original) {
        if (!IsomorphClient.enabled) {
            return original.call(values);
        }
        Map<String, ModelPart> map = this.children;
        if (map.isEmpty()) {
            return Collections.emptyIterator();
        }
        if (O2OAM_VALUE != null && map.getClass() == Object2ObjectArrayMap.class) {
            Object[] arr = (Object[]) O2OAM_VALUE.get(map);
            int n = (int) O2OAM_SIZE.get(map);
            Iterator<ModelPart> it = PooledIterators.acquireArray(arr, n);
            return it != null ? it : original.call(values);
        }
        if (isGuaranteedImmutableMap(map)) {
            ModelPart[] cached = this.isomorph$immutableChildren;
            if (cached == null || this.isomorph$cachedImmutableMap != map) {
                cached = map.values().toArray(new ModelPart[0]);
                this.isomorph$immutableChildren = cached;
                this.isomorph$cachedImmutableMap = map;
            }
            Iterator<ModelPart> it = PooledIterators.acquireArray(cached, cached.length);
            return it != null ? it : original.call(values);
        }
        return original.call(values);
    }

    @WrapOperation(
            method = "compile",
            at = @At(value = "INVOKE", target = "Ljava/util/List;iterator()Ljava/util/Iterator;"))
    private Iterator<ModelPart.Cube> isomorph$zeroAllocCubeCompile(
            List<ModelPart.Cube> list, Operation<Iterator<ModelPart.Cube>> original) {
        if (!IsomorphClient.enabled || !(list instanceof RandomAccess)) {
            return original.call(list);
        }
        if (list.isEmpty()) {
            return Collections.emptyIterator();
        }
        Iterator<ModelPart.Cube> it = PooledIterators.acquireList(list);
        return it != null ? it : original.call(list);
    }

    @WrapOperation(
            method = "compile",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/model/geom/ModelPart$Cube;compile(Lcom/mojang/blaze3d/vertex/PoseStack$Pose;Lcom/mojang/blaze3d/vertex/VertexConsumer;III)V"))
    private void isomorph$redirectCubeCompile(
            ModelPart.Cube cube, PoseStack.Pose pose, VertexConsumer consumer,
            int packedLight, int packedOverlay, int color,
            Operation<Void> original) {
        if (IsomorphClient.enabled
                && !IsomorphClient.HAS_SODIUM
                && ((CubeFastAccess) (Object) cube).isomorph$emitFast(
                        pose, consumer, packedLight, packedOverlay, color)) {
            return;
        }
        original.call(cube, pose, consumer, packedLight, packedOverlay, color);
    }

    @Unique
    private static boolean isGuaranteedImmutableMap(Map<?, ?> map) {
        String name = map.getClass().getName();
        return name.startsWith("java.util.ImmutableCollections$")
                || name.startsWith("com.google.common.collect.Immutable")
                || name.startsWith("com.google.common.collect.RegularImmutable")
                || name.startsWith("com.google.common.collect.SingletonImmutable")
                || name.equals("java.util.Collections$EmptyMap")
                || name.equals("java.util.Collections$SingletonMap");
    }
}
