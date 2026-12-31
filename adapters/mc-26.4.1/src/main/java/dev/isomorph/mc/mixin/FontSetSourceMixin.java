package dev.isomorph.mc.mixin;

import dev.isomorph.core.l1.AsciiWidthTable;
import dev.isomorph.mc.IsomorphAsciiGlyphSource;
import dev.isomorph.mc.IsomorphClient;
import net.minecraft.client.gui.font.glyphs.BakedGlyph;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(targets = "net.minecraft.client.gui.font.FontSet$Source")
public final class FontSetSourceMixin implements IsomorphAsciiGlyphSource {
    @Unique private BakedGlyph[] isomorph$ascii;
    @Unique private int isomorph$epoch;
    @Unique private AsciiWidthTable isomorph$widths;
    @Unique private int isomorph$widthEpoch;

    @Override
    public BakedGlyph isomorph$getAscii(int codePoint) {
        int ep = IsomorphClient.fontReloadEpoch;
        BakedGlyph[] table = this.isomorph$ascii;
        if (table != null && this.isomorph$epoch == ep) {
            return table[codePoint];
        }
        return null;
    }

    @Override
    public void isomorph$putAscii(int codePoint, BakedGlyph glyph) {
        int ep = IsomorphClient.fontReloadEpoch;
        BakedGlyph[] table = this.isomorph$ascii;
        if (table == null || this.isomorph$epoch != ep) {
            table = new BakedGlyph[128];
            this.isomorph$ascii = table;
            this.isomorph$epoch = ep;
        }
        table[codePoint] = glyph;
    }

    @Override
    public AsciiWidthTable isomorph$widthTable() {
        int ep = IsomorphClient.fontReloadEpoch;
        AsciiWidthTable t = this.isomorph$widths;
        if (t == null) {
            t = new AsciiWidthTable();
            this.isomorph$widths = t;
            this.isomorph$widthEpoch = ep;
        } else if (this.isomorph$widthEpoch != ep) {
            t.clear();
            this.isomorph$widthEpoch = ep;
        }
        return t;
    }
}
