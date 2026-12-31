package dev.isomorph.core.l5;

public final class VoronoiOrderCell {
    public static final float MAX_RADIUS_SQ = 1_000_000.0f;

    private static final double SAFETY_FACTOR_SQ = 0.9025;

    private static final double ULP_SAFETY_MULT = 512.0;

    private VoronoiOrderCell() {}

    public static float computeExactRadiusSq(
            float[] x, float[] y, float[] z, int[] order, int count,
            float cx, float cy, float cz) {
        if (!Float.isFinite(cx) || !Float.isFinite(cy) || !Float.isFinite(cz)) {
            return 0.0f;
        }
        if (count <= 1) {
            return MAX_RADIUS_SQ;
        }

        final double dcx = cx;
        final double dcy = cy;
        final double dcz = cz;

        int a = order[0];
        double ax = x[a];
        double ay = y[a];
        double az = z[a];
        double dax = ax - dcx;
        double day = ay - dcy;
        double daz = az - dcz;
        double distSqA = dax * dax + day * day + daz * daz;
        if (!Double.isFinite(distSqA)) {
            return 0.0f;
        }

        double minRSq = Double.POSITIVE_INFINITY;
        for (int k = 1; k < count; k++) {
            int b = order[k];
            double bx = x[b];
            double by = y[b];
            double bz = z[b];
            double dbx = bx - dcx;
            double dby = by - dcy;
            double dbz = bz - dcz;
            double distSqB = dbx * dbx + dby * dby + dbz * dbz;
            if (!Double.isFinite(distSqB)) {
                return 0.0f;
            }

            double dx = bx - ax;
            double dy = by - ay;
            double dz = bz - az;
            double abSq = dx * dx + dy * dy + dz * dz;
            if (abSq > 0.0) {

                double diff = -(dx * (dax + dbx) + dy * (day + dby) + dz * (daz + dbz));
                if (!(diff > ULP_SAFETY_MULT * Math.ulp(distSqA))) {
                    return 0.0f;
                }
                double rSq = (diff * diff) / (4.0 * abSq);
                if (rSq < minRSq) {
                    minRSq = rSq;
                }
            }

            ax = bx;
            ay = by;
            az = bz;
            dax = dbx;
            day = dby;
            daz = dbz;
            distSqA = distSqB;
        }
        return finalizeRadiusSq(minRSq);
    }

    public static float computeExactRadiusSqPacked(
            float[] xyz, int[] order, int count,
            float cx, float cy, float cz) {
        if (!Float.isFinite(cx) || !Float.isFinite(cy) || !Float.isFinite(cz)) {
            return 0.0f;
        }
        if (count <= 1) {
            return MAX_RADIUS_SQ;
        }

        final double dcx = cx;
        final double dcy = cy;
        final double dcz = cz;

        int a3 = order[0] * 3;
        double ax = xyz[a3];
        double ay = xyz[a3 + 1];
        double az = xyz[a3 + 2];
        double dax = ax - dcx;
        double day = ay - dcy;
        double daz = az - dcz;
        double distSqA = dax * dax + day * day + daz * daz;
        if (!Double.isFinite(distSqA)) {
            return 0.0f;
        }

        double minRSq = Double.POSITIVE_INFINITY;
        for (int k = 1; k < count; k++) {
            int b3 = order[k] * 3;
            double bx = xyz[b3];
            double by = xyz[b3 + 1];
            double bz = xyz[b3 + 2];
            double dbx = bx - dcx;
            double dby = by - dcy;
            double dbz = bz - dcz;
            double distSqB = dbx * dbx + dby * dby + dbz * dbz;
            if (!Double.isFinite(distSqB)) {
                return 0.0f;
            }

            double dx = bx - ax;
            double dy = by - ay;
            double dz = bz - az;
            double abSq = dx * dx + dy * dy + dz * dz;
            if (abSq > 0.0) {
                double diff = -(dx * (dax + dbx) + dy * (day + dby) + dz * (daz + dbz));
                if (!(diff > ULP_SAFETY_MULT * Math.ulp(distSqA))) {
                    return 0.0f;
                }
                double rSq = (diff * diff) / (4.0 * abSq);
                if (rSq < minRSq) {
                    minRSq = rSq;
                }
            }

            ax = bx;
            ay = by;
            az = bz;
            dax = dbx;
            day = dby;
            daz = dbz;
            distSqA = distSqB;
        }
        return finalizeRadiusSq(minRSq);
    }

    public static boolean isInsideCell(
            float cx0, float cy0, float cz0, float radiusSq,
            float cx, float cy, float cz) {
        if (!(radiusSq > 0.0f)) {
            return false;
        }
        double dx = (double) cx - (double) cx0;
        double dy = (double) cy - (double) cy0;
        double dz = (double) cz - (double) cz0;
        double moveSq = dx * dx + dy * dy + dz * dz;
        return moveSq < (double) radiusSq;
    }

    private static float finalizeRadiusSq(double minRSq) {
        if (Double.isInfinite(minRSq)) {
            return MAX_RADIUS_SQ;
        }
        if (!(minRSq > 0.0)) {
            return 0.0f;
        }
        double safe = minRSq * SAFETY_FACTOR_SQ;
        if (!(safe >= (double) Float.MIN_NORMAL)) {
            return 0.0f;
        }
        if (safe >= (double) MAX_RADIUS_SQ) {
            return MAX_RADIUS_SQ;
        }
        return (float) safe;
    }
}
