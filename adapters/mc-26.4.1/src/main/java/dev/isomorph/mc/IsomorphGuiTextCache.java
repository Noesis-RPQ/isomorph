package dev.isomorph.mc;

import java.util.Arrays;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.FormattedCharSink;

public final class IsomorphGuiTextCache {
    private static final int TABLE_SIZE = 2048;
    private static final int TABLE_MASK = TABLE_SIZE - 1;
    private static final int SIGN_TABLE_SIZE = 1024;
    private static final int SIGN_TABLE_MASK = SIGN_TABLE_SIZE - 1;
    private static final int SIGN_REG_SIZE = 8192;
    private static final int SIGN_REG_MASK = SIGN_REG_SIZE - 1;
    private static final int MAX_STREAM_WORDS = 2048;

    private static final Entry[] TABLE = new Entry[TABLE_SIZE];
    private static final FormattedCharSequence[] SIGN_REG = new FormattedCharSequence[SIGN_REG_SIZE];
    private static final SignEntry[] SIGN_CACHE = new SignEntry[SIGN_TABLE_SIZE];
    private static final TokenCollector COLLECTOR = new TokenCollector();

    private static long nextToken = 1L;
    private static int frameId;
    private static int signRegEpoch;
    private static int cachedFontOptionBits;
    private static int cachedFontOptionFrame = -1;
    private static boolean inPrepare;
    private static long hitCount;
    private static long missCount;

    private IsomorphGuiTextCache() {}

    public static void beginFrame() {
        frameId++;
    }

    public static void invalidate() {
        Arrays.fill(TABLE, null);
        Arrays.fill(SIGN_REG, null);
        Arrays.fill(SIGN_CACHE, null);
        signRegEpoch++;
        IsomorphGuiTextBatch.invalidate();
        IsomorphTextArenaCache.invalidate();
        IsomorphLocalTextCache.invalidate();
    }

    public static int signRegEpoch() {
        return signRegEpoch;
    }

    public static void registerImmutableSignLine(FormattedCharSequence seq) {
        if (seq == null || seq == FormattedCharSequence.EMPTY) {
            return;
        }
        int base = mixId(seq) & SIGN_REG_MASK;
        for (int p = 0; p < 8; p++) {
            int idx = (base + p) & SIGN_REG_MASK;
            FormattedCharSequence cur = SIGN_REG[idx];
            if (cur == seq) {
                return;
            }
            if (cur == null) {
                SIGN_REG[idx] = seq;
                return;
            }
        }
        SIGN_REG[base] = seq;
    }

    public static boolean isRegisteredImmutableSignLine(FormattedCharSequence seq) {
        if (seq == FormattedCharSequence.EMPTY) {
            return true;
        }
        if (seq == null) {
            return false;
        }
        int base = mixId(seq) & SIGN_REG_MASK;
        for (int p = 0; p < 8; p++) {
            FormattedCharSequence cur = SIGN_REG[(base + p) & SIGN_REG_MASK];
            if (cur == seq) {
                return true;
            }
            if (cur == null) {
                return false;
            }
        }
        return false;
    }

    public static int currentFontOptionBits() {
        return (cachedFontOptionFrame == frameId) ? cachedFontOptionBits : refreshFontOptionBits();
    }

    private static int mixId(FormattedCharSequence seq) {
        int h = System.identityHashCode(seq);
        return h ^ (h >>> 16);
    }

    private static int signSlot(
            FormattedCharSequence seq, int xBits, int yBits, int color, int bg, int optFlags) {
        int h = System.identityHashCode(seq) * 0x9E3779B9;
        h ^= xBits * 0x85EBCA6B;
        h ^= yBits * 0xC2B2AE35;
        h ^= (color ^ (bg * 31) ^ (optFlags * 131));
        h ^= (h >>> 16);
        return h & SIGN_TABLE_MASK;
    }

    private static final class SignEntry {
        final FormattedCharSequence seq;
        final Font font;
        final int xBits;
        final int yBits;
        final int color;
        final int bg;
        final int optFlags;
        final int fontEpoch;
        final Font.PreparedText prepared;
        final ScreenRectangle rawBounds;
        final long token;

        SignEntry(
                FormattedCharSequence seq, Font font, int xBits, int yBits, int color, int bg,
                int optFlags, int fontEpoch, Font.PreparedText prepared, ScreenRectangle rawBounds, long token) {
            this.seq = seq;
            this.font = font;
            this.xBits = xBits;
            this.yBits = yBits;
            this.color = color;
            this.bg = bg;
            this.optFlags = optFlags;
            this.fontEpoch = fontEpoch;
            this.prepared = prepared;
            this.rawBounds = rawBounds;
            this.token = token;
        }
    }

    public static long hits() { return hitCount; }
    public static long misses() { return missCount; }

    public static void resetStats() {
        hitCount = 0L;
        missCount = 0L;
    }

    public static final class LookupResult {
        public Font.PreparedText prepared;
        public ScreenRectangle rawBounds;
        public long token;
    }

    private static final LookupResult RESULT = new LookupResult();

    public static LookupResult result() {
        return RESULT;
    }

    public static boolean lookupOrPrepare(
            Font font,
            FormattedCharSequence text,
            float x,
            float y,
            int color,
            boolean dropShadow,
            boolean includeEmpty,
            int backgroundColor) {
        return lookupOrPrepareImpl(font, text, x, y, color, dropShadow, includeEmpty, backgroundColor, true);
    }

    public static boolean lookupOrPrepareGui(
            Font font,
            FormattedCharSequence text,
            float x,
            float y,
            int color,
            boolean dropShadow,
            boolean includeEmpty,
            int backgroundColor) {
        return lookupOrPrepareImpl(font, text, x, y, color, dropShadow, includeEmpty, backgroundColor, false);
    }

    private static boolean lookupOrPrepareImpl(
            Font font,
            FormattedCharSequence text,
            float x,
            float y,
            int color,
            boolean dropShadow,
            boolean includeEmpty,
            int backgroundColor,
            boolean checkSignReg) {
        if (inPrepare || font == null || text == null || Thread.currentThread() != IsomorphClient.renderThread) {
            return false;
        }
        int optBits = (cachedFontOptionFrame == frameId) ? cachedFontOptionBits : refreshFontOptionBits();
        int optFlags = (dropShadow ? 1 : 0) | (includeEmpty ? 2 : 0) | optBits;
        int xBits = Float.floatToRawIntBits(x);
        int yBits = Float.floatToRawIntBits(y);
        int fontEpoch = IsomorphClient.fontReloadEpoch;
        int inlineEpoch = fontEpoch ^ (signRegEpoch << 16);
        IsomorphBidiCache.CachedLtrSequence inlineSeq = null;
        if (text instanceof IsomorphBidiCache.CachedLtrSequence seq && seq.inlineCacheable) {
            inlineSeq = seq;
            if (seq.lastPrepared != null
                    && seq.lastFont == font
                    && seq.lastXBits == xBits && seq.lastYBits == yBits
                    && seq.lastColor == color && seq.lastBg == backgroundColor
                    && seq.lastOptFlags == optFlags && seq.lastEpoch == inlineEpoch) {
                hitCount++;
                RESULT.prepared = seq.lastPrepared;
                RESULT.rawBounds = seq.lastRawBounds;
                RESULT.token = seq.lastToken;
                return true;
            }
        }
        int sIdx = 0;
        if (checkSignReg) {
            sIdx = signSlot(text, xBits, yBits, color, backgroundColor, optFlags);
            SignEntry se = SIGN_CACHE[sIdx];
            if (se != null
                    && se.seq == text
                    && se.font == font
                    && se.xBits == xBits && se.yBits == yBits
                    && se.color == color && se.bg == backgroundColor
                    && se.optFlags == optFlags && se.fontEpoch == fontEpoch) {
                hitCount++;
                RESULT.prepared = se.prepared;
                RESULT.rawBounds = se.rawBounds;
                RESULT.token = se.token;
                return true;
            }
        }

        TokenCollector col = COLLECTOR;
        col.reset();
        text.accept(col);
        if (!col.ok) {
            return false;
        }

        int wordLen = col.len;

        long h = col.hash;
        h ^= (long) System.identityHashCode(font) * 0x9E3779B97F4A7C15L;
        h ^= ((long) xBits << 32) | (yBits & 0xFFFFFFFFL);
        h = mix64(h ^ (((long) color << 32) | (backgroundColor & 0xFFFFFFFFL)));
        h = mix64(h ^ (((long) optFlags << 32) | (wordLen & 0xFFFFFFFFL)));

        int slot = (int) h & TABLE_MASK;
        Entry e = TABLE[slot];
        if (e != null
                && e.hash == h
                && e.font == font
                && e.xBits == xBits && e.yBits == yBits
                && e.color == color && e.backgroundColor == backgroundColor
                && e.optFlags == optFlags
                && e.words.length == wordLen
                && Arrays.equals(e.words, 0, wordLen, col.buf, 0, wordLen)) {
            e.lastFrame = frameId;
            hitCount++;
            RESULT.prepared = e.prepared;
            RESULT.rawBounds = e.rawBounds;
            RESULT.token = e.token;
            if (checkSignReg && isRegisteredImmutableSignLine(text)) {
                SIGN_CACHE[sIdx] = new SignEntry(
                        text, font, xBits, yBits, color, backgroundColor, optFlags, fontEpoch,
                        e.prepared, e.rawBounds, e.token);
            }
            if (inlineSeq != null) {
                stampInline(inlineSeq, font, xBits, yBits, color, backgroundColor, optFlags, inlineEpoch,
                        e.prepared, e.rawBounds, e.token);
            }
            return true;
        }

        int slot2 = ((int) (h >>> 32)) & TABLE_MASK;
        Entry e2 = TABLE[slot2];
        if (e2 != null
                && e2.hash == h
                && e2.font == font
                && e2.xBits == xBits && e2.yBits == yBits
                && e2.color == color && e2.backgroundColor == backgroundColor
                && e2.optFlags == optFlags
                && e2.words.length == wordLen
                && Arrays.equals(e2.words, 0, wordLen, col.buf, 0, wordLen)) {
            e2.lastFrame = frameId;
            hitCount++;
            RESULT.prepared = e2.prepared;
            RESULT.rawBounds = e2.rawBounds;
            RESULT.token = e2.token;
            if (checkSignReg && isRegisteredImmutableSignLine(text)) {
                SIGN_CACHE[sIdx] = new SignEntry(
                        text, font, xBits, yBits, color, backgroundColor, optFlags, fontEpoch,
                        e2.prepared, e2.rawBounds, e2.token);
            }
            if (inlineSeq != null) {
                stampInline(inlineSeq, font, xBits, yBits, color, backgroundColor, optFlags, inlineEpoch,
                        e2.prepared, e2.rawBounds, e2.token);
            }
            return true;
        }

        missCount++;
        Font.PreparedText prepared;
        inPrepare = true;
        try {
            prepared = font.prepareText(
                    text, x, y, color, dropShadow, includeEmpty, backgroundColor);
        } finally {
            inPrepare = false;
        }
        ScreenRectangle rawBounds = prepared.bounds();
        long tok = ++nextToken;
        if (tok <= 0L) {
            nextToken = 1L;
            tok = 1L;
        }

        int targetSlot = (e == null || (e2 != null && e.lastFrame <= e2.lastFrame)) ? slot : slot2;
        TABLE[targetSlot] = new Entry(
                h, font, xBits, yBits, color, backgroundColor, optFlags,
                Arrays.copyOf(col.buf, wordLen), prepared, rawBounds, tok, frameId);
        if (checkSignReg && isRegisteredImmutableSignLine(text)) {
            SIGN_CACHE[sIdx] = new SignEntry(
                    text, font, xBits, yBits, color, backgroundColor, optFlags, fontEpoch,
                    prepared, rawBounds, tok);
        }
        if (inlineSeq != null) {
            stampInline(inlineSeq, font, xBits, yBits, color, backgroundColor, optFlags, inlineEpoch,
                    prepared, rawBounds, tok);
        }
        RESULT.prepared = prepared;
        RESULT.rawBounds = rawBounds;
        RESULT.token = tok;
        return true;
    }

    private static void stampInline(
            IsomorphBidiCache.CachedLtrSequence seq,
            Font font,
            int xBits,
            int yBits,
            int color,
            int bg,
            int optFlags,
            int epoch,
            Font.PreparedText prepared,
            ScreenRectangle rawBounds,
            long token) {
        seq.lastFont = font;
        seq.lastXBits = xBits;
        seq.lastYBits = yBits;
        seq.lastColor = color;
        seq.lastBg = bg;
        seq.lastOptFlags = optFlags;
        seq.lastEpoch = epoch;
        seq.lastPrepared = prepared;
        seq.lastRawBounds = rawBounds;
        seq.lastToken = token;
    }

    private static int refreshFontOptionBits() {
        int bits = fontOptionBits();
        cachedFontOptionBits = bits;
        cachedFontOptionFrame = frameId;
        return bits;
    }

    private static int fontOptionBits() {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.options == null) return 0;
        int bits = 0;
        if (mc.options.forceUnicodeFont().get()) bits |= 4;
        if (mc.options.japaneseGlyphVariants().get()) bits |= 8;
        return bits;
    }

    private static long mix64(long z) {
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    private static final class Entry {
        final long hash;
        final Font font;
        final int xBits, yBits, color, backgroundColor, optFlags;
        final int[] words;
        final Font.PreparedText prepared;
        final ScreenRectangle rawBounds;
        final long token;
        int lastFrame;

        Entry(long hash, Font font, int xBits, int yBits, int color, int backgroundColor, int optFlags,
                int[] words, Font.PreparedText prepared, ScreenRectangle rawBounds, long token, int lastFrame) {
            this.hash = hash;
            this.font = font;
            this.xBits = xBits;
            this.yBits = yBits;
            this.color = color;
            this.backgroundColor = backgroundColor;
            this.optFlags = optFlags;
            this.words = words;
            this.prepared = prepared;
            this.rawBounds = rawBounds;
            this.token = token;
            this.lastFrame = lastFrame;
        }
    }

    private static final class TokenCollector implements FormattedCharSink {
        final int[] buf = new int[MAX_STREAM_WORDS];
        int len;
        long hash;
        boolean ok;
        Style lastStyle;

        void reset() {
            len = 0;
            hash = 0xCBF29CE484222325L;
            ok = true;
            lastStyle = null;
        }

        @Override
        public boolean accept(int index, Style style, int codePoint) {
            if (style != lastStyle) {
                if (style.isObfuscated()) {
                    ok = false;
                    return false;
                }
                lastStyle = style;
                TextColor tc = style.getColor();
                int rgb = tc != null ? (tc.getValue() | 0xFF000000) : 0;
                Integer sh = style.getShadowColor();
                int flags = (style.isBold() ? 1 : 0)
                        | (style.isItalic() ? 2 : 0)
                        | (style.isUnderlined() ? 4 : 0)
                        | (style.isStrikethrough() ? 8 : 0)
                        | (sh != null ? 16 : 0);
                int fontId = System.identityHashCode(style.getFont());
                int p = len;
                int need = (flags & 16) != 0 ? 5 : 4;
                if (p + need > MAX_STREAM_WORDS) {
                    ok = false;
                    return false;
                }
                int[] b = buf;
                long h = hash;
                int w0 = 0x80000000 | flags;
                b[p] = w0;
                h = (h * 0x100000001B3L) ^ w0;
                b[p + 1] = rgb;
                h = (h * 0x100000001B3L) ^ rgb;
                b[p + 2] = fontId;
                h = (h * 0x100000001B3L) ^ fontId;
                p += 3;
                if ((flags & 16) != 0) {
                    int sv = sh;
                    b[p++] = sv;
                    h = (h * 0x100000001B3L) ^ sv;
                }
                b[p] = codePoint;
                len = p + 1;
                hash = (h * 0x100000001B3L) ^ codePoint;
                return true;
            }
            int p = len;
            if (p >= MAX_STREAM_WORDS) {
                ok = false;
                return false;
            }
            buf[p] = codePoint;
            len = p + 1;
            hash = (hash * 0x100000001B3L) ^ codePoint;
            return true;
        }
    }
}
