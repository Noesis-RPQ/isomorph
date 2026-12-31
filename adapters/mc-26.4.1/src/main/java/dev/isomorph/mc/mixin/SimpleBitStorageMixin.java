package dev.isomorph.mc.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.isomorph.core.l5.PackedBitStorage;
import dev.isomorph.mc.IsomorphClient;
import net.minecraft.util.SimpleBitStorage;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SimpleBitStorage.class)
public final class SimpleBitStorageMixin {
    @Shadow @Final private long[] data;
    @Shadow @Final private int bits;
    @Shadow @Final private int size;
    @Shadow @Final private long mask;
    @Shadow @Final private int valuesPerLong;
    @Shadow @Final private int divideMul;
    @Shadow @Final private int divideAdd;
    @Shadow @Final private int divideShift;

    @Unique private int isomorph$pow2Shift;
    @Unique private int isomorph$pow2Mask;
    @Unique private int isomorph$bitsShift;
    @Unique private PackedBitStorage isomorph$fast;

    @Inject(method = "<init>(II[J)V", at = @At("TAIL"))
    private void isomorph$initFast(int bits, int size, long[] backing, CallbackInfo ci) {
        int b = this.bits;
        if (b > 0 && b <= 64 && (b & (b - 1)) == 0) {
            int bShift = Integer.numberOfTrailingZeros(b);
            int pShift = 6 - bShift;
            this.isomorph$bitsShift = bShift;
            this.isomorph$pow2Shift = pShift;
            this.isomorph$pow2Mask = (1 << pShift) - 1;
        } else {
            this.isomorph$pow2Shift = -1;
            this.isomorph$pow2Mask = 0;
            this.isomorph$bitsShift = 0;
        }
    }

    @WrapMethod(method = "get")
    private int isomorph$fastGet(int index, Operation<Integer> original) {
        if (IsomorphClient.enabled && Integer.compareUnsigned(index, this.size) < 0) {
            int s = this.isomorph$pow2Shift;
            if (s >= 0) {
                int bitOff = (index & this.isomorph$pow2Mask) << this.isomorph$bitsShift;
                return (int) ((this.data[index >>> s] >>> bitOff) & this.mask);
            }
            int cell = (int) ((Integer.toUnsignedLong(index) * Integer.toUnsignedLong(this.divideMul)
                    + Integer.toUnsignedLong(this.divideAdd)) >>> 32 >>> this.divideShift);
            int bitOff = (index - cell * this.valuesPerLong) * this.bits;
            return (int) ((this.data[cell] >>> bitOff) & this.mask);
        }
        return original.call(index);
    }

    @WrapMethod(method = "set")
    private void isomorph$fastSet(int index, int value, Operation<Void> original) {
        if (IsomorphClient.enabled && Integer.compareUnsigned(index, this.size) < 0
                && value >= 0 && (long) value <= this.mask) {
            int s = this.isomorph$pow2Shift;
            int cell;
            int bitOff;
            if (s >= 0) {
                cell = index >>> s;
                bitOff = (index & this.isomorph$pow2Mask) << this.isomorph$bitsShift;
            } else {
                cell = (int) ((Integer.toUnsignedLong(index) * Integer.toUnsignedLong(this.divideMul)
                        + Integer.toUnsignedLong(this.divideAdd)) >>> 32 >>> this.divideShift);
                bitOff = (index - cell * this.valuesPerLong) * this.bits;
            }
            long[] d = this.data;
            d[cell] = (d[cell] & ~(this.mask << bitOff)) | (((long) value & this.mask) << bitOff);
            return;
        }
        original.call(index, value);
    }

    @WrapMethod(method = "getAndSet")
    private int isomorph$fastGetAndSet(int index, int value, Operation<Integer> original) {
        if (IsomorphClient.enabled && Integer.compareUnsigned(index, this.size) < 0
                && value >= 0 && (long) value <= this.mask) {
            int s = this.isomorph$pow2Shift;
            int cell;
            int bitOff;
            if (s >= 0) {
                cell = index >>> s;
                bitOff = (index & this.isomorph$pow2Mask) << this.isomorph$bitsShift;
            } else {
                cell = (int) ((Integer.toUnsignedLong(index) * Integer.toUnsignedLong(this.divideMul)
                        + Integer.toUnsignedLong(this.divideAdd)) >>> 32 >>> this.divideShift);
                bitOff = (index - cell * this.valuesPerLong) * this.bits;
            }
            long[] d = this.data;
            long prev = d[cell];
            d[cell] = (prev & ~(this.mask << bitOff)) | (((long) value & this.mask) << bitOff);
            return (int) ((prev >>> bitOff) & this.mask);
        }
        return original.call(index, value);
    }

    @WrapMethod(method = "unpack")
    private void isomorph$fastUnpack(int[] out, Operation<Void> original) {
        if (IsomorphClient.enabled && out != null && out.length >= this.size) {
            PackedBitStorage fast = this.isomorph$fast;
            if (fast == null) {
                fast = PackedBitStorage.wrap(this.bits, this.size, this.data);
                this.isomorph$fast = fast;
            }
            if (fast != null) {
                fast.unpack(out);
                if (IsomorphClient.STATS) IsomorphClient.fastBitUnpacks++;
                return;
            }
        }
        original.call(out);
    }
}
