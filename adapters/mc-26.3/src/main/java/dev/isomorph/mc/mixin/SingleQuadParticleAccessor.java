package dev.isomorph.mc.mixin;

import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(SingleQuadParticle.class)
public interface SingleQuadParticleAccessor {
    @Accessor("quadSize") float isomorph$quadSize();
    @Accessor("rCol") float isomorph$rCol();
    @Accessor("gCol") float isomorph$gCol();
    @Accessor("bCol") float isomorph$bCol();
    @Accessor("alpha") float isomorph$alpha();
    @Accessor("roll") float isomorph$roll();
    @Accessor("oRoll") float isomorph$oRoll();
    @Accessor("sprite") TextureAtlasSprite isomorph$sprite();

    @Invoker("getLayer") SingleQuadParticle.Layer isomorph$getLayer();
}
