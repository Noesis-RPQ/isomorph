package dev.isomorph.mc;

import net.minecraft.world.level.chunk.LevelChunk;

public interface IsomorphChunkMru {
    LevelChunk isomorph$getMru(int cx, int cz);
    void isomorph$putMru(int cx, int cz, LevelChunk chunk);
    LevelChunk isomorph$emptyChunk();
}
