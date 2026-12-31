package dev.isomorph.mc.mixin;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.isomorph.mc.IsomorphBulkBuffer;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import org.lwjgl.system.MemoryUtil;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

@Mixin(BufferBuilder.class)
public abstract class BufferBuilderMixin implements IsomorphBulkBuffer {
    @Shadow @Final private ByteBufferBuilder buffer;
    @Shadow private long vertexPointer;
    @Shadow private int vertices;
    @Shadow @Final private VertexFormat format;
    @Shadow @Final private VertexFormat.Mode mode;
    @Shadow @Final private int vertexSize;
    @Shadow private int elementsToFill;
    @Shadow private boolean building;
    @Shadow private void endLastVertex() {}

    @Unique private long isomorph$cachedBase;
    @Unique private long isomorph$cachedCap;
    @Unique private ByteBuffer isomorph$cachedBuf;
    @Unique private int isomorph$lastOffset;

    @Override
    public long isomorph$reserveBulk(int vertexCount, VertexFormat expectedFormat) {
        if (!this.building || this.format != expectedFormat || this.mode != VertexFormat.Mode.QUADS
                || vertexCount <= 0 || this.vertices + vertexCount >= 16777215) {
            return 0L;
        }
        if (this.elementsToFill != 0 && this.vertices != 0) {
            this.endLastVertex();
        }
        int bytes = vertexCount * this.vertexSize;
        long ptr = this.buffer.reserve(bytes);
        this.vertices += vertexCount;
        this.elementsToFill = 0;
        this.vertexPointer = ptr + (long) (vertexCount - 1) * this.vertexSize;
        return ptr;
    }

    @Override
    public ByteBuffer isomorph$backingBuffer() {
        return this.isomorph$cachedBuf;
    }

    @Override
    public int isomorph$lastOffset() {
        return this.isomorph$lastOffset;
    }

    @Override
    public boolean isomorph$isEntityFormat() {
        return this.building
                && this.mode == VertexFormat.Mode.QUADS
                && this.format == DefaultVertexFormat.NEW_ENTITY
                && this.vertexSize == 36;
    }

    @Override
    public void isomorph$flushPendingVertex() {
        if (this.vertexPointer != -1L) {
            this.endLastVertex();
        }
    }

    @Override
    public long isomorph$bufferPointer() {
        return ((ByteBufferBuilderAccessor) (Object) this.buffer).isomorph$pointer();
    }

    @Override
    public long isomorph$writeOffset() {
        return ((ByteBufferBuilderAccessor) (Object) this.buffer).isomorph$writeOffset();
    }

    @Override
    public int isomorph$vertexCount() {
        return this.vertices;
    }

    @Override
    public VertexFormat isomorph$quadFormat() {
        return (this.building && this.mode == VertexFormat.Mode.QUADS) ? this.format : null;
    }
}
