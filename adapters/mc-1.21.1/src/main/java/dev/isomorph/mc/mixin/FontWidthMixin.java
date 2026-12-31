package dev.isomorph.mc.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.isomorph.core.l1.AsciiWidthTable;
import dev.isomorph.mc.IsomorphAsciiFontSet;
import dev.isomorph.mc.IsomorphAsciiSeqWidth;
import dev.isomorph.mc.IsomorphClient;
import net.minecraft.client.StringSplitter;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.font.FontSet;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Font.class)
public abstract class FontWidthMixin {
    @Shadow @Final boolean filterFishyGlyphs;
    @Unique private FontSet isomorph$defaultFontSet;
    @Unique private int isomorph$defaultFontEpoch = Integer.MIN_VALUE;

    @Shadow
    abstract FontSet getFontSet(ResourceLocation location);

    @Unique
    private FontSet isomorph$defaultFontSet() {
        int ep = IsomorphClient.fontReloadEpoch;
        FontSet fs = this.isomorph$defaultFontSet;
        if (fs == null || this.isomorph$defaultFontEpoch != ep) {
            fs = this.getFontSet(Style.DEFAULT_FONT);
            this.isomorph$defaultFontSet = fs;
            this.isomorph$defaultFontEpoch = ep;
        }
        return fs;
    }

    @WrapMethod(method = "width(Ljava/lang/String;)I")
    private int isomorph$fastAsciiStringWidth(String str, Operation<Integer> original) {
        if (IsomorphClient.enabled && str != null && !str.isEmpty()) {
            FontSet fs = isomorph$defaultFontSet();
            if (fs instanceof IsomorphAsciiFontSet fast) {
                float w = fast.isomorph$widthTable(this.filterFishyGlyphs).sumAsciiWidth(str);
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
                FontSet fs = isomorph$defaultFontSet();
                if (fs instanceof IsomorphAsciiFontSet fast) {
                    float w = IsomorphAsciiSeqWidth.sumAsciiWidth(seq, fast.isomorph$widthTable(this.filterFishyGlyphs));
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
            if (IsomorphClient.enabled && (codePoint & ~127) == 0 && Style.DEFAULT_FONT.equals(style.getFont())) {
                FontSet fs = isomorph$defaultFontSet();
                if (fs instanceof IsomorphAsciiFontSet fast) {
                    AsciiWidthTable tbl = fast.isomorph$widthTable(this.filterFishyGlyphs);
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
}
