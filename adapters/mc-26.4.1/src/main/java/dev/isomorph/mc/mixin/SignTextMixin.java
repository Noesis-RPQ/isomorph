package dev.isomorph.mc.mixin;

import dev.isomorph.mc.IsomorphSignTextAccess;
import net.minecraft.client.gui.Font;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.level.block.entity.SignText;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

@Mixin(SignText.class)
public final class SignTextMixin implements IsomorphSignTextAccess {
    @Shadow private FormattedCharSequence[] renderMessages;
    @Shadow private boolean renderMessagedFiltered;

    @Unique private FormattedCharSequence[] isomorph$metricLines;
    @Unique private Font isomorph$metricFont;
    @Unique private int isomorph$metricEpoch = Integer.MIN_VALUE;
    @Unique private int isomorph$signRegEpoch = Integer.MIN_VALUE;
    @Unique private int isomorph$nonEmptyMask;
    @Unique private float[] isomorph$halfNegWidths;

    @Override
    public FormattedCharSequence[] isomorph$cachedRenderMessages(boolean filtered) {
        FormattedCharSequence[] msgs = this.renderMessages;
        if (msgs != null && this.renderMessagedFiltered == filtered) {
            return msgs;
        }
        return null;
    }

    @Override
    public int isomorph$ensureLineMetrics(Font font, int fontEpoch, FormattedCharSequence[] lines) {
        int regEpoch = dev.isomorph.mc.IsomorphGuiTextCache.signRegEpoch();
        if (this.isomorph$metricLines == lines
                && this.isomorph$metricFont == font
                && this.isomorph$metricEpoch == fontEpoch) {
            if (this.isomorph$signRegEpoch != regEpoch) {
                int mask = this.isomorph$nonEmptyMask;
                int len = lines.length;
                for (int i = 0; i < len; i++) {
                    if ((mask & (1 << i)) != 0) {
                        dev.isomorph.mc.IsomorphGuiTextCache.registerImmutableSignLine(lines[i]);
                    }
                }
                this.isomorph$signRegEpoch = regEpoch;
            }
            return this.isomorph$nonEmptyMask;
        }
        int len = lines.length;
        float[] widths = this.isomorph$halfNegWidths;
        if (widths == null || widths.length < len) {
            widths = new float[len];
            this.isomorph$halfNegWidths = widths;
        }
        int mask = 0;
        for (int i = 0; i < len; i++) {
            FormattedCharSequence line = lines[i];
            if (line != null && line != FormattedCharSequence.EMPTY) {
                mask |= (1 << i);
                widths[i] = (float) (-font.width(line) / 2);
                dev.isomorph.mc.IsomorphGuiTextCache.registerImmutableSignLine(line);
            } else {
                widths[i] = 0.0f;
            }
        }
        this.isomorph$nonEmptyMask = mask;
        this.isomorph$metricLines = lines;
        this.isomorph$metricFont = font;
        this.isomorph$metricEpoch = fontEpoch;
        this.isomorph$signRegEpoch = regEpoch;
        return mask;
    }

    @Override
    public float[] isomorph$halfNegWidths() {
        return this.isomorph$halfNegWidths;
    }
}
