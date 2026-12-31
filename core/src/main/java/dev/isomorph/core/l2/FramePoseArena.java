package dev.isomorph.core.l2;

import java.util.Arrays;

public final class FramePoseArena {
    public static final int MAT4_FLOATS = 16;
    public static final int MAT3_FLOATS = 9;

    private static final int MAX_CAPACITY = (Integer.MAX_VALUE - 8) / MAT4_FLOATS;
    private static final float[] EMPTY_FLOATS = new float[0];
    private static final byte[] EMPTY_BYTES = new byte[0];
    private static final int[] EMPTY_INTS = new int[0];

    private float[] mat4;
    private float[] mat3;
    private byte[] flags;
    private int[] bucketIds;
    private int capacity;
    private int count;
    private boolean hasPoseMeta;

    public FramePoseArena() {
        this(256, true);
    }

    public FramePoseArena(int initialCapacity) {
        this(initialCapacity, true);
    }

    public FramePoseArena(int initialCapacity, boolean includeMat3AndMeta) {
        if (initialCapacity <= 0 || initialCapacity > MAX_CAPACITY) {
            throw new IllegalArgumentException(
                    "initialCapacity must be in [1, " + MAX_CAPACITY + "]: " + initialCapacity);
        }
        this.capacity = initialCapacity;
        this.mat4 = new float[initialCapacity * MAT4_FLOATS];
        this.hasPoseMeta = includeMat3AndMeta;
        if (includeMat3AndMeta) {
            this.mat3 = new float[initialCapacity * MAT3_FLOATS];
            this.flags = new byte[initialCapacity];
            this.bucketIds = new int[initialCapacity];
        } else {
            this.mat3 = EMPTY_FLOATS;
            this.flags = EMPTY_BYTES;
            this.bucketIds = EMPTY_INTS;
        }
    }

    public static FramePoseArena matrix4Only(int initialCapacity) {
        return new FramePoseArena(initialCapacity, false);
    }

    public int appendModelPose(
            float m00, float m01, float m02, float m03,
            float m10, float m11, float m12, float m13,
            float m20, float m21, float m22, float m23,
            float m30, float m31, float m32, float m33,
            float n00, float n01, float n02,
            float n10, float n11, float n12,
            float n20, float n21, float n22,
            byte flags, int bucketId) {
        int idx = this.count;
        if (!this.hasPoseMeta) {
            enablePoseMeta();
        }
        if (idx == this.capacity) {
            grow();
        }
        float[] m4 = this.mat4;
        int o4 = idx << 4;
        m4[o4]      = m00;
        m4[o4 + 1]  = m01;
        m4[o4 + 2]  = m02;
        m4[o4 + 3]  = m03;
        m4[o4 + 4]  = m10;
        m4[o4 + 5]  = m11;
        m4[o4 + 6]  = m12;
        m4[o4 + 7]  = m13;
        m4[o4 + 8]  = m20;
        m4[o4 + 9]  = m21;
        m4[o4 + 10] = m22;
        m4[o4 + 11] = m23;
        m4[o4 + 12] = m30;
        m4[o4 + 13] = m31;
        m4[o4 + 14] = m32;
        m4[o4 + 15] = m33;

        float[] m3 = this.mat3;
        int o3 = idx * MAT3_FLOATS;
        m3[o3]     = n00;
        m3[o3 + 1] = n01;
        m3[o3 + 2] = n02;
        m3[o3 + 3] = n10;
        m3[o3 + 4] = n11;
        m3[o3 + 5] = n12;
        m3[o3 + 6] = n20;
        m3[o3 + 7] = n21;
        m3[o3 + 8] = n22;

        this.flags[idx] = flags;
        this.bucketIds[idx] = bucketId;
        this.count = idx + 1;
        return idx;
    }

    public int appendMatrix4(
            float m00, float m01, float m02, float m03,
            float m10, float m11, float m12, float m13,
            float m20, float m21, float m22, float m23,
            float m30, float m31, float m32, float m33) {
        int idx = this.count;
        if (idx == this.capacity) {
            grow();
        }
        float[] m4 = this.mat4;
        int o4 = idx << 4;
        m4[o4]      = m00;
        m4[o4 + 1]  = m01;
        m4[o4 + 2]  = m02;
        m4[o4 + 3]  = m03;
        m4[o4 + 4]  = m10;
        m4[o4 + 5]  = m11;
        m4[o4 + 6]  = m12;
        m4[o4 + 7]  = m13;
        m4[o4 + 8]  = m20;
        m4[o4 + 9]  = m21;
        m4[o4 + 10] = m22;
        m4[o4 + 11] = m23;
        m4[o4 + 12] = m30;
        m4[o4 + 13] = m31;
        m4[o4 + 14] = m32;
        m4[o4 + 15] = m33;
        this.count = idx + 1;
        return idx;
    }

    public float[] mat4Data() {
        return this.mat4;
    }

    public float[] mat3Data() {
        return this.mat3;
    }

    public byte[] flags() {
        return this.flags;
    }

    public int[] bucketIds() {
        return this.bucketIds;
    }

    public int count() {
        return this.count;
    }

    public int capacity() {
        return this.capacity;
    }

    public boolean isEmpty() {
        return this.count == 0;
    }

    public void clear() {
        this.count = 0;
    }

    public void ensureCapacity(int minCapacity) {
        if (minCapacity <= this.capacity) {
            return;
        }
        if (minCapacity > MAX_CAPACITY) {
            throw new OutOfMemoryError("FramePoseArena capacity overflow: " + minCapacity);
        }
        int newCap = this.capacity;
        while (newCap < minCapacity) {
            int doubled = newCap << 1;
            if (doubled <= 0 || doubled > MAX_CAPACITY) {
                newCap = MAX_CAPACITY;
                break;
            }
            newCap = doubled;
        }
        resize(newCap);
    }

    public int groupByBucket(int bucketCount, int[] countsScratch, int[] outOrder) {
        return groupByBucket(this.bucketIds, this.count, bucketCount, countsScratch, outOrder);
    }

    public static int groupByBucket(
            int[] bucketIds, int count, int bucketCount, int[] countsScratch, int[] outOrder) {
        if (count <= 0) {
            return 0;
        }
        if (bucketCount <= 0) {
            throw new IllegalArgumentException("bucketCount must be positive when count > 0: " + bucketCount);
        }
        if (count > bucketIds.length || count > outOrder.length) {
            throw new IndexOutOfBoundsException("count=" + count);
        }
        if (bucketCount > countsScratch.length) {
            throw new IndexOutOfBoundsException("bucketCount=" + bucketCount);
        }

        Arrays.fill(countsScratch, 0, bucketCount, 0);

        for (int i = 0; i < count; i++) {
            int b = bucketIds[i];
            if (Integer.compareUnsigned(b, bucketCount) >= 0) {
                throw new IllegalArgumentException(
                        "bucketId out of range [0, " + bucketCount + "): " + b);
            }
            countsScratch[b]++;
        }

        int offset = 0;
        int nonEmptyBuckets = 0;
        int lastNonEmpty = -1;
        for (int b = 0; b < bucketCount; b++) {
            int c = countsScratch[b];
            countsScratch[b] = offset;
            if (c != 0) {
                offset += c;
                nonEmptyBuckets++;
                lastNonEmpty = b;
            }
        }

        if (nonEmptyBuckets == 1) {
            for (int i = 0; i < count; i++) {
                outOrder[i] = i;
            }
            countsScratch[lastNonEmpty] = count;
            return 1;
        }

        for (int i = 0; i < count; i++) {
            int b = bucketIds[i];
            outOrder[countsScratch[b]++] = i;
        }
        return nonEmptyBuckets;
    }

    private void enablePoseMeta() {
        int cap = this.capacity;
        this.mat3 = new float[cap * MAT3_FLOATS];
        this.flags = new byte[cap];
        this.bucketIds = new int[cap];
        this.hasPoseMeta = true;
    }

    private void grow() {
        int cap = this.capacity;
        if (cap >= MAX_CAPACITY) {
            throw new OutOfMemoryError("FramePoseArena capacity overflow: " + cap);
        }
        int newCap = cap << 1;
        if (newCap <= 0 || newCap > MAX_CAPACITY) {
            newCap = MAX_CAPACITY;
        }
        resize(newCap);
    }

    private void resize(int newCap) {
        this.mat4 = Arrays.copyOf(this.mat4, newCap * MAT4_FLOATS);
        if (this.hasPoseMeta) {
            this.mat3 = Arrays.copyOf(this.mat3, newCap * MAT3_FLOATS);
            this.flags = Arrays.copyOf(this.flags, newCap);
            this.bucketIds = Arrays.copyOf(this.bucketIds, newCap);
        }
        this.capacity = newCap;
    }
}
