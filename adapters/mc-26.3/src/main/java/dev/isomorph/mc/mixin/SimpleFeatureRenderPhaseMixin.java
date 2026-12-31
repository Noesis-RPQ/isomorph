package dev.isomorph.mc.mixin;

import dev.isomorph.mc.IsomorphPhaseArenaAccess;
import dev.isomorph.mc.IsomorphSubmitArena;
import java.util.Collection;
import net.minecraft.client.renderer.feature.FeatureRendererType;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.feature.TextFeatureRenderer;
import net.minecraft.client.renderer.feature.phase.FeatureRenderPhase;
import net.minecraft.client.renderer.feature.phase.SimpleFeatureRenderPhase;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(SimpleFeatureRenderPhase.class)
public final class SimpleFeatureRenderPhaseMixin implements IsomorphPhaseArenaAccess {
    @Unique private IsomorphSubmitArena isomorph$arena;
    @Unique private boolean isomorph$inSortInto;

    @Override
    public IsomorphSubmitArena isomorph$arena() {
        IsomorphSubmitArena a = this.isomorph$arena;
        if (a == null) {
            a = new IsomorphSubmitArena();
            this.isomorph$arena = a;
        }
        return a;
    }

    @Override
    public IsomorphSubmitArena isomorph$arenaOrNull() {
        return this.isomorph$arena;
    }

    @Inject(method = "isEmpty", at = @At("HEAD"), cancellable = true)
    private void isomorph$arenaNonEmpty(CallbackInfoReturnable<Boolean> cir) {
        IsomorphSubmitArena a = this.isomorph$arena;
        if (a != null && a.hasUnsealedEntries()) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "sortInto", at = @At("HEAD"))
    private void isomorph$beginSortInto(FeatureRenderPhase.Output output, CallbackInfo ci) {
        this.isomorph$inSortInto = true;
    }

    @Inject(
            method = "sortInto",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/feature/phase/SimpleFeatureRenderPhase;clear()V"))
    @SuppressWarnings({"unchecked", "rawtypes"})
    private void isomorph$emitArenaSentinels(FeatureRenderPhase.Output output, CallbackInfo ci) {
        IsomorphSubmitArena a = this.isomorph$arena;
        if (a == null) {
            return;
        }
        if (a.hasUnsealedModels()) {
            a.sealModels();
            output.acceptFeatureGroup((FeatureRendererType) ModelFeatureRenderer.TYPE, (Collection) a.modelSentinelList, false);
        }
        if (a.hasUnsealedTexts()) {
            a.sealTexts();
            output.acceptFeatureGroup((FeatureRendererType) TextFeatureRenderer.TYPE, (Collection) a.textSentinelList, false);
        }
    }

    @Inject(method = "sortInto", at = @At("RETURN"))
    private void isomorph$endSortInto(FeatureRenderPhase.Output output, CallbackInfo ci) {
        this.isomorph$inSortInto = false;
    }

    @Inject(method = "clear", at = @At("HEAD"))
    private void isomorph$clearUnsealedArena(CallbackInfo ci) {
        if (!this.isomorph$inSortInto && this.isomorph$arena != null) {
            this.isomorph$arena.clearAll();
        }
    }
}
