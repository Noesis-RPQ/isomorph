package dev.isomorph.mc.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.isomorph.mc.IsomorphBlockEntityCache;
import dev.isomorph.mc.IsomorphVisibility;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.BannerBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.EnchantingTableBlockEntity;
import net.minecraft.world.level.block.entity.HangingSignBlockEntity;
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(BlockEntityRenderDispatcher.class)
public abstract class BlockEntityRenderDispatcherMixin {
    @Shadow public abstract <E extends BlockEntity> BlockEntityRenderer<E> getRenderer(E blockEntity);

    @Inject(
            method = "render(Lnet/minecraft/world/level/block/entity/BlockEntity;FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;)V",
            at = @At("HEAD"),
            cancellable = true)
    private <E extends BlockEntity> void isomorph$cullOccludedBlockEntity(
            E blockEntity, float partialTick, PoseStack poseStack, MultiBufferSource bufferSource, CallbackInfo ci) {
        if (!IsomorphVisibility.isActive()) {
            return;
        }
        BlockEntityRenderer<E> renderer = this.getRenderer(blockEntity);
        if (renderer == null || renderer.shouldRenderOffScreen(blockEntity)) {
            return;
        }
        BlockPos pos = blockEntity.getBlockPos();
        boolean occluded;
        if (blockEntity instanceof ChestBlockEntity) {
            BlockState state = blockEntity.getBlockState();
            ChestType type = state.hasProperty(ChestBlock.TYPE)
                    ? state.getValue(ChestBlock.TYPE)
                    : ChestType.SINGLE;
            if (type != ChestType.SINGLE) {
                Direction dir = ChestBlock.getConnectedDirection(state);
                float pMinX = dir.getStepX() < 0 ? 1.15f : 0.15f;
                float pMaxX = dir.getStepX() > 0 ? 1.15f : 0.15f;
                float pMinZ = dir.getStepZ() < 0 ? 1.15f : 0.15f;
                float pMaxZ = dir.getStepZ() > 0 ? 1.15f : 0.15f;
                occluded = IsomorphVisibility.isBlockEntityOccluded(
                        pos, pMinX, 0.0f, pMinZ, pMaxX, 1.35f, pMaxZ);
            } else {
                occluded = IsomorphVisibility.isBlockEntityOccluded(
                        pos, 0.15f, 0.0f, 0.15f, 0.15f, 1.35f, 0.15f);
            }
        } else if (blockEntity instanceof ShulkerBoxBlockEntity) {
            occluded = IsomorphVisibility.isBlockEntityOccluded(
                    pos, 0.65f, 0.65f, 0.65f, 0.65f, 1.65f, 0.65f);
        } else {
            boolean tallOrHanging = blockEntity instanceof BannerBlockEntity
                    || blockEntity instanceof EnchantingTableBlockEntity
                    || blockEntity instanceof HangingSignBlockEntity;
            occluded = IsomorphVisibility.isBlockEntityOccluded(pos, tallOrHanging);
        }
        if (occluded) {
            ci.cancel();
        }
    }

    @Inject(method = "onResourceManagerReload", at = @At("HEAD"))
    private void isomorph$onResourceReload(ResourceManager manager, CallbackInfo ci) {
        IsomorphBlockEntityCache.invalidate();
    }
}
