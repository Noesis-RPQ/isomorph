package dev.isomorph.mc.mixin;

import com.mojang.blaze3d.vertex.CompactVectorArray;
import dev.isomorph.mc.IsomorphCompactArrayAccess;
import org.joml.Vector3fc;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(CompactVectorArray.class)
public final class CompactVectorArrayMixin implements IsomorphCompactArrayAccess {
    @Shadow @Final private float[] contents;
    @Unique private int isomorph$logicalSize = -1;
    @Unique private Object isomorph$voronoi;

    @Override
    public void isomorph$setLogicalSize(int size) {
        this.isomorph$logicalSize = size;
        this.isomorph$voronoi = null;
    }

    @Override
    public int isomorph$capacity() {
        return this.contents.length / 3;
    }

    @Override
    public float[] isomorph$contents() {
        return this.contents;
    }

    @Override
    public boolean isomorph$isScratch() {
        return this.isomorph$logicalSize >= 0;
    }

    @Override
    public Object isomorph$getVoronoi() {
        return this.isomorph$voronoi;
    }

    @Override
    public void isomorph$setVoronoi(Object cert) {
        this.isomorph$voronoi = cert;
    }

    @Inject(method = "set(ILorg/joml/Vector3fc;)V", at = @At("HEAD"))
    private void isomorph$onSetVec(int idx, Vector3fc vec, CallbackInfo ci) {
        this.isomorph$voronoi = null;
    }

    @Inject(method = "set(IFFF)V", at = @At("HEAD"))
    private void isomorph$onSetFloat(int idx, float x, float y, float z, CallbackInfo ci) {
        this.isomorph$voronoi = null;
    }

    @Inject(method = "size", at = @At("HEAD"), cancellable = true)
    private void isomorph$logicalSize(CallbackInfoReturnable<Integer> cir) {
        if (this.isomorph$logicalSize >= 0) {
            cir.setReturnValue(this.isomorph$logicalSize);
        }
    }
}
