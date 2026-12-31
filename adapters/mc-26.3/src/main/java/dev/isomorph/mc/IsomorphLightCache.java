package dev.isomorph.mc;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.isomorph.core.l1.SpatialLightCache;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.Mth;
import net.minecraft.world.level.BlockAndLightGetter;

public final class IsomorphLightCache {

    private static final SpatialLightCache PARTICLE_LIGHT = new SpatialLightCache(8192);
    private static final BlockPos.MutableBlockPos SCRATCH_POS = new BlockPos.MutableBlockPos();

    private static ClientLevel activeLevel;
    private static boolean inFrame;
    private static int lastBx = Integer.MIN_VALUE;
    private static int lastBy;
    private static int lastBz;
    private static int lastLight;
    private static boolean probeHit;
    private static int probeVal;
    private static long localMruHits;

    private IsomorphLightCache() {}

    public static void beginFrame(ClientLevel level) {
        if (IsomorphClient.renderThread == null) {
            IsomorphClient.renderThread = Thread.currentThread();
        }
        if (level != activeLevel) {
            activeLevel = level;
            PARTICLE_LIGHT.invalidate();
            lastBx = Integer.MIN_VALUE;
        }
        probeHit = false;
        inFrame = (level != null);
    }

    public static void endFrame() {
        inFrame = false;
        probeHit = false;
    }

    public static void invalidateTickOrLight() {
        PARTICLE_LIGHT.nextFrame();
        lastBx = Integer.MIN_VALUE;
        probeHit = false;
    }

    public static void invalidateSection(int sx, int sy, int sz) {
        PARTICLE_LIGHT.invalidateSection(sx, sy, sz);
        if ((lastBx >> 4) == sx && (lastBy >> 4) == sy && (lastBz >> 4) == sz) {
            lastBx = Integer.MIN_VALUE;
        }
        probeHit = false;
    }

    public static void invalidateChunk(int cx, int cz) {
        int minX = cx << 4;
        int minZ = cz << 4;
        PARTICLE_LIGHT.invalidateRegion(minX, -2048, minZ, minX + 15, 2048, minZ + 15);
        if ((lastBx >> 4) == cx && (lastBz >> 4) == cz) {
            lastBx = Integer.MIN_VALUE;
        }
        probeHit = false;
    }

    public static void invalidateRegion(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        PARTICLE_LIGHT.invalidateRegion(minX, minY, minZ, maxX, maxY, maxZ);
        lastBx = Integer.MIN_VALUE;
        probeHit = false;
    }

    public static void invalidate() {
        activeLevel = null;
        inFrame = false;
        lastBx = Integer.MIN_VALUE;
        probeHit = false;
        PARTICLE_LIGHT.invalidate();
    }

    public static BlockPos probeParticleScratchPos(double x, double y, double z) {
        if (Thread.currentThread() != IsomorphClient.renderThread) {
            return BlockPos.containing(x, y, z);
        }
        int bx = Mth.floor(x);
        int by = Mth.floor(y);
        int bz = Mth.floor(z);
        SCRATCH_POS.set(bx, by, bz);
        if (inFrame) {
            if (bx == lastBx && by == lastBy && bz == lastBz) {
                localMruHits++;
                probeHit = true;
                probeVal = lastLight;
                return SCRATCH_POS;
            }
            int cached = PARTICLE_LIGHT.getNoMruWrite(bx, by, bz);
            if (cached != SpatialLightCache.MISS) {
                lastBx = bx;
                lastBy = by;
                lastBz = bz;
                lastLight = cached;
                probeHit = true;
                probeVal = cached;
                return SCRATCH_POS;
            }
        }
        probeHit = false;
        return SCRATCH_POS;
    }

    public static boolean isProbeHit(ClientLevel level) {
        return probeHit && inFrame && level == activeLevel
                && Thread.currentThread() == IsomorphClient.renderThread;
    }

    public static int consumeOrComputeParticleLight(
            BlockAndLightGetter getter, BlockPos pos, Operation<Integer> original) {
        if (inFrame && getter == activeLevel && Thread.currentThread() == IsomorphClient.renderThread) {
            if (probeHit) {
                probeHit = false;
                return probeVal;
            }
            int bx = pos.getX(), by = pos.getY(), bz = pos.getZ();
            int light = original.call(getter, pos);
            PARTICLE_LIGHT.put(bx, by, bz, light);
            lastBx = bx;
            lastBy = by;
            lastBz = bz;
            lastLight = light;
            return light;
        }
        return original.call(getter, pos);
    }

    public static BlockPos particleScratchPos(double x, double y, double z) {
        if (Thread.currentThread() == IsomorphClient.renderThread) {
            return SCRATCH_POS.set(Mth.floor(x), Mth.floor(y), Mth.floor(z));
        }
        return BlockPos.containing(x, y, z);
    }

    public static int getParticleLightAt(BlockAndLightGetter getter, BlockPos pos, Operation<Integer> original) {
        if (inFrame && getter == activeLevel && Thread.currentThread() == IsomorphClient.renderThread) {
            int bx = pos.getX(), by = pos.getY(), bz = pos.getZ();
            int cached = PARTICLE_LIGHT.get(bx, by, bz);
            if (cached != SpatialLightCache.MISS) {
                return cached;
            }
            int light = original.call(getter, pos);
            PARTICLE_LIGHT.put(bx, by, bz, light);
            return light;
        }
        return original.call(getter, pos);
    }

    public static int getDirectRenderThread(double x, double y, double z, ClientLevel level) {
        int bx = Mth.floor(x);
        int by = Mth.floor(y);
        int bz = Mth.floor(z);
        if (inFrame && level == activeLevel) {
            if (bx == lastBx && by == lastBy && bz == lastBz) {
                localMruHits++;
                return lastLight;
            }
            int cached = PARTICLE_LIGHT.getNoMruWrite(bx, by, bz);
            if (cached != SpatialLightCache.MISS) {
                lastBx = bx;
                lastBy = by;
                lastBz = bz;
                lastLight = cached;
                return cached;
            }
            return computeAndCacheDirect(bx, by, bz, level);
        }
        return computeUncachedDirect(bx, by, bz, level);
    }

    private static int computeAndCacheDirect(int bx, int by, int bz, ClientLevel level) {
        SCRATCH_POS.set(bx, by, bz);
        if (level.getClass() != ClientLevel.class && !level.hasChunkAt(SCRATCH_POS)) {
            return 15728640;
        }
        int light = LightCoordsUtil.getLightCoords(level, SCRATCH_POS);
        PARTICLE_LIGHT.put(bx, by, bz, light);
        lastBx = bx;
        lastBy = by;
        lastBz = bz;
        lastLight = light;
        return light;
    }

    private static int computeUncachedDirect(int bx, int by, int bz, ClientLevel level) {
        SCRATCH_POS.set(bx, by, bz);
        return (level.getClass() == ClientLevel.class || level.hasChunkAt(SCRATCH_POS))
                ? LightCoordsUtil.getLightCoords(level, SCRATCH_POS)
                : 15728640;
    }

    public static SpatialLightCache activeLightCacheForLevel(ClientLevel level) {
        return (inFrame && level != null && level == activeLevel && IsomorphModules.LIGHT)
                ? PARTICLE_LIGHT
                : null;
    }

    public static void recordBatchStats(long addHits, long addMisses) {
        PARTICLE_LIGHT.recordBatchStats(addHits, addMisses);
    }

    public static long hits() { return PARTICLE_LIGHT.hits() + localMruHits; }
    public static long misses() { return PARTICLE_LIGHT.misses(); }
    public static void resetStats() { PARTICLE_LIGHT.resetStats(); localMruHits = 0; }
}
