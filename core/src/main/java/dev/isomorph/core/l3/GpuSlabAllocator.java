package dev.isomorph.core.l3;

import dev.isomorph.core.l0.SimdCaps;
import java.util.Arrays;

public final class GpuSlabAllocator {
    public static final long INVALID = -1L;

    private final int totalSlots;
    private final int minBlockSlots;
    private final int minOrderShift;
    private final int maxOrder;
    private final int leafCount;

    private final int[] freeHead;
    private final int[] nextFree;
    private final int[] prevFree;
    private final byte[] nodeState;
    private final byte[] nodeOrder;

    private long[] retireHandles;
    private long[] retireFrames;
    private int retireHead;
    private int retireTail;
    private int retireCount;

    private int usedSlots;
    private int peakUsedSlots;
    private int liveAllocations;

    public GpuSlabAllocator(int totalSlotsPow2, int minBlockSlotsPow2) {
        if (!SimdCaps.isPowerOfTwo(totalSlotsPow2) || !SimdCaps.isPowerOfTwo(minBlockSlotsPow2)
                || minBlockSlotsPow2 < 1 || totalSlotsPow2 < minBlockSlotsPow2) {
            throw new IllegalArgumentException("Invalid buddy sizes: total=" + totalSlotsPow2 + " min=" + minBlockSlotsPow2);
        }
        this.totalSlots = totalSlotsPow2;
        this.minBlockSlots = minBlockSlotsPow2;
        this.minOrderShift = Integer.numberOfTrailingZeros(minBlockSlotsPow2);
        this.leafCount = totalSlotsPow2 >>> this.minOrderShift;
        this.maxOrder = Integer.numberOfTrailingZeros(this.leafCount);

        this.freeHead = new int[maxOrder + 1];
        Arrays.fill(this.freeHead, -1);
        this.nextFree = new int[leafCount];
        this.prevFree = new int[leafCount];
        this.nodeState = new byte[leafCount];
        this.nodeOrder = new byte[leafCount];
        Arrays.fill(this.nextFree, -1);
        Arrays.fill(this.prevFree, -1);

        pushFree(maxOrder, 0);

        this.retireHandles = new long[1024];
        this.retireFrames = new long[1024];
    }

    public long alloc(int requiredSlots) {
        if (requiredSlots <= 0 || requiredSlots > totalSlots) {
            return INVALID;
        }
        int order = orderForSlots(requiredSlots);
        int foundOrder = -1;
        for (int o = order; o <= maxOrder; o++) {
            if (freeHead[o] != -1) {
                foundOrder = o;
                break;
            }
        }
        if (foundOrder < 0) {
            return INVALID;
        }

        int idx = popFree(foundOrder);

        while (foundOrder > order) {
            foundOrder--;
            int buddyIdx = idx + (1 << foundOrder);
            pushFree(foundOrder, buddyIdx);
        }

        int blockSlots = minBlockSlots << order;
        usedSlots += blockSlots;
        if (usedSlots > peakUsedSlots) {
            peakUsedSlots = usedSlots;
        }
        liveAllocations++;
        int slotOffset = idx << minOrderShift;
        return packHandle(slotOffset, order);
    }

    public void retire(long handle, long retireFrame) {
        if (handle == INVALID) {
            return;
        }
        if (retireCount == retireHandles.length) {
            growRetireRing();
        }
        retireHandles[retireTail] = handle;
        retireFrames[retireTail] = retireFrame;
        retireTail = (retireTail + 1) & (retireHandles.length - 1);
        retireCount++;
    }

    public int reclaim(long completedGpuFrame) {
        int reclaimed = 0;
        int mask = retireHandles.length - 1;
        while (retireCount > 0 && retireFrames[retireHead] <= completedGpuFrame) {
            long h = retireHandles[retireHead];
            retireHead = (retireHead + 1) & mask;
            retireCount--;
            freeImmediate(h);
            reclaimed++;
        }
        return reclaimed;
    }

    public void freeImmediate(long handle) {
        if (handle == INVALID) {
            return;
        }
        int slotOffset = handleOffset(handle);
        int order = handleOrder(handle);
        int idx = slotOffset >>> minOrderShift;
        int blockSlots = minBlockSlots << order;
        usedSlots -= blockSlots;
        liveAllocations--;

        while (order < maxOrder) {
            int buddyIdx = idx ^ (1 << order);
            if (nodeState[buddyIdx] == 1 && (nodeOrder[buddyIdx] & 0xFF) == order) {
                removeFree(order, buddyIdx);
                idx = Math.min(idx, buddyIdx);
                order++;
            } else {
                break;
            }
        }
        pushFree(order, idx);
    }

    private int orderForSlots(int slots) {
        int blocks = (slots + minBlockSlots - 1) >>> minOrderShift;
        if (blocks <= 1) {
            return 0;
        }
        return 32 - Integer.numberOfLeadingZeros(blocks - 1);
    }

    private void pushFree(int order, int idx) {
        int head = freeHead[order];
        prevFree[idx] = -1;
        nextFree[idx] = head;
        if (head != -1) {
            prevFree[head] = idx;
        }
        freeHead[order] = idx;
        nodeState[idx] = 1;
        nodeOrder[idx] = (byte) order;
    }

    private int popFree(int order) {
        int idx = freeHead[order];
        int next = nextFree[idx];
        freeHead[order] = next;
        if (next != -1) {
            prevFree[next] = -1;
        }
        nextFree[idx] = -1;
        prevFree[idx] = -1;
        nodeState[idx] = 0;
        return idx;
    }

    private void removeFree(int order, int idx) {
        int prev = prevFree[idx];
        int next = nextFree[idx];
        if (prev != -1) {
            nextFree[prev] = next;
        } else {
            freeHead[order] = next;
        }
        if (next != -1) {
            prevFree[next] = prev;
        }
        nextFree[idx] = -1;
        prevFree[idx] = -1;
        nodeState[idx] = 0;
    }

    private void growRetireRing() {
        int oldCap = retireHandles.length;
        int newCap = oldCap << 1;
        long[] nh = new long[newCap];
        long[] nf = new long[newCap];
        int mask = oldCap - 1;
        for (int i = 0; i < retireCount; i++) {
            int p = (retireHead + i) & mask;
            nh[i] = retireHandles[p];
            nf[i] = retireFrames[p];
        }
        retireHandles = nh;
        retireFrames = nf;
        retireHead = 0;
        retireTail = retireCount;
    }

    public static long packHandle(int slotOffset, int order) {
        return ((long) order << 32) | (slotOffset & 0xFFFFFFFFL);
    }

    public static int handleOffset(long handle) { return (int) handle; }
    public static int handleOrder(long handle) { return (int) (handle >>> 32); }
    public int handleSlots(long handle) { return minBlockSlots << handleOrder(handle); }

    public int totalSlots() { return totalSlots; }
    public int usedSlots() { return usedSlots; }
    public int peakUsedSlots() { return peakUsedSlots; }
    public int liveAllocations() { return liveAllocations; }
    public int pendingRetirements() { return retireCount; }
}
