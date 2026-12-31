package dev.isomorph.mc;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.isomorph.core.l2.FramePoseArena;
import dev.isomorph.mc.mixin.PoseAccessor;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.font.TextRenderable;
import net.minecraft.client.model.Model;
import net.minecraft.client.renderer.feature.FeatureRendererType;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.feature.TextFeatureRenderer;
import net.minecraft.client.renderer.feature.submit.SubmitNode;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.texture.UvMapping;
import net.minecraft.util.FormattedCharSequence;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

public final class IsomorphSubmitArena {
    private static final int INITIAL_MODEL_CAP = 64;
    private static final int INITIAL_TEXT_CAP = 64;

    private static final ArrayList<IsomorphSubmitArena> SEALED_ARENAS = new ArrayList<>(16);

    public static long arenaModels;
    public static long arenaTexts;

    @FunctionalInterface
    public interface VertexBuilderLookup {
        VertexConsumer getVertexBuilder(RenderType renderType);
    }

    public static final class ReusableGlyphVisitor implements Font.GlyphVisitor {
        private final VertexBuilderLookup lookup;
        public final Matrix4f pose = new Matrix4f();
        public int lightCoords = 15728880;
        public Font.DisplayMode displayMode = Font.DisplayMode.NORMAL;
        private RenderType lastRt;
        private VertexConsumer lastVc;

        public boolean capturing;
        public boolean captureMultiRt;
        public RenderType captureSingleRt;
        public IsomorphBulkBuffer captureBulk;
        public long capturePtrBefore;
        public long captureOffBefore;
        public int captureVertsBefore;

        public boolean arenaTracking;
        public boolean arenaMultiRt;
        public RenderType arenaSingleRt;
        public IsomorphBulkBuffer arenaBulk;
        public long arenaStartPtr;
        public long arenaStartOff;
        public int arenaStartVerts;

        public ReusableGlyphVisitor(VertexBuilderLookup lookup) {
            this.lookup = lookup;
        }

        public void resetBatchCache() {
            this.lastRt = null;
            this.lastVc = null;
            this.capturing = false;
            this.captureSingleRt = null;
            this.captureBulk = null;
            this.arenaTracking = false;
            this.arenaMultiRt = false;
            this.arenaSingleRt = null;
            this.arenaBulk = null;
        }

        public void beginArenaTrack() {
            this.arenaTracking = true;
            this.arenaMultiRt = false;
            this.arenaSingleRt = null;
            this.arenaBulk = null;
        }

        public void endArenaTrack() {
            this.arenaTracking = false;
        }

        private void trackArenaRt(RenderType rt, VertexConsumer vc) {
            if (this.arenaSingleRt == null) {
                this.arenaSingleRt = rt;
                if (vc instanceof IsomorphBulkBuffer bulk
                        && bulk.isomorph$quadFormat() == DefaultVertexFormat.POSITION_TEX_LIGHTMAP_COLOR) {
                    bulk.isomorph$flushPendingVertex();
                    this.arenaBulk = bulk;
                    this.arenaStartPtr = bulk.isomorph$bufferPointer();
                    this.arenaStartOff = bulk.isomorph$writeOffset();
                    this.arenaStartVerts = bulk.isomorph$vertexCount();
                } else {
                    this.arenaMultiRt = true;
                }
            } else if (rt != this.arenaSingleRt) {
                this.arenaMultiRt = true;
            }
        }

        public VertexConsumer getVertexBuilderCached(RenderType rt) {
            VertexConsumer vc;
            if (rt == this.lastRt && this.lastVc != null && rt.canConsolidateConsecutiveGeometry()) {
                vc = this.lastVc;
            } else {
                vc = this.lookup.getVertexBuilder(rt);
                this.lastRt = rt;
                this.lastVc = vc;
            }
            if (this.arenaTracking) {
                trackArenaRt(rt, vc);
            }
            return vc;
        }

        public void beginCapture() {
            this.capturing = true;
            this.captureMultiRt = false;
            this.captureSingleRt = null;
            this.captureBulk = null;
        }

        public void endCapture() {
            this.capturing = false;
        }

        @Override
        public void acceptRenderable(TextRenderable renderable) {
            RenderType rt = renderable.renderType(this.displayMode);
            VertexConsumer vc = (rt == this.lastRt && this.lastVc != null && rt.canConsolidateConsecutiveGeometry())
                    ? this.lastVc : null;
            if (vc == null) {
                vc = this.lookup.getVertexBuilder(rt);
                this.lastRt = rt;
                this.lastVc = vc;
            }
            if (this.arenaTracking) {
                trackArenaRt(rt, vc);
            }
            if (this.capturing) {
                if (this.captureSingleRt == null) {
                    this.captureSingleRt = rt;
                    if (vc instanceof IsomorphBulkBuffer bulk
                            && bulk.isomorph$quadFormat() == DefaultVertexFormat.POSITION_TEX_LIGHTMAP_COLOR) {
                        bulk.isomorph$flushPendingVertex();
                        this.captureBulk = bulk;
                        this.capturePtrBefore = bulk.isomorph$bufferPointer();
                        this.captureOffBefore = bulk.isomorph$writeOffset();
                        this.captureVertsBefore = bulk.isomorph$vertexCount();
                    } else {
                        this.captureMultiRt = true;
                    }
                } else if (rt != this.captureSingleRt) {
                    this.captureMultiRt = true;
                }
            }
            if (IsomorphLocalTextCache.capturing) {
                if (!(vc instanceof IsomorphBulkBuffer bulk)
                        || bulk.isomorph$quadFormat() != DefaultVertexFormat.POSITION_TEX_LIGHTMAP_COLOR) {
                    IsomorphLocalTextCache.abortCapture();
                    renderable.render(this.pose, vc, this.lightCoords, false);
                    return;
                }
                IsomorphLocalTextCache.recordRenderType(rt);
                int qBefore = IsomorphLocalTextCache.captureQuads();
                int vBefore = bulk.isomorph$vertexCount();
                renderable.render(this.pose, vc, this.lightCoords, false);
                int qDelta = IsomorphLocalTextCache.captureQuads() - qBefore;
                int vDelta = bulk.isomorph$vertexCount() - vBefore;
                if (qDelta <= 0 || vDelta != (qDelta << 2)) {
                    IsomorphLocalTextCache.abortCapture();
                }
                return;
            }
            renderable.render(this.pose, vc, this.lightCoords, false);
        }
    }

    public static final class ModelSentinel implements SubmitNode {
        public final IsomorphSubmitArena arena;

        ModelSentinel(IsomorphSubmitArena arena) {
            this.arena = arena;
        }

        @Override
        public FeatureRendererType<?> featureType() {
            return ModelFeatureRenderer.TYPE;
        }
    }

    public static final class TextSentinel implements SubmitNode {
        public final IsomorphSubmitArena arena;

        TextSentinel(IsomorphSubmitArena arena) {
            this.arena = arena;
        }

        @Override
        public FeatureRendererType<?> featureType() {
            return TextFeatureRenderer.TYPE;
        }
    }

    public final ModelSentinel modelSentinel = new ModelSentinel(this);
    public final List<SubmitNode> modelSentinelList = Collections.singletonList(this.modelSentinel);
    public final TextSentinel textSentinel = new TextSentinel(this);
    public final List<SubmitNode> textSentinelList = Collections.singletonList(this.textSentinel);

    private int modelCap;
    public int modelCount;
    private boolean modelSealed;
    public float[] mPose16;
    public float[] mNorm9;
    private byte[] mTrusted;
    public RenderType[] mRenderTypes;
    public Model<?>[] mModels;
    public Object[] mStates;
    public UvMapping[] mUvMappings;
    public int[] mLights;
    public int[] mOverlays;
    public int[] mTints;

    private RenderType[] rtUnique = new RenderType[16];
    private int[] rtBucketIds = new int[INITIAL_MODEL_CAP];
    private int[] rtCounts = new int[16];
    public int[] modelDrainOrder = new int[INITIAL_MODEL_CAP];
    public int modelBucketCount;

    public int[] modelBucketEnds() {
        return this.rtCounts;
    }

    private int textCap;
    public int textCount;
    private boolean textSealed;
    public float[] tPose16;
    public float[] tX;
    public float[] tY;
    public FormattedCharSequence[] tStrings;
    public Font.DisplayMode[] tModes;
    public boolean[] tShadows;
    public int[] tLights;
    public int[] tColors;
    public int[] tBgColors;
    public int[] tOutlineColors;

    private boolean registeredSealed;

    public boolean hasUnsealedEntries() {
        return (this.modelCount > 0 && !this.modelSealed)
                || (this.textCount > 0 && !this.textSealed);
    }

    public boolean hasUnsealedModels() {
        return this.modelCount > 0 && !this.modelSealed;
    }

    public boolean hasUnsealedTexts() {
        return this.textCount > 0 && !this.textSealed;
    }

    public void addModel(
            PoseStack.Pose pose,
            RenderType renderType,
            Model<?> model,
            Object state,
            int lightCoords,
            int overlayCoords,
            int tintedColor,
            UvMapping uvMapping) {
        if (this.modelSealed) {
            clearModels();
        }
        int idx = this.modelCount;
        if (idx >= this.modelCap) {
            growModels(Math.max(INITIAL_MODEL_CAP, this.modelCap << 1));
        }
        Matrix4f m = pose.pose();
        int pOff = idx << 4;
        float[] mp = this.mPose16;
        mp[pOff]      = m.m00(); mp[pOff + 1]  = m.m01(); mp[pOff + 2]  = m.m02(); mp[pOff + 3]  = m.m03();
        mp[pOff + 4]  = m.m10(); mp[pOff + 5]  = m.m11(); mp[pOff + 6]  = m.m12(); mp[pOff + 7]  = m.m13();
        mp[pOff + 8]  = m.m20(); mp[pOff + 9]  = m.m21(); mp[pOff + 10] = m.m22(); mp[pOff + 11] = m.m23();
        mp[pOff + 12] = m.m30(); mp[pOff + 13] = m.m31(); mp[pOff + 14] = m.m32(); mp[pOff + 15] = m.m33();

        Matrix3f n = pose.normal();
        int nOff = idx * 9;
        float[] mn = this.mNorm9;
        mn[nOff]     = n.m00(); mn[nOff + 1] = n.m01(); mn[nOff + 2] = n.m02();
        mn[nOff + 3] = n.m10(); mn[nOff + 4] = n.m11(); mn[nOff + 5] = n.m12();
        mn[nOff + 6] = n.m20(); mn[nOff + 7] = n.m21(); mn[nOff + 8] = n.m22();

        this.mTrusted[idx] = ((PoseAccessor) (Object) pose).isomorph$trustedNormals() ? (byte) 1 : (byte) 0;
        this.mRenderTypes[idx] = renderType;
        this.mModels[idx] = model;
        this.mStates[idx] = state;
        this.mUvMappings[idx] = uvMapping;
        this.mLights[idx] = lightCoords;
        this.mOverlays[idx] = overlayCoords;
        this.mTints[idx] = tintedColor;
        this.modelCount = idx + 1;
        arenaModels++;
    }

    public void addText(
            Matrix4f pose,
            float x,
            float y,
            FormattedCharSequence string,
            boolean dropShadow,
            Font.DisplayMode displayMode,
            int lightCoords,
            int color,
            int backgroundColor,
            int outlineColor) {
        if (this.textSealed) {
            clearTexts();
        }
        int idx = this.textCount;
        if (idx >= this.textCap) {
            growTexts(Math.max(INITIAL_TEXT_CAP, this.textCap << 1));
        }
        int pOff = idx << 4;
        float[] tp = this.tPose16;
        tp[pOff]      = pose.m00(); tp[pOff + 1]  = pose.m01(); tp[pOff + 2]  = pose.m02(); tp[pOff + 3]  = pose.m03();
        tp[pOff + 4]  = pose.m10(); tp[pOff + 5]  = pose.m11(); tp[pOff + 6]  = pose.m12(); tp[pOff + 7]  = pose.m13();
        tp[pOff + 8]  = pose.m20(); tp[pOff + 9]  = pose.m21(); tp[pOff + 10] = pose.m22(); tp[pOff + 11] = pose.m23();
        tp[pOff + 12] = pose.m30(); tp[pOff + 13] = pose.m31(); tp[pOff + 14] = pose.m32(); tp[pOff + 15] = pose.m33();

        this.tX[idx] = x;
        this.tY[idx] = y;
        this.tStrings[idx] = string;
        this.tModes[idx] = displayMode;
        this.tShadows[idx] = dropShadow;
        this.tLights[idx] = lightCoords;
        this.tColors[idx] = color;
        this.tBgColors[idx] = backgroundColor;
        this.tOutlineColors[idx] = outlineColor;
        this.textCount = idx + 1;
        arenaTexts++;
    }

    public void loadModelPose(int idx, PoseStack.Pose dst) {
        int pOff = idx << 4;
        float[] mp = this.mPose16;
        dst.pose().set(
                mp[pOff],      mp[pOff + 1],  mp[pOff + 2],  mp[pOff + 3],
                mp[pOff + 4],  mp[pOff + 5],  mp[pOff + 6],  mp[pOff + 7],
                mp[pOff + 8],  mp[pOff + 9],  mp[pOff + 10], mp[pOff + 11],
                mp[pOff + 12], mp[pOff + 13], mp[pOff + 14], mp[pOff + 15]);
        int nOff = idx * 9;
        float[] mn = this.mNorm9;
        dst.normal().set(
                mn[nOff],     mn[nOff + 1], mn[nOff + 2],
                mn[nOff + 3], mn[nOff + 4], mn[nOff + 5],
                mn[nOff + 6], mn[nOff + 7], mn[nOff + 8]);
        ((PoseAccessor) (Object) dst).isomorph$setTrustedNormals(this.mTrusted[idx] != 0);
    }

    public void loadTextPose(int idx, Matrix4f dst) {
        int pOff = idx << 4;
        float[] tp = this.tPose16;
        dst.set(
                tp[pOff],      tp[pOff + 1],  tp[pOff + 2],  tp[pOff + 3],
                tp[pOff + 4],  tp[pOff + 5],  tp[pOff + 6],  tp[pOff + 7],
                tp[pOff + 8],  tp[pOff + 9],  tp[pOff + 10], tp[pOff + 11],
                tp[pOff + 12], tp[pOff + 13], tp[pOff + 14], tp[pOff + 15]);
    }

    public int prepareModelDrainOrder() {
        int n = this.modelCount;
        if (n <= 1) {
            if (n == 1) {
                this.modelDrainOrder[0] = 0;
                this.rtCounts[0] = 1;
                this.modelBucketCount = 1;
            } else {
                this.modelBucketCount = 0;
            }
            return n;
        }
        RenderType[] rts = this.mRenderTypes;
        RenderType[] uniq = this.rtUnique;
        int[] counts = this.rtCounts;
        int[] bIds = this.rtBucketIds;
        int uniqCount = 0;
        RenderType lastRt = null;
        int lastBucket = -1;

        for (int i = 0; i < n; i++) {
            RenderType rt = rts[i];
            int b;
            if (rt == lastRt && lastBucket >= 0) {
                b = lastBucket;
            } else {
                b = -1;
                for (int u = 0; u < uniqCount; u++) {
                    if (uniq[u] == rt || uniq[u].equals(rt)) {
                        b = u;
                        break;
                    }
                }
                if (b < 0) {
                    if (uniqCount >= uniq.length) {
                        int newCap = uniq.length << 1;
                        uniq = Arrays.copyOf(uniq, newCap);
                        counts = Arrays.copyOf(counts, newCap);
                        this.rtUnique = uniq;
                        this.rtCounts = counts;
                    }
                    b = uniqCount++;
                    uniq[b] = rt;
                    counts[b] = 0;
                }
                lastRt = rt;
                lastBucket = b;
            }
            bIds[i] = b;
        }

        int[] order = this.modelDrainOrder;
        if (uniqCount <= 1) {
            for (int i = 0; i < n; i++) {
                order[i] = i;
            }
            counts[0] = n;
            this.modelBucketCount = 1;
            Arrays.fill(uniq, 0, uniqCount, null);
            return n;
        }

        FramePoseArena.groupByBucket(bIds, n, uniqCount, counts, order);
        this.modelBucketCount = uniqCount;
        Arrays.fill(uniq, 0, uniqCount, null);
        return n;
    }

    public void sealModels() {
        this.modelSealed = true;
        registerSealed();
    }

    public void sealTexts() {
        this.textSealed = true;
        registerSealed();
    }

    private void registerSealed() {
        if (!this.registeredSealed) {
            this.registeredSealed = true;
            SEALED_ARENAS.add(this);
        }
    }

    public void clearModels() {
        int n = this.modelCount;
        if (n > 0) {
            Arrays.fill(this.mRenderTypes, 0, n, null);
            Arrays.fill(this.mModels, 0, n, null);
            Arrays.fill(this.mStates, 0, n, null);
            Arrays.fill(this.mUvMappings, 0, n, null);
            this.modelCount = 0;
        }
        this.modelSealed = false;
    }

    public void clearTexts() {
        int n = this.textCount;
        if (n > 0) {
            Arrays.fill(this.tStrings, 0, n, null);
            Arrays.fill(this.tModes, 0, n, null);
            this.textCount = 0;
        }
        this.textSealed = false;
    }

    public void clearAll() {
        clearModels();
        clearTexts();
    }

    public static void clearAllSealed() {
        int n = SEALED_ARENAS.size();
        for (int i = 0; i < n; i++) {
            IsomorphSubmitArena a = SEALED_ARENAS.get(i);
            a.registeredSealed = false;
            if (a.modelSealed) {
                a.clearModels();
            }
            if (a.textSealed) {
                a.clearTexts();
            }
        }
        SEALED_ARENAS.clear();
    }

    public static void resetStats() {
        arenaModels = 0L;
        arenaTexts = 0L;
    }

    private void growModels(int newCap) {
        this.mPose16 = this.mPose16 == null ? new float[newCap << 4] : Arrays.copyOf(this.mPose16, newCap << 4);
        this.mNorm9 = this.mNorm9 == null ? new float[newCap * 9] : Arrays.copyOf(this.mNorm9, newCap * 9);
        this.mTrusted = this.mTrusted == null ? new byte[newCap] : Arrays.copyOf(this.mTrusted, newCap);
        this.mRenderTypes = this.mRenderTypes == null ? new RenderType[newCap] : Arrays.copyOf(this.mRenderTypes, newCap);
        this.mModels = this.mModels == null ? new Model<?>[newCap] : Arrays.copyOf(this.mModels, newCap);
        this.mStates = this.mStates == null ? new Object[newCap] : Arrays.copyOf(this.mStates, newCap);
        this.mUvMappings = this.mUvMappings == null ? new UvMapping[newCap] : Arrays.copyOf(this.mUvMappings, newCap);
        this.mLights = this.mLights == null ? new int[newCap] : Arrays.copyOf(this.mLights, newCap);
        this.mOverlays = this.mOverlays == null ? new int[newCap] : Arrays.copyOf(this.mOverlays, newCap);
        this.mTints = this.mTints == null ? new int[newCap] : Arrays.copyOf(this.mTints, newCap);
        this.rtBucketIds = new int[newCap];
        this.modelDrainOrder = new int[newCap];
        this.modelCap = newCap;
    }

    private void growTexts(int newCap) {
        this.tPose16 = this.tPose16 == null ? new float[newCap << 4] : Arrays.copyOf(this.tPose16, newCap << 4);
        this.tX = this.tX == null ? new float[newCap] : Arrays.copyOf(this.tX, newCap);
        this.tY = this.tY == null ? new float[newCap] : Arrays.copyOf(this.tY, newCap);
        this.tStrings = this.tStrings == null ? new FormattedCharSequence[newCap] : Arrays.copyOf(this.tStrings, newCap);
        this.tModes = this.tModes == null ? new Font.DisplayMode[newCap] : Arrays.copyOf(this.tModes, newCap);
        this.tShadows = this.tShadows == null ? new boolean[newCap] : Arrays.copyOf(this.tShadows, newCap);
        this.tLights = this.tLights == null ? new int[newCap] : Arrays.copyOf(this.tLights, newCap);
        this.tColors = this.tColors == null ? new int[newCap] : Arrays.copyOf(this.tColors, newCap);
        this.tBgColors = this.tBgColors == null ? new int[newCap] : Arrays.copyOf(this.tBgColors, newCap);
        this.tOutlineColors = this.tOutlineColors == null ? new int[newCap] : Arrays.copyOf(this.tOutlineColors, newCap);
        this.textCap = newCap;
    }
}
