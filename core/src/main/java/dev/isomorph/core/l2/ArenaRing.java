package dev.isomorph.core.l2;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

public final class ArenaRing {
    public static final int CACHE_LINE_BYTES = 64;
    private static final int ALIGN_MASK = CACHE_LINE_BYTES - 1;

    private final ByteBuffer[] slots;
    private final int slotCapacity;
    private int currentSlot;
    private int cursor;

    public ArenaRing(int slotCount, int slotCapacity) {
        if (slotCount <= 0 || slotCount > 16) {
            throw new IllegalArgumentException("slotCount must be in 1..16: " + slotCount);
        }
        if (slotCapacity <= 0) {
            throw new IllegalArgumentException("slotCapacity must be positive: " + slotCapacity);
        }
        this.slotCapacity = alignUp(slotCapacity);
        this.slots = new ByteBuffer[slotCount];
        for (int i = 0; i < slotCount; i++) {
            this.slots[i] = ByteBuffer.allocateDirect(this.slotCapacity).order(ByteOrder.nativeOrder());
        }
    }

    public static int alignUp(int bytes) {
        return (bytes + ALIGN_MASK) & ~ALIGN_MASK;
    }

    public void beginFrame() {
        currentSlot++;
        if (currentSlot == slots.length) {
            currentSlot = 0;
        }
        cursor = 0;
    }

    public ByteBuffer backingBuffer() {
        return slots[currentSlot];
    }

    public int reserve(int byteCount) {
        if (byteCount < 0) {
            return -1;
        }
        int aligned = alignUp(byteCount);
        if (aligned < 0 || cursor > slotCapacity - aligned) {
            return -1;
        }
        int offset = cursor;
        cursor = offset + aligned;
        return offset;
    }

    public int slotCapacity() {
        return slotCapacity;
    }

    public int slotCount() {
        return slots.length;
    }

    public int currentSlot() {
        return currentSlot;
    }

    public int usedBytes() {
        return cursor;
    }
}
