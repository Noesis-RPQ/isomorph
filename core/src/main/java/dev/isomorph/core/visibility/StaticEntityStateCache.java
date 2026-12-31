package dev.isomorph.core.visibility;

import java.util.Arrays;

public final class StaticEntityStateCache {
    public static final int DEFAULT_CAPACITY = 4096;
    public static final int RESULT_HIT = 1;
    public static final int RESULT_MISS = 0;

    private static final int MAX_CAPACITY = 1 << 24;
    private static final int ORDER_HINT_MIN = 512;
    private static final int ORDER_HINT_MAX = 65_536;
    private static final int FIB_MUL_32 = 0x9E3779B9;
    private static final int EVICT_WINDOW_MASK = 31;

    private final int capacity;
    private final int mask;
    private final int shift;
    private final int evictMask;

    private final int[] ids;
    private final int[] slotGen;
    private final int[] tickCounts;
    private final long[] posHashHi;
    private final long[] posHashLo;
    private final int[] dataVersions;
    private final int[] lights;
    private final int[] extraFlags;

    private final int[] orderHint;
    private int orderCursor;
    private int orderValidLen;

    private int gen = 1;
    private int count;
    private int maxProbeDist;
    private int evictCursor;

    private long hits;
    private long misses;
    private long orderHintHits;

    public StaticEntityStateCache() {
        this(DEFAULT_CAPACITY);
    }

    public StaticEntityStateCache(int capacityPow2) {
        if (capacityPow2 <= 0 || capacityPow2 > MAX_CAPACITY) {
            throw new IllegalArgumentException(
                    "capacityPow2 must be in [1.." + MAX_CAPACITY + "]: " + capacityPow2);
        }
        int cap = 1;
        while (cap < capacityPow2) {
            cap <<= 1;
        }
        this.capacity = cap;
        this.mask = cap - 1;
        this.shift = 32 - Integer.numberOfTrailingZeros(cap);
        this.evictMask = Math.min(this.mask, EVICT_WINDOW_MASK);

        this.ids = new int[cap];
        this.slotGen = new int[cap];
        this.tickCounts = new int[cap];
        this.posHashHi = new long[cap];
        this.posHashLo = new long[cap];
        this.dataVersions = new int[cap];
        this.lights = new int[cap];
        this.extraFlags = new int[cap];

        int hintCap = Math.min(Math.max(cap, ORDER_HINT_MIN), ORDER_HINT_MAX);
        this.orderHint = new int[hintCap];
    }

    public void beginFrame() {
        this.orderValidLen = this.orderCursor;
        this.orderCursor = 0;
    }

    public int checkOrUpdate(
            int entityId, int tickCount, long posHashHi, long posHashLo,
            int dataVersion, int lightCoords, int extraFlags, int[] outSlot) {
        final int curGen = this.gen;
        final int cursor = this.orderCursor;
        if (cursor < this.orderValidLen) {
            final int hintSlot = this.orderHint[cursor];
            if (this.slotGen[hintSlot] == curGen && this.ids[hintSlot] == entityId) {
                this.orderHintHits++;
                this.orderCursor = cursor + 1;
                int intDiff = (this.tickCounts[hintSlot] ^ tickCount)
                        | (this.dataVersions[hintSlot] ^ dataVersion)
                        | (this.lights[hintSlot] ^ lightCoords)
                        | (this.extraFlags[hintSlot] ^ extraFlags);
                long longDiff = (this.posHashHi[hintSlot] ^ posHashHi)
                        | (this.posHashLo[hintSlot] ^ posHashLo);
                if ((intDiff | longDiff) == 0L) {
                    if (outSlot != null) {
                        outSlot[0] = hintSlot;
                    }
                    this.hits++;
                    return RESULT_HIT;
                }
                this.tickCounts[hintSlot] = tickCount;
                this.posHashHi[hintSlot] = posHashHi;
                this.posHashLo[hintSlot] = posHashLo;
                this.dataVersions[hintSlot] = dataVersion;
                this.lights[hintSlot] = lightCoords;
                this.extraFlags[hintSlot] = extraFlags;
                if (outSlot != null) {
                    outSlot[0] = hintSlot;
                }
                this.misses++;
                return RESULT_MISS;
            }
        }
        return checkOrUpdateHashed(
                entityId, tickCount, posHashHi, posHashLo,
                dataVersion, lightCoords, extraFlags, outSlot, curGen);
    }

    private int checkOrUpdateHashed(
            int entityId, int tickCount, long posHashHi, long posHashLo,
            int dataVersion, int lightCoords, int extraFlags, int[] outSlot, int curGen) {
        final int base = hashSlot(entityId);
        final int msk = this.mask;
        final int cap = this.capacity;
        final int[] sGen = this.slotGen;
        final int[] keyIds = this.ids;
        final int maxDist = this.maxProbeDist;

        if (this.count == cap) {
            int limit = Math.min(maxDist, msk);
            int slot = base;
            for (int p = 0; p <= limit; p++) {
                if (keyIds[slot] == entityId) {
                    return finishExistingSlot(
                            slot, tickCount, posHashHi, posHashLo,
                            dataVersion, lightCoords, extraFlags, outSlot);
                }
                slot = (slot + 1) & msk;
            }
            int evictDist = this.evictCursor++ & this.evictMask;
            int chosen = (base + evictDist) & msk;
            if (evictDist > maxDist) {
                this.maxProbeDist = evictDist;
            }
            writeNewSlot(chosen, entityId, curGen, tickCount, posHashHi, posHashLo,
                    dataVersion, lightCoords, extraFlags, outSlot);
            return RESULT_MISS;
        }

        final int tombGen = -curGen;
        int firstTombstone = -1;
        int firstTombDist = 0;
        int chosen = -1;
        int chosenDist = 0;
        int slot = base;

        for (int p = 0; p < cap; p++) {
            int sg = sGen[slot];
            if (sg == curGen) {
                if (p <= maxDist && keyIds[slot] == entityId) {
                    return finishExistingSlot(
                            slot, tickCount, posHashHi, posHashLo,
                            dataVersion, lightCoords, extraFlags, outSlot);
                }
                if (p >= maxDist && firstTombstone >= 0) {
                    break;
                }
            } else if (sg == tombGen) {
                if (firstTombstone < 0) {
                    firstTombstone = slot;
                    firstTombDist = p;
                }
                if (p >= maxDist) {
                    break;
                }
            } else {
                if (firstTombstone < 0) {
                    chosen = slot;
                    chosenDist = p;
                }
                break;
            }
            slot = (slot + 1) & msk;
        }

        if (chosen < 0) {
            chosen = firstTombstone;
            chosenDist = firstTombDist;
        }
        if (chosenDist > maxDist) {
            this.maxProbeDist = chosenDist;
        }
        this.count++;
        writeNewSlot(chosen, entityId, curGen, tickCount, posHashHi, posHashLo,
                dataVersion, lightCoords, extraFlags, outSlot);
        return RESULT_MISS;
    }

    private int finishExistingSlot(
            int slot, int tickCount, long posHashHi, long posHashLo,
            int dataVersion, int lightCoords, int extraFlags, int[] outSlot) {
        recordOrderHint(slot);
        int intDiff = (this.tickCounts[slot] ^ tickCount)
                | (this.dataVersions[slot] ^ dataVersion)
                | (this.lights[slot] ^ lightCoords)
                | (this.extraFlags[slot] ^ extraFlags);
        long longDiff = (this.posHashHi[slot] ^ posHashHi)
                | (this.posHashLo[slot] ^ posHashLo);
        if ((intDiff | longDiff) == 0L) {
            if (outSlot != null) {
                outSlot[0] = slot;
            }
            this.hits++;
            return RESULT_HIT;
        }
        this.tickCounts[slot] = tickCount;
        this.posHashHi[slot] = posHashHi;
        this.posHashLo[slot] = posHashLo;
        this.dataVersions[slot] = dataVersion;
        this.lights[slot] = lightCoords;
        this.extraFlags[slot] = extraFlags;
        if (outSlot != null) {
            outSlot[0] = slot;
        }
        this.misses++;
        return RESULT_MISS;
    }

    private void writeNewSlot(
            int slot, int entityId, int curGen, int tickCount, long posHashHi, long posHashLo,
            int dataVersion, int lightCoords, int extraFlags, int[] outSlot) {
        this.ids[slot] = entityId;
        this.slotGen[slot] = curGen;
        this.tickCounts[slot] = tickCount;
        this.posHashHi[slot] = posHashHi;
        this.posHashLo[slot] = posHashLo;
        this.dataVersions[slot] = dataVersion;
        this.lights[slot] = lightCoords;
        this.extraFlags[slot] = extraFlags;
        recordOrderHint(slot);
        if (outSlot != null) {
            outSlot[0] = slot;
        }
        this.misses++;
    }

    private void recordOrderHint(int slot) {
        int cur = this.orderCursor;
        int[] hint = this.orderHint;
        if (cur < hint.length) {
            hint[cur] = slot;
            this.orderCursor = cur + 1;
        }
    }

    public void invalidate() {
        int nextGen = this.gen + 1;
        if (nextGen <= 0) {
            Arrays.fill(this.slotGen, 0);
            nextGen = 1;
        }
        this.gen = nextGen;
        this.count = 0;
        this.maxProbeDist = 0;
        this.orderCursor = 0;
        this.orderValidLen = 0;
        this.evictCursor = 0;
    }

    public boolean invalidateEntity(int entityId) {
        final int curGen = this.gen;
        final int tombGen = -curGen;
        final int[] sGen = this.slotGen;
        final int[] keyIds = this.ids;
        final int msk = this.mask;
        final int limit = Math.min(this.maxProbeDist, msk);
        int slot = hashSlot(entityId);
        for (int p = 0; p <= limit; p++) {
            int sg = sGen[slot];
            if (sg == curGen) {
                if (keyIds[slot] == entityId) {
                    sGen[slot] = tombGen;
                    this.count--;
                    return true;
                }
            } else if (sg != tombGen) {
                return false;
            }
            slot = (slot + 1) & msk;
        }
        return false;
    }

    public int hashSlot(int entityId) {
        int h = (entityId ^ (entityId >>> 16)) * FIB_MUL_32;
        return (h >>> this.shift) & this.mask;
    }

    public int capacity() {
        return this.capacity;
    }

    public int size() {
        return this.count;
    }

    public int generation() {
        return this.gen;
    }

    public boolean isSlotValid(int slot) {
        return (slot & ~this.mask) == 0 && this.slotGen[slot] == this.gen;
    }

    public int entityIdAt(int slot) {
        return this.ids[slot];
    }

    public long hits() {
        return this.hits;
    }

    public long misses() {
        return this.misses;
    }

    public long orderHintHits() {
        return this.orderHintHits;
    }

    public void resetStats() {
        this.hits = 0L;
        this.misses = 0L;
        this.orderHintHits = 0L;
    }
}
