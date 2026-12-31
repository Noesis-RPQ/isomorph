package dev.isomorph.mc.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import dev.isomorph.mc.IsomorphBlockEntityCache;
import dev.isomorph.mc.IsomorphClient;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.ChestRenderer;
import net.minecraft.client.resources.model.Material;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.AbstractChestBlock;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.LidBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import org.joml.Quaternionf;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ChestRenderer.class)
public abstract class ChestRendererMixin<T extends BlockEntity & LidBlockEntity> {
    @Unique private static final Quaternionf Q_0    = Axis.YP.rotationDegrees(0.0f);
    @Unique private static final Quaternionf Q_N90  = Axis.YP.rotationDegrees(-90.0f);
    @Unique private static final Quaternionf Q_N180 = Axis.YP.rotationDegrees(-180.0f);
    @Unique private static final Quaternionf Q_N270 = Axis.YP.rotationDegrees(-270.0f);
    @Unique private static final Quaternionf Q_P90  = Axis.YP.rotationDegrees(90.0f);
    @Unique private static final Quaternionf Q_P180 = Axis.YP.rotationDegrees(180.0f);

    @Shadow @Final private ModelPart lid;
    @Shadow @Final private ModelPart bottom;
    @Shadow @Final private ModelPart lock;
    @Shadow private boolean xmasTextures;

    @Shadow
    private void render(
            PoseStack poseStack, VertexConsumer consumer,
            ModelPart lidPart, ModelPart lockPart, ModelPart bottomPart,
            float lidAngle, int packedLight, int packedOverlay) {}

    @Inject(
            method = "render(Lnet/minecraft/world/level/block/entity/BlockEntity;FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;II)V",
            at = @At("HEAD"),
            cancellable = true)
    private void isomorph$fastStaticSingleChest(
            T blockEntity, float partialTick, PoseStack poseStack, MultiBufferSource bufferSource,
            int packedLight, int packedOverlay, CallbackInfo ci) {
        if (!IsomorphClient.enabled || ((Object) this).getClass() != ChestRenderer.class) {
            return;
        }
        Level level = blockEntity.getLevel();
        if (level == null) {
            return;
        }
        BlockState state = blockEntity.getBlockState();
        ChestType type = state.hasProperty(ChestBlock.TYPE)
                ? state.getValue(ChestBlock.TYPE)
                : ChestType.SINGLE;
        if (type != ChestType.SINGLE || !(state.getBlock() instanceof AbstractChestBlock<?>)) {
            return;
        }
        if (blockEntity.getOpenNess(0.0f) != 0.0f || blockEntity.getOpenNess(1.0f) != 0.0f) {
            return;
        }
        int handle = IsomorphBlockEntityCache.resolveSingleChest(blockEntity, level, state, this.xmasTextures);
        int light = IsomorphBlockEntityCache.lightOf(handle);
        Material mat = IsomorphBlockEntityCache.materialOf(handle);
        Direction facing = state.getValue(ChestBlock.FACING);

        poseStack.pushPose();
        poseStack.translate(0.5f, 0.5f, 0.5f);
        poseStack.mulPose(cardinalQuat(-facing.toYRot()));
        poseStack.translate(-0.5f, -0.5f, -0.5f);
        VertexConsumer vc = mat.buffer(bufferSource, RenderType::entityCutout);
        this.render(poseStack, vc, this.lid, this.lock, this.bottom, 0.0f, light, packedOverlay);
        poseStack.popPose();
        ci.cancel();
    }

    @WrapOperation(
            method = "render(Lnet/minecraft/world/level/block/entity/BlockEntity;FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;II)V",
            at = @At(value = "INVOKE", target = "Lcom/mojang/math/Axis;rotationDegrees(F)Lorg/joml/Quaternionf;"))
    private Quaternionf isomorph$cachedCardinalRotation(Axis axis, float deg, Operation<Quaternionf> original) {
        if (IsomorphClient.enabled && axis == Axis.YP) {
            Quaternionf q = lookupCardinal(deg);
            if (q != null) return q;
        }
        return original.call(axis, deg);
    }

    @Unique
    private static Quaternionf cardinalQuat(float deg) {
        Quaternionf q = lookupCardinal(deg);
        return q != null ? q : Axis.YP.rotationDegrees(deg);
    }

    @Unique
    private static Quaternionf lookupCardinal(float deg) {
        if (deg == 0.0f || deg == -0.0f) return Q_0;
        if (deg == -90.0f) return Q_N90;
        if (deg == -180.0f) return Q_N180;
        if (deg == -270.0f) return Q_N270;
        if (deg == 90.0f) return Q_P90;
        if (deg == 180.0f) return Q_P180;
        return null;
    }
}
