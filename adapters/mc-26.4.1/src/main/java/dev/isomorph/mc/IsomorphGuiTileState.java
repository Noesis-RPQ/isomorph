package dev.isomorph.mc;

import dev.isomorph.core.l1.SpatialTileMask;
import net.minecraft.client.gui.navigation.ScreenRectangle;

public final class IsomorphGuiTileState {
    public static final int KIND_ELEMENT = 0;
    public static final int KIND_ITEM = 1;
    public static final int KIND_TEXT = 2;
    public static final int KIND_PIP = 3;

    public static int currentShiftX = 6;
    public static int currentShiftY = 5;
    public static int currentYBandShift = 3;

    private IsomorphGuiTileState() {}

    public static void updateScreenExtent(int guiWidth, int guiHeight) {
        currentShiftX = SpatialTileMask.tileShift(guiWidth);
        currentShiftY = SpatialTileMask.tileShift(guiHeight);
        int h = Math.max(1, guiHeight);
        int s = 0;
        while ((h > (64 << s)) && s < 20) {
            s++;
        }
        currentYBandShift = s;
    }

    public static long yBandMask(ScreenRectangle r, int yBandShift) {
        if (r == null) {
            return 0L;
        }
        int y0 = r.top();
        int y1 = r.bottom();
        if (y1 <= y0 || r.right() <= r.left()) {
            return -1L;
        }
        int b0 = y0 >> yBandShift;
        if (b0 < 0) {
            b0 = 0;
        } else if (b0 > 63) {
            b0 = 63;
        }
        int b1 = (y1 - 1) >> yBandShift;
        if (b1 < 0) {
            b1 = 0;
        } else if (b1 > 63) {
            b1 = 63;
        }
        return (~0L >>> (63 - (b1 - b0))) << b0;
    }

    public static long boundsMask(ScreenRectangle r, int sx, int sy) {
        if (r == null) {
            return 0L;
        }
        int x0 = r.left();
        int y0 = r.top();
        int x1 = r.right();
        int y1 = r.bottom();
        if (x1 <= x0 || y1 <= y0) {
            return -1L;
        }
        return SpatialTileMask.rectMask(x0, y0, x1, y1, sx, sy);
    }
}
