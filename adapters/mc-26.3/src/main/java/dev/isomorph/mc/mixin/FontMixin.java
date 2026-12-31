package dev.isomorph.mc.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.isomorph.core.l1.AsciiWidthTable;
import dev.isomorph.mc.IsomorphAsciiGlyphSource;
import dev.isomorph.mc.IsomorphAsciiSeqWidth;
import dev.isomorph.mc.IsomorphClient;
import dev.isomorph.mc.IsomorphGuiTextCache;
import net.minecraft.client.StringSplitter;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GlyphSource;
import net.minecraft.client.gui.font.glyphs.BakedGlyph;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Font.class)
public abstract class FontMixin {
    @Unique private GlyphSource isomorph$defaultSource;
    @Unique private int isomorph$defaultSourceEpoch = Integer.MIN_VALUE;

    @Shadow
    private GlyphSource getGlyphSource(FontDescription fontLocation) {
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
            method = "prepareText(Lnet/minecraft/util/FormattedCharSequence;FFIZZI)Lnet/minecraft/client/gui/Font$PreparedText;")
    private Font.PreparedText isomorph$cachePreparedText(
            FormattedCharSequence text,
            float x,
            float y,
            int color,
            boolean dropShadow,
            boolean includeEmpty,
            int backgroundColor,
            Operation<Font.PreparedText> original) {
        if (!IsomorphClient.enabled) {
            return original.call(text, x, y, color, dropShadow, includeEmpty, backgroundColor);
        }
        if (IsomorphGuiTextCache.lookupOrPrepare(
                (Font) (Object) this, text, x, y, color, dropShadow, includeEmpty, backgroundColor)) {
            return IsomorphGuiTextCache.result().prepared;
        }
        return original.call(text, x, y, color, dropShadow, includeEmpty, backgroundColor);
    }

    @WrapOperation(
            method = "getGlyph(ILnet/minecraft/network/chat/Style;)Lnet/minecraft/client/gui/font/glyphs/BakedGlyph;",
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
}
