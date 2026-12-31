package dev.isomorph.mc.mixin;

import dev.isomorph.mc.IsomorphBlockEntityCache;
import dev.isomorph.mc.IsomorphLightCache;
import dev.isomorph.mc.IsomorphShadowCache;
import dev.isomorph.mc.IsomorphVisibility;
import java.util.function.BooleanSupplier;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientLevel.class)
public final class ClientLevelMixin {
    @Inject(method = "tick", at = @At("HEAD"))
    private void isomorph$invalidateOnClientTick(BooleanSupplier hasTimeLeft, CallbackInfo ci) {
        IsomorphShadowCache.invalidateTick();
    }

    @Inject(method = "setBlocksDirty", at = @At("HEAD"))
    private void isomorph$onBlocksDirty(BlockPos pos, BlockState oldState, BlockState newState, CallbackInfo ci) {
        int sx = pos.getX() >> 4, sy = pos.getY() >> 4, sz = pos.getZ() >> 4;
        IsomorphLightCache.invalidateSection(sx, sy, sz);
        IsomorphVisibility.markBlockChanged(sx, sy, sz);
        IsomorphBlockEntityCache.invalidateSection(sx, sy, sz);
    }

    @Inject(method = "sendBlockUpdated", at = @At("HEAD"))
    private void isomorph$onSendBlockUpdated(BlockPos pos, BlockState oldState, BlockState newState, int flags, CallbackInfo ci) {
        int sx = pos.getX() >> 4, sy = pos.getY() >> 4, sz = pos.getZ() >> 4;
        IsomorphLightCache.invalidateSection(sx, sy, sz);
        IsomorphVisibility.markBlockChanged(sx, sy, sz);
        IsomorphBlockEntityCache.invalidateSection(sx, sy, sz);
    }

    @Inject(method = "setSectionDirtyWithNeighbors", at = @At("HEAD"))
    private void isomorph$onSectionDirty(int sx, int sy, int sz, CallbackInfo ci) {
        IsomorphLightCache.invalidateSection(sx, sy, sz);
        IsomorphVisibility.markBlockChanged(sx, sy, sz);
        IsomorphBlockEntityCache.invalidateSection(sx, sy, sz);
    }

    @Inject(method = "setSectionRangeDirty", at = @At("HEAD"))
    private void isomorph$onSectionRangeDirty(int minX, int minY, int minZ, int maxX, int maxY, int maxZ, CallbackInfo ci) {
        for (int sz = minZ; sz <= maxZ; sz++) {
            for (int sy = minY; sy <= maxY; sy++) {
                for (int sx = minX; sx <= maxX; sx++) {
                    IsomorphLightCache.invalidateSection(sx, sy, sz);
                    IsomorphVisibility.markBlockChanged(sx, sy, sz);
                    IsomorphBlockEntityCache.invalidateSection(sx, sy, sz);
                }
            }
        }
    }
}
