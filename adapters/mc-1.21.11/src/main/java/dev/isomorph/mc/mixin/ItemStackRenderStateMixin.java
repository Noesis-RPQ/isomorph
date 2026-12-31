package dev.isomorph.mc.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.isomorph.mc.IsomorphClient;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ItemStackRenderState.class)
public final class ItemStackRenderStateMixin {
    @Unique
    private static final ItemStackRenderState.LayerRenderState[] ISOMORPH_EMPTY_LAYERS =
            new ItemStackRenderState.LayerRenderState[0];
    @Unique
    private static volatile ItemStackRenderState.LayerRenderState isomorph$sentinel;

    @Shadow private ItemStackRenderState.LayerRenderState[] layers;

    @WrapOperation(
            method = "<init>",
            at = @At(
                    value = "NEW",
                    target = "(Lnet/minecraft/client/renderer/item/ItemStackRenderState;)Lnet/minecraft/client/renderer/item/ItemStackRenderState$LayerRenderState;"))
    private ItemStackRenderState.LayerRenderState isomorph$deferInitialLayer(ItemStackRenderState owner,
            Operation<ItemStackRenderState.LayerRenderState> original) {
        if (IsomorphClient.enabled) {
            ItemStackRenderState.LayerRenderState s = isomorph$sentinel;
            if (s == null) {
                s = original.call(owner);
                isomorph$sentinel = s;
            }
            return s;
        }
        return original.call(owner);
    }

    @Inject(method = "<init>", require = 1, at = @At("TAIL"))
    private void isomorph$assignEmptyLayers(CallbackInfo ci) {
        if (this.layers.length == 1 && this.layers[0] == isomorph$sentinel) {
            this.layers = ISOMORPH_EMPTY_LAYERS;
        }
    }

    @Inject(method = "usesBlockLight", require = 1, at = @At("HEAD"), cancellable = true)
    private void isomorph$guardEmptyUsesBlockLight(CallbackInfoReturnable<Boolean> cir) {
        if (this.layers.length == 0) {
            cir.setReturnValue(false);
        }
    }
}
