package dev.isomorph.mc.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.isomorph.mc.IsomorphClient;
import dev.isomorph.mc.IsomorphEntityPool;
import dev.isomorph.mc.IsomorphModules;
import dev.isomorph.mc.IsomorphVisibility;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Leashable;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(EntityRenderer.class)
public abstract class EntityRendererPoolMixin<T extends Entity, S extends EntityRenderState> {
    @Shadow protected abstract boolean affectedByCulling(T entity);
    @Shadow protected abstract AABB getBoundingBoxForCulling(T entity, float partialTick);

    @Inject(method = "shouldRender", at = @At("RETURN"), cancellable = true)
    private void isomorph$cullOccludedEntity(
            T entity, Frustum frustum, double camX, double camY, double camZ, float partialTick,
            CallbackInfoReturnable<Boolean> cir) {
        if (!cir.getReturnValueZ() || !IsomorphVisibility.isActive()
                || !IsomorphClient.enabled || !IsomorphModules.ENTITIES) {
            return;
        }
        if (!this.affectedByCulling(entity)) {
            return;
        }
        if (entity instanceof Leashable leashable && leashable.getLeashHolder() != null) {
            return;
        }
        AABB bb = this.getBoundingBoxForCulling(entity, partialTick);
        if (IsomorphVisibility.isEntityOccluded(entity, bb, camX, camY, camZ)) {
            cir.setReturnValue(false);
        }
    }

    @SuppressWarnings("unchecked")
    @WrapOperation(
            method = "createRenderState(Lnet/minecraft/world/entity/Entity;F)Lnet/minecraft/client/renderer/entity/state/EntityRenderState;",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/entity/EntityRenderer;createRenderState()Lnet/minecraft/client/renderer/entity/state/EntityRenderState;"))
    private S isomorph$poolRenderState(EntityRenderer<?, S> self, Operation<S> original) {
        if (!IsomorphEntityPool.isActive() || !IsomorphClient.enabled || !IsomorphModules.ENTITIES) {
            return original.call(self);
        }
        int kind = IsomorphEntityPool.classify(self);
        if (kind < 0) {
            return original.call(self);
        }
        EntityRenderState pooled = IsomorphEntityPool.acquire(kind);
        if (pooled != null) {
            return (S) pooled;
        }
        S fresh = original.call(self);
        IsomorphEntityPool.recordAllocated(kind, fresh);
        return fresh;
    }
}
