package dev.isomorph.mc.mixin;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.isomorph.core.l2.DirectVertexWriter;
import dev.isomorph.mc.CubeTransform;
import dev.isomorph.mc.CubeFastAccess;
import dev.isomorph.mc.IsomorphBulkBuffer;
import dev.isomorph.mc.IsomorphClient;
import java.nio.ByteOrder;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.SpriteCoordinateExpander;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import org.joml.Vector3fc;
import org.lwjgl.system.MemoryUtil;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ModelPart.Cube.class)
public final class ModelPartCubeMixin implements CubeFastAccess {
    @Unique private static final boolean LITTLE_ENDIAN = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN;
    @Unique private static final float[] SCRATCH_X = new float[8];
    @Unique private static final float[] SCRATCH_Y = new float[8];
    @Unique private static final float[] SCRATCH_Z = new float[8];
    @Unique private static final int[] SCRATCH_NORMALS = new int[6];

    @Shadow @Final public ModelPart.Polygon[] polygons;

    @Unique private boolean isomorph$fastReady;
    @Unique private float isomorph$x0, isomorph$y0, isomorph$z0;
    @Unique private float isomorph$x1, isomorph$y1, isomorph$z1;
    @Unique private byte[] isomorph$cornerIdx;
    @Unique private byte[] isomorph$normalIdx;
    @Unique private long[] isomorph$uvLongs;
    @Unique private float[] isomorph$uvs;

    @Inject(method = "<init>", at = @At("TAIL"))
    private void isomorph$compileCubeLayout(CallbackInfo ci) {
        ModelPart.Polygon[] polys = this.polygons;
        if (polys == null || polys.length == 0 || polys.length > 6) return;

        float minX = Float.POSITIVE_INFINITY, minY = Float.POSITIVE_INFINITY, minZ = Float.POSITIVE_INFINITY;
        float maxX = Float.NEGATIVE_INFINITY, maxY = Float.NEGATIVE_INFINITY, maxZ = Float.NEGATIVE_INFINITY;
        for (ModelPart.Polygon poly : polys) {
            if (poly == null || poly.vertices().length != 4) return;
            for (ModelPart.Vertex v : poly.vertices()) {
                float x = v.worldX(), y = v.worldY(), z = v.worldZ();
                if (x < minX) minX = x; if (x > maxX) maxX = x;
                if (y < minY) minY = y; if (y > maxY) maxY = y;
                if (z < minZ) minZ = z; if (z > maxZ) maxZ = z;
            }
        }
        byte[] corners = new byte[polys.length * 4];
        byte[] normals = new byte[polys.length];
        long[] uvLongs = new long[polys.length * 4];
        float[] uvs = new float[polys.length * 8];
        int ciIdx = 0, uiIdx = 0;

        for (int p = 0; p < polys.length; p++) {
            ModelPart.Polygon poly = polys[p];
            int nIdx = classifyAxisNormal(poly.normal());
            if (nIdx < 0) return;
            normals[p] = (byte) nIdx;
            for (ModelPart.Vertex v : poly.vertices()) {
                float x = v.worldX(), y = v.worldY(), z = v.worldZ();
                int bx = matchAxisBit(x, minX, maxX);
                int by = matchAxisBit(y, minY, maxY);
                int bz = matchAxisBit(z, minZ, maxZ);
                if (bx < 0 || by < 0 || bz < 0) return;
                corners[ciIdx] = (byte) (bx | (by << 1) | (bz << 2));
                float u = v.u(), vv = v.v();
                uvLongs[ciIdx] = (Float.floatToRawIntBits(u) & 0xFFFFFFFFL)
                        | ((long) Float.floatToRawIntBits(vv) << 32);
                ciIdx++;
                uvs[uiIdx++] = u;
                uvs[uiIdx++] = vv;
            }
        }
        this.isomorph$x0 = minX; this.isomorph$y0 = minY; this.isomorph$z0 = minZ;
        this.isomorph$x1 = maxX; this.isomorph$y1 = maxY; this.isomorph$z1 = maxZ;
        this.isomorph$cornerIdx = corners;
        this.isomorph$normalIdx = normals;
        this.isomorph$uvLongs = uvLongs;
        this.isomorph$uvs = uvs;
        this.isomorph$fastReady = true;
    }

    @Override
    public boolean isomorph$isFastReady() { return this.isomorph$fastReady; }
    @Override
    public float isomorph$x0() { return this.isomorph$x0; }
    @Override
    public float isomorph$y0() { return this.isomorph$y0; }
    @Override
    public float isomorph$z0() { return this.isomorph$z0; }
    @Override
    public float isomorph$x1() { return this.isomorph$x1; }
    @Override
    public float isomorph$y1() { return this.isomorph$y1; }
    @Override
    public float isomorph$z1() { return this.isomorph$z1; }
    @Override
    public ModelPart.Polygon[] isomorph$polygons() { return this.polygons; }
    @Override
    public byte[] isomorph$cornerIdx() { return this.isomorph$cornerIdx; }
    @Override
    public byte[] isomorph$normalIdx() { return this.isomorph$normalIdx; }
    @Override
    public long[] isomorph$uvLongs() { return this.isomorph$uvLongs; }
    @Override
    public float[] isomorph$uvs() { return this.isomorph$uvs; }

    @Override
    public boolean isomorph$emitFast(
            PoseStack.Pose pose, VertexConsumer consumer, int packedLight, int packedOverlay, int color) {
        if (!this.isomorph$fastReady) {
            return false;
        }
        IsomorphBulkBuffer bulk;
        TextureAtlasSprite sprite = null;
        if (consumer instanceof IsomorphBulkBuffer direct) {
            bulk = direct;
        } else if (consumer instanceof SpriteCoordinateExpander
                && consumer instanceof SpriteCoordinateExpanderAccessor acc
                && acc.isomorph$delegate() instanceof IsomorphBulkBuffer unwrapped
                && acc.isomorph$sprite() != null) {
            bulk = unwrapped;
            sprite = acc.isomorph$sprite();
        } else {
            return false;
        }
        byte[] normalIdx = this.isomorph$normalIdx;
        int polyCount = normalIdx.length;
        long ptr = bulk.isomorph$reserveBulk(polyCount * 4, DefaultVertexFormat.NEW_ENTITY);
        if (ptr == 0L) {
            return false;
        }
        float[] cx = SCRATCH_X;
        float[] cy = SCRATCH_Y;
        float[] cz = SCRATCH_Z;
        int[] normals = SCRATCH_NORMALS;
        CubeTransform.write(pose, polygons, normalIdx,
                this.isomorph$x0, this.isomorph$y0, this.isomorph$z0,
                this.isomorph$x1, this.isomorph$y1, this.isomorph$z1, cx, cy, cz, normals);

        int abgr = DirectVertexWriter.argbToAbgr(color);
        byte[] corners = this.isomorph$cornerIdx;
        long vPtr = ptr;
        if (sprite != null) {
            float[] uvs = this.isomorph$uvs;
            long overlayLight = (packedOverlay & 0xFFFFFFFFL) | ((long) packedLight << 32);
            int vi = 0, ui = 0;
            if (LITTLE_ENDIAN) {
                for (int p = 0; p < polyCount; p++) {
                    int packedNormal = normals[normalIdx[p]];
                    for (int k = 0; k < 4; k++, vi++, ui += 2, vPtr += 36L) {
                        int c = corners[vi];
                        MemoryUtil.memPutFloat(vPtr,      cx[c]);
                        MemoryUtil.memPutFloat(vPtr + 4L, cy[c]);
                        MemoryUtil.memPutFloat(vPtr + 8L, cz[c]);
                        MemoryUtil.memPutInt(vPtr + 12L,  abgr);
                        MemoryUtil.memPutFloat(vPtr + 16L, sprite.getU(uvs[ui]));
                        MemoryUtil.memPutFloat(vPtr + 20L, sprite.getV(uvs[ui + 1]));
                        MemoryUtil.memPutLong(vPtr + 24L, overlayLight);
                        MemoryUtil.memPutInt(vPtr + 32L,  packedNormal);
                    }
                }
            } else {
                for (int p = 0; p < polyCount; p++) {
                    int packedNormal = normals[normalIdx[p]];
                    for (int k = 0; k < 4; k++, vi++, ui += 2, vPtr += 36L) {
                        int c = corners[vi];
                        MemoryUtil.memPutFloat(vPtr,      cx[c]);
                        MemoryUtil.memPutFloat(vPtr + 4L, cy[c]);
                        MemoryUtil.memPutFloat(vPtr + 8L, cz[c]);
                        MemoryUtil.memPutInt(vPtr + 12L,  abgr);
                        MemoryUtil.memPutFloat(vPtr + 16L, sprite.getU(uvs[ui]));
                        MemoryUtil.memPutFloat(vPtr + 20L, sprite.getV(uvs[ui + 1]));
                        MemoryUtil.memPutInt(vPtr + 24L,  packedOverlay);
                        MemoryUtil.memPutInt(vPtr + 28L,  packedLight);
                        MemoryUtil.memPutInt(vPtr + 32L,  packedNormal);
                    }
                }
            }
        } else if (LITTLE_ENDIAN) {
            long[] uvLongs = this.isomorph$uvLongs;
            long overlayLight = (packedOverlay & 0xFFFFFFFFL) | ((long) packedLight << 32);
            int vi = 0;
            for (int p = 0; p < polyCount; p++) {
                int packedNormal = normals[normalIdx[p]];
                for (int k = 0; k < 4; k++, vi++, vPtr += 36L) {
                    int c = corners[vi];
                    MemoryUtil.memPutFloat(vPtr,      cx[c]);
                    MemoryUtil.memPutFloat(vPtr + 4L, cy[c]);
                    MemoryUtil.memPutFloat(vPtr + 8L, cz[c]);
                    MemoryUtil.memPutInt(vPtr + 12L,  abgr);
                    MemoryUtil.memPutLong(vPtr + 16L, uvLongs[vi]);
                    MemoryUtil.memPutLong(vPtr + 24L, overlayLight);
                    MemoryUtil.memPutInt(vPtr + 32L,  packedNormal);
                }
            }
        } else {
            float[] uvs = this.isomorph$uvs;
            int vi = 0, ui = 0;
            for (int p = 0; p < polyCount; p++) {
                int packedNormal = normals[normalIdx[p]];
                for (int k = 0; k < 4; k++, vi++, ui += 2, vPtr += 36L) {
                    int c = corners[vi];
                    MemoryUtil.memPutFloat(vPtr,      cx[c]);
                    MemoryUtil.memPutFloat(vPtr + 4L, cy[c]);
                    MemoryUtil.memPutFloat(vPtr + 8L, cz[c]);
                    MemoryUtil.memPutInt(vPtr + 12L,  abgr);
                    MemoryUtil.memPutFloat(vPtr + 16L, uvs[ui]);
                    MemoryUtil.memPutFloat(vPtr + 20L, uvs[ui + 1]);
                    MemoryUtil.memPutInt(vPtr + 24L,  packedOverlay);
                    MemoryUtil.memPutInt(vPtr + 28L,  packedLight);
                    MemoryUtil.memPutInt(vPtr + 32L,  packedNormal);
                }
            }
        }
        if (IsomorphClient.STATS) {
            IsomorphClient.fastCubes++;
        }
        return true;
    }

    @Unique
    private static int matchAxisBit(float v, float lo, float hi) {
        if (v == lo) return 0;
        if (v == hi) return 1;
        return -1;
    }

    @Unique
    private static int classifyAxisNormal(Vector3fc n) {
        float x = n.x(), y = n.y(), z = n.z();
        if (x == -1f && y == 0f && z == 0f) return 0;
        if (x ==  1f && y == 0f && z == 0f) return 1;
        if (x ==  0f && y == -1f && z == 0f) return 2;
        if (x ==  0f && y ==  1f && z == 0f) return 3;
        if (x ==  0f && y ==  0f && z == -1f) return 4;
        if (x ==  0f && y ==  0f && z ==  1f) return 5;
        return -1;
    }
}
