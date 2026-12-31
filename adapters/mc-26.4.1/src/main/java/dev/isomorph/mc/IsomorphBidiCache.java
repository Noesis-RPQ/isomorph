package dev.isomorph.mc;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.isomorph.core.l1.BidiTextCache;
import dev.isomorph.core.l1.LtrTextCheck;
import java.util.Objects;
import java.util.Optional;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.contents.PlainTextContents;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.FormattedCharSink;
import net.minecraft.util.StringDecomposer;
import net.minecraft.util.Unit;

public final class IsomorphBidiCache {
    private static final int CACHE_CAPACITY = 1024;
    private static final int MAX_CACHED_LENGTH = 256;
    private static final int MAX_LTR_RUNS = 32;

    private static final BidiTextCache<FormattedCharSequence> CACHE =
            new BidiTextCache<>(CACHE_CAPACITY, MAX_CACHED_LENGTH);
    private static final MultiRunProbe PROBE = new MultiRunProbe();
    private static boolean probing;
    private static long ltrFastHits;

    private IsomorphBidiCache() {}

    public static FormattedCharSequence reorder(
            FormattedText text, boolean defaultRightToLeft, Operation<FormattedCharSequence> original) {
        if (!IsomorphClient.enabled) {
            return original.call(text, defaultRightToLeft);
        }
        if (text == FormattedText.EMPTY) {
            return FormattedCharSequence.EMPTY;
        }
        if (Thread.currentThread() != IsomorphClient.renderThread || probing) {
            return original.call(text, defaultRightToLeft);
        }

        if (text.getClass() == MutableComponent.class) {
            MutableComponent mc = (MutableComponent) text;
            if (mc.getSiblings().isEmpty()
                    && mc.getContents() instanceof PlainTextContents.LiteralContents lit) {
                String str = lit.text();
                if (str.isEmpty()) {
                    return FormattedCharSequence.EMPTY;
                }
                Style style = mc.getStyle();
                if (style == null) {
                    style = Style.EMPTY;
                }
                boolean cacheable = style == Style.EMPTY
                        || (style.getHoverEvent() == null && style.getClickEvent() == null);
                if (cacheable) {
                    int styleHash = hashStyleZeroAlloc(style);
                    FormattedCharSequence cached = CACHE.get(str, style, styleHash, defaultRightToLeft);
                    if (cached != null) {
                        return cached;
                    }
                    FormattedCharSequence computed;
                    if (!defaultRightToLeft && LtrTextCheck.isStrictlyLtr(str)) {
                        CACHE.recordAsciiFastHit();
                        ltrFastHits++;
                        computed = str.indexOf('\u00A7') < 0
                                ? new CachedLtrSequence(str, style)
                                : new LtrFormattedSingleSequence(str, style);
                    } else {
                        computed = original.call(text, defaultRightToLeft);
                    }
                    CACHE.put(str, style, styleHash, defaultRightToLeft, computed);
                    return computed;
                }
                if (!defaultRightToLeft && LtrTextCheck.isStrictlyLtr(str)) {
                    CACHE.recordAsciiFastHit();
                    ltrFastHits++;
                    return str.indexOf('\u00A7') < 0
                            ? new CachedLtrSequence(str, style)
                            : new LtrFormattedSingleSequence(str, style);
                }
                return original.call(text, defaultRightToLeft);
            }
        }

        probing = true;
        PROBE.reset(defaultRightToLeft);
        try {
            text.visitWithoutResult(PROBE, Style.EMPTY);
        } finally {
            probing = false;
        }
        int count = PROBE.count;
        boolean overflow = PROBE.overflow;
        boolean allLtr = PROBE.allLtr;
        int secMask = PROBE.secMask;

        if (count == 0) {
            PROBE.clearRefs(0);
            return FormattedCharSequence.EMPTY;
        }
        if (overflow) {
            PROBE.clearRefs(count);
            return original.call(text, defaultRightToLeft);
        }
        if (count == 1) {
            String str = PROBE.texts[0];
            Style style = PROBE.styles[0];
            PROBE.clearRefs(1);
            if (str == null) {
                return original.call(text, defaultRightToLeft);
            }
            if (style == null) {
                style = Style.EMPTY;
            }
            boolean cacheable = style == Style.EMPTY
                    || (style.getHoverEvent() == null && style.getClickEvent() == null);
            if (cacheable) {
                int styleHash = hashStyleZeroAlloc(style);
                FormattedCharSequence cached = CACHE.get(str, style, styleHash, defaultRightToLeft);
                if (cached != null) {
                    return cached;
                }
                FormattedCharSequence computed;
                if (!defaultRightToLeft && allLtr) {
                    CACHE.recordAsciiFastHit();
                    ltrFastHits++;
                    computed = (secMask & 1) == 0
                            ? new CachedLtrSequence(str, style)
                            : new LtrFormattedSingleSequence(str, style);
                } else {
                    computed = original.call(text, defaultRightToLeft);
                }
                CACHE.put(str, style, styleHash, defaultRightToLeft, computed);
                return computed;
            }
            if (!defaultRightToLeft && allLtr) {
                CACHE.recordAsciiFastHit();
                ltrFastHits++;
                return (secMask & 1) == 0
                        ? new CachedLtrSequence(str, style)
                        : new LtrFormattedSingleSequence(str, style);
            }
            return original.call(text, defaultRightToLeft);
        }

        if (count == 2) {
            String t0 = PROBE.texts[0], t1 = PROBE.texts[1];
            Style s0 = PROBE.styles[0], s1 = PROBE.styles[1];
            PROBE.clearRefs(2);
            ltrFastHits++;
            return new LtrPairSequence(
                    t0, s0 != null ? s0 : Style.EMPTY, (secMask & 1) != 0,
                    t1, s1 != null ? s1 : Style.EMPTY, (secMask & 2) != 0);
        }
        String[] textsCopy = new String[count];
        Style[] stylesCopy = new Style[count];
        for (int i = 0; i < count; i++) {
            textsCopy[i] = PROBE.texts[i];
            Style s = PROBE.styles[i];
            stylesCopy[i] = s != null ? s : Style.EMPTY;
        }
        PROBE.clearRefs(count);
        ltrFastHits++;
        return new LtrMultiSequence(textsCopy, stylesCopy, secMask);
    }

    private static int hashStyleZeroAlloc(Style s) {
        if (s == Style.EMPTY) {
            return 0;
        }
        int h = Objects.hashCode(s.getColor());
        h = 31 * h + Objects.hashCode(s.getShadowColor());
        h = 31 * h + (s.isBold() ? 1231 : 1237);
        h = 31 * h + (s.isItalic() ? 1231 : 1237);
        h = 31 * h + (s.isUnderlined() ? 1231 : 1237);
        h = 31 * h + (s.isStrikethrough() ? 1231 : 1237);
        h = 31 * h + (s.isObfuscated() ? 1231 : 1237);
        h = 31 * h + Objects.hashCode(s.getInsertion());
        h = 31 * h + Objects.hashCode(s.getFont());
        return h;
    }

    public static void clear() { CACHE.clear(); }
    public static long hits() { return CACHE.hits(); }
    public static long misses() { return CACHE.misses(); }
    public static long asciiFastHits() { return CACHE.asciiFastHits(); }
    public static long ltrFastHits() { return ltrFastHits; }

    public static void resetStats() {
        CACHE.resetStats();
        ltrFastHits = 0;
    }

    public static final class CachedLtrSequence implements FormattedCharSequence {
        final String text;
        final Style style;
        final boolean inlineCacheable;
        Font lastFont;
        int lastXBits;
        int lastYBits;
        int lastColor;
        int lastBg;
        int lastOptFlags;
        int lastEpoch = Integer.MIN_VALUE;
        Font.PreparedText lastPrepared;
        ScreenRectangle lastRawBounds;
        long lastToken;

        CachedLtrSequence(String text, Style style) {
            this.text = text;
            this.style = style;
            this.inlineCacheable = (style == Style.EMPTY || !style.isObfuscated());
        }

        @Override
        public boolean accept(FormattedCharSink sink) {
            return StringDecomposer.iterate(this.text, this.style, sink);
        }
    }

    private static final class LtrFormattedSingleSequence implements FormattedCharSequence {
        private final String text;
        private final Style style;

        LtrFormattedSingleSequence(String text, Style style) {
            this.text = text;
            this.style = style;
        }

        @Override
        public boolean accept(FormattedCharSink sink) {
            return StringDecomposer.iterateFormatted(this.text, this.style, sink);
        }
    }

    private static final class LtrPairSequence implements FormattedCharSequence {
        private final String t0, t1;
        private final Style s0, s1;
        private final boolean sec0, sec1;

        LtrPairSequence(String t0, Style s0, boolean sec0, String t1, Style s1, boolean sec1) {
            this.t0 = t0;
            this.s0 = s0;
            this.sec0 = sec0;
            this.t1 = t1;
            this.s1 = s1;
            this.sec1 = sec1;
        }

        @Override
        public boolean accept(FormattedCharSink sink) {
            boolean ok = this.sec0
                    ? StringDecomposer.iterateFormatted(this.t0, this.s0, sink)
                    : StringDecomposer.iterate(this.t0, this.s0, sink);
            if (!ok) {
                return false;
            }
            return this.sec1
                    ? StringDecomposer.iterateFormatted(this.t1, this.s1, sink)
                    : StringDecomposer.iterate(this.t1, this.s1, sink);
        }
    }

    private static final class LtrMultiSequence implements FormattedCharSequence {
        private final String[] texts;
        private final Style[] styles;
        private final int secMask;

        LtrMultiSequence(String[] texts, Style[] styles, int secMask) {
            this.texts = texts;
            this.styles = styles;
            this.secMask = secMask;
        }

        @Override
        public boolean accept(FormattedCharSink sink) {
            String[] ts = this.texts;
            Style[] ss = this.styles;
            int mask = this.secMask;
            for (int i = 0; i < ts.length; i++) {
                boolean ok = (mask & (1 << i)) != 0
                        ? StringDecomposer.iterateFormatted(ts[i], ss[i], sink)
                        : StringDecomposer.iterate(ts[i], ss[i], sink);
                if (!ok) {
                    return false;
                }
            }
            return true;
        }
    }

    private static final class MultiRunProbe implements FormattedText.StyledContentConsumer<Unit> {
        final String[] texts = new String[MAX_LTR_RUNS];
        final Style[] styles = new Style[MAX_LTR_RUNS];
        int count;
        int secMask;
        boolean rtlDefault;
        boolean allLtr;
        boolean overflow;

        void reset(boolean defaultRightToLeft) {
            this.count = 0;
            this.secMask = 0;
            this.rtlDefault = defaultRightToLeft;
            this.allLtr = !defaultRightToLeft;
            this.overflow = false;
        }

        void clearRefs(int n) {
            for (int i = 0; i < n; i++) {
                this.texts[i] = null;
                this.styles[i] = null;
            }
        }

        @Override
        public Optional<Unit> accept(Style s, String t) {
            if (t.isEmpty()) {
                return Optional.empty();
            }
            int idx = this.count;
            if (idx == 0) {
                this.texts[0] = t;
                this.styles[0] = s;
                this.count = 1;
                if (!this.rtlDefault) {
                    if (LtrTextCheck.isStrictlyLtr(t)) {
                        if (t.indexOf('\u00A7') >= 0) {
                            this.secMask = 1;
                        }
                    } else {
                        this.allLtr = false;
                    }
                }
                return Optional.empty();
            }
            if (this.rtlDefault || !this.allLtr || idx >= MAX_LTR_RUNS || !LtrTextCheck.isStrictlyLtr(t)) {
                this.overflow = true;
                return FormattedText.STOP_ITERATION;
            }
            this.texts[idx] = t;
            this.styles[idx] = s;
            if (t.indexOf('\u00A7') >= 0) {
                this.secMask |= (1 << idx);
            }
            this.count = idx + 1;
            return Optional.empty();
        }
    }
}
