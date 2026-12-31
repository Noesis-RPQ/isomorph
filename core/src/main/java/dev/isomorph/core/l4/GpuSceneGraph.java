package dev.isomorph.core.l4;

import dev.isomorph.core.l5.SimdFrustum;
import dev.isomorph.core.visibility.ProofGrid;
import java.nio.ByteBuffer;

public final class GpuSceneGraph {
    public static final int SECTION_DESC_BYTES = 64;
    public static final int INDIRECT_CMD_BYTES = 20;

    private final int maxSections;
    private final int[] secX;
    private final int[] secY;
    private final int[] secZ;
    private final int[] flags;
    private final int[] bucketOffsets;
    private final int[] bucketCounts;

    private final float[] aabbMinX;
    private final float[] aabbMinY;
    private final float[] aabbMinZ;
    private final float[] aabbMaxX;
    private final float[] aabbMaxY;
    private final float[] aabbMaxZ;
    private final int[] frustumVisible;
    private final int[] pass1Occluded;

    private int activeSections;
    private int pass1OccludedCount;
    private int lastFrustumVisibleCount;
    private int lastPass1Sections;
    private int lastPass2Sections;
    private int lastPass1Commands;
    private int lastPass2Commands;
    private long lastTotalQuads;
    private long lastEmittedQuads;

    public GpuSceneGraph(int maxSections) {
        if (maxSections <= 0) {
            throw new IllegalArgumentException("maxSections must be > 0");
        }
        this.maxSections = maxSections;
        this.secX = new int[maxSections];
        this.secY = new int[maxSections];
        this.secZ = new int[maxSections];
        this.flags = new int[maxSections];
        this.bucketOffsets = new int[maxSections * 6];
        this.bucketCounts = new int[maxSections * 6];

        this.aabbMinX = new float[maxSections];
        this.aabbMinY = new float[maxSections];
        this.aabbMinZ = new float[maxSections];
        this.aabbMaxX = new float[maxSections];
        this.aabbMaxY = new float[maxSections];
        this.aabbMaxZ = new float[maxSections];
        this.frustumVisible = new int[maxSections];
        this.pass1Occluded = new int[maxSections];
    }

    public void clear() {
        activeSections = 0;
    }

    public int addSection(
            int sx, int sy, int sz, int secFlags,
            int[] offsets6, int[] counts6) {
        int id = activeSections++;
        if (id >= maxSections) {
            activeSections = maxSections;
            return -1;
        }
        secX[id] = sx;
        secY[id] = sy;
        secZ[id] = sz;
        flags[id] = secFlags;
        int base = id * 6;
        for (int d = 0; d < 6; d++) {
            bucketOffsets[base + d] = offsets6[d];
            bucketCounts[base + d] = counts6[d];
        }
        return id;
    }

    public int uploadDescriptors(ByteBuffer dst, int dstOffset) {
        int off = dstOffset;
        for (int i = 0; i < activeSections; i++, off += SECTION_DESC_BYTES) {
            dst.putInt(off, secX[i]);
            dst.putInt(off + 4, secY[i]);
            dst.putInt(off + 8, secZ[i]);
            dst.putInt(off + 12, flags[i]);
            int b = i * 6;
            for (int d = 0; d < 6; d++) {
                dst.putInt(off + 16 + d * 4, bucketOffsets[b + d]);
                dst.putInt(off + 40 + d * 4, bucketCounts[b + d]);
            }
        }
        return activeSections * SECTION_DESC_BYTES;
    }

    public static int frontFaceMask(double camX, double camY, double camZ, int sx, int sy, int sz) {
        double x0 = sx << 4, y0 = sy << 4, z0 = sz << 4;
        int mask = 0;
        if (camX < x0 + 16.0) mask |= (1 << 0);
        if (camX > x0)        mask |= (1 << 1);
        if (camY < y0 + 16.0) mask |= (1 << 2);
        if (camY > y0)        mask |= (1 << 3);
        if (camZ < z0 + 16.0) mask |= (1 << 4);
        if (camZ > z0)        mask |= (1 << 5);
        return mask;
    }

    public int cullPass1(
            double camX, double camY, double camZ,
            SimdFrustum frustum, ProofGrid prevFrameHiZ,
            ByteBuffer pass1CmdBuf, int cmdOffset) {
        int n = activeSections;
        lastTotalQuads = 0;
        lastEmittedQuads = 0;
        pass1OccludedCount = 0;
        lastPass1Sections = 0;
        lastPass2Sections = 0;
        lastPass1Commands = 0;
        lastPass2Commands = 0;

        for (int i = 0; i < n; i++) {
            float x0 = (float) ((secX[i] << 4) - camX);
            float y0 = (float) ((secY[i] << 4) - camY);
            float z0 = (float) ((secZ[i] << 4) - camZ);
            aabbMinX[i] = x0;
            aabbMinY[i] = y0;
            aabbMinZ[i] = z0;
            aabbMaxX[i] = x0 + 16.0f;
            aabbMaxY[i] = y0 + 16.0f;
            aabbMaxZ[i] = z0 + 16.0f;
            int b = i * 6;
            lastTotalQuads += bucketCounts[b] + bucketCounts[b + 1] + bucketCounts[b + 2]
                    + bucketCounts[b + 3] + bucketCounts[b + 4] + bucketCounts[b + 5];
        }

        int visCount = frustum.compactVisibleSoA(
                aabbMinX, aabbMinY, aabbMinZ, aabbMaxX, aabbMaxY, aabbMaxZ, n, frustumVisible);
        lastFrustumVisibleCount = visCount;

        int cmds = 0;
        int off = cmdOffset;
        for (int k = 0; k < visCount; k++) {
            int id = frustumVisible[k];
            if (prevFrameHiZ != null && prevFrameHiZ.isOccluded(
                    aabbMinX[id], aabbMinY[id], aabbMinZ[id],
                    aabbMaxX[id], aabbMaxY[id], aabbMaxZ[id])) {
                pass1Occluded[pass1OccludedCount++] = id;
                continue;
            }
            lastPass1Sections++;
            int mask = frontFaceMask(camX, camY, camZ, secX[id], secY[id], secZ[id]);
            int emitted = emitSectionCommands(id, mask, pass1CmdBuf, off);
            cmds += emitted;
            off += emitted * INDIRECT_CMD_BYTES;
        }
        lastPass1Commands = cmds;
        return cmds;
    }

    public int cullPass2Disocclusion(
            double camX, double camY, double camZ,
            ProofGrid freshPass1HiZ,
            ByteBuffer pass2CmdBuf, int cmdOffset) {
        int cmds = 0;
        int off = cmdOffset;
        for (int k = 0; k < pass1OccludedCount; k++) {
            int id = pass1Occluded[k];
            if (freshPass1HiZ != null && freshPass1HiZ.isOccluded(
                    aabbMinX[id], aabbMinY[id], aabbMinZ[id],
                    aabbMaxX[id], aabbMaxY[id], aabbMaxZ[id])) {
                continue;
            }
            lastPass2Sections++;
            int mask = frontFaceMask(camX, camY, camZ, secX[id], secY[id], secZ[id]);
            int emitted = emitSectionCommands(id, mask, pass2CmdBuf, off);
            cmds += emitted;
            off += emitted * INDIRECT_CMD_BYTES;
        }
        lastPass2Commands = cmds;
        return cmds;
    }

    private int emitSectionCommands(int secId, int faceMask, ByteBuffer cmdBuf, int off) {
        int b = secId * 6;
        int count = 0;
        for (int d = 0; d < 6; d++) {
            if (((faceMask >>> d) & 1) == 0) {
                continue;
            }
            int quads = bucketCounts[b + d];
            if (quads <= 0) {
                continue;
            }

            if (cmdBuf != null) {
                cmdBuf.putInt(off, quads * 6);
                cmdBuf.putInt(off + 4, 1);
                cmdBuf.putInt(off + 8, 0);
                cmdBuf.putInt(off + 12, 0);
                cmdBuf.putInt(off + 16, bucketOffsets[b + d]);
                off += INDIRECT_CMD_BYTES;
            }
            lastEmittedQuads += quads;
            count++;
        }
        return count;
    }

    public int activeSections() { return activeSections; }
    public int lastFrustumVisibleCount() { return lastFrustumVisibleCount; }
    public int lastPass1Sections() { return lastPass1Sections; }
    public int lastPass2Sections() { return lastPass2Sections; }
    public int lastPass1Commands() { return lastPass1Commands; }
    public int lastPass2Commands() { return lastPass2Commands; }
    public long lastTotalQuads() { return lastTotalQuads; }
    public long lastEmittedQuads() { return lastEmittedQuads; }
    public int pass1OccludedCount() { return pass1OccludedCount; }
}
