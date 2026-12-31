package dev.isomorph.mc.mixin;

import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.state.gui.GuiTextRenderState;
import net.minecraft.util.FormattedCharSequence;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(GuiTextRenderState.class)
public interface GuiTextRenderStateAccessor {
    @Accessor("font") Font isomorph$font();
    @Accessor("text") FormattedCharSequence isomorph$text();
    @Accessor("x") int isomorph$x();
    @Accessor("y") int isomorph$y();
    @Accessor("color") int isomorph$color();
    @Accessor("backgroundColor") int isomorph$backgroundColor();
    @Accessor("dropShadow") boolean isomorph$dropShadow();
    @Accessor("includeEmpty") boolean isomorph$includeEmpty();
}
