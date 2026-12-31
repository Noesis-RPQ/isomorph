package dev.isomorph.core.l5;

public abstract sealed class PackedBitStorage
        permits PackedBitStorage.Bits4, PackedBitStorage.Bits5,
                PackedBitStorage.Bits6, PackedBitStorage.Bits8,
                PackedBitStorage.Generic {

    protected final long[] data;
    protected final int size;
    protected final int bits;
    protected final int valuesPerLong;

    protected PackedBitStorage(int bits, int size, int valuesPerLong, long[] data) {
        if (bits < 1 || bits > 32) {
            throw new IllegalArgumentException("bits must be in [1, 32]: " + bits);
        }
        if (size < 0) {
            throw new IllegalArgumentException("size must be >= 0: " + size);
        }
        int expectedLongs = longCount(bits, size);
        if (data != null) {
            if (data.length != expectedLongs) {
                throw new IllegalArgumentException("Expected long[" + expectedLongs + "], got " + data.length);
            }
            this.data = data;
        } else {
            this.data = new long[expectedLongs];
        }
        this.bits = bits;
        this.size = size;
        this.valuesPerLong = valuesPerLong;
    }

    public static int longCount(int bits, int size) {
        int vpl = 64 / bits;
        return size == 0 ? 0 : (size + vpl - 1) / vpl;
    }

    public static PackedBitStorage allocate(int bits, int size) {
        return wrap(bits, size, null);
    }

    public static PackedBitStorage wrap(int bits, int size, long[] backing) {
        return switch (bits) {
            case 4 -> new Bits4(size, backing);
            case 5 -> new Bits5(size, backing);
            case 6 -> new Bits6(size, backing);
            case 8 -> new Bits8(size, backing);
            default -> new Generic(bits, size, backing);
        };
    }

    public static final long RECIP_12 = 0xAAAAAAABL;
    public static final long RECIP_10 = 0xCCCCCCCDL;

    public static int get4(long[] data, int index) {
        return (int) ((data[index >>> 4] >>> ((index & 15) << 2)) & 0xFL);
    }

    public static void set4(long[] data, int index, int value) {
        int cell = index >>> 4;
        int shift = (index & 15) << 2;
        data[cell] = (data[cell] & ~(0xFL << shift)) | ((value & 0xFL) << shift);
    }

    public static int getAndSet4(long[] data, int index, int value) {
        int cell = index >>> 4;
        int shift = (index & 15) << 2;
        long old = data[cell];
        data[cell] = (old & ~(0xFL << shift)) | ((value & 0xFL) << shift);
        return (int) ((old >>> shift) & 0xFL);
    }

    public static int get5(long[] data, int index) {
        int cell = (int) ((index * RECIP_12) >>> 35);
        int shift = (index - cell * 12) * 5;
        return (int) ((data[cell] >>> shift) & 0x1FL);
    }

    public static void set5(long[] data, int index, int value) {
        int cell = (int) ((index * RECIP_12) >>> 35);
        int shift = (index - cell * 12) * 5;
        data[cell] = (data[cell] & ~(0x1FL << shift)) | ((value & 0x1FL) << shift);
    }

    public static int getAndSet5(long[] data, int index, int value) {
        int cell = (int) ((index * RECIP_12) >>> 35);
        int shift = (index - cell * 12) * 5;
        long old = data[cell];
        data[cell] = (old & ~(0x1FL << shift)) | ((value & 0x1FL) << shift);
        return (int) ((old >>> shift) & 0x1FL);
    }

    public static int get6(long[] data, int index) {
        int cell = (int) ((index * RECIP_10) >>> 35);
        int shift = (index - cell * 10) * 6;
        return (int) ((data[cell] >>> shift) & 0x3FL);
    }

    public static void set6(long[] data, int index, int value) {
        int cell = (int) ((index * RECIP_10) >>> 35);
        int shift = (index - cell * 10) * 6;
        data[cell] = (data[cell] & ~(0x3FL << shift)) | ((value & 0x3FL) << shift);
    }

    public static int getAndSet6(long[] data, int index, int value) {
        int cell = (int) ((index * RECIP_10) >>> 35);
        int shift = (index - cell * 10) * 6;
        long old = data[cell];
        data[cell] = (old & ~(0x3FL << shift)) | ((value & 0x3FL) << shift);
        return (int) ((old >>> shift) & 0x3FL);
    }

    public static int get8(long[] data, int index) {
        return (int) ((data[index >>> 3] >>> ((index & 7) << 3)) & 0xFFL);
    }

    public static void set8(long[] data, int index, int value) {
        int cell = index >>> 3;
        int shift = (index & 7) << 3;
        data[cell] = (data[cell] & ~(0xFFL << shift)) | ((value & 0xFFL) << shift);
    }

    public static int getAndSet8(long[] data, int index, int value) {
        int cell = index >>> 3;
        int shift = (index & 7) << 3;
        long old = data[cell];
        data[cell] = (old & ~(0xFFL << shift)) | ((value & 0xFFL) << shift);
        return (int) ((old >>> shift) & 0xFFL);
    }

    public static int getPow2(
            long[] data, int index, int bits, int mask, int perLongShift, int perLongMask) {
        int cell = index >>> perLongShift;
        int shift = (index & perLongMask) * bits;
        return (int) (data[cell] >>> shift) & mask;
    }

    public static int getPow2Bits(
            long[] data, int index, int bitsShift, int mask, int perLongShift, int perLongMask) {
        int cell = index >>> perLongShift;
        int shift = (index & perLongMask) << bitsShift;
        return (int) (data[cell] >>> shift) & mask;
    }

    public static void setPow2(
            long[] data, int index, int value, int bits, long mask, int perLongShift, int perLongMask) {
        int cell = index >>> perLongShift;
        int shift = (index & perLongMask) * bits;
        data[cell] = (data[cell] & ~(mask << shift)) | ((value & mask) << shift);
    }

    public static int getFixed(
            long[] data, int index, int bits, long mask,
            int mul, int add, int shift, int valuesPerLong) {
        long uMul = Integer.toUnsignedLong(mul);
        long uAdd = Integer.toUnsignedLong(add);
        int cell = (int) ((((long) index * uMul + uAdd) >>> 32) >>> shift);
        int bitOffset = (index - cell * valuesPerLong) * bits;
        return (int) ((data[cell] >>> bitOffset) & mask);
    }

    public static void setFixed(
            long[] data, int index, int value, int bits, long mask,
            int mul, int add, int shift, int valuesPerLong) {
        long uMul = Integer.toUnsignedLong(mul);
        long uAdd = Integer.toUnsignedLong(add);
        int cell = (int) ((((long) index * uMul + uAdd) >>> 32) >>> shift);
        int bitOffset = (index - cell * valuesPerLong) * bits;
        data[cell] = (data[cell] & ~(mask << bitOffset)) | ((value & mask) << bitOffset);
    }

    public static int getAndSetFixed(
            long[] data, int index, int value, int bits, long mask,
            int mul, int add, int shift, int valuesPerLong) {
        long uMul = Integer.toUnsignedLong(mul);
        long uAdd = Integer.toUnsignedLong(add);
        int cell = (int) ((((long) index * uMul + uAdd) >>> 32) >>> shift);
        int bitOffset = (index - cell * valuesPerLong) * bits;
        long old = data[cell];
        data[cell] = (old & ~(mask << bitOffset)) | ((value & mask) << bitOffset);
        return (int) ((old >>> bitOffset) & mask);
    }

    public static boolean isPow2ValuesPerLong(int bits) {
        int vpl = 64 / bits;
        return (vpl & (vpl - 1)) == 0;
    }

    public static void computeMagic(int valuesPerLong, int[] out3) {
        if (valuesPerLong < 1 || valuesPerLong > 64) {
            throw new IllegalArgumentException("valuesPerLong must be in [1, 64]: " + valuesPerLong);
        }
        if (valuesPerLong == 1) {
            out3[0] = 0xFFFF_FFFF;
            out3[1] = 0xFFFF_FFFF;
            out3[2] = 0;
            return;
        }
        if ((valuesPerLong & (valuesPerLong - 1)) == 0) {
            out3[0] = 0x8000_0000;
            out3[1] = 0;
            out3[2] = Integer.numberOfTrailingZeros(valuesPerLong) - 1;
            return;
        }
        long maxN = Integer.MAX_VALUE;
        for (int s = 0; s < 8; s++) {
            long p2 = 1L << (32 + s);
            long mulUp = (p2 + valuesPerLong - 1L) / valuesPerLong;
            if (mulUp <= 0xFFFF_FFFFL) {
                long err = mulUp * valuesPerLong - p2;
                if (maxN * err < p2) {
                    out3[0] = (int) mulUp;
                    out3[1] = 0;
                    out3[2] = s;
                    return;
                }
            }
            long mulDn = p2 / valuesPerLong;
            if (mulDn <= 0xFFFF_FFFFL) {
                long rem = p2 - mulDn * valuesPerLong;
                long maxQ = maxN / valuesPerLong;
                if (mulDn >= maxQ * rem) {
                    out3[0] = (int) mulDn;
                    out3[1] = (int) mulDn;
                    out3[2] = s;
                    return;
                }
            }
        }
        throw new IllegalStateException("No magic multiplier for valuesPerLong=" + valuesPerLong);
    }

    public static int cellIndexFixed(int index, int mul, int add, int shift) {
        return (int) ((((long) index * Integer.toUnsignedLong(mul) + Integer.toUnsignedLong(add)) >>> 32) >>> shift);
    }

    public static PackedBitStorage pack(int bits, int[] values) {
        PackedBitStorage storage = allocate(bits, values.length);
        storage.packFrom(values);
        return storage;
    }

    public final int bits() {
        return bits;
    }

    public final int size() {
        return size;
    }

    public final int valuesPerLong() {
        return valuesPerLong;
    }

    public final long[] raw() {
        return data;
    }

    public abstract int get(int index);

    public abstract void set(int index, int value);

    public abstract int getAndSet(int index, int value);

    public abstract void unpack(int[] dst);

    public void unpackRange(int start, int length, int[] dst, int dstOffset) {
        for (int i = 0; i < length; i++) {
            dst[dstOffset + i] = get(start + i);
        }
    }

    public void packFrom(int[] values) {
        if (values.length < size) {
            throw new IllegalArgumentException("values.length < size");
        }
        long mask = (1L << bits) - 1L;
        int vpl = valuesPerLong;
        int cell = 0;
        int i = 0;
        int fullLimit = size - vpl;
        while (i <= fullLimit) {
            long word = 0L;
            for (int j = vpl - 1; j >= 0; j--) {
                word = (word << bits) | (values[i + j] & mask);
            }
            data[cell++] = word;
            i += vpl;
        }
        int rem = size - i;
        if (rem > 0) {
            long word = 0L;
            for (int j = rem - 1; j >= 0; j--) {
                word = (word << bits) | (values[i + j] & mask);
            }
            data[cell] = word;
        }
    }

    public static final class Bits4 extends PackedBitStorage {
        private static final long MASK = 0xFL;

        Bits4(int size, long[] data) {
            super(4, size, 16, data);
        }

        @Override
        public int get(int index) {
            return (int) ((data[index >>> 4] >>> ((index & 15) << 2)) & MASK);
        }

        @Override
        public void set(int index, int value) {
            int cell = index >>> 4;
            int shift = (index & 15) << 2;
            data[cell] = (data[cell] & ~(MASK << shift)) | ((value & MASK) << shift);
        }

        @Override
        public int getAndSet(int index, int value) {
            int cell = index >>> 4;
            int shift = (index & 15) << 2;
            long old = data[cell];
            data[cell] = (old & ~(MASK << shift)) | ((value & MASK) << shift);
            return (int) ((old >>> shift) & MASK);
        }

        @Override
        public void unpack(int[] dst) {
            int fullWords = size >>> 4;
            int out = 0;
            for (int c = 0; c < fullWords; c++) {
                long w = data[c];
                dst[out]      = (int) (w & 0xFL);
                dst[out + 1]  = (int) ((w >>> 4) & 0xFL);
                dst[out + 2]  = (int) ((w >>> 8) & 0xFL);
                dst[out + 3]  = (int) ((w >>> 12) & 0xFL);
                dst[out + 4]  = (int) ((w >>> 16) & 0xFL);
                dst[out + 5]  = (int) ((w >>> 20) & 0xFL);
                dst[out + 6]  = (int) ((w >>> 24) & 0xFL);
                dst[out + 7]  = (int) ((w >>> 28) & 0xFL);
                dst[out + 8]  = (int) ((w >>> 32) & 0xFL);
                dst[out + 9]  = (int) ((w >>> 36) & 0xFL);
                dst[out + 10] = (int) ((w >>> 40) & 0xFL);
                dst[out + 11] = (int) ((w >>> 44) & 0xFL);
                dst[out + 12] = (int) ((w >>> 48) & 0xFL);
                dst[out + 13] = (int) ((w >>> 52) & 0xFL);
                dst[out + 14] = (int) ((w >>> 56) & 0xFL);
                dst[out + 15] = (int) ((w >>> 60) & 0xFL);
                out += 16;
            }
            if (out < size) {
                long w = data[fullWords];
                for (; out < size; out++, w >>>= 4) {
                    dst[out] = (int) (w & 0xFL);
                }
            }
        }
    }

    public static final class Bits5 extends PackedBitStorage {
        private static final long MASK = 0x1FL;

        private static final long RECIP_12 = 0xAAAAAAABL;

        Bits5(int size, long[] data) {
            super(5, size, 12, data);
        }

        @Override
        public int get(int index) {
            int cell = (int) ((index * RECIP_12) >>> 35);
            int shift = (index - cell * 12) * 5;
            return (int) ((data[cell] >>> shift) & MASK);
        }

        @Override
        public void set(int index, int value) {
            int cell = (int) ((index * RECIP_12) >>> 35);
            int shift = (index - cell * 12) * 5;
            data[cell] = (data[cell] & ~(MASK << shift)) | ((value & MASK) << shift);
        }

        @Override
        public int getAndSet(int index, int value) {
            int cell = (int) ((index * RECIP_12) >>> 35);
            int shift = (index - cell * 12) * 5;
            long old = data[cell];
            data[cell] = (old & ~(MASK << shift)) | ((value & MASK) << shift);
            return (int) ((old >>> shift) & MASK);
        }

        @Override
        public void unpack(int[] dst) {
            int fullWords = size / 12;
            int out = 0;
            for (int c = 0; c < fullWords; c++) {
                long w = data[c];
                dst[out]      = (int) (w & 0x1FL);
                dst[out + 1]  = (int) ((w >>> 5) & 0x1FL);
                dst[out + 2]  = (int) ((w >>> 10) & 0x1FL);
                dst[out + 3]  = (int) ((w >>> 15) & 0x1FL);
                dst[out + 4]  = (int) ((w >>> 20) & 0x1FL);
                dst[out + 5]  = (int) ((w >>> 25) & 0x1FL);
                dst[out + 6]  = (int) ((w >>> 30) & 0x1FL);
                dst[out + 7]  = (int) ((w >>> 35) & 0x1FL);
                dst[out + 8]  = (int) ((w >>> 40) & 0x1FL);
                dst[out + 9]  = (int) ((w >>> 45) & 0x1FL);
                dst[out + 10] = (int) ((w >>> 50) & 0x1FL);
                dst[out + 11] = (int) ((w >>> 55) & 0x1FL);
                out += 12;
            }
            if (out < size) {
                long w = data[fullWords];
                for (; out < size; out++, w >>>= 5) {
                    dst[out] = (int) (w & 0x1FL);
                }
            }
        }
    }

    public static final class Bits6 extends PackedBitStorage {
        private static final long MASK = 0x3FL;

        private static final long RECIP_10 = 0xCCCCCCCDL;

        Bits6(int size, long[] data) {
            super(6, size, 10, data);
        }

        @Override
        public int get(int index) {
            int cell = (int) ((index * RECIP_10) >>> 35);
            int shift = (index - cell * 10) * 6;
            return (int) ((data[cell] >>> shift) & MASK);
        }

        @Override
        public void set(int index, int value) {
            int cell = (int) ((index * RECIP_10) >>> 35);
            int shift = (index - cell * 10) * 6;
            data[cell] = (data[cell] & ~(MASK << shift)) | ((value & MASK) << shift);
        }

        @Override
        public int getAndSet(int index, int value) {
            int cell = (int) ((index * RECIP_10) >>> 35);
            int shift = (index - cell * 10) * 6;
            long old = data[cell];
            data[cell] = (old & ~(MASK << shift)) | ((value & MASK) << shift);
            return (int) ((old >>> shift) & MASK);
        }

        @Override
        public void unpack(int[] dst) {
            int fullWords = size / 10;
            int out = 0;
            for (int c = 0; c < fullWords; c++) {
                long w = data[c];
                dst[out]     = (int) (w & 0x3FL);
                dst[out + 1] = (int) ((w >>> 6) & 0x3FL);
                dst[out + 2] = (int) ((w >>> 12) & 0x3FL);
                dst[out + 3] = (int) ((w >>> 18) & 0x3FL);
                dst[out + 4] = (int) ((w >>> 24) & 0x3FL);
                dst[out + 5] = (int) ((w >>> 30) & 0x3FL);
                dst[out + 6] = (int) ((w >>> 36) & 0x3FL);
                dst[out + 7] = (int) ((w >>> 42) & 0x3FL);
                dst[out + 8] = (int) ((w >>> 48) & 0x3FL);
                dst[out + 9] = (int) ((w >>> 54) & 0x3FL);
                out += 10;
            }
            if (out < size) {
                long w = data[fullWords];
                for (; out < size; out++, w >>>= 6) {
                    dst[out] = (int) (w & 0x3FL);
                }
            }
        }
    }

    public static final class Bits8 extends PackedBitStorage {
        private static final long MASK = 0xFFL;

        Bits8(int size, long[] data) {
            super(8, size, 8, data);
        }

        @Override
        public int get(int index) {
            return (int) ((data[index >>> 3] >>> ((index & 7) << 3)) & MASK);
        }

        @Override
        public void set(int index, int value) {
            int cell = index >>> 3;
            int shift = (index & 7) << 3;
            data[cell] = (data[cell] & ~(MASK << shift)) | ((value & MASK) << shift);
        }

        @Override
        public int getAndSet(int index, int value) {
            int cell = index >>> 3;
            int shift = (index & 7) << 3;
            long old = data[cell];
            data[cell] = (old & ~(MASK << shift)) | ((value & MASK) << shift);
            return (int) ((old >>> shift) & MASK);
        }

        @Override
        public void unpack(int[] dst) {
            int fullWords = size >>> 3;
            int out = 0;
            for (int c = 0; c < fullWords; c++) {
                long w = data[c];
                dst[out]     = (int) (w & 0xFFL);
                dst[out + 1] = (int) ((w >>> 8) & 0xFFL);
                dst[out + 2] = (int) ((w >>> 16) & 0xFFL);
                dst[out + 3] = (int) ((w >>> 24) & 0xFFL);
                dst[out + 4] = (int) ((w >>> 32) & 0xFFL);
                dst[out + 5] = (int) ((w >>> 40) & 0xFFL);
                dst[out + 6] = (int) ((w >>> 48) & 0xFFL);
                dst[out + 7] = (int) ((w >>> 56) & 0xFFL);
                out += 8;
            }
            if (out < size) {
                long w = data[fullWords];
                for (; out < size; out++, w >>>= 8) {
                    dst[out] = (int) (w & 0xFFL);
                }
            }
        }
    }

    public static final class Generic extends PackedBitStorage {
        private final long mask;
        private final int pow2Shift;
        private final long recip64;

        Generic(int bits, int size, long[] data) {
            super(bits, size, 64 / bits, data);
            this.mask = (1L << bits) - 1L;
            int vpl = this.valuesPerLong;
            if ((vpl & (vpl - 1)) == 0) {
                this.pow2Shift = Integer.numberOfTrailingZeros(vpl);
                this.recip64 = 0L;
            } else {
                this.pow2Shift = -1;
                this.recip64 = Long.divideUnsigned(-1L, vpl) + 1L;
            }
        }

        private int cellOf(int index) {
            return pow2Shift >= 0
                    ? (index >>> pow2Shift)
                    : (int) Math.unsignedMultiplyHigh(index, recip64);
        }

        @Override
        public int get(int index) {
            int cell = cellOf(index);
            int shift = (index - cell * valuesPerLong) * bits;
            return (int) ((data[cell] >>> shift) & mask);
        }

        @Override
        public void set(int index, int value) {
            int cell = cellOf(index);
            int shift = (index - cell * valuesPerLong) * bits;
            data[cell] = (data[cell] & ~(mask << shift)) | ((value & mask) << shift);
        }

        @Override
        public int getAndSet(int index, int value) {
            int cell = cellOf(index);
            int shift = (index - cell * valuesPerLong) * bits;
            long old = data[cell];
            data[cell] = (old & ~(mask << shift)) | ((value & mask) << shift);
            return (int) ((old >>> shift) & mask);
        }

        @Override
        public void unpack(int[] dst) {
            int out = 0;
            int vpl = valuesPerLong;
            int b = bits;
            long m = mask;
            for (int c = 0; c < data.length && out < size; c++) {
                long w = data[c];
                int limit = Math.min(vpl, size - out);
                for (int j = 0; j < limit; j++) {
                    dst[out++] = (int) (w & m);
                    w >>>= b;
                }
            }
        }
    }
}
