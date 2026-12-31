package dev.isomorph.mc;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.function.Consumer;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.font.TextRenderable;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import net.minecraft.client.renderer.state.gui.GuiTextRenderState;
import org.joml.Matrix3x2f;
import org.joml.Matrix3x2fc;
import org.joml.Matrix4f;
import org.lwjgl.system.MemoryUtil;

public final class IsomorphGuiTextBatch {
    private static final int TABLE_SIZE = 1024;
    private static final int TABLE_MASK = TABLE_SIZE - 1;
    private static final int SLAB_CAPACITY = 2 * 1024 * 1024;
    private static final int MAX_CACHED_RUNS_PER_LINE = 6;
    private static final int MAX_CACHED_RUN_BYTES = 65536;
    private static final int FULL_BRIGHT = 0xF000F0;

    private static volatile int globalEpoch = 1;
    private static long hitCount;
    private static long missCount;

    private final ByteBuffer slab = ByteBuffer.allocateDirect(SLAB_CAPACITY).order(ByteOrder.nativeOrder());
    private final long slabBase = MemoryUtil.memAddress(slab);
    private int slabCursor;
    private int slabEpoch = 1;
    private int localEpoch = globalEpoch;

    private final LineEntry[] table = new LineEntry[TABLE_SIZE];
    private final Matrix3x2f scratch2d = new Matrix3x2f();
    private final Matrix4f scratchMat = new Matrix4f();

    private TextRunElement[] elemPool = new TextRunElement[256];
    private int elemCursor;
    private TextRenderable[] dynBuf = new TextRenderable[2048];
    private int dynCursor;

    private final GpuTextureView[] texCacheViews = new GpuTextureView[8];
    private final TextureSetup[] texCacheSetups = new TextureSetup[8];
    private GpuSampler cachedNearestSampler;
    private int texCacheNext;

    private final RenderPipeline[] tmpPipes = new RenderPipeline[64];
    private final GpuTextureView[] tmpViews = new GpuTextureView[64];
    private final TextureSetup[] tmpSetups = new TextureSetup[64];
    private final int[] tmpStart = new int[64];
    private final int[] tmpCount = new int[64];
    private int tmpRunCount;

    private GuiRenderState activeRenderState;

    private final Font.GlyphVisitor runCollector = new Font.GlyphVisitor() {
        @Override
        public void acceptRenderable(TextRenderable renderable) {
            if (renderable == null) {
                return;
            }
            int idx = IsomorphGuiTextBatch.this.dynCursor;
            if (idx == IsomorphGuiTextBatch.this.dynBuf.length) {
                IsomorphGuiTextBatch.this.dynBuf = Arrays.copyOf(IsomorphGuiTextBatch.this.dynBuf, idx << 1);
            }
            IsomorphGuiTextBatch.this.dynBuf[idx] = renderable;
            IsomorphGuiTextBatch.this.dynCursor = idx + 1;

            RenderPipeline pipe = renderable.guiPipeline();
            GpuTextureView view = renderable.textureView();
            int rc = IsomorphGuiTextBatch.this.tmpRunCount;
            if (rc > 0 && IsomorphGuiTextBatch.this.tmpPipes[rc - 1] == pipe
                    && IsomorphGuiTextBatch.this.tmpViews[rc - 1] == view) {
                IsomorphGuiTextBatch.this.tmpCount[rc - 1]++;
                return;
            }
            if (rc >= 0 && rc < IsomorphGuiTextBatch.this.tmpPipes.length) {
                IsomorphGuiTextBatch.this.tmpPipes[rc] = pipe;
                IsomorphGuiTextBatch.this.tmpViews[rc] = view;
                IsomorphGuiTextBatch.this.tmpSetups[rc] = resolveTextureSetup(view);
                IsomorphGuiTextBatch.this.tmpStart[rc] = idx;
                IsomorphGuiTextBatch.this.tmpCount[rc] = 1;
                IsomorphGuiTextBatch.this.tmpRunCount = rc + 1;
            } else {
                IsomorphGuiTextBatch.this.tmpRunCount = -1;
            }
        }
    };

    private final Consumer<GuiTextRenderState> textPreparer = this::prepareOneText;

    public static void invalidate() {
        globalEpoch++;
    }

    public static long hits() { return hitCount; }
    public static long misses() { return missCount; }

    public static void resetStats() {
        hitCount = 0L;
        missCount = 0L;
    }

    public void close() {
        clearLocal();
        Arrays.fill(this.elemPool, null);
        Arrays.fill(this.dynBuf, null);
        Arrays.fill(this.texCacheViews, null);
        Arrays.fill(this.texCacheSetups, null);
        this.cachedNearestSampler = null;
    }

    public void prepareText(GuiRenderState renderState) {
        if (this.localEpoch != globalEpoch || this.slabCursor > SLAB_CAPACITY - 256 * 1024) {
            clearLocal();
            this.localEpoch = globalEpoch;
        }

        if (this.dynCursor > 0) {
            Arrays.fill(this.dynBuf, 0, this.dynCursor, null);
            this.dynCursor = 0;
        }
        this.elemCursor = 0;
        this.activeRenderState = renderState;
        try {
            renderState.forEachText(this.textPreparer);
        } finally {
            this.activeRenderState = null;
        }
    }

    private void prepareOneText(GuiTextRenderState state) {
        Font.PreparedText prepared = state.ensurePrepared();
        long token = ((IsomorphGuiTextAccess) (Object) state).isomorph$textToken();
        Matrix3x2fc pose = state.pose;
        ScreenRectangle scissor = state.scissor;
        float m00 = pose.m00(), m01 = pose.m01();
        float m10 = pose.m10(), m11 = pose.m11();
        float m20 = pose.m20(), m21 = pose.m21();

        int slot = -1;
        long keyHash = 0L;
        if (token != 0L) {
            keyHash = mixKey(token, m00, m01, m10, m11, m20, m21);
            slot = (int) keyHash & TABLE_MASK;
            LineEntry e = this.table[slot];
            if (e != null && e.matches(keyHash, token, m00, m01, m10, m11, m20, m21) && e.viewsAlive()) {
                hitCount++;
                int rc = e.runCount;
                for (int r = 0; r < rc; r++) {
                    TextRunElement elem = borrowElement();
                    elem.initCached(
                            e.pipelines[r], e.setups[r], scissor,
                            e.formats[r], e.slabOffsets[r], e.vertexCounts[r], e.byteLengths[r],
                            e.fallbackRenderables[r],
                            m00, m01, m10, m11, m20, m21);
                    this.activeRenderState.addGlyphToCurrentLayer(elem);
                }
                return;
            }
            missCount++;
        }

        int savedDyn = this.dynCursor;
        this.tmpRunCount = 0;
        prepared.visit(this.runCollector);
        int rc = this.tmpRunCount;
        if (rc == 0) {
            if (slot >= 0) {
                this.table[slot] = LineEntry.empty(keyHash, token, m00, m01, m10, m11, m20, m21);
            }
            return;
        }
        if (rc < 0) {

            for (int i = savedDyn; i < this.dynCursor; i++) {
                TextRenderable r = this.dynBuf[i];
                TextRunElement elem = borrowElement();
                elem.initDynamic(
                        r.guiPipeline(), resolveTextureSetup(r.textureView()), scissor,
                        i, 1, null, 0,
                        m00, m01, m10, m11, m20, m21);
                this.activeRenderState.addGlyphToCurrentLayer(elem);
            }
            return;
        }

        LineEntry pending = (slot >= 0 && rc <= MAX_CACHED_RUNS_PER_LINE)
                ? new LineEntry(keyHash, token, m00, m01, m10, m11, m20, m21, rc, slot, this.slabEpoch)
                : null;
        for (int r = 0; r < rc; r++) {
            int start = this.tmpStart[r];
            int count = this.tmpCount[r];
            if (pending != null) {
                pending.pipelines[r] = this.tmpPipes[r];
                pending.views[r] = this.tmpViews[r];
                pending.setups[r] = this.tmpSetups[r];
                pending.fallbackRenderables[r] = Arrays.copyOfRange(this.dynBuf, start, start + count);
            }
            TextRunElement elem = borrowElement();
            elem.initDynamic(
                    this.tmpPipes[r], this.tmpSetups[r], scissor,
                    start, count, pending, r,
                    m00, m01, m10, m11, m20, m21);
            this.activeRenderState.addGlyphToCurrentLayer(elem);
        }
    }

    private TextRunElement borrowElement() {
        int idx = this.elemCursor;
        if (idx == this.elemPool.length) {
            this.elemPool = Arrays.copyOf(this.elemPool, idx << 1);
        }
        TextRunElement elem = this.elemPool[idx];
        if (elem == null) {
            elem = new TextRunElement(this);
            this.elemPool[idx] = elem;
        }
        this.elemCursor = idx + 1;
        return elem;
    }

    private TextureSetup resolveTextureSetup(GpuTextureView view) {
        GpuSampler sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
        if (sampler != this.cachedNearestSampler) {
            Arrays.fill(this.texCacheViews, null);
            Arrays.fill(this.texCacheSetups, null);
            this.cachedNearestSampler = sampler;
            this.texCacheNext = 0;
        }
        for (int i = 0; i < this.texCacheViews.length; i++) {
            if (this.texCacheViews[i] == view && this.texCacheSetups[i] != null) {
                return this.texCacheSetups[i];
            }
        }
        TextureSetup setup = TextureSetup.singleTextureWithLightmap(view, sampler);
        int slot = this.texCacheNext & (this.texCacheViews.length - 1);
        this.texCacheNext = slot + 1;
        this.texCacheViews[slot] = view;
        this.texCacheSetups[slot] = setup;
        return setup;
    }

    private void clearLocal() {
        Arrays.fill(this.table, null);
        this.slabCursor = 0;
        this.slabEpoch++;
        Arrays.fill(this.texCacheViews, null);
        Arrays.fill(this.texCacheSetups, null);
        this.cachedNearestSampler = null;
    }

    private int allocateSlab(int byteLen) {
        if (byteLen <= 0 || byteLen > MAX_CACHED_RUN_BYTES) {
            return -1;
        }
        int aligned = (byteLen + 15) & ~15;
        if (this.slabCursor + aligned > SLAB_CAPACITY) {

            return -1;
        }
        int off = this.slabCursor;
        this.slabCursor = off + aligned;
        return off;
    }

    private void buildMat(float m00, float m01, float m10, float m11, float m20, float m21) {

        this.scratch2d.set(m00, m01, m10, m11, m20, m21);
        this.scratchMat.identity().mul(this.scratch2d);
    }

    private static long mixKey(long token, float m00, float m01, float m10, float m11, float m20, float m21) {
        long h = token ^ 0x9E3779B97F4A7C15L;
        long p0 = ((long) Float.floatToRawIntBits(m00) << 32) | (Float.floatToRawIntBits(m01) & 0xFFFFFFFFL);
        long p1 = ((long) Float.floatToRawIntBits(m10) << 32) | (Float.floatToRawIntBits(m11) & 0xFFFFFFFFL);
        long p2 = ((long) Float.floatToRawIntBits(m20) << 32) | (Float.floatToRawIntBits(m21) & 0xFFFFFFFFL);
        h = (h ^ p0) * 0xBF58476D1CE4E5B9L;
        h = (h ^ p1) * 0x94D049BB133111EBL;
        h = (h ^ p2) * 0xBF58476D1CE4E5B9L;
        return h ^ (h >>> 31);
    }

    private static final class LineEntry {
        final long hash;
        final long token;
        final int m00Bits, m01Bits, m10Bits, m11Bits, m20Bits, m21Bits;
        final int runCount;
        final int tableSlot;
        final int slabEpoch;
        final RenderPipeline[] pipelines;
        final GpuTextureView[] views;
        final TextureSetup[] setups;
        final VertexFormat[] formats;
        final int[] slabOffsets;
        final int[] vertexCounts;
        final int[] byteLengths;
        final TextRenderable[][] fallbackRenderables;
        int bakedRuns;
        boolean poisoned;

        LineEntry(long hash, long token, float m00, float m01, float m10, float m11, float m20, float m21,
                int runCount, int tableSlot, int slabEpoch) {
            this.hash = hash;
            this.token = token;
            this.m00Bits = Float.floatToRawIntBits(m00);
            this.m01Bits = Float.floatToRawIntBits(m01);
            this.m10Bits = Float.floatToRawIntBits(m10);
            this.m11Bits = Float.floatToRawIntBits(m11);
            this.m20Bits = Float.floatToRawIntBits(m20);
            this.m21Bits = Float.floatToRawIntBits(m21);
            this.runCount = runCount;
            this.tableSlot = tableSlot;
            this.slabEpoch = slabEpoch;
            this.pipelines = runCount > 0 ? new RenderPipeline[runCount] : null;
            this.views = runCount > 0 ? new GpuTextureView[runCount] : null;
            this.setups = runCount > 0 ? new TextureSetup[runCount] : null;
            this.formats = runCount > 0 ? new VertexFormat[runCount] : null;
            this.slabOffsets = runCount > 0 ? new int[runCount] : null;
            this.vertexCounts = runCount > 0 ? new int[runCount] : null;
            this.byteLengths = runCount > 0 ? new int[runCount] : null;
            this.fallbackRenderables = runCount > 0 ? new TextRenderable[runCount][] : null;
        }

        static LineEntry empty(long hash, long token, float m00, float m01, float m10, float m11, float m20, float m21) {
            return new LineEntry(hash, token, m00, m01, m10, m11, m20, m21, 0, -1, 0);
        }

        boolean matches(long hash, long token, float m00, float m01, float m10, float m11, float m20, float m21) {
            return this.hash == hash && this.token == token
                    && this.m00Bits == Float.floatToRawIntBits(m00)
                    && this.m01Bits == Float.floatToRawIntBits(m01)
                    && this.m10Bits == Float.floatToRawIntBits(m10)
                    && this.m11Bits == Float.floatToRawIntBits(m11)
                    && this.m20Bits == Float.floatToRawIntBits(m20)
                    && this.m21Bits == Float.floatToRawIntBits(m21);
        }

        boolean viewsAlive() {
            if (this.views == null) {
                return true;
            }
            for (int i = 0; i < this.runCount; i++) {
                GpuTextureView v = this.views[i];
                if (v != null && v.isClosed()) {
                    return false;
                }
            }
            return true;
        }
    }

    private static final class TextRunElement implements GuiElementRenderState {
        private final IsomorphGuiTextBatch owner;
        private RenderPipeline pipeline;
        private TextureSetup textureSetup;
        private ScreenRectangle scissor;
        private float m00, m01, m10, m11, m20, m21;

        private boolean cached;
        private VertexFormat cachedFormat;
        private int cachedSlabOff;
        private int cachedVertCount;
        private int cachedByteLen;
        private TextRenderable[] cachedFallback;

        private int dynStart;
        private int dynCount;
        private LineEntry pendingEntry;
        private int pendingRunIdx;

        TextRunElement(IsomorphGuiTextBatch owner) {
            this.owner = owner;
        }

        void initCached(
                RenderPipeline pipeline, TextureSetup textureSetup, ScreenRectangle scissor,
                VertexFormat format, int slabOff, int vertCount, int byteLen,
                TextRenderable[] fallback,
                float m00, float m01, float m10, float m11, float m20, float m21) {
            this.pipeline = pipeline;
            this.textureSetup = textureSetup;
            this.scissor = scissor;
            this.cached = true;
            this.cachedFormat = format;
            this.cachedSlabOff = slabOff;
            this.cachedVertCount = vertCount;
            this.cachedByteLen = byteLen;
            this.cachedFallback = fallback;
            this.pendingEntry = null;
            this.m00 = m00; this.m01 = m01;
            this.m10 = m10; this.m11 = m11;
            this.m20 = m20; this.m21 = m21;
        }

        void initDynamic(
                RenderPipeline pipeline, TextureSetup textureSetup, ScreenRectangle scissor,
                int dynStart, int dynCount, LineEntry pendingEntry, int pendingRunIdx,
                float m00, float m01, float m10, float m11, float m20, float m21) {
            this.pipeline = pipeline;
            this.textureSetup = textureSetup;
            this.scissor = scissor;
            this.cached = false;
            this.cachedFallback = null;
            this.dynStart = dynStart;
            this.dynCount = dynCount;
            this.pendingEntry = pendingEntry;
            this.pendingRunIdx = pendingRunIdx;
            this.m00 = m00; this.m01 = m01;
            this.m10 = m10; this.m11 = m11;
            this.m20 = m20; this.m21 = m21;
        }

        @Override
        public void buildVertices(VertexConsumer consumer) {
            IsomorphGuiTextBatch batch = this.owner;
            if (this.cached) {
                if (consumer instanceof IsomorphBulkBuffer bulk) {
                    long dst = bulk.isomorph$reserveBulk(this.cachedVertCount, this.cachedFormat);
                    if (dst != 0L) {
                        MemoryUtil.memCopy(batch.slabBase + this.cachedSlabOff, dst, this.cachedByteLen);
                        return;
                    }
                }

                batch.buildMat(this.m00, this.m01, this.m10, this.m11, this.m20, this.m21);
                Matrix4f mat = batch.scratchMat;
                TextRenderable[] fb = this.cachedFallback;
                for (int i = 0, n = fb.length; i < n; i++) {
                    fb[i].render(mat, consumer, FULL_BRIGHT, true);
                }
                return;
            }

            batch.buildMat(this.m00, this.m01, this.m10, this.m11, this.m20, this.m21);
            Matrix4f mat = batch.scratchMat;
            TextRenderable[] buf = batch.dynBuf;
            int start = this.dynStart;
            int end = start + this.dynCount;
            LineEntry entry = this.pendingEntry;

            if (entry != null && !entry.poisoned && entry.slabEpoch == batch.slabEpoch
                    && consumer instanceof IsomorphBulkBuffer bulk) {
                VertexFormat fmt = bulk.isomorph$quadFormat();
                if (fmt != null) {
                    bulk.isomorph$flushPendingVertex();
                    long ptrBefore = bulk.isomorph$bufferPointer();
                    long offBefore = bulk.isomorph$writeOffset();
                    int vBefore = bulk.isomorph$vertexCount();
                    for (int i = start; i < end; i++) {
                        buf[i].render(mat, consumer, FULL_BRIGHT, true);
                    }
                    bulk.isomorph$flushPendingVertex();
                    long ptrAfter = bulk.isomorph$bufferPointer();
                    long offAfter = bulk.isomorph$writeOffset();
                    int vWritten = bulk.isomorph$vertexCount() - vBefore;
                    int byteLen = (int) (offAfter - offBefore);
                    if (ptrAfter == ptrBefore && vWritten > 0
                            && byteLen == vWritten * bulk.isomorph$vertexSize()) {
                        int slabOff = batch.allocateSlab(byteLen);
                        if (slabOff >= 0) {
                            MemoryUtil.memCopy(ptrBefore + offBefore, batch.slabBase + slabOff, byteLen);
                            int rIdx = this.pendingRunIdx;
                            entry.formats[rIdx] = fmt;
                            entry.slabOffsets[rIdx] = slabOff;
                            entry.vertexCounts[rIdx] = vWritten;
                            entry.byteLengths[rIdx] = byteLen;
                            if (++entry.bakedRuns == entry.runCount) {
                                batch.table[entry.tableSlot] = entry;
                            }
                            return;
                        }
                    }
                }
                entry.poisoned = true;
                return;
            }

            for (int i = start; i < end; i++) {
                buf[i].render(mat, consumer, FULL_BRIGHT, true);
            }
        }

        @Override
        public RenderPipeline pipeline() {
            return this.pipeline;
        }

        @Override
        public TextureSetup textureSetup() {
            return this.textureSetup;
        }

        @Override
        public ScreenRectangle scissorArea() {
            return this.scissor;
        }

        @Override
        public ScreenRectangle bounds() {
            return null;
        }
    }
}
