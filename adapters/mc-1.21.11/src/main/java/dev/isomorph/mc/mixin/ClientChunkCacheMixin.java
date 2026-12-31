package dev.isomorph.mc.mixin;

import dev.isomorph.mc.IsomorphBlockEntityCache;
import dev.isomorph.mc.IsomorphChunkMru;
import dev.isomorph.mc.IsomorphLightCache;
import dev.isomorph.mc.IsomorphShadowCache;
import dev.isomorph.mc.IsomorphVisibility;
import java.util.Map;
import java.util.function.Consumer;
import net.minecraft.client.multiplayer.ClientChunkCache;
import net.minecraft.core.SectionPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.game.ClientboundLevelChunkPacketData;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ClientChunkCache.class)
public final class ClientChunkCacheMixin implements IsomorphChunkMru {
    @Shadow @Final private LevelChunk emptyChunk;
    @Unique private int isomorph$mruX = Integer.MIN_VALUE;
    @Unique private int isomorph$mruZ = Integer.MIN_VALUE;
    @Unique private LevelChunk isomorph$mruChunk;

    @Inject(method = "onLightUpdate", at = @At("HEAD"))
    private void isomorph$onLightUpdate(LightLayer layer, SectionPos pos, CallbackInfo ci) {
        int sx = pos.x(), sy = pos.y(), sz = pos.z();
        IsomorphLightCache.invalidateSection(sx, sy, sz);
        IsomorphShadowCache.invalidateSection(sx, sy, sz);
        IsomorphBlockEntityCache.invalidateSection(sx, sy, sz);
    }

    @Inject(method = "drop", at = @At("HEAD"))
    private void isomorph$onChunkDrop(ChunkPos pos, CallbackInfo ci) {
        this.isomorph$mruChunk = null;
        int minX = pos.getMinBlockX();
        int minZ = pos.getMinBlockZ();
        IsomorphLightCache.invalidateRegion(minX, -2048, minZ, minX + 15, 2048, minZ + 15);
        IsomorphShadowCache.invalidateRegion(minX, -2048, minZ, minX + 15, 2048, minZ + 15);
        IsomorphBlockEntityCache.invalidateRegion(minX, -2048, minZ, minX + 15, 2048, minZ + 15);
        IsomorphVisibility.markChunkChanged(minX >> 4, minZ >> 4);
        IsomorphVisibility.markRegionDirty(minX, -2048, minZ, minX + 15, 2048, minZ + 15);
    }

    @Inject(method = "replaceWithPacketData", at = @At("HEAD"))
    private void isomorph$onReplaceChunk(
            int x,
            int z,
            FriendlyByteBuf buf,
            Map<Heightmap.Types, long[]> heightmaps,
            Consumer<ClientboundLevelChunkPacketData.BlockEntityTagOutput> blockEntities,
            CallbackInfoReturnable<LevelChunk> cir) {
        this.isomorph$mruChunk = null;
        IsomorphLightCache.invalidateChunk(x, z);
        IsomorphVisibility.markChunkChanged(x, z);
        IsomorphBlockEntityCache.invalidate();
    }

    @Inject(method = "updateViewCenter", at = @At("HEAD"))
    private void isomorph$onUpdateViewCenter(int x, int z, CallbackInfo ci) {
        this.isomorph$mruChunk = null;
        IsomorphLightCache.invalidate();
        IsomorphBlockEntityCache.invalidate();
    }

    @Inject(method = "updateViewRadius", at = @At("HEAD"))
    private void isomorph$onUpdateViewRadius(int radius, CallbackInfo ci) {
        this.isomorph$mruChunk = null;
        IsomorphLightCache.invalidate();
        IsomorphBlockEntityCache.invalidate();
    }

    @Override
    public LevelChunk isomorph$getMru(int cx, int cz) {
        LevelChunk c = this.isomorph$mruChunk;
        return (c != null && this.isomorph$mruX == cx && this.isomorph$mruZ == cz) ? c : null;
    }

    @Override
    public void isomorph$putMru(int cx, int cz, LevelChunk chunk) {
        this.isomorph$mruX = cx;
        this.isomorph$mruZ = cz;
        this.isomorph$mruChunk = chunk;
    }

    @Override
    public LevelChunk isomorph$emptyChunk() {
        return this.emptyChunk;
    }
}
