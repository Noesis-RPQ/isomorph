package dev.isomorph.mc.mixin;

import dev.isomorph.mc.IsomorphClient;
import dev.isomorph.mc.IsomorphEntityTypeCache;
import java.util.Map;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(EntityRenderDispatcher.class)
public final class EntityRenderDispatcherMixin {
    @Shadow private Map<EntityType<?>, EntityRenderer<?>> renderers;

    @SuppressWarnings("unchecked")
    @Inject(method = "getRenderer", at = @At("HEAD"), cancellable = true)
    private <T extends Entity> void isomorph$fastGetRenderer(
            T entity, CallbackInfoReturnable<EntityRenderer<? super T>> cir) {
        if (!IsomorphClient.enabled || entity == null || entity instanceof AbstractClientPlayer) {
            return;
        }
        Map<EntityType<?>, EntityRenderer<?>> map = this.renderers;
        EntityType<?> type = entity.getType();
        IsomorphEntityTypeCache cache = (IsomorphEntityTypeCache) (Object) type;
        if (cache.isomorph$cachedRendererMap() == map) {
            cir.setReturnValue((EntityRenderer<? super T>) cache.isomorph$cachedRenderer());
            return;
        }
        EntityRenderer<?> r = map.get(type);
        cache.isomorph$setCachedRenderer(map, r);
        cir.setReturnValue((EntityRenderer<? super T>) r);
    }
}
