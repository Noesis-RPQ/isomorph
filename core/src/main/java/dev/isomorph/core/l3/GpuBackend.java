package dev.isomorph.core.l3;

import java.nio.ByteBuffer;

public interface GpuBackend extends AutoCloseable {
    enum Buffer {
        COMPACT, FALLBACK, SECTIONS, ATLAS, VISIBLE, CAMERA, COMMANDS, COUNTERS, REJECTED, CLUSTERS
    }

    long beginFrame(long frame);

    void uploadBytes(Buffer target, int dstOffset, ByteBuffer src, int srcOffset, int length);

    void dispatch(int groupsX, int groupsY, int indirectByteOffset);

    void drawIndirectCount(int commandByteOffset, int countByteOffset, int maxDraws);

    void endFrame();

    @Override
    void close();
}
