package dev.isomorph.mc.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.isomorph.mc.IsomorphBlockEntityCache;
import dev.isomorph.mc.IsomorphClient;
import dev.isomorph.mc.IsomorphGuiTextCache;
import dev.isomorph.mc.IsomorphModules;
import dev.isomorph.mc.IsomorphVisibility;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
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
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(BlockEntityRenderDispatcher.class)
public abstract class BlockEntityRenderDispatcherMixin {
    @Shadow private Vec3 cameraPos;

    @Shadow
    public abstract <E extends BlockEntity, S extends BlockEntityRenderState> BlockEntityRenderer<E, S> getRenderer(E blockEntity);

    @WrapMethod(method = "tryExtractRenderState(Lnet/minecraft/world/level/block/entity/BlockEntity;FLnet/minecraft/client/renderer/feature/ModelFeatureRenderer$CrumblingOverlay;Z)Lnet/minecraft/client/renderer/blockentity/state/BlockEntityRenderState;", require = 0)
    private <E extends BlockEntity, S extends BlockEntityRenderState> S isomorph$cullOrReuseBlockEntity(
            E blockEntity,
            float partialTick,
            ModelFeatureRenderer.CrumblingOverlay crumbling,
            boolean isGlobal,
            Operation<S> original) {
        if ("neoforge".equals(dev.isomorph.mc.IsomorphPlatform.loaderName())) {
            return original.call(blockEntity, partialTick, crumbling, isGlobal);
        }
        return isomorph$cullOrReuseCore(blockEntity, partialTick, crumbling, isGlobal, false, null, original);
    }

    @WrapMethod(method = "tryExtractRenderState(Lnet/minecraft/world/level/block/entity/BlockEntity;FLnet/minecraft/client/renderer/feature/ModelFeatureRenderer$CrumblingOverlay;ZLnet/minecraft/client/renderer/culling/Frustum;)Lnet/minecraft/client/renderer/blockentity/state/BlockEntityRenderState;", require = 0)
    private <E extends BlockEntity, S extends BlockEntityRenderState> S isomorph$cullOrReuseBlockEntityNeo(
            E blockEntity,
            float partialTick,
            ModelFeatureRenderer.CrumblingOverlay crumbling,
            boolean isGlobal,
            Frustum frustum,
            Operation<S> original) {
        return isomorph$cullOrReuseCore(blockEntity, partialTick, crumbling, isGlobal, true, frustum, original);
    }

    private <E extends BlockEntity, S extends BlockEntityRenderState> S isomorph$cullOrReuseCore(
            E blockEntity,
            float partialTick,
            ModelFeatureRenderer.CrumblingOverlay crumbling,
            boolean isGlobal,
            boolean hasFrustum,
            Frustum frustum,
            Operation<S> original) {
        if (!IsomorphClient.enabled || !IsomorphModules.ENTITIES || blockEntity == null) {
            return hasFrustum ? original.call(blockEntity, partialTick, crumbling, isGlobal, frustum)
                    : original.call(blockEntity, partialTick, crumbling, isGlobal);
        }
        BlockEntityRenderer<E, S> renderer = this.getRenderer(blockEntity);
        if (renderer == null || !blockEntity.hasLevel()) {
            return hasFrustum ? original.call(blockEntity, partialTick, crumbling, isGlobal, frustum)
                    : original.call(blockEntity, partialTick, crumbling, isGlobal);
        }
        if (isGlobal != renderer.shouldRenderOffScreen()) {
            return hasFrustum ? original.call(blockEntity, partialTick, crumbling, isGlobal, frustum)
                    : original.call(blockEntity, partialTick, crumbling, isGlobal);
        }
        if (IsomorphVisibility.isActive() && !renderer.shouldRenderOffScreen()) {
            BlockPos pos = blockEntity.getBlockPos();
            boolean occluded;
            if (blockEntity instanceof ChestBlockEntity) {
                BlockState bs = blockEntity.getBlockState();
                float pMinX = 0.15f, pMaxX = 0.15f, pMinZ = 0.15f, pMaxZ = 0.15f;
                if (bs.hasProperty(ChestBlock.TYPE) && bs.getValue(ChestBlock.TYPE) != ChestType.SINGLE) {
                    Direction connected = ChestBlock.getConnectedDirection(bs);
                    if (connected.getStepX() < 0) pMinX = 1.15f;
                    else if (connected.getStepX() > 0) pMaxX = 1.15f;
                    if (connected.getStepZ() < 0) pMinZ = 1.15f;
                    else if (connected.getStepZ() > 0) pMaxZ = 1.15f;
                }
                occluded = IsomorphVisibility.isBlockEntityOccluded(pos, pMinX, 0.0f, pMinZ, pMaxX, 1.35f, pMaxZ);
            } else {
                boolean tallOrHanging = blockEntity instanceof BannerBlockEntity
                        || blockEntity instanceof ShulkerBoxBlockEntity
                        || blockEntity instanceof EnchantingTableBlockEntity
                        || blockEntity instanceof HangingSignBlockEntity;
                occluded = IsomorphVisibility.isBlockEntityOccluded(pos, tallOrHanging);
            }
            if (occluded) {
                return null;
            }
        }
        if (IsomorphBlockEntityCache.isCacheable(blockEntity, renderer, crumbling)
                && blockEntity.getType().isValid(blockEntity.getBlockState())
                && renderer.shouldRender(blockEntity, this.cameraPos)) {
            return IsomorphBlockEntityCache.getOrExtract(blockEntity, renderer, partialTick, this.cameraPos);
        }
        return hasFrustum ? original.call(blockEntity, partialTick, crumbling, isGlobal, frustum)
                : original.call(blockEntity, partialTick, crumbling, isGlobal);
    }

    @Inject(method = "onResourceManagerReload", at = @At("HEAD"))
    private void isomorph$invalidateOnReload(ResourceManager resourceManager, CallbackInfo ci) {
        IsomorphBlockEntityCache.invalidate();
        IsomorphGuiTextCache.invalidate();
        dev.isomorph.mc.IsomorphGlyphVertexCache.invalidate();
        dev.isomorph.mc.IsomorphTextArenaCache.invalidate();
        dev.isomorph.mc.IsomorphModelCache.invalidate();
        dev.isomorph.mc.IsomorphModelBucketCache.invalidate();
        IsomorphClient.resourceReloadEpoch++;
    }
}
