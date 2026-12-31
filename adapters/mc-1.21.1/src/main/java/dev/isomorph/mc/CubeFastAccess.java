package dev.isomorph.mc;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

public interface CubeFastAccess {
    boolean isomorph$emitFast(
            PoseStack.Pose pose, VertexConsumer consumer,
            int packedLight, int packedOverlay, int color);
}
