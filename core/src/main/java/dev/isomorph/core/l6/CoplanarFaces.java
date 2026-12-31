package dev.isomorph.core.l6;

import java.nio.ByteBuffer;

final class CoplanarFaces {
    private CoplanarFaces() {}

    static int rejectOverlaps(ByteBuffer raw, int p, int[] owners, int[] keys) {
        int rejected = 0;

        for (int axis = 0; axis < 3; axis++) {
            int a = p + axis * 4;
            float plane = raw.getFloat(a);
            if (plane != (int) plane || plane < 0 || plane > 16 || plane != raw.getFloat(a + 64)) continue;
            if (plane == raw.getFloat(a + 32)) {
                rejected += reject(raw, p, 32, 64, axis, (int) plane, owners, keys);
            }
            if (plane == raw.getFloat(a + 96)) {
                rejected += reject(raw, p, 64, 96, axis, (int) plane, owners, keys);
            }
        }
        return rejected;
    }

    private static int reject(ByteBuffer raw, int p, int b, int c, int axis, int plane, int[] owners, int[] keys) {

        int u = (axis + 1) % 3, v = (axis + 2) % 3;
        int x = p + u * 4, y = p + v * 4;
        double x0 = raw.getFloat(x), x1 = raw.getFloat(x + b), x2 = raw.getFloat(x + c);
        double y0 = raw.getFloat(y), y1 = raw.getFloat(y + b), y2 = raw.getFloat(y + c);
        double normal = (x1 - x0) * (y2 - y0) - (x2 - x0) * (y1 - y0);
        int positive = normal > 0 ? 1 : 0;
        int slice = plane - positive;
        if (normal == 0 || slice < 0 || slice >= 16) return 0;
        int first = ((2 * axis + positive) << 12) | (slice << shift(axis));
        int minU = Math.max(0, (int) Math.min(x0, Math.min(x1, x2)));
        int minV = Math.max(0, (int) Math.min(y0, Math.min(y1, y2)));
        int maxU = Math.min(16, (int) Math.ceil(Math.max(x0, Math.max(x1, x2))));
        int maxV = Math.min(16, (int) Math.ceil(Math.max(y0, Math.max(y1, y2))));

        int rejected = 0;
        for (int j = minV; j < maxV; j++) {
            for (int i = minU; i < maxU; i++) {
                int key = first | (i << shift(u)) | (j << shift(v));
                if (owners[key] >= 0) {
                    keys[owners[key]] = -1;
                    rejected++;
                }
                owners[key] = -2;
            }
        }
        return rejected;
    }

    private static int shift(int axis) {
        return axis == 0 ? 0 : axis == 1 ? 8 : 4;
    }
}
