package dev.isomorph.mc.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.isomorph.mc.IsomorphClient;
import dev.isomorph.mc.IsomorphTextFastPath;
import java.util.function.Function;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.font.FontSet;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = Font.class, priority = 1500)
public abstract class FontMixin {
    @Unique private static final Matrix4f ISOMORPH_SCRATCH_POSE = new Matrix4f();

    @Shadow @Final private Function<ResourceLocation, FontSet> fonts;
    @Shadow @Final boolean filterFishyGlyphs;
    @Shadow abstract FontSet getFontSet(ResourceLocation fontLocation);

    @WrapOperation(
            method = {
                "drawInternal(Ljava/lang/String;FFIZLorg/joml/Matrix4f;Lnet/minecraft/client/renderer/MultiBufferSource;Lnet/minecraft/client/gui/Font$DisplayMode;IIZ)I",
                "drawInternal(Lnet/minecraft/util/FormattedCharSequence;FFIZLorg/joml/Matrix4f;Lnet/minecraft/client/renderer/MultiBufferSource;Lnet/minecraft/client/gui/Font$DisplayMode;II)I"
            },
            at = @At(value = "NEW", target = "(Lorg/joml/Matrix4fc;)Lorg/joml/Matrix4f;"))
    private Matrix4f isomorph$reuseDrawInternalMatrix(Matrix4fc src, Operation<Matrix4f> original) {
        if (IsomorphClient.enabled && Thread.currentThread() == IsomorphClient.renderThread) {
            return ISOMORPH_SCRATCH_POSE.set(src);
        }
        return original.call(src);
    }

    @Inject(
            method = "renderText(Ljava/lang/String;FFIZLorg/joml/Matrix4f;Lnet/minecraft/client/renderer/MultiBufferSource;Lnet/minecraft/client/gui/Font$DisplayMode;II)F",
            at = @At("HEAD"),
            cancellable = true)
    private void isomorph$fastAsciiRenderText(
            String text, float x, float y, int color, boolean dropShadow, Matrix4f pose,
            MultiBufferSource bufferSource, Font.DisplayMode mode, int bgColor, int packedLight,
            CallbackInfoReturnable<Float> cir) {
        if (!IsomorphClient.enabled) {
            return;
        }
        float endX = IsomorphTextFastPath.tryRenderAsciiString(
                this.getFontSet(Style.DEFAULT_FONT), this.filterFishyGlyphs, text,
                x, y, color, dropShadow, pose, bufferSource, mode, bgColor, packedLight);
        if (!Float.isNaN(endX)) {
            cir.setReturnValue(endX);
        }
    }

    @Inject(
            method = "renderText(Lnet/minecraft/util/FormattedCharSequence;FFIZLorg/joml/Matrix4f;Lnet/minecraft/client/renderer/MultiBufferSource;Lnet/minecraft/client/gui/Font$DisplayMode;II)F",
            at = @At("HEAD"),
            cancellable = true)
    private void isomorph$fastSeqRenderText(
            FormattedCharSequence text, float x, float y, int color, boolean dropShadow, Matrix4f pose,
            MultiBufferSource bufferSource, Font.DisplayMode mode, int bgColor, int packedLight,
            CallbackInfoReturnable<Float> cir) {
        if (!IsomorphClient.enabled) {
            return;
        }
        float endX = IsomorphTextFastPath.tryRenderSequence(
                (Font) (Object) this, this.fonts, this.filterFishyGlyphs, text,
                x, y, color, dropShadow, pose, bufferSource, mode, bgColor, packedLight);
        if (!Float.isNaN(endX)) {
            cir.setReturnValue(endX);
        }
    }
}
