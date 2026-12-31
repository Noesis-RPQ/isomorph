package dev.isomorph.mc.mixin;

import dev.isomorph.mc.IsomorphBlockEntityCache;
import dev.isomorph.mc.IsomorphLightCache;
import dev.isomorph.mc.IsomorphModelCache;
import dev.isomorph.mc.IsomorphModules;
import dev.isomorph.mc.IsomorphTextFastPath;
import dev.isomorph.mc.IsomorphVisibility;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = LevelRenderer.class, priority = 1500)
public final class LevelRendererMixin {
    @Shadow private ClientLevel level;

    @Inject(method = "renderLevel", at = @At("HEAD"))
    private void isomorph$prepareVisibility(
            DeltaTracker deltaTracker, boolean renderBlockOutline, Camera camera,
            GameRenderer gameRenderer, LightTexture lightTexture,
            Matrix4f frustumMatrix, Matrix4f projectionMatrix, CallbackInfo ci) {
        if (IsomorphModules.ENTITIES || IsomorphModules.PARTICLES) {
            IsomorphVisibility.beginFrame(this.level, camera, frustumMatrix, projectionMatrix);
        }
        if (IsomorphModules.ENTITIES) {
            IsomorphBlockEntityCache.beginFrame();
        }
    }

    @Inject(method = "setLevel", at = @At("HEAD"))
    private void isomorph$onLevelChange(ClientLevel newLevel, CallbackInfo ci) {
        IsomorphLightCache.invalidateTickOrLight();
        IsomorphBlockEntityCache.invalidate();
        IsomorphModelCache.invalidate();
        IsomorphTextFastPath.invalidate();
        IsomorphVisibility.onLevelChanged();
    }

    @Inject(method = "allChanged", at = @At("HEAD"))
    private void isomorph$onAllChanged(CallbackInfo ci) {
        IsomorphModelCache.invalidate();
        IsomorphTextFastPath.invalidate();
    }

    @Inject(method = "setSectionDirty(IIIZ)V", at = @At("HEAD"))
    private void isomorph$onSectionDirty(int sx, int sy, int sz, boolean reRenderOnMainThread, CallbackInfo ci) {
        IsomorphLightCache.invalidateSection(sx, sy, sz);
        IsomorphBlockEntityCache.invalidateSection(sx, sy, sz);
        IsomorphVisibility.markBlockChanged(sx, sy, sz);
    }

    @Inject(method = "setBlocksDirty", at = @At("HEAD"))
    private void isomorph$onBlocksDirty(
            int minX, int minY, int minZ, int maxX, int maxY, int maxZ, CallbackInfo ci) {
        IsomorphLightCache.invalidateSection(minX >> 4, minY >> 4, minZ >> 4);
        IsomorphBlockEntityCache.invalidateRegion(minX, minY, minZ, maxX, maxY, maxZ);
        IsomorphVisibility.markRegionDirty(minX, minY, minZ, maxX, maxY, maxZ);
    }
}
