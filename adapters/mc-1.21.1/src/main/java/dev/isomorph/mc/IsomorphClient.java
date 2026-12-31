package dev.isomorph.mc;

import dev.isomorph.core.l0.SimdCaps;
import dev.isomorph.core.l2.DirectVertexWriter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class IsomorphClient {
    public static final Logger LOGGER = LoggerFactory.getLogger("Isomorph");
    public static final boolean HAS_SODIUM = IsomorphPlatform.isModLoaded("sodium");
    public static final boolean LITTLE_ENDIAN = java.nio.ByteOrder.nativeOrder() == java.nio.ByteOrder.LITTLE_ENDIAN;

    public static volatile boolean enabled =
            Boolean.parseBoolean(System.getProperty("isomorph.enabled", "true"));
    public static final boolean STATS =
            Boolean.parseBoolean(System.getProperty("isomorph.stats", "false"));

    public static volatile Thread renderThread;
    public static int fontReloadEpoch;
    public static final DirectVertexWriter GUI_WRITER = new DirectVertexWriter();

    public static long fastParticles;
    public static long fastCubes;
    public static long fastGuiQuads;
    public static long fastBitGets;
    public static long fastBitUnpacks;
    public static long fontAsciiHits;
    public static long fontAsciiMisses;
    public static long voronoiHits;
    public static long voronoiMisses;
    public static long hizTemporalHits;
    public static long chunkMruHits;
    public static long culledEntities;
    public static long culledBlockEntities;
    public static long culledParticles;

    public static void init() {
        if ("fabric".equals(IsomorphPlatform.loaderName())) {
            renderThread = Thread.currentThread();
            dev.isomorph.core.l0.PooledIterators.bindRenderThread(renderThread);
        }
        LOGGER.info("ISOMORPH_MODULES gui={} entities={} particles={} light={} bitstorage={} "
                        + "micron={} immediatelyfast={} loader={}",
                IsomorphModules.GUI, IsomorphModules.ENTITIES,
                IsomorphModules.PARTICLES, IsomorphModules.LIGHT, IsomorphModules.BITSTORAGE,
                IsomorphModules.MICRON, IsomorphModules.IMMEDIATE, IsomorphPlatform.loaderName());
        LOGGER.info("Isomorph 1.21.1 LTS initialized (enabled={}, sodium={}, simd={}x{}b, vectorApi={})",
                enabled, HAS_SODIUM, SimdCaps.FLOAT_LANES, SimdCaps.VECTOR_BITS, SimdCaps.HAS_VECTOR_API);
    }

    public static void resetStats() {
        fastParticles = 0;
        fastCubes = 0;
        fastGuiQuads = 0;
        fastBitGets = 0;
        fastBitUnpacks = 0;
        fontAsciiHits = 0;
        fontAsciiMisses = 0;
        voronoiHits = 0;
        voronoiMisses = 0;
        hizTemporalHits = 0;
        chunkMruHits = 0;
        culledEntities = 0;
        culledBlockEntities = 0;
        culledParticles = 0;
        IsomorphLightCache.resetStats();
        IsomorphBidiCache.resetStats();
        IsomorphBlockEntityCache.resetStats();
        IsomorphModelCache.resetStats();
        IsomorphTextFastPath.resetStats();
    }

    public static String statsSummary() {
        return String.format(java.util.Locale.ROOT,
                "particles=%d cubes=%d guiQuads=%d modelHit=%d/%d asciiText=%d seqText=%d/%d fontAscii=%d/%d voronoi=%d/%d lightHit=%d/%d beHit=%d/%d bidiHit=%d/%d(ltr=%d) hizHit=%d chunkMru=%d culled(E=%d BE=%d P=%d) bitGets=%d bitUnpacks=%d",
                fastParticles, fastCubes, fastGuiQuads,
                IsomorphModelCache.hits(), IsomorphModelCache.hits() + IsomorphModelCache.misses(),
                IsomorphTextFastPath.asciiHits(),
                IsomorphTextFastPath.seqHits(), IsomorphTextFastPath.seqHits() + IsomorphTextFastPath.seqMisses(),
                fontAsciiHits, fontAsciiHits + fontAsciiMisses,
                voronoiHits, voronoiHits + voronoiMisses,
                IsomorphLightCache.hits(), IsomorphLightCache.hits() + IsomorphLightCache.misses(),
                IsomorphBlockEntityCache.hits(), IsomorphBlockEntityCache.hits() + IsomorphBlockEntityCache.misses(),
                IsomorphBidiCache.hits() + IsomorphBidiCache.asciiFastHits(),
                IsomorphBidiCache.hits() + IsomorphBidiCache.asciiFastHits() + IsomorphBidiCache.misses(),
                IsomorphBidiCache.ltrFastHits(),
                hizTemporalHits, chunkMruHits,
                culledEntities, culledBlockEntities, culledParticles,
                fastBitGets, fastBitUnpacks);
    }
}
