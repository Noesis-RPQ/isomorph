package dev.isomorph.mc;

import com.mojang.renderpearl.api.vertex.VertexFormat;
import java.nio.ByteBuffer;

public interface IsomorphBulkBuffer {
    long isomorph$reserveBulk(int vertexCount, VertexFormat expectedFormat);

    ByteBuffer isomorph$backingBuffer();

    int isomorph$lastOffset();

    boolean isomorph$isEntityFormat();

    void isomorph$flushPendingVertex();

    long isomorph$bufferPointer();

    long isomorph$writeOffset();

    int isomorph$vertexCount();

    VertexFormat isomorph$quadFormat();

    int isomorph$vertexSize();
}
