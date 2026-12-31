package dev.isomorph.mc.mixin;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import dev.isomorph.mc.IsomorphBulkBuffer;
import dev.isomorph.mc.IsomorphClient;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import org.joml.Matrix3f;
import org.joml.Matrix3x2fc;
import org.joml.Matrix4fc;
import org.lwjgl.system.MemoryUtil;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

@Mixin(BufferBuilder.class)
public abstract class BufferBuilderMixin implements VertexConsumer, IsomorphBulkBuffer {
    @Shadow @Final private ByteBufferBuilder buffer;
    @Shadow private long vertexPointer;
    @Shadow private int vertices;
    @Shadow @Final private VertexFormat format;
    @Shadow @Final private PrimitiveTopology primitiveTopology;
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
        if (!this.building || this.format != expectedFormat || this.primitiveTopology != PrimitiveTopology.QUADS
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
                && this.primitiveTopology == PrimitiveTopology.QUADS
                && this.format == DefaultVertexFormat.ENTITY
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
        return (this.building && this.primitiveTopology == PrimitiveTopology.QUADS) ? this.format : null;
    }

    @Override
    public int isomorph$vertexSize() {
        return this.vertexSize;
    }

    @Override
    public VertexConsumer addVertex(Matrix4fc pose, float x, float y, float z) {
        if (!IsomorphClient.enabled) {
            return VertexConsumer.super.addVertex(pose, x, y, z);
        }
        int props = pose.properties();
        if ((props & Matrix4fc.PROPERTY_IDENTITY) != 0) {
            return this.addVertex(x, y, z);
        }
        if ((props & Matrix4fc.PROPERTY_TRANSLATION) != 0) {
            return this.addVertex(x + pose.m30(), y + pose.m31(), z + pose.m32());
        }
        float tx = org.joml.Math.fma(pose.m00(), x, org.joml.Math.fma(pose.m10(), y, org.joml.Math.fma(pose.m20(), z, pose.m30())));
        float ty = org.joml.Math.fma(pose.m01(), x, org.joml.Math.fma(pose.m11(), y, org.joml.Math.fma(pose.m21(), z, pose.m31())));
        float tz = org.joml.Math.fma(pose.m02(), x, org.joml.Math.fma(pose.m12(), y, org.joml.Math.fma(pose.m22(), z, pose.m32())));
        return this.addVertex(tx, ty, tz);
    }

    @Override
    public VertexConsumer addVertexWith2DPose(Matrix3x2fc pose, float x, float y) {
        if (!IsomorphClient.enabled) {
            return VertexConsumer.super.addVertexWith2DPose(pose, x, y);
        }
        float tx = org.joml.Math.fma(pose.m00(), x, org.joml.Math.fma(pose.m10(), y, pose.m20()));
        float ty = org.joml.Math.fma(pose.m01(), x, org.joml.Math.fma(pose.m11(), y, pose.m21()));
        return this.addVertex(tx, ty, 0.0f);
    }

    @Override
    public VertexConsumer setNormal(PoseStack.Pose pose, float x, float y, float z) {
        if (!IsomorphClient.enabled) {
            return VertexConsumer.super.setNormal(pose, x, y, z);
        }
        Matrix3f n = pose.normal();
        float nx = org.joml.Math.fma(n.m00(), x, org.joml.Math.fma(n.m10(), y, n.m20() * z));
        float ny = org.joml.Math.fma(n.m01(), x, org.joml.Math.fma(n.m11(), y, n.m21() * z));
        float nz = org.joml.Math.fma(n.m02(), x, org.joml.Math.fma(n.m12(), y, n.m22() * z));
        if (!((PoseAccessor) (Object) pose).isomorph$trustedNormals()) {
            float invLen = org.joml.Math.invsqrt(org.joml.Math.fma(nx, nx, org.joml.Math.fma(ny, ny, nz * nz)));
            nx *= invLen;
            ny *= invLen;
            nz *= invLen;
        }
        return this.setNormal(nx, ny, nz);
    }
}
