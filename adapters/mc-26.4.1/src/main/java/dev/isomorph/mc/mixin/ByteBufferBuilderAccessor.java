package dev.isomorph.mc.mixin;

import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ByteBufferBuilder.class)
public interface ByteBufferBuilderAccessor {
    @Accessor("pointer")
    long isomorph$pointer();

    @Accessor("capacity")
    long isomorph$capacity();

    @Accessor("writeOffset")
    long isomorph$writeOffset();

    @Accessor("nextResultOffset")
    long isomorph$nextResultOffset();
}
