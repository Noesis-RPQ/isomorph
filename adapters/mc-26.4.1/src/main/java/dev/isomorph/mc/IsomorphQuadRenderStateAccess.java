package dev.isomorph.mc;

import net.minecraft.client.particle.SingleQuadParticle;

public interface IsomorphQuadRenderStateAccess {
    QuadParticleStorageAccess isomorph$getActiveSoaStorage(SingleQuadParticle.Layer layer);

    void isomorph$incParticleCount();
    void isomorph$addParticleCount(int delta);
}
