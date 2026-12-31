package dev.isomorph.mc.mixin;

import dev.isomorph.mc.IsomorphModules;
import java.util.List;
import java.util.Set;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

public final class IsomorphMixinPlugin implements IMixinConfigPlugin {
    private static final String PREFIX = "dev.isomorph.mc.mixin.";

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (!mixinClassName.startsWith(PREFIX)) {
            return true;
        }
        String name = mixinClassName.substring(PREFIX.length());
        return switch (name) {
            case "VanillaLevelRendererMixin" -> !IsomorphModules.REPLACED;
            case "SimpleBitStorageMixin" -> IsomorphModules.BITSTORAGE;
            case "FormattedBidiReorderMixin", "FontMixin",
                    "FontSetMixin", "FontSetSourceMixin" -> IsomorphModules.TEXT;
            case "BlitRenderStateMixin", "ColoredRectangleRenderStateMixin",
                    "GuiRenderStateAccessor", "GuiRenderStateMixin", "GuiRenderStateNodeMixin",
                    "GuiTextRenderStateAccessor",
                    "GuiTextRenderStateMixin", "GlyphRenderStateMixin", "BakedSheetGlyphMixin",
                    "GuiRendererMixin" -> IsomorphModules.GUI;
            case "ModelMixin", "ModelPartCubeMixin", "ModelPartRenderMixin",
                    "ModelFeatureRendererMixin",
                    "EntityExtractionScopeMixin", "EntityTypeMixin",
                    "EntityRenderDispatcherMixin", "AttributeMapMixin",
                    "ScoreboardMixin", "EntityRendererPoolMixin",
                    "BlockEntityRenderDispatcherMixin", "SubmitNodeCollectionMixin" -> IsomorphModules.ENTITIES;
            case "TextFeatureRendererMixin", "SignTextMixin", "AbstractSignRendererMixin",
                    "SimpleFeatureRenderPhaseMixin",
                    "FeatureRenderDispatcherMixin", "SubmitNodeStorageMixin" ->
                    IsomorphModules.ENTITIES || IsomorphModules.TEXT;
            case "ParticleMoveMixin", "SingleQuadParticleMixin",
                    "ParticleGroupMixin", "QuadParticleGroupMixin",
                    "QuadParticleStorageMixin", "QuadParticleRenderStateMixin" -> IsomorphModules.PARTICLES;
            case "ParticleLightMixin", "LightmapMixin" -> IsomorphModules.LIGHT;
            default -> true;
        };
    }

    @Override public void onLoad(String mixinPackage) {}
    @Override public String getRefMapperConfig() { return null; }
    @Override public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {}
    @Override public List<String> getMixins() { return null; }
    @Override public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}
    @Override public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}
}
