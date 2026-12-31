package dev.isomorph.mc;

import com.mojang.blaze3d.font.GlyphInfo;
import dev.isomorph.core.l1.AsciiWidthTable;
import net.minecraft.client.gui.font.glyphs.BakedGlyph;

public interface IsomorphAsciiFontSet {
    BakedGlyph isomorph$getAsciiGlyph(int codePoint);
    void isomorph$putAsciiGlyph(int codePoint, BakedGlyph glyph);
    GlyphInfo isomorph$getAsciiInfo(int codePoint, boolean nonFishy);
    void isomorph$putAsciiInfo(int codePoint, boolean nonFishy, GlyphInfo info);
    AsciiWidthTable isomorph$widthTable(boolean nonFishy);
    IsomorphAsciiGlyphTable isomorph$glyphTable(boolean nonFishy);
}
