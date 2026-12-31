package dev.isomorph.mc.mixin;

import net.minecraft.client.particle.Particle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(Particle.class)
public interface ParticlePosAccessor {
    @Accessor("x") double isomorph$x();
    @Accessor("y") double isomorph$y();
    @Accessor("z") double isomorph$z();
    @Accessor("xo") double isomorph$xo();
    @Accessor("yo") double isomorph$yo();
    @Accessor("zo") double isomorph$zo();
}
