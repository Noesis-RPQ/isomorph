package dev.isomorph.mc.mixin;

import dev.isomorph.mc.IsomorphSubmitArena;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(FeatureRenderDispatcher.class)
public final class FeatureRenderDispatcherMixin {
    @Inject(method = "prepareFrameWithContext", at = @At("RETURN"))
    private void isomorph$clearSealedArenas(CallbackInfoReturnable<?> cir) {
        IsomorphSubmitArena.clearAllSealed();
    }
}
