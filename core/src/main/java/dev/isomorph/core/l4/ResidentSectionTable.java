package dev.isomorph.core.l4;

import java.nio.IntBuffer;
import java.util.Arrays;

public final class ResidentSectionTable {
    public static final int ENTRY_INTS = 4;
    public static final int ENTRY_BYTES = 16;
    public static final int VIS_ONE_BITS = Float.floatToRawIntBits(1.0f);
    public static final int MAX_LAYER_RANK = 65_535;
    private static final int INITIAL_TEMPLATE_ENTRIES = 16_384;
    private static final int INITIAL_PREV_SLOTS = 2_048;

    private final int maxSlots;
    private final int maxEntries;

    private final int[] slotGen;
    private final int[] slotSolidQuads;
    private final int[] slotCutoutQuads;
    private final int[] slotTotalQuads;
    private final int[] slotSolidN;
    private final int[] slotCutoutN;
    private final int[] slotEntryCount;
    private final int[] slotSolidBase;
    private final int[] slotCutoutBase;
    private final int[] slotTemplateOff;

    private final int[] memberGen;
    private int selectionGen;
    private int nextSlotGen = 1;

    private int[] templatePool = new int[INITIAL_TEMPLATE_ENTRIES * ENTRY_INTS];
    private int templateUsedEntries;
    private int templateLiveEntries;

    private int[] prevSlots = new int[INITIAL_PREV_SLOTS];
    private int[] prevSlotGens = new int[INITIAL_PREV_SLOTS];
    private int[] prevVisBits = new int[INITIAL_PREV_SLOTS];
    private int prevEmittedSlots;
    private boolean prevClustered;
    private boolean prevCompactDraws;

    private boolean compactDraws;
    private boolean clustered;
    private boolean prefixMatching;
    private int firstDirtyEntry;
    private int emittedSlots;
    private int entryCount;
    private int totalQuads;
    private int rankSolid;
    private int rankCutout;
    private boolean overflowed;

    private int gpuDirtyFrom = Integer.MAX_VALUE;
    private int gpuDirtyTo;

    public ResidentSectionTable(int maxSlots, int maxEntries) {
        if (maxSlots < 2 || maxEntries < 1) {
            throw new IllegalArgumentException("Invalid table limits: maxSlots=" + maxSlots + " maxEntries=" + maxEntries);
        }
        this.maxSlots = maxSlots;
        this.maxEntries = maxEntries;
        this.slotGen = new int[maxSlots];
        this.slotSolidQuads = new int[maxSlots];
        this.slotCutoutQuads = new int[maxSlots];
        this.slotTotalQuads = new int[maxSlots];
        this.slotSolidN = new int[maxSlots];
        this.slotCutoutN = new int[maxSlots];
        this.slotEntryCount = new int[maxSlots];
        this.slotSolidBase = new int[maxSlots];
        this.slotCutoutBase = new int[maxSlots];
        this.slotTemplateOff = new int[maxSlots];
        this.memberGen = new int[maxSlots];
    }

    public void installSlot(int slot, int solidQuads, int cutoutQuads,
            int solidClusters, int cutoutClusters, int solidClusterBase, int cutoutClusterBase) {
        if (slot <= 0 || slot >= maxSlots) {
            throw new IllegalArgumentException("Slot out of range: " + slot);
        }
        if (slotGen[slot] != 0) {
            templateLiveEntries -= slotEntryCount[slot];
            slotGen[slot] = 0;
            slotEntryCount[slot] = 0;
            slotTemplateOff[slot] = 0;
        }
        int solidN = solidQuads > 0 ? Math.max(1, solidClusters) : 0;
        int cutoutN = cutoutQuads > 0 ? Math.max(1, cutoutClusters) : 0;
        int totalN = solidN + cutoutN;
        int solidBase = solidN == 1 ? (Integer.MIN_VALUE | solidQuads) : solidClusterBase;
        int cutoutBase = cutoutN == 1 ? (Integer.MIN_VALUE | cutoutQuads) : cutoutClusterBase;

        int entryOff = totalN > 0 ? allocateTemplateEntries(totalN) : 0;
        int intOff = entryOff << 2;

        int gen = ++nextSlotGen;
        if (gen == 0) {
            gen = ++nextSlotGen;
        }
        slotGen[slot] = gen;
        slotSolidQuads[slot] = solidQuads;
        slotCutoutQuads[slot] = cutoutQuads;
        slotTotalQuads[slot] = solidQuads + cutoutQuads;
        slotSolidN[slot] = solidN;
        slotCutoutN[slot] = cutoutN;
        slotEntryCount[slot] = totalN;
        slotSolidBase[slot] = solidBase;
        slotCutoutBase[slot] = cutoutBase;
        slotTemplateOff[slot] = intOff;

        if (totalN == 0) {
            return;
        }

        int[] pool = templatePool;
        int p = intOff;
        if (solidN > 0) {
            int id = slot << 1;
            for (int i = 0; i < solidN; i++, p += ENTRY_INTS) {
                pool[p] = id;
                pool[p + 1] = VIS_ONE_BITS;
                pool[p + 2] = 0;
                pool[p + 3] = solidBase + i;
            }
        }
        if (cutoutN > 0) {
            int id = (slot << 1) + 1;
            for (int i = 0; i < cutoutN; i++, p += ENTRY_INTS) {
                pool[p] = id;
                pool[p + 1] = VIS_ONE_BITS;
                pool[p + 2] = 0;
                pool[p + 3] = cutoutBase + i;
            }
        }
        templateLiveEntries += totalN;
    }

    public void retireSlot(int slot) {
        if (slot <= 0 || slot >= maxSlots || slotGen[slot] == 0) return;
        templateLiveEntries -= slotEntryCount[slot];
        slotGen[slot] = 0;
        slotSolidQuads[slot] = 0;
        slotCutoutQuads[slot] = 0;
        slotTotalQuads[slot] = 0;
        slotSolidN[slot] = 0;
        slotCutoutN[slot] = 0;
        slotEntryCount[slot] = 0;
        slotSolidBase[slot] = 0;
        slotCutoutBase[slot] = 0;
        slotTemplateOff[slot] = 0;
    }

    public void beginSelection(boolean compactDraws, boolean clustered) {
        if (++selectionGen == 0) {
            Arrays.fill(memberGen, 0);
            selectionGen = 1;
        }
        this.compactDraws = compactDraws;
        this.clustered = clustered;
        this.prefixMatching = clustered && prevClustered && (compactDraws == prevCompactDraws);
        this.firstDirtyEntry = 0;
        this.emittedSlots = 0;
        this.entryCount = 0;
        this.totalQuads = 0;
        this.rankSolid = 0;
        this.rankCutout = 0;
        this.overflowed = false;
    }

    public void beginRetryUnclustered() {
        this.clustered = false;
        this.prefixMatching = false;
        this.firstDirtyEntry = 0;
        this.emittedSlots = 0;
        this.entryCount = 0;
        this.totalQuads = 0;
        this.rankSolid = 0;
        this.rankCutout = 0;
        this.overflowed = false;
        this.prevEmittedSlots = 0;
        this.prevClustered = false;
    }

    public boolean markMember(int slot) {
        if (memberGen[slot] == selectionGen) return false;
        memberGen[slot] = selectionGen;
        return true;
    }

    public boolean contains(int slot) {
        return slot > 0 && slot < maxSlots && memberGen[slot] == selectionGen;
    }

    public int appendSlot(int slot, int visBits, IntBuffer dstInts) {
        if (overflowed) return -1;
        if (clustered) {
            int n = slotEntryCount[slot];
            if (n == 0) return 0;
            int sN = slotSolidN[slot];
            int cN = slotCutoutN[slot];
            if (entryCount + n > maxEntries || rankSolid + sN > MAX_LAYER_RANK || rankCutout + cN > MAX_LAYER_RANK) {
                overflowed = true;
                return -1;
            }
            int k = emittedSlots;
            int gen = slotGen[slot];
            boolean match = prefixMatching
                    && k < prevEmittedSlots
                    && prevSlots[k] == slot
                    && prevSlotGens[k] == gen
                    && prevVisBits[k] == visBits;
            if (!match) {
                if (prefixMatching) {
                    prefixMatching = false;
                    firstDirtyEntry = entryCount;
                }
                writeClustered(slot, sN, cN, n, visBits, dstInts);
                ensurePrevCapacity(k + 1);
                prevSlots[k] = slot;
                prevSlotGens[k] = gen;
                prevVisBits[k] = visBits;
            }
            emittedSlots = k + 1;
            entryCount += n;
            rankSolid += sN;
            rankCutout += cN;
            totalQuads += slotTotalQuads[slot];
            return n;
        }
        return appendUnclustered(slot, visBits, dstInts);
    }

    private void writeClustered(int slot, int sN, int cN, int n, int visBits, IntBuffer dstInts) {
        int dstOff = entryCount << 2;
        if (compactDraws) {
            dstInts.put(dstOff, templatePool, slotTemplateOff[slot], n << 2);
            if (visBits != VIS_ONE_BITS) {
                for (int i = 0; i < n; i++) {
                    dstInts.put(dstOff + (i << 2) + 1, visBits);
                }
            }
            return;
        }
        if (sN > 0) {
            int id = slot << 1;
            int base = slotSolidBase[slot];
            int rank = rankSolid;
            for (int i = 0; i < sN; i++) {
                int p = dstOff + (i << 2);
                dstInts.put(p, id);
                dstInts.put(p + 1, visBits);
                dstInts.put(p + 2, (rank + i) << 16);
                dstInts.put(p + 3, base + i);
            }
            dstOff += sN << 2;
        }
        if (cN > 0) {
            int id = (slot << 1) + 1;
            int base = slotCutoutBase[slot];
            int rank = rankCutout;
            for (int i = 0; i < cN; i++) {
                int p = dstOff + (i << 2);
                dstInts.put(p, id);
                dstInts.put(p + 1, visBits);
                dstInts.put(p + 2, (rank + i) << 16);
                dstInts.put(p + 3, base + i);
            }
        }
    }

    private int appendUnclustered(int slot, int visBits, IntBuffer dstInts) {
        int sQ = slotSolidQuads[slot];
        int cQ = slotCutoutQuads[slot];
        int sN = sQ > 0 ? 1 : 0;
        int cN = cQ > 0 ? 1 : 0;
        int n = sN + cN;
        if (n == 0) return 0;
        if (entryCount + n > maxEntries || rankSolid + sN > MAX_LAYER_RANK || rankCutout + cN > MAX_LAYER_RANK) {
            overflowed = true;
            return -1;
        }
        int dstOff = entryCount << 2;
        if (sN != 0) {
            dstInts.put(dstOff, slot << 1);
            dstInts.put(dstOff + 1, visBits);
            dstInts.put(dstOff + 2, rankSolid << 16);
            dstInts.put(dstOff + 3, Integer.MIN_VALUE | sQ);
            dstOff += ENTRY_INTS;
        }
        if (cN != 0) {
            dstInts.put(dstOff, (slot << 1) + 1);
            dstInts.put(dstOff + 1, visBits);
            dstInts.put(dstOff + 2, rankCutout << 16);
            dstInts.put(dstOff + 3, Integer.MIN_VALUE | cQ);
        }
        entryCount += n;
        rankSolid += sN;
        rankCutout += cN;
        totalQuads += sQ + cQ;
        return n;
    }

    public void endSelection(boolean valid) {
        if (!valid || overflowed) {
            prevEmittedSlots = 0;
            prevClustered = false;
            gpuDirtyFrom = 0;
            if (entryCount > gpuDirtyTo) gpuDirtyTo = entryCount;
            return;
        }
        prevEmittedSlots = clustered ? emittedSlots : 0;
        prevClustered = clustered;
        prevCompactDraws = compactDraws;
        if (!prefixMatching) {
            if (firstDirtyEntry < gpuDirtyFrom) gpuDirtyFrom = firstDirtyEntry;
            if (entryCount > gpuDirtyTo) gpuDirtyTo = entryCount;
        }
    }

    public void patchVisibility(int emittedIdx, int entryStart, int entryLen, int visBits, IntBuffer dstInts) {
        if (entryLen <= 0) return;
        if (prevClustered && emittedIdx >= 0 && emittedIdx < prevEmittedSlots) {
            if (prevVisBits[emittedIdx] == visBits) return;
            prevVisBits[emittedIdx] = visBits;
        }
        int base = entryStart << 2;
        for (int i = 0; i < entryLen; i++) {
            dstInts.put(base + (i << 2) + 1, visBits);
        }
        if (entryStart < gpuDirtyFrom) gpuDirtyFrom = entryStart;
        int end = entryStart + entryLen;
        if (end > gpuDirtyTo) gpuDirtyTo = end;
    }

    public void markGpuPublished() {
        gpuDirtyFrom = Integer.MAX_VALUE;
        gpuDirtyTo = 0;
    }

    public int entryCount() { return entryCount; }
    public int emittedSlots() { return emittedSlots; }
    public int totalQuads() { return totalQuads; }
    public int drawCapacity() { return Math.max(rankSolid, rankCutout); }
    public boolean overflowed() { return overflowed; }
    public boolean prefixMatchedAll() { return prefixMatching; }
    public int gpuDirtyFrom() { return gpuDirtyFrom; }
    public int gpuDirtyTo() { return gpuDirtyTo; }
    public int templatePoolEntries() { return templatePool.length >>> 2; }
    public int templateLiveEntries() { return templateLiveEntries; }

    private int allocateTemplateEntries(int needed) {
        int cap = templatePool.length >>> 2;
        if (templateUsedEntries + needed > cap) {
            if (templateLiveEntries + needed <= (cap >>> 1)) {
                compactTemplates();
            } else {
                int target = Math.max(cap << 1, templateLiveEntries + needed);
                int nextCap = Integer.highestOneBit(Math.max(target - 1, 1)) << 1;
                if (nextCap <= 0 || nextCap > (Integer.MAX_VALUE >>> 2)) {
                    throw new OutOfMemoryError("ResidentSectionTable template pool overflow");
                }
                compactTemplatesInto(new int[nextCap << 2]);
            }
        }
        int off = templateUsedEntries;
        templateUsedEntries += needed;
        return off;
    }

    private void compactTemplates() {
        compactTemplatesInto(templatePool);
    }

    private void compactTemplatesInto(int[] dst) {
        int[] src = templatePool;
        int writeEntries = 0;
        if (dst == src) {

            int liveCount = 0;
            for (int s = 1; s < maxSlots; s++) {
                if (slotGen[s] != 0 && slotEntryCount[s] > 0) liveCount++;
            }
            long[] order = new long[liveCount];
            int idx = 0;
            for (int s = 1; s < maxSlots; s++) {
                if (slotGen[s] != 0 && slotEntryCount[s] > 0) {
                    order[idx++] = (((long) slotTemplateOff[s]) << 32) | (s & 0xFFFFFFFFL);
                }
            }
            Arrays.sort(order);
            for (int i = 0; i < liveCount; i++) {
                int s = (int) order[i];
                int n = slotEntryCount[s];
                int srcOff = slotTemplateOff[s];
                int dstOff = writeEntries << 2;
                if (srcOff != dstOff) {
                    System.arraycopy(src, srcOff, dst, dstOff, n << 2);
                    slotTemplateOff[s] = dstOff;
                }
                writeEntries += n;
            }
        } else {
            for (int s = 1; s < maxSlots; s++) {
                if (slotGen[s] == 0) continue;
                int n = slotEntryCount[s];
                if (n == 0) continue;
                int dstOff = writeEntries << 2;
                System.arraycopy(src, slotTemplateOff[s], dst, dstOff, n << 2);
                slotTemplateOff[s] = dstOff;
                writeEntries += n;
            }
            templatePool = dst;
        }
        templateUsedEntries = writeEntries;
    }

    private void ensurePrevCapacity(int required) {
        if (required <= prevSlots.length) return;
        int next = Math.max(prevSlots.length << 1, required);
        prevSlots = Arrays.copyOf(prevSlots, next);
        prevSlotGens = Arrays.copyOf(prevSlotGens, next);
        prevVisBits = Arrays.copyOf(prevVisBits, next);
    }
}
