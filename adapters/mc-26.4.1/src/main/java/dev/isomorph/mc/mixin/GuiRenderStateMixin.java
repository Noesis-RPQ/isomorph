package dev.isomorph.mc.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.platform.Window;
import dev.isomorph.mc.IsomorphClient;
import dev.isomorph.mc.IsomorphGuiNodeMask;
import dev.isomorph.mc.IsomorphGuiTileState;
import java.util.ArrayList;
import java.util.List;
import java.util.RandomAccess;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import net.minecraft.client.renderer.state.gui.GuiItemRenderState;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import net.minecraft.client.renderer.state.gui.GuiTextRenderState;
import net.minecraft.client.renderer.state.gui.ScreenArea;
import net.minecraft.client.renderer.state.gui.pip.PictureInPictureRenderState;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GuiRenderState.class)
public final class GuiRenderStateMixin {
    @Unique private int isomorph$shiftX = 6;
    @Unique private int isomorph$shiftY = 5;
    @Unique private int isomorph$yBandShift = 3;
    @Unique private IsomorphGuiNodeMask isomorph$probeNode;
    @Unique private IsomorphGuiNodeMask isomorph$skipNode;
    @Unique private int isomorph$probeKind = -1;
    @Unique private ScreenRectangle isomorph$cachedBounds;
    @Unique private long isomorph$cachedMask;
    @Unique private long isomorph$cachedYMask;

    @Inject(method = "reset", at = @At("HEAD"))
    private void isomorph$onReset(CallbackInfo ci) {
        Minecraft mc = Minecraft.getInstance();
        if (mc != null) {
            Window win = mc.getWindow();
            if (win != null) {
                IsomorphGuiTileState.updateScreenExtent(win.getGuiScaledWidth(), win.getGuiScaledHeight());
            }
        }
        this.isomorph$shiftX = IsomorphGuiTileState.currentShiftX;
        this.isomorph$shiftY = IsomorphGuiTileState.currentShiftY;
        this.isomorph$yBandShift = IsomorphGuiTileState.currentYBandShift;
        this.isomorph$probeNode = null;
        this.isomorph$skipNode = null;
        this.isomorph$probeKind = -1;
        this.isomorph$cachedBounds = null;
    }

    @WrapOperation(
            method = "navigateToAboveHighestElementWithIntersectingBounds",
            at = @At(
                    value = "FIELD",
                    target = "Lnet/minecraft/client/renderer/state/gui/GuiRenderState$Node;elementStates:Ljava/util/List;",
                    opcode = Opcodes.GETFIELD))
    private List<GuiElementRenderState> isomorph$trackElemNode(
            @Coerce Object node, Operation<List<GuiElementRenderState>> original) {
        IsomorphGuiNodeMask nm = (IsomorphGuiNodeMask) node;
        this.isomorph$skipNode = null;
        this.isomorph$probeNode = nm;
        this.isomorph$probeKind = IsomorphGuiTileState.KIND_ELEMENT;
        return nm.isomorph$elementStates();
    }

    @WrapOperation(
            method = "navigateToAboveHighestElementWithIntersectingBounds",
            at = @At(
                    value = "FIELD",
                    target = "Lnet/minecraft/client/renderer/state/gui/GuiRenderState$Node;itemStates:Ljava/util/List;",
                    opcode = Opcodes.GETFIELD))
    private List<GuiItemRenderState> isomorph$trackItemNode(
            @Coerce Object node, Operation<List<GuiItemRenderState>> original) {
        IsomorphGuiNodeMask nm = (IsomorphGuiNodeMask) node;
        if (nm == this.isomorph$skipNode) {
            this.isomorph$probeNode = null;
            return null;
        }
        this.isomorph$probeNode = nm;
        this.isomorph$probeKind = IsomorphGuiTileState.KIND_ITEM;
        return nm.isomorph$itemStates();
    }

    @WrapOperation(
            method = "navigateToAboveHighestElementWithIntersectingBounds",
            at = @At(
                    value = "FIELD",
                    target = "Lnet/minecraft/client/renderer/state/gui/GuiRenderState$Node;textStates:Ljava/util/List;",
                    opcode = Opcodes.GETFIELD))
    private List<GuiTextRenderState> isomorph$trackTextNode(
            @Coerce Object node, Operation<List<GuiTextRenderState>> original) {
        IsomorphGuiNodeMask nm = (IsomorphGuiNodeMask) node;
        if (nm == this.isomorph$skipNode) {
            this.isomorph$probeNode = null;
            return null;
        }
        this.isomorph$probeNode = nm;
        this.isomorph$probeKind = IsomorphGuiTileState.KIND_TEXT;
        return nm.isomorph$textStates();
    }

    @WrapOperation(
            method = "navigateToAboveHighestElementWithIntersectingBounds",
            at = @At(
                    value = "FIELD",
                    target = "Lnet/minecraft/client/renderer/state/gui/GuiRenderState$Node;picturesInPictureStates:Ljava/util/List;",
                    opcode = Opcodes.GETFIELD))
    private List<PictureInPictureRenderState> isomorph$trackPipNode(
            @Coerce Object node, Operation<List<PictureInPictureRenderState>> original) {
        IsomorphGuiNodeMask nm = (IsomorphGuiNodeMask) node;
        if (nm == this.isomorph$skipNode) {
            this.isomorph$probeNode = null;
            return null;
        }
        this.isomorph$probeNode = nm;
        this.isomorph$probeKind = IsomorphGuiTileState.KIND_PIP;
        return nm.isomorph$pipStates();
    }

    @WrapOperation(
            method = "navigateToAboveHighestElementWithIntersectingBounds",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/state/gui/GuiRenderState;hasIntersection(Lnet/minecraft/client/gui/navigation/ScreenRectangle;Ljava/util/List;)Z"))
    private boolean isomorph$wrapHasIntersection(
            GuiRenderState self,
            ScreenRectangle bounds,
            List<? extends ScreenArea> list,
            Operation<Boolean> original) {
        IsomorphGuiNodeMask node = this.isomorph$probeNode;
        int kind = this.isomorph$probeKind;
        this.isomorph$probeNode = null;
        if (!IsomorphClient.enabled) {
            return original.call(self, bounds, list);
        }
        long rectMask = 0L;
        long yMask = 0L;
        boolean hasMask = false;
        if (node != null && bounds != null && kind == IsomorphGuiTileState.KIND_ELEMENT) {
            if (this.isomorph$cachedBounds == bounds) {
                rectMask = this.isomorph$cachedMask;
                yMask = this.isomorph$cachedYMask;
            } else {
                rectMask = IsomorphGuiTileState.boundsMask(bounds, this.isomorph$shiftX, this.isomorph$shiftY);
                yMask = IsomorphGuiTileState.yBandMask(bounds, this.isomorph$yBandShift);
                this.isomorph$cachedBounds = bounds;
                this.isomorph$cachedMask = rectMask;
                this.isomorph$cachedYMask = yMask;
            }
            hasMask = true;
            if (!node.isomorph$anyMayIntersect(
                    rectMask, yMask, this.isomorph$shiftX, this.isomorph$shiftY, this.isomorph$yBandShift)) {
                this.isomorph$skipNode = node;
                IsomorphClient.guiTileRejects++;
                return false;
            }
        }
        if (list == null) {
            return false;
        }
        int sz = list.size();
        if (sz == 0) {
            return false;
        }
        if (node != null && bounds != null) {
            if (!hasMask) {
                if (this.isomorph$cachedBounds == bounds) {
                    rectMask = this.isomorph$cachedMask;
                    yMask = this.isomorph$cachedYMask;
                } else {
                    rectMask = IsomorphGuiTileState.boundsMask(bounds, this.isomorph$shiftX, this.isomorph$shiftY);
                    yMask = IsomorphGuiTileState.yBandMask(bounds, this.isomorph$yBandShift);
                    this.isomorph$cachedBounds = bounds;
                    this.isomorph$cachedMask = rectMask;
                    this.isomorph$cachedYMask = yMask;
                }
            }
            if (!node.isomorph$mayIntersect(
                    kind, rectMask, yMask, sz, this.isomorph$shiftX, this.isomorph$shiftY, this.isomorph$yBandShift)) {
                IsomorphClient.guiTileRejects++;
                return false;
            }
        }

        if (bounds != null && (list.getClass() == ArrayList.class || (list instanceof RandomAccess && sz <= 32))) {
            int bL = bounds.left();
            int bT = bounds.top();
            int bR = bounds.right();
            int bB = bounds.bottom();
            for (int i = sz - 1; i >= 0; i--) {
                ScreenRectangle b = list.get(i).bounds();
                if (b != null && b.left() < bR && b.right() > bL && b.top() < bB && b.bottom() > bT) {
                    return true;
                }
            }
            return false;
        }
        return original.call(self, bounds, list);
    }
}
