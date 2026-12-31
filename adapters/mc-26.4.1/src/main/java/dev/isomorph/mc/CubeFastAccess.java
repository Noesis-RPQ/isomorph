package dev.isomorph.mc;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.model.geom.ModelPart;

public interface CubeFastAccess {
    boolean isomorph$emitFast(
            PoseStack.Pose pose, VertexConsumer consumer,
            int packedLight, int packedOverlay, int color);

    boolean isomorph$isFastReady();

    float isomorph$x0();
    float isomorph$y0();
    float isomorph$z0();
    float isomorph$x1();
    float isomorph$y1();
    float isomorph$z1();

    ModelPart.Polygon[] isomorph$polygons();
    byte[] isomorph$cornerIdx();
    byte[] isomorph$normalIdx();
    long[] isomorph$uvLongs();
    float[] isomorph$uvs();
}
