package dev.isomorph.mc.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.CompactVectorArray;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import dev.isomorph.mc.IsomorphClient;
import dev.isomorph.mc.IsomorphVertexSort;
import org.lwjgl.system.MemoryUtil;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(MeshData.SortState.class)
public final class SortStateMixin {
    @Shadow @Final private CompactVectorArray centroids;
    @Shadow @Final private VertexFormat.IndexType indexType;

    @WrapMethod(method = "buildSortedIndexBuffer")
    private ByteBufferBuilder.Result isomorph$buildSortedIndexBuffer(
            ByteBufferBuilder builder, VertexSorting sorting, Operation<ByteBufferBuilder.Result> original) {
        if (!IsomorphClient.enabled) {
            return original.call(builder, sorting);
        }
        int n = this.centroids.size();
        int[] order = sorting instanceof IsomorphVertexSort.DirectSorting ds
                ? ds.sortZeroAlloc(this.centroids)
                : sorting.sort(this.centroids);
        if (order.length < n) {
            return original.call(builder, sorting);
        }
        long ptr = builder.reserve(n * 6 * this.indexType.bytes);
        if (this.indexType == VertexFormat.IndexType.SHORT) {
            long p = ptr;
            for (int i = 0; i < n; i++) {
                int base = order[i] << 2;
                MemoryUtil.memPutShort(p, (short) base);
                MemoryUtil.memPutShort(p + 2L, (short) (base + 1));
                MemoryUtil.memPutShort(p + 4L, (short) (base + 2));
                MemoryUtil.memPutShort(p + 6L, (short) (base + 2));
                MemoryUtil.memPutShort(p + 8L, (short) (base + 3));
                MemoryUtil.memPutShort(p + 10L, (short) base);
                p += 12L;
            }
        } else {
            long p = ptr;
            for (int i = 0; i < n; i++) {
                int base = order[i] << 2;
                MemoryUtil.memPutInt(p, base);
                MemoryUtil.memPutInt(p + 4L, base + 1);
                MemoryUtil.memPutInt(p + 8L, base + 2);
                MemoryUtil.memPutInt(p + 12L, base + 2);
                MemoryUtil.memPutInt(p + 16L, base + 3);
                MemoryUtil.memPutInt(p + 20L, base);
                p += 24L;
            }
        }
        return builder.build();
    }
}
