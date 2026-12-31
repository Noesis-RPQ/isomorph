package dev.isomorph.mc.mixin;

import dev.isomorph.core.visibility.SectionOpaqueMask;
import dev.isomorph.mc.IsomorphOpaqueMaskAccess;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.util.BitStorage;
import net.minecraft.util.SimpleBitStorage;
import net.minecraft.util.ZeroBitStorage;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.Palette;
import net.minecraft.world.level.chunk.PalettedContainer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LevelChunkSection.class)
public abstract class LevelChunkSectionMixin implements IsomorphOpaqueMaskAccess {
    @Unique private static final MethodHandle CONTAINER_DATA_GET;
    @Unique private static final MethodHandle DATA_STORAGE_GET;
    @Unique private static final MethodHandle DATA_PALETTE_GET;

    static {
        MethodHandle dataGet = null;
        MethodHandle storageGet = null;
        MethodHandle paletteGet = null;
        try {
            MethodHandles.Lookup lookup = MethodHandles.lookup();
            Field dataField = null;
            for (Field f : PalettedContainer.class.getDeclaredFields()) {
                if (f.getName().equals("data") || f.getType().getSimpleName().equals("Data")) {
                    dataField = f;
                    break;
                }
            }
            if (dataField != null) {
                dataField.setAccessible(true);
                dataGet = lookup.unreflectGetter(dataField);
                Class<?> dataClass = dataField.getType();
                Method sm = null;
                Method pm = null;
                for (Method m : dataClass.getDeclaredMethods()) {
                    if (m.getParameterCount() != 0) continue;
                    if (BitStorage.class.isAssignableFrom(m.getReturnType())) sm = m;
                    else if (Palette.class.isAssignableFrom(m.getReturnType())) pm = m;
                }
                if (sm != null && pm != null) {
                    sm.setAccessible(true);
                    pm.setAccessible(true);
                    storageGet = lookup.unreflect(sm);
                    paletteGet = lookup.unreflect(pm);
                } else {
                    dataGet = null;
                }
            }
        } catch (Throwable ignored) {
            dataGet = null;
            storageGet = null;
            paletteGet = null;
        }
        CONTAINER_DATA_GET = dataGet;
        DATA_STORAGE_GET = storageGet;
        DATA_PALETTE_GET = paletteGet;
    }

    @Shadow @Final private PalettedContainer<BlockState> states;
    @Shadow public abstract boolean hasOnlyAir();
    @Shadow public abstract BlockState getBlockState(int x, int y, int z);

    @Unique private volatile byte isomorph$opaqueState = STATE_DIRTY;
    @Unique private byte isomorph$fullFaceMask = -1;
    @Unique private long[] isomorph$opaqueMask;
    @Unique private Object isomorph$lastData;

    @Override
    public boolean isomorph$isOpaqueMaskReady() {
        if (this.hasOnlyAir()) {
            return true;
        }
        byte state = this.isomorph$opaqueState;
        if (state == STATE_DIRTY) {
            return false;
        }
        Object curData = readContainerData(this.states);
        return curData == null || curData == this.isomorph$lastData;
    }

    @Override
    public byte isomorph$ensureOpaqueMask() {
        if (this.hasOnlyAir()) {
            this.isomorph$opaqueState = STATE_EMPTY;
            return STATE_EMPTY;
        }
        Object curData = readContainerData(this.states);
        byte state = this.isomorph$opaqueState;
        if (state != STATE_DIRTY && (curData == null || curData == this.isomorph$lastData)) {
            return state;
        }
        return isomorph$rebuildOpaqueMask(curData);
    }

    @Override
    public long[] isomorph$opaqueMask() {
        return this.isomorph$opaqueMask;
    }

    @Override
    public void isomorph$invalidateOpaqueMask() {
        this.isomorph$opaqueState = STATE_DIRTY;
        this.isomorph$fullFaceMask = -1;
        this.isomorph$lastData = null;
    }

    @Override
    public int isomorph$fullFaceMask() {
        byte st = this.isomorph$ensureOpaqueMask();
        if (st == STATE_EMPTY) {
            return 0;
        }
        if (st == STATE_FULL) {
            return SectionOpaqueMask.FULL_FACE_MASK;
        }
        byte cached = this.isomorph$fullFaceMask;
        if (cached >= 0) {
            return cached;
        }
        int computed = SectionOpaqueMask.computeFullFaceMask(this.isomorph$opaqueMask);
        this.isomorph$fullFaceMask = (byte) computed;
        return computed;
    }

    @Inject(
            method = "setBlockState(IIILnet/minecraft/world/level/block/state/BlockState;Z)Lnet/minecraft/world/level/block/state/BlockState;",
            at = @At("RETURN"))
    private void isomorph$onSetBlockState(
            int x, int y, int z, BlockState newState, boolean lock, CallbackInfoReturnable<BlockState> cir) {
        this.isomorph$fullFaceMask = -1;
        byte state = this.isomorph$opaqueState;
        if (state == STATE_DIRTY) {
            return;
        }
        boolean opaque = isOpaqueSolid(newState);
        if (state == STATE_EMPTY) {
            if (opaque) {
                this.isomorph$opaqueState = STATE_DIRTY;
            }
            return;
        }
        if (state == STATE_FULL) {
            if (!opaque) {
                this.isomorph$opaqueState = STATE_DIRTY;
            }
            return;
        }

        Object curData = readContainerData(this.states);
        if (curData != null && curData != this.isomorph$lastData) {
            this.isomorph$lastData = curData;
        }
        long[] mask = this.isomorph$opaqueMask;
        if (mask == null) {
            this.isomorph$opaqueState = STATE_DIRTY;
            return;
        }
        int word = ((y & 15) << 2) | ((z & 15) >>> 2);
        long bit = 1L << (((z & 3) << 4) | (x & 15));
        if (opaque) {
            mask[word] |= bit;
        } else {
            mask[word] &= ~bit;
        }
    }

    @Inject(method = "read", at = @At("TAIL"))
    private void isomorph$onRead(FriendlyByteBuf buf, CallbackInfo ci) {
        this.isomorph$opaqueState = STATE_DIRTY;
        this.isomorph$fullFaceMask = -1;
        this.isomorph$lastData = null;
    }

    @Inject(method = "recalcBlockCounts", at = @At("TAIL"))
    private void isomorph$onRecalcBlockCounts(CallbackInfo ci) {
        this.isomorph$opaqueState = STATE_DIRTY;
        this.isomorph$fullFaceMask = -1;
        this.isomorph$lastData = null;
    }

    @Unique
    @SuppressWarnings("unchecked")
    private byte isomorph$rebuildOpaqueMask(Object curData) {
        this.isomorph$fullFaceMask = -1;
        if (curData != null && DATA_STORAGE_GET != null && DATA_PALETTE_GET != null) {
            try {
                BitStorage storage = (BitStorage) DATA_STORAGE_GET.invoke(curData);
                Palette<BlockState> palette = (Palette<BlockState>) DATA_PALETTE_GET.invoke(curData);
                int palSize = palette.getSize();
                if (storage instanceof ZeroBitStorage || palSize <= 1) {
                    boolean opaque = palSize == 1 && isOpaqueSolid(palette.valueFor(0));
                    byte st = opaque ? STATE_FULL : STATE_EMPTY;
                    this.isomorph$lastData = curData;
                    this.isomorph$opaqueState = st;
                    return st;
                }
                if (storage instanceof SimpleBitStorage && storage.getSize() == 4096) {
                    int bits = storage.getBits();
                    long[] raw = storage.getRaw();
                    if (bits >= 1 && bits <= 8 && palSize <= 256) {
                        long p0 = 0L, p1 = 0L, p2 = 0L, p3 = 0L;
                        int solidPalCount = 0;
                        for (int id = 0; id < palSize; id++) {
                            if (isOpaqueSolid(palette.valueFor(id))) {
                                solidPalCount++;
                                int lane = id >>> 6;
                                long bit = 1L << id;
                                if (lane == 0) p0 |= bit;
                                else if (lane == 1) p1 |= bit;
                                else if (lane == 2) p2 |= bit;
                                else p3 |= bit;
                            }
                        }
                        if (solidPalCount == 0) {
                            this.isomorph$lastData = curData;
                            this.isomorph$opaqueState = STATE_EMPTY;
                            return STATE_EMPTY;
                        }
                        if (solidPalCount == palSize) {
                            this.isomorph$lastData = curData;
                            this.isomorph$opaqueState = STATE_FULL;
                            return STATE_FULL;
                        }
                        long[] mask = this.isomorph$opaqueMask;
                        if (mask == null) {
                            mask = new long[64];
                            this.isomorph$opaqueMask = mask;
                        }
                        int anyNonZero = 0;
                        long allOnes = -1L;
                        if (bits == 4 && raw.length >= 256) {
                            int pal16 = (int) p0;
                            for (int w = 0; w < 64; w++) {
                                int base = w << 2;
                                long out = 0L;
                                long r0 = raw[base];
                                long r1 = raw[base + 1];
                                long r2 = raw[base + 2];
                                long r3 = raw[base + 3];
                                for (int k = 0; k < 16; k++) {
                                    out |= (long) ((pal16 >>> ((int) (r0 >>> (k << 2)) & 15)) & 1) << k;
                                }
                                for (int k = 0; k < 16; k++) {
                                    out |= (long) ((pal16 >>> ((int) (r1 >>> (k << 2)) & 15)) & 1) << (k + 16);
                                }
                                for (int k = 0; k < 16; k++) {
                                    out |= (long) ((pal16 >>> ((int) (r2 >>> (k << 2)) & 15)) & 1) << (k + 32);
                                }
                                for (int k = 0; k < 16; k++) {
                                    out |= (long) ((pal16 >>> ((int) (r3 >>> (k << 2)) & 15)) & 1) << (k + 48);
                                }
                                mask[w] = out;
                                anyNonZero |= (out != 0L ? 1 : 0);
                                allOnes &= out;
                            }
                        } else {
                            int valsPerLong = 64 / bits;
                            int idMask = (1 << bits) - 1;
                            int rawIdx = 0;
                            long curRaw = raw.length > 0 ? raw[0] : 0L;
                            int remInLong = valsPerLong;
                            for (int w = 0; w < 64; w++) {
                                long out = 0L;
                                for (int bitPos = 0; bitPos < 64; bitPos++) {
                                    if (remInLong == 0) {
                                        rawIdx++;
                                        curRaw = raw[rawIdx];
                                        remInLong = valsPerLong;
                                    }
                                    int id = (int) curRaw & idMask;
                                    curRaw >>>= bits;
                                    remInLong--;
                                    long palWord = (id < 64) ? p0 : (id < 128) ? p1 : (id < 192) ? p2 : p3;
                                    out |= ((palWord >>> id) & 1L) << bitPos;
                                }
                                mask[w] = out;
                                anyNonZero |= (out != 0L ? 1 : 0);
                                allOnes &= out;
                            }
                        }
                        byte st = (anyNonZero == 0) ? STATE_EMPTY : (allOnes == -1L ? STATE_FULL : STATE_MIXED);
                        this.isomorph$lastData = curData;
                        this.isomorph$opaqueState = st;
                        return st;
                    }
                }
            } catch (Throwable ignored) {

            }
        }

        long[] mask = this.isomorph$opaqueMask;
        if (mask == null) {
            mask = new long[64];
            this.isomorph$opaqueMask = mask;
        } else {
            Arrays.fill(mask, 0L);
        }
        boolean anySolid = false;
        boolean anyNonSolid = false;
        for (int ly = 0; ly < 16; ly++) {
            for (int lz = 0; lz < 16; lz++) {
                int w = (ly << 2) | (lz >>> 2);
                int shift = (lz & 3) << 4;
                long row = 0L;
                for (int lx = 0; lx < 16; lx++) {
                    if (isOpaqueSolid(this.getBlockState(lx, ly, lz))) {
                        row |= 1L << lx;
                    }
                }
                if (row != 0L) anySolid = true;
                if (row != 0xFFFFL) anyNonSolid = true;
                mask[w] |= row << shift;
            }
        }
        byte st = !anySolid ? STATE_EMPTY : (!anyNonSolid ? STATE_FULL : STATE_MIXED);
        this.isomorph$lastData = curData;
        this.isomorph$opaqueState = st;
        return st;
    }

    @Unique
    private static Object readContainerData(PalettedContainer<BlockState> states) {
        if (CONTAINER_DATA_GET == null || states == null) {
            return null;
        }
        try {
            return CONTAINER_DATA_GET.invoke(states);
        } catch (Throwable ignored) {
            return null;
        }
    }

    @Unique
    private static boolean isOpaqueSolid(BlockState state) {
        return state != null && !state.isAir() && state.canOcclude()
                && state.isSolidRender(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
    }
}
