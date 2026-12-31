package dev.isomorph.mc.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.isomorph.mc.IsomorphClient;
import dev.isomorph.mc.IsomorphModules;
import dev.isomorph.mc.IsomorphPhaseArenaAccess;
import it.unimi.dsi.fastutil.ints.Int2ObjectAVLTreeMap;
import net.minecraft.client.gui.Font;
import net.minecraft.client.model.Model;
import net.minecraft.client.renderer.SubmitNodeCollection;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.feature.phase.SimpleFeatureRenderPhase;
import net.minecraft.client.renderer.feature.phase.TranslucentFeatureRenderPhase;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.UvMapping;
import net.minecraft.util.ARGB;
import net.minecraft.util.FormattedCharSequence;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SubmitNodeStorage.class)
public final class SubmitNodeStorageMixin {
    @Shadow @Final private Int2ObjectAVLTreeMap<SubmitNodeCollection> submitsPerOrder;
    @Shadow @Final private TranslucentFeatureRenderPhase seeThrough;
    @Shadow private boolean useImprovedTransparency;

    @Unique private SubmitNodeCollection isomorph$order0;

    @Inject(method = "setUseImprovedTransparency", at = @At("HEAD"))
    private void isomorph$invalidateOrder0OnToggle(boolean improved, CallbackInfo ci) {
        this.isomorph$order0 = null;
    }

    @Inject(method = "drainPhases", at = @At("RETURN"))
    private void isomorph$refreshOrder0AfterDrain(CallbackInfo ci) {
        this.isomorph$order0 = this.submitsPerOrder.get(0);
    }

    @WrapOperation(
            method = {
                "submitShadow",
                "submitNameTag",
                "submitText",
                "submitTextBackground",
                "submitFlame",
                "submitLeash",
                "submitModel",
                "submitCrumblingOverlay",
                "submitMovingBlock",
                "submitBlockModel",
                "submitBreakingBlockModel",
                "submitShapeOutline",
                "submitItem",
                "submitCustomGeometry",
                "submitQuadParticleGroup",
                "submitGizmoPrimitives"
            },
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/SubmitNodeStorage;order(I)Lnet/minecraft/client/renderer/SubmitNodeCollection;"))
    private SubmitNodeCollection isomorph$fastOrder0(
            SubmitNodeStorage self, int order, Operation<SubmitNodeCollection> original) {
        if (IsomorphClient.enabled && order == 0) {
            SubmitNodeCollection c = this.isomorph$order0;
            if (c != null) {
                return c;
            }
            c = this.submitsPerOrder.get(0);
            if (c == null) {
                c = new SubmitNodeCollection(this.useImprovedTransparency, this.seeThrough);
                this.submitsPerOrder.put(0, c);
            }
            this.isomorph$order0 = c;
            return c;
        }
        return original.call(self, order);
    }

    @WrapOperation(
            method = "submitModel",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/SubmitNodeCollection;submitModel(Lnet/minecraft/client/model/Model;Ljava/lang/Object;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/rendertype/RenderType;IIILnet/minecraft/client/renderer/texture/UvMapping;I)V"))
    private <S> void isomorph$arenaSubmitModel(
            SubmitNodeCollection collection,
            Model<? super S> model,
            S state,
            PoseStack poseStack,
            RenderType renderType,
            int lightCoords,
            int overlayCoords,
            int tintedColor,
            UvMapping uvMapping,
            int outlineColor,
            Operation<Void> original) {
        if (IsomorphClient.enabled
                && IsomorphModules.ENTITIES
                && outlineColor == 0
                && !renderType.isOutline()
                && renderType != RenderTypes.waterMask()
                && (renderType.forceSolidModelPhase() || !renderType.hasBlending())) {
            ((IsomorphPhaseArenaAccess) (Object) collection.solid).isomorph$arena().addModel(
                    poseStack.last(), renderType, model, state,
                    lightCoords, overlayCoords, tintedColor, uvMapping);
            return;
        }
        original.call(
                collection, model, state, poseStack, renderType,
                lightCoords, overlayCoords, tintedColor, uvMapping, outlineColor);
    }

    @WrapOperation(
            method = "submitText",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/SubmitNodeCollection;submitText(Lcom/mojang/blaze3d/vertex/PoseStack;FFLnet/minecraft/util/FormattedCharSequence;ZLnet/minecraft/client/gui/Font$DisplayMode;IIII)V"))
    private void isomorph$arenaSubmitText(
            SubmitNodeCollection collection,
            PoseStack poseStack,
            float x,
            float y,
            FormattedCharSequence string,
            boolean dropShadow,
            Font.DisplayMode displayMode,
            int lightCoords,
            int color,
            int backgroundColor,
            int outlineColor,
            Operation<Void> original) {
        if (IsomorphClient.enabled
                && IsomorphModules.TEXT
                && displayMode != Font.DisplayMode.SEE_THROUGH) {
            boolean solid = ARGB.alpha(color) == 255
                    && ARGB.alpha(backgroundColor) == 0
                    && RenderSystem.isRenderingLevel;
            SimpleFeatureRenderPhase target = solid ? collection.solid : collection.texts;
            ((IsomorphPhaseArenaAccess) (Object) target).isomorph$arena().addText(
                    poseStack.last().pose(), x, y, string, dropShadow, displayMode,
                    lightCoords, color, backgroundColor, outlineColor);
            return;
        }
        original.call(
                collection, poseStack, x, y, string, dropShadow, displayMode,
                lightCoords, color, backgroundColor, outlineColor);
    }
}
