package dev.isomorph.mc.mixin;

import dev.isomorph.core.l0.PooledIterators;
import dev.isomorph.mc.IsomorphClient;
import dev.isomorph.mc.IsomorphLightCache;
import dev.isomorph.mc.IsomorphModelCache;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
public final class GameRendererMixin {
    @Shadow @Final private Minecraft minecraft;

    @Inject(method = "render", at = @At("HEAD"))
    private void isomorph$beginFrame(DeltaTracker deltaTracker, boolean renderLevel, CallbackInfo ci) {
        if (IsomorphClient.renderThread == null) {
            IsomorphClient.renderThread = Thread.currentThread();
            PooledIterators.bindRenderThread(IsomorphClient.renderThread);
        }
        IsomorphModelCache.resetDepth();
        IsomorphLightCache.beginFrame(this.minecraft.level);
    }

    @Inject(method = "render", at = @At("RETURN"))
    private void isomorph$endFrame(DeltaTracker deltaTracker, boolean renderLevel, CallbackInfo ci) {
        IsomorphModelCache.resetDepth();
        IsomorphLightCache.endFrame();
    }
}
