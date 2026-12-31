package dev.isomorph.mc.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(PoseStack.Pose.class)
public interface PoseAccessor {
    @Accessor("trustedNormals")
    boolean isomorph$trustedNormals();

    @Accessor("trustedNormals")
    void isomorph$setTrustedNormals(boolean trusted);
}
