package dev.isomorph.mc;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.isomorph.core.l2.DirectVertexWriter;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import net.minecraft.client.model.Model;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.UvMapping;
import org.joml.Quaternionf;
import org.lwjgl.system.MemoryUtil;

public final class IsomorphLocalModelCache {
    public static final boolean FORCE_LOCAL_MODEL =
            Boolean.getBoolean("isomorph.forceLocalModel");

    private static final boolean LITTLE_ENDIAN = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN;
    private static final int SETS = 256;
    private static final int SET_MASK = SETS - 1;
    private static final int DYN_SETS = 64;
    private static final int DYN_MASK = DYN_SETS - 1;
    private static final int MAX_STEPS = 32;

    private static final ModelPlan[] WAY0 = new ModelPlan[SETS];
    private static final ModelPlan[] WAY1 = new ModelPlan[SETS];
    private static final DynamicGeometry[] DYN0 = new DynamicGeometry[DYN_SETS];
    private static final DynamicGeometry[] DYN1 = new DynamicGeometry[DYN_SETS];
    private static final long[] SK_SCRATCH = new long[2];

    private static final PoseStack.Pose[] STEP_POSES = new PoseStack.Pose[MAX_STEPS];
    private static final Quaternionf SCRATCH_QUAT = new Quaternionf();
    private static final float[] CX = new float[8];
    private static final float[] CY = new float[8];
    private static final float[] CZ = new float[8];
    private static final int[] NORMALS = new int[6];

    private static long hits;
    private static long misses;

    static {
        for (int i = 0; i < MAX_STEPS; i++) {
            STEP_POSES[i] = new PoseStack.Pose();
        }
    }

    private IsomorphLocalModelCache() {}

    public static void invalidate() {
        Arrays.fill(WAY0, null);
        Arrays.fill(WAY1, null);
        Arrays.fill(DYN0, null);
        Arrays.fill(DYN1, null);
    }

    private static boolean isDynamicPose(int skipTag, long k0) {
        return skipTag == 5 || skipTag == 4 || (skipTag == 2 && k0 != 0L);
    }

    public static <S> boolean tryEmitArena(
            IsomorphSubmitArena arena,
            int arenaIdx,
            Model<? super S> model,
            S state,
            int light,
            int overlay,
            int color,
            UvMapping uvMapping,
            VertexConsumer consumer) {
        if (!IsomorphClient.enabled
                || Thread.currentThread() != IsomorphClient.renderThread
                || !(consumer instanceof IsomorphBulkBuffer bulk)
                || !bulk.isomorph$isEntityFormat()) {
            return false;
        }
        if (uvMapping != null && !(uvMapping instanceof TextureAtlasSprite)) {
            return false;
        }
        int skipTag = IsomorphModelCache.poseSkipTag(model, state, SK_SCRATCH);
        if (skipTag <= 0) {
            return false;
        }
        long k0 = SK_SCRATCH[0];
        long k1 = SK_SCRATCH[1];
        if (isDynamicPose(skipTag, k0)) {
            DynamicGeometry geom = lookupOrCompileDynamic(model, uvMapping);
            if (geom == null || !geom.supported) {
                return false;
            }
            model.setupAnim(state);
            if (!allPartsActive(geom.parts)) {
                return false;
            }
            int totalVerts = geom.totalVerts;
            if (totalVerts == 0) {
                return true;
            }
            long dstPtr = bulk.isomorph$reserveBulk(totalVerts, DefaultVertexFormat.ENTITY);
            if (dstPtr == 0L) {
                return false;
            }
            arena.loadModelPose(arenaIdx, STEP_POSES[0]);
            emitDynamic(geom, dstPtr, light, overlay, color);
            return true;
        }
        ModelPlan plan = lookupOrCompile(model, state, skipTag, k0, k1, uvMapping);
        if (plan == null || !plan.supported) {
            return false;
        }
        int totalVerts = plan.totalVerts;
        if (totalVerts == 0) {
            return true;
        }
        long dstPtr = bulk.isomorph$reserveBulk(totalVerts, DefaultVertexFormat.ENTITY);
        if (dstPtr == 0L) {
            return false;
        }
        arena.loadModelPose(arenaIdx, STEP_POSES[0]);
        emitCompiled(plan, dstPtr, light, overlay, color);
        return true;
    }

    public static <S> boolean tryEmitDirect(
            PoseStack.Pose rootPose,
            Model<? super S> model,
            S state,
            int light,
            int overlay,
            int color,
            UvMapping uvMapping,
            VertexConsumer consumer) {
        if (!IsomorphClient.enabled
                || Thread.currentThread() != IsomorphClient.renderThread
                || !(consumer instanceof IsomorphBulkBuffer bulk)
                || !bulk.isomorph$isEntityFormat()) {
            return false;
        }
        if (uvMapping != null && !(uvMapping instanceof TextureAtlasSprite)) {
            return false;
        }
        int skipTag = IsomorphModelCache.poseSkipTag(model, state, SK_SCRATCH);
        if (skipTag <= 0) {
            return false;
        }
        long k0 = SK_SCRATCH[0];
        long k1 = SK_SCRATCH[1];
        if (isDynamicPose(skipTag, k0)) {
            DynamicGeometry geom = lookupOrCompileDynamic(model, uvMapping);
            if (geom == null || !geom.supported) {
                return false;
            }
            model.setupAnim(state);
            if (!allPartsActive(geom.parts)) {
                return false;
            }
            int totalVerts = geom.totalVerts;
            if (totalVerts == 0) {
                return true;
            }
            long dstPtr = bulk.isomorph$reserveBulk(totalVerts, DefaultVertexFormat.ENTITY);
            if (dstPtr == 0L) {
                return false;
            }
            STEP_POSES[0].set(rootPose);
            emitDynamic(geom, dstPtr, light, overlay, color);
            return true;
        }
        ModelPlan plan = lookupOrCompile(model, state, skipTag, k0, k1, uvMapping);
        if (plan == null || !plan.supported) {
            return false;
        }
        int totalVerts = plan.totalVerts;
        if (totalVerts == 0) {
            return true;
        }
        long dstPtr = bulk.isomorph$reserveBulk(totalVerts, DefaultVertexFormat.ENTITY);
        if (dstPtr == 0L) {
            return false;
        }
        STEP_POSES[0].set(rootPose);
        emitCompiled(plan, dstPtr, light, overlay, color);
        return true;
    }

    private static DynamicGeometry lookupOrCompileDynamic(Model<?> model, UvMapping uvMapping) {
        int epoch = IsomorphClient.resourceReloadEpoch;
        int h = System.identityHashCode(model) * 31
                ^ (uvMapping == null ? 0 : System.identityHashCode(uvMapping) * 17);
        int set = (h ^ (h >>> 6) ^ (h >>> 12)) & DYN_MASK;

        DynamicGeometry g0 = DYN0[set];
        if (g0 != null && g0.model == model && g0.uvMapping == uvMapping && g0.epoch == epoch) {
            hits++;
            return g0;
        }
        DynamicGeometry g1 = DYN1[set];
        if (g1 != null && g1.model == model && g1.uvMapping == uvMapping && g1.epoch == epoch) {
            DYN1[set] = g0;
            DYN0[set] = g1;
            hits++;
            return g1;
        }

        misses++;
        DynamicGeometry compiled = compileDynamicGeometry(model, uvMapping, epoch);
        DYN1[set] = g0;
        DYN0[set] = compiled;
        return compiled;
    }

    private static DynamicGeometry compileDynamicGeometry(Model<?> model, UvMapping uvMapping, int epoch) {
        ModelPart root = model.root();
        if (root == null) {
            return DynamicGeometry.unsupported(model, uvMapping, epoch);
        }
        ArrayList<ModelPart> parts = new ArrayList<>(8);
        ArrayList<Integer> parents = new ArrayList<>(8);
        parts.add(null);
        parents.add(-1);
        ArrayList<CompiledCube> cubes = new ArrayList<>(8);
        TextureAtlasSprite sprite = (uvMapping instanceof TextureAtlasSprite s) ? s : null;
        int[] totalVerts = new int[1];

        if (!collectDynamicPart(root, 0, parts, parents, cubes, sprite, totalVerts)) {
            return DynamicGeometry.unsupported(model, uvMapping, epoch);
        }
        int n = parts.size();
        int[] parentArr = new int[n];
        for (int i = 0; i < n; i++) {
            parentArr[i] = parents.get(i);
        }
        return new DynamicGeometry(
                model, uvMapping, epoch, true,
                parts.toArray(new ModelPart[0]),
                parentArr,
                cubes.toArray(new CompiledCube[0]),
                totalVerts[0]);
    }

    private static boolean collectDynamicPart(
            ModelPart part,
            int parentIdx,
            ArrayList<ModelPart> parts,
            ArrayList<Integer> parents,
            ArrayList<CompiledCube> cubes,
            TextureAtlasSprite sprite,
            int[] totalVerts) {
        ModelPartAccess access = (ModelPartAccess) (Object) part;
        List<ModelPart.Cube> partCubes = access.isomorph$cubes();
        Map<String, ModelPart> children = access.isomorph$children();
        if (partCubes.isEmpty() && children.isEmpty()) {
            return true;
        }
        int idx = parts.size();
        if (idx >= MAX_STEPS) {
            return false;
        }
        parts.add(part);
        parents.add(parentIdx);

        if (!partCubes.isEmpty()) {
            for (int i = 0, n = partCubes.size(); i < n; i++) {
                CubeFastAccess cfa = (CubeFastAccess) (Object) partCubes.get(i);
                if (!cfa.isomorph$isFastReady()) {
                    return false;
                }
                byte[] normalIdx = cfa.isomorph$normalIdx();
                byte[] cornerIdx = cfa.isomorph$cornerIdx();
                int vCount = normalIdx.length * 4;
                long[] bakedUvLongs;
                float[] bakedUvs;
                if (sprite == null) {
                    bakedUvLongs = cfa.isomorph$uvLongs();
                    bakedUvs = cfa.isomorph$uvs();
                } else {
                    float[] rawUvs = cfa.isomorph$uvs();
                    bakedUvLongs = new long[vCount];
                    bakedUvs = LITTLE_ENDIAN ? null : new float[vCount * 2];
                    for (int v = 0, ui = 0; v < vCount; v++, ui += 2) {
                        float bu = sprite.getU(rawUvs[ui]);
                        float bv = sprite.getV(rawUvs[ui + 1]);
                        bakedUvLongs[v] = (Float.floatToRawIntBits(bu) & 0xFFFFFFFFL)
                                | ((long) Float.floatToRawIntBits(bv) << 32);
                        if (bakedUvs != null) {
                            bakedUvs[ui] = bu;
                            bakedUvs[ui + 1] = bv;
                        }
                    }
                }
                cubes.add(new CompiledCube(
                        idx,
                        cfa.isomorph$x0(), cfa.isomorph$y0(), cfa.isomorph$z0(),
                        cfa.isomorph$x1(), cfa.isomorph$y1(), cfa.isomorph$z1(),
                        cfa.isomorph$polygons(), cornerIdx, normalIdx, bakedUvLongs, bakedUvs));
                totalVerts[0] += vCount;
            }
        }
        if (!children.isEmpty()) {
            for (ModelPart child : children.values()) {
                if (!collectDynamicPart(child, idx, parts, parents, cubes, sprite, totalVerts)) {
                    return false;
                }
            }
        }
        return true;
    }

    private static boolean allPartsActive(ModelPart[] parts) {
        for (int s = 1; s < parts.length; s++) {
            ModelPart p = parts[s];
            if (!p.visible || p.skipDraw) {
                return false;
            }
        }
        return true;
    }

    private static void emitDynamic(DynamicGeometry geom, long dstPtr, int light, int overlay, int color) {
        ModelPart[] parts = geom.parts;
        int[] parents = geom.parents;
        PoseStack.Pose[] poses = STEP_POSES;
        Quaternionf q = SCRATCH_QUAT;
        for (int s = 1; s < parts.length; s++) {
            ModelPart part = parts[s];
            PoseStack.Pose p = poses[s];
            p.set(poses[parents[s]]);
            float tx = part.x / 16.0F, ty = part.y / 16.0F, tz = part.z / 16.0F;
            if (tx != 0.0F || ty != 0.0F || tz != 0.0F) {
                p.translate(tx, ty, tz);
            }
            float xr = part.xRot, yr = part.yRot, zr = part.zRot;
            if (xr != 0.0F || yr != 0.0F || zr != 0.0F) {
                if (IsomorphClient.HAS_SODIUM) {
                    p.pose().rotateZYX(zr, yr, xr);
                    p.normal().rotateZYX(zr, yr, xr);
                } else {
                    q.rotationZYX(zr, yr, xr);
                    p.rotate(q);
                }
            }
            float sx = part.xScale, sy = part.yScale, sz = part.zScale;
            if (sx != 1.0F || sy != 1.0F || sz != 1.0F) {
                p.scale(sx, sy, sz);
            }
        }
        emitCubes(geom.cubes, poses, dstPtr, light, overlay, color);
    }

    private static <S> ModelPlan lookupOrCompile(
            Model<? super S> model, S state, int skipTag, long k0, long k1, UvMapping uvMapping) {
        int epoch = IsomorphClient.resourceReloadEpoch;
        int h = System.identityHashCode(model) * 31
                ^ (uvMapping == null ? 0 : System.identityHashCode(uvMapping) * 17)
                ^ (int) (k0 ^ (k0 >>> 32))
                ^ (int) ((k1 ^ (k1 >>> 32)) * 13)
                ^ (skipTag * 7);
        int set = (h ^ (h >>> 8) ^ (h >>> 16)) & SET_MASK;

        ModelPlan p0 = WAY0[set];
        if (p0 != null && p0.matches(model, skipTag, k0, k1, uvMapping, epoch)) {
            hits++;
            return p0;
        }
        ModelPlan p1 = WAY1[set];
        if (p1 != null && p1.matches(model, skipTag, k0, k1, uvMapping, epoch)) {
            WAY1[set] = p0;
            WAY0[set] = p1;
            hits++;
            return p1;
        }

        misses++;
        ModelPlan compiled = compilePlan(model, state, skipTag, k0, k1, uvMapping, epoch);
        WAY1[set] = p0;
        WAY0[set] = compiled;
        return compiled;
    }

    private static <S> ModelPlan compilePlan(
            Model<? super S> model, S state, int skipTag, long k0, long k1, UvMapping uvMapping, int epoch) {
        ModelPart root = model.root();
        if (root == null) {
            return ModelPlan.unsupported(model, skipTag, k0, k1, uvMapping, epoch);
        }
        model.setupAnim(state);

        ArrayList<Step> steps = new ArrayList<>(8);
        steps.add(Step.ROOT);
        ArrayList<CompiledCube> cubes = new ArrayList<>(8);
        TextureAtlasSprite sprite = (uvMapping instanceof TextureAtlasSprite s) ? s : null;
        int[] totalVerts = new int[1];

        if (!collectPart(root, 0, steps, cubes, sprite, totalVerts)) {
            return ModelPlan.unsupported(model, skipTag, k0, k1, uvMapping, epoch);
        }
        return new ModelPlan(
                model, skipTag, k0, k1, uvMapping, epoch, true,
                steps.toArray(new Step[0]),
                cubes.toArray(new CompiledCube[0]),
                totalVerts[0]);
    }

    private static boolean collectPart(
            ModelPart part,
            int parentStepIdx,
            ArrayList<Step> steps,
            ArrayList<CompiledCube> cubes,
            TextureAtlasSprite sprite,
            int[] totalVerts) {
        if (!part.visible) {
            return true;
        }
        ModelPartAccess access = (ModelPartAccess) (Object) part;
        List<ModelPart.Cube> partCubes = access.isomorph$cubes();
        Map<String, ModelPart> children = access.isomorph$children();
        if (partCubes.isEmpty() && children.isEmpty()) {
            return true;
        }

        float tx = part.x / 16.0F;
        float ty = part.y / 16.0F;
        float tz = part.z / 16.0F;
        boolean hasTrans = (tx != 0.0F || ty != 0.0F || tz != 0.0F);
        float xr = part.xRot, yr = part.yRot, zr = part.zRot;
        boolean hasRot = (xr != 0.0F || yr != 0.0F || zr != 0.0F);
        float sx = part.xScale, sy = part.yScale, sz = part.zScale;
        boolean hasScale = (sx != 1.0F || sy != 1.0F || sz != 1.0F);

        int stepIdx;
        if (!hasTrans && !hasRot && !hasScale) {
            stepIdx = parentStepIdx;
        } else {
            stepIdx = findMatchingStep(steps, parentStepIdx, hasTrans, tx, ty, tz, hasRot, xr, yr, zr, hasScale, sx, sy, sz);
            if (stepIdx < 0) {
                if (steps.size() >= MAX_STEPS) {
                    return false;
                }
                Quaternionf rotQ = hasRot ? new Quaternionf().rotationZYX(zr, yr, xr) : null;
                stepIdx = steps.size();
                steps.add(new Step(parentStepIdx, hasTrans, tx, ty, tz, rotQ, xr, yr, zr, hasScale, sx, sy, sz));
            }
        }

        if (!part.skipDraw && !partCubes.isEmpty()) {
            for (int i = 0, n = partCubes.size(); i < n; i++) {
                CubeFastAccess cfa = (CubeFastAccess) (Object) partCubes.get(i);
                if (!cfa.isomorph$isFastReady()) {
                    return false;
                }
                byte[] normalIdx = cfa.isomorph$normalIdx();
                byte[] cornerIdx = cfa.isomorph$cornerIdx();
                int vCount = normalIdx.length * 4;
                long[] bakedUvLongs;
                float[] bakedUvs;
                if (sprite == null) {
                    bakedUvLongs = cfa.isomorph$uvLongs();
                    bakedUvs = cfa.isomorph$uvs();
                } else {
                    float[] rawUvs = cfa.isomorph$uvs();
                    bakedUvLongs = new long[vCount];
                    bakedUvs = LITTLE_ENDIAN ? null : new float[vCount * 2];
                    for (int v = 0, ui = 0; v < vCount; v++, ui += 2) {
                        float bu = sprite.getU(rawUvs[ui]);
                        float bv = sprite.getV(rawUvs[ui + 1]);
                        bakedUvLongs[v] = (Float.floatToRawIntBits(bu) & 0xFFFFFFFFL)
                                | ((long) Float.floatToRawIntBits(bv) << 32);
                        if (bakedUvs != null) {
                            bakedUvs[ui] = bu;
                            bakedUvs[ui + 1] = bv;
                        }
                    }
                }
                cubes.add(new CompiledCube(
                        stepIdx,
                        cfa.isomorph$x0(), cfa.isomorph$y0(), cfa.isomorph$z0(),
                        cfa.isomorph$x1(), cfa.isomorph$y1(), cfa.isomorph$z1(),
                        cfa.isomorph$polygons(), cornerIdx, normalIdx, bakedUvLongs, bakedUvs));
                totalVerts[0] += vCount;
            }
        }

        if (!children.isEmpty()) {
            for (ModelPart child : children.values()) {
                if (!collectPart(child, stepIdx, steps, cubes, sprite, totalVerts)) {
                    return false;
                }
            }
        }
        return true;
    }

    private static int findMatchingStep(
            ArrayList<Step> steps,
            int parentIdx,
            boolean hasTrans, float tx, float ty, float tz,
            boolean hasRot, float xr, float yr, float zr,
            boolean hasScale, float sx, float sy, float sz) {
        int txB = Float.floatToRawIntBits(tx), tyB = Float.floatToRawIntBits(ty), tzB = Float.floatToRawIntBits(tz);
        int xrB = Float.floatToRawIntBits(xr), yrB = Float.floatToRawIntBits(yr), zrB = Float.floatToRawIntBits(zr);
        int sxB = Float.floatToRawIntBits(sx), syB = Float.floatToRawIntBits(sy), szB = Float.floatToRawIntBits(sz);
        for (int i = 1, n = steps.size(); i < n; i++) {
            Step s = steps.get(i);
            if (s.parentIdx == parentIdx
                    && s.hasTrans == hasTrans
                    && (s.rotQ != null) == hasRot
                    && s.hasScale == hasScale
                    && Float.floatToRawIntBits(s.tx) == txB
                    && Float.floatToRawIntBits(s.ty) == tyB
                    && Float.floatToRawIntBits(s.tz) == tzB
                    && Float.floatToRawIntBits(s.xr) == xrB
                    && Float.floatToRawIntBits(s.yr) == yrB
                    && Float.floatToRawIntBits(s.zr) == zrB
                    && Float.floatToRawIntBits(s.sx) == sxB
                    && Float.floatToRawIntBits(s.sy) == syB
                    && Float.floatToRawIntBits(s.sz) == szB) {
                return i;
            }
        }
        return -1;
    }

    private static void emitCompiled(ModelPlan plan, long dstPtr, int light, int overlay, int color) {
        Step[] steps = plan.steps;
        PoseStack.Pose[] poses = STEP_POSES;
        for (int s = 1; s < steps.length; s++) {
            Step st = steps[s];
            PoseStack.Pose p = poses[s];
            p.set(poses[st.parentIdx]);
            if (st.hasTrans) {
                p.translate(st.tx, st.ty, st.tz);
            }
            if (st.rotQ != null) {
                if (IsomorphClient.HAS_SODIUM) {
                    p.pose().rotateZYX(st.zr, st.yr, st.xr);
                    p.normal().rotateZYX(st.zr, st.yr, st.xr);
                } else {
                    p.rotate(st.rotQ);
                }
            }
            if (st.hasScale) {
                p.scale(st.sx, st.sy, st.sz);
            }
        }
        emitCubes(plan.cubes, poses, dstPtr, light, overlay, color);
    }

    private static void emitCubes(
            CompiledCube[] cubes, PoseStack.Pose[] poses, long dstPtr, int light, int overlay, int color) {
        int abgr = DirectVertexWriter.argbToAbgr(color);
        long overlayLight = (overlay & 0xFFFFFFFFL) | ((long) light << 32);
        float[] cx = CX;
        float[] cy = CY;
        float[] cz = CZ;
        int[] normals = NORMALS;
        long vPtr = dstPtr;

        for (int c = 0; c < cubes.length; c++) {
            CompiledCube cc = cubes[c];
            CubeTransform.write(poses[cc.poseIdx], cc.polygons, cc.normalIdx,
                    cc.x0, cc.y0, cc.z0, cc.x1, cc.y1, cc.z1, cx, cy, cz, normals);
            byte[] corners = cc.cornerIdx;
            byte[] normalIdx = cc.normalIdx;
            int polyCount = normalIdx.length;
            if (LITTLE_ENDIAN) {
                long[] uvLongs = cc.bakedUvLongs;
                for (int p = 0, vi = 0; p < polyCount; p++) {
                    int packedNormal = normals[normalIdx[p]];
                    for (int k = 0; k < 4; k++, vi++, vPtr += 36L) {
                        int ci = corners[vi];
                        MemoryUtil.memPutFloat(vPtr,       cx[ci]);
                        MemoryUtil.memPutFloat(vPtr + 4L,  cy[ci]);
                        MemoryUtil.memPutFloat(vPtr + 8L,  cz[ci]);
                        MemoryUtil.memPutInt(vPtr + 12L,   abgr);
                        MemoryUtil.memPutLong(vPtr + 16L,  uvLongs[vi]);
                        MemoryUtil.memPutLong(vPtr + 24L,  overlayLight);
                        MemoryUtil.memPutInt(vPtr + 32L,   packedNormal);
                    }
                }
            } else {
                float[] uvs = cc.bakedUvs;
                for (int p = 0, vi = 0, ui = 0; p < polyCount; p++) {
                    int packedNormal = normals[normalIdx[p]];
                    for (int k = 0; k < 4; k++, vi++, ui += 2, vPtr += 36L) {
                        int ci = corners[vi];
                        MemoryUtil.memPutFloat(vPtr,       cx[ci]);
                        MemoryUtil.memPutFloat(vPtr + 4L,  cy[ci]);
                        MemoryUtil.memPutFloat(vPtr + 8L,  cz[ci]);
                        MemoryUtil.memPutInt(vPtr + 12L,   abgr);
                        MemoryUtil.memPutFloat(vPtr + 16L, uvs[ui]);
                        MemoryUtil.memPutFloat(vPtr + 20L, uvs[ui + 1]);
                        MemoryUtil.memPutInt(vPtr + 24L,   overlay);
                        MemoryUtil.memPutInt(vPtr + 28L,   light);
                        MemoryUtil.memPutInt(vPtr + 32L,   packedNormal);
                    }
                }
            }
        }
    }

    public static long hits() { return hits; }
    public static long misses() { return misses; }

    public static void resetStats() {
        hits = 0L;
        misses = 0L;
    }

    private static final class Step {
        static final Step ROOT = new Step(-1, false, 0, 0, 0, null, 0, 0, 0, false, 1, 1, 1);

        final int parentIdx;
        final boolean hasTrans;
        final float tx, ty, tz;
        final Quaternionf rotQ;
        final float xr, yr, zr;
        final boolean hasScale;
        final float sx, sy, sz;

        Step(int parentIdx, boolean hasTrans, float tx, float ty, float tz,
                Quaternionf rotQ, float xr, float yr, float zr,
                boolean hasScale, float sx, float sy, float sz) {
            this.parentIdx = parentIdx;
            this.hasTrans = hasTrans;
            this.tx = tx; this.ty = ty; this.tz = tz;
            this.rotQ = rotQ;
            this.xr = xr; this.yr = yr; this.zr = zr;
            this.hasScale = hasScale;
            this.sx = sx; this.sy = sy; this.sz = sz;
        }
    }

    private static final class CompiledCube {
        final int poseIdx;
        final float x0, y0, z0, x1, y1, z1;
        final ModelPart.Polygon[] polygons;
        final byte[] cornerIdx;
        final byte[] normalIdx;
        final long[] bakedUvLongs;
        final float[] bakedUvs;

        CompiledCube(int poseIdx, float x0, float y0, float z0, float x1, float y1, float z1,
                ModelPart.Polygon[] polygons, byte[] cornerIdx, byte[] normalIdx,
                long[] bakedUvLongs, float[] bakedUvs) {
            this.poseIdx = poseIdx;
            this.x0 = x0; this.y0 = y0; this.z0 = z0;
            this.x1 = x1; this.y1 = y1; this.z1 = z1;
            this.polygons = polygons;
            this.cornerIdx = cornerIdx;
            this.normalIdx = normalIdx;
            this.bakedUvLongs = bakedUvLongs;
            this.bakedUvs = bakedUvs;
        }
    }

    private static final class ModelPlan {
        final Model<?> model;
        final int skipTag;
        final long k0;
        final long k1;
        final UvMapping uvMapping;
        final int epoch;
        final boolean supported;
        final Step[] steps;
        final CompiledCube[] cubes;
        final int totalVerts;

        ModelPlan(Model<?> model, int skipTag, long k0, long k1, UvMapping uvMapping, int epoch,
                boolean supported, Step[] steps, CompiledCube[] cubes, int totalVerts) {
            this.model = model;
            this.skipTag = skipTag;
            this.k0 = k0;
            this.k1 = k1;
            this.uvMapping = uvMapping;
            this.epoch = epoch;
            this.supported = supported;
            this.steps = steps;
            this.cubes = cubes;
            this.totalVerts = totalVerts;
        }

        static ModelPlan unsupported(Model<?> model, int skipTag, long k0, long k1, UvMapping uvMapping, int epoch) {
            return new ModelPlan(model, skipTag, k0, k1, uvMapping, epoch, false, null, null, 0);
        }

        boolean matches(Model<?> m, int tag, long s0, long s1, UvMapping uv, int ep) {
            return this.model == m
                    && this.skipTag == tag
                    && this.k0 == s0
                    && this.k1 == s1
                    && this.uvMapping == uv
                    && this.epoch == ep;
        }
    }

    private static final class DynamicGeometry {
        final Model<?> model;
        final UvMapping uvMapping;
        final int epoch;
        final boolean supported;
        final ModelPart[] parts;
        final int[] parents;
        final CompiledCube[] cubes;
        final int totalVerts;

        DynamicGeometry(Model<?> model, UvMapping uvMapping, int epoch, boolean supported,
                ModelPart[] parts, int[] parents, CompiledCube[] cubes, int totalVerts) {
            this.model = model;
            this.uvMapping = uvMapping;
            this.epoch = epoch;
            this.supported = supported;
            this.parts = parts;
            this.parents = parents;
            this.cubes = cubes;
            this.totalVerts = totalVerts;
        }

        static DynamicGeometry unsupported(Model<?> model, UvMapping uvMapping, int epoch) {
            return new DynamicGeometry(model, uvMapping, epoch, false, null, null, null, 0);
        }
    }
}
