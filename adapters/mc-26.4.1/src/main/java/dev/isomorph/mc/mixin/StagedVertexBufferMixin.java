package dev.isomorph.mc.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.CompactVectorArray;
import dev.isomorph.mc.IsomorphClient;
import dev.isomorph.mc.IsomorphCompactArrayAccess;
import java.nio.ByteBuffer;
import net.minecraft.client.renderer.StagedVertexBuffer;
import org.lwjgl.system.MemoryUtil;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(StagedVertexBuffer.class)
public final class StagedVertexBufferMixin {
    @Unique private static CompactVectorArray isomorph$scratchSortPoints;

    @WrapOperation(
            method = "decodeSortingPoints",
            at = @At(value = "NEW", target = "(I)Lcom/mojang/blaze3d/vertex/CompactVectorArray;"))
    private static CompactVectorArray isomorph$reuseSortingPoints(
            int quadCount, Operation<CompactVectorArray> original) {
        if (!IsomorphClient.enabled || Thread.currentThread() != IsomorphClient.renderThread) {
            return original.call(quadCount);
        }
        CompactVectorArray arr = isomorph$scratchSortPoints;
        if (arr == null || ((IsomorphCompactArrayAccess) (Object) arr).isomorph$capacity() < quadCount) {
            int prevCap = arr != null ? ((IsomorphCompactArrayAccess) (Object) arr).isomorph$capacity() : 0;
            int cap = Math.max(quadCount, Math.max(256, prevCap << 1));
            arr = original.call(cap);
            isomorph$scratchSortPoints = arr;
        }
        ((IsomorphCompactArrayAccess) (Object) arr).isomorph$setLogicalSize(quadCount);
        return arr;
    }

    @WrapOperation(
            method = "uploadDrawsToBuffers",
            at = @At(value = "INVOKE", target = "Ljava/nio/ByteBuffer;put(Ljava/nio/ByteBuffer;)Ljava/nio/ByteBuffer;"))
    private ByteBuffer isomorph$fastDirectStagingCopy(
            ByteBuffer dst, ByteBuffer src, Operation<ByteBuffer> original) {
        if (IsomorphClient.enabled && dst.isDirect() && src.isDirect()) {
            int len = src.remaining();
            if (len > 0) {
                int dPos = dst.position();
                int sPos = src.position();
                MemoryUtil.memCopy(
                        MemoryUtil.memAddress(src, sPos),
                        MemoryUtil.memAddress(dst, dPos),
                        len);
                dst.position(dPos + len);
                src.position(sPos + len);
            }
            return dst;
        }
        return original.call(dst, src);
    }
}
