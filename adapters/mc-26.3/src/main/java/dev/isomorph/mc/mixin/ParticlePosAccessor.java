package dev.isomorph.mc.mixin;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(Particle.class)
public interface ParticlePosAccessor {
    @Accessor("level") ClientLevel isomorph$level();
    @Accessor("age") int isomorph$age();
    @Accessor("lifetime") int isomorph$lifetime();
    @Accessor("x") double isomorph$x();
    @Accessor("y") double isomorph$y();
    @Accessor("z") double isomorph$z();
    @Accessor("xo") double isomorph$xo();
    @Accessor("yo") double isomorph$yo();
    @Accessor("zo") double isomorph$zo();

    @Invoker("getLightCoords") int isomorph$getLightCoords(float partialTick);
}
