package dev.isomorph.mc.mixin;

import dev.isomorph.mc.IsomorphClient;
import dev.isomorph.mc.IsomorphEntityPool;
import dev.isomorph.mc.IsomorphLightCache;
import dev.isomorph.mc.IsomorphModules;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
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

    @Inject(method = "extract", at = @At("HEAD"))
    private void isomorph$beginExtract(DeltaTracker deltaTracker, boolean renderLevel, CallbackInfo ci) {
        if (IsomorphClient.renderThread == null) {
            IsomorphClient.renderThread = Thread.currentThread();
            dev.isomorph.core.l0.PooledIterators.bindRenderThread(IsomorphClient.renderThread);
        }
        IsomorphEntityPool.resetPosePool();
        if (IsomorphModules.LIGHT && renderLevel) {
            IsomorphLightCache.beginFrame(this.minecraft.level);
        }
    }

    @Inject(method = "extract", at = @At("RETURN"))
    private void isomorph$endExtract(DeltaTracker deltaTracker, boolean renderLevel, CallbackInfo ci) {
        if (IsomorphModules.LIGHT) {
            IsomorphLightCache.endFrame();
        }
    }

    @Inject(method = "setLevel", at = @At("HEAD"))
    private void isomorph$onSetLevel(ClientLevel level, CallbackInfo ci) {
        IsomorphLightCache.invalidate();
    }
}
