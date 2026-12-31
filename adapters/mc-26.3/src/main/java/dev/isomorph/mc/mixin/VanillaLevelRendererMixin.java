package dev.isomorph.mc.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.isomorph.mc.IsomorphClient;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LevelRenderer.class)
public final class VanillaLevelRendererMixin {
    @Unique private static ChunkSectionLayer[] isomorph$chunkLayers;

    @WrapOperation(
            method = {"extractSectionDrawGroups", "prepareChunkRenders", "prepareChunkRendersIndirect"},
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/chunk/ChunkSectionLayer;values()[Lnet/minecraft/client/renderer/chunk/ChunkSectionLayer;"))
    private ChunkSectionLayer[] isomorph$cachedChunkSectionLayers(Operation<ChunkSectionLayer[]> original) {
        if (!IsomorphClient.enabled) {
            return original.call();
        }
        ChunkSectionLayer[] layers = isomorph$chunkLayers;
        if (layers == null) {
            layers = original.call();
            isomorph$chunkLayers = layers;
        }
        return layers;
    }
}
