package dev.isomorph.mc.mixin;

import com.mojang.blaze3d.vertex.VertexSorting;
import dev.isomorph.mc.IsomorphVertexSort;
import org.joml.Vector3fc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(VertexSorting.class)
public interface VertexSortingMixin {
    @Inject(
            method = "byDistance(FFF)Lcom/mojang/blaze3d/vertex/VertexSorting;",
            at = @At("HEAD"),
            cancellable = true)
    private static void isomorph$voronoiByCoords(
            float x, float y, float z, CallbackInfoReturnable<VertexSorting> cir) {
        cir.setReturnValue(IsomorphVertexSort.byPoint(x, y, z));
    }

    @Inject(
            method = "byDistance(Lorg/joml/Vector3fc;)Lcom/mojang/blaze3d/vertex/VertexSorting;",
            at = @At("HEAD"),
            cancellable = true)
    private static void isomorph$voronoiByVec(
            Vector3fc origin, CallbackInfoReturnable<VertexSorting> cir) {
        if (origin != null) {
            cir.setReturnValue(IsomorphVertexSort.byPoint(origin.x(), origin.y(), origin.z()));
        }
    }

    @Inject(
            method = "byDistance(Lcom/mojang/blaze3d/vertex/VertexSorting$DistanceFunction;)Lcom/mojang/blaze3d/vertex/VertexSorting;",
            at = @At("HEAD"),
            cancellable = true)
    private static void isomorph$radixByDistance(
            VertexSorting.DistanceFunction fn, CallbackInfoReturnable<VertexSorting> cir) {
        if (fn != null) {
            cir.setReturnValue(IsomorphVertexSort.create(fn));
        }
    }
}
