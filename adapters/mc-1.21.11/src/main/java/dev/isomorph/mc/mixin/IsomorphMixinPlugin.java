package dev.isomorph.mc.mixin;

import dev.isomorph.mc.IsomorphModules;
import java.util.List;
import java.util.Set;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

public final class IsomorphMixinPlugin implements IMixinConfigPlugin {
    private static final Logger LOG = LoggerFactory.getLogger("Isomorph");

    @Override
    public void onLoad(String mixinPackage) {}

    @Override
    public String getRefMapperConfig() { return null; }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        String name = mixinClassName.substring(mixinClassName.lastIndexOf('.') + 1);
        return switch (name) {
            case "VanillaLevelRendererMixin" -> !IsomorphModules.REPLACED;
            case "BlitRenderStateMixin", "ColoredRectangleRenderStateMixin", "GuiRendererMixin",
                    "GuiRenderStateMixin", "GuiRenderStateNodeMixin",
                    "GuiTextRenderStateMixin", "GlyphRenderStateMixin" -> IsomorphModules.GUI;
            case "FontMixin", "BakedSheetGlyphMixin" -> IsomorphModules.GUI || IsomorphModules.ENTITIES;
            case "ChestRendererMixin", "SignTextMixin", "SignRendererMixin" -> IsomorphModules.ENTITIES;
            case "PoseAccessor", "SpriteCoordinateExpanderAccessor", "ModelFeatureRendererMixin",
                    "ItemStackRenderStateMixin", "ModelMixin", "ModelPartRenderMixin", "ModelPartCubeMixin", "SubmitNodeCollectionMixin",
                    "EntityRenderDispatcherMixin", "EntityDispatcherLookupMixin", "EntityTypeMixin",
                    "AttributeMapMixin", "ScoreboardMixin", "EntityExtractionScopeMixin", "VertexConsumerPutBulkMixin",
                    "BlockEntityRenderDispatcherMixin" -> IsomorphModules.ENTITIES;
            case "ByteBufferBuilderAccessor", "BufferBuilderMixin" -> IsomorphModules.ENTITIES || IsomorphModules.GUI;
            case "ParticlePosAccessor", "SingleQuadParticleMixin", "ParticleGroupMixin", "QuadParticleGroupMixin",
                    "QuadParticleStorageMixin", "QuadParticleRenderStateMixin", "ParticleMoveMixin" -> IsomorphModules.PARTICLES;
            case "ParticleLightMixin" -> IsomorphModules.LIGHT && IsomorphModules.PARTICLES;
            case "SimpleBitStorageMixin" -> IsomorphModules.BITSTORAGE;
            case "FormattedBidiReorderMixin", "FontSetMixin", "FontSetSourceMixin" -> IsomorphModules.TEXT;
            case "BlazeGlBufferAccessor", "BlazeRenderPassMixin", "BlazeCommandEncoderMixin" -> IsomorphModules.BLAZE3D;
            default -> true;
        };
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {}

    @Override
    public List<String> getMixins() { return null; }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}

    @Override
    public void postApply(String targetClassName, ClassNode target, String mixinClassName, IMixinInfo info) {

        for (var method : info.getClassNode(0).methods) {
            if (method.visibleAnnotations == null || !method.name.startsWith("isomorph$")) continue;
            for (var annotation : method.visibleAnnotations) {
                if (!annotation.desc.equals("Lorg/spongepowered/asm/mixin/injection/Inject;")) continue;
                if (!linked(target, method.name)) {
                    LOG.warn("ISOMORPH_HOOK_SKIPPED {}.{} on {}", mixinClassName, method.name, targetClassName);
                }
            }
        }
    }

    private static boolean linked(ClassNode target, String handler) {
        for (var method : target.methods) {
            for (var instruction : method.instructions) {
                if (instruction instanceof MethodInsnNode call && call.owner.equals(target.name)
                        && call.name.endsWith(handler)) return true;
            }
        }
        return false;
    }
}
