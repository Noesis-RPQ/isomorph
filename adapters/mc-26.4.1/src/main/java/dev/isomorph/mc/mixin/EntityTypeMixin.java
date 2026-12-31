package dev.isomorph.mc.mixin;

import dev.isomorph.mc.IsomorphEntityTypeCache;
import net.minecraft.world.entity.EntityType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(EntityType.class)
public final class EntityTypeMixin implements IsomorphEntityTypeCache {
    @Unique private Object isomorph$cachedMap;
    @Unique private Object isomorph$cachedRenderer;

    @Override
    public Object isomorph$cachedRendererMap() {
        return this.isomorph$cachedMap;
    }

    @Override
    public Object isomorph$cachedRenderer() {
        return this.isomorph$cachedRenderer;
    }

    @Override
    public void isomorph$setCachedRenderer(Object map, Object renderer) {
        this.isomorph$cachedMap = map;
        this.isomorph$cachedRenderer = renderer;
    }
}
