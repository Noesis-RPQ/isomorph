package dev.isomorph.core.l0;

import jdk.incubator.vector.FloatVector;
import jdk.incubator.vector.IntVector;
import jdk.incubator.vector.VectorSpecies;

public final class SimdCaps {
    public static final boolean HAS_VECTOR_API =
            ModuleLayer.boot().findModule("jdk.incubator.vector").isPresent();
    public static final int FLOAT_LANES = HAS_VECTOR_API ? Holder.FLOAT_LANES : 1;
    public static final int INT_LANES = HAS_VECTOR_API ? Holder.INT_LANES : 1;
    public static final int VECTOR_BITS = HAS_VECTOR_API ? Holder.VECTOR_BITS : 32;
    public static final boolean HAS_SIMD = HAS_VECTOR_API && FLOAT_LANES >= 4;

    private SimdCaps() {}

    private static final class Holder {
        static final VectorSpecies<Float> FLOAT_SPECIES = FloatVector.SPECIES_PREFERRED;
        static final VectorSpecies<Integer> INT_SPECIES = IntVector.SPECIES_PREFERRED;
        static final int FLOAT_LANES = FLOAT_SPECIES.length();
        static final int INT_LANES = INT_SPECIES.length();
        static final int VECTOR_BITS = FLOAT_SPECIES.vectorBitSize();
    }

    public static VectorSpecies<Float> floatSpecies() {
        return Holder.FLOAT_SPECIES;
    }

    public static VectorSpecies<Integer> intSpecies() {
        return Holder.INT_SPECIES;
    }

    public static int alignUp64(int bytes) {
        return (bytes + 63) & ~63;
    }

    public static boolean isPowerOfTwo(int value) {
        return value > 0 && (value & (value - 1)) == 0;
    }

    public static int clamp(int value, int min, int max) {
        return Math.min(max, Math.max(min, value));
    }

    public static float clamp(float value, float min, float max) {
        return Math.min(max, Math.max(min, value));
    }
}
