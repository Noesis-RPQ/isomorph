package dev.isomorph.mc.mixin;

import dev.isomorph.mc.IsomorphClient;
import dev.isomorph.mc.IsomorphGuiTextAccess;
import dev.isomorph.mc.IsomorphGuiTextCache;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.state.GuiTextRenderState;
import net.minecraft.util.FormattedCharSequence;
import org.joml.Matrix3x2fc;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(GuiTextRenderState.class)
public final class GuiTextRenderStateMixin implements IsomorphGuiTextAccess {
    @Shadow @Final public Font font;
    @Shadow @Final public FormattedCharSequence text;
    @Shadow @Final public Matrix3x2fc pose;
    @Shadow @Final public int x;
    @Shadow @Final public int y;
    @Shadow @Final public int color;
    @Shadow @Final public int backgroundColor;
    @Shadow @Final public boolean dropShadow;
    @Shadow @Final boolean includeEmpty;
    @Shadow @Final public ScreenRectangle scissor;
    @Shadow private Font.PreparedText preparedText;
    @Shadow private ScreenRectangle bounds;

    @Unique private long isomorph$textToken;

    @Override
    public long isomorph$textToken() {
        return this.isomorph$textToken;
    }

    @Override
    public boolean isomorph$includeEmpty() {
        return this.includeEmpty;
    }

    @Inject(method = "ensurePrepared", at = @At("HEAD"), cancellable = true)
    private void isomorph$cachedPrepareText(CallbackInfoReturnable<Font.PreparedText> cir) {
        if (this.preparedText != null || !IsomorphClient.enabled
                || Thread.currentThread() != IsomorphClient.renderThread) {
            return;
        }
        if (!IsomorphGuiTextCache.lookupOrPrepareGui(
                this.font, this.text, this.x, this.y,
                this.color, this.backgroundColor, this.dropShadow, this.includeEmpty)) {
            return;
        }
        IsomorphGuiTextCache.LookupResult res = IsomorphGuiTextCache.RESULT;
        this.preparedText = res.prepared;
        this.isomorph$textToken = res.token;
        ScreenRectangle raw = res.rawBounds;
        if (raw != null) {
            Matrix3x2fc p = this.pose;
            ScreenRectangle transformed = (p.m00() == 1.0f && p.m01() == 0.0f
                    && p.m10() == 0.0f && p.m11() == 1.0f
                    && p.m20() == 0.0f && p.m21() == 0.0f)
                    ? raw
                    : raw.transformMaxBounds(p);
            this.bounds = this.scissor != null ? this.scissor.intersection(transformed) : transformed;
        }
        cir.setReturnValue(this.preparedText);
    }
}
