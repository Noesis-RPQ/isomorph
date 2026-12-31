package dev.isomorph.mc;

import dev.isomorph.core.l1.AsciiWidthTable;
import net.minecraft.client.gui.font.glyphs.BakedGlyph;

public interface IsomorphAsciiGlyphSource {
    BakedGlyph isomorph$getAscii(int codePoint);
    void isomorph$putAscii(int codePoint, BakedGlyph glyph);
    AsciiWidthTable isomorph$widthTable();
}
