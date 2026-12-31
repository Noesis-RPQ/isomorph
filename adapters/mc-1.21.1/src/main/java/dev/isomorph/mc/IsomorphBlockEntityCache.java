package dev.isomorph.mc;

import dev.isomorph.core.visibility.StaticBlockEntityCache;
import java.util.Arrays;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.resources.model.Material;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;

public final class IsomorphBlockEntityCache {
    private static final StaticBlockEntityCache CACHE = new StaticBlockEntityCache(2048);
    private static final int[] HANDLE_SCRATCH = new int[1];

    private static int[] cachedLights = new int[1024];
    private static Material[] cachedMaterials = new Material[1024];
    private static int nextHandle;
    private static int frameId;
    private static int lightEpoch = 1;
    private static int minSx = Integer.MAX_VALUE, maxSx = Integer.MIN_VALUE;
    private static int minSy = Integer.MAX_VALUE, maxSy = Integer.MIN_VALUE;
    private static int minSz = Integer.MAX_VALUE, maxSz = Integer.MIN_VALUE;
    private static long hitCount;
    private static long missCount;

    private IsomorphBlockEntityCache() {}

    public static void beginFrame() {
        frameId++;
        CACHE.beginFrame();
    }

    public static void invalidateSection(int sx, int sy, int sz) {
        if (minSx > maxSx) return;
        if (sx >= minSx - 1 && sx <= maxSx + 1
                && sy >= minSy - 1 && sy <= maxSy + 1
                && sz >= minSz - 1 && sz <= maxSz + 1) {
            invalidate();
        }
    }

    public static void invalidateRegion(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        if (minSx > maxSx) return;
        if ((maxX >> 4) >= minSx - 1 && (minX >> 4) <= maxSx + 1
                && (maxY >> 4) >= minSy - 1 && (minY >> 4) <= maxSy + 1
                && (maxZ >> 4) >= minSz - 1 && (minZ >> 4) <= maxSz + 1) {
            invalidate();
        }
    }

    public static void invalidate() {
        CACHE.clear();
        Arrays.fill(cachedMaterials, 0, nextHandle, null);
        nextHandle = 0;
        lightEpoch++;
        minSx = Integer.MAX_VALUE; maxSx = Integer.MIN_VALUE;
        minSy = Integer.MAX_VALUE; maxSy = Integer.MIN_VALUE;
        minSz = Integer.MAX_VALUE; maxSz = Integer.MIN_VALUE;
    }

    public static int resolveSingleChest(
            BlockEntity be, Level level, BlockState state, boolean xmas) {
        BlockPos pos = be.getBlockPos();
        long posKey = pos.asLong();
        long sig = ((long) System.identityHashCode(be) << 32)
                | (System.identityHashCode(state) & 0xFFFFFFFFL);
        int anim = xmas ? 1 : 0;

        int res = CACHE.checkOrUpdate(posKey, sig, lightEpoch, anim, frameId, HANDLE_SCRATCH);
        int handle = HANDLE_SCRATCH[0];
        if (res == StaticBlockEntityCache.RESULT_REUSE && handle >= 0 && handle < nextHandle
                && cachedMaterials[handle] != null) {
            hitCount++;
            return handle;
        }

        missCount++;
        int light = LevelRenderer.getLightColor(level, pos);
        Material mat = Sheets.chooseMaterial(be, ChestType.SINGLE, xmas);
        if (handle < 0 || handle >= nextHandle) {
            handle = allocateHandle();
            CACHE.commitHandle(posKey, handle);
        }
        cachedLights[handle] = light;
        cachedMaterials[handle] = mat;
        int sx = pos.getX() >> 4, sy = pos.getY() >> 4, sz = pos.getZ() >> 4;
        if (sx < minSx) minSx = sx;
        if (sx > maxSx) maxSx = sx;
        if (sy < minSy) minSy = sy;
        if (sy > maxSy) maxSy = sy;
        if (sz < minSz) minSz = sz;
        if (sz > maxSz) maxSz = sz;
        return handle;
    }

    public static int lightOf(int handle) {
        return cachedLights[handle];
    }

    public static Material materialOf(int handle) {
        return cachedMaterials[handle];
    }

    private static int allocateHandle() {
        int h = nextHandle++;
        if (h >= cachedLights.length) {
            if (cachedLights.length >= 16384) {
                invalidate();
                return nextHandle++;
            }
            int nextCap = cachedLights.length << 1;
            cachedLights = Arrays.copyOf(cachedLights, nextCap);
            cachedMaterials = Arrays.copyOf(cachedMaterials, nextCap);
        }
        return h;
    }

    public static long hits() { return hitCount; }
    public static long misses() { return missCount; }

    public static void resetStats() {
        hitCount = 0;
        missCount = 0;
    }
}
