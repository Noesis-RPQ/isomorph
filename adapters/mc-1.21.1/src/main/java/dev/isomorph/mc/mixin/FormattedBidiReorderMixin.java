package dev.isomorph.mc.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.isomorph.mc.IsomorphBidiCache;
import net.minecraft.client.resources.language.ClientLanguage;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.util.FormattedCharSequence;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ClientLanguage.class)
public final class FormattedBidiReorderMixin {
    @WrapOperation(
            method = "getVisualOrder",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/resources/language/FormattedBidiReorder;reorder(Lnet/minecraft/network/chat/FormattedText;Z)Lnet/minecraft/util/FormattedCharSequence;"))
    private FormattedCharSequence isomorph$cachedReorder(
            FormattedText text, boolean defaultRightToLeft, Operation<FormattedCharSequence> original) {
        return IsomorphBidiCache.reorder(text, defaultRightToLeft, original);
    }
}
