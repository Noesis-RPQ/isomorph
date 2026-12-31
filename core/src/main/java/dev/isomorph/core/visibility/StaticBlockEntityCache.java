package dev.isomorph.core.visibility;

import dev.isomorph.core.l0.SimdCaps;
import java.util.Arrays;

public final class StaticBlockEntityCache {
    public static final int RESULT_REUSE = 1;
    public static final int RESULT_REBUILD = 0;

    public static final byte KIND_UNKNOWN = 0;
    public static final byte KIND_CHEST = 1;
    public static final byte KIND_SIGN = 2;
    public static final byte KIND_HANGING_SIGN = 3;
    public static final byte KIND_BANNER = 4;
    public static final byte KIND_SKULL = 5;
    public static final byte KIND_SHULKER = 6;
    public static final byte KIND_BED = 7;
    public static final byte KIND_DECORATED_POT = 8;
    public static final byte KIND_CUSTOM = 15;

    private static final long EMPTY_KEY = Long.MIN_VALUE;
    private static final long EMPTY_SECTION = -1L;
    private static final long FIB_MUL = 0x9E3779B97F4A7C15L;

    private static final int STRIDE_SHIFT = 3;
    private static final int OFF_KEY = 0;
    private static final int OFF_SIG = 1;
    private static final int OFF_LIGHT_ANIM = 2;
    private static final int OFF_HANDLE_SECEP = 3;
    private static final int OFF_SECTION = 4;
    private static final int OFF_SECSLOT_GEN_KIND = 5;
    private static final int OFF_FRAME_KINDEP = 6;

    private int mask;
    private int shift;
    private int count;
    private int resizeThreshold;
    private long[] entries;

    private int secMask;
    private int secShift;
    private int secCount;
    private int secResizeThreshold;
    private int secRehashGen = 1;
    private long[] secTable;

    private final int[] kindEpochs = new int[256];

    private static final int ORDER_HINT_MAX = 16_384;
    private int[] orderHint = new int[512];
    private int orderCursor;
    private int orderValidLen;

    private long hits;
    private long misses;
    private long sectionInvalidations;
    private long orderHintHits;

    public StaticBlockEntityCache(int initialCapacityPow2) {
        int cap = 16;
        while (cap < initialCapacityPow2) cap <<= 1;
        if (!SimdCaps.isPowerOfTwo(cap)) throw new IllegalArgumentException();
        initTable(cap);
        initSectionTable(Math.max(16, cap >>> 2));
    }

    public static long packSectionPos(int sx, int sy, int sz) {
        return (((long) sx & 0x3FFFFFL) << 41)
                | (((long) sz & 0x3FFFFFL) << 19)
                | ((long) sy & 0x7FFFFL);
    }

    private void initTable(int cap) {
        this.mask = cap - 1;
        this.shift = 64 - Integer.numberOfTrailingZeros(cap);
        this.resizeThreshold = (cap * 2) / 3;
        this.entries = new long[cap << STRIDE_SHIFT];
        for (int i = 0; i < cap; i++) {
            int b = i << STRIDE_SHIFT;
            entries[b + OFF_KEY] = EMPTY_KEY;
            entries[b + OFF_HANDLE_SECEP] = (-1L << 32);
            entries[b + OFF_SECTION] = EMPTY_SECTION;
            entries[b + OFF_SECSLOT_GEN_KIND] = (-1L << 32);
        }
        this.count = 0;
    }

    private void initSectionTable(int cap) {
        this.secMask = cap - 1;
        this.secShift = 64 - Integer.numberOfTrailingZeros(cap);
        this.secResizeThreshold = (cap * 2) / 3;
        this.secTable = new long[cap << 1];
        for (int i = 0; i < cap; i++) {
            secTable[i << 1] = EMPTY_SECTION;
        }
        this.secCount = 0;
        this.secRehashGen = (this.secRehashGen + 1) & 0x00FF_FFFF;
        if (this.secRehashGen == 0) this.secRehashGen = 1;
    }

    private static long pack2(int hi, int lo) {
        return ((long) hi << 32) | (lo & 0xFFFFFFFFL);
    }

    private static long packSecMeta(int secSlot, int secGen, byte kindId) {
        return ((long) secSlot << 32) | ((long) (secGen & 0x00FF_FFFF) << 8) | (kindId & 0xFFL);
    }

    public void beginFrame() {
        this.orderValidLen = this.orderCursor;
        this.orderCursor = 0;
    }

    private void recordOrderHint(int base) {
        int cur = this.orderCursor;
        if (cur >= ORDER_HINT_MAX) {
            return;
        }
        int[] hint = this.orderHint;
        if (cur == hint.length) {
            hint = Arrays.copyOf(hint, Math.min(hint.length << 1, ORDER_HINT_MAX));
            this.orderHint = hint;
        }
        hint[cur] = base;
        this.orderCursor = cur + 1;
    }

    public int checkOrUpdate(
            long packedPos, long sig, int light, int anim, int frameId, int[] outHandle) {
        if (packedPos == EMPTY_KEY) {
            if (outHandle != null) outHandle[0] = -1;
            misses++;
            return RESULT_REBUILD;
        }
        long[] tab = entries;
        long lightAnim = pack2(light, anim);
        int cursor = orderCursor;
        if (cursor < orderValidLen) {
            int hintBase = orderHint[cursor];
            if (hintBase >= 0 && hintBase < tab.length && tab[hintBase] == packedPos) {
                orderHintHits++;
                orderCursor = cursor + 1;
                long handleEp = tab[hintBase + OFF_HANDLE_SECEP];
                int handle = (int) (handleEp >>> 32);
                long frameKindEp = tab[hintBase + OFF_FRAME_KINDEP];
                tab[hintBase + OFF_FRAME_KINDEP] = pack2(frameId, (int) frameKindEp);
                if (handle >= 0 && tab[hintBase + OFF_SIG] == sig && tab[hintBase + OFF_LIGHT_ANIM] == lightAnim) {
                    if (outHandle != null) outHandle[0] = handle;
                    hits++;
                    return RESULT_REUSE;
                }
                tab[hintBase + OFF_SIG] = sig;
                tab[hintBase + OFF_LIGHT_ANIM] = lightAnim;
                if (outHandle != null) outHandle[0] = handle;
                misses++;
                return RESULT_REBUILD;
            }
        }
        return checkOrUpdateHashed(tab, packedPos, sig, lightAnim, frameId, outHandle);
    }

    private int checkOrUpdateHashed(
            long[] tab, long packedPos, long sig, long lightAnim, int frameId, int[] outHandle) {
        int base = findBase(tab, packedPos);
        if (tab[base + OFF_KEY] == packedPos) {
            recordOrderHint(base);
            long handleEp = tab[base + OFF_HANDLE_SECEP];
            int handle = (int) (handleEp >>> 32);
            long frameKindEp = tab[base + OFF_FRAME_KINDEP];
            tab[base + OFF_FRAME_KINDEP] = pack2(frameId, (int) frameKindEp);
            if (handle >= 0 && tab[base + OFF_SIG] == sig && tab[base + OFF_LIGHT_ANIM] == lightAnim) {
                if (outHandle != null) outHandle[0] = handle;
                hits++;
                return RESULT_REUSE;
            }
            tab[base + OFF_SIG] = sig;
            tab[base + OFF_LIGHT_ANIM] = lightAnim;
            if (outHandle != null) outHandle[0] = handle;
            misses++;
            return RESULT_REBUILD;
        }
        if (count + 1 >= resizeThreshold) {
            rehash((mask + 1) << 1);
            tab = entries;
            base = findBase(tab, packedPos);
        }
        tab[base + OFF_KEY] = packedPos;
        tab[base + OFF_SIG] = sig;
        tab[base + OFF_LIGHT_ANIM] = lightAnim;
        tab[base + OFF_HANDLE_SECEP] = pack2(-1, 0);
        tab[base + OFF_SECTION] = EMPTY_SECTION;
        tab[base + OFF_SECSLOT_GEN_KIND] = packSecMeta(-1, 0, KIND_UNKNOWN);
        tab[base + OFF_FRAME_KINDEP] = pack2(frameId, kindEpochs[KIND_UNKNOWN]);
        count++;
        recordOrderHint(base);
        if (outHandle != null) outHandle[0] = -1;
        misses++;
        return RESULT_REBUILD;
    }

    public int checkOrUpdate(
            long packedPos, int sx, int sy, int sz, byte kindId,
            long sig, int light, int anim, int frameId, int[] outHandle) {
        return checkOrUpdate(
                packedPos, packSectionPos(sx, sy, sz), kindId,
                sig, light, anim, frameId, outHandle);
    }

    public int checkOrUpdate(
            long packedPos, long packedSectionPos, byte kindId,
            long sig, int light, int anim, int frameId, int[] outHandle) {
        if (packedPos == EMPTY_KEY) {
            if (outHandle != null) outHandle[0] = -1;
            misses++;
            return RESULT_REBUILD;
        }
        int kEpoch = kindEpochs[kindId & 0xFF];
        long[] tab = entries;
        long lightAnim = pack2(light, anim);
        int cursor = orderCursor;
        if (cursor < orderValidLen) {
            int hintBase = orderHint[cursor];
            if (hintBase >= 0 && hintBase < tab.length && tab[hintBase] == packedPos) {
                orderHintHits++;
                orderCursor = cursor + 1;
                long handleSecEp = tab[hintBase + OFF_HANDLE_SECEP];
                int handle = (int) (handleSecEp >>> 32);
                long meta = tab[hintBase + OFF_SECSLOT_GEN_KIND];
                long frameKindEp = tab[hintBase + OFF_FRAME_KINDEP];
                tab[hintBase + OFF_FRAME_KINDEP] = pack2(frameId, (int) frameKindEp);
                int expectedMetaLo = (secRehashGen << 8) | (kindId & 0xFF);
                if (handle >= 0
                        && tab[hintBase + OFF_SIG] == sig
                        && tab[hintBase + OFF_LIGHT_ANIM] == lightAnim
                        && tab[hintBase + OFF_SECTION] == packedSectionPos
                        && (int) frameKindEp == kEpoch
                        && (int) meta == expectedMetaLo) {
                    int secSlot = (int) (meta >>> 32);
                    int curSecEpoch = secSlot >= 0 ? (int) secTable[(secSlot << 1) + 1] : 0;
                    if ((int) handleSecEp == curSecEpoch) {
                        if (outHandle != null) outHandle[0] = handle;
                        hits++;
                        return RESULT_REUSE;
                    }
                }
                return checkOrUpdateSectionSlow(
                        tab, hintBase, packedSectionPos, kindId, kEpoch,
                        sig, lightAnim, frameId, handleSecEp, meta, frameKindEp, outHandle);
            }
        }
        return checkOrUpdateSectionHashed(
                tab, packedPos, packedSectionPos, kindId, kEpoch, sig, lightAnim, frameId, outHandle);
    }

    private int checkOrUpdateSectionSlow(
            long[] tab, int base, long packedSectionPos, byte kindId, int kEpoch,
            long sig, long lightAnim, int frameId,
            long handleSecEp, long meta, long frameKindEp, int[] outHandle) {
        int handle = (int) (handleSecEp >>> 32);
        if (handle >= 0
                && tab[base + OFF_SIG] == sig
                && tab[base + OFF_LIGHT_ANIM] == lightAnim
                && tab[base + OFF_SECTION] == packedSectionPos
                && (int) frameKindEp == kEpoch
                && (byte) meta == kindId) {
            int secSlot = findSectionSlot(packedSectionPos);
            if (secTable[secSlot << 1] == packedSectionPos) {
                tab[base + OFF_SECSLOT_GEN_KIND] = packSecMeta(secSlot, secRehashGen, kindId);
            } else {
                secSlot = -1;
            }
            int curSecEpoch = secSlot >= 0 ? (int) secTable[(secSlot << 1) + 1] : 0;
            if ((int) handleSecEp == curSecEpoch) {
                if (outHandle != null) outHandle[0] = handle;
                hits++;
                return RESULT_REUSE;
            }
        }
        int latchedSlot = ensureSectionSlot(packedSectionPos);
        int latchedEp = latchedSlot >= 0 ? (int) secTable[(latchedSlot << 1) + 1] : 0;
        tab[base + OFF_SIG] = sig;
        tab[base + OFF_LIGHT_ANIM] = lightAnim;
        tab[base + OFF_HANDLE_SECEP] = pack2(handle, latchedEp);
        tab[base + OFF_SECTION] = packedSectionPos;
        tab[base + OFF_SECSLOT_GEN_KIND] = packSecMeta(latchedSlot, secRehashGen, kindId);
        tab[base + OFF_FRAME_KINDEP] = pack2(frameId, kEpoch);
        if (outHandle != null) outHandle[0] = handle;
        misses++;
        return RESULT_REBUILD;
    }

    private int checkOrUpdateSectionHashed(
            long[] tab, long packedPos, long packedSectionPos, byte kindId, int kEpoch,
            long sig, long lightAnim, int frameId, int[] outHandle) {
        int base = findBase(tab, packedPos);
        if (tab[base + OFF_KEY] == packedPos) {
            recordOrderHint(base);
            long handleSecEp = tab[base + OFF_HANDLE_SECEP];
            int handle = (int) (handleSecEp >>> 32);
            long meta = tab[base + OFF_SECSLOT_GEN_KIND];
            long frameKindEp = tab[base + OFF_FRAME_KINDEP];
            tab[base + OFF_FRAME_KINDEP] = pack2(frameId, (int) frameKindEp);
            int expectedMetaLo = (secRehashGen << 8) | (kindId & 0xFF);
            if (handle >= 0
                    && tab[base + OFF_SIG] == sig
                    && tab[base + OFF_LIGHT_ANIM] == lightAnim
                    && tab[base + OFF_SECTION] == packedSectionPos
                    && (int) frameKindEp == kEpoch
                    && (int) meta == expectedMetaLo) {
                int secSlot = (int) (meta >>> 32);
                int curSecEpoch = secSlot >= 0 ? (int) secTable[(secSlot << 1) + 1] : 0;
                if ((int) handleSecEp == curSecEpoch) {
                    if (outHandle != null) outHandle[0] = handle;
                    hits++;
                    return RESULT_REUSE;
                }
            }
            return checkOrUpdateSectionSlow(
                    tab, base, packedSectionPos, kindId, kEpoch,
                    sig, lightAnim, frameId, handleSecEp, meta, frameKindEp, outHandle);
        }

        if (count + 1 >= resizeThreshold) {
            rehash((mask + 1) << 1);
            tab = entries;
            base = findBase(tab, packedPos);
        }
        int latchedSlot = ensureSectionSlot(packedSectionPos);
        int latchedEp = latchedSlot >= 0 ? (int) secTable[(latchedSlot << 1) + 1] : 0;
        tab[base + OFF_KEY] = packedPos;
        tab[base + OFF_SIG] = sig;
        tab[base + OFF_LIGHT_ANIM] = lightAnim;
        tab[base + OFF_HANDLE_SECEP] = pack2(-1, latchedEp);
        tab[base + OFF_SECTION] = packedSectionPos;
        tab[base + OFF_SECSLOT_GEN_KIND] = packSecMeta(latchedSlot, secRehashGen, kindId);
        tab[base + OFF_FRAME_KINDEP] = pack2(frameId, kEpoch);
        count++;
        recordOrderHint(base);
        if (outHandle != null) outHandle[0] = -1;
        misses++;
        return RESULT_REBUILD;
    }

    public void commitHandle(long packedPos, int handle) {
        if (packedPos == EMPTY_KEY) return;
        long[] tab = entries;
        int base = findBase(tab, packedPos);
        if (tab[base + OFF_KEY] == packedPos) {
            int curSecEp = (int) tab[base + OFF_HANDLE_SECEP];
            tab[base + OFF_HANDLE_SECEP] = pack2(handle, curSecEp);
        }
    }

    public int invalidate(long packedPos) {
        orderCursor = 0;
        orderValidLen = 0;
        if (packedPos == EMPTY_KEY) return -1;
        long[] tab = entries;
        int base = findBase(tab, packedPos);
        if (tab[base + OFF_KEY] != packedPos) return -1;
        long handleSecEp = tab[base + OFF_HANDLE_SECEP];
        int oldHandle = (int) (handleSecEp >>> 32);
        tab[base + OFF_HANDLE_SECEP] = pack2(-1, (int) handleSecEp);
        return oldHandle;
    }

    public void invalidateSection(int sx, int sy, int sz) {
        invalidateSection(packSectionPos(sx, sy, sz));
    }

    public void invalidateSection(long packedSectionPos) {
        if (packedSectionPos == EMPTY_SECTION) return;
        int secSlot = findSectionSlot(packedSectionPos);
        int idx = secSlot << 1;
        if (secTable[idx] == packedSectionPos) {
            int next = (int) secTable[idx + 1] + 1;
            secTable[idx + 1] = (next == 0) ? 1L : (next & 0xFFFFFFFFL);
            sectionInvalidations++;
        }
    }

    public void invalidateSectionAndNeighbors(int sx, int sy, int sz) {
        invalidateSection(sx, sy, sz);
        invalidateSection(sx - 1, sy, sz);
        invalidateSection(sx + 1, sy, sz);
        invalidateSection(sx, sy - 1, sz);
        invalidateSection(sx, sy + 1, sz);
        invalidateSection(sx, sy, sz - 1);
        invalidateSection(sx, sy, sz + 1);
    }

    public void invalidateKind(byte kindId) {
        int idx = kindId & 0xFF;
        int next = kindEpochs[idx] + 1;
        kindEpochs[idx] = (next == 0) ? 1 : next;
    }

    public byte kindOf(long packedPos) {
        if (packedPos == EMPTY_KEY) return KIND_UNKNOWN;
        long[] tab = entries;
        int base = findBase(tab, packedPos);
        return tab[base + OFF_KEY] == packedPos ? (byte) tab[base + OFF_SECSLOT_GEN_KIND] : KIND_UNKNOWN;
    }

    public int sectionEpoch(int sx, int sy, int sz) {
        long sk = packSectionPos(sx, sy, sz);
        int slot = findSectionSlot(sk);
        int idx = slot << 1;
        return secTable[idx] == sk ? (int) secTable[idx + 1] : 0;
    }

    public int sectionCount() { return secCount; }
    public long sectionInvalidations() { return sectionInvalidations; }

    public void clear() {
        int cap = mask + 1;
        long[] tab = entries;
        for (int i = 0; i < cap; i++) {
            int b = i << STRIDE_SHIFT;
            tab[b + OFF_KEY] = EMPTY_KEY;
            tab[b + OFF_HANDLE_SECEP] = (-1L << 32);
            tab[b + OFF_SECTION] = EMPTY_SECTION;
            tab[b + OFF_SECSLOT_GEN_KIND] = (-1L << 32);
        }
        int sCap = secMask + 1;
        long[] st = secTable;
        for (int i = 0; i < sCap; i++) {
            int idx = i << 1;
            st[idx] = EMPTY_SECTION;
            st[idx + 1] = 0L;
        }
        Arrays.fill(kindEpochs, 0);
        count = 0;
        secCount = 0;
        orderCursor = 0;
        orderValidLen = 0;
        secRehashGen = (secRehashGen + 1) & 0x00FF_FFFF;
        if (secRehashGen == 0) secRehashGen = 1;
    }

    public int size() { return count; }
    public long hits() { return hits; }
    public long misses() { return misses; }
    public long orderHintHits() { return orderHintHits; }

    public void resetStats() {
        hits = 0L;
        misses = 0L;
        sectionInvalidations = 0L;
        orderHintHits = 0L;
    }

    private int findBase(long[] tab, long key) {
        int slot = (int) (((key ^ (key >>> 33)) * FIB_MUL) >>> shift);
        int m = mask;
        while (true) {
            int base = slot << STRIDE_SHIFT;
            long k = tab[base];
            if (k == EMPTY_KEY || k == key) return base;
            slot = (slot + 1) & m;
        }
    }

    private int findSectionSlot(long secKey) {
        int slot = (int) (((secKey ^ (secKey >>> 33)) * FIB_MUL) >>> secShift);
        long[] st = secTable;
        int m = secMask;
        while (true) {
            long k = st[slot << 1];
            if (k == EMPTY_SECTION || k == secKey) return slot;
            slot = (slot + 1) & m;
        }
    }

    private int ensureSectionSlot(long secKey) {
        if (secKey == EMPTY_SECTION) return -1;
        int slot = findSectionSlot(secKey);
        int idx = slot << 1;
        if (secTable[idx] == secKey) {
            return slot;
        }
        if (secCount + 1 >= secResizeThreshold) {
            rehashSections((secMask + 1) << 1);
            slot = findSectionSlot(secKey);
            idx = slot << 1;
        }
        secTable[idx] = secKey;
        secTable[idx + 1] = 1L;
        secCount++;
        return slot;
    }

    private void rehashSections(int newCap) {
        long[] old = secTable;
        int oldCap = secMask + 1;
        initSectionTable(newCap);
        for (int i = 0; i < oldCap; i++) {
            long k = old[i << 1];
            if (k == EMPTY_SECTION) continue;
            int slot = findSectionSlot(k);
            int idx = slot << 1;
            secTable[idx] = k;
            secTable[idx + 1] = old[(i << 1) + 1];
            secCount++;
        }
    }

    private void rehash(int newCap) {
        long[] old = entries;
        int oldCap = mask + 1;
        orderCursor = 0;
        orderValidLen = 0;
        initTable(newCap);
        long[] tab = entries;
        for (int i = 0; i < oldCap; i++) {
            int ob = i << STRIDE_SHIFT;
            long k = old[ob + OFF_KEY];
            if (k == EMPTY_KEY) continue;
            int nb = findBase(tab, k);
            System.arraycopy(old, ob, tab, nb, 1 << STRIDE_SHIFT);
            count++;
        }
    }
}
