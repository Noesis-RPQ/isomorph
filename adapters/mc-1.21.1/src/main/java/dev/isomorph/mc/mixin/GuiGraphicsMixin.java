package dev.isomorph.mc.mixin;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.isomorph.mc.IsomorphBulkBuffer;
import dev.isomorph.mc.IsomorphClient;
import java.nio.ByteOrder;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import org.joml.Matrix4f;
import org.lwjgl.system.MemoryUtil;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GuiGraphics.class)
public abstract class GuiGraphicsMixin {
    @Unique private static final boolean LITTLE_ENDIAN = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN;

    @Shadow @Final private PoseStack pose;
    @Shadow @Final private MultiBufferSource.BufferSource bufferSource;
    @Shadow protected abstract void flushIfUnmanaged();

    @Inject(
            method = "fill(Lnet/minecraft/client/renderer/RenderType;IIIIII)V",
            at = @At("HEAD"),
            cancellable = true)
    private void isomorph$fillDirect(
            RenderType renderType, int minX, int minY, int maxX, int maxY, int z, int color, CallbackInfo ci) {
        if (!IsomorphClient.enabled || !LITTLE_ENDIAN) {
            return;
        }
        VertexConsumer vc = this.bufferSource.getBuffer(renderType);
        if (vc.getClass() != BufferBuilder.class || !(vc instanceof IsomorphBulkBuffer bulk)) {
            return;
        }
        long ptr = bulk.isomorph$reserveBulk(4, DefaultVertexFormat.POSITION_COLOR);
        if (ptr == 0L) {
            return;
        }
        if (minX < maxX) { int t = minX; minX = maxX; maxX = t; }
        if (minY < maxY) { int t = minY; minY = maxY; maxY = t; }

        Matrix4f m = this.pose.last().pose();
        int abgr = ((color & 0xFF00FF00)) | ((color & 0x00FF0000) >>> 16) | ((color & 0x000000FF) << 16);
        float fz = (float) z;
        writePosColor(ptr,        m, (float) minX, (float) minY, fz, abgr);
        writePosColor(ptr + 16L,  m, (float) minX, (float) maxY, fz, abgr);
        writePosColor(ptr + 32L,  m, (float) maxX, (float) maxY, fz, abgr);
        writePosColor(ptr + 48L,  m, (float) maxX, (float) minY, fz, abgr);

        this.flushIfUnmanaged();
        if (IsomorphClient.STATS) {
            IsomorphClient.fastGuiQuads++;
        }
        ci.cancel();
    }

    @Unique
    private static void writePosColor(long p, Matrix4f m, float x, float y, float z, int abgr) {
        MemoryUtil.memPutFloat(p,       Math.fma(m.m00(), x, Math.fma(m.m10(), y, Math.fma(m.m20(), z, m.m30()))));
        MemoryUtil.memPutFloat(p + 4L,  Math.fma(m.m01(), x, Math.fma(m.m11(), y, Math.fma(m.m21(), z, m.m31()))));
        MemoryUtil.memPutFloat(p + 8L,  Math.fma(m.m02(), x, Math.fma(m.m12(), y, Math.fma(m.m22(), z, m.m32()))));
        MemoryUtil.memPutInt(p + 12L,   abgr);
    }
}
