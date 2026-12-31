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

    @Invoker("getU0") float isomorph$getU0();
    @Invoker("getU1") float isomorph$getU1();
    @Invoker("getV0") float isomorph$getV0();
    @Invoker("getV1") float isomorph$getV1();
    @Invoker("getLayer") SingleQuadParticle.Layer isomorph$getLayer();
}
