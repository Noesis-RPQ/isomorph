package dev.isomorph.mc.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.isomorph.core.l0.PooledIterators;
import dev.isomorph.mc.CubeFastAccess;
import dev.isomorph.mc.IsomorphClient;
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

    @Shadow @Final private List<ModelPart.Cube> cubes;
    @Shadow @Final private Map<String, ModelPart> children;

    @Override
    public List<ModelPart.Cube> isomorph$cubes() {
        return this.cubes;
    }

    @Override
    public Map<String, ModelPart> isomorph$children() {
        return this.children;
    }

    @Unique private ModelPart[] isomorph$immutableChildren;
    @Unique private Map<String, ModelPart> isomorph$cachedImmutableMap;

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
