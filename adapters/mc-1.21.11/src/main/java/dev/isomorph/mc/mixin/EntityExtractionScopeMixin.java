package dev.isomorph.mc.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.isomorph.mc.IsomorphBlockEntityCache;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.state.LevelRenderState;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(LevelRenderer.class)
public final class EntityExtractionScopeMixin {
    @WrapMethod(method = "extractVisibleEntities")
    private void isomorph$scopeEntityStatePool(
            Camera camera, Frustum frustum, DeltaTracker deltaTracker, LevelRenderState renderState,
            Operation<Void> original) {
        IsomorphBlockEntityCache.beginEntityExtraction();
        try {
            original.call(camera, frustum, deltaTracker, renderState);
        } finally {
            IsomorphBlockEntityCache.endEntityExtraction();
        }
    }
}
