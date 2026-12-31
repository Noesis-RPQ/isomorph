package dev.isomorph.mc.mixin;

import dev.isomorph.mc.IsomorphClient;
import java.util.List;
import java.util.RandomAccess;
import net.minecraft.client.model.Model;
import net.minecraft.client.model.geom.ModelPart;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Model.class)
public abstract class ModelMixin {
    @Shadow @Final private List<ModelPart> allParts;

    @Inject(method = "resetPose", at = @At("HEAD"), cancellable = true)
    private void isomorph$resetPoseIndexed(CallbackInfo ci) {
        if (!IsomorphClient.enabled) {
            return;
        }
        List<ModelPart> parts = this.allParts;
        if (parts instanceof RandomAccess) {
            for (int i = 0, n = parts.size(); i < n; i++) {
                parts.get(i).resetPose();
            }
            ci.cancel();
        }
    }
}
