package dev.isomorph.mc;

import net.minecraft.client.particle.SingleQuadParticle;

public interface IsomorphParticleGroupAccess {
    SingleQuadParticle[] isomorph$denseQuadSnapshot();
    int isomorph$denseQuadCount();
}
