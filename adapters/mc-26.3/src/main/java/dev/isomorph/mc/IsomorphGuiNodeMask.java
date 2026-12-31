package dev.isomorph.mc;

import java.util.List;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import net.minecraft.client.renderer.state.gui.GuiItemRenderState;
import net.minecraft.client.renderer.state.gui.GuiTextRenderState;
import net.minecraft.client.renderer.state.gui.pip.PictureInPictureRenderState;

public interface IsomorphGuiNodeMask {
    boolean isomorph$anyMayIntersect(long rectMask, long yMask, int shiftX, int shiftY, int yBandShift);
    boolean isomorph$mayIntersect(int kind, long rectMask, long yMask, int actualSize, int shiftX, int shiftY, int yBandShift);
    List<GuiElementRenderState> isomorph$elementStates();
    List<GuiItemRenderState> isomorph$itemStates();
    List<GuiTextRenderState> isomorph$textStates();
    List<PictureInPictureRenderState> isomorph$pipStates();
}
