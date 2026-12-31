package dev.isomorph.mc.mixin;

import dev.isomorph.mc.IsomorphVisibility;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(EntityRenderer.class)
public abstract class EntityRendererMixin<T extends Entity> {
    @Shadow @Final protected EntityRenderDispatcher entityRenderDispatcher;

    @Inject(method = "shouldRender", at = @At("RETURN"), cancellable = true)
    private void isomorph$cullOccludedEntity(
            T entity, Frustum frustum, double camX, double camY, double camZ,
            CallbackInfoReturnable<Boolean> cir) {
        if (IsomorphVisibility.isActive() && cir.getReturnValueZ()
                && !entity.noCulling
                && !this.entityRenderDispatcher.shouldRenderHitBoxes()
                && IsomorphVisibility.isEntityOccluded(entity, entity.getBoundingBoxForCulling(), camX, camY, camZ)) {
            cir.setReturnValue(false);
        }
    }
}
