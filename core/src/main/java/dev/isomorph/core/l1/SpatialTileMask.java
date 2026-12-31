package dev.isomorph.core.l1;

public final class SpatialTileMask {
    private static final long ROW_BROADCAST = 0x0101_0101_0101_0101L;

    private SpatialTileMask() {}

    public static int tileShift(int screenExtent) {
        return screenExtent <= 8 ? 0 : 29 - Integer.numberOfLeadingZeros(screenExtent - 1);
    }

    public static long rectMask(int minX, int minY, int maxX, int maxY, int shiftX, int shiftY) {
        if (maxX <= minX || maxY <= minY) {
            return 0L;
        }
        return rectMaskUnchecked(minX, minY, maxX - 1, maxY - 1, shiftX, shiftY);
    }

    public static long rectMaskInclusive(int minX, int minY, int maxX, int maxY, int shiftX, int shiftY) {
        if (maxX < minX || maxY < minY) {
            return 0L;
        }
        return rectMaskUnchecked(minX, minY, maxX, maxY, shiftX, shiftY);
    }

    public static boolean mayIntersect(long maskA, long maskB) {
        return (maskA & maskB) != 0L;
    }

    private static long rectMaskUnchecked(
            int minX, int minY, int incMaxX, int incMaxY, int shiftX, int shiftY) {
        int tx0 = clampTile(minX >> shiftX);
        int tx1 = clampTile(incMaxX >> shiftX);
        int ty0 = clampTile(minY >> shiftY);
        int ty1 = clampTile(incMaxY >> shiftY);
        long rowMask = (0xFFL << tx0) & (0xFFL >>> (7 - tx1));
        long yMask = (-1L << (ty0 << 3)) & (-1L >>> ((7 - ty1) << 3));
        return (rowMask * ROW_BROADCAST) & yMask;
    }

    private static int clampTile(int tile) {
        return tile < 0 ? 0 : (tile > 7 ? 7 : tile);
    }
}
