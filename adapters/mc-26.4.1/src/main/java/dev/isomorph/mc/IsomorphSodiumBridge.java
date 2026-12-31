package dev.isomorph.mc;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.chunk.LevelChunk;

public final class IsomorphSodiumBridge {
    private static final int MASK_HAS_BLOCK_GEOMETRY = 1;
    private static final int MASK_HAS_BLOCK_ENTITIES = 2;
    private static final int TABLE_SIZE = 4096;
    private static final int TABLE_MASK = TABLE_SIZE - 1;
    private static final int CHUNK_TABLE_SIZE = 1024;
    private static final int CHUNK_TABLE_MASK = CHUNK_TABLE_SIZE - 1;

    private static boolean initialized;
    private static boolean sodiumPresent;
    private static boolean available;

    private static Method getWorldRenderer;
    private static Field renderSectionManagerField;
    private static Field rsmFrameField;
    private static Method getRenderSectionMethod;
    private static Method isBuiltMethod;
    private static Method isDisposedMethod;
    private static Method isInvisibleMethod;
    private static Method getPendingUpdateMethod;
    private static Method getRegionMethod;
    private static Field sectionIndexField;
    private static Field frameOfBuildSubmitField;
    private static Field runningJobsField;
    private static Field pendingBuildOutputField;
    private static Method getSectionFlagsMethod;
    private static Method getCulledBlockEntitiesMethod;
    private static Method getGlobalBlockEntitiesMethod;
    private static Method extendedBeShouldRender;

    private static Object lastRsm;
    private static final long[] DIRTY_KEYS = new long[TABLE_SIZE];
    private static final int[] DIRTY_MIN_FRAME = new int[TABLE_SIZE];
    private static final boolean[] DIRTY_USED = new boolean[TABLE_SIZE];
    private static int dirtyCount;
    private static final long[] DIRTY_CHUNK_KEYS = new long[CHUNK_TABLE_SIZE];
    private static final int[] DIRTY_CHUNK_MIN_FRAME = new int[CHUNK_TABLE_SIZE];
    private static final boolean[] DIRTY_CHUNK_USED = new boolean[CHUNK_TABLE_SIZE];
    private static int dirtyChunkCount;
    private static int globalMinFrame = Integer.MIN_VALUE;

    private IsomorphSodiumBridge() {}

    public static void reset() {
        clearDirty();
        lastRsm = null;
    }

    public static void onBlockChanged(LevelRenderer levelRenderer, int sx, int sy, int sz) {
        if (!IsomorphModules.REPLACED || levelRenderer == null || !ensureInit()) {
            return;
        }
        try {
            Object rsm = getRenderSectionManager(levelRenderer);
            if (rsm == null) {
                return;
            }
            if (rsm != lastRsm) {
                clearDirty();
                lastRsm = rsm;
            }
            int frame = rsmFrameField.getInt(rsm);
            putDirty(SectionPos.asLong(sx, sy, sz), frame);
        } catch (Throwable ignored) {
            available = false;
        }
    }

    public static void onChunkChanged(LevelRenderer levelRenderer, int cx, int cz) {
        if (!IsomorphModules.REPLACED || levelRenderer == null || !ensureInit()) {
            return;
        }
        try {
            Object rsm = getRenderSectionManager(levelRenderer);
            if (rsm == null) {
                return;
            }
            if (rsm != lastRsm) {
                clearDirty();
                lastRsm = rsm;
            }
            int frame = rsmFrameField.getInt(rsm);
            putDirtyChunk((((long) cx) << 32) | (cz & 0xFFFFFFFFL), frame);
        } catch (Throwable ignored) {
            available = false;
        }
    }

    public static boolean isSectionStrictlyReady(
            LevelRenderer levelRenderer, ClientLevel level, LevelChunk chunk, int sx, int sy, int sz) {
        if (!IsomorphModules.REPLACED || levelRenderer == null) {
            return true;
        }
        if (!ensureInit()) {
            return !sodiumPresent;
        }
        try {
            Object rsm = getRenderSectionManager(levelRenderer);
            if (rsm == null) {
                return false;
            }
            if (rsm != lastRsm) {
                clearDirty();
                lastRsm = rsm;
            }
            Object sec = getRenderSectionMethod.invoke(rsm, sx, sy, sz);
            if (sec == null) {
                return false;
            }
            if ((Boolean) isDisposedMethod.invoke(sec)
                    || !(Boolean) isBuiltMethod.invoke(sec)
                    || (Boolean) isInvisibleMethod.invoke(sec)) {
                return false;
            }
            if ((Integer) getPendingUpdateMethod.invoke(sec) != 0) {
                return false;
            }
            if (pendingBuildOutputField.get(sec) != null) {
                return false;
            }
            Object jobs = runningJobsField.get(sec);
            if (jobs instanceof List<?> list && !list.isEmpty()) {
                return false;
            }
            Object region = getRegionMethod.invoke(sec);
            if (region == null) {
                return false;
            }
            int secIdx = sectionIndexField.getInt(sec);
            int flags = (Integer) getSectionFlagsMethod.invoke(region, secIdx);
            if ((flags & MASK_HAS_BLOCK_GEOMETRY) == 0) {
                return false;
            }
            int buildFrame = Integer.MIN_VALUE;
            boolean hasBuildFrame = false;
            if (globalMinFrame != Integer.MIN_VALUE) {
                buildFrame = frameOfBuildSubmitField.getInt(sec);
                hasBuildFrame = true;
                if (buildFrame <= globalMinFrame) {
                    return false;
                }
            }
            if (dirtyChunkCount > 0) {
                long cKey = (((long) sx) << 32) | (sz & 0xFFFFFFFFL);
                int cSlot = findDirtyChunkSlot(cKey);
                if (cSlot >= 0) {
                    if (!hasBuildFrame) {
                        buildFrame = frameOfBuildSubmitField.getInt(sec);
                        hasBuildFrame = true;
                    }
                    if (buildFrame <= DIRTY_CHUNK_MIN_FRAME[cSlot]) {
                        return false;
                    }
                }
            }
            if (dirtyCount > 0) {
                long key = SectionPos.asLong(sx, sy, sz);
                int slot = findDirtySlot(key);
                if (slot >= 0) {
                    if (!hasBuildFrame) {
                        buildFrame = frameOfBuildSubmitField.getInt(sec);
                    }
                    if (buildFrame <= DIRTY_MIN_FRAME[slot]) {
                        return false;
                    }
                    removeDirtySlot(slot);
                }
            }

            if (chunk != null) {
                Map<BlockPos, BlockEntity> bes = chunk.getBlockEntities();
                if (!bes.isEmpty()) {
                    int sodiumBeCount = 0;
                    if ((flags & MASK_HAS_BLOCK_ENTITIES) != 0) {
                        Object[] culled = (Object[]) getCulledBlockEntitiesMethod.invoke(region, secIdx);
                        Object[] global = (Object[]) getGlobalBlockEntitiesMethod.invoke(region, secIdx);
                        sodiumBeCount = (culled != null ? culled.length : 0)
                                + (global != null ? global.length : 0);
                    }
                    BlockEntityRenderDispatcher disp = Minecraft.getInstance().getBlockEntityRenderDispatcher();
                    int levelBeCount = 0;
                    for (Map.Entry<BlockPos, BlockEntity> entry : bes.entrySet()) {
                        BlockPos pos = entry.getKey();
                        if ((pos.getY() >> 4) != sy) {
                            continue;
                        }
                        BlockEntity be = entry.getValue();
                        if (be == null || disp.getRenderer(be) == null) {
                            continue;
                        }
                        if (extendedBeShouldRender != null && level != null
                                && !(Boolean) extendedBeShouldRender.invoke(null, be.getType(), level, pos, be)) {
                            continue;
                        }
                        if (++levelBeCount > sodiumBeCount) {
                            return false;
                        }
                    }
                }
            }
            return true;
        } catch (Throwable t) {
            IsomorphClient.LOGGER.warn("ISOMORPH_SODIUM_BRIDGE runtime error, disabling Hi-Z under Sodium: {}", t.toString());
            available = false;
            return false;
        }
    }

    private static Object getRenderSectionManager(LevelRenderer levelRenderer) throws Throwable {
        Object swr = getWorldRenderer.invoke(levelRenderer);
        return swr != null ? renderSectionManagerField.get(swr) : null;
    }

    private static boolean ensureInit() {
        if (initialized) {
            return available;
        }
        initialized = true;
        sodiumPresent = IsomorphPlatform.isModLoaded("sodium");
        if (!sodiumPresent) {
            available = false;
            return false;
        }
        try {
            ClassLoader cl = LevelRenderer.class.getClassLoader();
            Class<?> extCls = Class.forName(
                    "net.caffeinemc.mods.sodium.client.world.LevelRendererExtension", false, cl);
            Class<?> swrCls = Class.forName(
                    "net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer", false, cl);
            Class<?> rsmCls = Class.forName(
                    "net.caffeinemc.mods.sodium.client.render.chunk.RenderSectionManager", false, cl);
            Class<?> rsCls = Class.forName(
                    "net.caffeinemc.mods.sodium.client.render.chunk.RenderSection", false, cl);
            Class<?> regCls = Class.forName(
                    "net.caffeinemc.mods.sodium.client.render.chunk.region.RenderRegion", false, cl);

            getWorldRenderer = extCls.getMethod("sodium$getWorldRenderer");
            renderSectionManagerField = swrCls.getDeclaredField("renderSectionManager");
            renderSectionManagerField.setAccessible(true);
            rsmFrameField = rsmCls.getDeclaredField("frame");
            rsmFrameField.setAccessible(true);
            getRenderSectionMethod = rsmCls.getDeclaredMethod("getRenderSection", int.class, int.class, int.class);
            getRenderSectionMethod.setAccessible(true);

            isBuiltMethod = rsCls.getMethod("isBuilt");
            isDisposedMethod = rsCls.getMethod("isDisposed");
            isInvisibleMethod = rsCls.getMethod("isInvisible");
            getPendingUpdateMethod = rsCls.getMethod("getPendingUpdate");
            getRegionMethod = rsCls.getMethod("getRegion");
            sectionIndexField = rsCls.getDeclaredField("sectionIndex");
            sectionIndexField.setAccessible(true);
            frameOfBuildSubmitField = rsCls.getDeclaredField("frameOfBuildSubmit");
            frameOfBuildSubmitField.setAccessible(true);
            runningJobsField = rsCls.getDeclaredField("runningJobs");
            runningJobsField.setAccessible(true);
            pendingBuildOutputField = rsCls.getDeclaredField("pendingBuildOutput");
            pendingBuildOutputField.setAccessible(true);
            getSectionFlagsMethod = regCls.getMethod("getSectionFlags", int.class);
            getCulledBlockEntitiesMethod = regCls.getMethod("getCulledBlockEntities", int.class);
            getGlobalBlockEntitiesMethod = regCls.getMethod("getGlobalBlockEntities", int.class);
            try {
                Class<?> ebetCls = Class.forName(
                        "net.caffeinemc.mods.sodium.client.render.chunk.ExtendedBlockEntityType", false, cl);
                extendedBeShouldRender = ebetCls.getMethod(
                        "shouldRender", BlockEntityType.class, BlockGetter.class, BlockPos.class, BlockEntity.class);
            } catch (Throwable ignored) {
                extendedBeShouldRender = null;
            }

            available = true;
        } catch (Throwable t) {
            IsomorphClient.LOGGER.warn("ISOMORPH_SODIUM_BRIDGE init failed, disabling Hi-Z under Sodium: {}", t.toString());
            available = false;
        }
        return available;
    }

    private static void clearDirty() {
        if (dirtyCount > 0) {
            Arrays.fill(DIRTY_USED, false);
            dirtyCount = 0;
        }
        if (dirtyChunkCount > 0) {
            Arrays.fill(DIRTY_CHUNK_USED, false);
            dirtyChunkCount = 0;
        }
        globalMinFrame = Integer.MIN_VALUE;
    }

    private static int hash(long key) {
        long h = key * 0x9E3779B97F4A7C15L;
        return (int) (h ^ (h >>> 32)) & TABLE_MASK;
    }

    private static int hashChunk(long key) {
        long h = key * 0x9E3779B97F4A7C15L;
        return (int) (h ^ (h >>> 32)) & CHUNK_TABLE_MASK;
    }

    private static void putDirty(long key, int frame) {
        int slot = hash(key);
        for (int i = 0; i < TABLE_SIZE; i++) {
            int idx = (slot + i) & TABLE_MASK;
            if (!DIRTY_USED[idx]) {
                if (dirtyCount >= TABLE_SIZE - 64) {
                    if (frame > globalMinFrame) {
                        globalMinFrame = frame;
                    }
                    Arrays.fill(DIRTY_USED, false);
                    dirtyCount = 0;
                    idx = slot;
                }
                DIRTY_USED[idx] = true;
                DIRTY_KEYS[idx] = key;
                DIRTY_MIN_FRAME[idx] = frame;
                dirtyCount++;
                return;
            }
            if (DIRTY_KEYS[idx] == key) {
                if (frame > DIRTY_MIN_FRAME[idx]) {
                    DIRTY_MIN_FRAME[idx] = frame;
                }
                return;
            }
        }
    }

    private static void putDirtyChunk(long key, int frame) {
        int slot = hashChunk(key);
        for (int i = 0; i < CHUNK_TABLE_SIZE; i++) {
            int idx = (slot + i) & CHUNK_TABLE_MASK;
            if (!DIRTY_CHUNK_USED[idx]) {
                if (dirtyChunkCount >= CHUNK_TABLE_SIZE - 32) {
                    if (frame > globalMinFrame) {
                        globalMinFrame = frame;
                    }
                    Arrays.fill(DIRTY_CHUNK_USED, false);
                    dirtyChunkCount = 0;
                    idx = slot;
                }
                DIRTY_CHUNK_USED[idx] = true;
                DIRTY_CHUNK_KEYS[idx] = key;
                DIRTY_CHUNK_MIN_FRAME[idx] = frame;
                dirtyChunkCount++;
                return;
            }
            if (DIRTY_CHUNK_KEYS[idx] == key) {
                if (frame > DIRTY_CHUNK_MIN_FRAME[idx]) {
                    DIRTY_CHUNK_MIN_FRAME[idx] = frame;
                }
                return;
            }
        }
    }

    private static int findDirtyChunkSlot(long key) {
        int slot = hashChunk(key);
        for (int i = 0; i < CHUNK_TABLE_SIZE; i++) {
            int idx = (slot + i) & CHUNK_TABLE_MASK;
            if (!DIRTY_CHUNK_USED[idx]) {
                return -1;
            }
            if (DIRTY_CHUNK_KEYS[idx] == key) {
                return idx;
            }
        }
        return -1;
    }

    private static int findDirtySlot(long key) {
        int slot = hash(key);
        for (int i = 0; i < TABLE_SIZE; i++) {
            int idx = (slot + i) & TABLE_MASK;
            if (!DIRTY_USED[idx]) {
                return -1;
            }
            if (DIRTY_KEYS[idx] == key) {
                return idx;
            }
        }
        return -1;
    }

    private static void removeDirtySlot(int hole) {
        dirtyCount--;
        int cur = hole;
        while (true) {
            int next = (cur + 1) & TABLE_MASK;
            if (!DIRTY_USED[next]) {
                DIRTY_USED[cur] = false;
                return;
            }
            int ideal = hash(DIRTY_KEYS[next]);
            if (((next - ideal) & TABLE_MASK) >= ((next - cur) & TABLE_MASK)) {
                DIRTY_KEYS[cur] = DIRTY_KEYS[next];
                DIRTY_MIN_FRAME[cur] = DIRTY_MIN_FRAME[next];
                cur = next;
            } else {

                int probe = (next + 1) & TABLE_MASK;
                while (DIRTY_USED[probe]) {
                    int pIdeal = hash(DIRTY_KEYS[probe]);
                    if (((probe - pIdeal) & TABLE_MASK) >= ((probe - cur) & TABLE_MASK)) {
                        DIRTY_KEYS[cur] = DIRTY_KEYS[probe];
                        DIRTY_MIN_FRAME[cur] = DIRTY_MIN_FRAME[probe];
                        cur = probe;
                        break;
                    }
                    probe = (probe + 1) & TABLE_MASK;
                }
                if (cur != probe) {
                    DIRTY_USED[cur] = false;
                    return;
                }
            }
        }
    }
}
