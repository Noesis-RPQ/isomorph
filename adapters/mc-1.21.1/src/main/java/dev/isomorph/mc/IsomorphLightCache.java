package dev.isomorph.mc;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.isomorph.core.l1.SpatialLightCache;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;

public final class IsomorphLightCache {

    private static final SpatialLightCache PARTICLE_LIGHT = new SpatialLightCache(8192);
    private static final SpatialLightCache SHADOW_BRIGHTNESS = new SpatialLightCache(4096);

    private static final BlockPos.MutableBlockPos SCRATCH_POS = new BlockPos.MutableBlockPos();
    private static final BlockPos.MutableBlockPos SCRATCH_BELOW = new BlockPos.MutableBlockPos();

    private static ClientLevel activeLevel;
    private static int lastSkyDarken = Integer.MIN_VALUE;
    private static boolean inFrame;
    private static int lastBx = Integer.MIN_VALUE;
    private static int lastBy;
    private static int lastBz;
    private static int lastLight;
    private static boolean probeHit;
    private static int probeVal;

    private IsomorphLightCache() {}

    public static void beginFrame(ClientLevel level) {
        if (IsomorphClient.renderThread == null) {
            IsomorphClient.renderThread = Thread.currentThread();
        }
        if (level != activeLevel) {
            activeLevel = level;
            PARTICLE_LIGHT.invalidate();
            SHADOW_BRIGHTNESS.invalidate();
            lastBx = Integer.MIN_VALUE;
            lastSkyDarken = level != null ? level.getSkyDarken() : Integer.MIN_VALUE;
        } else if (level != null) {
            int sd = level.getSkyDarken();
            if (sd != lastSkyDarken) {
                SHADOW_BRIGHTNESS.invalidate();
                lastSkyDarken = sd;
            }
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
        SHADOW_BRIGHTNESS.nextFrame();
        lastBx = Integer.MIN_VALUE;
        probeHit = false;
    }

    public static void invalidateSection(int sx, int sy, int sz) {
        PARTICLE_LIGHT.invalidateSection(sx, sy, sz);
        SHADOW_BRIGHTNESS.invalidateSection(sx, sy, sz);
        if ((lastBx >> 4) == sx && (lastBy >> 4) == sy && (lastBz >> 4) == sz) {
            lastBx = Integer.MIN_VALUE;
        }
        probeHit = false;
    }

    public static void invalidateChunk(int cx, int cz) {
        int minX = cx << 4;
        int minZ = cz << 4;
        PARTICLE_LIGHT.invalidateRegion(minX, -2048, minZ, minX + 15, 2048, minZ + 15);
        SHADOW_BRIGHTNESS.invalidateRegion(minX, -2048, minZ, minX + 15, 2048, minZ + 15);
        if ((lastBx >> 4) == cx && (lastBz >> 4) == cz) {
            lastBx = Integer.MIN_VALUE;
        }
        probeHit = false;
    }

    public static void invalidateRegion(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        PARTICLE_LIGHT.invalidateRegion(minX, minY, minZ, maxX, maxY, maxZ);
        SHADOW_BRIGHTNESS.invalidateRegion(minX, minY, minZ, maxX, maxY, maxZ);
        lastBx = Integer.MIN_VALUE;
        probeHit = false;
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
                probeHit = true;
                probeVal = lastLight;
                return SCRATCH_POS;
            }
            int cached = PARTICLE_LIGHT.get(bx, by, bz);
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
            net.minecraft.world.level.BlockAndTintGetter getter, BlockPos pos, Operation<Integer> original) {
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

    public static int getParticleLightAt(net.minecraft.world.level.BlockAndTintGetter getter, BlockPos pos,
            Operation<Integer> original) {
        int bx = pos.getX(), by = pos.getY(), bz = pos.getZ();
        if (inFrame && getter == activeLevel && Thread.currentThread() == IsomorphClient.renderThread) {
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

    public static void invalidate() {
        activeLevel = null;
        inFrame = false;
        lastBx = Integer.MIN_VALUE;
        PARTICLE_LIGHT.invalidate();
        SHADOW_BRIGHTNESS.invalidate();
    }

    public static int getParticleLight(ClientLevel level, double x, double y, double z) {
        int bx = Mth.floor(x);
        int by = Mth.floor(y);
        int bz = Mth.floor(z);
        boolean canCache = inFrame && level == activeLevel && Thread.currentThread() == IsomorphClient.renderThread;
        if (canCache) {
            int cached = PARTICLE_LIGHT.get(bx, by, bz);
            if (cached != SpatialLightCache.MISS) {
                return cached;
            }
            SCRATCH_POS.set(bx, by, bz);
            boolean loaded = (level.getChunkSource() instanceof IsomorphChunkMru mru
                    && mru.isomorph$getMru(bx >> 4, bz >> 4) != null)
                    || level.hasChunkAt(SCRATCH_POS);
            int light = loaded ? LevelRenderer.getLightColor(level, SCRATCH_POS) : 0;
            PARTICLE_LIGHT.put(bx, by, bz, light);
            return light;
        }

        if (Thread.currentThread() == IsomorphClient.renderThread) {
            SCRATCH_POS.set(bx, by, bz);
            return level.hasChunkAt(SCRATCH_POS) ? LevelRenderer.getLightColor(level, SCRATCH_POS) : 0;
        }
        BlockPos pos = new BlockPos(bx, by, bz);
        return level.hasChunkAt(pos) ? LevelRenderer.getLightColor(level, pos) : 0;
    }

    public static BlockPos belowOf(BlockPos pos) {
        if (Thread.currentThread() == IsomorphClient.renderThread) {
            return SCRATCH_BELOW.set(pos.getX(), pos.getY() - 1, pos.getZ());
        }
        return pos.below();
    }

    public static int getShadowBrightness(Level level, BlockPos pos) {
        return getShadowBrightness(level, pos, null);
    }

    public static int getShadowBrightness(Level level, BlockPos pos, Operation<Integer> original) {
        if (inFrame && level == activeLevel && Thread.currentThread() == IsomorphClient.renderThread) {
            int x = pos.getX(), y = pos.getY(), z = pos.getZ();
            int cached = SHADOW_BRIGHTNESS.get(x, y, z);
            if (cached != SpatialLightCache.MISS) {
                return cached;
            }
            int v = original == null ? level.getMaxLocalRawBrightness(pos) : original.call(level, pos);
            SHADOW_BRIGHTNESS.put(x, y, z, v);
            return v;
        }
        return original == null ? level.getMaxLocalRawBrightness(pos) : original.call(level, pos);
    }

    public static long hits() {
        return PARTICLE_LIGHT.hits() + SHADOW_BRIGHTNESS.hits();
    }

    public static long misses() {
        return PARTICLE_LIGHT.misses() + SHADOW_BRIGHTNESS.misses();
    }

    public static void resetStats() {
        PARTICLE_LIGHT.resetStats();
        SHADOW_BRIGHTNESS.resetStats();
    }
}
