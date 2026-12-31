package dev.isomorph.mc;

import dev.isomorph.core.l1.SpatialShadowCache;
import java.util.Arrays;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.phys.shapes.VoxelShape;

public final class IsomorphShadowCache {
    private static final SpatialShadowCache CACHE = new SpatialShadowCache(4096);
    private static final BlockPos.MutableBlockPos POS = new BlockPos.MutableBlockPos();
    private static final BlockPos.MutableBlockPos BELOW = new BlockPos.MutableBlockPos();

    private static final int ENT_CAP = 256;
    private static final int ENT_MASK = ENT_CAP - 1;
    private static final int MAX_CACHED_PIECES = 16;
    private static final long[] ENT_X = new long[ENT_CAP];
    private static final long[] ENT_Y = new long[ENT_CAP];
    private static final long[] ENT_Z = new long[ENT_CAP];
    private static final int[] ENT_RAD = new int[ENT_CAP];
    private static final int[] ENT_STR = new int[ENT_CAP];
    private static final int[] ENT_EPOCH = new int[ENT_CAP];
    private static final int[] ENT_COUNT = new int[ENT_CAP];
    private static final EntityRenderState.ShadowPiece[][] ENT_PIECES =
            new EntityRenderState.ShadowPiece[ENT_CAP][];

    private static int entEpoch = 1;
    private static int entMinSx = Integer.MAX_VALUE, entMaxSx = Integer.MIN_VALUE;
    private static int entMinSy = Integer.MAX_VALUE, entMaxSy = Integer.MIN_VALUE;
    private static int entMinSz = Integer.MAX_VALUE, entMaxSz = Integer.MIN_VALUE;
    private static long entityCacheHits;

    private static final int PIECE_CAP = 4096;
    private static final int PIECE_MASK = PIECE_CAP - 1;
    private static final int[] P_RX = new int[PIECE_CAP];
    private static final int[] P_RY = new int[PIECE_CAP];
    private static final int[] P_RZ = new int[PIECE_CAP];
    private static final int[] P_ALPHA = new int[PIECE_CAP];
    private static final VoxelShape[] P_SHAPE = new VoxelShape[PIECE_CAP];
    private static final EntityRenderState.ShadowPiece[] P_OBJ = new EntityRenderState.ShadowPiece[PIECE_CAP];

    private static Level activeLevel;

    private IsomorphShadowCache() {}

    public static void beginFrame(ClientLevel level) {
        if (level != activeLevel) {
            activeLevel = level;
            CACHE.invalidate();
            bumpEntityEpoch();
            clearObjectRefs();
        }
    }

    public static void invalidateTick() {
        CACHE.nextEpoch();
        bumpEntityEpoch();
    }

    public static void invalidateSection(int sx, int sy, int sz) {
        CACHE.invalidateSection(sx, sy, sz);
        if (entMinSx <= entMaxSx
                && sx >= entMinSx - 1 && sx <= entMaxSx + 1
                && sy >= entMinSy - 1 && sy <= entMaxSy + 1
                && sz >= entMinSz - 1 && sz <= entMaxSz + 1) {
            bumpEntityEpoch();
        }
    }

    public static void invalidateRegion(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        CACHE.invalidateRegion(minX, minY, minZ, maxX, maxY, maxZ);
        if (entMinSx <= entMaxSx
                && (maxX >> 4) >= entMinSx - 1 && (minX >> 4) <= entMaxSx + 1
                && (maxY >> 4) >= entMinSy - 1 && (minY >> 4) <= entMaxSy + 1
                && (maxZ >> 4) >= entMinSz - 1 && (minZ >> 4) <= entMaxSz + 1) {
            bumpEntityEpoch();
        }
    }

    public static void invalidate() {
        activeLevel = null;
        CACHE.invalidate();
        bumpEntityEpoch();
        clearObjectRefs();
    }

    public static void extractShadowFast(
            EntityRenderState state, Minecraft mc, Level level,
            float rawRadius, float rawStrength) {
        List<EntityRenderState.ShadowPiece> dstPieces = state.shadowPieces;
        dstPieces.clear();
        if (!mc.options.entityShadows().get() || state.isInvisible) {
            state.shadowRadius = 0.0f;
            return;
        }
        float radius = Math.min(rawRadius, 32.0f);
        state.shadowRadius = radius;
        if (radius <= 0.0f) {
            return;
        }
        double distSq = state.distanceToCameraSq;
        float strength = (float) ((1.0 - distSq / 256.0) * rawStrength);
        if (strength <= 0.0f) {
            return;
        }

        boolean canCache = (level == activeLevel && Thread.currentThread() == IsomorphClient.renderThread);
        long bx = 0L, by = 0L, bz = 0L;
        int br = 0, bs = 0, entS0 = 0;

        if (canCache) {
            bx = Double.doubleToRawLongBits(state.x);
            by = Double.doubleToRawLongBits(state.y);
            bz = Double.doubleToRawLongBits(state.z);
            br = Float.floatToRawIntBits(radius);
            bs = Float.floatToRawIntBits(strength);
            entS0 = entitySlot(bx, by, bz, br, bs);
            int curEpoch = entEpoch;
            int hit = -1;
            if (ENT_EPOCH[entS0] == curEpoch && ENT_X[entS0] == bx && ENT_Y[entS0] == by
                    && ENT_Z[entS0] == bz && ENT_RAD[entS0] == br && ENT_STR[entS0] == bs) {
                hit = entS0;
            } else {
                int entS1 = entS0 ^ 1;
                if (ENT_EPOCH[entS1] == curEpoch && ENT_X[entS1] == bx && ENT_Y[entS1] == by
                        && ENT_Z[entS1] == bz && ENT_RAD[entS1] == br && ENT_STR[entS1] == bs) {
                    hit = entS1;
                }
            }
            if (hit >= 0) {
                EntityRenderState.ShadowPiece[] cached = ENT_PIECES[hit];
                int n = ENT_COUNT[hit];
                for (int i = 0; i < n; i++) {
                    dstPieces.add(cached[i]);
                }
                entityCacheHits++;
                return;
            }
        }

        int minX = Mth.floor(state.x - radius);
        int maxX = Mth.floor(state.x + radius);
        int minZ = Mth.floor(state.z - radius);
        int maxZ = Mth.floor(state.z + radius);
        float maxDepth = Math.min(strength / 0.5f - 1.0f, radius);
        int minY = Mth.floor(state.y - maxDepth);
        int maxY = Mth.floor(state.y);

        ChunkAccess cachedChunk = null;
        int cachedCx = Integer.MIN_VALUE;
        int cachedCz = Integer.MIN_VALUE;

        BlockPos.MutableBlockPos pos = canCache ? POS : new BlockPos.MutableBlockPos();
        BlockPos.MutableBlockPos below = canCache ? BELOW : new BlockPos.MutableBlockPos();

        for (int z = minZ; z <= maxZ; z++) {
            int cz = z >> 4;
            for (int x = minX; x <= maxX; x++) {
                int cx = x >> 4;
                for (int y = minY; y <= maxY; y++) {
                    VoxelShape shape;
                    float halfBr;

                    if (canCache) {
                        int slot = CACHE.lookupSlot(x, y, z);
                        if (slot >= 0) {
                            halfBr = CACHE.halfBrightnessAt(slot);
                            if (halfBr < 0.0f) {
                                continue;
                            }
                            shape = (VoxelShape) CACHE.shapeAt(slot);
                            emitPiece(dstPieces, state.x, state.y, state.z, strength, x, y, z, shape, halfBr, true);
                            continue;
                        }
                    }

                    if (cachedChunk == null || cx != cachedCx || cz != cachedCz) {
                        pos.set(x, 0, z);
                        cachedChunk = level.getChunk(pos);
                        cachedCx = cx;
                        cachedCz = cz;
                    }
                    below.set(x, y - 1, z);
                    BlockState belowState = cachedChunk.getBlockState(below);
                    if (belowState.getRenderShape() == RenderShape.INVISIBLE) {
                        if (canCache) CACHE.put(x, y, z, null, SpatialShadowCache.SKIP);
                        continue;
                    }
                    pos.set(x, y, z);
                    int rawBright = canCache
                            ? IsomorphLightCache.getShadowBrightness(level, pos)
                            : level.getMaxLocalRawBrightness(pos);
                    if (rawBright <= 3) {
                        if (canCache) CACHE.put(x, y, z, null, SpatialShadowCache.SKIP);
                        continue;
                    }
                    if (!belowState.isCollisionShapeFullBlock(cachedChunk, below)) {
                        if (canCache) CACHE.put(x, y, z, null, SpatialShadowCache.SKIP);
                        continue;
                    }
                    shape = belowState.getShape(cachedChunk, below);
                    if (shape.isEmpty()) {
                        if (canCache) CACHE.put(x, y, z, null, SpatialShadowCache.SKIP);
                        continue;
                    }
                    halfBr = 0.5f * LightTexture.getBrightness(level.dimensionType(), rawBright);
                    if (canCache) {
                        CACHE.put(x, y, z, shape, halfBr);
                    }
                    emitPiece(dstPieces, state.x, state.y, state.z, strength, x, y, z, shape, halfBr, canCache);
                }
            }
        }

        if (canCache) {
            int pieceCount = dstPieces.size();
            if (pieceCount <= MAX_CACHED_PIECES) {
                storeEntityEntry(entS0, bx, by, bz, br, bs, dstPieces, pieceCount,
                        minX >> 4, (minY - 1) >> 4, minZ >> 4,
                        maxX >> 4, maxY >> 4, maxZ >> 4);
            }
        }
    }

    private static void emitPiece(
            List<EntityRenderState.ShadowPiece> dstPieces,
            double sx, double sy, double sz,
            float strength, int x, int y, int z,
            VoxelShape shape, float halfBr, boolean canIntern) {
        float alpha = strength - (float) (sy - y) * 0.5f;
        float finalAlpha = Mth.clamp(alpha * halfBr, 0.0f, 1.0f);
        float relX = (float) (x - sx);
        float relY = (float) (y - sy);
        float relZ = (float) (z - sz);
        EntityRenderState.ShadowPiece piece = canIntern
                ? internPiece(relX, relY, relZ, shape, finalAlpha)
                : new EntityRenderState.ShadowPiece(relX, relY, relZ, shape, finalAlpha);
        dstPieces.add(piece);
    }

    private static EntityRenderState.ShadowPiece internPiece(
            float relX, float relY, float relZ, VoxelShape shape, float finalAlpha) {
        int rx = Float.floatToRawIntBits(relX);
        int ry = Float.floatToRawIntBits(relY);
        int rz = Float.floatToRawIntBits(relZ);
        int al = Float.floatToRawIntBits(finalAlpha);
        int h = (rx * 0x9E3779B9) ^ (ry * 0x85EBCA6B) ^ (rz * 0xC2B2AE35)
                ^ (al * 0x27D4EB2D) ^ System.identityHashCode(shape);
        int s0 = (h ^ (h >>> 16)) & PIECE_MASK;

        EntityRenderState.ShadowPiece p0 = P_OBJ[s0];
        if (p0 != null && P_RX[s0] == rx && P_RY[s0] == ry && P_RZ[s0] == rz
                && P_ALPHA[s0] == al && P_SHAPE[s0] == shape) {
            return p0;
        }
        int s1 = s0 ^ 1;
        EntityRenderState.ShadowPiece p1 = P_OBJ[s1];
        if (p1 != null && P_RX[s1] == rx && P_RY[s1] == ry && P_RZ[s1] == rz
                && P_ALPHA[s1] == al && P_SHAPE[s1] == shape) {
            return p1;
        }

        EntityRenderState.ShadowPiece fresh =
                new EntityRenderState.ShadowPiece(relX, relY, relZ, shape, finalAlpha);
        if (p0 != null) {
            P_RX[s1] = P_RX[s0]; P_RY[s1] = P_RY[s0]; P_RZ[s1] = P_RZ[s0];
            P_ALPHA[s1] = P_ALPHA[s0]; P_SHAPE[s1] = P_SHAPE[s0]; P_OBJ[s1] = p0;
        }
        P_RX[s0] = rx; P_RY[s0] = ry; P_RZ[s0] = rz;
        P_ALPHA[s0] = al; P_SHAPE[s0] = shape; P_OBJ[s0] = fresh;
        return fresh;
    }

    private static void storeEntityEntry(
            int s0, long bx, long by, long bz, int br, int bs,
            List<EntityRenderState.ShadowPiece> pieces, int count,
            int minSx, int minSy, int minSz, int maxSx, int maxSy, int maxSz) {
        int curEpoch = entEpoch;
        int s1 = s0 ^ 1;
        int dst;
        int prev;
        if (ENT_EPOCH[s0] != curEpoch || (ENT_X[s0] == bx && ENT_Y[s0] == by
                && ENT_Z[s0] == bz && ENT_RAD[s0] == br && ENT_STR[s0] == bs)) {
            dst = s0;
            prev = ENT_COUNT[s0];
        } else if (ENT_EPOCH[s1] != curEpoch || (ENT_X[s1] == bx && ENT_Y[s1] == by
                && ENT_Z[s1] == bz && ENT_RAD[s1] == br && ENT_STR[s1] == bs)) {
            dst = s1;
            prev = ENT_COUNT[s1];
        } else {
            prev = ENT_COUNT[s1];
            ENT_X[s1] = ENT_X[s0]; ENT_Y[s1] = ENT_Y[s0]; ENT_Z[s1] = ENT_Z[s0];
            ENT_RAD[s1] = ENT_RAD[s0]; ENT_STR[s1] = ENT_STR[s0];
            ENT_EPOCH[s1] = ENT_EPOCH[s0]; ENT_COUNT[s1] = ENT_COUNT[s0];
            EntityRenderState.ShadowPiece[] recycled = ENT_PIECES[s1];
            ENT_PIECES[s1] = ENT_PIECES[s0];
            ENT_PIECES[s0] = recycled;
            dst = s0;
        }

        EntityRenderState.ShadowPiece[] arr = ENT_PIECES[dst];
        if (arr == null) {
            arr = new EntityRenderState.ShadowPiece[MAX_CACHED_PIECES];
            ENT_PIECES[dst] = arr;
            prev = 0;
        }
        for (int i = 0; i < count; i++) {
            arr[i] = pieces.get(i);
        }
        if (prev > count) {
            Arrays.fill(arr, count, prev, null);
        }
        ENT_X[dst] = bx; ENT_Y[dst] = by; ENT_Z[dst] = bz;
        ENT_RAD[dst] = br; ENT_STR[dst] = bs;
        ENT_COUNT[dst] = count;
        ENT_EPOCH[dst] = curEpoch;

        if (minSx < entMinSx) entMinSx = minSx;
        if (maxSx > entMaxSx) entMaxSx = maxSx;
        if (minSy < entMinSy) entMinSy = minSy;
        if (maxSy > entMaxSy) entMaxSy = maxSy;
        if (minSz < entMinSz) entMinSz = minSz;
        if (maxSz > entMaxSz) entMaxSz = maxSz;
    }

    private static int entitySlot(long bx, long by, long bz, int br, int bs) {
        long h = (bx * 0x9E3779B97F4A7C15L) ^ (by * 0xBF58476D1CE4E5B9L) ^ (bz * 0x94D049BB133111EBL);
        int mix = (int) (h ^ (h >>> 32)) ^ (br * 0x85EBCA6B) ^ (bs * 0xC2B2AE35);
        return (mix ^ (mix >>> 16)) & ENT_MASK;
    }

    private static void bumpEntityEpoch() {
        int next = entEpoch + 1;
        if (next == 0) {
            Arrays.fill(ENT_EPOCH, 0);
            next = 1;
        }
        entEpoch = next;
        entMinSx = Integer.MAX_VALUE; entMaxSx = Integer.MIN_VALUE;
        entMinSy = Integer.MAX_VALUE; entMaxSy = Integer.MIN_VALUE;
        entMinSz = Integer.MAX_VALUE; entMaxSz = Integer.MIN_VALUE;
    }

    private static void clearObjectRefs() {
        for (int i = 0; i < ENT_CAP; i++) {
            if (ENT_PIECES[i] != null) {
                Arrays.fill(ENT_PIECES[i], null);
            }
            ENT_COUNT[i] = 0;
        }
        Arrays.fill(P_SHAPE, null);
        Arrays.fill(P_OBJ, null);
    }

    public static long hits() { return CACHE.hits() + entityCacheHits; }
    public static long misses() { return CACHE.misses(); }

    public static void resetStats() {
        CACHE.resetStats();
        entityCacheHits = 0;
    }
}
