package dev.isomorph.mc.mixin;

import dev.isomorph.mc.IsomorphClient;
import java.util.Set;
import net.minecraft.client.gui.font.FontOption;
import net.minecraft.client.gui.font.FontSet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(FontSet.class)
public final class FontSetMixin {
    @Inject(method = "resetTextures", at = @At("HEAD"))
    private void isomorph$onResetTextures(CallbackInfo ci) {
        IsomorphClient.fontReloadEpoch++;
        dev.isomorph.mc.IsomorphGlyphVertexCache.invalidate();
        dev.isomorph.mc.IsomorphTextArenaCache.invalidate();
    }

    @Inject(method = "reload(Ljava/util/Set;)V", at = @At("HEAD"))
    private void isomorph$onReloadOptions(Set<FontOption> activeOptions, CallbackInfo ci) {
        IsomorphClient.fontReloadEpoch++;
        dev.isomorph.mc.IsomorphGlyphVertexCache.invalidate();
        dev.isomorph.mc.IsomorphTextArenaCache.invalidate();
    }

    @Inject(method = "close", at = @At("HEAD"))
    private void isomorph$onClose(CallbackInfo ci) {
        IsomorphClient.fontReloadEpoch++;
        dev.isomorph.mc.IsomorphGlyphVertexCache.invalidate();
        dev.isomorph.mc.IsomorphTextArenaCache.invalidate();
    }
}
