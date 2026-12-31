package dev.isomorph.mc.mixin;

import dev.isomorph.mc.IsomorphClient;
import net.minecraft.client.renderer.Lightmap;
import net.minecraft.client.renderer.state.LightmapRenderState;
import org.joml.Vector3fc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Lightmap.class)
public final class LightmapMixin {
    @Unique private boolean isomorph$valid;
    @Unique private int isomorph$b0, isomorph$b1, isomorph$b2, isomorph$b3, isomorph$b4, isomorph$b5;
    @Unique private int isomorph$v0x, isomorph$v0y, isomorph$v0z;
    @Unique private int isomorph$v1x, isomorph$v1y, isomorph$v1z;
    @Unique private int isomorph$v2x, isomorph$v2y, isomorph$v2z;
    @Unique private int isomorph$v3x, isomorph$v3y, isomorph$v3z;

    @Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private void isomorph$skipUnchangedLightmap(LightmapRenderState state, CallbackInfo ci) {
        if (!IsomorphClient.enabled) {
            this.isomorph$valid = false;
            return;
        }
        if (state == null || !state.needsUpdate) {
            return;
        }
        Vector3fc v0 = state.blockLightTint;
        Vector3fc v1 = state.skyLightColor;
        Vector3fc v2 = state.ambientColor;
        Vector3fc v3 = state.nightVisionColor;
        if (v0 == null || v1 == null || v2 == null || v3 == null) {
            this.isomorph$valid = false;
            return;
        }
        int b0 = Float.floatToRawIntBits(state.skyFactor);
        int b1 = Float.floatToRawIntBits(state.blockFactor);
        int b2 = Float.floatToRawIntBits(state.nightVisionEffectIntensity);
        int b3 = Float.floatToRawIntBits(state.darknessEffectScale);
        int b4 = Float.floatToRawIntBits(state.bossOverlayWorldDarkening);
        int b5 = Float.floatToRawIntBits(state.brightness);
        int v0x = Float.floatToRawIntBits(v0.x()), v0y = Float.floatToRawIntBits(v0.y()), v0z = Float.floatToRawIntBits(v0.z());
        int v1x = Float.floatToRawIntBits(v1.x()), v1y = Float.floatToRawIntBits(v1.y()), v1z = Float.floatToRawIntBits(v1.z());
        int v2x = Float.floatToRawIntBits(v2.x()), v2y = Float.floatToRawIntBits(v2.y()), v2z = Float.floatToRawIntBits(v2.z());
        int v3x = Float.floatToRawIntBits(v3.x()), v3y = Float.floatToRawIntBits(v3.y()), v3z = Float.floatToRawIntBits(v3.z());
        if (this.isomorph$valid
                && b0 == this.isomorph$b0 && b1 == this.isomorph$b1 && b2 == this.isomorph$b2
                && b3 == this.isomorph$b3 && b4 == this.isomorph$b4 && b5 == this.isomorph$b5
                && v0x == this.isomorph$v0x && v0y == this.isomorph$v0y && v0z == this.isomorph$v0z
                && v1x == this.isomorph$v1x && v1y == this.isomorph$v1y && v1z == this.isomorph$v1z
                && v2x == this.isomorph$v2x && v2y == this.isomorph$v2y && v2z == this.isomorph$v2z
                && v3x == this.isomorph$v3x && v3y == this.isomorph$v3y && v3z == this.isomorph$v3z) {
            IsomorphClient.lightmapSkips++;
            ci.cancel();
            return;
        }
        this.isomorph$valid = false;
    }

    @Inject(method = "render", at = @At("RETURN"))
    private void isomorph$recordLightmapCert(LightmapRenderState state, CallbackInfo ci) {
        if (!IsomorphClient.enabled || state == null || !state.needsUpdate) {
            return;
        }
        Vector3fc v0 = state.blockLightTint;
        Vector3fc v1 = state.skyLightColor;
        Vector3fc v2 = state.ambientColor;
        Vector3fc v3 = state.nightVisionColor;
        if (v0 == null || v1 == null || v2 == null || v3 == null) {
            return;
        }
        this.isomorph$b0 = Float.floatToRawIntBits(state.skyFactor);
        this.isomorph$b1 = Float.floatToRawIntBits(state.blockFactor);
        this.isomorph$b2 = Float.floatToRawIntBits(state.nightVisionEffectIntensity);
        this.isomorph$b3 = Float.floatToRawIntBits(state.darknessEffectScale);
        this.isomorph$b4 = Float.floatToRawIntBits(state.bossOverlayWorldDarkening);
        this.isomorph$b5 = Float.floatToRawIntBits(state.brightness);
        this.isomorph$v0x = Float.floatToRawIntBits(v0.x());
        this.isomorph$v0y = Float.floatToRawIntBits(v0.y());
        this.isomorph$v0z = Float.floatToRawIntBits(v0.z());
        this.isomorph$v1x = Float.floatToRawIntBits(v1.x());
        this.isomorph$v1y = Float.floatToRawIntBits(v1.y());
        this.isomorph$v1z = Float.floatToRawIntBits(v1.z());
        this.isomorph$v2x = Float.floatToRawIntBits(v2.x());
        this.isomorph$v2y = Float.floatToRawIntBits(v2.y());
        this.isomorph$v2z = Float.floatToRawIntBits(v2.z());
        this.isomorph$v3x = Float.floatToRawIntBits(v3.x());
        this.isomorph$v3y = Float.floatToRawIntBits(v3.y());
        this.isomorph$v3z = Float.floatToRawIntBits(v3.z());
        this.isomorph$valid = true;
        IsomorphClient.lightmapRenders++;
    }

    @Inject(method = "close", at = @At("HEAD"))
    private void isomorph$onClose(CallbackInfo ci) {
        this.isomorph$valid = false;
    }
}
