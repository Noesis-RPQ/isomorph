package dev.isomorph.mc.mixin;

import com.mojang.blaze3d.font.GlyphInfo;
import dev.isomorph.core.l1.AsciiWidthTable;
import dev.isomorph.mc.IsomorphAsciiFontSet;
import dev.isomorph.mc.IsomorphAsciiGlyphTable;
import dev.isomorph.mc.IsomorphClient;
import java.util.Set;
import net.minecraft.client.gui.font.FontOption;
import net.minecraft.client.gui.font.FontSet;
import net.minecraft.client.gui.font.glyphs.BakedGlyph;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(FontSet.class)
public final class FontSetMixin implements IsomorphAsciiFontSet {
    @Unique private BakedGlyph[] isomorph$asciiGlyphs;
    @Unique private GlyphInfo[] isomorph$asciiInfoAny;
    @Unique private GlyphInfo[] isomorph$asciiInfoNonFishy;
    @Unique private AsciiWidthTable isomorph$widthAny;
    @Unique private AsciiWidthTable isomorph$widthNonFishy;
    @Unique private IsomorphAsciiGlyphTable isomorph$glyphAny;
    @Unique private IsomorphAsciiGlyphTable isomorph$glyphNonFishy;

    @Inject(method = "resetTextures", at = @At("HEAD"))
    private void isomorph$onResetTextures(CallbackInfo ci) {
        this.isomorph$asciiGlyphs = null;
        this.isomorph$asciiInfoAny = null;
        this.isomorph$asciiInfoNonFishy = null;
        if (this.isomorph$widthAny != null) this.isomorph$widthAny.clear();
        if (this.isomorph$widthNonFishy != null) this.isomorph$widthNonFishy.clear();
        if (this.isomorph$glyphAny != null) this.isomorph$glyphAny.clear();
        if (this.isomorph$glyphNonFishy != null) this.isomorph$glyphNonFishy.clear();
        IsomorphClient.fontReloadEpoch++;
    }

    @Inject(method = "reload(Ljava/util/Set;)V", at = @At("HEAD"))
    private void isomorph$onReloadOptions(Set<FontOption> activeOptions, CallbackInfo ci) {
        this.isomorph$asciiGlyphs = null;
        this.isomorph$asciiInfoAny = null;
        this.isomorph$asciiInfoNonFishy = null;
        if (this.isomorph$widthAny != null) this.isomorph$widthAny.clear();
        if (this.isomorph$widthNonFishy != null) this.isomorph$widthNonFishy.clear();
        if (this.isomorph$glyphAny != null) this.isomorph$glyphAny.clear();
        if (this.isomorph$glyphNonFishy != null) this.isomorph$glyphNonFishy.clear();
        IsomorphClient.fontReloadEpoch++;
    }

    @Inject(method = "close", at = @At("HEAD"))
    private void isomorph$onClose(CallbackInfo ci) {
        this.isomorph$asciiGlyphs = null;
        this.isomorph$asciiInfoAny = null;
        this.isomorph$asciiInfoNonFishy = null;
        if (this.isomorph$widthAny != null) this.isomorph$widthAny.clear();
        if (this.isomorph$widthNonFishy != null) this.isomorph$widthNonFishy.clear();
        if (this.isomorph$glyphAny != null) this.isomorph$glyphAny.clear();
        if (this.isomorph$glyphNonFishy != null) this.isomorph$glyphNonFishy.clear();
        IsomorphClient.fontReloadEpoch++;
    }

    @Override
    public BakedGlyph isomorph$getAsciiGlyph(int codePoint) {
        BakedGlyph[] table = this.isomorph$asciiGlyphs;
        return table != null ? table[codePoint] : null;
    }

    @Override
    public void isomorph$putAsciiGlyph(int codePoint, BakedGlyph glyph) {
        BakedGlyph[] table = this.isomorph$asciiGlyphs;
        if (table == null) {
            table = new BakedGlyph[128];
            this.isomorph$asciiGlyphs = table;
        }
        table[codePoint] = glyph;
    }

    @Override
    public GlyphInfo isomorph$getAsciiInfo(int codePoint, boolean nonFishy) {
        GlyphInfo[] table = nonFishy ? this.isomorph$asciiInfoNonFishy : this.isomorph$asciiInfoAny;
        return table != null ? table[codePoint] : null;
    }

    @Override
    public void isomorph$putAsciiInfo(int codePoint, boolean nonFishy, GlyphInfo info) {
        GlyphInfo[] table = nonFishy ? this.isomorph$asciiInfoNonFishy : this.isomorph$asciiInfoAny;
        if (table == null) {
            table = new GlyphInfo[128];
            if (nonFishy) {
                this.isomorph$asciiInfoNonFishy = table;
            } else {
                this.isomorph$asciiInfoAny = table;
            }
        }
        table[codePoint] = info;
    }

    @Override
    public AsciiWidthTable isomorph$widthTable(boolean nonFishy) {
        AsciiWidthTable t = nonFishy ? this.isomorph$widthNonFishy : this.isomorph$widthAny;
        if (t == null) {
            t = new AsciiWidthTable();
            if (nonFishy) {
                this.isomorph$widthNonFishy = t;
            } else {
                this.isomorph$widthAny = t;
            }
        }
        return t;
    }

    @Override
    public IsomorphAsciiGlyphTable isomorph$glyphTable(boolean nonFishy) {
        IsomorphAsciiGlyphTable t = nonFishy ? this.isomorph$glyphNonFishy : this.isomorph$glyphAny;
        if (t == null) {
            t = new IsomorphAsciiGlyphTable();
            if (nonFishy) {
                this.isomorph$glyphNonFishy = t;
            } else {
                this.isomorph$glyphAny = t;
            }
        }
        return t;
    }
}
