package dev.isomorph.mc.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.isomorph.mc.IsomorphChunkMru;
import dev.isomorph.mc.IsomorphClient;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkSource;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Level.class)
public final class LevelChunkMruMixin {
    @WrapOperation(
            method = "getChunk(IILnet/minecraft/world/level/chunk/status/ChunkStatus;Z)Lnet/minecraft/world/level/chunk/ChunkAccess;",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/chunk/ChunkSource;getChunk(IILnet/minecraft/world/level/chunk/status/ChunkStatus;Z)Lnet/minecraft/world/level/chunk/ChunkAccess;"))
    private ChunkAccess isomorph$wrapGetChunk(
            ChunkSource source, int x, int z, ChunkStatus status, boolean load, Operation<ChunkAccess> original) {
        if (IsomorphClient.enabled
                && source instanceof IsomorphChunkMru mru
                && Thread.currentThread() == IsomorphClient.renderThread) {
            LevelChunk hit = mru.isomorph$getMru(x, z);
            if (hit != null) {
                IsomorphClient.chunkMruHits++;
                return hit;
            }
            ChunkAccess res = original.call(source, x, z, status, load);
            if (res instanceof LevelChunk lc && lc != mru.isomorph$emptyChunk()) {
                mru.isomorph$putMru(x, z, lc);
            }
            return res;
        }
        return original.call(source, x, z, status, load);
    }
}
