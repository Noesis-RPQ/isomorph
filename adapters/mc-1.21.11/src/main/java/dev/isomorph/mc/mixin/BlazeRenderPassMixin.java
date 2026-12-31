package dev.isomorph.mc.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.opengl.GlRenderPass;
import com.mojang.blaze3d.opengl.GlRenderPipeline;
import com.mojang.blaze3d.opengl.Uniform;
import com.mojang.blaze3d.systems.RenderPass;
import dev.isomorph.mc.IsomorphClient;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;
import org.lwjgl.opengl.GL32;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GlRenderPass.class)
public abstract class BlazeRenderPassMixin implements RenderPass.UniformUploader {
    @Unique private static final HashMap<String, GpuBufferSlice> ISOMORPH_UNIFORMS = new HashMap<>(8);
    @Unique private static final HashMap<String, Object> ISOMORPH_SAMPLERS = new HashMap<>(8);
    @Unique private static final HashSet<String> ISOMORPH_DIRTY = new HashSet<>(8);

    @Unique private static boolean isomorph$uniformsInUse;
    @Unique private static boolean isomorph$samplersInUse;
    @Unique private static boolean isomorph$dirtyInUse;

    @Shadow protected GlRenderPipeline pipeline;

    @Unique private byte isomorph$pooledMask;

    @WrapOperation(
            method = "<init>",
            at = @At(value = "NEW", target = "java/util/HashMap", ordinal = 0))
    private HashMap<String, GpuBufferSlice> isomorph$poolUniformsMap(
            Operation<HashMap<String, GpuBufferSlice>> original) {
        if (IsomorphClient.enabled && !isomorph$uniformsInUse
                && Thread.currentThread() == IsomorphClient.renderThread) {
            isomorph$uniformsInUse = true;
            this.isomorph$pooledMask |= 1;
            return ISOMORPH_UNIFORMS;
        }
        return original.call();
    }

    @WrapOperation(
            method = "<init>",
            at = @At(value = "NEW", target = "java/util/HashMap", ordinal = 1))
    private HashMap<String, Object> isomorph$poolSamplersMap(Operation<HashMap<String, Object>> original) {
        if (IsomorphClient.enabled && !isomorph$samplersInUse
                && Thread.currentThread() == IsomorphClient.renderThread) {
            isomorph$samplersInUse = true;
            this.isomorph$pooledMask |= 2;
            return ISOMORPH_SAMPLERS;
        }
        return original.call();
    }

    @WrapOperation(
            method = "<init>",
            at = @At(value = "NEW", target = "java/util/HashSet", ordinal = 0))
    private HashSet<String> isomorph$poolDirtyUniformsSet(Operation<HashSet<String>> original) {
        if (IsomorphClient.enabled && !isomorph$dirtyInUse
                && Thread.currentThread() == IsomorphClient.renderThread) {
            isomorph$dirtyInUse = true;
            this.isomorph$pooledMask |= 4;
            return ISOMORPH_DIRTY;
        }
        return original.call();
    }

    @WrapOperation(
            method = "setPipeline",
            at = @At(value = "INVOKE", target = "Ljava/util/HashMap;keySet()Ljava/util/Set;"))
    private Set<String> isomorph$emptyKeySetIfEmpty(HashMap<String, ?> map, Operation<Set<String>> original) {
        return IsomorphClient.enabled && map.isEmpty() ? Collections.emptySet() : original.call(map);
    }

    @WrapOperation(
            method = "setPipeline",
            at = @At(value = "INVOKE", target = "Ljava/util/Set;addAll(Ljava/util/Collection;)Z"))
    private boolean isomorph$skipEmptyDirtyAddAll(
            Set<String> dirty, Collection<String> keys, Operation<Boolean> original) {
        return IsomorphClient.enabled && keys.isEmpty() ? false : original.call(dirty, keys);
    }

    @Inject(method = "close", at = @At("TAIL"))
    private void isomorph$releasePooledCollections(CallbackInfo ci) {
        byte mask = this.isomorph$pooledMask;
        if (mask == 0) {
            return;
        }
        this.isomorph$pooledMask = 0;
        if ((mask & 1) != 0) {
            ISOMORPH_UNIFORMS.clear();
            isomorph$uniformsInUse = false;
        }
        if ((mask & 2) != 0) {
            ISOMORPH_SAMPLERS.clear();
            isomorph$samplersInUse = false;
        }
        if ((mask & 4) != 0) {
            ISOMORPH_DIRTY.clear();
            isomorph$dirtyInUse = false;
        }
    }

    @Override
    public void upload(String name, GpuBufferSlice slice) {
        Uniform uniform = this.pipeline.program().getUniform(name);
        if (uniform instanceof Uniform.Ubo ubo) {
            GL32.glBindBufferRange(
                    GL32.GL_UNIFORM_BUFFER,
                    ubo.blockBinding(),
                    ((BlazeGlBufferAccessor) (Object) slice.buffer()).isomorph$glHandle(),
                    slice.offset(),
                    slice.length());
        }
    }
}
