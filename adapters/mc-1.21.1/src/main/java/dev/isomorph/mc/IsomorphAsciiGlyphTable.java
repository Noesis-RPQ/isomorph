package dev.isomorph.mc;

import com.mojang.blaze3d.font.GlyphInfo;
import dev.isomorph.mc.mixin.BakedGlyphAccessor;
import java.util.Arrays;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.font.FontSet;
import net.minecraft.client.gui.font.glyphs.BakedGlyph;
import net.minecraft.client.gui.font.glyphs.EmptyGlyph;
import net.minecraft.client.renderer.RenderType;

public final class IsomorphAsciiGlyphTable {
    public static final byte UNSET = 0;
    public static final byte VISIBLE = 1;
    public static final byte EMPTY = 2;

    public final byte[] state = new byte[128];
    public final float[] advance = new float[128];
    public final float[] shadowOff = new float[128];
    public final float[] left = new float[128];
    public final float[] right = new float[128];
    public final float[] up = new float[128];
    public final float[] down = new float[128];
    public final float[] u0 = new float[128];
    public final float[] v0 = new float[128];
    public final float[] u1 = new float[128];
    public final float[] v1 = new float[128];
    public final RenderType[] rtNormal = new RenderType[128];
    public final RenderType[] rtSeeThrough = new RenderType[128];
    public final RenderType[] rtPolyOffset = new RenderType[128];

    public byte populate(int c, FontSet fontSet, boolean filterFishy) {
        GlyphInfo info = fontSet.getGlyphInfo(c, filterFishy);
        BakedGlyph glyph = fontSet.getGlyph(c);
        this.advance[c] = info.getAdvance(false);
        this.shadowOff[c] = info.getShadowOffset();
        if (glyph instanceof EmptyGlyph) {
            this.state[c] = EMPTY;
            return EMPTY;
        }
        BakedGlyphAccessor acc = (BakedGlyphAccessor) glyph;
        this.left[c] = acc.isomorph$left();
        this.right[c] = acc.isomorph$right();
        this.up[c] = acc.isomorph$up();
        this.down[c] = acc.isomorph$down();
        this.u0[c] = acc.isomorph$u0();
        this.v0[c] = acc.isomorph$v0();
        this.u1[c] = acc.isomorph$u1();
        this.v1[c] = acc.isomorph$v1();
        this.rtNormal[c] = glyph.renderType(Font.DisplayMode.NORMAL);
        this.rtSeeThrough[c] = glyph.renderType(Font.DisplayMode.SEE_THROUGH);
        this.rtPolyOffset[c] = glyph.renderType(Font.DisplayMode.POLYGON_OFFSET);
        this.state[c] = VISIBLE;
        return VISIBLE;
    }

    public RenderType[] renderTypes(Font.DisplayMode mode) {
        return switch (mode) {
            case NORMAL -> this.rtNormal;
            case SEE_THROUGH -> this.rtSeeThrough;
            case POLYGON_OFFSET -> this.rtPolyOffset;
        };
    }

    public void clear() {
        Arrays.fill(this.state, UNSET);
        Arrays.fill(this.rtNormal, null);
        Arrays.fill(this.rtSeeThrough, null);
        Arrays.fill(this.rtPolyOffset, null);
    }
}
