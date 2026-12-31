package dev.isomorph.mc;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.isomorph.core.l2.ArenaBucketSlab;
import java.nio.ByteOrder;
import java.util.Arrays;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.util.FormattedCharSequence;
import org.lwjgl.system.MemoryUtil;

public final class IsomorphTextArenaCache {
    private static final boolean LITTLE_ENDIAN = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN;
    private static final int SNAP_CAP = 8;
    private static final int SNAP_MASK = SNAP_CAP - 1;
    private static final int SLAB_BYTES = 4 * 1024 * 1024;
    private static final int STRIDE = 28;

    private static final ArenaBucketSlab SLAB = new ArenaBucketSlab(32, SLAB_BYTES);
    private static final long SLAB_BASE = MemoryUtil.memAddress(SLAB.slabBuffer());
    private static final ArenaSnap[] SNAPS = new ArenaSnap[SNAP_CAP];

    private static long arenaHits;
    private static long arenaMisses;
    private static long replayedTexts;

    private IsomorphTextArenaCache() {}

    public static void invalidate() {
        SLAB.reset();
        Arrays.fill(SNAPS, null);
    }

    public static boolean allImmutableSignLines(IsomorphSubmitArena arena, int n) {
        if (n < 2 || !LITTLE_ENDIAN || !IsomorphClient.enabled) {
            return false;
        }
        FormattedCharSequence[] strs = arena.tStrings;
        for (int i = 0; i < n; i++) {
            if (!IsomorphGuiTextCache.isRegisteredImmutableSignLine(strs[i])) {
                return false;
            }
        }
        return true;
    }

    public static boolean tryReplayArena(
            Font font,
            IsomorphSubmitArena arena,
            IsomorphSubmitArena.ReusableGlyphVisitor visitor) {
        int n = arena.textCount;
        if (n < 2 || !LITTLE_ENDIAN || !IsomorphClient.enabled
                || Thread.currentThread() != IsomorphClient.renderThread) {
            return false;
        }
        int fontEpoch = IsomorphClient.fontReloadEpoch;
        int optBits = IsomorphGuiTextCache.currentFontOptionBits();
        ArenaSnap snap = findSnap(arena);
        if (snap == null || snap.count != n || snap.font != font
                || snap.fontEpoch != fontEpoch || snap.optBits != optBits
                || snap.rt == null || snap.slabSlot < 0 || !SLAB.isSlotValid(snap.slabSlot)) {
            arenaMisses++;
            return false;
        }

        FormattedCharSequence[] strs = arena.tStrings;
        Font.DisplayMode[] modes = arena.tModes;
        boolean[] shadows = arena.tShadows;
        int[] lights = arena.tLights;
        int[] colors = arena.tColors;
        int[] bgs = arena.tBgColors;
        int[] outlines = arena.tOutlineColors;
        float[] xs = arena.tX;
        float[] ys = arena.tY;
        float[] tp = arena.tPose16;

        FormattedCharSequence[] sStrs = snap.strs;
        Font.DisplayMode[] sModes = snap.modes;
        boolean[] sShadows = snap.shadows;
        int[] sLights = snap.lights;
        int[] sColors = snap.colors;
        int[] sBgs = snap.bgs;
        int[] sOutlines = snap.outlines;
        int[] sXBits = snap.xBits;
        int[] sYBits = snap.yBits;
        int[] sPose = snap.poseBits;

        for (int i = 0; i < n; i++) {
            if (strs[i] != sStrs[i]
                    || lights[i] != sLights[i]
                    || colors[i] != sColors[i]
                    || bgs[i] != sBgs[i]
                    || outlines[i] != sOutlines[i]
                    || modes[i] != sModes[i]
                    || shadows[i] != sShadows[i]
                    || Float.floatToRawIntBits(xs[i]) != sXBits[i]
                    || Float.floatToRawIntBits(ys[i]) != sYBits[i]) {
                arenaMisses++;
                return false;
            }
        }
        int totalFloats = n << 4;
        for (int p = 0; p < totalFloats; p++) {
            if (Float.floatToRawIntBits(tp[p]) != sPose[p]) {
                arenaMisses++;
                return false;
            }
        }

        VertexConsumer vc = visitor.getVertexBuilderCached(snap.rt);
        if (!(vc instanceof IsomorphBulkBuffer bulk)) {
            arenaMisses++;
            return false;
        }
        int slot = snap.slabSlot;
        int vCount = SLAB.vertexCount(slot);
        long dstPtr = bulk.isomorph$reserveBulk(vCount, DefaultVertexFormat.POSITION_TEX_LIGHTMAP_COLOR);
        if (dstPtr == 0L) {
            arenaMisses++;
            return false;
        }
        long byteLen = (long) vCount * STRIDE;
        MemoryUtil.memCopy(SLAB_BASE + SLAB.offsetBytes(slot), dstPtr, byteLen);
        SLAB.recordHit(n, byteLen);
        arenaHits++;
        replayedTexts += n;
        return true;
    }

    public static void captureArena(
            Font font,
            IsomorphSubmitArena arena,
            RenderType singleRt,
            IsomorphBulkBuffer bulk,
            long ptrBefore,
            long offBefore,
            int vertsBefore) {
        int n = arena.textCount;
        if (n < 2 || singleRt == null || bulk == null) {
            return;
        }
        bulk.isomorph$flushPendingVertex();
        long ptrAfter = bulk.isomorph$bufferPointer();
        long offAfter = bulk.isomorph$writeOffset();
        int written = bulk.isomorph$vertexCount() - vertsBefore;
        long bytesWritten = offAfter - offBefore;
        if (ptrAfter == 0L || written <= 0 || bytesWritten != (long) written * STRIDE) {
            return;
        }

        int fontEpoch = IsomorphClient.fontReloadEpoch;
        int optBits = IsomorphGuiTextCache.currentFontOptionBits();
        long keyHi = ArenaBucketSlab.mixHi(System.identityHashCode(arena), ((long) n << 32) | (fontEpoch & 0xFFFFFFFFL));
        long keyLo = ArenaBucketSlab.mixLo(System.identityHashCode(singleRt), written);
        int newSlot = SLAB.allocateSlot(keyHi, keyLo, n, written, STRIDE, fontEpoch);
        if (newSlot < 0) {
            return;
        }
        MemoryUtil.memCopy(ptrAfter + offBefore, SLAB_BASE + SLAB.offsetBytes(newSlot), bytesWritten);

        ArenaSnap snap = findOrCreateSnap(arena);
        snap.ensure(n);
        snap.arena = arena;
        snap.font = font;
        snap.rt = singleRt;
        snap.fontEpoch = fontEpoch;
        snap.optBits = optBits;
        snap.count = n;
        snap.slabSlot = newSlot;

        System.arraycopy(arena.tStrings, 0, snap.strs, 0, n);
        System.arraycopy(arena.tModes, 0, snap.modes, 0, n);
        System.arraycopy(arena.tShadows, 0, snap.shadows, 0, n);
        System.arraycopy(arena.tLights, 0, snap.lights, 0, n);
        System.arraycopy(arena.tColors, 0, snap.colors, 0, n);
        System.arraycopy(arena.tBgColors, 0, snap.bgs, 0, n);
        System.arraycopy(arena.tOutlineColors, 0, snap.outlines, 0, n);
        float[] xs = arena.tX;
        float[] ys = arena.tY;
        for (int i = 0; i < n; i++) {
            snap.xBits[i] = Float.floatToRawIntBits(xs[i]);
            snap.yBits[i] = Float.floatToRawIntBits(ys[i]);
        }
        float[] tp = arena.tPose16;
        int totalFloats = n << 4;
        for (int p = 0; p < totalFloats; p++) {
            snap.poseBits[p] = Float.floatToRawIntBits(tp[p]);
        }
    }

    private static ArenaSnap findSnap(IsomorphSubmitArena arena) {
        int h = System.identityHashCode(arena);
        int slot = (h ^ (h >>> 16)) & SNAP_MASK;
        for (int i = 0; i < SNAP_CAP; i++) {
            ArenaSnap s = SNAPS[(slot + i) & SNAP_MASK];
            if (s == null) return null;
            if (s.arena == arena) return s;
        }
        return null;
    }

    private static ArenaSnap findOrCreateSnap(IsomorphSubmitArena arena) {
        int h = System.identityHashCode(arena);
        int slot = (h ^ (h >>> 16)) & SNAP_MASK;
        for (int i = 0; i < SNAP_CAP; i++) {
            int idx = (slot + i) & SNAP_MASK;
            ArenaSnap s = SNAPS[idx];
            if (s == null) {
                s = new ArenaSnap();
                SNAPS[idx] = s;
                return s;
            }
            if (s.arena == arena) return s;
        }
        ArenaSnap s = SNAPS[slot];
        if (s == null) {
            s = new ArenaSnap();
            SNAPS[slot] = s;
        }
        return s;
    }

    public static long hits() { return arenaHits; }
    public static long misses() { return arenaMisses; }
    public static long replayedTexts() { return replayedTexts; }

    public static void resetStats() {
        arenaHits = 0L;
        arenaMisses = 0L;
        replayedTexts = 0L;
        SLAB.resetStats();
    }

    private static final class ArenaSnap {
        IsomorphSubmitArena arena;
        Font font;
        RenderType rt;
        int fontEpoch;
        int optBits;
        int count;
        int slabSlot = -1;
        FormattedCharSequence[] strs = new FormattedCharSequence[64];
        Font.DisplayMode[] modes = new Font.DisplayMode[64];
        boolean[] shadows = new boolean[64];
        int[] lights = new int[64];
        int[] colors = new int[64];
        int[] bgs = new int[64];
        int[] outlines = new int[64];
        int[] xBits = new int[64];
        int[] yBits = new int[64];
        int[] poseBits = new int[64 * 16];

        void ensure(int n) {
            if (n <= strs.length) return;
            int cap = strs.length;
            while (cap < n) cap <<= 1;
            strs = new FormattedCharSequence[cap];
            modes = new Font.DisplayMode[cap];
            shadows = new boolean[cap];
            lights = new int[cap];
            colors = new int[cap];
            bgs = new int[cap];
            outlines = new int[cap];
            xBits = new int[cap];
            yBits = new int[cap];
            poseBits = new int[cap * 16];
        }
    }
}
