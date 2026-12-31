package dev.isomorph.mc.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.isomorph.mc.IsomorphClient;
import dev.isomorph.mc.IsomorphSignTextAccess;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.AbstractSignRenderer;
import net.minecraft.client.renderer.blockentity.state.SignRenderState;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.entity.SignText;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AbstractSignRenderer.class)
public abstract class AbstractSignRendererMixin<S extends SignRenderState> {
    @Shadow @Final private Font font;

    @Unique private static int[] isomorph$brightColors;
    @Unique private static int[] isomorph$darkColors;

    @Unique
    private static void isomorph$ensureColorTables() {
        if (isomorph$brightColors != null) {
            return;
        }
        DyeColor[] values = DyeColor.values();
        int[] bright = new int[values.length];
        int[] dark = new int[values.length];
        for (int i = 0; i < values.length; i++) {
            DyeColor dc = values[i];
            bright[i] = AbstractSignRenderer.BRIGHT_TEXT_COLORS.pick(dc);
            dark[i] = AbstractSignRenderer.DARK_TEXT_COLORS.pick(dc);
        }
        isomorph$brightColors = bright;
        isomorph$darkColors = dark;
    }

    @Inject(method = "submitSignText", at = @At("HEAD"), cancellable = true)
    private void isomorph$fastSubmitSignText(
            S state, PoseStack poseStack, SubmitNodeCollector collector, SignText signText, CallbackInfo ci) {
        if (!IsomorphClient.enabled || signText == null || signText.getClass() != SignText.class) {
            return;
        }
        IsomorphSignTextAccess access = (IsomorphSignTextAccess) (Object) signText;
        FormattedCharSequence[] lines = access.isomorph$cachedRenderMessages(state.isTextFilteringEnabled);
        if (lines == null || lines.length > 4) {
            return;
        }
        int nonEmptyMask = access.isomorph$ensureLineMetrics(this.font, IsomorphClient.fontReloadEpoch, lines);
        if (nonEmptyMask == 0) {
            ci.cancel();
            return;
        }
        isomorph$ensureColorTables();
        DyeColor dye = signText.getColor();
        int dyeIdx = dye.ordinal();
        int color;
        int outlineColor;
        int light;
        if (signText.hasGlowingText()) {
            color = isomorph$brightColors[dyeIdx];
            light = 15728880;
            if (dye == DyeColor.BLACK) {
                outlineColor = -988212;
            } else {
                outlineColor = state.drawOutline ? isomorph$darkColors[dyeIdx] : 0;
            }
        } else {
            color = isomorph$darkColors[dyeIdx];
            light = state.lightCoords;
            outlineColor = 0;
        }

        int lineHeight = state.textLineHeight;
        int halfHeight = (4 * lineHeight) / 2;
        float[] xs = access.isomorph$halfNegWidths();
        int len = lines.length;
        for (int i = 0; i < len; i++) {
            if ((nonEmptyMask & (1 << i)) != 0) {
                collector.submitText(
                        poseStack, xs[i], (float) (i * lineHeight - halfHeight),
                        lines[i], false, Font.DisplayMode.POLYGON_OFFSET,
                        light, color, 0, outlineColor);
            }
        }
        ci.cancel();
    }
}
