package dev.isomorph.mc;

import net.minecraft.client.gui.Font;
import net.minecraft.util.FormattedCharSequence;

public interface IsomorphSignTextAccess {
    FormattedCharSequence[] isomorph$cachedRenderMessages(boolean filtered);

    int isomorph$ensureLineMetrics(Font font, int fontEpoch, FormattedCharSequence[] lines);

    float[] isomorph$halfNegWidths();
}
