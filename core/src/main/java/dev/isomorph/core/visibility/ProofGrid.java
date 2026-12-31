package dev.isomorph.core.visibility;

import dev.isomorph.core.l0.SimdCaps;
import dev.isomorph.core.l5.SimdFrustum;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.nio.ByteOrder;
import java.util.Arrays;
import jdk.incubator.vector.FloatVector;
import jdk.incubator.vector.VectorMask;
import jdk.incubator.vector.VectorOperators;
import jdk.incubator.vector.VectorShuffle;
import jdk.incubator.vector.VectorSpecies;

public final class ProofGrid {
    private static final float NEAR_W_EPS = 1e-4f;
    private static final float EDGE_EPS = 0.02f;
    private static final float DEPTH_EPS = 2e-4f;
    private static final float BOX_HALF_PAD = 1.000001f;

    private final int width;
    private static final int SIMD_MIN_BATCH = 16384;

    private final int height;
    private final int maxXIdx;
    private final int maxYIdx;
    private final float fWidth;
    private final float fHeight;
    private final float halfW;
    private final float halfH;
    private final float fMaxX;
    private final float fMaxY;
    private final int maxLevel;
    private final int baseLen;

    private final float[] mipData;
    private final int[] mipOffsets;
    private final int[] mipWidths;
    private final int[] mipHeights;
    private final int[] mipWidthShifts;

    final int[] scratchX0;
    final int[] scratchX1;
    final int[] scratchY0;
    final int[] scratchY1;
    final float[] scratchFx0;
    final float[] scratchFx1;
    final float[] scratchFy0;
    final float[] scratchFy1;
    final float[] scratchTestZ;

    private final float[] vp = new float[16];
    private float absM0, absM4, absM8;
    private float absM1, absM5, absM9;
    private float absM3, absM7, absM11;
    private float sumAbsX, sumAbsY, sumAbsW;
    private float zSlopeK, resAbsZ;
    private float absResZ0, absResZ1, absResZ2;
    private float gridMinDepth = 1.0f;
    private float ndcDepthThreshLo = 1.0f;
    private float zMapScale = 0.5f;
    private float zMapBias = 0.5f;
    private boolean zeroToOneDepth;
    private boolean pyramidBuilt;
    private boolean forceScalarRaster;

    private final int[] lastVpBits = new int[16];
    private boolean lastZeroToOne;
    private boolean hasValidCache;

    private static final VarHandle LONG_LE_VIEW =
            MethodHandles.byteArrayViewVarHandle(long[].class, ByteOrder.LITTLE_ENDIAN);
    private static final VarHandle INT_LE_VIEW =
            MethodHandles.byteArrayViewVarHandle(int[].class, ByteOrder.LITTLE_ENDIAN);
    private static final long[] MASK8_TO_BYTES8 = new long[256];

    static {
        for (int m = 0; m < 256; m++) {
            long v = 0L;
            for (int b = 0; b < 8; b++) {
                if (((m >>> b) & 1) != 0) {
                    v |= 1L << (b << 3);
                }
            }
            MASK8_TO_BYTES8[m] = v;
        }
    }

    public ProofGrid(int width, int height) {
        if (!SimdCaps.isPowerOfTwo(width) || !SimdCaps.isPowerOfTwo(height)
                || width < 16 || height < 16 || width > 1024 || height > 1024) {
            throw new IllegalArgumentException("Dimensions must be power-of-two in [16, 1024]");
        }
        this.width = width;
        this.height = height;
        this.maxXIdx = width - 1;
        this.maxYIdx = height - 1;
        this.fWidth = (float) width;
        this.fHeight = (float) height;
        this.halfW = width * 0.5f;
        this.halfH = height * 0.5f;
        this.fMaxX = (float) (width - 1);
        this.fMaxY = (float) (height - 1);
        this.baseLen = width * height;

        int levels = 1 + Math.max(Integer.numberOfTrailingZeros(width), Integer.numberOfTrailingZeros(height));
        this.maxLevel = levels - 1;
        this.mipOffsets = new int[levels];
        this.mipWidths = new int[levels];
        this.mipHeights = new int[levels];
        this.mipWidthShifts = new int[levels];

        int total = 0;
        int w = width, h = height;
        for (int l = 0; l < levels; l++) {
            mipOffsets[l] = total;
            mipWidths[l] = w;
            mipHeights[l] = h;
            mipWidthShifts[l] = Integer.numberOfTrailingZeros(w);
            total += w * h;
            w = Math.max(1, w >>> 1);
            h = Math.max(1, h >>> 1);
        }
        this.mipData = new float[total];

        int lanes = Math.max(1, SimdCaps.FLOAT_LANES);
        this.scratchX0 = new int[lanes];
        this.scratchX1 = new int[lanes];
        this.scratchY0 = new int[lanes];
        this.scratchY1 = new int[lanes];
        this.scratchFx0 = new float[lanes];
        this.scratchFx1 = new float[lanes];
        this.scratchFy0 = new float[lanes];
        this.scratchFy1 = new float[lanes];
        this.scratchTestZ = new float[lanes];
    }

    public int width() { return width; }
    public int height() { return height; }
    public int levels() { return mipOffsets.length; }

    public void beginFrame(float[] viewProj, boolean zeroToOneDepth) {
        if (viewProj.length < 16) {
            throw new IllegalArgumentException("Expected 16 floats for viewProj");
        }
        System.arraycopy(viewProj, 0, this.vp, 0, 16);
        this.absM0 = Math.abs(viewProj[0]);
        this.absM4 = Math.abs(viewProj[4]);
        this.absM8 = Math.abs(viewProj[8]);
        this.absM1 = Math.abs(viewProj[1]);
        this.absM5 = Math.abs(viewProj[5]);
        this.absM9 = Math.abs(viewProj[9]);
        this.absM3 = Math.abs(viewProj[3]);
        this.absM7 = Math.abs(viewProj[7]);
        this.absM11 = Math.abs(viewProj[11]);

        this.sumAbsX = this.absM0 + this.absM4 + this.absM8;
        this.sumAbsY = this.absM1 + this.absM5 + this.absM9;
        this.sumAbsW = this.absM3 + this.absM7 + this.absM11;

        float wNormSq = viewProj[3] * viewProj[3] + viewProj[7] * viewProj[7] + viewProj[11] * viewProj[11];
        float k = wNormSq > 1e-12f
                ? (viewProj[2] * viewProj[3] + viewProj[6] * viewProj[7] + viewProj[10] * viewProj[11]) / wNormSq
                : 0.0f;
        this.zSlopeK = k;
        this.absResZ0 = Math.abs(viewProj[2] - k * viewProj[3]);
        this.absResZ1 = Math.abs(viewProj[6] - k * viewProj[7]);
        this.absResZ2 = Math.abs(viewProj[10] - k * viewProj[11]);
        this.resAbsZ = this.absResZ0 + this.absResZ1 + this.absResZ2;

        this.zeroToOneDepth = zeroToOneDepth;
        this.zMapScale = zeroToOneDepth ? 1.0f : 0.5f;
        this.zMapBias = zeroToOneDepth ? 0.0f : 0.5f;
        Arrays.fill(mipData, 0, baseLen, 1.0f);
        this.gridMinDepth = 1.0f;
        this.pyramidBuilt = false;
        this.hasValidCache = false;
    }

    public void rasterizeQuad(
            float x0, float y0, float z0,
            float x1, float y1, float z1,
            float x2, float y2, float z2,
            float x3, float y3, float z3) {
        rasterizeQuadInternal(x0, y0, z0, x1, y1, z1, x2, y2, z2, x3, y3, z3, false, !forceScalarRaster);
    }

    public void rasterizeQuadScalar(
            float x0, float y0, float z0,
            float x1, float y1, float z1,
            float x2, float y2, float z2,
            float x3, float y3, float z3) {
        rasterizeQuadInternal(x0, y0, z0, x1, y1, z1, x2, y2, z2, x3, y3, z3, false, false);
    }

    public void setForceScalarRasterForTest(boolean forceScalar) {
        this.forceScalarRaster = forceScalar;
    }

    private void rasterizeQuadInternal(
            float x0, float y0, float z0,
            float x1, float y1, float z1,
            float x2, float y2, float z2,
            float x3, float y3, float z3,
            boolean cullBackface,
            boolean useFastPath) {
        float[] m = vp;
        float w0 = m[3] * x0 + m[7] * y0 + m[11] * z0 + m[15];
        float w1 = m[3] * x1 + m[7] * y1 + m[11] * z1 + m[15];
        float w2 = m[3] * x2 + m[7] * y2 + m[11] * z2 + m[15];
        float w3 = m[3] * x3 + m[7] * y3 + m[11] * z3 + m[15];
        if (w0 <= NEAR_W_EPS || w1 <= NEAR_W_EPS || w2 <= NEAR_W_EPS || w3 <= NEAR_W_EPS) {
            return;
        }

        float invW0 = 1.0f / w0, invW1 = 1.0f / w1, invW2 = 1.0f / w2, invW3 = 1.0f / w3;
        float hw = this.halfW, hh = this.halfH;

        float sx0 = ((m[0] * x0 + m[4] * y0 + m[8] * z0 + m[12]) * invW0 + 1.0f) * hw;
        float sy0 = ((m[1] * x0 + m[5] * y0 + m[9] * z0 + m[13]) * invW0 + 1.0f) * hh;
        float sz0 = mapDepth((m[2] * x0 + m[6] * y0 + m[10] * z0 + m[14]) * invW0);

        float sx1 = ((m[0] * x1 + m[4] * y1 + m[8] * z1 + m[12]) * invW1 + 1.0f) * hw;
        float sy1 = ((m[1] * x1 + m[5] * y1 + m[9] * z1 + m[13]) * invW1 + 1.0f) * hh;
        float sz1 = mapDepth((m[2] * x1 + m[6] * y1 + m[10] * z1 + m[14]) * invW1);

        float sx2 = ((m[0] * x2 + m[4] * y2 + m[8] * z2 + m[12]) * invW2 + 1.0f) * hw;
        float sy2 = ((m[1] * x2 + m[5] * y2 + m[9] * z2 + m[13]) * invW2 + 1.0f) * hh;
        float sz2 = mapDepth((m[2] * x2 + m[6] * y2 + m[10] * z2 + m[14]) * invW2);

        float sx3 = ((m[0] * x3 + m[4] * y3 + m[8] * z3 + m[12]) * invW3 + 1.0f) * hw;
        float sy3 = ((m[1] * x3 + m[5] * y3 + m[9] * z3 + m[13]) * invW3 + 1.0f) * hh;
        float sz3 = mapDepth((m[2] * x3 + m[6] * y3 + m[10] * z3 + m[14]) * invW3);

        float area2 = (sx1 - sx0) * (sy2 - sy0) - (sy1 - sy0) * (sx2 - sx0);
        if (cullBackface) {
            if (area2 <= 1e-5f) return;
        } else {
            if (Math.abs(area2) < 1e-5f) return;
            if (area2 < 0.0f) {
                float tx = sx1; sx1 = sx3; sx3 = tx;
                float ty = sy1; sy1 = sy3; sy3 = ty;
                float tz = sz1; sz1 = sz3; sz3 = tz;
                area2 = -area2;
            }
        }

        if (cross(sx1 - sx0, sy1 - sy0, sx2 - sx1, sy2 - sy1) <= 0.0f
                || cross(sx2 - sx1, sy2 - sy1, sx3 - sx2, sy3 - sy2) <= 0.0f
                || cross(sx3 - sx2, sy3 - sy2, sx0 - sx3, sy0 - sy3) <= 0.0f
                || cross(sx0 - sx3, sy0 - sy3, sx1 - sx0, sy1 - sy0) <= 0.0f) {
            return;
        }

        float fMinX = Math.min(Math.min(sx0, sx1), Math.min(sx2, sx3));
        float fMaxX = Math.max(Math.max(sx0, sx1), Math.max(sx2, sx3));
        float fMinY = Math.min(Math.min(sy0, sy1), Math.min(sy2, sy3));
        float fMaxY = Math.max(Math.max(sy0, sy1), Math.max(sy2, sy3));
        if (fMaxX <= 0.0f || fMinX >= fWidth || fMaxY <= 0.0f || fMinY >= fHeight) {
            return;
        }

        int minPx = Math.max(0, (int) Math.floor(fMinX));
        int maxPx = Math.min(width - 1, (int) Math.ceil(fMaxX) - 1);
        int minPy = Math.max(0, (int) Math.floor(fMinY));
        int maxPy = Math.min(height - 1, (int) Math.ceil(fMaxY) - 1);
        if (minPx > maxPx || minPy > maxPy) {
            return;
        }

        float invArea = 1.0f / area2;
        float dzdx = ((sz1 - sz0) * (sy2 - sy0) - (sz2 - sz0) * (sy1 - sy0)) * invArea;
        float dzdy = ((sx1 - sx0) * (sz2 - sz0) - (sx2 - sx0) * (sz1 - sz0)) * invArea;

        float zxOff = dzdx > 0.0f ? 1.0f : 0.0f;
        float zyOff = dzdy > 0.0f ? 1.0f : 0.0f;
        float zConst = sz0 - dzdx * sx0 - dzdy * sy0 + dzdx * zxOff + dzdy * zyOff + DEPTH_EPS;
        float quadMaxZ = Math.min(1.0f, Math.max(Math.max(sz0, sz1), Math.max(sz2, sz3)) + DEPTH_EPS);

        float n0x = -(sy1 - sy0), n0y = (sx1 - sx0);
        float n1x = -(sy2 - sy1), n1y = (sx2 - sx1);
        float n2x = -(sy3 - sy2), n2y = (sx3 - sx2);
        float n3x = -(sy0 - sy3), n3y = (sx0 - sx3);

        float c0 = n0x * ((n0x < 0.0f ? 1.0f : 0.0f) - sx0) + n0y * ((n0y < 0.0f ? 1.0f : 0.0f) - sy0)
                - EDGE_EPS * (Math.abs(n0x) + Math.abs(n0y));
        float c1 = n1x * ((n1x < 0.0f ? 1.0f : 0.0f) - sx1) + n1y * ((n1y < 0.0f ? 1.0f : 0.0f) - sy1)
                - EDGE_EPS * (Math.abs(n1x) + Math.abs(n1y));
        float c2 = n2x * ((n2x < 0.0f ? 1.0f : 0.0f) - sx2) + n2y * ((n2y < 0.0f ? 1.0f : 0.0f) - sy2)
                - EDGE_EPS * (Math.abs(n2x) + Math.abs(n2y));
        float c3 = n3x * ((n3x < 0.0f ? 1.0f : 0.0f) - sx3) + n3y * ((n3y < 0.0f ? 1.0f : 0.0f) - sy3)
                - EDGE_EPS * (Math.abs(n3x) + Math.abs(n3y));

        if (!useFastPath) {
            this.gridMinDepth = rasterizeQuadScalarReference(
                    mipData, width, this.gridMinDepth,
                    minPx, maxPx, minPy, maxPy,
                    n0x, n0y, c0, n1x, n1y, c1, n2x, n2y, c2, n3x, n3y, c3,
                    dzdx, dzdy, zConst, quadMaxZ);
            return;
        }
        if (SimdCaps.HAS_SIMD && width >= 256 && (maxPx - minPx + 1) >= 16) {
            this.gridMinDepth = VectorPath.rasterizeQuadSimd(
                    mipData, width, this.gridMinDepth,
                    minPx, maxPx, minPy, maxPy,
                    n0x, n0y, c0, n1x, n1y, c1, n2x, n2y, c2, n3x, n3y, c3,
                    dzdx, dzdy, zConst, quadMaxZ);
        } else {
            this.gridMinDepth = rasterizeQuadScalarSpan(
                    mipData, width, this.gridMinDepth,
                    minPx, maxPx, minPy, maxPy,
                    n0x, n0y, c0, n1x, n1y, c1, n2x, n2y, c2, n3x, n3y, c3,
                    dzdx, dzdy, zConst, quadMaxZ);
        }
    }

    static float invEdgeNormalX(float nx) {
        float a = Math.abs(nx);
        return (a > 1e-30f && a < 1e30f) ? (-1.0f / nx) : 0.0f;
    }

    static float rasterizeQuadScalarReference(
            float[] base, int w, float minD,
            int minPx, int maxPx, int minPy, int maxPy,
            float n0x, float n0y, float c0,
            float n1x, float n1y, float c1,
            float n2x, float n2y, float c2,
            float n3x, float n3y, float c3,
            float dzdx, float dzdy, float zConst, float quadMaxZ) {
        for (int py = minPy; py <= maxPy; py++) {
            float fpy = (float) py;
            float r0 = n0y * fpy + c0;
            float r1 = n1y * fpy + c1;
            float r2 = n2y * fpy + c2;
            float r3 = n3y * fpy + c3;
            float rz = zConst + dzdy * fpy;
            int rowBase = py * w;
            for (int px = minPx; px <= maxPx; px++) {
                float fpx = (float) px;
                if (fpx * n0x + r0 >= 0.0f
                        && fpx * n1x + r1 >= 0.0f
                        && fpx * n2x + r2 >= 0.0f
                        && fpx * n3x + r3 >= 0.0f) {
                    float z = Math.min(Math.max(fpx * dzdx + rz, 0.0f), quadMaxZ);
                    int rowOff = rowBase + px;
                    if (z < base[rowOff]) {
                        base[rowOff] = z;
                        if (z < minD) minD = z;
                    }
                }
            }
        }
        return minD;
    }

    private static float rasterizeQuadScalarSpan(
            float[] base, int w, float minD,
            int minPx, int maxPx, int minPy, int maxPy,
            float n0x, float n0y, float c0,
            float n1x, float n1y, float c1,
            float n2x, float n2y, float c2,
            float n3x, float n3y, float c3,
            float dzdx, float dzdy, float zConst, float quadMaxZ) {
        final float invN0x = invEdgeNormalX(n0x);
        final float invN1x = invEdgeNormalX(n1x);
        final float invN2x = invEdgeNormalX(n2x);
        final float invN3x = invEdgeNormalX(n3x);
        for (int py = minPy; py <= maxPy; py++) {
            float fpy = (float) py;
            float r0 = n0y * fpy + c0;
            float r1 = n1y * fpy + c1;
            float r2 = n2y * fpy + c2;
            float r3 = n3y * fpy + c3;

            int sMin = minPx;
            int sMax = maxPx;

            if (invN0x < 0.0f) {
                float x = r0 * invN0x;
                if (x > sMin + 1.0f) {
                    if (x > sMax + 1.0f) continue;
                    int lo = (int) x - 1;
                    if (lo > sMin) sMin = lo;
                }
            } else if (invN0x > 0.0f) {
                float x = r0 * invN0x;
                if (x < sMax - 1.0f) {
                    if (x < sMin - 1.0f) continue;
                    int hi = (int) (x + 2.0f);
                    if (hi < sMax) sMax = hi;
                }
            } else if (n0x == 0.0f && !(r0 >= 0.0f)) {
                continue;
            }

            if (invN1x < 0.0f) {
                float x = r1 * invN1x;
                if (x > sMin + 1.0f) {
                    if (x > sMax + 1.0f) continue;
                    int lo = (int) x - 1;
                    if (lo > sMin) sMin = lo;
                }
            } else if (invN1x > 0.0f) {
                float x = r1 * invN1x;
                if (x < sMax - 1.0f) {
                    if (x < sMin - 1.0f) continue;
                    int hi = (int) (x + 2.0f);
                    if (hi < sMax) sMax = hi;
                }
            } else if (n1x == 0.0f && !(r1 >= 0.0f)) {
                continue;
            }

            if (invN2x < 0.0f) {
                float x = r2 * invN2x;
                if (x > sMin + 1.0f) {
                    if (x > sMax + 1.0f) continue;
                    int lo = (int) x - 1;
                    if (lo > sMin) sMin = lo;
                }
            } else if (invN2x > 0.0f) {
                float x = r2 * invN2x;
                if (x < sMax - 1.0f) {
                    if (x < sMin - 1.0f) continue;
                    int hi = (int) (x + 2.0f);
                    if (hi < sMax) sMax = hi;
                }
            } else if (n2x == 0.0f && !(r2 >= 0.0f)) {
                continue;
            }

            if (invN3x < 0.0f) {
                float x = r3 * invN3x;
                if (x > sMin + 1.0f) {
                    if (x > sMax + 1.0f) continue;
                    int lo = (int) x - 1;
                    if (lo > sMin) sMin = lo;
                }
            } else if (invN3x > 0.0f) {
                float x = r3 * invN3x;
                if (x < sMax - 1.0f) {
                    if (x < sMin - 1.0f) continue;
                    int hi = (int) (x + 2.0f);
                    if (hi < sMax) sMax = hi;
                }
            } else if (n3x == 0.0f && !(r3 >= 0.0f)) {
                continue;
            }

            if (sMin > sMax) {
                continue;
            }

            float rz = zConst + dzdy * fpy;
            int rowBase = py * w;

            float fLo = (float) sMin;
            float fHi = (float) sMax;
            if (sMax - sMin >= 2
                    && fLo * n0x + r0 >= 0.0f && fHi * n0x + r0 >= 0.0f
                    && fLo * n1x + r1 >= 0.0f && fHi * n1x + r1 >= 0.0f
                    && fLo * n2x + r2 >= 0.0f && fHi * n2x + r2 >= 0.0f
                    && fLo * n3x + r3 >= 0.0f && fHi * n3x + r3 >= 0.0f) {
                for (int px = sMin; px <= sMax; px++) {
                    float z = Math.min(Math.max((float) px * dzdx + rz, 0.0f), quadMaxZ);
                    int rowOff = rowBase + px;
                    if (z < base[rowOff]) {
                        base[rowOff] = z;
                        if (z < minD) minD = z;
                    }
                }
            } else {
                for (int px = sMin; px <= sMax; px++) {
                    float fpx = (float) px;
                    if (fpx * n0x + r0 >= 0.0f
                            && fpx * n1x + r1 >= 0.0f
                            && fpx * n2x + r2 >= 0.0f
                            && fpx * n3x + r3 >= 0.0f) {
                        float z = Math.min(Math.max(fpx * dzdx + rz, 0.0f), quadMaxZ);
                        int rowOff = rowBase + px;
                        if (z < base[rowOff]) {
                            base[rowOff] = z;
                            if (z < minD) minD = z;
                        }
                    }
                }
            }
        }
        return minD;
    }

    public void rasterizeSolidBox(
            float minX, float minY, float minZ,
            float maxX, float maxY, float maxZ) {
        boolean fast = !forceScalarRaster;

        rasterizeQuadInternal(minX, minY, maxZ, maxX, minY, maxZ, maxX, maxY, maxZ, minX, maxY, maxZ, true, fast);
        rasterizeQuadInternal(maxX, minY, minZ, minX, minY, minZ, minX, maxY, minZ, maxX, maxY, minZ, true, fast);
        rasterizeQuadInternal(maxX, minY, maxZ, maxX, minY, minZ, maxX, maxY, minZ, maxX, maxY, maxZ, true, fast);
        rasterizeQuadInternal(minX, minY, minZ, minX, minY, maxZ, minX, maxY, maxZ, minX, maxY, minZ, true, fast);
        rasterizeQuadInternal(minX, maxY, maxZ, maxX, maxY, maxZ, maxX, maxY, minZ, minX, maxY, minZ, true, fast);
        rasterizeQuadInternal(minX, minY, minZ, maxX, minY, minZ, maxX, minY, maxZ, minX, minY, maxZ, true, fast);
    }

    public void rasterizeSolidBoxScalar(
            float minX, float minY, float minZ,
            float maxX, float maxY, float maxZ) {
        rasterizeQuadInternal(minX, minY, maxZ, maxX, minY, maxZ, maxX, maxY, maxZ, minX, maxY, maxZ, true, false);
        rasterizeQuadInternal(maxX, minY, minZ, minX, minY, minZ, minX, maxY, minZ, maxX, maxY, minZ, true, false);
        rasterizeQuadInternal(maxX, minY, maxZ, maxX, minY, minZ, maxX, maxY, minZ, maxX, maxY, maxZ, true, false);
        rasterizeQuadInternal(minX, minY, minZ, minX, minY, maxZ, minX, maxY, maxZ, minX, maxY, minZ, true, false);
        rasterizeQuadInternal(minX, maxY, maxZ, maxX, maxY, maxZ, maxX, maxY, minZ, minX, maxY, minZ, true, false);
        rasterizeQuadInternal(minX, minY, minZ, maxX, minY, minZ, maxX, minY, maxZ, minX, minY, maxZ, true, false);
    }

    public void buildPyramid() {
        buildPyramidInternal(!forceScalarRaster && SimdCaps.HAS_SIMD && width >= 256);
    }

    public void buildPyramidScalar() {
        buildPyramidInternal(false);
    }

    private void buildPyramidInternal(boolean useSimd) {
        float[] data = mipData;
        int simdLanes = SimdCaps.FLOAT_LANES;
        for (int l = 1; l <= maxLevel; l++) {
            int srcOff = mipOffsets[l - 1];
            int dstOff = mipOffsets[l];
            int sw = mipWidths[l - 1];
            int sh = mipHeights[l - 1];
            int dw = mipWidths[l];
            int dh = mipHeights[l];
            if (sw >= 2 && sh >= 2) {
                if (useSimd && dw >= simdLanes) {
                    VectorPath.downsampleLevel2x2(data, srcOff, dstOff, sw, dw, dh);
                } else {
                    for (int y = 0; y < dh; y++) {
                        int r0 = srcOff + (y << 1) * sw;
                        int r1 = r0 + sw;
                        int dRow = dstOff + y * dw;
                        for (int x = 0; x < dw; x++) {
                            int sx0 = x << 1;
                            float m0 = Math.max(data[r0 + sx0], data[r0 + sx0 + 1]);
                            float m1 = Math.max(data[r1 + sx0], data[r1 + sx0 + 1]);
                            data[dRow + x] = Math.max(m0, m1);
                        }
                    }
                }
            } else {
                for (int y = 0; y < dh; y++) {
                    int sy0 = y << 1;
                    int sy1 = Math.min(sh - 1, sy0 + 1);
                    int r0 = srcOff + sy0 * sw;
                    int r1 = srcOff + sy1 * sw;
                    int dRow = dstOff + y * dw;
                    for (int x = 0; x < dw; x++) {
                        int sx0 = x << 1;
                        int sx1 = Math.min(sw - 1, sx0 + 1);
                        float m0 = Math.max(data[r0 + sx0], data[r0 + sx1]);
                        float m1 = Math.max(data[r1 + sx0], data[r1 + sx1]);
                        data[dRow + x] = Math.max(m0, m1);
                    }
                }
            }
        }
        float targetNdc = zeroToOneDepth
                ? (gridMinDepth + DEPTH_EPS)
                : ((gridMinDepth + DEPTH_EPS) * 2.0f - 1.0f);
        float targetU = targetNdc - zSlopeK;
        float eps = 1e-4f * (Math.abs(targetU) + Math.abs(zSlopeK) + 1.0f);
        this.ndcDepthThreshLo = targetU - eps;
        float[] m = this.vp;
        int[] bits = this.lastVpBits;
        boolean valid = true;
        for (int i = 0; i < 16; i++) {
            float v = m[i];
            if (v != v) {
                valid = false;
            }
            bits[i] = Float.floatToRawIntBits(v);
        }
        this.lastZeroToOne = this.zeroToOneDepth;
        this.hasValidCache = valid;
        pyramidBuilt = true;
    }

    public boolean isSameViewProjection(float[] vp16, boolean zeroToOne) {
        if (!pyramidBuilt || !hasValidCache || lastZeroToOne != zeroToOne
                || vp16 == null || vp16.length < 16) {
            return false;
        }
        int[] cached = this.lastVpBits;
        for (int i = 0; i < 16; i++) {
            if (Float.floatToRawIntBits(vp16[i]) != cached[i]) {
                return false;
            }
        }
        return true;
    }

    public void invalidateCache() {
        this.hasValidCache = false;
        this.pyramidBuilt = false;
    }

    boolean frustumMatchesSidePlanes(SimdFrustum f) {
        if (f == null) return false;
        float[] m = vp;
        return f.nx(0) == m[3] + m[0] && f.ny(0) == m[7] + m[4] && f.nz(0) == m[11] + m[8] && f.d(0) == m[15] + m[12]
                && f.nx(1) == m[3] - m[0] && f.ny(1) == m[7] - m[4] && f.nz(1) == m[11] - m[8] && f.d(1) == m[15] - m[12]
                && f.nx(2) == m[3] + m[1] && f.ny(2) == m[7] + m[5] && f.nz(2) == m[11] + m[9] && f.d(2) == m[15] + m[13]
                && f.nx(3) == m[3] - m[1] && f.ny(3) == m[7] - m[5] && f.nz(3) == m[11] - m[9] && f.d(3) == m[15] - m[13];
    }

    private static void scatterMaskBits(byte[] dst, int offset, long bits, int lanes) {
        if (lanes == 16) {
            LONG_LE_VIEW.set(dst, offset,     MASK8_TO_BYTES8[(int) (bits & 0xFFL)]);
            LONG_LE_VIEW.set(dst, offset + 8, MASK8_TO_BYTES8[(int) ((bits >>> 8) & 0xFFL)]);
        } else if (lanes == 8) {
            LONG_LE_VIEW.set(dst, offset, MASK8_TO_BYTES8[(int) (bits & 0xFFL)]);
        } else if (lanes == 4) {
            INT_LE_VIEW.set(dst, offset, (int) MASK8_TO_BYTES8[(int) (bits & 0x0FL)]);
        } else {
            for (int k = 0; k < lanes; k++) {
                dst[offset + k] = (byte) ((bits >>> k) & 1L);
            }
        }
    }

    public boolean isOccluded(
            float minX, float minY, float minZ,
            float maxX, float maxY, float maxZ) {
        if (!pyramidBuilt) {
            return false;
        }
        float[] m = vp;
        float m0 = m[0], m1 = m[1], m2 = m[2], m3 = m[3];
        float m4 = m[4], m5 = m[5], m6 = m[6], m7 = m[7];
        float m8 = m[8], m9 = m[9], m10 = m[10], m11 = m[11];
        float m12 = m[12], m13 = m[13], m14 = m[14], m15 = m[15];

        float dx = maxX - minX, dy = maxY - minY, dz = maxZ - minZ;
        float ox = m0 * minX + m4 * minY + m8 * minZ + m12;
        float oy = m1 * minX + m5 * minY + m9 * minZ + m13;
        float oz = m2 * minX + m6 * minY + m10 * minZ + m14;
        float ow = m3 * minX + m7 * minY + m11 * minZ + m15;

        float exx = m0 * dx, exy = m1 * dx, exz = m2 * dx, exw = m3 * dx;
        float eyx = m4 * dy, eyy = m5 * dy, eyz = m6 * dy, eyw = m7 * dy;
        float ezx = m8 * dz, ezy = m9 * dz, ezz = m10 * dz, ezw = m11 * dz;

        float minNx = Float.POSITIVE_INFINITY, maxNx = Float.NEGATIVE_INFINITY;
        float minNy = Float.POSITIVE_INFINITY, maxNy = Float.NEGATIVE_INFINITY;
        float minNz = Float.POSITIVE_INFINITY;

        for (int c = 0; c < 8; c++) {
            float cx = ox, cy = oy, cz = oz, cw = ow;
            if ((c & 1) != 0) { cx += exx; cy += exy; cz += exz; cw += exw; }
            if ((c & 2) != 0) { cx += eyx; cy += eyy; cz += eyz; cw += eyw; }
            if ((c & 4) != 0) { cx += ezx; cy += ezy; cz += ezz; cw += ezw; }
            if (!(cw > NEAR_W_EPS)) {
                return false;
            }
            float invW = 1.0f / cw;
            float nx = cx * invW;
            float ny = cy * invW;
            float nz = mapDepth(cz * invW);
            if (nx < minNx) minNx = nx;
            if (nx > maxNx) maxNx = nx;
            if (ny < minNy) minNy = ny;
            if (ny > maxNy) maxNy = ny;
            if (nz < minNz) minNz = nz;
        }

        float fx0 = (minNx + 1.0f) * halfW - EDGE_EPS;
        float fx1 = (maxNx + 1.0f) * halfW + EDGE_EPS;
        float fy0 = (minNy + 1.0f) * halfH - EDGE_EPS;
        float fy1 = (maxNy + 1.0f) * halfH + EDGE_EPS;

        if (fx1 < 0.0f || fx0 >= fWidth || fy1 < 0.0f || fy0 >= fHeight) {
            return true;
        }
        float testZ = minNz - DEPTH_EPS;
        if (!(testZ > gridMinDepth)) {
            return false;
        }
        int x0 = fx0 > 0.0f ? (fx0 < fMaxX ? (int) fx0 : maxXIdx) : 0;
        int x1 = fx1 > 0.0f ? (fx1 < fMaxX ? (int) fx1 : maxXIdx) : 0;
        int y0 = fy0 > 0.0f ? (fy0 < fMaxY ? (int) fy0 : maxYIdx) : 0;
        int y1 = fy1 > 0.0f ? (fy1 < fMaxY ? (int) fy1 : maxYIdx) : 0;
        return testHiZRectClamped(x0, y0, x1, y1, testZ);
    }

    public boolean isCubeOccluded(float cx, float cy, float cz, float halfExtent) {
        if (!pyramidBuilt) {
            return false;
        }
        float[] m = vp;
        float ccw = m[3] * cx + m[7] * cy + m[11] * cz + m[15];
        float hw = halfExtent * sumAbsW;
        float wMin = ccw - hw;
        if (!(wMin > NEAR_W_EPS)) {
            return false;
        }
        float wMax = ccw + hw;
        float invWMin = 1.0f / wMin;
        float invWMax = 1.0f / wMax;

        float ccx = m[0] * cx + m[4] * cy + m[8] * cz + m[12];
        float hx = halfExtent * sumAbsX;
        float xLo = ccx - hx;
        float xHi = ccx + hx;
        float minNx = xLo >= 0.0f ? xLo * invWMax : xLo * invWMin;
        float maxNx = xHi >= 0.0f ? xHi * invWMin : xHi * invWMax;

        float fx0 = (minNx + 1.0f) * halfW - EDGE_EPS;
        float fx1 = (maxNx + 1.0f) * halfW + EDGE_EPS;
        if (fx1 < 0.0f || fx0 >= fWidth) {
            return true;
        }

        float ccy = m[1] * cx + m[5] * cy + m[9] * cz + m[13];
        float hy = halfExtent * sumAbsY;
        float yLo = ccy - hy;
        float yHi = ccy + hy;
        float minNy = yLo >= 0.0f ? yLo * invWMax : yLo * invWMin;
        float maxNy = yHi >= 0.0f ? yHi * invWMin : yHi * invWMax;

        float fy0 = (minNy + 1.0f) * halfH - EDGE_EPS;
        float fy1 = (maxNy + 1.0f) * halfH + EDGE_EPS;
        if (fy1 < 0.0f || fy0 >= fHeight) {
            return true;
        }

        float ccz = m[2] * cx + m[6] * cy + m[10] * cz + m[14];
        float uMin = (ccz - zSlopeK * ccw) - halfExtent * resAbsZ;
        float minNdcZ = zSlopeK + (uMin >= 0.0f ? uMin * invWMax : uMin * invWMin);
        float minNz = zeroToOneDepth ? minNdcZ : (minNdcZ * 0.5f + 0.5f);
        float testZ = minNz - DEPTH_EPS;
        if (!(testZ > gridMinDepth)) {
            return false;
        }

        int x0 = fx0 > 0.0f ? (fx0 < fMaxX ? (int) fx0 : maxXIdx) : 0;
        int x1 = fx1 > 0.0f ? (fx1 < fMaxX ? (int) fx1 : maxXIdx) : 0;
        int y0 = fy0 > 0.0f ? (fy0 < fMaxY ? (int) fy0 : maxYIdx) : 0;
        int y1 = fy1 > 0.0f ? (fy1 < fMaxY ? (int) fy1 : maxYIdx) : 0;
        return testHiZRectClamped(x0, y0, x1, y1, testZ);
    }

    public boolean isBoxIntervalOccluded(
            float minX, float minY, float minZ,
            float maxX, float maxY, float maxZ) {
        if (!pyramidBuilt) {
            return false;
        }
        float cx = (minX + maxX) * 0.5f;
        float cy = (minY + maxY) * 0.5f;
        float cz = (minZ + maxZ) * 0.5f;
        float rx = Math.max(cx - minX, maxX - cx) * BOX_HALF_PAD;
        float ry = Math.max(cy - minY, maxY - cy) * BOX_HALF_PAD;
        float rz = Math.max(cz - minZ, maxZ - cz) * BOX_HALF_PAD;

        float[] m = vp;
        float ccw = m[3] * cx + m[7] * cy + m[11] * cz + m[15];
        float hw = rx * absM3 + ry * absM7 + rz * absM11;
        float wMin = ccw - hw;
        if (!(wMin > NEAR_W_EPS)) {
            return false;
        }
        float invWMin = 1.0f / wMin;
        float invWMax = 1.0f / (ccw + hw);

        float ccx = m[0] * cx + m[4] * cy + m[8] * cz + m[12];
        float hx = rx * absM0 + ry * absM4 + rz * absM8;
        float xLo = ccx - hx;
        float xHi = ccx + hx;
        float minNx = xLo >= 0.0f ? xLo * invWMax : xLo * invWMin;
        float maxNx = xHi >= 0.0f ? xHi * invWMin : xHi * invWMax;

        float fx0 = (minNx + 1.0f) * halfW - EDGE_EPS;
        float fx1 = (maxNx + 1.0f) * halfW + EDGE_EPS;
        if (fx1 < 0.0f || fx0 >= fWidth) {
            return true;
        }

        float ccy = m[1] * cx + m[5] * cy + m[9] * cz + m[13];
        float hy = rx * absM1 + ry * absM5 + rz * absM9;
        float yLo = ccy - hy;
        float yHi = ccy + hy;
        float minNy = yLo >= 0.0f ? yLo * invWMax : yLo * invWMin;
        float maxNy = yHi >= 0.0f ? yHi * invWMin : yHi * invWMax;

        float fy0 = (minNy + 1.0f) * halfH - EDGE_EPS;
        float fy1 = (maxNy + 1.0f) * halfH + EDGE_EPS;
        if (fy1 < 0.0f || fy0 >= fHeight) {
            return true;
        }

        float ccz = m[2] * cx + m[6] * cy + m[10] * cz + m[14];
        float hz = rx * absResZ0 + ry * absResZ1 + rz * absResZ2;
        float uMin = (ccz - zSlopeK * ccw) - hz;
        float minNdcZ = zSlopeK + (uMin >= 0.0f ? uMin * invWMax : uMin * invWMin);
        float minNz = zeroToOneDepth ? minNdcZ : (minNdcZ * 0.5f + 0.5f);
        float testZ = minNz - DEPTH_EPS;
        if (!(testZ > gridMinDepth)) {
            return false;
        }

        int x0 = fx0 > 0.0f ? (fx0 < fMaxX ? (int) fx0 : maxXIdx) : 0;
        int x1 = fx1 > 0.0f ? (fx1 < fMaxX ? (int) fx1 : maxXIdx) : 0;
        int y0 = fy0 > 0.0f ? (fy0 < fMaxY ? (int) fy0 : maxYIdx) : 0;
        int y1 = fy1 > 0.0f ? (fy1 < fMaxY ? (int) fy1 : maxYIdx) : 0;
        return testHiZRectClamped(x0, y0, x1, y1, testZ);
    }

    public int testCubesOccludedSoA(
            float[] cx, float[] cy, float[] cz, float[] halfExtents,
            int count, byte[] outOccluded) {
        if (!pyramidBuilt || count <= 0) {
            if (count > 0) {
                Arrays.fill(outOccluded, 0, count, (byte) 0);
            }
            return 0;
        }
        if (SimdCaps.HAS_SIMD && count >= SIMD_MIN_BATCH) {
            return VectorPath.testCubesOccludedSoA(this, cx, cy, cz, halfExtents, count, outOccluded);
        }
        return testCubesOccludedSoAScalar(cx, cy, cz, halfExtents, count, outOccluded);
    }

    public int testCubesOccludedSoARange(
            float[] cx, float[] cy, float[] cz, float[] halfExtents,
            byte[] outOccluded, int start, int end) {
        if (start >= end) {
            return 0;
        }
        if (start < 0 || end > cx.length || end > cy.length || end > cz.length
                || end > halfExtents.length || end > outOccluded.length) {
            throw new ArrayIndexOutOfBoundsException(
                    "Range [" + start + ", " + end + ") out of bounds");
        }
        if (!pyramidBuilt) {
            Arrays.fill(outOccluded, start, end, (byte) 0);
            return 0;
        }
        final float[] m = this.vp;
        final float m0 = m[0], m1 = m[1], m2 = m[2], m3 = m[3];
        final float m4 = m[4], m5 = m[5], m6 = m[6], m7 = m[7];
        final float m8 = m[8], m9 = m[9], m10 = m[10], m11 = m[11];
        final float m12 = m[12], m13 = m[13], m14 = m[14], m15 = m[15];

        final float sAbsW = this.sumAbsW;
        final float sAbsX = this.sumAbsX;
        final float sAbsY = this.sumAbsY;
        final float rAbsZ = this.resAbsZ;
        final float slopeK = this.zSlopeK;
        final float zScale = this.zMapScale;
        final float zBias = this.zMapBias;
        final float hW = this.halfW;
        final float hH = this.halfH;
        final float fW = this.fWidth;
        final float fH = this.fHeight;
        final float fMX = this.fMaxX;
        final float fMY = this.fMaxY;
        final int maxX = this.maxXIdx;
        final int maxY = this.maxYIdx;
        final float minD = this.gridMinDepth;
        final float[] data = this.mipData;
        final int[] offsets = this.mipOffsets;
        final int[] shifts = this.mipWidthShifts;
        final int maxLvl = this.maxLevel;

        int culled = 0;
        for (int i = start; i < end; i++) {
            float x = cx[i];
            float y = cy[i];
            float z = cz[i];
            float r = halfExtents[i];

            float ccw = m3 * x + m7 * y + m11 * z + m15;
            float hw = r * sAbsW;
            float wMin = ccw - hw;
            if (!(wMin > NEAR_W_EPS)) {
                outOccluded[i] = 0;
                continue;
            }
            float invWMin = 1.0f / wMin;
            float invWMax = 1.0f / (ccw + hw);

            float ccx = m0 * x + m4 * y + m8 * z + m12;
            float hx = r * sAbsX;
            float xLo = ccx - hx;
            float xHi = ccx + hx;
            float minNx = xLo >= 0.0f ? xLo * invWMax : xLo * invWMin;
            float maxNx = xHi >= 0.0f ? xHi * invWMin : xHi * invWMax;
            float fx0 = (minNx + 1.0f) * hW - EDGE_EPS;
            float fx1 = (maxNx + 1.0f) * hW + EDGE_EPS;
            if (fx1 < 0.0f || fx0 >= fW) {
                outOccluded[i] = 1;
                culled++;
                continue;
            }

            float ccy = m1 * x + m5 * y + m9 * z + m13;
            float hy = r * sAbsY;
            float yLo = ccy - hy;
            float yHi = ccy + hy;
            float minNy = yLo >= 0.0f ? yLo * invWMax : yLo * invWMin;
            float maxNy = yHi >= 0.0f ? yHi * invWMin : yHi * invWMax;
            float fy0 = (minNy + 1.0f) * hH - EDGE_EPS;
            float fy1 = (maxNy + 1.0f) * hH + EDGE_EPS;
            if (fy1 < 0.0f || fy0 >= fH) {
                outOccluded[i] = 1;
                culled++;
                continue;
            }

            float ccz = m2 * x + m6 * y + m10 * z + m14;
            float uMin = (ccz - slopeK * ccw) - r * rAbsZ;
            float minNdcZ = slopeK + (uMin >= 0.0f ? uMin * invWMax : uMin * invWMin);
            float testZ = (minNdcZ * zScale + zBias) - DEPTH_EPS;
            if (!(testZ > minD)) {
                outOccluded[i] = 0;
                continue;
            }

            int x0 = fx0 > 0.0f ? (fx0 < fMX ? (int) fx0 : maxX) : 0;
            int x1 = fx1 > 0.0f ? (fx1 < fMX ? (int) fx1 : maxX) : 0;
            int y0 = fy0 > 0.0f ? (fy0 < fMY ? (int) fy0 : maxY) : 0;
            int y1 = fy1 > 0.0f ? (fy1 < fMY ? (int) fy1 : maxY) : 0;
            int span = Math.max(x1 - x0, y1 - y0);
            int level = Math.min(maxLvl, 32 - Integer.numberOfLeadingZeros(span));
            int base = offsets[level];
            int sh = shifts[level];
            int lx0 = x0 >>> level;
            int lx1 = x1 >>> level;
            int r0 = base + ((y0 >>> level) << sh);
            int r1 = base + ((y1 >>> level) << sh);
            float occMax = Math.max(
                    Math.max(data[r0 + lx0], data[r0 + lx1]),
                    Math.max(data[r1 + lx0], data[r1 + lx1]));
            if (testZ > occMax) {
                outOccluded[i] = 1;
                culled++;
            } else {
                outOccluded[i] = 0;
            }
        }
        return culled;
    }

    private int testCubesOccludedSoAScalar(
            float[] cx, float[] cy, float[] cz, float[] halfExtents,
            int count, byte[] outOccluded) {
        return testCubesOccludedSoARange(cx, cy, cz, halfExtents, outOccluded, 0, count);
    }

    public int testParticleCubesBatch(
            float[] cx, float[] cy, float[] cz, float[] radius,
            int count, byte[] outOccluded) {
        return testCubesOccludedSoA(cx, cy, cz, radius, count, outOccluded);
    }

    public int testCubesOccludedBatch(
            float[] minX, float[] minY, float[] minZ,
            float[] maxX, float[] maxY, float[] maxZ,
            int count, byte[] outOccluded) {
        if (!pyramidBuilt || count <= 0) {
            if (count > 0) {
                Arrays.fill(outOccluded, 0, count, (byte) 0);
            }
            return 0;
        }
        if (SimdCaps.HAS_SIMD && count >= SIMD_MIN_BATCH) {
            return VectorPath.testBoxesOccludedBatch(this, minX, minY, minZ, maxX, maxY, maxZ, count, outOccluded);
        }
        int culled = 0;
        for (int i = 0; i < count; i++) {
            boolean occ = isBoxIntervalOccluded(minX[i], minY[i], minZ[i], maxX[i], maxY[i], maxZ[i]);
            outOccluded[i] = occ ? (byte) 1 : (byte) 0;
            if (occ) culled++;
        }
        return culled;
    }

    public boolean isAabbVisible(
            SimdFrustum frustum,
            float minX, float minY, float minZ,
            float maxX, float maxY, float maxZ) {
        if (frustum != null && !frustum.testBox(minX, minY, minZ, maxX, maxY, maxZ)) {
            return false;
        }
        if (!pyramidBuilt) {
            return true;
        }
        return !isBoxIntervalOccluded(minX, minY, minZ, maxX, maxY, maxZ);
    }

    public int testAabbsVisibilityBatch(
            SimdFrustum frustum,
            float[] minX, float[] minY, float[] minZ,
            float[] maxX, float[] maxY, float[] maxZ,
            int count, byte[] outVisible) {
        if (count <= 0) {
            return 0;
        }
        if (!pyramidBuilt) {
            if (frustum != null) {
                return frustum.testBoxesSoA(minX, minY, minZ, maxX, maxY, maxZ, count, outVisible);
            }
            Arrays.fill(outVisible, 0, count, (byte) 1);
            return count;
        }
        if (SimdCaps.HAS_SIMD && count >= SIMD_MIN_BATCH) {
            return VectorPath.testAabbsVisibilityBatch(
                    this, frustum, minX, minY, minZ, maxX, maxY, maxZ, count, outVisible);
        }
        int visible = 0;
        for (int i = 0; i < count; i++) {
            boolean v = isAabbVisible(frustum, minX[i], minY[i], minZ[i], maxX[i], maxY[i], maxZ[i]);
            outVisible[i] = v ? (byte) 1 : (byte) 0;
            if (v) visible++;
        }
        return visible;
    }

    public int compactVisibleAabbsBatch(
            SimdFrustum frustum,
            float[] minX, float[] minY, float[] minZ,
            float[] maxX, float[] maxY, float[] maxZ,
            int count, int[] outVisibleIndices) {
        if (count <= 0) {
            return 0;
        }
        if (!pyramidBuilt) {
            if (frustum != null) {
                return frustum.compactVisibleSoA(minX, minY, minZ, maxX, maxY, maxZ, count, outVisibleIndices);
            }
            for (int i = 0; i < count; i++) outVisibleIndices[i] = i;
            return count;
        }
        if (SimdCaps.HAS_SIMD && count >= SIMD_MIN_BATCH) {
            return VectorPath.compactVisibleAabbsBatch(
                    this, frustum, minX, minY, minZ, maxX, maxY, maxZ, count, outVisibleIndices);
        }
        int out = 0;
        for (int i = 0; i < count; i++) {
            if (isAabbVisible(frustum, minX[i], minY[i], minZ[i], maxX[i], maxY[i], maxZ[i])) {
                outVisibleIndices[out++] = i;
            }
        }
        return out;
    }

    boolean testHiZRect(int x0, int y0, int x1, int y1, float minNz) {
        if (x1 < 0 || x0 >= width || y1 < 0 || y0 >= height) {
            return true;
        }
        float testZ = minNz - DEPTH_EPS;
        if (!(testZ > gridMinDepth)) {
            return false;
        }
        int cx0 = x0 < 0 ? 0 : x0;
        int cy0 = y0 < 0 ? 0 : y0;
        int cx1 = x1 > maxXIdx ? maxXIdx : x1;
        int cy1 = y1 > maxYIdx ? maxYIdx : y1;
        return testHiZRectClamped(cx0, cy0, cx1, cy1, testZ);
    }

    boolean testHiZRectClamped(int x0, int y0, int x1, int y1, float testZ) {
        int span = Math.max(x1 - x0, y1 - y0);
        int level = Math.min(maxLevel, 32 - Integer.numberOfLeadingZeros(span));
        int base = mipOffsets[level];
        int shift = mipWidthShifts[level];
        int lx0 = x0 >>> level;
        int lx1 = x1 >>> level;
        int r0 = base + ((y0 >>> level) << shift);
        int r1 = base + ((y1 >>> level) << shift);
        float[] data = mipData;
        float occMax = Math.max(
                Math.max(data[r0 + lx0], data[r0 + lx1]),
                Math.max(data[r1 + lx0], data[r1 + lx1]));
        return testZ > occMax;
    }

    private static final class VectorPath {
        private static final VectorSpecies<Float> SPECIES = FloatVector.SPECIES_PREFERRED;
        private static final int LANES = SPECIES.length();
        private static final long ALL_LANES_MASK = (LANES == 64) ? -1L : ((1L << LANES) - 1L);
        private static final float[] LANE_OFFSETS = new float[LANES];
        private static final VectorShuffle<Float> SHUFFLE_EVEN;
        private static final VectorShuffle<Float> SHUFFLE_ODD;

        static {
            for (int i = 0; i < LANES; i++) {
                LANE_OFFSETS[i] = (float) i;
            }
            SHUFFLE_EVEN = VectorShuffle.fromOp(SPECIES, i -> {
                int idx = i << 1;
                return idx < LANES ? idx : (idx - (LANES << 1));
            });
            SHUFFLE_ODD = VectorShuffle.fromOp(SPECIES, i -> {
                int idx = (i << 1) + 1;
                return idx < LANES ? idx : (idx - (LANES << 1));
            });
        }

        private VectorPath() {}

        static float rasterizeQuadSimd(
                float[] base, int width, float minD,
                int minPx, int maxPx, int minPy, int maxPy,
                float n0x, float n0y, float c0,
                float n1x, float n1y, float c1,
                float n2x, float n2y, float c2,
                float n3x, float n3y, float c3,
                float dzdx, float dzdy, float zConst, float quadMaxZ) {
            final float invN0x = invEdgeNormalX(n0x);
            final float invN1x = invEdgeNormalX(n1x);
            final float invN2x = invEdgeNormalX(n2x);
            final float invN3x = invEdgeNormalX(n3x);
            final boolean finiteDepth = Math.abs(dzdx) < 1e30f
                    && Math.abs(dzdy) < 1e30f
                    && Math.abs(zConst) < 1e30f
                    && Float.isFinite(quadMaxZ);

            final FloatVector vLaneOff = FloatVector.fromArray(SPECIES, LANE_OFFSETS, 0);
            final FloatVector vStep = FloatVector.broadcast(SPECIES, (float) LANES);
            final FloatVector vZero = FloatVector.zero(SPECIES);
            final FloatVector vQuadMaxZ = FloatVector.broadcast(SPECIES, quadMaxZ);
            final FloatVector vN0x = FloatVector.broadcast(SPECIES, n0x);
            final FloatVector vN1x = FloatVector.broadcast(SPECIES, n1x);
            final FloatVector vN2x = FloatVector.broadcast(SPECIES, n2x);
            final FloatVector vN3x = FloatVector.broadcast(SPECIES, n3x);
            final FloatVector vDzdx = FloatVector.broadcast(SPECIES, dzdx);
            FloatVector vMinD = FloatVector.broadcast(SPECIES, minD);

            for (int py = minPy; py <= maxPy; py++) {
                float fpy = (float) py;
                float r0 = n0y * fpy + c0;
                float r1 = n1y * fpy + c1;
                float r2 = n2y * fpy + c2;
                float r3 = n3y * fpy + c3;

                int sMin = minPx;
                int sMax = maxPx;

                if (invN0x < 0.0f) {
                    float x = r0 * invN0x;
                    if (x > sMin + 1.0f) {
                        if (x > sMax + 1.0f) continue;
                        int lo = (int) x - 1;
                        if (lo > sMin) sMin = lo;
                    }
                } else if (invN0x > 0.0f) {
                    float x = r0 * invN0x;
                    if (x < sMax - 1.0f) {
                        if (x < sMin - 1.0f) continue;
                        int hi = (int) (x + 2.0f);
                        if (hi < sMax) sMax = hi;
                    }
                } else if (n0x == 0.0f && !(r0 >= 0.0f)) {
                    continue;
                }

                if (invN1x < 0.0f) {
                    float x = r1 * invN1x;
                    if (x > sMin + 1.0f) {
                        if (x > sMax + 1.0f) continue;
                        int lo = (int) x - 1;
                        if (lo > sMin) sMin = lo;
                    }
                } else if (invN1x > 0.0f) {
                    float x = r1 * invN1x;
                    if (x < sMax - 1.0f) {
                        if (x < sMin - 1.0f) continue;
                        int hi = (int) (x + 2.0f);
                        if (hi < sMax) sMax = hi;
                    }
                } else if (n1x == 0.0f && !(r1 >= 0.0f)) {
                    continue;
                }

                if (invN2x < 0.0f) {
                    float x = r2 * invN2x;
                    if (x > sMin + 1.0f) {
                        if (x > sMax + 1.0f) continue;
                        int lo = (int) x - 1;
                        if (lo > sMin) sMin = lo;
                    }
                } else if (invN2x > 0.0f) {
                    float x = r2 * invN2x;
                    if (x < sMax - 1.0f) {
                        if (x < sMin - 1.0f) continue;
                        int hi = (int) (x + 2.0f);
                        if (hi < sMax) sMax = hi;
                    }
                } else if (n2x == 0.0f && !(r2 >= 0.0f)) {
                    continue;
                }

                if (invN3x < 0.0f) {
                    float x = r3 * invN3x;
                    if (x > sMin + 1.0f) {
                        if (x > sMax + 1.0f) continue;
                        int lo = (int) x - 1;
                        if (lo > sMin) sMin = lo;
                    }
                } else if (invN3x > 0.0f) {
                    float x = r3 * invN3x;
                    if (x < sMax - 1.0f) {
                        if (x < sMin - 1.0f) continue;
                        int hi = (int) (x + 2.0f);
                        if (hi < sMax) sMax = hi;
                    }
                } else if (n3x == 0.0f && !(r3 >= 0.0f)) {
                    continue;
                }

                if (sMin > sMax) {
                    continue;
                }

                float rz = zConst + dzdy * fpy;
                int rowBase = py * width;

                int inMin = (sMin == minPx) ? sMin : (sMin + 2);
                int inMax = (sMax == maxPx) ? sMax : (sMax - 2);
                if (finiteDepth && inMax - inMin + 1 >= LANES) {
                    float fInMin = (float) inMin;
                    float fInMax = (float) inMax;
                    if ((n0x >= 0.0f ? (fInMin * n0x + r0 >= 0.0f) : (fInMax * n0x + r0 >= 0.0f))
                            && (n1x >= 0.0f ? (fInMin * n1x + r1 >= 0.0f) : (fInMax * n1x + r1 >= 0.0f))
                            && (n2x >= 0.0f ? (fInMin * n2x + r2 >= 0.0f) : (fInMax * n2x + r2 >= 0.0f))
                            && (n3x >= 0.0f ? (fInMin * n3x + r3 >= 0.0f) : (fInMax * n3x + r3 >= 0.0f))) {

                        for (int px = sMin; px < inMin; px++) {
                            float fpx = (float) px;
                            if (fpx * n0x + r0 >= 0.0f
                                    && fpx * n1x + r1 >= 0.0f
                                    && fpx * n2x + r2 >= 0.0f
                                    && fpx * n3x + r3 >= 0.0f) {
                                float z = Math.min(Math.max(fpx * dzdx + rz, 0.0f), quadMaxZ);
                                int rowOff = rowBase + px;
                                if (z < base[rowOff]) {
                                    base[rowOff] = z;
                                    if (z < minD) minD = z;
                                }
                            }
                        }

                        int px = inMin;
                        int vecLimit = inMax - LANES + 1;
                        FloatVector vRz = FloatVector.broadcast(SPECIES, rz);
                        FloatVector vPx = FloatVector.broadcast(SPECIES, fInMin).add(vLaneOff);
                        for (; px <= vecLimit; px += LANES) {
                            FloatVector vz = vPx.mul(vDzdx).add(vRz).max(vZero).min(vQuadMaxZ);
                            int rowOff = rowBase + px;
                            FloatVector.fromArray(SPECIES, base, rowOff).min(vz).intoArray(base, rowOff);
                            vMinD = vMinD.min(vz);
                            vPx = vPx.add(vStep);
                        }
                        if (px <= inMax && px <= width - LANES) {
                            int rem = inMax - px + 1;
                            VectorMask<Float> tailMask = VectorMask.fromLong(SPECIES, (1L << rem) - 1L);
                            FloatVector vz = vPx.mul(vDzdx).add(vRz).max(vZero).min(vQuadMaxZ);
                            int rowOff = rowBase + px;
                            FloatVector vOld = FloatVector.fromArray(SPECIES, base, rowOff);
                            vOld.blend(vOld.min(vz), tailMask).intoArray(base, rowOff);
                            vMinD = vMinD.min(vMinD.blend(vz, tailMask));
                            px = inMax + 1;
                        }
                        for (; px <= inMax; px++) {
                            float z = Math.min(Math.max((float) px * dzdx + rz, 0.0f), quadMaxZ);
                            int rowOff = rowBase + px;
                            if (z < base[rowOff]) {
                                base[rowOff] = z;
                                if (z < minD) minD = z;
                            }
                        }

                        for (int rpx = inMax + 1; rpx <= sMax; rpx++) {
                            float fpx = (float) rpx;
                            if (fpx * n0x + r0 >= 0.0f
                                    && fpx * n1x + r1 >= 0.0f
                                    && fpx * n2x + r2 >= 0.0f
                                    && fpx * n3x + r3 >= 0.0f) {
                                float z = Math.min(Math.max(fpx * dzdx + rz, 0.0f), quadMaxZ);
                                int rowOff = rowBase + rpx;
                                if (z < base[rowOff]) {
                                    base[rowOff] = z;
                                    if (z < minD) minD = z;
                                }
                            }
                        }
                        continue;
                    }
                }

                int px = sMin;
                int vecLimit = sMax - LANES + 1;
                if (px <= width - LANES && (sMax - px + 1) >= 4) {
                    FloatVector vR0 = FloatVector.broadcast(SPECIES, r0);
                    FloatVector vR1 = FloatVector.broadcast(SPECIES, r1);
                    FloatVector vR2 = FloatVector.broadcast(SPECIES, r2);
                    FloatVector vR3 = FloatVector.broadcast(SPECIES, r3);
                    FloatVector vRz = FloatVector.broadcast(SPECIES, rz);
                    FloatVector vPx = FloatVector.broadcast(SPECIES, (float) px).add(vLaneOff);
                    for (; px <= vecLimit; px += LANES) {
                        VectorMask<Float> mask = vPx.mul(vN0x).add(vR0).compare(VectorOperators.GE, vZero)
                                .and(vPx.mul(vN1x).add(vR1).compare(VectorOperators.GE, vZero))
                                .and(vPx.mul(vN2x).add(vR2).compare(VectorOperators.GE, vZero))
                                .and(vPx.mul(vN3x).add(vR3).compare(VectorOperators.GE, vZero));
                        if (mask.anyTrue()) {
                            FloatVector vz = vPx.mul(vDzdx).add(vRz).max(vZero).min(vQuadMaxZ);
                            int rowOff = rowBase + px;
                            FloatVector vOld = FloatVector.fromArray(SPECIES, base, rowOff);
                            VectorMask<Float> writeMask = mask.and(vz.compare(VectorOperators.LT, vOld));
                            if (writeMask.anyTrue()) {
                                vOld.blend(vz, writeMask).intoArray(base, rowOff);
                                vMinD = vMinD.min(vMinD.blend(vz, writeMask));
                            }
                        }
                        vPx = vPx.add(vStep);
                    }
                    if (px <= sMax && px <= width - LANES) {
                        int rem = sMax - px + 1;
                        VectorMask<Float> mask = VectorMask.fromLong(SPECIES, (1L << rem) - 1L)
                                .and(vPx.mul(vN0x).add(vR0).compare(VectorOperators.GE, vZero))
                                .and(vPx.mul(vN1x).add(vR1).compare(VectorOperators.GE, vZero))
                                .and(vPx.mul(vN2x).add(vR2).compare(VectorOperators.GE, vZero))
                                .and(vPx.mul(vN3x).add(vR3).compare(VectorOperators.GE, vZero));
                        if (mask.anyTrue()) {
                            FloatVector vz = vPx.mul(vDzdx).add(vRz).max(vZero).min(vQuadMaxZ);
                            int rowOff = rowBase + px;
                            FloatVector vOld = FloatVector.fromArray(SPECIES, base, rowOff);
                            VectorMask<Float> writeMask = mask.and(vz.compare(VectorOperators.LT, vOld));
                            if (writeMask.anyTrue()) {
                                vOld.blend(vz, writeMask).intoArray(base, rowOff);
                                vMinD = vMinD.min(vMinD.blend(vz, writeMask));
                            }
                        }
                        px = sMax + 1;
                    }
                }
                for (; px <= sMax; px++) {
                    float fpx = (float) px;
                    if (fpx * n0x + r0 >= 0.0f
                            && fpx * n1x + r1 >= 0.0f
                            && fpx * n2x + r2 >= 0.0f
                            && fpx * n3x + r3 >= 0.0f) {
                        float z = Math.min(Math.max(fpx * dzdx + rz, 0.0f), quadMaxZ);
                        int rowOff = rowBase + px;
                        if (z < base[rowOff]) {
                            base[rowOff] = z;
                            if (z < minD) minD = z;
                        }
                    }
                }
            }
            float vecMin = vMinD.reduceLanes(VectorOperators.MIN);
            return vecMin < minD ? vecMin : minD;
        }

        static void downsampleLevel2x2(float[] data, int srcOff, int dstOff, int sw, int dw, int dh) {
            final int vecLimit = dw - LANES;
            final int stride2 = LANES << 1;
            for (int y = 0; y < dh; y++) {
                int r0 = srcOff + (y << 1) * sw;
                int r1 = r0 + sw;
                int dRow = dstOff + y * dw;
                int x = 0;
                int sx = 0;
                for (; x <= vecLimit; x += LANES, sx += stride2) {
                    FloatVector v0 = FloatVector.fromArray(SPECIES, data, r0 + sx)
                            .max(FloatVector.fromArray(SPECIES, data, r1 + sx));
                    FloatVector v1 = FloatVector.fromArray(SPECIES, data, r0 + sx + LANES)
                            .max(FloatVector.fromArray(SPECIES, data, r1 + sx + LANES));
                    FloatVector even = v0.rearrange(SHUFFLE_EVEN, v1);
                    FloatVector odd = v0.rearrange(SHUFFLE_ODD, v1);
                    even.max(odd).intoArray(data, dRow + x);
                }
                for (; x < dw; x++) {
                    int sx0 = x << 1;
                    float m0 = Math.max(data[r0 + sx0], data[r0 + sx0 + 1]);
                    float m1 = Math.max(data[r1 + sx0], data[r1 + sx0 + 1]);
                    data[dRow + x] = Math.max(m0, m1);
                }
            }
        }

        static int testCubesOccludedSoA(
                ProofGrid g, float[] cx, float[] cy, float[] cz, float[] r,
                int count, byte[] outOccluded) {
            final float[] sFx0 = g.scratchFx0;
            final float[] sFx1 = g.scratchFx1;
            final float[] sFy0 = g.scratchFy0;
            final float[] sFy1 = g.scratchFy1;
            final float[] sTestZ = g.scratchTestZ;
            final float[] mipData = g.mipData;
            final int[] mipOffsets = g.mipOffsets;
            final int[] mipWidthShifts = g.mipWidthShifts;
            final int maxLevel = g.maxLevel;
            final float fMaxX = g.fMaxX;
            final float fMaxY = g.fMaxY;
            final int maxXIdx = g.maxXIdx;
            final int maxYIdx = g.maxYIdx;

            int culled = 0;
            int limit = SPECIES.loopBound(count);
            int i = 0;

            for (; i < limit; i += LANES) {
                long masks = evalCubesChunk(g, cx, cy, cz, r, i, sFx0, sFx1, sFy0, sFy1, sTestZ);
                long occBits = masks & 0xFFFF_FFFFL;
                long hizBits = masks >>> 32;
                while (hizBits != 0L) {
                    int k = Long.numberOfTrailingZeros(hizBits);
                    hizBits &= hizBits - 1L;
                    if (testHiZFloatInline(mipData, mipOffsets, mipWidthShifts, maxLevel,
                            fMaxX, fMaxY, maxXIdx, maxYIdx,
                            sFx0[k], sFy0[k], sFx1[k], sFy1[k], sTestZ[k])) {
                        occBits |= (1L << k);
                    }
                }
                scatterMaskBits(outOccluded, i, occBits, LANES);
                culled += Long.bitCount(occBits);
            }
            for (; i < count; i++) {
                boolean occ = g.isCubeOccluded(cx[i], cy[i], cz[i], r[i]);
                outOccluded[i] = occ ? (byte) 1 : (byte) 0;
                if (occ) culled++;
            }
            return culled;
        }

        private static long evalCubesChunk(
                ProofGrid g,
                float[] cx, float[] cy, float[] cz, float[] r, int offset,
                float[] sFx0, float[] sFx1, float[] sFy0, float[] sFy1, float[] sTestZ) {
            final float[] m = g.vp;
            final FloatVector vx = FloatVector.fromArray(SPECIES, cx, offset);
            final FloatVector vy = FloatVector.fromArray(SPECIES, cy, offset);
            final FloatVector vz = FloatVector.fromArray(SPECIES, cz, offset);
            final FloatVector vr = FloatVector.fromArray(SPECIES, r, offset);

            final FloatVector ccw = vx.mul(m[3]).add(vy.mul(m[7])).add(vz.mul(m[11])).add(m[15]);
            final FloatVector hw = vr.mul(g.sumAbsW);
            final FloatVector wMin = ccw.sub(hw);
            final VectorMask<Float> validW = wMin.compare(VectorOperators.GT, NEAR_W_EPS);

            final FloatVector vNear = FloatVector.broadcast(SPECIES, NEAR_W_EPS);
            final FloatVector one = FloatVector.broadcast(SPECIES, 1.0f);
            final FloatVector invWMin = one.div(vNear.blend(wMin, validW));
            final FloatVector invWMax = one.div(vNear.blend(ccw.add(hw), validW));

            final FloatVector ccx = vx.mul(m[0]).add(vy.mul(m[4])).add(vz.mul(m[8])).add(m[12]);
            final FloatVector hx = vr.mul(g.sumAbsX);
            final FloatVector xLo = ccx.sub(hx);
            final FloatVector xHi = ccx.add(hx);
            final FloatVector minNx = xLo.mul(invWMin.blend(invWMax, xLo.compare(VectorOperators.GE, 0.0f)));
            final FloatVector maxNx = xHi.mul(invWMax.blend(invWMin, xHi.compare(VectorOperators.GE, 0.0f)));
            final FloatVector fx0 = minNx.add(1.0f).mul(g.halfW).sub(EDGE_EPS);
            final FloatVector fx1 = maxNx.add(1.0f).mul(g.halfW).add(EDGE_EPS);

            final FloatVector ccy = vx.mul(m[1]).add(vy.mul(m[5])).add(vz.mul(m[9])).add(m[13]);
            final FloatVector hy = vr.mul(g.sumAbsY);
            final FloatVector yLo = ccy.sub(hy);
            final FloatVector yHi = ccy.add(hy);
            final FloatVector minNy = yLo.mul(invWMin.blend(invWMax, yLo.compare(VectorOperators.GE, 0.0f)));
            final FloatVector maxNy = yHi.mul(invWMax.blend(invWMin, yHi.compare(VectorOperators.GE, 0.0f)));
            final FloatVector fy0 = minNy.add(1.0f).mul(g.halfH).sub(EDGE_EPS);
            final FloatVector fy1 = maxNy.add(1.0f).mul(g.halfH).add(EDGE_EPS);

            final VectorMask<Float> offMask = fx1.compare(VectorOperators.LT, 0.0f)
                    .or(fx0.compare(VectorOperators.GE, g.fWidth))
                    .or(fy1.compare(VectorOperators.LT, 0.0f))
                    .or(fy0.compare(VectorOperators.GE, g.fHeight));

            final long offBits = validW.and(offMask).toLong();
            final VectorMask<Float> onScreen = validW.andNot(offMask);

            final float slopeK = g.zSlopeK;
            final FloatVector ccz = vx.mul(m[2]).add(vy.mul(m[6])).add(vz.mul(m[10])).add(m[14]);
            final FloatVector uMin = ccz.sub(ccw.mul(slopeK)).sub(vr.mul(g.resAbsZ));
            final FloatVector minNdcZ = uMin.mul(
                    invWMin.blend(invWMax, uMin.compare(VectorOperators.GE, 0.0f))).add(slopeK);
            final FloatVector testZ = minNdcZ.mul(g.zMapScale).add(g.zMapBias).sub(DEPTH_EPS);
            final long hizBits = onScreen.and(testZ.compare(VectorOperators.GT, g.gridMinDepth)).toLong();

            if (hizBits != 0L) {
                fx0.intoArray(sFx0, 0);
                fx1.intoArray(sFx1, 0);
                fy0.intoArray(sFy0, 0);
                fy1.intoArray(sFy1, 0);
                testZ.intoArray(sTestZ, 0);
            }
            return (offBits & 0xFFFF_FFFFL) | (hizBits << 32);
        }

        static int testBoxesOccludedBatch(
                ProofGrid g,
                float[] minX, float[] minY, float[] minZ,
                float[] maxX, float[] maxY, float[] maxZ,
                int count, byte[] outOccluded) {
            final float[] sFx0 = g.scratchFx0;
            final float[] sFx1 = g.scratchFx1;
            final float[] sFy0 = g.scratchFy0;
            final float[] sFy1 = g.scratchFy1;
            final float[] sTestZ = g.scratchTestZ;
            final float[] mipData = g.mipData;
            final int[] mipOffsets = g.mipOffsets;
            final int[] mipWidthShifts = g.mipWidthShifts;
            final int maxLevel = g.maxLevel;
            final float fMaxX = g.fMaxX;
            final float fMaxY = g.fMaxY;
            final int maxXIdx = g.maxXIdx;
            final int maxYIdx = g.maxYIdx;

            int culled = 0;
            int limit = SPECIES.loopBound(count);
            int i = 0;

            for (; i < limit; i += LANES) {
                long masks = evalBoxesGeneralChunk(g, minX, minY, minZ, maxX, maxY, maxZ, i,
                        sFx0, sFx1, sFy0, sFy1, sTestZ);
                long occBits = masks & 0xFFFF_FFFFL;
                long hizBits = masks >>> 32;
                while (hizBits != 0L) {
                    int k = Long.numberOfTrailingZeros(hizBits);
                    hizBits &= hizBits - 1L;
                    if (testHiZFloatInline(mipData, mipOffsets, mipWidthShifts, maxLevel,
                            fMaxX, fMaxY, maxXIdx, maxYIdx,
                            sFx0[k], sFy0[k], sFx1[k], sFy1[k], sTestZ[k])) {
                        occBits |= (1L << k);
                    }
                }
                scatterMaskBits(outOccluded, i, occBits, LANES);
                culled += Long.bitCount(occBits);
            }
            for (; i < count; i++) {
                boolean occ = g.isBoxIntervalOccluded(minX[i], minY[i], minZ[i], maxX[i], maxY[i], maxZ[i]);
                outOccluded[i] = occ ? (byte) 1 : (byte) 0;
                if (occ) culled++;
            }
            return culled;
        }

        static int testAabbsVisibilityBatch(
                ProofGrid g, SimdFrustum f,
                float[] minX, float[] minY, float[] minZ,
                float[] maxX, float[] maxY, float[] maxZ,
                int count, byte[] outVisible) {
            if (f == null) {
                return runAabbsNoFrustumMask(g, minX, minY, minZ, maxX, maxY, maxZ, count, outVisible);
            }
            if (g.frustumMatchesSidePlanes(f)) {
                return runAabbsMatchedMask(g, f, minX, minY, minZ, maxX, maxY, maxZ, count, outVisible);
            }
            return runAabbsGeneralFrustumMask(g, f, minX, minY, minZ, maxX, maxY, maxZ, count, outVisible);
        }

        static int compactVisibleAabbsBatch(
                ProofGrid g, SimdFrustum f,
                float[] minX, float[] minY, float[] minZ,
                float[] maxX, float[] maxY, float[] maxZ,
                int count, int[] outVisibleIndices) {
            if (f == null) {
                return runAabbsNoFrustumCompact(g, minX, minY, minZ, maxX, maxY, maxZ, count, outVisibleIndices);
            }
            if (g.frustumMatchesSidePlanes(f)) {
                return runAabbsMatchedCompact(g, f, minX, minY, minZ, maxX, maxY, maxZ, count, outVisibleIndices);
            }
            return runAabbsGeneralFrustumCompact(g, f, minX, minY, minZ, maxX, maxY, maxZ, count, outVisibleIndices);
        }

        private static int runAabbsMatchedMask(
                ProofGrid g, SimdFrustum f,
                float[] minX, float[] minY, float[] minZ,
                float[] maxX, float[] maxY, float[] maxZ,
                int count, byte[] outVisible) {
            final float fnx0 = f.nx(0), fny0 = f.ny(0), fnz0 = f.nz(0), fd0 = f.d(0);
            final float fnx1 = f.nx(1), fny1 = f.ny(1), fnz1 = f.nz(1), fd1 = f.d(1);
            final float fnx2 = f.nx(2), fny2 = f.ny(2), fnz2 = f.nz(2), fd2 = f.d(2);
            final float fnx3 = f.nx(3), fny3 = f.ny(3), fnz3 = f.nz(3), fd3 = f.d(3);
            final float fnx4 = f.nx(4), fny4 = f.ny(4), fnz4 = f.nz(4), fd4 = f.d(4);
            final float fnx5 = f.nx(5), fny5 = f.ny(5), fnz5 = f.nz(5), fd5 = f.d(5);
            final float[] px0 = fnx0 < 0f ? minX : maxX, py0 = fny0 < 0f ? minY : maxY, pz0 = fnz0 < 0f ? minZ : maxZ;
            final float[] px1 = fnx1 < 0f ? minX : maxX, py1 = fny1 < 0f ? minY : maxY, pz1 = fnz1 < 0f ? minZ : maxZ;
            final float[] px2 = fnx2 < 0f ? minX : maxX, py2 = fny2 < 0f ? minY : maxY, pz2 = fnz2 < 0f ? minZ : maxZ;
            final float[] px3 = fnx3 < 0f ? minX : maxX, py3 = fny3 < 0f ? minY : maxY, pz3 = fnz3 < 0f ? minZ : maxZ;
            final float[] px4 = fnx4 < 0f ? minX : maxX, py4 = fny4 < 0f ? minY : maxY, pz4 = fnz4 < 0f ? minZ : maxZ;
            final float[] px5 = fnx5 < 0f ? minX : maxX, py5 = fny5 < 0f ? minY : maxY, pz5 = fnz5 < 0f ? minZ : maxZ;

            final float[] sFx0 = g.scratchFx0, sFx1 = g.scratchFx1, sFy0 = g.scratchFy0, sFy1 = g.scratchFy1;
            final float[] sTestZ = g.scratchTestZ;
            final float[] mipData = g.mipData;
            final int[] mipOffsets = g.mipOffsets;
            final int[] mipWidthShifts = g.mipWidthShifts;
            final int maxLevel = g.maxLevel;
            final float fMaxX = g.fMaxX, fMaxY = g.fMaxY;
            final int maxXIdx = g.maxXIdx, maxYIdx = g.maxYIdx;

            int visible = 0;
            int limit = SPECIES.loopBound(count);
            int i = 0;

            for (; i < limit; i += LANES) {
                long visBits = evalFrustum3Planes(
                        px0, py0, pz0, fnx0, fny0, fnz0, fd0,
                        px1, py1, pz1, fnx1, fny1, fnz1, fd1,
                        px2, py2, pz2, fnx2, fny2, fnz2, fd2, i);
                if (visBits != 0L) {
                    visBits &= evalFrustum3Planes(
                            px3, py3, pz3, fnx3, fny3, fnz3, fd3,
                            px4, py4, pz4, fnx4, fny4, fnz4, fd4,
                            px5, py5, pz5, fnx5, fny5, fnz5, fd5, i);
                }
                if (visBits != 0L) {
                    long maybeBehind = visBits & evalBoxesDepthPretestChunk(g, minX, minY, minZ, maxX, maxY, maxZ, i);
                    if (maybeBehind != 0L) {
                        long hizBits = maybeBehind & evalBoxesMatchedHiZChunk(
                                g, minX, minY, minZ, maxX, maxY, maxZ, i, sFx0, sFx1, sFy0, sFy1, sTestZ);
                        while (hizBits != 0L) {
                            int k = Long.numberOfTrailingZeros(hizBits);
                            hizBits &= hizBits - 1L;
                            if (testHiZFloatInline(mipData, mipOffsets, mipWidthShifts, maxLevel,
                                    fMaxX, fMaxY, maxXIdx, maxYIdx,
                                    sFx0[k], sFy0[k], sFx1[k], sFy1[k], sTestZ[k])) {
                                visBits &= ~(1L << k);
                            }
                        }
                    }
                }
                scatterMaskBits(outVisible, i, visBits, LANES);
                visible += Long.bitCount(visBits);
            }
            for (; i < count; i++) {
                boolean v = g.isAabbVisible(f, minX[i], minY[i], minZ[i], maxX[i], maxY[i], maxZ[i]);
                outVisible[i] = v ? (byte) 1 : (byte) 0;
                if (v) visible++;
            }
            return visible;
        }

        private static int runAabbsMatchedCompact(
                ProofGrid g, SimdFrustum f,
                float[] minX, float[] minY, float[] minZ,
                float[] maxX, float[] maxY, float[] maxZ,
                int count, int[] outVisibleIndices) {
            final float fnx0 = f.nx(0), fny0 = f.ny(0), fnz0 = f.nz(0), fd0 = f.d(0);
            final float fnx1 = f.nx(1), fny1 = f.ny(1), fnz1 = f.nz(1), fd1 = f.d(1);
            final float fnx2 = f.nx(2), fny2 = f.ny(2), fnz2 = f.nz(2), fd2 = f.d(2);
            final float fnx3 = f.nx(3), fny3 = f.ny(3), fnz3 = f.nz(3), fd3 = f.d(3);
            final float fnx4 = f.nx(4), fny4 = f.ny(4), fnz4 = f.nz(4), fd4 = f.d(4);
            final float fnx5 = f.nx(5), fny5 = f.ny(5), fnz5 = f.nz(5), fd5 = f.d(5);
            final float[] px0 = fnx0 < 0f ? minX : maxX, py0 = fny0 < 0f ? minY : maxY, pz0 = fnz0 < 0f ? minZ : maxZ;
            final float[] px1 = fnx1 < 0f ? minX : maxX, py1 = fny1 < 0f ? minY : maxY, pz1 = fnz1 < 0f ? minZ : maxZ;
            final float[] px2 = fnx2 < 0f ? minX : maxX, py2 = fny2 < 0f ? minY : maxY, pz2 = fnz2 < 0f ? minZ : maxZ;
            final float[] px3 = fnx3 < 0f ? minX : maxX, py3 = fny3 < 0f ? minY : maxY, pz3 = fnz3 < 0f ? minZ : maxZ;
            final float[] px4 = fnx4 < 0f ? minX : maxX, py4 = fny4 < 0f ? minY : maxY, pz4 = fnz4 < 0f ? minZ : maxZ;
            final float[] px5 = fnx5 < 0f ? minX : maxX, py5 = fny5 < 0f ? minY : maxY, pz5 = fnz5 < 0f ? minZ : maxZ;

            final float[] sFx0 = g.scratchFx0, sFx1 = g.scratchFx1, sFy0 = g.scratchFy0, sFy1 = g.scratchFy1;
            final float[] sTestZ = g.scratchTestZ;
            final float[] mipData = g.mipData;
            final int[] mipOffsets = g.mipOffsets;
            final int[] mipWidthShifts = g.mipWidthShifts;
            final int maxLevel = g.maxLevel;
            final float fMaxX = g.fMaxX, fMaxY = g.fMaxY;
            final int maxXIdx = g.maxXIdx, maxYIdx = g.maxYIdx;

            int visible = 0;
            int limit = SPECIES.loopBound(count);
            int i = 0;

            for (; i < limit; i += LANES) {
                long visBits = evalFrustum3Planes(
                        px0, py0, pz0, fnx0, fny0, fnz0, fd0,
                        px1, py1, pz1, fnx1, fny1, fnz1, fd1,
                        px2, py2, pz2, fnx2, fny2, fnz2, fd2, i);
                if (visBits != 0L) {
                    visBits &= evalFrustum3Planes(
                            px3, py3, pz3, fnx3, fny3, fnz3, fd3,
                            px4, py4, pz4, fnx4, fny4, fnz4, fd4,
                            px5, py5, pz5, fnx5, fny5, fnz5, fd5, i);
                }
                if (visBits == 0L) continue;

                long maybeBehind = visBits & evalBoxesDepthPretestChunk(g, minX, minY, minZ, maxX, maxY, maxZ, i);
                if (maybeBehind != 0L) {
                    long hizBits = maybeBehind & evalBoxesMatchedHiZChunk(
                            g, minX, minY, minZ, maxX, maxY, maxZ, i, sFx0, sFx1, sFy0, sFy1, sTestZ);
                    while (hizBits != 0L) {
                        int k = Long.numberOfTrailingZeros(hizBits);
                        hizBits &= hizBits - 1L;
                        if (testHiZFloatInline(mipData, mipOffsets, mipWidthShifts, maxLevel,
                                fMaxX, fMaxY, maxXIdx, maxYIdx,
                                sFx0[k], sFy0[k], sFx1[k], sFy1[k], sTestZ[k])) {
                            visBits &= ~(1L << k);
                        }
                    }
                }
                while (visBits != 0L) {
                    int k = Long.numberOfTrailingZeros(visBits);
                    visBits &= visBits - 1L;
                    outVisibleIndices[visible++] = i + k;
                }
            }
            for (; i < count; i++) {
                if (g.isAabbVisible(f, minX[i], minY[i], minZ[i], maxX[i], maxY[i], maxZ[i])) {
                    outVisibleIndices[visible++] = i;
                }
            }
            return visible;
        }

        private static int runAabbsGeneralFrustumMask(
                ProofGrid g, SimdFrustum f,
                float[] minX, float[] minY, float[] minZ,
                float[] maxX, float[] maxY, float[] maxZ,
                int count, byte[] outVisible) {
            final float fnx0 = f.nx(0), fny0 = f.ny(0), fnz0 = f.nz(0), fd0 = f.d(0);
            final float fnx1 = f.nx(1), fny1 = f.ny(1), fnz1 = f.nz(1), fd1 = f.d(1);
            final float fnx2 = f.nx(2), fny2 = f.ny(2), fnz2 = f.nz(2), fd2 = f.d(2);
            final float fnx3 = f.nx(3), fny3 = f.ny(3), fnz3 = f.nz(3), fd3 = f.d(3);
            final float fnx4 = f.nx(4), fny4 = f.ny(4), fnz4 = f.nz(4), fd4 = f.d(4);
            final float fnx5 = f.nx(5), fny5 = f.ny(5), fnz5 = f.nz(5), fd5 = f.d(5);
            final float[] px0 = fnx0 < 0f ? minX : maxX, py0 = fny0 < 0f ? minY : maxY, pz0 = fnz0 < 0f ? minZ : maxZ;
            final float[] px1 = fnx1 < 0f ? minX : maxX, py1 = fny1 < 0f ? minY : maxY, pz1 = fnz1 < 0f ? minZ : maxZ;
            final float[] px2 = fnx2 < 0f ? minX : maxX, py2 = fny2 < 0f ? minY : maxY, pz2 = fnz2 < 0f ? minZ : maxZ;
            final float[] px3 = fnx3 < 0f ? minX : maxX, py3 = fny3 < 0f ? minY : maxY, pz3 = fnz3 < 0f ? minZ : maxZ;
            final float[] px4 = fnx4 < 0f ? minX : maxX, py4 = fny4 < 0f ? minY : maxY, pz4 = fnz4 < 0f ? minZ : maxZ;
            final float[] px5 = fnx5 < 0f ? minX : maxX, py5 = fny5 < 0f ? minY : maxY, pz5 = fnz5 < 0f ? minZ : maxZ;

            final float[] sFx0 = g.scratchFx0, sFx1 = g.scratchFx1, sFy0 = g.scratchFy0, sFy1 = g.scratchFy1;
            final float[] sTestZ = g.scratchTestZ;
            final float[] mipData = g.mipData;
            final int[] mipOffsets = g.mipOffsets;
            final int[] mipWidthShifts = g.mipWidthShifts;
            final int maxLevel = g.maxLevel;
            final float fMaxX = g.fMaxX, fMaxY = g.fMaxY;
            final int maxXIdx = g.maxXIdx, maxYIdx = g.maxYIdx;

            int visible = 0;
            int limit = SPECIES.loopBound(count);
            int i = 0;

            for (; i < limit; i += LANES) {
                long visBits = evalFrustum3Planes(
                        px0, py0, pz0, fnx0, fny0, fnz0, fd0,
                        px1, py1, pz1, fnx1, fny1, fnz1, fd1,
                        px2, py2, pz2, fnx2, fny2, fnz2, fd2, i);
                if (visBits != 0L) {
                    visBits &= evalFrustum3Planes(
                            px3, py3, pz3, fnx3, fny3, fnz3, fd3,
                            px4, py4, pz4, fnx4, fny4, fnz4, fd4,
                            px5, py5, pz5, fnx5, fny5, fnz5, fd5, i);
                }
                if (visBits != 0L) {
                    long masks = evalBoxesGeneralChunk(
                            g, minX, minY, minZ, maxX, maxY, maxZ, i, sFx0, sFx1, sFy0, sFy1, sTestZ);
                    visBits &= ~(masks & 0xFFFF_FFFFL);
                    long hizBits = visBits & (masks >>> 32);
                    while (hizBits != 0L) {
                        int k = Long.numberOfTrailingZeros(hizBits);
                        hizBits &= hizBits - 1L;
                        if (testHiZFloatInline(mipData, mipOffsets, mipWidthShifts, maxLevel,
                                fMaxX, fMaxY, maxXIdx, maxYIdx,
                                sFx0[k], sFy0[k], sFx1[k], sFy1[k], sTestZ[k])) {
                            visBits &= ~(1L << k);
                        }
                    }
                }
                scatterMaskBits(outVisible, i, visBits, LANES);
                visible += Long.bitCount(visBits);
            }
            for (; i < count; i++) {
                boolean v = g.isAabbVisible(f, minX[i], minY[i], minZ[i], maxX[i], maxY[i], maxZ[i]);
                outVisible[i] = v ? (byte) 1 : (byte) 0;
                if (v) visible++;
            }
            return visible;
        }

        private static int runAabbsGeneralFrustumCompact(
                ProofGrid g, SimdFrustum f,
                float[] minX, float[] minY, float[] minZ,
                float[] maxX, float[] maxY, float[] maxZ,
                int count, int[] outVisibleIndices) {
            final float fnx0 = f.nx(0), fny0 = f.ny(0), fnz0 = f.nz(0), fd0 = f.d(0);
            final float fnx1 = f.nx(1), fny1 = f.ny(1), fnz1 = f.nz(1), fd1 = f.d(1);
            final float fnx2 = f.nx(2), fny2 = f.ny(2), fnz2 = f.nz(2), fd2 = f.d(2);
            final float fnx3 = f.nx(3), fny3 = f.ny(3), fnz3 = f.nz(3), fd3 = f.d(3);
            final float fnx4 = f.nx(4), fny4 = f.ny(4), fnz4 = f.nz(4), fd4 = f.d(4);
            final float fnx5 = f.nx(5), fny5 = f.ny(5), fnz5 = f.nz(5), fd5 = f.d(5);
            final float[] px0 = fnx0 < 0f ? minX : maxX, py0 = fny0 < 0f ? minY : maxY, pz0 = fnz0 < 0f ? minZ : maxZ;
            final float[] px1 = fnx1 < 0f ? minX : maxX, py1 = fny1 < 0f ? minY : maxY, pz1 = fnz1 < 0f ? minZ : maxZ;
            final float[] px2 = fnx2 < 0f ? minX : maxX, py2 = fny2 < 0f ? minY : maxY, pz2 = fnz2 < 0f ? minZ : maxZ;
            final float[] px3 = fnx3 < 0f ? minX : maxX, py3 = fny3 < 0f ? minY : maxY, pz3 = fnz3 < 0f ? minZ : maxZ;
            final float[] px4 = fnx4 < 0f ? minX : maxX, py4 = fny4 < 0f ? minY : maxY, pz4 = fnz4 < 0f ? minZ : maxZ;
            final float[] px5 = fnx5 < 0f ? minX : maxX, py5 = fny5 < 0f ? minY : maxY, pz5 = fnz5 < 0f ? minZ : maxZ;

            final float[] sFx0 = g.scratchFx0, sFx1 = g.scratchFx1, sFy0 = g.scratchFy0, sFy1 = g.scratchFy1;
            final float[] sTestZ = g.scratchTestZ;
            final float[] mipData = g.mipData;
            final int[] mipOffsets = g.mipOffsets;
            final int[] mipWidthShifts = g.mipWidthShifts;
            final int maxLevel = g.maxLevel;
            final float fMaxX = g.fMaxX, fMaxY = g.fMaxY;
            final int maxXIdx = g.maxXIdx, maxYIdx = g.maxYIdx;

            int visible = 0;
            int limit = SPECIES.loopBound(count);
            int i = 0;

            for (; i < limit; i += LANES) {
                long visBits = evalFrustum3Planes(
                        px0, py0, pz0, fnx0, fny0, fnz0, fd0,
                        px1, py1, pz1, fnx1, fny1, fnz1, fd1,
                        px2, py2, pz2, fnx2, fny2, fnz2, fd2, i);
                if (visBits != 0L) {
                    visBits &= evalFrustum3Planes(
                            px3, py3, pz3, fnx3, fny3, fnz3, fd3,
                            px4, py4, pz4, fnx4, fny4, fnz4, fd4,
                            px5, py5, pz5, fnx5, fny5, fnz5, fd5, i);
                }
                if (visBits == 0L) continue;

                long masks = evalBoxesGeneralChunk(
                        g, minX, minY, minZ, maxX, maxY, maxZ, i, sFx0, sFx1, sFy0, sFy1, sTestZ);
                visBits &= ~(masks & 0xFFFF_FFFFL);
                long hizBits = visBits & (masks >>> 32);
                while (hizBits != 0L) {
                    int k = Long.numberOfTrailingZeros(hizBits);
                    hizBits &= hizBits - 1L;
                    if (testHiZFloatInline(mipData, mipOffsets, mipWidthShifts, maxLevel,
                            fMaxX, fMaxY, maxXIdx, maxYIdx,
                            sFx0[k], sFy0[k], sFx1[k], sFy1[k], sTestZ[k])) {
                        visBits &= ~(1L << k);
                    }
                }
                while (visBits != 0L) {
                    int k = Long.numberOfTrailingZeros(visBits);
                    visBits &= visBits - 1L;
                    outVisibleIndices[visible++] = i + k;
                }
            }
            for (; i < count; i++) {
                if (g.isAabbVisible(f, minX[i], minY[i], minZ[i], maxX[i], maxY[i], maxZ[i])) {
                    outVisibleIndices[visible++] = i;
                }
            }
            return visible;
        }

        private static int runAabbsNoFrustumMask(
                ProofGrid g,
                float[] minX, float[] minY, float[] minZ,
                float[] maxX, float[] maxY, float[] maxZ,
                int count, byte[] outVisible) {
            final float[] sFx0 = g.scratchFx0, sFx1 = g.scratchFx1, sFy0 = g.scratchFy0, sFy1 = g.scratchFy1;
            final float[] sTestZ = g.scratchTestZ;
            final float[] mipData = g.mipData;
            final int[] mipOffsets = g.mipOffsets;
            final int[] mipWidthShifts = g.mipWidthShifts;
            final int maxLevel = g.maxLevel;
            final float fMaxX = g.fMaxX, fMaxY = g.fMaxY;
            final int maxXIdx = g.maxXIdx, maxYIdx = g.maxYIdx;

            int visible = 0;
            int limit = SPECIES.loopBound(count);
            int i = 0;

            for (; i < limit; i += LANES) {
                long masks = evalBoxesGeneralChunk(
                        g, minX, minY, minZ, maxX, maxY, maxZ, i, sFx0, sFx1, sFy0, sFy1, sTestZ);
                long visBits = ALL_LANES_MASK & ~(masks & 0xFFFF_FFFFL);
                long hizBits = masks >>> 32;
                while (hizBits != 0L) {
                    int k = Long.numberOfTrailingZeros(hizBits);
                    hizBits &= hizBits - 1L;
                    if (testHiZFloatInline(mipData, mipOffsets, mipWidthShifts, maxLevel,
                            fMaxX, fMaxY, maxXIdx, maxYIdx,
                            sFx0[k], sFy0[k], sFx1[k], sFy1[k], sTestZ[k])) {
                        visBits &= ~(1L << k);
                    }
                }
                scatterMaskBits(outVisible, i, visBits, LANES);
                visible += Long.bitCount(visBits);
            }
            for (; i < count; i++) {
                boolean v = g.isAabbVisible(null, minX[i], minY[i], minZ[i], maxX[i], maxY[i], maxZ[i]);
                outVisible[i] = v ? (byte) 1 : (byte) 0;
                if (v) visible++;
            }
            return visible;
        }

        private static int runAabbsNoFrustumCompact(
                ProofGrid g,
                float[] minX, float[] minY, float[] minZ,
                float[] maxX, float[] maxY, float[] maxZ,
                int count, int[] outVisibleIndices) {
            final float[] sFx0 = g.scratchFx0, sFx1 = g.scratchFx1, sFy0 = g.scratchFy0, sFy1 = g.scratchFy1;
            final float[] sTestZ = g.scratchTestZ;
            final float[] mipData = g.mipData;
            final int[] mipOffsets = g.mipOffsets;
            final int[] mipWidthShifts = g.mipWidthShifts;
            final int maxLevel = g.maxLevel;
            final float fMaxX = g.fMaxX, fMaxY = g.fMaxY;
            final int maxXIdx = g.maxXIdx, maxYIdx = g.maxYIdx;

            int visible = 0;
            int limit = SPECIES.loopBound(count);
            int i = 0;

            for (; i < limit; i += LANES) {
                long masks = evalBoxesGeneralChunk(
                        g, minX, minY, minZ, maxX, maxY, maxZ, i, sFx0, sFx1, sFy0, sFy1, sTestZ);
                long visBits = ALL_LANES_MASK & ~(masks & 0xFFFF_FFFFL);
                long hizBits = masks >>> 32;
                while (hizBits != 0L) {
                    int k = Long.numberOfTrailingZeros(hizBits);
                    hizBits &= hizBits - 1L;
                    if (testHiZFloatInline(mipData, mipOffsets, mipWidthShifts, maxLevel,
                            fMaxX, fMaxY, maxXIdx, maxYIdx,
                            sFx0[k], sFy0[k], sFx1[k], sFy1[k], sTestZ[k])) {
                        visBits &= ~(1L << k);
                    }
                }
                while (visBits != 0L) {
                    int k = Long.numberOfTrailingZeros(visBits);
                    visBits &= visBits - 1L;
                    outVisibleIndices[visible++] = i + k;
                }
            }
            for (; i < count; i++) {
                if (g.isAabbVisible(null, minX[i], minY[i], minZ[i], maxX[i], maxY[i], maxZ[i])) {
                    outVisibleIndices[visible++] = i;
                }
            }
            return visible;
        }

        private static long evalFrustum3Planes(
                float[] x0, float[] y0, float[] z0, float nx0, float ny0, float nz0, float d0,
                float[] x1, float[] y1, float[] z1, float nx1, float ny1, float nz1, float d1,
                float[] x2, float[] y2, float[] z2, float nx2, float ny2, float nz2, float d2,
                int offset) {
            VectorMask<Float> m0 = FloatVector.fromArray(SPECIES, x0, offset).mul(nx0)
                    .add(FloatVector.fromArray(SPECIES, y0, offset).mul(ny0))
                    .add(FloatVector.fromArray(SPECIES, z0, offset).mul(nz0))
                    .add(d0).compare(VectorOperators.LT, 0.0f).not();
            VectorMask<Float> m1 = FloatVector.fromArray(SPECIES, x1, offset).mul(nx1)
                    .add(FloatVector.fromArray(SPECIES, y1, offset).mul(ny1))
                    .add(FloatVector.fromArray(SPECIES, z1, offset).mul(nz1))
                    .add(d1).compare(VectorOperators.LT, 0.0f).not();
            VectorMask<Float> m2 = FloatVector.fromArray(SPECIES, x2, offset).mul(nx2)
                    .add(FloatVector.fromArray(SPECIES, y2, offset).mul(ny2))
                    .add(FloatVector.fromArray(SPECIES, z2, offset).mul(nz2))
                    .add(d2).compare(VectorOperators.LT, 0.0f).not();
            return m0.and(m1).and(m2).toLong();
        }

        private static long evalBoxesDepthPretestChunk(
                ProofGrid g,
                float[] minX, float[] minY, float[] minZ,
                float[] maxX, float[] maxY, float[] maxZ, int offset) {
            final float[] m = g.vp;
            final FloatVector vminX = FloatVector.fromArray(SPECIES, minX, offset);
            final FloatVector vmaxX = FloatVector.fromArray(SPECIES, maxX, offset);
            final FloatVector vminY = FloatVector.fromArray(SPECIES, minY, offset);
            final FloatVector vmaxY = FloatVector.fromArray(SPECIES, maxY, offset);
            final FloatVector vminZ = FloatVector.fromArray(SPECIES, minZ, offset);
            final FloatVector vmaxZ = FloatVector.fromArray(SPECIES, maxZ, offset);

            final FloatVector vx = vminX.add(vmaxX).mul(0.5f);
            final FloatVector vy = vminY.add(vmaxY).mul(0.5f);
            final FloatVector vz = vminZ.add(vmaxZ).mul(0.5f);
            final FloatVector vrx = vx.sub(vminX).max(vmaxX.sub(vx)).mul(BOX_HALF_PAD);
            final FloatVector vry = vy.sub(vminY).max(vmaxY.sub(vy)).mul(BOX_HALF_PAD);
            final FloatVector vrz = vz.sub(vminZ).max(vmaxZ.sub(vz)).mul(BOX_HALF_PAD);

            final FloatVector ccw = vx.mul(m[3]).add(vy.mul(m[7])).add(vz.mul(m[11])).add(m[15]);
            final FloatVector hw = vrx.mul(g.absM3).add(vry.mul(g.absM7)).add(vrz.mul(g.absM11));
            final FloatVector wMin = ccw.sub(hw);
            final VectorMask<Float> validW = wMin.compare(VectorOperators.GT, NEAR_W_EPS);

            final FloatVector ccz = vx.mul(m[2]).add(vy.mul(m[6])).add(vz.mul(m[10])).add(m[14]);
            final FloatVector hz = vrx.mul(g.absResZ0).add(vry.mul(g.absResZ1)).add(vrz.mul(g.absResZ2));
            final FloatVector uMin = ccz.sub(ccw.mul(g.zSlopeK)).sub(hz);
            final FloatVector wDenom = wMin.blend(ccw.add(hw), uMin.compare(VectorOperators.GE, 0.0f));
            return validW.and(uMin.compare(VectorOperators.GT, wDenom.mul(g.ndcDepthThreshLo))).toLong();
        }

        private static long evalBoxesMatchedHiZChunk(
                ProofGrid g,
                float[] minX, float[] minY, float[] minZ,
                float[] maxX, float[] maxY, float[] maxZ, int offset,
                float[] sFx0, float[] sFx1, float[] sFy0, float[] sFy1, float[] sTestZ) {
            final float[] m = g.vp;
            final FloatVector vminX = FloatVector.fromArray(SPECIES, minX, offset);
            final FloatVector vmaxX = FloatVector.fromArray(SPECIES, maxX, offset);
            final FloatVector vminY = FloatVector.fromArray(SPECIES, minY, offset);
            final FloatVector vmaxY = FloatVector.fromArray(SPECIES, maxY, offset);
            final FloatVector vminZ = FloatVector.fromArray(SPECIES, minZ, offset);
            final FloatVector vmaxZ = FloatVector.fromArray(SPECIES, maxZ, offset);

            final FloatVector vx = vminX.add(vmaxX).mul(0.5f);
            final FloatVector vy = vminY.add(vmaxY).mul(0.5f);
            final FloatVector vz = vminZ.add(vmaxZ).mul(0.5f);
            final FloatVector vrx = vx.sub(vminX).max(vmaxX.sub(vx)).mul(BOX_HALF_PAD);
            final FloatVector vry = vy.sub(vminY).max(vmaxY.sub(vy)).mul(BOX_HALF_PAD);
            final FloatVector vrz = vz.sub(vminZ).max(vmaxZ.sub(vz)).mul(BOX_HALF_PAD);

            final FloatVector ccw = vx.mul(m[3]).add(vy.mul(m[7])).add(vz.mul(m[11])).add(m[15]);
            final FloatVector hw = vrx.mul(g.absM3).add(vry.mul(g.absM7)).add(vrz.mul(g.absM11));
            final FloatVector wMin = ccw.sub(hw);
            final VectorMask<Float> validW = wMin.compare(VectorOperators.GT, NEAR_W_EPS);

            final FloatVector vNear = FloatVector.broadcast(SPECIES, NEAR_W_EPS);
            final FloatVector one = FloatVector.broadcast(SPECIES, 1.0f);
            final FloatVector invWMin = one.div(vNear.blend(wMin, validW));
            final FloatVector invWMax = one.div(vNear.blend(ccw.add(hw), validW));

            final float slopeK = g.zSlopeK;
            final FloatVector ccz = vx.mul(m[2]).add(vy.mul(m[6])).add(vz.mul(m[10])).add(m[14]);
            final FloatVector hz = vrx.mul(g.absResZ0).add(vry.mul(g.absResZ1)).add(vrz.mul(g.absResZ2));
            final FloatVector uMin = ccz.sub(ccw.mul(slopeK)).sub(hz);
            final FloatVector minNdcZ = uMin.mul(
                    invWMin.blend(invWMax, uMin.compare(VectorOperators.GE, 0.0f))).add(slopeK);
            final FloatVector testZ = minNdcZ.mul(g.zMapScale).add(g.zMapBias).sub(DEPTH_EPS);
            final long hizBits = validW.and(testZ.compare(VectorOperators.GT, g.gridMinDepth)).toLong();
            if (hizBits == 0L) {
                return 0L;
            }

            final FloatVector ccx = vx.mul(m[0]).add(vy.mul(m[4])).add(vz.mul(m[8])).add(m[12]);
            final FloatVector hx = vrx.mul(g.absM0).add(vry.mul(g.absM4)).add(vrz.mul(g.absM8));
            final FloatVector xLo = ccx.sub(hx);
            final FloatVector xHi = ccx.add(hx);
            final FloatVector minNx = xLo.mul(invWMin.blend(invWMax, xLo.compare(VectorOperators.GE, 0.0f)));
            final FloatVector maxNx = xHi.mul(invWMax.blend(invWMin, xHi.compare(VectorOperators.GE, 0.0f)));
            final FloatVector fx0 = minNx.add(1.0f).mul(g.halfW).sub(EDGE_EPS);
            final FloatVector fx1 = maxNx.add(1.0f).mul(g.halfW).add(EDGE_EPS);

            final FloatVector ccy = vx.mul(m[1]).add(vy.mul(m[5])).add(vz.mul(m[9])).add(m[13]);
            final FloatVector hy = vrx.mul(g.absM1).add(vry.mul(g.absM5)).add(vrz.mul(g.absM9));
            final FloatVector yLo = ccy.sub(hy);
            final FloatVector yHi = ccy.add(hy);
            final FloatVector minNy = yLo.mul(invWMin.blend(invWMax, yLo.compare(VectorOperators.GE, 0.0f)));
            final FloatVector maxNy = yHi.mul(invWMax.blend(invWMin, yHi.compare(VectorOperators.GE, 0.0f)));
            final FloatVector fy0 = minNy.add(1.0f).mul(g.halfH).sub(EDGE_EPS);
            final FloatVector fy1 = maxNy.add(1.0f).mul(g.halfH).add(EDGE_EPS);

            fx0.intoArray(sFx0, 0);
            fx1.intoArray(sFx1, 0);
            fy0.intoArray(sFy0, 0);
            fy1.intoArray(sFy1, 0);
            testZ.intoArray(sTestZ, 0);
            return hizBits;
        }

        private static long evalBoxesGeneralChunk(
                ProofGrid g,
                float[] minX, float[] minY, float[] minZ,
                float[] maxX, float[] maxY, float[] maxZ, int offset,
                float[] sFx0, float[] sFx1, float[] sFy0, float[] sFy1, float[] sTestZ) {
            final float[] m = g.vp;
            final FloatVector vminX = FloatVector.fromArray(SPECIES, minX, offset);
            final FloatVector vmaxX = FloatVector.fromArray(SPECIES, maxX, offset);
            final FloatVector vminY = FloatVector.fromArray(SPECIES, minY, offset);
            final FloatVector vmaxY = FloatVector.fromArray(SPECIES, maxY, offset);
            final FloatVector vminZ = FloatVector.fromArray(SPECIES, minZ, offset);
            final FloatVector vmaxZ = FloatVector.fromArray(SPECIES, maxZ, offset);

            final FloatVector vx = vminX.add(vmaxX).mul(0.5f);
            final FloatVector vy = vminY.add(vmaxY).mul(0.5f);
            final FloatVector vz = vminZ.add(vmaxZ).mul(0.5f);
            final FloatVector vrx = vx.sub(vminX).max(vmaxX.sub(vx)).mul(BOX_HALF_PAD);
            final FloatVector vry = vy.sub(vminY).max(vmaxY.sub(vy)).mul(BOX_HALF_PAD);
            final FloatVector vrz = vz.sub(vminZ).max(vmaxZ.sub(vz)).mul(BOX_HALF_PAD);

            final FloatVector ccw = vx.mul(m[3]).add(vy.mul(m[7])).add(vz.mul(m[11])).add(m[15]);
            final FloatVector hw = vrx.mul(g.absM3).add(vry.mul(g.absM7)).add(vrz.mul(g.absM11));
            final FloatVector wMin = ccw.sub(hw);
            final VectorMask<Float> validW = wMin.compare(VectorOperators.GT, NEAR_W_EPS);

            final FloatVector vNear = FloatVector.broadcast(SPECIES, NEAR_W_EPS);
            final FloatVector one = FloatVector.broadcast(SPECIES, 1.0f);
            final FloatVector invWMin = one.div(vNear.blend(wMin, validW));
            final FloatVector invWMax = one.div(vNear.blend(ccw.add(hw), validW));

            final FloatVector ccx = vx.mul(m[0]).add(vy.mul(m[4])).add(vz.mul(m[8])).add(m[12]);
            final FloatVector hx = vrx.mul(g.absM0).add(vry.mul(g.absM4)).add(vrz.mul(g.absM8));
            final FloatVector xLo = ccx.sub(hx);
            final FloatVector xHi = ccx.add(hx);
            final FloatVector minNx = xLo.mul(invWMin.blend(invWMax, xLo.compare(VectorOperators.GE, 0.0f)));
            final FloatVector maxNx = xHi.mul(invWMax.blend(invWMin, xHi.compare(VectorOperators.GE, 0.0f)));
            final FloatVector fx0 = minNx.add(1.0f).mul(g.halfW).sub(EDGE_EPS);
            final FloatVector fx1 = maxNx.add(1.0f).mul(g.halfW).add(EDGE_EPS);

            final FloatVector ccy = vx.mul(m[1]).add(vy.mul(m[5])).add(vz.mul(m[9])).add(m[13]);
            final FloatVector hy = vrx.mul(g.absM1).add(vry.mul(g.absM5)).add(vrz.mul(g.absM9));
            final FloatVector yLo = ccy.sub(hy);
            final FloatVector yHi = ccy.add(hy);
            final FloatVector minNy = yLo.mul(invWMin.blend(invWMax, yLo.compare(VectorOperators.GE, 0.0f)));
            final FloatVector maxNy = yHi.mul(invWMax.blend(invWMin, yHi.compare(VectorOperators.GE, 0.0f)));
            final FloatVector fy0 = minNy.add(1.0f).mul(g.halfH).sub(EDGE_EPS);
            final FloatVector fy1 = maxNy.add(1.0f).mul(g.halfH).add(EDGE_EPS);

            final VectorMask<Float> offMask = fx1.compare(VectorOperators.LT, 0.0f)
                    .or(fx0.compare(VectorOperators.GE, g.fWidth))
                    .or(fy1.compare(VectorOperators.LT, 0.0f))
                    .or(fy0.compare(VectorOperators.GE, g.fHeight));

            final long offBits = validW.and(offMask).toLong();
            final VectorMask<Float> onScreen = validW.andNot(offMask);

            final float slopeK = g.zSlopeK;
            final FloatVector ccz = vx.mul(m[2]).add(vy.mul(m[6])).add(vz.mul(m[10])).add(m[14]);
            final FloatVector hz = vrx.mul(g.absResZ0).add(vry.mul(g.absResZ1)).add(vrz.mul(g.absResZ2));
            final FloatVector uMin = ccz.sub(ccw.mul(slopeK)).sub(hz);
            final FloatVector minNdcZ = uMin.mul(
                    invWMin.blend(invWMax, uMin.compare(VectorOperators.GE, 0.0f))).add(slopeK);
            final FloatVector testZ = minNdcZ.mul(g.zMapScale).add(g.zMapBias).sub(DEPTH_EPS);
            final long hizBits = onScreen.and(testZ.compare(VectorOperators.GT, g.gridMinDepth)).toLong();

            if (hizBits != 0L) {
                fx0.intoArray(sFx0, 0);
                fx1.intoArray(sFx1, 0);
                fy0.intoArray(sFy0, 0);
                fy1.intoArray(sFy1, 0);
                testZ.intoArray(sTestZ, 0);
            }
            return (offBits & 0xFFFF_FFFFL) | (hizBits << 32);
        }

        private static boolean testHiZFloatInline(
                float[] mipData, int[] mipOffsets, int[] mipWidthShifts, int maxLevel,
                float fMaxX, float fMaxY, int maxXIdx, int maxYIdx,
                float fx0, float fy0, float fx1, float fy1, float testZ) {
            int x0 = fx0 > 0.0f ? (fx0 < fMaxX ? (int) fx0 : maxXIdx) : 0;
            int x1 = fx1 > 0.0f ? (fx1 < fMaxX ? (int) fx1 : maxXIdx) : 0;
            int y0 = fy0 > 0.0f ? (fy0 < fMaxY ? (int) fy0 : maxYIdx) : 0;
            int y1 = fy1 > 0.0f ? (fy1 < fMaxY ? (int) fy1 : maxYIdx) : 0;
            int span = Math.max(x1 - x0, y1 - y0);
            int level = Math.min(maxLevel, 32 - Integer.numberOfLeadingZeros(span));
            int base = mipOffsets[level];
            int sh = mipWidthShifts[level];
            int lx0 = x0 >>> level;
            int lx1 = x1 >>> level;
            int r0 = base + ((y0 >>> level) << sh);
            int r1 = base + ((y1 >>> level) << sh);
            float occMax = Math.max(
                    Math.max(mipData[r0 + lx0], mipData[r0 + lx1]),
                    Math.max(mipData[r1 + lx0], mipData[r1 + lx1]));
            return testZ > occMax;
        }
    }

    public float sampleBaseDepth(int px, int py) {
        return mipData[py * width + px];
    }

    public float sampleMipDepth(int level, int px, int py) {
        return mipData[mipOffsets[level] + py * mipWidths[level] + px];
    }

    public int mipWidth(int level) {
        return mipWidths[level];
    }

    public int mipHeight(int level) {
        return mipHeights[level];
    }

    public int mipDataLength() {
        return mipData.length;
    }

    public float mipDataAt(int index) {
        return mipData[index];
    }

    public float gridMinDepth() {
        return gridMinDepth;
    }

    private float mapDepth(float ndcZ) {
        return zeroToOneDepth ? ndcZ : (ndcZ * 0.5f + 0.5f);
    }

    private static float cross(float ax, float ay, float bx, float by) {
        return ax * by - ay * bx;
    }
}
