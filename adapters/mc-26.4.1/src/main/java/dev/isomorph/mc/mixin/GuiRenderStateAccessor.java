package dev.isomorph.mc.mixin;

import java.util.List;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(GuiRenderState.class)
public interface GuiRenderStateAccessor {
    @Accessor("strata") List<?> isomorph$strata();
    @Accessor("firstStratumAfterBlur") int isomorph$firstStratumAfterBlur();
}
