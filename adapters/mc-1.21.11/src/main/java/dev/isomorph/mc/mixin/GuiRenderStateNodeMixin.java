package dev.isomorph.mc.mixin;

import dev.isomorph.core.l1.SpatialTileMask;
import dev.isomorph.mc.IsomorphGuiNodeMask;
import dev.isomorph.mc.IsomorphGuiTileState;
import java.util.List;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.state.GuiElementRenderState;
import net.minecraft.client.gui.render.state.GuiItemRenderState;
import net.minecraft.client.gui.render.state.GuiTextRenderState;
import net.minecraft.client.gui.render.state.pip.PictureInPictureRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "net.minecraft.client.gui.render.state.GuiRenderState$Node")
public final class GuiRenderStateNodeMixin implements IsomorphGuiNodeMask {
    @Shadow public List<GuiElementRenderState> elementStates;
    @Shadow public List<GuiItemRenderState> itemStates;
    @Shadow public List<GuiTextRenderState> textStates;
    @Shadow public List<PictureInPictureRenderState> picturesInPictureStates;

    @Unique private int isomorph$shiftX = -1;
    @Unique private int isomorph$shiftY = -1;
    @Unique private int isomorph$yBandShift = -1;
    @Unique private long isomorph$elemMask;
    @Unique private long isomorph$itemMask;
    @Unique private long isomorph$textMask;
    @Unique private long isomorph$pipMask;
    @Unique private long isomorph$anyMask;
    @Unique private long isomorph$elemYMask;
    @Unique private long isomorph$itemYMask;
    @Unique private long isomorph$textYMask;
    @Unique private long isomorph$pipYMask;
    @Unique private long isomorph$anyYMask;
    @Unique private int isomorph$elemCount;
    @Unique private int isomorph$itemCount;
    @Unique private int isomorph$textCount;
    @Unique private int isomorph$pipCount;

    @Inject(method = "submitGuiElement", at = @At("TAIL"))
    private void isomorph$onSubmitElement(GuiElementRenderState state, CallbackInfo ci) {
        isomorph$record(IsomorphGuiTileState.KIND_ELEMENT, state != null ? state.bounds() : null);
    }

    @Inject(method = "submitItem", at = @At("TAIL"))
    private void isomorph$onSubmitItem(GuiItemRenderState state, CallbackInfo ci) {
        isomorph$record(IsomorphGuiTileState.KIND_ITEM, state != null ? state.bounds() : null);
    }

    @Inject(method = "submitText", at = @At("TAIL"))
    private void isomorph$onSubmitText(GuiTextRenderState state, CallbackInfo ci) {
        isomorph$record(IsomorphGuiTileState.KIND_TEXT, state != null ? state.bounds() : null);
    }

    @Inject(method = "submitPicturesInPictureState", at = @At("TAIL"))
    private void isomorph$onSubmitPip(PictureInPictureRenderState state, CallbackInfo ci) {
        isomorph$record(IsomorphGuiTileState.KIND_PIP, state != null ? state.bounds() : null);
    }

    @Unique
    private void isomorph$record(int kind, ScreenRectangle bounds) {
        int sx = this.isomorph$shiftX;
        int sy = this.isomorph$shiftY;
        int ys = this.isomorph$yBandShift;
        if (sx < 0) {
            sx = IsomorphGuiTileState.currentShiftX;
            sy = IsomorphGuiTileState.currentShiftY;
            ys = IsomorphGuiTileState.currentYBandShift;
            this.isomorph$shiftX = sx;
            this.isomorph$shiftY = sy;
            this.isomorph$yBandShift = ys;
        }
        long m = IsomorphGuiTileState.boundsMask(bounds, sx, sy);
        long ym = IsomorphGuiTileState.yBandMask(bounds, ys);
        this.isomorph$anyMask |= m;
        this.isomorph$anyYMask |= ym;
        switch (kind) {
            case IsomorphGuiTileState.KIND_ELEMENT -> {
                this.isomorph$elemMask |= m;
                this.isomorph$elemYMask |= ym;
                this.isomorph$elemCount++;
            }
            case IsomorphGuiTileState.KIND_ITEM -> {
                this.isomorph$itemMask |= m;
                this.isomorph$itemYMask |= ym;
                this.isomorph$itemCount++;
            }
            case IsomorphGuiTileState.KIND_TEXT -> {
                this.isomorph$textMask |= m;
                this.isomorph$textYMask |= ym;
                this.isomorph$textCount++;
            }
            case IsomorphGuiTileState.KIND_PIP -> {
                this.isomorph$pipMask |= m;
                this.isomorph$pipYMask |= ym;
                this.isomorph$pipCount++;
            }
            default -> {}
        }
    }

    @Override
    public boolean isomorph$anyMayIntersect(long rectMask, long yMask, int shiftX, int shiftY, int yBandShift) {
        int eSz = this.elementStates == null ? 0 : this.elementStates.size();
        int iSz = this.itemStates == null ? 0 : this.itemStates.size();
        int tSz = this.textStates == null ? 0 : this.textStates.size();
        int pSz = this.picturesInPictureStates == null ? 0 : this.picturesInPictureStates.size();
        if ((eSz | iSz | tSz | pSz) == 0) {
            return false;
        }
        if (this.isomorph$shiftX != shiftX || this.isomorph$shiftY != shiftY || this.isomorph$yBandShift != yBandShift) {
            return true;
        }
        if (eSz != this.isomorph$elemCount || iSz != this.isomorph$itemCount
                || tSz != this.isomorph$textCount || pSz != this.isomorph$pipCount) {
            return true;
        }
        return (yMask & this.isomorph$anyYMask) != 0L && SpatialTileMask.mayIntersect(rectMask, this.isomorph$anyMask);
    }

    @Override
    public boolean isomorph$mayIntersect(
            int kind, long rectMask, long yMask, int actualSize, int shiftX, int shiftY, int yBandShift) {
        if (this.isomorph$shiftX != shiftX || this.isomorph$shiftY != shiftY || this.isomorph$yBandShift != yBandShift) {
            return true;
        }
        return switch (kind) {
            case IsomorphGuiTileState.KIND_ELEMENT ->
                    actualSize != this.isomorph$elemCount
                            || ((yMask & this.isomorph$elemYMask) != 0L
                                    && SpatialTileMask.mayIntersect(rectMask, this.isomorph$elemMask));
            case IsomorphGuiTileState.KIND_ITEM ->
                    actualSize != this.isomorph$itemCount
                            || ((yMask & this.isomorph$itemYMask) != 0L
                                    && SpatialTileMask.mayIntersect(rectMask, this.isomorph$itemMask));
            case IsomorphGuiTileState.KIND_TEXT ->
                    actualSize != this.isomorph$textCount
                            || ((yMask & this.isomorph$textYMask) != 0L
                                    && SpatialTileMask.mayIntersect(rectMask, this.isomorph$textMask));
            case IsomorphGuiTileState.KIND_PIP ->
                    actualSize != this.isomorph$pipCount
                            || ((yMask & this.isomorph$pipYMask) != 0L
                                    && SpatialTileMask.mayIntersect(rectMask, this.isomorph$pipMask));
            default -> true;
        };
    }

    @Override public List<GuiElementRenderState> isomorph$elementStates() { return this.elementStates; }
    @Override public List<GuiItemRenderState> isomorph$itemStates() { return this.itemStates; }
    @Override public List<GuiTextRenderState> isomorph$textStates() { return this.textStates; }
    @Override public List<PictureInPictureRenderState> isomorph$pipStates() { return this.picturesInPictureStates; }
}
