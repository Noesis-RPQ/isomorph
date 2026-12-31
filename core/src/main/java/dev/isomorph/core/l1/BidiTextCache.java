package dev.isomorph.core.l1;

import dev.isomorph.core.l0.SimdCaps;
import java.util.Arrays;
import java.util.Objects;

public final class BidiTextCache<V> {
    private static final int WAYS = 4;
    private static final int WAY_SHIFT = 2;

    private final int setMask;
    private final int maxKeyLength;

    private final String[] texts;
    private final Object[] styles;
    private final int[] hashes;
    private final boolean[] rtls;
    private final Object[] values;
    private final byte[] setVictim;

    private int size;
    private long hits;
    private long misses;
    private long evictions;
    private long asciiFastHits;

    public BidiTextCache(int capacityPow2, int maxKeyLength) {
        if (!SimdCaps.isPowerOfTwo(capacityPow2) || capacityPow2 < 64) {
            throw new IllegalArgumentException("capacityPow2 must be power of two >= 64: " + capacityPow2);
        }
        if (maxKeyLength < 1) {
            throw new IllegalArgumentException("maxKeyLength must be >= 1: " + maxKeyLength);
        }
        int sets = capacityPow2 >>> WAY_SHIFT;
        this.setMask = sets - 1;
        this.maxKeyLength = maxKeyLength;
        this.texts = new String[capacityPow2];
        this.styles = new Object[capacityPow2];
        this.hashes = new int[capacityPow2];
        this.rtls = new boolean[capacityPow2];
        this.values = new Object[capacityPow2];
        this.setVictim = new byte[sets];
    }

    public static boolean isPureAscii(String s) {
        int len = s.length();
        int acc = 0;
        int i = 0;
        for (; i <= len - 4; i += 4) {
            acc |= s.charAt(i) | s.charAt(i + 1) | s.charAt(i + 2) | s.charAt(i + 3);
        }
        for (; i < len; i++) {
            acc |= s.charAt(i);
        }
        return (acc & ~0x7F) == 0;
    }

    public static int hashKey(String text, int styleHash, boolean rtl) {
        int h = text.hashCode();
        h = h * 0x9E3779B9 + styleHash;
        h ^= (rtl ? 0x517CC1B7 : 0);
        h ^= (h >>> 16);
        h *= 0x85EBCA6B;
        h ^= (h >>> 13);
        h *= 0xC2B2AE35;
        h ^= (h >>> 16);
        return h;
    }

    @SuppressWarnings("unchecked")
    public V get(String text, Object style, int styleHash, boolean rtl) {
        if (text == null || text.length() > maxKeyLength) {
            misses++;
            return null;
        }
        int hash = hashKey(text, styleHash, rtl);
        int base = ((hash ^ (hash >>> 16)) & setMask) << WAY_SHIFT;
        for (int i = 0; i < WAYS; i++) {
            int slot = base + i;
            String storedText = texts[slot];
            if (storedText != null
                    && hashes[slot] == hash
                    && rtls[slot] == rtl
                    && (storedText == text || text.equals(storedText))
                    && (styles[slot] == style || Objects.equals(styles[slot], style))) {
                hits++;
                return (V) values[slot];
            }
        }
        misses++;
        return null;
    }

    public void put(String text, Object style, int styleHash, boolean rtl, V value) {
        if (text == null || value == null || text.length() > maxKeyLength) {
            return;
        }
        int hash = hashKey(text, styleHash, rtl);
        int set = (hash ^ (hash >>> 16)) & setMask;
        int base = set << WAY_SHIFT;

        int emptySlot = -1;
        for (int i = 0; i < WAYS; i++) {
            int slot = base + i;
            String storedText = texts[slot];
            if (storedText == null) {
                if (emptySlot < 0) {
                    emptySlot = slot;
                }
            } else if (hashes[slot] == hash
                    && rtls[slot] == rtl
                    && (storedText == text || text.equals(storedText))
                    && (styles[slot] == style || Objects.equals(styles[slot], style))) {
                values[slot] = value;
                return;
            }
        }

        int target;
        if (emptySlot >= 0) {
            target = emptySlot;
            size++;
        } else {
            int way = setVictim[set] & 3;
            setVictim[set] = (byte) ((way + 1) & 3);
            target = base + way;
            evictions++;
        }

        texts[target] = text;
        styles[target] = style;
        hashes[target] = hash;
        rtls[target] = rtl;
        values[target] = value;
    }

    public void recordAsciiFastHit() {
        asciiFastHits++;
    }

    public void clear() {
        Arrays.fill(texts, null);
        Arrays.fill(styles, null);
        Arrays.fill(values, null);
        Arrays.fill(setVictim, (byte) 0);
        size = 0;
    }

    public int capacity() {
        return texts.length;
    }

    public int maxKeyLength() {
        return maxKeyLength;
    }

    public int size() {
        return size;
    }

    public long hits() {
        return hits;
    }

    public long misses() {
        return misses;
    }

    public long evictions() {
        return evictions;
    }

    public long asciiFastHits() {
        return asciiFastHits;
    }

    public void resetStats() {
        hits = 0;
        misses = 0;
        evictions = 0;
        asciiFastHits = 0;
    }
}
