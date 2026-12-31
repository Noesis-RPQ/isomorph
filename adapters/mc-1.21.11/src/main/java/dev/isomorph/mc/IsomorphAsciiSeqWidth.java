package dev.isomorph.mc;

import dev.isomorph.core.l1.AsciiWidthTable;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.FormattedCharSink;

public final class IsomorphAsciiSeqWidth {
    private static final Sink SINK = new Sink();

    private IsomorphAsciiSeqWidth() {}

    public static float sumAsciiWidth(FormattedCharSequence seq, AsciiWidthTable table) {
        if (Thread.currentThread() != IsomorphClient.renderThread) {
            return Float.NaN;
        }
        Sink s = SINK;
        if (s.inUse) {
            return Float.NaN;
        }
        s.inUse = true;
        s.table = table;
        s.width = 0.0f;
        s.count = 0;
        s.ok = true;
        try {
            seq.accept(s);
            if (!s.ok) {
                return Float.NaN;
            }
            if (IsomorphClient.STATS) {
                IsomorphClient.fontAsciiHits += s.count;
            }
            return s.width;
        } finally {
            s.table = null;
            s.inUse = false;
        }
    }

    private static final class Sink implements FormattedCharSink {
        boolean inUse;
        AsciiWidthTable table;
        float width;
        int count;
        boolean ok;

        @Override
        public boolean accept(int position, Style style, int codePoint) {
            if ((codePoint & ~127) != 0 || style.getFont() != FontDescription.DEFAULT) {
                this.ok = false;
                return false;
            }
            float w = this.table.get(codePoint, style.isBold());
            if (Float.isNaN(w)) {
                this.ok = false;
                return false;
            }
            this.width += w;
            this.count++;
            return true;
        }
    }
}
