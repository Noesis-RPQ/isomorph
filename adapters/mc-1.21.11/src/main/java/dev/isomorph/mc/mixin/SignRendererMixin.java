package dev.isomorph.mc.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.isomorph.mc.IsomorphClient;
import dev.isomorph.mc.IsomorphSignTextAccess;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.AbstractSignRenderer;
import net.minecraft.client.renderer.blockentity.state.SignRenderState;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AbstractSignRenderer.class)
public abstract class SignRendererMixin {
    @Unique private static final Quaternionf Q_P180 = Axis.YP.rotationDegrees(180.0f);

    @Shadow @Final private Font font;
    @Shadow protected abstract Vec3 getTextOffset();
    @Shadow protected abstract void translateSignText(PoseStack poseStack, boolean isFront, Vec3 offset);

    @Inject(method = "submitSignText", at = @At("HEAD"), cancellable = true)
    private void isomorph$fastSubmitSignText(
            SignRenderState state, PoseStack poseStack, SubmitNodeCollector collector, boolean isFront, CallbackInfo ci) {
        if (!IsomorphClient.enabled) {
            return;
        }
        SignText signText = isFront ? state.frontText : state.backText;
        if (signText == null) {
            ci.cancel();
            return;
        }
        if (signText.getClass() != SignText.class) {
            return;
        }
        IsomorphSignTextAccess access = (IsomorphSignTextAccess) (Object) signText;
        FormattedCharSequence[] lines = access.isomorph$cachedRenderMessages(state.isTextFilteringEnabled);
        if (lines == null || lines.length < 4) {
            return;
        }
        int nonEmptyMask = access.isomorph$ensureLineMetrics(this.font, IsomorphClient.fontReloadEpoch, lines);
        if (nonEmptyMask == 0) {
            ci.cancel();
            return;
        }
        poseStack.pushPose();
        this.translateSignText(poseStack, isFront, this.getTextOffset());
        int darkColor = AbstractSignRenderer.getDarkColor(signText);
        int halfHeight = (4 * state.textLineHeight) / 2;
        int color;
        int outlineColor;
        int light;
        if (signText.hasGlowingText()) {
            int textColor = signText.getColor().getTextColor();
            color = textColor;
            boolean drawOutline = (textColor == DyeColor.BLACK.getTextColor() || state.drawOutline);
            outlineColor = drawOutline ? darkColor : 0;
            light = 15728880;
        } else {
            color = darkColor;
            outlineColor = 0;
            light = state.lightCoords;
        }
        float[] xs = access.isomorph$halfNegWidths();
        int lineHeight = state.textLineHeight;
        for (int i = 0; i < 4; i++) {
            if ((nonEmptyMask & (1 << i)) != 0) {
                collector.submitText(
                        poseStack, xs[i], (float) (i * lineHeight - halfHeight),
                        lines[i], false, Font.DisplayMode.POLYGON_OFFSET,
                        light, color, 0, outlineColor);
            }
        }
        poseStack.popPose();
        ci.cancel();
    }

    @WrapOperation(
            method = "translateSignText",
            at = @At(value = "INVOKE", target = "Lcom/mojang/math/Axis;rotationDegrees(F)Lorg/joml/Quaternionf;"))
    private Quaternionf isomorph$cachedSignBackFlip(Axis axis, float deg, Operation<Quaternionf> original) {
        if (IsomorphClient.enabled && axis == Axis.YP && deg == 180.0f) {
            return Q_P180;
        }
        return original.call(axis, deg);
    }
}
