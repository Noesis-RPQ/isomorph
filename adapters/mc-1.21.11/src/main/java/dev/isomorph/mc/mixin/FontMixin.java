package dev.isomorph.mc.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.isomorph.core.l1.AsciiWidthTable;
import dev.isomorph.mc.IsomorphAsciiGlyphSource;
import dev.isomorph.mc.IsomorphAsciiSeqWidth;
import dev.isomorph.mc.IsomorphClient;
import dev.isomorph.mc.IsomorphGlyphVertexCache;
import dev.isomorph.mc.IsomorphGuiTextCache;
import net.minecraft.client.StringSplitter;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GlyphSource;
import net.minecraft.client.gui.font.TextRenderable;
import net.minecraft.client.gui.font.glyphs.BakedGlyph;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Font.class)
public abstract class FontMixin {
    @Unique private static final BatchGlyphVisitor ISOMORPH_BATCH_VISITOR = new BatchGlyphVisitor();
    @Unique private GlyphSource isomorph$defaultSource;
    @Unique private int isomorph$defaultSourceEpoch = Integer.MIN_VALUE;

    @Shadow
    private GlyphSource getGlyphSource(FontDescription fontDescription) {
        throw new AssertionError();
    }

    @Unique
    private GlyphSource isomorph$defaultGlyphSource() {
        int ep = IsomorphClient.fontReloadEpoch;
        GlyphSource src = this.isomorph$defaultSource;
        if (src == null || this.isomorph$defaultSourceEpoch != ep) {
            src = this.getGlyphSource(FontDescription.DEFAULT);
            this.isomorph$defaultSource = src;
            this.isomorph$defaultSourceEpoch = ep;
        }
        return src;
    }

    @WrapMethod(method = "width(Ljava/lang/String;)I")
    private int isomorph$fastAsciiStringWidth(String str, Operation<Integer> original) {
        if (IsomorphClient.enabled && str != null && !str.isEmpty()) {
            GlyphSource src = isomorph$defaultGlyphSource();
            if (src instanceof IsomorphAsciiGlyphSource fast) {
                float w = fast.isomorph$widthTable().sumAsciiWidth(str);
                if (!Float.isNaN(w)) {
                    if (IsomorphClient.STATS) IsomorphClient.fontAsciiHits += str.length();
                    return Mth.ceil(w);
                }
            }
        }
        return original.call(str);
    }

    @WrapMethod(method = "width(Lnet/minecraft/util/FormattedCharSequence;)I")
    private int isomorph$fastAsciiSeqWidth(FormattedCharSequence seq, Operation<Integer> original) {
        if (IsomorphClient.enabled) {
            if (seq == FormattedCharSequence.EMPTY) {
                return 0;
            }
            if (seq != null) {
                GlyphSource src = isomorph$defaultGlyphSource();
                if (src instanceof IsomorphAsciiGlyphSource fast) {
                    float w = IsomorphAsciiSeqWidth.sumAsciiWidth(seq, fast.isomorph$widthTable());
                    if (!Float.isNaN(w)) {
                        return Mth.ceil(w);
                    }
                }
            }
        }
        return original.call(seq);
    }

    @WrapOperation(
            method = "<init>",
            at = @At(value = "NEW",
                    target = "(Lnet/minecraft/client/StringSplitter$WidthProvider;)Lnet/minecraft/client/StringSplitter;"))
    private StringSplitter isomorph$wrapSplitterWidthProvider(
            StringSplitter.WidthProvider orig, Operation<StringSplitter> original) {
        return original.call((StringSplitter.WidthProvider) (codePoint, style) -> {
            if (IsomorphClient.enabled && (codePoint & ~127) == 0 && style.getFont() == FontDescription.DEFAULT) {
                GlyphSource src = isomorph$defaultGlyphSource();
                if (src instanceof IsomorphAsciiGlyphSource fast) {
                    AsciiWidthTable tbl = fast.isomorph$widthTable();
                    boolean bold = style.isBold();
                    float w = tbl.get(codePoint, bold);
                    if (!Float.isNaN(w)) {
                        if (IsomorphClient.STATS) IsomorphClient.fontAsciiHits++;
                        return w;
                    }
                    float computed = orig.getWidth(codePoint, style);
                    tbl.put(codePoint, bold, computed);
                    if (IsomorphClient.STATS) IsomorphClient.fontAsciiMisses++;
                    return computed;
                }
            }
            return orig.getWidth(codePoint, style);
        });
    }

    @WrapMethod(
            method = "drawInBatch(Lnet/minecraft/util/FormattedCharSequence;FFIZLorg/joml/Matrix4f;Lnet/minecraft/client/renderer/MultiBufferSource;Lnet/minecraft/client/gui/Font$DisplayMode;II)V")
    private void isomorph$cachedDrawInBatch(
            FormattedCharSequence text, float x, float y, int color, boolean dropShadow,
            Matrix4f pose, MultiBufferSource bufferSource, Font.DisplayMode displayMode,
            int backgroundColor, int packedLight,
            Operation<Void> original) {
        if (!IsomorphClient.enabled || Thread.currentThread() != IsomorphClient.renderThread
                || ((Object) this).getClass() != Font.class) {
            original.call(text, x, y, color, dropShadow, pose, bufferSource, displayMode, backgroundColor, packedLight);
            return;
        }
        Font self = (Font) (Object) this;
        if (!IsomorphGuiTextCache.lookupOrPrepare(
                self, text, x, y, color, backgroundColor, dropShadow, false)) {
            original.call(text, x, y, color, dropShadow, pose, bufferSource, displayMode, backgroundColor, packedLight);
            return;
        }
        Font.PreparedText prepared = IsomorphGuiTextCache.RESULT.prepared;
        IsomorphGlyphVertexCache.renderCachedOrCapture(
                prepared, IsomorphGuiTextCache.RESULT.token, pose, bufferSource, displayMode, packedLight);
    }

    @WrapOperation(
            method = "getGlyph",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/gui/GlyphSource;getGlyph(I)Lnet/minecraft/client/gui/font/glyphs/BakedGlyph;"))
    private BakedGlyph isomorph$fastAsciiGlyph(
            GlyphSource source, int codePoint, Operation<BakedGlyph> original) {
        if (IsomorphClient.enabled && (codePoint & ~127) == 0 && source instanceof IsomorphAsciiGlyphSource fast) {
            BakedGlyph cached = fast.isomorph$getAscii(codePoint);
            if (cached != null) {
                IsomorphClient.fontAsciiHits++;
                return cached;
            }
            BakedGlyph glyph = original.call(source, codePoint);
            if (glyph != null) {
                fast.isomorph$putAscii(codePoint, glyph);
                IsomorphClient.fontAsciiMisses++;
            }
            return glyph;
        }
        return original.call(source, codePoint);
    }

    @Unique
    private static final class BatchGlyphVisitor implements Font.GlyphVisitor {
        private MultiBufferSource bufferSource;
        private Matrix4f pose;
        private Font.DisplayMode displayMode;
        private int packedLight;
        private RenderType lastRenderType;
        private VertexConsumer lastConsumer;

        void bind(MultiBufferSource src, Matrix4f m, Font.DisplayMode mode, int light) {
            this.bufferSource = src;
            this.pose = m;
            this.displayMode = mode;
            this.packedLight = light;
            this.lastRenderType = null;
            this.lastConsumer = null;
        }

        void unbind() {
            this.bufferSource = null;
            this.pose = null;
            this.displayMode = null;
            this.lastRenderType = null;
            this.lastConsumer = null;
        }

        @Override
        public void acceptGlyph(TextRenderable.Styled glyph) {
            render(glyph);
        }

        @Override
        public void acceptEffect(TextRenderable effect) {
            render(effect);
        }

        private void render(TextRenderable r) {
            RenderType rt = r.renderType(this.displayMode);
            VertexConsumer vc = (rt == this.lastRenderType) ? this.lastConsumer : null;
            if (vc == null) {
                vc = this.bufferSource.getBuffer(rt);
                this.lastRenderType = rt;
                this.lastConsumer = vc;
            }
            r.render(this.pose, vc, this.packedLight, false);
        }
    }
}
