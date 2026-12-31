package dev.isomorph.mc.mixin;

import dev.isomorph.mc.IsomorphClient;
import net.minecraft.util.profiling.Profiler;
import net.minecraft.util.profiling.ProfilerFiller;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Profiler.class)
public final class ProfilerMixin {
    @Shadow @Final private static ThreadLocal<ProfilerFiller> ACTIVE;
    @Shadow private static ProfilerFiller getDefaultFiller() { throw new AssertionError(); }

    @Unique private static ProfilerFiller isomorph$renderFiller;

    @Inject(method = "startUsing", at = @At("TAIL"))
    private static void isomorph$captureRenderFiller(ProfilerFiller filler, CallbackInfo ci) {
        if (Thread.currentThread() == IsomorphClient.renderThread) {
            isomorph$renderFiller = ACTIVE.get();
        }
    }

    @Inject(method = "stopUsing", at = @At("TAIL"))
    private static void isomorph$clearRenderFiller(CallbackInfo ci) {
        if (Thread.currentThread() == IsomorphClient.renderThread) {
            isomorph$renderFiller = null;
        }
    }

    @Inject(method = "get", at = @At("HEAD"), cancellable = true)
    private static void isomorph$fastRenderThreadGet(CallbackInfoReturnable<ProfilerFiller> cir) {
        if (IsomorphClient.enabled && Thread.currentThread() == IsomorphClient.renderThread) {
            ProfilerFiller active = isomorph$renderFiller;
            cir.setReturnValue(active != null ? active : getDefaultFiller());
        }
    }
}
