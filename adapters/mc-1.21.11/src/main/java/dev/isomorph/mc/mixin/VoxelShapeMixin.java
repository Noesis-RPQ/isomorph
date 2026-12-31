package dev.isomorph.mc.mixin;

import dev.isomorph.mc.IsomorphClient;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(VoxelShape.class)
public abstract class VoxelShapeMixin {
    @Unique private AABB isomorph$cachedBounds;

    @Inject(method = "bounds", at = @At("HEAD"), cancellable = true)
    private void isomorph$returnCachedBounds(CallbackInfoReturnable<AABB> cir) {
        if (IsomorphClient.enabled && this.isomorph$cachedBounds != null) {
            cir.setReturnValue(this.isomorph$cachedBounds);
        }
    }

    @Inject(method = "bounds", at = @At("RETURN"))
    private void isomorph$storeCachedBounds(CallbackInfoReturnable<AABB> cir) {
        if (IsomorphClient.enabled && this.isomorph$cachedBounds == null) {
            this.isomorph$cachedBounds = cir.getReturnValue();
        }
    }
}
