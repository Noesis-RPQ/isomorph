package dev.isomorph.mc;

import dev.isomorph.core.l0.SimdCaps;
import dev.isomorph.core.l2.DirectVertexWriter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class IsomorphClient {
    public static final Logger LOGGER = LoggerFactory.getLogger("Isomorph");
    public static final boolean HAS_SODIUM = IsomorphPlatform.isModLoaded("sodium");

    public static volatile boolean enabled =
            Boolean.parseBoolean(System.getProperty("isomorph.enabled", "true"));
    public static final boolean STATS =
            Boolean.parseBoolean(System.getProperty("isomorph.stats", "false"));

    public static volatile Thread renderThread;
    public static final DirectVertexWriter GUI_WRITER = new DirectVertexWriter();

    public static long fastParticles;
    public static long fastCubes;
    public static long fastGuiQuads;
    public static long fastGlyphQuads;
    public static long fastBitGets;
    public static long fastBitUnpacks;
    public static long guiCacheHits;
    public static long guiCacheMisses;
    public static long fontAsciiHits;
    public static long fontAsciiMisses;
    public static long lightmapSkips;
    public static long lightmapRenders;
    public static long voronoiHits;
    public static long voronoiMisses;
    public static long guiTileRejects;
    public static long hizTemporalHits;
    public static long chunkMruHits;
    public static volatile int fontReloadEpoch = 1;
    public static volatile int resourceReloadEpoch = 1;
    public static boolean camPosMoved;

    public static void init() {
        if ("fabric".equals(IsomorphPlatform.loaderName())) {
            renderThread = Thread.currentThread();
            dev.isomorph.core.l0.PooledIterators.bindRenderThread(renderThread);
        }
        LOGGER.info("ISOMORPH_MODULES gui={} entities={} particles={} light={} bitstorage={} "
                        + "text={} micron={} immediatelyfast={} loader={}",
                IsomorphModules.GUI, IsomorphModules.ENTITIES,
                IsomorphModules.PARTICLES, IsomorphModules.LIGHT, IsomorphModules.BITSTORAGE,
                IsomorphModules.TEXT, IsomorphModules.MICRON, IsomorphModules.IMMEDIATE,
                IsomorphPlatform.loaderName());
        LOGGER.info("Isomorph 26.4.1 initialized (enabled={}, sodium={}, simd={}x{}b, vectorApi={})",
                enabled, HAS_SODIUM, SimdCaps.FLOAT_LANES, SimdCaps.VECTOR_BITS, SimdCaps.HAS_VECTOR_API);
    }

    public static void resetStats() {
        fastParticles = 0;
        fastCubes = 0;
        fastGuiQuads = 0;
        fastGlyphQuads = 0;
        fastBitGets = 0;
        fastBitUnpacks = 0;
        guiCacheHits = 0;
        guiCacheMisses = 0;
        fontAsciiHits = 0;
        fontAsciiMisses = 0;
        lightmapSkips = 0;
        lightmapRenders = 0;
        voronoiHits = 0;
        voronoiMisses = 0;
        guiTileRejects = 0;
        hizTemporalHits = 0;
        chunkMruHits = 0;
        IsomorphLightCache.resetStats();
        IsomorphBidiCache.resetStats();
        IsomorphEntityPool.resetStats();
        IsomorphVisibility.resetStats();
        IsomorphBlockEntityCache.resetStats();
        IsomorphGuiTextCache.resetStats();
        IsomorphGuiTextBatch.resetStats();
        IsomorphGlyphVertexCache.resetStats();
        IsomorphLocalTextCache.resetStats();
        IsomorphTextArenaCache.resetStats();
        IsomorphModelCache.resetStats();
        IsomorphLocalModelCache.resetStats();
        IsomorphModelBucketCache.resetStats();
        IsomorphSubmitArena.resetStats();
    }

    public static String statsSummary() {
        return String.format(java.util.Locale.ROOT,
                "particles=%d cubes=%d guiQuads=%d glyphQ=%d guiCache=%d/%d guiTileRej=%d textHit=%d/%d textRun=%d/%d glyphSlab=%d/%d locText=%d/%d tArena=%d/%d(%d) fontAscii=%d/%d modelHit=%d/%d(skip=%d) locModel=%d/%d mBucket=%d/%d(%d) arena(m=%d t=%d) lightHit=%d/%d lmSkip=%d/%d voronoi=%d/%d bidiHit=%d/%d(ltr=%d) bitGets=%d bitUnpacks=%d entPool=%d"
                        + " walls=%d hizHit=%d chunkMru=%d cull(ent=%d be=%d p=%d) beCache=%d/%d",
                fastParticles, fastCubes, fastGuiQuads, fastGlyphQuads, guiCacheHits, guiCacheHits + guiCacheMisses, guiTileRejects,
                IsomorphGuiTextCache.hits(), IsomorphGuiTextCache.hits() + IsomorphGuiTextCache.misses(),
                IsomorphGuiTextBatch.hits(), IsomorphGuiTextBatch.hits() + IsomorphGuiTextBatch.misses(),
                IsomorphGlyphVertexCache.hits(), IsomorphGlyphVertexCache.hits() + IsomorphGlyphVertexCache.misses(),
                IsomorphLocalTextCache.hits(), IsomorphLocalTextCache.hits() + IsomorphLocalTextCache.misses(),
                IsomorphTextArenaCache.hits(), IsomorphTextArenaCache.hits() + IsomorphTextArenaCache.misses(),
                IsomorphTextArenaCache.replayedTexts(),
                fontAsciiHits, fontAsciiHits + fontAsciiMisses,
                IsomorphModelCache.hits(), IsomorphModelCache.hits() + IsomorphModelCache.misses(),
                IsomorphModelCache.poseSkipHits(),
                IsomorphLocalModelCache.hits(), IsomorphLocalModelCache.hits() + IsomorphLocalModelCache.misses(),
                IsomorphModelBucketCache.hits(), IsomorphModelBucketCache.hits() + IsomorphModelBucketCache.misses(),
                IsomorphModelBucketCache.replayedModels(),
                IsomorphSubmitArena.arenaModels, IsomorphSubmitArena.arenaTexts,
                IsomorphLightCache.hits(), IsomorphLightCache.hits() + IsomorphLightCache.misses(),
                lightmapSkips, lightmapSkips + lightmapRenders,
                voronoiHits, voronoiHits + voronoiMisses,
                IsomorphBidiCache.hits() + IsomorphBidiCache.asciiFastHits(),
                IsomorphBidiCache.hits() + IsomorphBidiCache.asciiFastHits() + IsomorphBidiCache.misses(),
                IsomorphBidiCache.ltrFastHits(),
                fastBitGets, fastBitUnpacks, IsomorphEntityPool.hits(),
                IsomorphVisibility.wallCount(), hizTemporalHits, chunkMruHits,
                IsomorphVisibility.culledEntities(), IsomorphVisibility.culledBlockEntities(), IsomorphVisibility.culledParticles(),
                IsomorphBlockEntityCache.hits(), IsomorphBlockEntityCache.hits() + IsomorphBlockEntityCache.misses());
    }
}
