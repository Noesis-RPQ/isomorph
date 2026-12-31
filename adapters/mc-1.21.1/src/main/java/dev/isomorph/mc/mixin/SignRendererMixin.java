package dev.isomorph.mc.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.isomorph.mc.IsomorphClient;
import dev.isomorph.mc.IsomorphSignTextAccess;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.SignRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SignRenderer.class)
public abstract class SignRendererMixin {
    @Unique private static final Quaternionf Q_P180 = Axis.YP.rotationDegrees(180.0f);

    @Shadow @Final private Font font;
    @Shadow abstract Vec3 getTextOffset();
    @Shadow private void translateSignText(PoseStack poseStack, boolean isFront, Vec3 offset) {}
    @Shadow private static boolean isOutlineVisible(BlockPos pos, int textColor) { throw new AssertionError(); }

    @Inject(method = "renderSignText", at = @At("HEAD"), cancellable = true)
    private void isomorph$fastRenderSignText(
            BlockPos pos, SignText signText, PoseStack poseStack, MultiBufferSource buffer,
            int packedLight, int lineHeight, int maxWidth, boolean isFront, CallbackInfo ci) {
        if (!IsomorphClient.enabled || signText == null || signText.getClass() != SignText.class) {
            return;
        }
        IsomorphSignTextAccess access = (IsomorphSignTextAccess) (Object) signText;
        boolean filtered = Minecraft.getInstance().isTextFilteringEnabled();
        FormattedCharSequence[] lines = access.isomorph$cachedRenderMessages(filtered);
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
        int darkColor = SignRenderer.getDarkColor(signText);
        int halfHeight = (4 * lineHeight) / 2;
        int color;
        boolean drawOutline;
        int light;
        if (signText.hasGlowingText()) {
            color = signText.getColor().getTextColor();
            drawOutline = isOutlineVisible(pos, color);
            light = 15728880;
        } else {
            color = darkColor;
            drawOutline = false;
            light = packedLight;
        }
        float[] xs = access.isomorph$halfNegWidths();
        Matrix4f poseMat = poseStack.last().pose();
        for (int i = 0; i < 4; i++) {
            if ((nonEmptyMask & (1 << i)) != 0) {
                float y = (float) (i * lineHeight - halfHeight);
                if (drawOutline) {
                    this.font.drawInBatch8xOutline(lines[i], xs[i], y, color, darkColor, poseMat, buffer, light);
                } else {
                    this.font.drawInBatch(lines[i], xs[i], y, color, false, poseMat, buffer, Font.DisplayMode.POLYGON_OFFSET, 0, light);
                }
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
