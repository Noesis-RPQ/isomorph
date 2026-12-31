package dev.isomorph.mc.mixin;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.isomorph.core.l2.DirectVertexWriter;
import dev.isomorph.mc.IsomorphBulkBuffer;
import dev.isomorph.mc.IsomorphClient;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import net.minecraft.client.renderer.state.gui.BlitRenderState;
import org.joml.Matrix3x2fc;
import org.lwjgl.system.MemoryUtil;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(BlitRenderState.class)
public final class BlitRenderStateMixin {
    @Shadow @Final private Matrix3x2fc pose;
    @Shadow @Final private int x0;
    @Shadow @Final private int y0;
    @Shadow @Final private int x1;
    @Shadow @Final private int y1;
    @Shadow @Final private float u0;
    @Shadow @Final private float u1;
    @Shadow @Final private float v0;
    @Shadow @Final private float v1;
    @Shadow @Final private int color;

    @Inject(method = "buildVertices", at = @At("HEAD"), cancellable = true)
    private void isomorph$fastBlit(VertexConsumer consumer, CallbackInfo ci) {
        if (!IsomorphClient.enabled || !(consumer instanceof IsomorphBulkBuffer bulk)) {
            return;
        }
        int bytes = DirectVertexWriter.STRIDE_POSITION_TEX_COLOR * 4;
        long ptr = bulk.isomorph$reserveBulk(4, DefaultVertexFormat.POSITION_TEX_COLOR);
        if (ptr == 0L) return;

        ByteBuffer dst = bulk.isomorph$backingBuffer();
        int off = bulk.isomorph$lastOffset();
        if (dst == null) {
            dst = MemoryUtil.memByteBuffer(ptr, bytes).order(ByteOrder.nativeOrder());
            off = 0;
        }
        DirectVertexWriter writer = IsomorphClient.GUI_WRITER;
        writer.bind(dst, off, bytes);
        Matrix3x2fc p = this.pose;
        writer.putGuiQuadTexColor(
                p.m00(), p.m01(), p.m10(), p.m11(), p.m20(), p.m21(),
                this.x0, this.y0, this.x1, this.y1, 0.0f,
                this.u0, this.v0, this.u1, this.v1,
                DirectVertexWriter.argbToAbgr(this.color));
        if (IsomorphClient.STATS) IsomorphClient.fastGuiQuads++;
        ci.cancel();
    }
}
