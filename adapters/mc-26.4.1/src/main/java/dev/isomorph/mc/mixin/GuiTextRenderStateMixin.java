package dev.isomorph.mc.mixin;

import dev.isomorph.mc.IsomorphClient;
import dev.isomorph.mc.IsomorphGuiTextAccess;
import dev.isomorph.mc.IsomorphGuiTextCache;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.renderer.state.gui.GuiTextRenderState;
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
    @Shadow @Final private Font font;
    @Shadow @Final private FormattedCharSequence text;
    @Shadow @Final public Matrix3x2fc pose;
    @Shadow @Final private int x;
    @Shadow @Final private int y;
    @Shadow @Final private int color;
    @Shadow @Final private int backgroundColor;
    @Shadow @Final private boolean dropShadow;
    @Shadow @Final private boolean includeEmpty;
    @Shadow @Final public ScreenRectangle scissor;
    @Shadow private Font.PreparedText preparedText;
    @Shadow private ScreenRectangle bounds;

    @Unique private long isomorph$token;

    @Override
    public long isomorph$textToken() {
        return this.isomorph$token;
    }

    @Inject(method = "ensurePrepared", at = @At("HEAD"), cancellable = true)
    private void isomorph$cachedEnsurePrepared(CallbackInfoReturnable<Font.PreparedText> cir) {
        if (this.preparedText != null || !IsomorphClient.enabled) {
            return;
        }
        if (!IsomorphGuiTextCache.lookupOrPrepareGui(
                this.font, this.text, (float) this.x, (float) this.y,
                this.color, this.dropShadow, this.includeEmpty, this.backgroundColor)) {
            return;
        }
        IsomorphGuiTextCache.LookupResult res = IsomorphGuiTextCache.result();
        this.preparedText = res.prepared;
        this.isomorph$token = res.token;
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
