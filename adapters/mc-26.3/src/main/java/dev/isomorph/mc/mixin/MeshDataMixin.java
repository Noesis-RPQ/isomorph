package dev.isomorph.mc.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.vertex.CompactVectorArray;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import com.mojang.renderpearl.api.vertex.VertexFormatElement;
import dev.isomorph.mc.IsomorphClient;
import dev.isomorph.mc.IsomorphCompactArrayAccess;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import org.lwjgl.system.MemoryUtil;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(MeshData.class)
public final class MeshDataMixin {
    @WrapMethod(method = "decodeQuadCentroids")
    private static void isomorph$decodeQuadCentroids(
            ByteBuffer buf,
            int vertexCount,
            VertexFormat format,
            CompactVectorArray out,
            int dstOffset,
            Operation<Void> original) {
        if (!IsomorphClient.enabled || buf == null || !buf.isDirect()
                || buf.order() != ByteOrder.nativeOrder() || format == null || out == null) {
            original.call(buf, vertexCount, format, out, dstOffset);
            return;
        }
        VertexFormatElement posEl = format.getElement("Position");
        if (posEl == null) {
            original.call(buf, vertexCount, format, out, dstOffset);
            return;
        }
        int quads = vertexCount / 4;
        if (quads <= 0) {
            return;
        }
        int posOffset = posEl.offset();
        int stride = format.getVertexSize();
        int quadStride = stride * 4;
        int v2Delta = stride * 2;
        int lastNeed = posOffset + (quads - 1) * quadStride + v2Delta + 12;
        IsomorphCompactArrayAccess acc = (IsomorphCompactArrayAccess) (Object) out;
        float[] dst = acc.isomorph$contents();
        if (dstOffset < 0 || (dstOffset + quads) * 3 > dst.length || lastNeed > buf.remaining()) {
            original.call(buf, vertexCount, format, out, dstOffset);
            return;
        }
        acc.isomorph$setVoronoi(null);
        long baseAddr = MemoryUtil.memAddress(buf) + posOffset;
        long qStep = quadStride;
        long v2Step = v2Delta;
        int outIdx = dstOffset * 3;
        long a0 = baseAddr;
        for (int i = 0; i < quads; i++) {
            long a2 = a0 + v2Step;
            dst[outIdx] = (MemoryUtil.memGetFloat(a0) + MemoryUtil.memGetFloat(a2)) / 2.0f;
            dst[outIdx + 1] = (MemoryUtil.memGetFloat(a0 + 4L) + MemoryUtil.memGetFloat(a2 + 4L)) / 2.0f;
            dst[outIdx + 2] = (MemoryUtil.memGetFloat(a0 + 8L) + MemoryUtil.memGetFloat(a2 + 8L)) / 2.0f;
            a0 += qStep;
            outIdx += 3;
        }
    }
}
