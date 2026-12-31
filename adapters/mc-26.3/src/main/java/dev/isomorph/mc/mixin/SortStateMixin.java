package dev.isomorph.mc.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.CompactVectorArray;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexSorting;
import com.mojang.renderpearl.api.pipeline.IndexType;
import dev.isomorph.mc.IsomorphClient;
import dev.isomorph.mc.IsomorphVertexSort;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import org.lwjgl.system.MemoryUtil;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

@Mixin(MeshData.SortState.class)
public final class SortStateMixin {
    @Shadow @Final private CompactVectorArray centroids;
    @Shadow @Final private IndexType indexType;

    @Unique private static final boolean ISOMORPH_LE = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN;
    @Unique private static ByteBuffer isomorph$stageBuf;
    @Unique private static long isomorph$stageAddr;
    @Unique private static int isomorph$stageCap;

    @Unique
    private static long isomorph$ensureStage(int bytes) {
        if (bytes <= isomorph$stageCap) {
            return isomorph$stageAddr;
        }
        int cap = Math.max(bytes, Math.max(16384, isomorph$stageCap << 1));
        isomorph$stageBuf = ByteBuffer.allocateDirect(cap).order(ByteOrder.nativeOrder());
        isomorph$stageAddr = MemoryUtil.memAddress(isomorph$stageBuf);
        isomorph$stageCap = cap;
        return isomorph$stageAddr;
    }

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
        isomorph$writeQuads(ptr, order, n, this.indexType);
        return builder.build();
    }

    @WrapMethod(method = "writeSortedIndexBuffer")
    private void isomorph$writeSortedIndexBuffer(
            ByteBuffer dst, VertexSorting sorting, Operation<Void> original) {
        if (!IsomorphClient.enabled || dst == null || !dst.isDirect()
                || dst.order() != ByteOrder.nativeOrder()) {
            original.call(dst, sorting);
            return;
        }
        int n = this.centroids.size();
        int byteCount = n * 6 * this.indexType.bytes;
        if (dst.remaining() < byteCount) {
            original.call(dst, sorting);
            return;
        }
        int[] order = sorting instanceof IsomorphVertexSort.DirectSorting ds
                ? ds.sortZeroAlloc(this.centroids)
                : sorting.sort(this.centroids);
        if (order.length < n) {
            original.call(dst, sorting);
            return;
        }
        long ptr = MemoryUtil.memAddress(dst);
        if (byteCount >= 48 && Thread.currentThread() == IsomorphClient.renderThread) {

            long stagePtr = isomorph$ensureStage(byteCount);
            isomorph$writeQuads(stagePtr, order, n, this.indexType);
            MemoryUtil.memCopy(stagePtr, ptr, byteCount);
        } else {
            isomorph$writeQuads(ptr, order, n, this.indexType);
        }
        dst.position(dst.position() + byteCount);
    }

    @Unique
    private static void isomorph$writeQuads(long ptr, int[] order, int n, IndexType type) {
        if (type == IndexType.SHORT) {
            long p = ptr;
            if (ISOMORPH_LE) {
                for (int i = 0; i < n; i++) {
                    int base = order[i] << 2;
                    long b0 = base & 0xFFFFL;
                    long b1 = (base + 1) & 0xFFFFL;
                    long b2 = (base + 2) & 0xFFFFL;
                    long b3 = (base + 3) & 0xFFFFL;
                    MemoryUtil.memPutLong(p, b0 | (b1 << 16) | (b2 << 32) | (b2 << 48));
                    MemoryUtil.memPutInt(p + 8L, (int) (b3 | (b0 << 16)));
                    p += 12L;
                }
            } else {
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
            }
        } else {
            long p = ptr;
            if (ISOMORPH_LE) {
                for (int i = 0; i < n; i++) {
                    int base = order[i] << 2;
                    long b0 = base & 0xFFFFFFFFL;
                    long b1 = (base + 1) & 0xFFFFFFFFL;
                    long b2 = (base + 2) & 0xFFFFFFFFL;
                    long b3 = (base + 3) & 0xFFFFFFFFL;
                    MemoryUtil.memPutLong(p, b0 | (b1 << 32));
                    MemoryUtil.memPutLong(p + 8L, b2 | (b2 << 32));
                    MemoryUtil.memPutLong(p + 16L, b3 | (b0 << 32));
                    p += 24L;
                }
            } else {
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
        }
    }
}
