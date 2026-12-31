package dev.isomorph.mc.mixin;

import dev.isomorph.mc.IsomorphBlockEntityCache;
import dev.isomorph.mc.IsomorphGuiTextCache;
import dev.isomorph.mc.IsomorphPlatform;
import dev.isomorph.mc.IsomorphVisibility;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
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
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(BlockEntityRenderDispatcher.class)
public abstract class BlockEntityRenderDispatcherMixin {
    @Shadow private Vec3 cameraPos;
    @Shadow public abstract <E extends BlockEntity, S extends BlockEntityRenderState>
            BlockEntityRenderer<E, S> getRenderer(E blockEntity);

    @Inject(
            method = "tryExtractRenderState(Lnet/minecraft/world/level/block/entity/BlockEntity;FLnet/minecraft/client/renderer/feature/ModelFeatureRenderer$CrumblingOverlay;)Lnet/minecraft/client/renderer/blockentity/state/BlockEntityRenderState;",
            at = @At("HEAD"),
            cancellable = true,
            require = 0)
    private <E extends BlockEntity, S extends BlockEntityRenderState> void isomorph$cullOrReuseBE(
            E blockEntity, float partialTick, ModelFeatureRenderer.CrumblingOverlay crumbling,
            CallbackInfoReturnable<S> cir) {
        if ("neoforge".equals(IsomorphPlatform.loaderName())) return;
        isomorph$handleBE(blockEntity, partialTick, crumbling, cir);
    }

    @Inject(
            method = "tryExtractRenderState(Lnet/minecraft/world/level/block/entity/BlockEntity;FLnet/minecraft/client/renderer/feature/ModelFeatureRenderer$CrumblingOverlay;Lnet/minecraft/client/renderer/culling/Frustum;)Lnet/minecraft/client/renderer/blockentity/state/BlockEntityRenderState;",
            at = @At("HEAD"),
            cancellable = true,
            require = 0)
    private <E extends BlockEntity, S extends BlockEntityRenderState> void isomorph$cullOrReuseBENeo(
            E blockEntity, float partialTick, ModelFeatureRenderer.CrumblingOverlay crumbling, Frustum frustum,
            CallbackInfoReturnable<S> cir) {
        isomorph$handleBE(blockEntity, partialTick, crumbling, cir);
    }

    private <E extends BlockEntity, S extends BlockEntityRenderState> void isomorph$handleBE(
            E blockEntity, float partialTick, ModelFeatureRenderer.CrumblingOverlay crumbling,
            CallbackInfoReturnable<S> cir) {
        BlockEntityRenderer<E, S> renderer = this.getRenderer(blockEntity);
        if (renderer == null) {
            return;
        }
        if (IsomorphVisibility.isActive() && !renderer.shouldRenderOffScreen()) {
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
                cir.setReturnValue(null);
                return;
            }
        }
        if (IsomorphBlockEntityCache.isCacheable(blockEntity, renderer, crumbling)
                && blockEntity.getType().isValid(blockEntity.getBlockState())
                && renderer.shouldRender(blockEntity, this.cameraPos)) {
            cir.setReturnValue(IsomorphBlockEntityCache.getOrExtract(
                    blockEntity, renderer, partialTick, this.cameraPos));
        }
    }

    @Inject(method = "onResourceManagerReload", at = @At("HEAD"))
    private void isomorph$onResourceReload(ResourceManager manager, CallbackInfo ci) {
        IsomorphBlockEntityCache.invalidate();
        IsomorphGuiTextCache.invalidate();
        dev.isomorph.mc.IsomorphGlyphVertexCache.invalidate();
        dev.isomorph.mc.IsomorphModelCache.invalidate();
    }
}
