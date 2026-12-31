package dev.isomorph.mc.mixin;

import net.minecraft.client.gui.font.glyphs.BakedGlyph;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(BakedGlyph.class)
public interface BakedGlyphAccessor {
    @Accessor("u0")
    float isomorph$u0();

    @Accessor("u1")
    float isomorph$u1();

    @Accessor("v0")
    float isomorph$v0();

    @Accessor("v1")
    float isomorph$v1();

    @Accessor("left")
    float isomorph$left();

    @Accessor("right")
    float isomorph$right();

    @Accessor("up")
    float isomorph$up();

    @Accessor("down")
    float isomorph$down();
}
