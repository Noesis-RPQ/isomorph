package dev.isomorph.mc.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.isomorph.mc.IsomorphBlockEntityCache;
import dev.isomorph.mc.IsomorphEntityPool;
import dev.isomorph.mc.IsomorphVisibility;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.extract.LevelExtractor;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelExtractor.class)
public final class EntityExtractionScopeMixin {
    @Shadow private ClientLevel level;
    @Shadow @Final private LevelRenderer levelRenderer;

    @Inject(method = "extract", at = @At("HEAD"))
    private void isomorph$beginVisibilityAndCaches(
            DeltaTracker deltaTracker, Camera camera, float partialTick, CallbackInfo ci) {
        IsomorphBlockEntityCache.beginFrame();
        IsomorphVisibility.beginFrame(this.level, camera, this.levelRenderer);
    }

    @WrapMethod(method = "extractVisibleEntities")
    private void isomorph$scopeEntityPool(
            Camera camera, Frustum frustum, DeltaTracker deltaTracker, LevelRenderState renderState,
            Operation<Void> original) {
        IsomorphEntityPool.beginExtraction();
        try {
            original.call(camera, frustum, deltaTracker, renderState);
        } finally {
            IsomorphEntityPool.endExtraction();
        }
    }

    @Inject(method = "allChanged", at = @At("HEAD"))
    private void isomorph$onAllChanged(CallbackInfo ci) {
        IsomorphVisibility.invalidate();
        IsomorphBlockEntityCache.invalidate();
    }

    @Inject(method = "setLevel", at = @At("HEAD"))
    private void isomorph$onSetLevel(ClientLevel level, CallbackInfo ci) {
        IsomorphVisibility.onLevelChanged();
        IsomorphBlockEntityCache.invalidate();
    }
}
