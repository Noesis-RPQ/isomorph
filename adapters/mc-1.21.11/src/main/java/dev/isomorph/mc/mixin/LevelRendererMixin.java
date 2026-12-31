package dev.isomorph.mc.mixin;

import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.resource.GraphicsResourceAllocator;
import dev.isomorph.mc.IsomorphBlockEntityCache;
import dev.isomorph.mc.IsomorphClient;
import dev.isomorph.mc.IsomorphGuiTextCache;
import dev.isomorph.mc.IsomorphLightCache;
import dev.isomorph.mc.IsomorphModules;
import dev.isomorph.mc.IsomorphModelCache;
import dev.isomorph.mc.IsomorphShadowCache;
import dev.isomorph.mc.IsomorphShadowHull;
import dev.isomorph.mc.IsomorphVisibility;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = LevelRenderer.class, priority = 1500)
public final class LevelRendererMixin {
    @Shadow private ClientLevel level;

    @Inject(method = "renderLevel", at = @At("HEAD"))
    private void isomorph$prepareFrame(
            GraphicsResourceAllocator allocator, DeltaTracker deltaTracker, boolean renderOutline,
            Camera camera, Matrix4f modelView, Matrix4f projection, Matrix4f cullingProjection,
            GpuBufferSlice fogBuffer, Vector4f fogColor, boolean renderSky, CallbackInfo ci) {
        if (IsomorphClient.renderThread == null) {
            IsomorphClient.renderThread = Thread.currentThread();
            dev.isomorph.core.l0.PooledIterators.bindRenderThread(IsomorphClient.renderThread);
        }
        if (IsomorphModules.LIGHT) IsomorphLightCache.beginFrame(this.level);
        if (IsomorphModules.GUI) IsomorphGuiTextCache.beginFrame();
        if (IsomorphModules.ENTITIES || IsomorphModules.PARTICLES) {
            IsomorphVisibility.beginFrame(this.level, camera, modelView, projection);
        }
        if (IsomorphModules.ENTITIES) {
            IsomorphShadowCache.beginFrame(this.level);
            IsomorphBlockEntityCache.beginFrame();
            IsomorphShadowHull.captureFrame(this.level, camera, modelView, projection, deltaTracker);
        }
    }

    @Inject(method = "renderLevel", at = @At("RETURN"))
    private void isomorph$finishFrame(
            GraphicsResourceAllocator allocator, DeltaTracker deltaTracker, boolean renderOutline,
            Camera camera, Matrix4f modelView, Matrix4f projection, Matrix4f cullingProjection,
            GpuBufferSlice fogBuffer, Vector4f fogColor, boolean renderSky, CallbackInfo ci) {
        if (IsomorphModules.LIGHT) IsomorphLightCache.endFrame();
    }

    @Inject(method = "setLevel", at = @At("HEAD"))
    private void isomorph$invalidateOnWorldChange(ClientLevel newLevel, CallbackInfo ci) {
        IsomorphLightCache.invalidate();
        IsomorphShadowCache.invalidate();
        IsomorphBlockEntityCache.invalidate();
        IsomorphModelCache.invalidate();
        IsomorphVisibility.onLevelChanged();
    }

    @Inject(method = "setSectionDirty(IIIZ)V", at = @At("HEAD"))
    private void isomorph$onSectionDirty(int sx, int sy, int sz, boolean urgent, CallbackInfo ci) {
        IsomorphLightCache.invalidateSection(sx, sy, sz);
        IsomorphShadowCache.invalidateSection(sx, sy, sz);
        IsomorphBlockEntityCache.invalidateSection(sx, sy, sz);
        IsomorphVisibility.markBlockChanged(sx, sy, sz);
    }

    @Inject(method = "setBlocksDirty", at = @At("HEAD"))
    private void isomorph$onBlocksDirty(
            int minX, int minY, int minZ, int maxX, int maxY, int maxZ, CallbackInfo ci) {
        IsomorphLightCache.invalidateRegion(minX, minY, minZ, maxX, maxY, maxZ);
        IsomorphShadowCache.invalidateRegion(minX, minY, minZ, maxX, maxY, maxZ);
        IsomorphBlockEntityCache.invalidateRegion(minX, minY, minZ, maxX, maxY, maxZ);
        IsomorphVisibility.markRegionDirty(minX, minY, minZ, maxX, maxY, maxZ);
    }
}
