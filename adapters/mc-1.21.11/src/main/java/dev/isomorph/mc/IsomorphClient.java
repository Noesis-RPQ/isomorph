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
    public static long voronoiHits;
    public static long voronoiMisses;
    public static long guiTileRejects;
    public static long hizTemporalHits;
    public static long chunkMruHits;
    public static volatile int fontReloadEpoch = 1;
    public static boolean camPosMoved;
    public static long culledEntities;
    public static long culledBlockEntities;
    public static long culledParticles;

    public static void init() {
        if ("fabric".equals(IsomorphPlatform.loaderName())) {
            renderThread = Thread.currentThread();
            dev.isomorph.core.l0.PooledIterators.bindRenderThread(renderThread);
        }
        LOGGER.info("ISOMORPH_MODULES gui={} entities={} particles={} light={} bitstorage={} "
                        + "text={} blaze3d={} micron={} immediatelyfast={} loader={}",
                IsomorphModules.GUI, IsomorphModules.ENTITIES, IsomorphModules.PARTICLES,
                IsomorphModules.LIGHT, IsomorphModules.BITSTORAGE, IsomorphModules.TEXT, IsomorphModules.BLAZE3D,
                IsomorphModules.MICRON, IsomorphModules.IMMEDIATE, IsomorphPlatform.loaderName());
        LOGGER.info("Isomorph initialized (enabled={}, sodium={}, simd={}x{}b, vectorApi={})",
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
        voronoiHits = 0;
        voronoiMisses = 0;
        guiTileRejects = 0;
        hizTemporalHits = 0;
        chunkMruHits = 0;
        culledEntities = 0;
        culledBlockEntities = 0;
        culledParticles = 0;
        IsomorphLightCache.resetStats();
        IsomorphBlockEntityCache.resetStats();
        IsomorphShadowCache.resetStats();
        IsomorphModelCache.resetStats();
        IsomorphLocalModelCache.resetStats();
        IsomorphGuiTextCache.resetStats();
        IsomorphGlyphVertexCache.resetStats();
    }

    public static String statsSummary() {
        return String.format(
                "particles=%d cubes=%d guiQuads=%d glyphQuads=%d guiHit=%d/%d guiTileRej=%d textHit=%d/%d glyphSlab=%d/%d fontAscii=%d/%d voronoi=%d/%d lightHit=%d/%d beHit=%d/%d modelHit=%d/%d(skip=%d) locModel=%d/%d shadowHit=%d/%d hizHit=%d chunkMru=%d culled(E=%d BE=%d P=%d) bitGets=%d bitUnpacks=%d",
                fastParticles, fastCubes, fastGuiQuads, fastGlyphQuads,
                guiCacheHits, guiCacheHits + guiCacheMisses, guiTileRejects,
                IsomorphGuiTextCache.hits(), IsomorphGuiTextCache.hits() + IsomorphGuiTextCache.misses(),
                IsomorphGlyphVertexCache.hits(), IsomorphGlyphVertexCache.hits() + IsomorphGlyphVertexCache.misses(),
                fontAsciiHits, fontAsciiHits + fontAsciiMisses,
                voronoiHits, voronoiHits + voronoiMisses,
                IsomorphLightCache.hits(), IsomorphLightCache.hits() + IsomorphLightCache.misses(),
                IsomorphBlockEntityCache.hits(), IsomorphBlockEntityCache.hits() + IsomorphBlockEntityCache.misses(),
                IsomorphModelCache.hits(), IsomorphModelCache.hits() + IsomorphModelCache.misses(),
                IsomorphModelCache.poseSkipHits(),
                IsomorphLocalModelCache.hits(), IsomorphLocalModelCache.hits() + IsomorphLocalModelCache.misses(),
                IsomorphShadowCache.hits(), IsomorphShadowCache.hits() + IsomorphShadowCache.misses(),
                hizTemporalHits, chunkMruHits,
                culledEntities, culledBlockEntities, culledParticles,
                fastBitGets, fastBitUnpacks);
    }
}
