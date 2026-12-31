package dev.isomorph.mc.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.mojang.blaze3d.platform.GLX;
import dev.isomorph.mc.IsomorphClient;
import java.util.function.LongSupplier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(GLX.class)
public final class UtilTimeMixin {
    @ModifyReturnValue(method = "_initGlfw", at = @At("RETURN"))
    private static LongSupplier isomorph$fastNanoTime(LongSupplier original) {
        final long offsetNanos = original.getAsLong() - System.nanoTime();
        return () -> IsomorphClient.enabled ? (System.nanoTime() + offsetNanos) : original.getAsLong();
    }
}
