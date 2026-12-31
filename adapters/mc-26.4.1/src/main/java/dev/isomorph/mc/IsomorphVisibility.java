package dev.isomorph.mc;

import com.mojang.blaze3d.systems.RenderSystem;
import dev.isomorph.core.l1.SpatialLightCache;
import dev.isomorph.core.visibility.KineticMask;
import dev.isomorph.core.visibility.ProofGrid;
import dev.isomorph.core.visibility.SectionOpaqueMask;
import dev.isomorph.mc.mixin.ParticlePosAccessor;
import java.util.Arrays;
import java.util.Queue;
import net.minecraft.CrashReport;
import net.minecraft.CrashReportCategory;
import net.minecraft.ReportedException;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.state.level.ParticleGroupRenderState;
import net.minecraft.client.renderer.state.level.QuadParticleRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Util;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

public final class IsomorphVisibility {
    private static final int GRID_W = 128;
    private static final int GRID_H = 64;
    private static final int SCAN_XZ = 20;
    private static final int SCAN_Y = 8;
    private static final int NEAR_WALL_CAP = 32;
    private static final int MAX_WALLS = 48;
    private static final float INSET = 0.02f;

    private static final ProofGrid GRID = new ProofGrid(GRID_W, GRID_H);
    private static final KineticMask KINETIC = new KineticMask(512, 65536);
    private static final int[] EXPIRED_SCRATCH = new int[512];

    private static final Matrix4f VP_MAT = new Matrix4f();
    private static final float[] VP_ARR = new float[16];

    private static final int[] WALL_AXIS = new int[MAX_WALLS];
    private static final float[] WALL_COORD = new float[MAX_WALLS];
    private static final int[] WALL_MIN_U = new int[MAX_WALLS];
    private static final int[] WALL_MAX_U = new int[MAX_WALLS];
    private static final int[] WALL_MIN_V = new int[MAX_WALLS];
    private static final int[] WALL_MAX_V = new int[MAX_WALLS];
    private static final int[] WALL_AREA = new int[MAX_WALLS];
    private static int wallCount;
    private static boolean hasVerticalOrCeiling;
    private static double maxFloorY = Double.NEGATIVE_INFINITY;

    private static final int SLICE_W = SCAN_XZ * 2 + 1;
    private static final long[] ROW_BITS = new long[SLICE_W];
    private static final int[] HIST = new int[SLICE_W + 1];
    private static final int[] STACK = new int[SLICE_W + 1];
    private static final long[][] SECTION_MASKS = new long[27][];
    private static final long[] FULL_SECTION_MASK = createFullSectionMask();
    private static final BlockPos.MutableBlockPos READY_POS = new BlockPos.MutableBlockPos();
    private static int chunkCacheBaseX;
    private static int chunkCacheBaseZ;
    private static int sectionCacheBaseY;

    private static long[] createFullSectionMask() {
        long[] m = new long[64];
        Arrays.fill(m, -1L);
        return m;
    }

    private static int cachedCellX = Integer.MIN_VALUE;
    private static int cachedCellY = Integer.MIN_VALUE;
    private static int cachedCellZ = Integer.MIN_VALUE;
    private static volatile boolean geometryDirty = true;
    private static volatile int dirtySettleFrames;
    private static boolean pendingReadyRescan;
    private static int rescanCooldown;
    private static int rescanInterval = 4;
    private static int lastNearReadyMask;
    private static boolean wasDisabled;
    private static ClientLevel lastLevel;
    private static long worldEpoch;

    private static boolean activeThisFrame;
    private static double camX, camY, camZ;
    private static long lastCamXBits = Long.MIN_VALUE, lastCamYBits = Long.MIN_VALUE, lastCamZBits = Long.MIN_VALUE;
    private static int cachedDistantCx = Integer.MIN_VALUE, cachedDistantCy = Integer.MIN_VALUE, cachedDistantCz = Integer.MIN_VALUE;
    private static boolean cachedEmptyDistant;
    private static final int MAX_MASK_BUILDS_PER_FRAME = 2;
    private static int lastGridCamXBits;
    private static int lastGridCamYBits;
    private static int lastGridCamZBits;
    private static Entity cameraEntity;

    private static long culledEntities;
    private static long culledBlockEntities;
    private static long culledParticles;

    private static SingleQuadParticle[] partAll = new SingleQuadParticle[4096];
    private static float[] partCx = new float[4096];
    private static float[] partCy = new float[4096];
    private static float[] partCz = new float[4096];
    private static float[] partRad = new float[4096];
    private static byte[] partOcc = new byte[4096];
    private static int[] partGridIdx = new int[4096];
    private static byte[] partGridOcc = new byte[4096];
    private static int[] partVisIdx = new int[4096];
    private static byte[] partFrust = new byte[4096];
    private static byte[] partFlags = new byte[4096];

    private static final int MAX_PAR_WORKERS = 10;
    private static final int L1_CHUNK = 128;
    private static final float[][] PAR_CX = new float[MAX_PAR_WORKERS][L1_CHUNK];
    private static final float[][] PAR_CY = new float[MAX_PAR_WORKERS][L1_CHUNK];
    private static final float[][] PAR_CZ = new float[MAX_PAR_WORKERS][L1_CHUNK];
    private static final float[][] PAR_RAD = new float[MAX_PAR_WORKERS][L1_CHUNK];
    private static final int[][] PAR_IDX = new int[MAX_PAR_WORKERS][L1_CHUNK];
    private static final byte[][] PAR_TILE_FLAGS = new byte[MAX_PAR_WORKERS][L1_CHUNK];
    private static final byte[][] PAR_OCC = new byte[MAX_PAR_WORKERS][L1_CHUNK];
    private static final long[] PAR_CULLED = new long[MAX_PAR_WORKERS * 8];
    private static final IsomorphParticleFastExtract.WorkerSoaBuffer[] PAR_SOA_BUFS = createWorkerSoaBufs();

    private static IsomorphParticleFastExtract.WorkerSoaBuffer[] createWorkerSoaBufs() {
        IsomorphParticleFastExtract.WorkerSoaBuffer[] arr =
                new IsomorphParticleFastExtract.WorkerSoaBuffer[MAX_PAR_WORKERS];
        for (int i = 0; i < MAX_PAR_WORKERS; i++) {
            arr[i] = new IsomorphParticleFastExtract.WorkerSoaBuffer();
        }
        return arr;
    }

    private static SingleQuadParticle[] parDense;
    private static Frustum parFrustum;
    private static double parCamX, parCamY, parCamZ;
    private static boolean parHasVertical;
    private static double parFloorY;
    private static double parECamX, parECamY, parECamZ;
    private static float parEQx, parEQy, parEQz, parEQw, parPartialTick;
    private static SpatialLightCache parLightCache;
    private static ClientLevel parLevel;
    private static boolean parUseGrid;

    private static final IsomorphParallelExtract.RangeTask PAR_PARTICLE_CULL_EXTRACT_TASK = (workerId, start, end) -> {
        int slot = workerId < MAX_PAR_WORKERS ? workerId : 0;
        IsomorphParticleFastExtract.WorkerSoaBuffer buf = PAR_SOA_BUFS[slot];
        buf.reset();
        SingleQuadParticle[] d = parDense;
        Frustum f = parFrustum;
        byte[] flagsOut = partFlags;
        boolean useGrid = parUseGrid;
        SpatialLightCache lc = parLightCache;
        ClientLevel lvl = parLevel;
        double eCx = parECamX, eCy = parECamY, eCz = parECamZ;
        float eQx = parEQx, eQy = parEQy, eQz = parEQz, eQw = parEQw;
        float pt = parPartialTick;
        buf.ensureOutCapacity(end - start);

        if (useGrid) {
            double cX = parCamX, cY = parCamY, cZ = parCamZ;
            boolean hasVert = parHasVertical;
            double floorY = parFloorY;
            float[] cx = PAR_CX[slot];
            float[] cy = PAR_CY[slot];
            float[] cz = PAR_CZ[slot];
            float[] rad = PAR_RAD[slot];
            int[] idx = PAR_IDX[slot];
            byte[] tFlags = PAR_TILE_FLAGS[slot];
            byte[] occ = PAR_OCC[slot];
            ProofGrid grid = GRID;
            long culled = 0L;
            int k = 0;

            for (int i = start; i < end; i++) {
                SingleQuadParticle p = d[i];
                if (p == null) {
                    continue;
                }
                ParticlePosAccessor pos = (ParticlePosAccessor) p;
                double x = pos.isomorph$x(), y = pos.isomorph$y(), z = pos.isomorph$z();
                if (!f.pointInFrustum(x, y, z)) {
                    continue;
                }
                byte flags = IsomorphParticleFastExtract.flagsOfThreadSafe(p);
                float q = IsomorphParticleFastExtract.conservativeQuadSizeThreadSafe(p, flags);
                if (Float.isNaN(q)) {
                    if (k > 0) {
                        culled += flushParticleTile(grid, d, flagsOut, cx, cy, cz, rad, idx, tFlags, occ, k,
                                lc, lvl, eCx, eCy, eCz, eQx, eQy, eQz, eQw, pt, buf);
                        k = 0;
                    }
                    flagsOut[i] = flags;
                    buf.addFallback(i, (byte) 2);
                    continue;
                }
                float q2 = q * 2.0f;
                float pad = q2 > 0.45f ? q2 : 0.45f;
                double xo = pos.isomorph$xo(), yo = pos.isomorph$yo(), zo = pos.isomorph$zo();
                if (!hasVert && Math.min(y, yo) - pad > floorY) {
                    if (k > 0) {
                        culled += flushParticleTile(grid, d, flagsOut, cx, cy, cz, rad, idx, tFlags, occ, k,
                                lc, lvl, eCx, eCy, eCz, eQx, eQy, eQz, eQw, pt, buf);
                        k = 0;
                    }
                    if (!IsomorphParticleFastExtract.extractWorkerThreadSafe(
                            p, flags, lc, lvl, eCx, eCy, eCz, eQx, eQy, eQz, eQw, pt, buf)) {
                        flagsOut[i] = flags;
                        buf.addFallback(i, (byte) 1);
                    }
                    continue;
                }
                idx[k] = i;
                tFlags[k] = flags;
                if (x == xo && y == yo && z == zo) {
                    cx[k] = (float) (x - cX);
                    cy[k] = (float) (y - cY);
                    cz[k] = (float) (z - cZ);
                    rad[k] = pad;
                } else {
                    float halfMotion = (float) (0.5 * Math.max(
                            Math.abs(x - xo), Math.max(Math.abs(y - yo), Math.abs(z - zo))));
                    cx[k] = (float) (0.5 * (x + xo) - cX);
                    cy[k] = (float) (0.5 * (y + yo) - cY);
                    cz[k] = (float) (0.5 * (z + zo) - cZ);
                    rad[k] = pad + halfMotion;
                }
                if (++k == L1_CHUNK) {
                    culled += flushParticleTile(grid, d, flagsOut, cx, cy, cz, rad, idx, tFlags, occ, L1_CHUNK,
                            lc, lvl, eCx, eCy, eCz, eQx, eQy, eQz, eQw, pt, buf);
                    k = 0;
                }
            }
            if (k > 0) {
                culled += flushParticleTile(grid, d, flagsOut, cx, cy, cz, rad, idx, tFlags, occ, k,
                        lc, lvl, eCx, eCy, eCz, eQx, eQy, eQz, eQw, pt, buf);
            }
            buf.culled = culled;
        } else {
            for (int i = start; i < end; i++) {
                SingleQuadParticle p = d[i];
                if (p == null) {
                    continue;
                }
                ParticlePosAccessor pos = (ParticlePosAccessor) p;
                if (!f.pointInFrustum(pos.isomorph$x(), pos.isomorph$y(), pos.isomorph$z())) {
                    continue;
                }
                byte flags = IsomorphParticleFastExtract.flagsOfThreadSafe(p);
                if (!IsomorphParticleFastExtract.extractWorkerThreadSafe(
                        p, flags, lc, lvl, eCx, eCy, eCz, eQx, eQy, eQz, eQw, pt, buf)) {
                    flagsOut[i] = flags;
                    buf.addFallback(i, (byte) 1);
                }
            }
        }
    };

    private static long flushParticleTile(
            ProofGrid grid,
            SingleQuadParticle[] d,
            byte[] flagsOut,
            float[] cx, float[] cy, float[] cz, float[] rad,
            int[] idx, byte[] tFlags, byte[] occ, int k,
            SpatialLightCache lc, ClientLevel lvl,
            double eCx, double eCy, double eCz,
            float eQx, float eQy, float eQz, float eQw,
            float pt,
            IsomorphParticleFastExtract.WorkerSoaBuffer buf) {
        long culled = grid.testCubesOccludedSoARange(cx, cy, cz, rad, occ, 0, k);
        for (int j = 0; j < k; j++) {
            if (occ[j] == 0) {
                int pi = idx[j];
                byte fl = tFlags[j];
                if (!IsomorphParticleFastExtract.extractWorkerThreadSafe(
                        d[pi], fl, lc, lvl, eCx, eCy, eCz, eQx, eQy, eQz, eQw, pt, buf)) {
                    flagsOut[pi] = fl;
                    buf.addFallback(pi, (byte) 1);
                }
            }
        }
        return culled;
    }

    private static final IsomorphParallelExtract.RangeTask PAR_FRUSTUM_TASK = (workerId, start, end) -> {
        SingleQuadParticle[] d = parDense;
        Frustum f = parFrustum;
        byte[] vis = partFrust;
        for (int i = start; i < end; i++) {
            SingleQuadParticle p = d[i];
            if (p != null) {
                ParticlePosAccessor pos = (ParticlePosAccessor) p;
                vis[i] = f.pointInFrustum(pos.isomorph$x(), pos.isomorph$y(), pos.isomorph$z()) ? (byte) 1 : (byte) 0;
            } else {
                vis[i] = 0;
            }
        }
    };

    private static final IsomorphParallelExtract.RangeTask PAR_PARTICLE_CULL_TASK = (workerId, start, end) -> {
        int slot = workerId < MAX_PAR_WORKERS ? workerId : 0;
        SingleQuadParticle[] d = parDense;
        Frustum f = parFrustum;
        byte[] vis = partFrust;
        byte[] flagsOut = partFlags;
        double cX = parCamX, cY = parCamY, cZ = parCamZ;
        boolean hasVert = parHasVertical;
        double floorY = parFloorY;
        float[] cx = PAR_CX[slot];
        float[] cy = PAR_CY[slot];
        float[] cz = PAR_CZ[slot];
        float[] rad = PAR_RAD[slot];
        int[] idx = PAR_IDX[slot];
        byte[] occ = PAR_OCC[slot];
        ProofGrid grid = GRID;
        int k = 0;
        long culled = 0L;

        for (int i = start; i < end; i++) {
            SingleQuadParticle p = d[i];
            if (p == null) {
                vis[i] = 0;
                continue;
            }
            ParticlePosAccessor pos = (ParticlePosAccessor) p;
            double x = pos.isomorph$x(), y = pos.isomorph$y(), z = pos.isomorph$z();
            if (!f.pointInFrustum(x, y, z)) {
                vis[i] = 0;
                continue;
            }
            byte flags = IsomorphParticleFastExtract.flagsOfThreadSafe(p);
            flagsOut[i] = flags;
            float q = IsomorphParticleFastExtract.conservativeQuadSizeThreadSafe(p, flags);
            if (Float.isNaN(q)) {
                vis[i] = 2;
                continue;
            }
            float q2 = q * 2.0f;
            float pad = q2 > 0.45f ? q2 : 0.45f;
            double xo = pos.isomorph$xo(), yo = pos.isomorph$yo(), zo = pos.isomorph$zo();
            if (!hasVert && Math.min(y, yo) - pad > floorY) {
                vis[i] = 1;
                continue;
            }
            idx[k] = i;
            if (x == xo && y == yo && z == zo) {
                cx[k] = (float) (x - cX);
                cy[k] = (float) (y - cY);
                cz[k] = (float) (z - cZ);
                rad[k] = pad;
            } else {
                float halfMotion = (float) (0.5 * Math.max(
                        Math.abs(x - xo), Math.max(Math.abs(y - yo), Math.abs(z - zo))));
                cx[k] = (float) (0.5 * (x + xo) - cX);
                cy[k] = (float) (0.5 * (y + yo) - cY);
                cz[k] = (float) (0.5 * (z + zo) - cZ);
                rad[k] = pad + halfMotion;
            }
            if (++k == L1_CHUNK) {
                culled += grid.testCubesOccludedSoARange(cx, cy, cz, rad, occ, 0, L1_CHUNK);
                for (int j = 0; j < L1_CHUNK; j++) {
                    vis[idx[j]] = occ[j] == 0 ? (byte) 1 : (byte) 0;
                }
                k = 0;
            }
        }
        if (k > 0) {
            culled += grid.testCubesOccludedSoARange(cx, cy, cz, rad, occ, 0, k);
            for (int j = 0; j < k; j++) {
                vis[idx[j]] = occ[j] == 0 ? (byte) 1 : (byte) 0;
            }
        }
        PAR_CULLED[slot << 3] = culled;
    };

    private IsomorphVisibility() {}

    public static void invalidate() {
        activeThisFrame = false;
        wallCount = 0;
        cachedCellX = Integer.MIN_VALUE;
        cachedDistantCx = Integer.MIN_VALUE;
        cachedEmptyDistant = false;
        geometryDirty = true;
        dirtySettleFrames = 3;
        worldEpoch++;
        GRID.invalidateCache();
    }

    public static void onLevelChanged() {
        invalidate();
        IsomorphSodiumBridge.reset();
    }

    public static void markChunkChanged(int cx, int cz) {
        if (IsomorphModules.REPLACED) {
            Minecraft mc = Minecraft.getInstance();
            if (mc != null && mc.levelRenderer != null) {
                IsomorphSodiumBridge.onChunkChanged(mc.levelRenderer, cx, cz);
            }
        }
        if (cachedCellX == Integer.MIN_VALUE) {
            geometryDirty = true;
            dirtySettleFrames = 3;
            return;
        }
        int camCx = cachedCellX >> 2;
        int camCz = cachedCellZ >> 2;
        if (Math.abs(cx - camCx) <= 3 && Math.abs(cz - camCz) <= 3) {
            wallCount = 0;
            geometryDirty = true;
            dirtySettleFrames = 3;
        }
    }

    public static void markBlockChanged(int sx, int sy, int sz) {
        if (IsomorphModules.REPLACED) {
            Minecraft mc = Minecraft.getInstance();
            if (mc != null && mc.levelRenderer != null) {
                IsomorphSodiumBridge.onBlockChanged(mc.levelRenderer, sx, sy, sz);
            }
        }
        markSectionDirty(sx, sy, sz);
    }

    public static void markSectionDirty(int sx, int sy, int sz) {
        if (cachedCellX == Integer.MIN_VALUE) {
            geometryDirty = true;
            dirtySettleFrames = 3;
            return;
        }
        int camCx = cachedCellX >> 2;
        int camCy = cachedCellY >> 2;
        int camCz = cachedCellZ >> 2;
        if (Math.abs(sx - camCx) <= 3 && Math.abs(sy - camCy) <= 2 && Math.abs(sz - camCz) <= 3) {
            wallCount = 0;
            geometryDirty = true;
            dirtySettleFrames = 3;
        }
    }

    public static boolean isActive() {
        return activeThisFrame;
    }

    public static long culledEntities() { return culledEntities; }
    public static long culledBlockEntities() { return culledBlockEntities; }
    public static long culledParticles() { return culledParticles; }
    public static int wallCount() { return wallCount; }

    public static void resetStats() {
        culledEntities = 0;
        culledBlockEntities = 0;
        culledParticles = 0;
    }

    public static void beginFrame(ClientLevel level, Camera camera, LevelRenderer levelRenderer) {
        activeThisFrame = false;
        if (!IsomorphClient.enabled || level == null || camera == null || levelRenderer == null) {
            wasDisabled = true;
            return;
        }
        if (wasDisabled) {
            wasDisabled = false;
            geometryDirty = true;
            pendingReadyRescan = false;
        }
        Vec3 pos = camera.position();
        camX = pos.x;
        camY = pos.y;
        camZ = pos.z;
        long camXBits = Double.doubleToRawLongBits(camX);
        long camYBits = Double.doubleToRawLongBits(camY);
        long camZBits = Double.doubleToRawLongBits(camZ);
        IsomorphClient.camPosMoved = (camXBits != lastCamXBits || camYBits != lastCamYBits || camZBits != lastCamZBits);
        lastCamXBits = camXBits;
        lastCamYBits = camYBits;
        lastCamZBits = camZBits;
        cameraEntity = camera.entity();

        int cellX = (int) Math.floor(camX) >> 2;
        int cellY = (int) Math.floor(camY) >> 2;
        int cellZ = (int) Math.floor(camZ) >> 2;

        boolean retryPending = false;
        if (!geometryDirty
                && level == lastLevel
                && cellX == cachedCellX && cellY == cachedCellY && cellZ == cachedCellZ
                && pendingReadyRescan && ++rescanCooldown >= rescanInterval) {
            rescanCooldown = 0;
            long fadeInMs = Util.toMillis(Minecraft.getInstance().options.chunkSectionFadeInTime().get());
            int curMask = computeNearReadyMask(
                    level, levelRenderer, (int) Math.floor(camX) >> 4, (int) Math.floor(camY) >> 4, (int) Math.floor(camZ) >> 4,
                    fadeInMs);
            if (curMask != lastNearReadyMask) {
                retryPending = true;
                rescanInterval = 4;
            } else if (rescanInterval < 64) {
                rescanInterval <<= 1;
            }
        }

        boolean needsScan = geometryDirty
                || retryPending
                || level != lastLevel
                || cellX != cachedCellX || cellY != cachedCellY || cellZ != cachedCellZ;
        if (needsScan) {
            GRID.invalidateCache();
            if (geometryDirty) {
                wallCount = 0;
                KINETIC.reset((float) camX, (float) camY, (float) camZ, ++worldEpoch);
                if (!levelRenderer.hasRenderedAllSections()) {
                    if (dirtySettleFrames > 0) dirtySettleFrames = 3;
                    return;
                }
                if (dirtySettleFrames > 0) {
                    dirtySettleFrames--;
                    return;
                }
            }
            lastLevel = level;
            cachedCellX = cellX;
            cachedCellY = cellY;
            cachedCellZ = cellZ;
            geometryDirty = false;
            pendingReadyRescan = false;
            rescanCooldown = 0;
            rescanInterval = 4;
            worldEpoch++;
            scanMergedOpaqueWalls(level, levelRenderer,
                    (int) Math.floor(camX), (int) Math.floor(camY), (int) Math.floor(camZ));
            KINETIC.reset((float) camX, (float) camY, (float) camZ, worldEpoch);
        } else {
            KINETIC.expireForCamera((float) camX, (float) camY, (float) camZ, EXPIRED_SCRATCH);
        }

        if (wallCount == 0) {
            GRID.invalidateCache();
            return;
        }

        boolean z01 = RenderSystem.getDevice().getDeviceInfo().isZZeroToOne();
        camera.getViewRotationProjectionMatrix(VP_MAT);
        VP_MAT.get(VP_ARR);
        if (z01) {
            VP_ARR[2]  = VP_ARR[3]  - VP_ARR[2];
            VP_ARR[6]  = VP_ARR[7]  - VP_ARR[6];
            VP_ARR[10] = VP_ARR[11] - VP_ARR[10];
            VP_ARR[14] = VP_ARR[15] - VP_ARR[14];
        } else {
            VP_ARR[2]  = -VP_ARR[2];
            VP_ARR[6]  = -VP_ARR[6];
            VP_ARR[10] = -VP_ARR[10];
            VP_ARR[14] = -VP_ARR[14];
        }
        float cx = (float) camX, cy = (float) camY, cz = (float) camZ;
        int cxBits = Float.floatToRawIntBits(cx);
        int cyBits = Float.floatToRawIntBits(cy);
        int czBits = Float.floatToRawIntBits(cz);
        if (!needsScan
                && cxBits == lastGridCamXBits
                && cyBits == lastGridCamYBits
                && czBits == lastGridCamZBits
                && GRID.isSameViewProjection(VP_ARR, z01)) {
            IsomorphClient.hizTemporalHits++;
            activeThisFrame = true;
            return;
        }
        GRID.beginFrame(VP_ARR, z01);

        boolean anyVerticalOrCeiling = false;
        double highestFloor = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < wallCount; i++) {
            int axis = WALL_AXIS[i];
            float d = WALL_COORD[i];
            float u0 = WALL_MIN_U[i], u1 = WALL_MAX_U[i];
            float v0 = WALL_MIN_V[i], v1 = WALL_MAX_V[i];
            if (axis == 2) {
                anyVerticalOrCeiling = true;
                float rz = d - cz;
                float rx0 = u0 - cx, rx1 = u1 - cx, ry0 = v0 - cy, ry1 = v1 - cy;
                GRID.rasterizeQuad(rx0, ry0, rz, rx1, ry0, rz, rx1, ry1, rz, rx0, ry1, rz);
            } else if (axis == 0) {
                anyVerticalOrCeiling = true;
                float rx = d - cx;
                float ry0 = u0 - cy, ry1 = u1 - cy, rz0 = v0 - cz, rz1 = v1 - cz;
                GRID.rasterizeQuad(rx, ry0, rz0, rx, ry1, rz0, rx, ry1, rz1, rx, ry0, rz1);
            } else {
                if (d > camY) {
                    anyVerticalOrCeiling = true;
                } else if (d > highestFloor) {
                    highestFloor = d;
                }
                float ry = d - cy;
                float rz0 = u0 - cz, rz1 = u1 - cz, rx0 = v0 - cx, rx1 = v1 - cx;
                GRID.rasterizeQuad(rx0, ry, rz0, rx1, ry, rz0, rx1, ry, rz1, rx0, ry, rz1);
            }
        }
        hasVerticalOrCeiling = anyVerticalOrCeiling;
        maxFloorY = highestFloor;
        GRID.buildPyramid();
        lastGridCamXBits = cxBits;
        lastGridCamYBits = cyBits;
        lastGridCamZBits = czBits;
        activeThisFrame = true;
    }

    public static boolean isEntityOccluded(Entity entity, AABB bb, double cx, double cy, double cz) {
        if (!activeThisFrame || entity == null || bb == null || bb.hasNaN()
                || entity == cameraEntity || entity.isCurrentlyGlowing()) {
            return false;
        }
        if (!hasVerticalOrCeiling && bb.minY - 0.15 > maxFloorY
                && bb.minY + (entity.yo - entity.getY()) - 0.15 > maxFloorY) {
            return false;
        }
        int id = entity.getId();
        boolean stationary = entity.getX() == entity.xo && entity.getY() == entity.yo && entity.getZ() == entity.zo;
        if (stationary && id >= 0 && id < 65536 && KINETIC.isCertifiedHidden(id)) {
            culledEntities++;
            return true;
        }

        double dx = entity.xo - entity.getX();
        double dy = entity.yo - entity.getY();
        double dz = entity.zo - entity.getZ();
        float minX = (float) (bb.minX + Math.min(0.0, dx) - 0.65 - cx);
        float minY = (float) (bb.minY + Math.min(0.0, dy) - 0.15 - cy);
        float minZ = (float) (bb.minZ + Math.min(0.0, dz) - 0.65 - cz);
        float maxX = (float) (bb.maxX + Math.max(0.0, dx) + 0.65 - cx);
        float maxY = (float) (bb.maxY + Math.max(0.0, dy) + 0.75 - cy);
        float maxZ = (float) (bb.maxZ + Math.max(0.0, dz) + 0.65 - cz);

        if (!GRID.isOccluded(minX, minY, minZ, maxX, maxY, maxZ)) {
            return false;
        }
        if (stationary && id >= 0 && id < 65536) {
            float wMinX = (float) (bb.minX - 0.65), wMinY = (float) (bb.minY - 0.15), wMinZ = (float) (bb.minZ - 0.65);
            float wMaxX = (float) (bb.maxX + 0.65), wMaxY = (float) (bb.maxY + 0.75), wMaxZ = (float) (bb.maxZ + 0.65);
            float bestR = 0.0f;
            for (int i = 0; i < wallCount; i++) {
                float r = KineticMask.computeWallSafeRadius(
                        WALL_AXIS[i], WALL_COORD[i], WALL_MIN_U[i], WALL_MAX_U[i], WALL_MIN_V[i], WALL_MAX_V[i],
                        (float) cx, (float) cy, (float) cz, wMinX, wMinY, wMinZ, wMaxX, wMaxY, wMaxZ);
                if (r > bestR) bestR = r;
            }
            if (bestR > 0.15f) {
                KINETIC.certifyHidden(id, bestR);
            }
        }
        culledEntities++;
        return true;
    }

    public static boolean isBlockEntityOccluded(BlockPos pos, boolean tallOrHanging) {
        float padXZ = tallOrHanging ? 0.5f : 0.15f;
        float padDown = tallOrHanging ? 1.0f : 0.0f;
        float padUp = tallOrHanging ? 2.0f : 1.15f;
        return isBlockEntityOccluded(pos, padXZ, padDown, padXZ, padXZ, padUp, padXZ);
    }

    public static boolean isBlockEntityOccluded(
            BlockPos pos,
            float padMinX, float padMinY, float padMinZ,
            float padMaxX, float padMaxY, float padMaxZ) {
        if (!activeThisFrame || pos == null) return false;
        if (!hasVerticalOrCeiling && pos.getY() - padMinY > maxFloorY) return false;
        float minX = (float) (pos.getX() - padMinX - camX);
        float minY = (float) (pos.getY() - padMinY - camY);
        float minZ = (float) (pos.getZ() - padMinZ - camZ);
        float maxX = (float) (pos.getX() + 1.0 + padMaxX - camX);
        float maxY = (float) (pos.getY() + padMaxY - camY);
        float maxZ = (float) (pos.getZ() + 1.0 + padMaxZ - camZ);
        if (!GRID.isOccluded(minX, minY, minZ, maxX, maxY, maxZ)) {
            return false;
        }
        culledBlockEntities++;
        return true;
    }

    public static ParticleGroupRenderState extractQuadParticlesDense(
            SingleQuadParticle[] dense,
            int count,
            QuadParticleRenderState renderState,
            ParticleRenderType particleType,
            Frustum frustum,
            Camera camera,
            float partialTick) {
        if (count <= 0 || dense == null) {
            return renderState;
        }
        ensureParticleCapacity(count);

        org.joml.Quaternionf camRot = camera.rotation();
        Vec3 camPos = camera.position();
        double eCamX = camPos.x(), eCamY = camPos.y(), eCamZ = camPos.z();
        float eQx = camRot.x, eQy = camRot.y, eQz = camRot.z, eQw = camRot.w;
        IsomorphQuadRenderStateAccess rsAcc = (IsomorphQuadRenderStateAccess) (Object) renderState;

        boolean useParallel = count >= 2048 && IsomorphParallelExtract.maxThreads() > 1;
        SpatialLightCache activeLc = useParallel ? IsomorphLightCache.activeLightCacheForLevel(lastLevel) : null;
        if (useParallel && activeLc != null) {
            int slots = Math.min(MAX_PAR_WORKERS, IsomorphParallelExtract.maxThreads());
            for (int w = 0; w < slots; w++) {
                PAR_SOA_BUFS[w].reset();
            }
            parDense = dense;
            parFrustum = frustum;
            parCamX = camX;
            parCamY = camY;
            parCamZ = camZ;
            parHasVertical = hasVerticalOrCeiling;
            parFloorY = maxFloorY;
            parECamX = eCamX;
            parECamY = eCamY;
            parECamZ = eCamZ;
            parEQx = eQx;
            parEQy = eQy;
            parEQz = eQz;
            parEQw = eQw;
            parPartialTick = partialTick;
            parLightCache = activeLc;
            parLevel = lastLevel;
            parUseGrid = activeThisFrame;
            IsomorphParallelExtract.parallelForSkewed(count, 256, PAR_PARTICLE_CULL_EXTRACT_TASK);
            parDense = null;
            parFrustum = null;
            parLightCache = null;
            parLevel = null;

            long totalCulled = 0L;
            long totalHits = 0L;
            long totalMisses = 0L;
            for (int w = 0; w < slots; w++) {
                IsomorphParticleFastExtract.WorkerSoaBuffer b = PAR_SOA_BUFS[w];
                totalCulled += b.culled;
                totalHits += b.lightHits;
                totalMisses += b.lightMisses;
            }
            culledParticles += totalCulled;
            IsomorphLightCache.recordBatchStats(totalHits, totalMisses);

            IsomorphParticleFastExtract.clearBatchLayerCache();
            try {
                byte[] flagsArr = partFlags;
                for (int w = 0; w < slots; w++) {
                    IsomorphParticleFastExtract.WorkerSoaBuffer b = PAR_SOA_BUFS[w];
                    if (b.outCount > 0 || b.fbCount > 0) {
                        commitWorkerSoaBuffer(b, dense, flagsArr, renderState, rsAcc, camera,
                                eCamX, eCamY, eCamZ, eQx, eQy, eQz, eQw, partialTick, particleType);
                    }
                }
            } finally {
                IsomorphParticleFastExtract.clearBatchLayerCache();
            }
            return renderState;
        }

        if (activeThisFrame) {
            parDense = dense;
            parFrustum = frustum;
            parCamX = camX;
            parCamY = camY;
            parCamZ = camZ;
            parHasVertical = hasVerticalOrCeiling;
            parFloorY = maxFloorY;
            int slots = useParallel ? Math.min(MAX_PAR_WORKERS, IsomorphParallelExtract.maxThreads()) : 1;
            for (int w = 0; w < slots; w++) {
                PAR_CULLED[w << 3] = 0L;
            }
            if (useParallel) {
                IsomorphParallelExtract.parallelFor(count, 1024, PAR_PARTICLE_CULL_TASK);
            } else {
                PAR_PARTICLE_CULL_TASK.run(0, 0, count);
            }
            parDense = null;
            parFrustum = null;
            long totalCulled = 0L;
            for (int w = 0; w < slots; w++) {
                totalCulled += PAR_CULLED[w << 3];
            }
            culledParticles += totalCulled;

            byte[] vis = partFrust;
            byte[] flagsArr = partFlags;
            double cX = camX, cY = camY, cZ = camZ;
            boolean hasVert = hasVerticalOrCeiling;
            double floorY = maxFloorY;
            IsomorphParticleFastExtract.clearBatchLayerCache();
            try {
                for (int i = 0; i < count; i++) {
                    byte v = vis[i];
                    if (v == 0) continue;
                    SingleQuadParticle p = dense[i];
                    if (v == 1) {
                        extractParticleFusedChecked(p, flagsArr[i], renderState, rsAcc, camera,
                                eCamX, eCamY, eCamZ, eQx, eQy, eQz, eQw, partialTick, particleType);
                    } else {
                        ParticlePosAccessor pos = (ParticlePosAccessor) p;
                        double x = pos.isomorph$x(), y = pos.isomorph$y(), z = pos.isomorph$z();
                        double xo = pos.isomorph$xo(), yo = pos.isomorph$yo(), zo = pos.isomorph$zo();
                        float q2 = p.getQuadSize(partialTick) * 2.0f;
                        float pad = q2 > 0.45f ? q2 : 0.45f;
                        boolean occluded = false;
                        if (hasVert || Math.min(y, yo) - pad <= floorY) {
                            float cx, cy, cz, rad;
                            if (x == xo && y == yo && z == zo) {
                                cx = (float) (x - cX);
                                cy = (float) (y - cY);
                                cz = (float) (z - cZ);
                                rad = pad;
                            } else {
                                float halfMotion = (float) (0.5 * Math.max(
                                        Math.abs(x - xo), Math.max(Math.abs(y - yo), Math.abs(z - zo))));
                                cx = (float) (0.5 * (x + xo) - cX);
                                cy = (float) (0.5 * (y + yo) - cY);
                                cz = (float) (0.5 * (z + zo) - cZ);
                                rad = pad + halfMotion;
                            }
                            occluded = GRID.isCubeOccluded(cx, cy, cz, rad);
                        }
                        if (occluded) {
                            culledParticles++;
                        } else {
                            extractParticleFusedChecked(p, flagsArr[i], renderState, rsAcc, camera,
                                    eCamX, eCamY, eCamZ, eQx, eQy, eQz, eQw, partialTick, particleType);
                        }
                    }
                }
            } finally {
                IsomorphParticleFastExtract.clearBatchLayerCache();
            }
            return renderState;
        }

        boolean parFrust = !activeThisFrame && count >= 1024;
        if (parFrust) {
            parDense = dense;
            parFrustum = frustum;
            IsomorphParallelExtract.parallelFor(count, 256, PAR_FRUSTUM_TASK);
            parDense = null;
            parFrustum = null;
        }

        if (!activeThisFrame) {
            IsomorphParticleFastExtract.clearBatchLayerCache();
            try {
                if (parFrust) {
                    byte[] frust = partFrust;
                    for (int i = 0; i < count; i++) {
                        if (frust[i] != 0) {
                            SingleQuadParticle p = dense[i];
                            extractParticleFusedChecked(p, IsomorphParticleFastExtract.flagsOfParticle(p),
                                    renderState, rsAcc, camera,
                                    eCamX, eCamY, eCamZ, eQx, eQy, eQz, eQw, partialTick, particleType);
                        }
                    }
                } else {
                    for (int i = 0; i < count; i++) {
                        SingleQuadParticle p = dense[i];
                        if (p == null) break;
                        ParticlePosAccessor pos = (ParticlePosAccessor) p;
                        if (frustum.pointInFrustum(pos.isomorph$x(), pos.isomorph$y(), pos.isomorph$z())) {
                            extractParticleFusedChecked(p, IsomorphParticleFastExtract.flagsOfParticle(p),
                                    renderState, rsAcc, camera,
                                    eCamX, eCamY, eCamZ, eQx, eQy, eQz, eQw, partialTick, particleType);
                        }
                    }
                }
            } finally {
                IsomorphParticleFastExtract.clearBatchLayerCache();
            }
            return renderState;
        }

        float[] cxArr = partCx;
        float[] cyArr = partCy;
        float[] czArr = partCz;
        float[] radArr = partRad;
        byte[] occ = partOcc;
        int[] visIdx = partVisIdx;
        byte[] frust = partFrust;
        byte[] flagsArr = partFlags;
        double cX = camX, cY = camY, cZ = camZ;
        int m = 0;

        if (hasVerticalOrCeiling) {
            for (int i = 0; i < count; i++) {
                if (parFrust && frust[i] == 0) continue;
                SingleQuadParticle p = dense[i];
                if (p == null) break;
                ParticlePosAccessor pos = (ParticlePosAccessor) p;
                double x = pos.isomorph$x(), y = pos.isomorph$y(), z = pos.isomorph$z();
                if (!parFrust && !frustum.pointInFrustum(x, y, z)) continue;
                double xo = pos.isomorph$xo(), yo = pos.isomorph$yo(), zo = pos.isomorph$zo();
                byte flags = IsomorphParticleFastExtract.flagsOfParticle(p);
                float q2 = IsomorphParticleFastExtract.conservativeQuadSize(p, flags, partialTick) * 2.0f;
                float pad = q2 > 0.45f ? q2 : 0.45f;
                visIdx[m] = i;
                flagsArr[m] = flags;
                if (x == xo && y == yo && z == zo) {
                    cxArr[m] = (float) (x - cX);
                    cyArr[m] = (float) (y - cY);
                    czArr[m] = (float) (z - cZ);
                    radArr[m] = pad;
                } else {
                    float halfMotion = (float) (0.5 * Math.max(
                            Math.abs(x - xo), Math.max(Math.abs(y - yo), Math.abs(z - zo))));
                    cxArr[m] = (float) (0.5 * (x + xo) - cX);
                    cyArr[m] = (float) (0.5 * (y + yo) - cY);
                    czArr[m] = (float) (0.5 * (z + zo) - cZ);
                    radArr[m] = pad + halfMotion;
                }
                m++;
            }
            if (m > 0) {
                int culled = GRID.testParticleCubesBatch(cxArr, cyArr, czArr, radArr, m, occ);
                if (culled > 0) culledParticles += culled;
                IsomorphParticleFastExtract.clearBatchLayerCache();
                try {
                    for (int i = 0; i < m; i++) {
                        if (occ[i] == 0) {
                            extractParticleFusedChecked(dense[visIdx[i]], flagsArr[i], renderState, rsAcc, camera,
                                    eCamX, eCamY, eCamZ, eQx, eQy, eQz, eQw, partialTick, particleType);
                        }
                    }
                } finally {
                    IsomorphParticleFastExtract.clearBatchLayerCache();
                }
            }
        } else {
            double floorY = maxFloorY;
            int[] gridIdx = partGridIdx;
            byte[] gridOcc = partGridOcc;
            int gm = 0;
            for (int i = 0; i < count; i++) {
                if (parFrust && frust[i] == 0) continue;
                SingleQuadParticle p = dense[i];
                if (p == null) break;
                ParticlePosAccessor pos = (ParticlePosAccessor) p;
                double x = pos.isomorph$x(), y = pos.isomorph$y(), z = pos.isomorph$z();
                if (!parFrust && !frustum.pointInFrustum(x, y, z)) continue;
                double xo = pos.isomorph$xo(), yo = pos.isomorph$yo(), zo = pos.isomorph$zo();
                byte flags = IsomorphParticleFastExtract.flagsOfParticle(p);
                float q2 = IsomorphParticleFastExtract.conservativeQuadSize(p, flags, partialTick) * 2.0f;
                float pad = q2 > 0.45f ? q2 : 0.45f;
                visIdx[m] = i;
                flagsArr[m] = flags;
                occ[m] = 0;
                if (Math.min(y, yo) - pad <= floorY) {
                    gridIdx[gm] = m;
                    if (x == xo && y == yo && z == zo) {
                        cxArr[gm] = (float) (x - cX);
                        cyArr[gm] = (float) (y - cY);
                        czArr[gm] = (float) (z - cZ);
                        radArr[gm] = pad;
                    } else {
                        float halfMotion = (float) (0.5 * Math.max(
                                Math.abs(x - xo), Math.max(Math.abs(y - yo), Math.abs(z - zo))));
                        cxArr[gm] = (float) (0.5 * (x + xo) - cX);
                        cyArr[gm] = (float) (0.5 * (y + yo) - cY);
                        czArr[gm] = (float) (0.5 * (z + zo) - cZ);
                        radArr[gm] = pad + halfMotion;
                    }
                    gm++;
                }
                m++;
            }
            if (gm > 0) {
                int culled = GRID.testParticleCubesBatch(cxArr, cyArr, czArr, radArr, gm, gridOcc);
                if (culled > 0) {
                    culledParticles += culled;
                    for (int k = 0; k < gm; k++) {
                        if (gridOcc[k] != 0) occ[gridIdx[k]] = 1;
                    }
                }
            }
            IsomorphParticleFastExtract.clearBatchLayerCache();
            try {
                for (int i = 0; i < m; i++) {
                    if (occ[i] == 0) {
                        extractParticleFusedChecked(dense[visIdx[i]], flagsArr[i], renderState, rsAcc, camera,
                                eCamX, eCamY, eCamZ, eQx, eQy, eQz, eQw, partialTick, particleType);
                    }
                }
            } finally {
                IsomorphParticleFastExtract.clearBatchLayerCache();
            }
        }
        return renderState;
    }

    public static ParticleGroupRenderState extractQuadParticlesBatch(
            Queue<SingleQuadParticle> particles,
            QuadParticleRenderState renderState,
            ParticleRenderType particleType,
            Frustum frustum,
            Camera camera,
            float partialTick) {
        int total = particles.size();
        if (total == 0) {
            return renderState;
        }
        ensureParticleCapacity(total);
        SingleQuadParticle[] all = particles.toArray(partAll);
        int count = Math.min(total, all.length);

        if (!activeThisFrame) {
            try {
                for (int i = 0; i < count; i++) {
                    SingleQuadParticle p = all[i];
                    if (p == null) break;
                    ParticlePosAccessor pos = (ParticlePosAccessor) p;
                    if (frustum.pointInFrustum(pos.isomorph$x(), pos.isomorph$y(), pos.isomorph$z())) {
                        extractParticleChecked(p, renderState, camera, partialTick, particleType);
                    }
                }
            } finally {
                if (all == partAll) {
                    Arrays.fill(partAll, 0, count, null);
                }
            }
            return renderState;
        }

        float[] cxArr = partCx;
        float[] cyArr = partCy;
        float[] czArr = partCz;
        float[] radArr = partRad;
        byte[] occ = partOcc;
        double cX = camX, cY = camY, cZ = camZ;
        int m = 0;

        try {
            if (hasVerticalOrCeiling) {
                for (int i = 0; i < count; i++) {
                    SingleQuadParticle p = all[i];
                    if (p == null) break;
                    ParticlePosAccessor pos = (ParticlePosAccessor) p;
                    double x = pos.isomorph$x(), y = pos.isomorph$y(), z = pos.isomorph$z();
                    if (!frustum.pointInFrustum(x, y, z)) continue;
                    double xo = pos.isomorph$xo(), yo = pos.isomorph$yo(), zo = pos.isomorph$zo();
                    float q2 = IsomorphParticleFastExtract.conservativeQuadSize(p, partialTick) * 2.0f;
                    float pad = q2 > 0.45f ? q2 : 0.45f;
                    all[m] = p;
                    if (x == xo && y == yo && z == zo) {
                        cxArr[m] = (float) (x - cX);
                        cyArr[m] = (float) (y - cY);
                        czArr[m] = (float) (z - cZ);
                        radArr[m] = pad;
                    } else {
                        float halfMotion = (float) (0.5 * Math.max(
                                Math.abs(x - xo), Math.max(Math.abs(y - yo), Math.abs(z - zo))));
                        cxArr[m] = (float) (0.5 * (x + xo) - cX);
                        cyArr[m] = (float) (0.5 * (y + yo) - cY);
                        czArr[m] = (float) (0.5 * (z + zo) - cZ);
                        radArr[m] = pad + halfMotion;
                    }
                    m++;
                }
                if (m > 0) {
                    int culled = GRID.testParticleCubesBatch(cxArr, cyArr, czArr, radArr, m, occ);
                    if (culled > 0) culledParticles += culled;
                    for (int i = 0; i < m; i++) {
                        if (occ[i] == 0) {
                            extractParticleChecked(all[i], renderState, camera, partialTick, particleType);
                        }
                    }
                }
            } else {
                double floorY = maxFloorY;
                int[] gridIdx = partGridIdx;
                byte[] gridOcc = partGridOcc;
                int gm = 0;
                for (int i = 0; i < count; i++) {
                    SingleQuadParticle p = all[i];
                    if (p == null) break;
                    ParticlePosAccessor pos = (ParticlePosAccessor) p;
                    double x = pos.isomorph$x(), y = pos.isomorph$y(), z = pos.isomorph$z();
                    if (!frustum.pointInFrustum(x, y, z)) continue;
                    double xo = pos.isomorph$xo(), yo = pos.isomorph$yo(), zo = pos.isomorph$zo();
                    float q2 = IsomorphParticleFastExtract.conservativeQuadSize(p, partialTick) * 2.0f;
                    float pad = q2 > 0.45f ? q2 : 0.45f;
                    all[m] = p;
                    occ[m] = 0;
                    if (Math.min(y, yo) - pad <= floorY) {
                        gridIdx[gm] = m;
                        if (x == xo && y == yo && z == zo) {
                            cxArr[gm] = (float) (x - cX);
                            cyArr[gm] = (float) (y - cY);
                            czArr[gm] = (float) (z - cZ);
                            radArr[gm] = pad;
                        } else {
                            float halfMotion = (float) (0.5 * Math.max(
                                    Math.abs(x - xo), Math.max(Math.abs(y - yo), Math.abs(z - zo))));
                            cxArr[gm] = (float) (0.5 * (x + xo) - cX);
                            cyArr[gm] = (float) (0.5 * (y + yo) - cY);
                            czArr[gm] = (float) (0.5 * (z + zo) - cZ);
                            radArr[gm] = pad + halfMotion;
                        }
                        gm++;
                    }
                    m++;
                }
                if (gm > 0) {
                    int culled = GRID.testParticleCubesBatch(cxArr, cyArr, czArr, radArr, gm, gridOcc);
                    if (culled > 0) {
                        culledParticles += culled;
                        for (int k = 0; k < gm; k++) {
                            if (gridOcc[k] != 0) occ[gridIdx[k]] = 1;
                        }
                    }
                }
                for (int i = 0; i < m; i++) {
                    if (occ[i] == 0) {
                        extractParticleChecked(all[i], renderState, camera, partialTick, particleType);
                    }
                }
            }
        } finally {
            if (all == partAll) {
                Arrays.fill(partAll, 0, count, null);
            }
        }
        return renderState;
    }

    private static void commitWorkerSoaBuffer(
            IsomorphParticleFastExtract.WorkerSoaBuffer buf,
            SingleQuadParticle[] dense,
            byte[] flagsArr,
            QuadParticleRenderState renderState,
            IsomorphQuadRenderStateAccess rsAcc,
            Camera camera,
            double eCamX, double eCamY, double eCamZ,
            float eQx, float eQy, float eQz, float eQw,
            float partialTick,
            ParticleRenderType particleType) {
        int outCount = buf.outCount;
        int fbCount = buf.fbCount;
        if (fbCount == 0 && buf.uniformLayer) {
            if (outCount > 0) {
                commitSoaRun(buf, buf.firstLayer, 0, outCount, buf.uniformQuat, renderState, rsAcc);
            }
            return;
        }
        int cur = 0;
        int[] fbPos = buf.fbOutPos;
        int[] fbIdx = buf.fbPartIdx;
        byte[] fbMode = buf.fbMode;
        for (int f = 0; f < fbCount; f++) {
            int nextPos = fbPos[f];
            if (nextPos > cur) {
                commitSoaRange(buf, cur, nextPos, renderState, rsAcc);
                cur = nextPos;
            }
            int pi = fbIdx[f];
            SingleQuadParticle p = dense[pi];
            if (fbMode[f] == 1) {
                extractParticleFusedChecked(p, flagsArr[pi], renderState, rsAcc, camera,
                        eCamX, eCamY, eCamZ, eQx, eQy, eQz, eQw, partialTick, particleType);
            } else {
                ParticlePosAccessor pos = (ParticlePosAccessor) p;
                double x = pos.isomorph$x(), y = pos.isomorph$y(), z = pos.isomorph$z();
                double xo = pos.isomorph$xo(), yo = pos.isomorph$yo(), zo = pos.isomorph$zo();
                float q2 = p.getQuadSize(partialTick) * 2.0f;
                float pad = q2 > 0.45f ? q2 : 0.45f;
                boolean occluded = false;
                if (hasVerticalOrCeiling || Math.min(y, yo) - pad <= maxFloorY) {
                    float cx, cy, cz, rad;
                    if (x == xo && y == yo && z == zo) {
                        cx = (float) (x - camX);
                        cy = (float) (y - camY);
                        cz = (float) (z - camZ);
                        rad = pad;
                    } else {
                        float halfMotion = (float) (0.5 * Math.max(
                                Math.abs(x - xo), Math.max(Math.abs(y - yo), Math.abs(z - zo))));
                        cx = (float) (0.5 * (x + xo) - camX);
                        cy = (float) (0.5 * (y + yo) - camY);
                        cz = (float) (0.5 * (z + zo) - camZ);
                        rad = pad + halfMotion;
                    }
                    occluded = GRID.isCubeOccluded(cx, cy, cz, rad);
                }
                if (occluded) {
                    culledParticles++;
                } else {
                    extractParticleFusedChecked(p, flagsArr[pi], renderState, rsAcc, camera,
                            eCamX, eCamY, eCamZ, eQx, eQy, eQz, eQw, partialTick, particleType);
                }
            }
        }
        if (cur < outCount) {
            commitSoaRange(buf, cur, outCount, renderState, rsAcc);
        }
    }

    private static void commitSoaRange(
            IsomorphParticleFastExtract.WorkerSoaBuffer buf,
            int start,
            int end,
            QuadParticleRenderState renderState,
            IsomorphQuadRenderStateAccess rsAcc) {
        if (buf.uniformLayer) {
            commitSoaRun(buf, buf.firstLayer, start, end - start, buf.uniformQuat, renderState, rsAcc);
            return;
        }
        SingleQuadParticle.Layer[] layers = buf.layers;
        int i = start;
        while (i < end) {
            SingleQuadParticle.Layer layer = layers[i];
            int j = i + 1;
            while (j < end && layers[j] == layer) {
                j++;
            }
            commitSoaRun(buf, layer, i, j - i, buf.uniformQuat, renderState, rsAcc);
            i = j;
        }
    }

    private static void commitSoaRun(
            IsomorphParticleFastExtract.WorkerSoaBuffer buf,
            SingleQuadParticle.Layer layer,
            int off,
            int len,
            boolean uniformQuat,
            QuadParticleRenderState renderState,
            IsomorphQuadRenderStateAccess rsAcc) {
        QuadParticleStorageAccess storage = rsAcc.isomorph$getActiveSoaStorage(layer);
        if (storage == null) {
            renderState.add(layer,
                    buf.px[off], buf.py[off], buf.pz[off],
                    buf.qx[off], buf.qy[off], buf.qz[off], buf.qw[off],
                    buf.size[off], buf.u0[off], buf.u1[off], buf.v0[off], buf.v1[off],
                    buf.argb[off], buf.light[off]);
            off++;
            len--;
            if (len <= 0) {
                return;
            }
            storage = rsAcc.isomorph$getActiveSoaStorage(layer);
        }
        if (storage != null && storage.isomorph$appendSoaBulk(
                buf.px, buf.py, buf.pz, buf.qx, buf.qy, buf.qz, buf.qw,
                buf.size, buf.u0, buf.u1, buf.v0, buf.v1, buf.argb, buf.light,
                off, len, uniformQuat, buf.uqx, buf.uqy, buf.uqz, buf.uqw)) {
            rsAcc.isomorph$addParticleCount(len);
            return;
        }
        int end = off + len;
        for (int i = off; i < end; i++) {
            renderState.add(layer,
                    buf.px[i], buf.py[i], buf.pz[i],
                    buf.qx[i], buf.qy[i], buf.qz[i], buf.qw[i],
                    buf.size[i], buf.u0[i], buf.u1[i], buf.v0[i], buf.v1[i],
                    buf.argb[i], buf.light[i]);
        }
    }

    private static void extractParticleFusedChecked(
            SingleQuadParticle p, byte flags, QuadParticleRenderState renderState, IsomorphQuadRenderStateAccess rsAcc,
            Camera camera, double camX, double camY, double camZ,
            float qx, float qy, float qz, float qw,
            float partialTick, ParticleRenderType particleType) {
        try {
            if (IsomorphClient.enabled
                    && IsomorphParticleFastExtract.tryExtractDirectFused(
                            p, flags, renderState, rsAcc, camX, camY, camZ, qx, qy, qz, qw, partialTick)) {
                return;
            }
            p.extract(renderState, camera, partialTick);
        } catch (Throwable t) {
            CrashReport report = CrashReport.forThrowable(t, "Rendering Particle");
            CrashReportCategory cat = report.addCategory("Particle being rendered");
            cat.setDetail("Particle", p::toString);
            cat.setDetail("Particle Type", particleType::toString);
            throw new ReportedException(report);
        }
    }

    private static void extractParticleChecked(
            SingleQuadParticle p, QuadParticleRenderState renderState,
            Camera camera, float partialTick, ParticleRenderType particleType) {
        try {
            if (IsomorphClient.enabled
                    && IsomorphParticleFastExtract.tryExtractDirect(p, renderState, camera, partialTick)) {
                return;
            }
            p.extract(renderState, camera, partialTick);
        } catch (Throwable t) {
            CrashReport report = CrashReport.forThrowable(t, "Rendering Particle");
            CrashReportCategory cat = report.addCategory("Particle being rendered");
            cat.setDetail("Particle", p::toString);
            cat.setDetail("Particle Type", particleType::toString);
            throw new ReportedException(report);
        }
    }

    private static void ensureParticleCapacity(int needed) {
        if (needed <= partAll.length) return;
        int cap = partAll.length;
        while (cap < needed) cap <<= 1;
        partAll = new SingleQuadParticle[cap];
        partCx = new float[cap];
        partCy = new float[cap];
        partCz = new float[cap];
        partRad = new float[cap];
        partOcc = new byte[cap];
        partGridIdx = new int[cap];
        partGridOcc = new byte[cap];
        partVisIdx = new int[cap];
        partFrust = new byte[cap];
        partFlags = new byte[cap];
    }

    private static void scanMergedOpaqueWalls(
            ClientLevel level, LevelRenderer levelRenderer, int bx, int by, int bz) {
        wallCount = 0;
        int minX = bx - SCAN_XZ, maxX = bx + SCAN_XZ;
        int minY = Math.max(level.getMinY(), by - SCAN_Y);
        int maxY = Math.min(level.getMaxY() - 1, by + SCAN_Y);
        int minZ = bz - SCAN_XZ, maxZ = bz + SCAN_XZ;
        int spanX = maxX - minX + 1;
        int height = maxY - minY + 1;
        int spanZ = maxZ - minZ + 1;
        if (height <= 1) return;

        int camCx = bx >> 4;
        int camCy = by >> 4;
        int camCz = bz >> 4;
        chunkCacheBaseX = camCx - 1;
        chunkCacheBaseZ = camCz - 1;
        sectionCacheBaseY = camCy - 1;
        long fadeInMs = Util.toMillis(Minecraft.getInstance().options.chunkSectionFadeInTime().get());
        boolean anyUnreadyNonEmpty = false;
        boolean anyNonEmptyNear = false;
        int maskBuilds = 0;
        int nearMask = 0;
        for (int dz = 0; dz < 3; dz++) {
            int cz = chunkCacheBaseZ + dz;
            for (int dx = 0; dx < 3; dx++) {
                int cx = chunkCacheBaseX + dx;
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                LevelChunkSection[] secs = chunk != null ? chunk.getSections() : null;
                for (int dy = 0; dy < 3; dy++) {
                    int sy = sectionCacheBaseY + dy;
                    int slot = (dy * 3 + dz) * 3 + dx;
                    int sIdx = secs != null ? level.getSectionIndexFromSectionY(sy) : -1;
                    LevelChunkSection sec = (secs != null && sIdx >= 0 && sIdx < secs.length) ? secs[sIdx] : null;
                    if (sec == null || sec.hasOnlyAir()) {
                        SECTION_MASKS[slot] = null;
                        continue;
                    }
                    boolean ready = levelRenderer.isSectionCompiledAndVisible(
                            READY_POS.set((cx << 4) + 8, (sy << 4) + 8, (cz << 4) + 8), fadeInMs)
                            && (!IsomorphModules.REPLACED
                                    || IsomorphSodiumBridge.isSectionStrictlyReady(levelRenderer, level, chunk, cx, sy, cz));
                    if (ready) {
                        nearMask |= (1 << slot);
                    }
                    if (!ready) {
                        SECTION_MASKS[slot] = null;
                        anyUnreadyNonEmpty = true;
                    } else {
                        IsomorphOpaqueMaskAccess acc = (IsomorphOpaqueMaskAccess) (Object) sec;
                        if (!acc.isomorph$isOpaqueMaskReady()) {
                            if (maskBuilds >= MAX_MASK_BUILDS_PER_FRAME) {
                                SECTION_MASKS[slot] = null;
                                anyUnreadyNonEmpty = true;
                                continue;
                            }
                            maskBuilds++;
                        }
                        byte st = acc.isomorph$ensureOpaqueMask();
                        long[] maskArr = (st == IsomorphOpaqueMaskAccess.STATE_FULL)
                                ? FULL_SECTION_MASK
                                : (st == IsomorphOpaqueMaskAccess.STATE_MIXED ? acc.isomorph$opaqueMask() : null);
                        SECTION_MASKS[slot] = maskArr;
                        if (maskArr != null) {
                            anyNonEmptyNear = true;
                        }
                    }
                }
            }
        }
        lastNearReadyMask = nearMask;
        if (!levelRenderer.hasRenderedAllSections()) {
            geometryDirty = true;
        } else if (anyUnreadyNonEmpty) {
            pendingReadyRescan = true;
        }

        if (anyNonEmptyNear) {
            for (int dz = 1; dz <= SCAN_XZ; dz++) {
                scanZPlane(bz + dz, bz + dz - 1, bz + dz + INSET, minX, spanX, minY, height);
                scanZPlane(bz - dz, bz - dz + 1, bz - dz + 1.0f - INSET, minX, spanX, minY, height);
            }
            for (int dx = 1; dx <= SCAN_XZ; dx++) {
                scanXPlane(bx + dx, bx + dx - 1, bx + dx + INSET, minY, height, minZ, spanZ);
                scanXPlane(bx - dx, bx - dx + 1, bx - dx + 1.0f - INSET, minY, height, minZ, spanZ);
            }
            for (int dy = 1; dy <= SCAN_Y; dy++) {
                if (by + dy <= maxY) {
                    scanYPlane(by + dy, by + dy - 1, by + dy + INSET, minZ, spanZ, minX, spanX);
                }
                if (by - dy >= minY) {
                    scanYPlane(by - dy, by - dy + 1, by - dy + 1.0f - INSET, minZ, spanZ, minX, spanX);
                }
            }
        }
        if (!(cachedEmptyDistant && camCx == cachedDistantCx && camCy == cachedDistantCy
                && camCz == cachedDistantCz && !anyUnreadyNonEmpty)) {
            int beforeDistant = wallCount;
            boolean distantIncomplete = scanDistantSectionFaces(
                    level, levelRenderer, camCx, camCy, camCz, fadeInMs, maskBuilds);
            cachedDistantCx = camCx;
            cachedDistantCy = camCy;
            cachedDistantCz = camCz;
            cachedEmptyDistant = !distantIncomplete && (wallCount == beforeDistant);
        }
    }

    private static int computeNearReadyMask(
            ClientLevel level, LevelRenderer levelRenderer, int camCx, int camCy, int camCz, long fadeInMs) {
        int baseX = camCx - 1, baseY = camCy - 1, baseZ = camCz - 1;
        int mask = 0;
        for (int dz = 0; dz < 3; dz++) {
            int cz = baseZ + dz;
            for (int dx = 0; dx < 3; dx++) {
                int cx = baseX + dx;
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                LevelChunkSection[] secs = chunk != null ? chunk.getSections() : null;
                for (int dy = 0; dy < 3; dy++) {
                    int sy = baseY + dy;
                    int sIdx = secs != null ? level.getSectionIndexFromSectionY(sy) : -1;
                    LevelChunkSection sec = (secs != null && sIdx >= 0 && sIdx < secs.length) ? secs[sIdx] : null;
                    if (sec == null || sec.hasOnlyAir()) {
                        continue;
                    }
                    int slot = (dy * 3 + dz) * 3 + dx;
                    if (levelRenderer.isSectionCompiledAndVisible(
                                    READY_POS.set((cx << 4) + 8, (sy << 4) + 8, (cz << 4) + 8), fadeInMs)
                            && (!IsomorphModules.REPLACED
                                    || IsomorphSodiumBridge.isSectionStrictlyReady(levelRenderer, level, chunk, cx, sy, cz))) {
                        mask |= (1 << slot);
                    }
                }
            }
        }
        return mask;
    }

    private static boolean scanDistantSectionFaces(
            ClientLevel level, LevelRenderer levelRenderer,
            int camCx, int camCy, int camCz, long fadeInMs, int maskBuilds) {
        boolean incomplete = false;
        for (int ring = 2; ring <= 3 && wallCount < MAX_WALLS; ring++) {
            for (int dz = -ring; dz <= ring && wallCount < MAX_WALLS; dz++) {
                int cz = camCz + dz;
                for (int dx = -ring; dx <= ring && wallCount < MAX_WALLS; dx++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != ring) continue;
                    int cx = camCx + dx;
                    LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                    if (chunk == null) continue;
                    LevelChunkSection[] secs = chunk.getSections();
                    for (int dy = -1; dy <= 1 && wallCount < MAX_WALLS; dy++) {
                        int sy = camCy + dy;
                        int sIdx = level.getSectionIndexFromSectionY(sy);
                        if (sIdx < 0 || sIdx >= secs.length) continue;
                        LevelChunkSection sec = secs[sIdx];
                        if (sec == null || sec.hasOnlyAir()) continue;
                        boolean ready = levelRenderer.isSectionCompiledAndVisible(
                                READY_POS.set((cx << 4) + 8, (sy << 4) + 8, (cz << 4) + 8), fadeInMs)
                                && (!IsomorphModules.REPLACED
                                        || IsomorphSodiumBridge.isSectionStrictlyReady(levelRenderer, level, chunk, cx, sy, cz));
                        if (!ready) {
                            pendingReadyRescan = true;
                            incomplete = true;
                            continue;
                        }
                        IsomorphOpaqueMaskAccess acc = (IsomorphOpaqueMaskAccess) (Object) sec;
                        if (!acc.isomorph$isOpaqueMaskReady()) {
                            if (maskBuilds >= MAX_MASK_BUILDS_PER_FRAME) {
                                pendingReadyRescan = true;
                                incomplete = true;
                                continue;
                            }
                            maskBuilds++;
                        }
                        int fm = acc.isomorph$fullFaceMask();
                        if (fm == 0) continue;
                        int x0 = cx << 4, y0 = sy << 4, z0 = cz << 4;
                        if (dx > 0 && (fm & SectionOpaqueMask.FACE_NEG_X) != 0 && wallCount < MAX_WALLS) {
                            appendDistantWall(0, x0 + INSET, y0, y0 + 16, z0, z0 + 16);
                        } else if (dx < 0 && (fm & SectionOpaqueMask.FACE_POS_X) != 0 && wallCount < MAX_WALLS) {
                            appendDistantWall(0, x0 + 16.0f - INSET, y0, y0 + 16, z0, z0 + 16);
                        }
                        if (dz > 0 && (fm & SectionOpaqueMask.FACE_NEG_Z) != 0 && wallCount < MAX_WALLS) {
                            appendDistantWall(2, z0 + INSET, x0, x0 + 16, y0, y0 + 16);
                        } else if (dz < 0 && (fm & SectionOpaqueMask.FACE_POS_Z) != 0 && wallCount < MAX_WALLS) {
                            appendDistantWall(2, z0 + 16.0f - INSET, x0, x0 + 16, y0, y0 + 16);
                        }
                    }
                }
            }
        }
        return incomplete;
    }

    private static void appendDistantWall(int axis, float coord, int u0, int u1, int v0, int v1) {
        int i = wallCount++;
        WALL_AXIS[i] = axis; WALL_COORD[i] = coord;
        WALL_MIN_U[i] = u0; WALL_MAX_U[i] = u1;
        WALL_MIN_V[i] = v0; WALL_MAX_V[i] = v1;
        WALL_AREA[i] = 256;
    }

    private static void scanZPlane(
            int wz, int frontZ, float planeCoord, int minX, int spanX, int minY, int height) {
        int rz = (wz >> 4) - chunkCacheBaseZ;
        if (rz < 0 || rz >= 3) return;
        int frz = (frontZ >> 4) - chunkCacheBaseZ;
        boolean frontInBounds = frz >= 0 && frz < 3;
        int zWordOff = (wz & 15) >>> 2;
        int zShift = (wz & 3) << 4;
        int fzWordOff = (frontZ & 15) >>> 2;
        int fzShift = (frontZ & 3) << 4;

        int maxXExcl = minX + spanX;
        int maxYExcl = minY + height;
        for (int r = 0; r < height; r++) ROW_BITS[r] = 0L;

        for (int rx = 0; rx < 3; rx++) {
            int secX0 = (chunkCacheBaseX + rx) << 4;
            int x0 = Math.max(minX, secX0);
            int x1 = Math.min(maxXExcl, secX0 + 16);
            if (x0 >= x1) continue;
            int lx0 = x0 & 15;
            long cntMask = (1L << (x1 - x0)) - 1L;
            int colShift = x0 - minX;

            for (int rsy = 0; rsy < 3; rsy++) {
                long[] mA = SECTION_MASKS[(rsy * 3 + rz) * 3 + rx];
                if (mA == null) continue;
                int secY0 = (sectionCacheBaseY + rsy) << 4;
                int y0 = Math.max(minY, secY0);
                int y1 = Math.min(maxYExcl, secY0 + 16);
                if (y0 >= y1) continue;
                long[] mB = frontInBounds ? SECTION_MASKS[(rsy * 3 + frz) * 3 + rx] : null;
                for (int wy = y0; wy < y1; wy++) {
                    int ly = wy & 15;
                    int solid16 = (int) (mA[(ly << 2) | zWordOff] >>> zShift);
                    int front16 = mB != null ? (int) (mB[(ly << 2) | fzWordOff] >>> fzShift) : 0;
                    long exp = ((long) ((solid16 & ~front16) >>> lx0)) & cntMask;
                    if (exp != 0L) {
                        ROW_BITS[wy - minY] |= exp << colShift;
                    }
                }
            }
        }
        int solidCount = 0;
        for (int r = 0; r < height; r++) {
            solidCount += Long.bitCount(ROW_BITS[r]);
        }
        if (solidCount >= 6) {
            extractLargestRects(2, planeCoord, minX, minY, spanX, height);
        }
    }

    private static void scanXPlane(
            int wx, int frontX, float planeCoord, int minY, int height, int minZ, int spanZ) {
        int rx = (wx >> 4) - chunkCacheBaseX;
        if (rx < 0 || rx >= 3) return;
        int frx = (frontX >> 4) - chunkCacheBaseX;
        boolean frontInBounds = frx >= 0 && frx < 3;
        int lx = wx & 15;
        int flx = frontX & 15;

        int maxYExcl = minY + height;
        int maxZExcl = minZ + spanZ;
        for (int r = 0; r < spanZ; r++) ROW_BITS[r] = 0L;

        for (int rz = 0; rz < 3; rz++) {
            int secZ0 = (chunkCacheBaseZ + rz) << 4;
            int z0 = Math.max(minZ, secZ0);
            int z1 = Math.min(maxZExcl, secZ0 + 16);
            if (z0 >= z1) continue;
            int zGrpStart = (z0 & 15) >>> 2;
            int zGrpEnd = ((z1 - 1) & 15) >>> 2;

            for (int rsy = 0; rsy < 3; rsy++) {
                long[] mA = SECTION_MASKS[(rsy * 3 + rz) * 3 + rx];
                if (mA == null) continue;
                int secY0 = (sectionCacheBaseY + rsy) << 4;
                int y0 = Math.max(minY, secY0);
                int y1 = Math.min(maxYExcl, secY0 + 16);
                if (y0 >= y1) continue;
                long[] mB = frontInBounds ? SECTION_MASKS[(rsy * 3 + rz) * 3 + frx] : null;
                for (int wy = y0; wy < y1; wy++) {
                    int ly = wy & 15;
                    long colBit = 1L << (wy - minY);
                    int yBase = ly << 2;
                    for (int zg = zGrpStart; zg <= zGrpEnd; zg++) {
                        long wA = (mA[yBase | zg] >>> lx) & 0x0001_0001_0001_0001L;
                        if (wA == 0L) continue;
                        long wB = mB != null ? ((mB[yBase | zg] >>> flx) & 0x0001_0001_0001_0001L) : 0L;
                        long exp4 = wA & ~wB;
                        if (exp4 == 0L) continue;

                        int m4 = (int) ((exp4 * 0x0001_0002_0004_0008L) >>> 48) & 0xF;
                        int wzBase = secZ0 + (zg << 2);
                        while (m4 != 0) {
                            int sub = Integer.numberOfTrailingZeros(m4);
                            int wz = wzBase + sub;
                            if (wz >= z0 && wz < z1) {
                                ROW_BITS[wz - minZ] |= colBit;
                            }
                            m4 &= m4 - 1;
                        }
                    }
                }
            }
        }
        int solidCount = 0;
        for (int r = 0; r < spanZ; r++) {
            solidCount += Long.bitCount(ROW_BITS[r]);
        }
        if (solidCount >= 6) {
            extractLargestRects(0, planeCoord, minY, minZ, height, spanZ);
        }
    }

    private static void scanYPlane(
            int wy, int frontY, float planeCoord, int minZ, int spanZ, int minX, int spanX) {
        int rsy = (wy >> 4) - sectionCacheBaseY;
        if (rsy < 0 || rsy >= 3) return;
        int frsy = (frontY >> 4) - sectionCacheBaseY;
        boolean frontInBounds = frsy >= 0 && frsy < 3;
        int yBase = (wy & 15) << 2;
        int fyBase = (frontY & 15) << 2;

        int maxXExcl = minX + spanX;
        int maxZExcl = minZ + spanZ;
        for (int r = 0; r < spanX; r++) ROW_BITS[r] = 0L;

        for (int rz = 0; rz < 3; rz++) {
            int secZ0 = (chunkCacheBaseZ + rz) << 4;
            int z0 = Math.max(minZ, secZ0);
            int z1 = Math.min(maxZExcl, secZ0 + 16);
            if (z0 >= z1) continue;
            int zGrpStart = (z0 & 15) >>> 2;
            int zGrpEnd = ((z1 - 1) & 15) >>> 2;

            for (int rx = 0; rx < 3; rx++) {
                long[] mA = SECTION_MASKS[(rsy * 3 + rz) * 3 + rx];
                if (mA == null) continue;
                int secX0 = (chunkCacheBaseX + rx) << 4;
                int x0 = Math.max(minX, secX0);
                int x1 = Math.min(maxXExcl, secX0 + 16);
                if (x0 >= x1) continue;
                int lx0 = x0 & 15;
                int xCntMask = (1 << (x1 - x0)) - 1;
                int rowBase = x0 - minX;
                long[] mB = frontInBounds ? SECTION_MASKS[(frsy * 3 + rz) * 3 + rx] : null;

                for (int zg = zGrpStart; zg <= zGrpEnd; zg++) {
                    long exp64 = mA[yBase | zg] & ~(mB != null ? mB[fyBase | zg] : 0L);
                    if (exp64 == 0L) continue;
                    int wzBase = secZ0 + (zg << 2);
                    for (int sub = 0; sub < 4; sub++) {
                        int wz = wzBase + sub;
                        if (wz < z0 || wz >= z1) continue;
                        int bits = ((int) (exp64 >>> (sub << 4)) >>> lx0) & xCntMask;
                        if (bits == 0) continue;
                        long zBit = 1L << (wz - minZ);
                        while (bits != 0) {
                            int k = Integer.numberOfTrailingZeros(bits);
                            ROW_BITS[rowBase + k] |= zBit;
                            bits &= bits - 1;
                        }
                    }
                }
            }
        }
        int solidCount = 0;
        for (int r = 0; r < spanX; r++) {
            solidCount += Long.bitCount(ROW_BITS[r]);
        }
        if (solidCount >= 9) {
            extractLargestRects(1, planeCoord, minZ, minX, spanZ, spanX);
        }
    }

    private static void extractLargestRects(
            int axis, float planeCoord, int uBase, int vBase, int w, int h) {
        for (int x = 0; x <= w; x++) HIST[x] = 0;
        int bestArea = 5;
        int bestU0 = 0, bestU1 = 0, bestV0 = 0, bestV1 = 0;
        for (int y = 0; y < h; y++) {
            long row = ROW_BITS[y];
            int top = 0;
            for (int x = 0; x <= w; x++) {
                HIST[x] = (x < w && ((row >>> x) & 1L) != 0L) ? HIST[x] + 1 : 0;
                while (top > 0 && HIST[STACK[top - 1]] > HIST[x]) {
                    int rectH = HIST[STACK[--top]];
                    int left = top == 0 ? 0 : STACK[top - 1] + 1;
                    int rectW = x - left;
                    int area = rectW * rectH;
                    if (area > bestArea) {
                        bestArea = area;
                        bestU0 = uBase + left;
                        bestU1 = uBase + x;
                        bestV0 = vBase + y + 1 - rectH;
                        bestV1 = vBase + y + 1;
                    }
                }
                STACK[top++] = x;
            }
        }
        if (bestArea >= 6) {
            insertWall(axis, planeCoord, bestU0, bestU1, bestV0, bestV1, bestArea);
        }
    }

    private static void insertWall(
            int axis, float coord, int u0, int u1, int v0, int v1, int area) {
        if (wallCount < NEAR_WALL_CAP) {
            int i = wallCount++;
            WALL_AXIS[i] = axis; WALL_COORD[i] = coord;
            WALL_MIN_U[i] = u0; WALL_MAX_U[i] = u1;
            WALL_MIN_V[i] = v0; WALL_MAX_V[i] = v1;
            WALL_AREA[i] = area;
            return;
        }
        int minIdx = 0;
        int minArea = WALL_AREA[0];
        for (int i = 1; i < NEAR_WALL_CAP; i++) {
            if (WALL_AREA[i] < minArea) {
                minArea = WALL_AREA[i];
                minIdx = i;
            }
        }
        if (area > minArea) {
            WALL_AXIS[minIdx] = axis; WALL_COORD[minIdx] = coord;
            WALL_MIN_U[minIdx] = u0; WALL_MAX_U[minIdx] = u1;
            WALL_MIN_V[minIdx] = v0; WALL_MAX_V[minIdx] = v1;
            WALL_AREA[minIdx] = area;
        }
    }
}
