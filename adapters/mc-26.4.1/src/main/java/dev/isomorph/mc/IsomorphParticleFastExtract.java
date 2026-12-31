package dev.isomorph.mc;

import dev.isomorph.core.l1.SpatialLightCache;
import dev.isomorph.mc.mixin.ParticlePosAccessor;
import dev.isomorph.mc.mixin.SingleQuadParticleAccessor;
import java.lang.reflect.Method;
import java.util.Arrays;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.BaseAshSmokeParticle;
import net.minecraft.client.particle.CampfireSmokeParticle;
import net.minecraft.client.particle.FlameParticle;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.PortalParticle;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.renderer.state.level.QuadParticleRenderState;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.util.ARGB;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

public final class IsomorphParticleFastExtract {
    private static final byte FLAG_DIRECT_OK = 1;
    private static final byte FLAG_STD_SIZE = 2;
    private static final byte FLAG_STD_LIGHT = 4;
    private static final byte FLAG_FLAME = 8;
    private static final byte FLAG_PORTAL = 16;
    private static final byte FLAG_ASH_SMOKE = 32;
    private static final byte FLAG_CAMPFIRE = 64;

    public static final class WorkerSoaBuffer {
        public float[] px = new float[512];
        public float[] py = new float[512];
        public float[] pz = new float[512];
        public float[] qx = new float[512];
        public float[] qy = new float[512];
        public float[] qz = new float[512];
        public float[] qw = new float[512];
        public float[] size = new float[512];
        public float[] u0 = new float[512];
        public float[] u1 = new float[512];
        public float[] v0 = new float[512];
        public float[] v1 = new float[512];
        public int[] argb = new int[512];
        public int[] light = new int[512];
        public SingleQuadParticle.Layer[] layers = new SingleQuadParticle.Layer[512];
        public int outCount;
        public boolean uniformLayer;
        public SingleQuadParticle.Layer firstLayer;
        public boolean uniformQuat;
        public float uqx, uqy, uqz, uqw;

        public int[] fbOutPos = new int[128];
        public int[] fbPartIdx = new int[128];
        public byte[] fbMode = new byte[128];
        public int fbCount;

        public long culled;
        public long lightHits;
        public long lightMisses;
        public int lastBx = Integer.MIN_VALUE;
        public int lastBy;
        public int lastBz;
        public int lastBaseLight;
        public final Quaternionf quat = new Quaternionf();

        public void reset() {
            this.outCount = 0;
            this.uniformLayer = true;
            this.firstLayer = null;
            this.uniformQuat = true;
            this.fbCount = 0;
            this.culled = 0L;
            this.lightHits = 0L;
            this.lightMisses = 0L;
            this.lastBx = Integer.MIN_VALUE;
        }

        public void ensureOutCapacity(int needed) {
            if (needed <= this.px.length) {
                return;
            }
            int cap = this.px.length;
            while (cap < needed) cap <<= 1;
            this.px = Arrays.copyOf(this.px, cap);
            this.py = Arrays.copyOf(this.py, cap);
            this.pz = Arrays.copyOf(this.pz, cap);
            this.qx = Arrays.copyOf(this.qx, cap);
            this.qy = Arrays.copyOf(this.qy, cap);
            this.qz = Arrays.copyOf(this.qz, cap);
            this.qw = Arrays.copyOf(this.qw, cap);
            this.size = Arrays.copyOf(this.size, cap);
            this.u0 = Arrays.copyOf(this.u0, cap);
            this.u1 = Arrays.copyOf(this.u1, cap);
            this.v0 = Arrays.copyOf(this.v0, cap);
            this.v1 = Arrays.copyOf(this.v1, cap);
            this.argb = Arrays.copyOf(this.argb, cap);
            this.light = Arrays.copyOf(this.light, cap);
            this.layers = Arrays.copyOf(this.layers, cap);
        }

        public void addFallback(int partIdx, byte mode) {
            int f = this.fbCount;
            if (f >= this.fbOutPos.length) {
                int cap = this.fbOutPos.length << 1;
                this.fbOutPos = Arrays.copyOf(this.fbOutPos, cap);
                this.fbPartIdx = Arrays.copyOf(this.fbPartIdx, cap);
                this.fbMode = Arrays.copyOf(this.fbMode, cap);
            }
            this.fbOutPos[f] = this.outCount;
            this.fbPartIdx[f] = partIdx;
            this.fbMode[f] = mode;
            this.fbCount = f + 1;
        }
    }

    private static final Quaternionf SCRATCH_QUAT = new Quaternionf();

    private static final ClassValue<Byte> CLASS_FLAGS = new ClassValue<>() {
        @Override
        protected Byte computeValue(Class<?> cls) {
            if (!SingleQuadParticle.class.isAssignableFrom(cls)) {
                return (byte) 0;
            }
            if (isOverridden(cls, SingleQuadParticle.class, "extract",
                    QuadParticleRenderState.class, Camera.class, float.class)
                    || isOverridden(cls, SingleQuadParticle.class, "extractRotatedQuad",
                            QuadParticleRenderState.class, Camera.class, Quaternionf.class, float.class)
                    || isOverridden(cls, SingleQuadParticle.class, "extractRotatedQuad",
                            QuadParticleRenderState.class, Quaternionf.class,
                            float.class, float.class, float.class, float.class)
                    || isOverridden(cls, SingleQuadParticle.class, "getFacingCameraMode")
                    || isOverridden(cls, SingleQuadParticle.class, "getU0")
                    || isOverridden(cls, SingleQuadParticle.class, "getU1")
                    || isOverridden(cls, SingleQuadParticle.class, "getV0")
                    || isOverridden(cls, SingleQuadParticle.class, "getV1")) {
                return (byte) 0;
            }
            byte flags = FLAG_DIRECT_OK;
            if (!isOverridden(cls, SingleQuadParticle.class, "getQuadSize", float.class)) {
                flags |= FLAG_STD_SIZE;
            }
            if (!isOverridden(cls, Particle.class, "getLightCoords", float.class)) {
                flags |= FLAG_STD_LIGHT;
            }
            if (cls == FlameParticle.class) {
                flags |= FLAG_FLAME;
            } else if (cls == PortalParticle.class) {
                flags |= FLAG_PORTAL;
            } else if (BaseAshSmokeParticle.class.isAssignableFrom(cls)
                    && !isOverridden(cls, BaseAshSmokeParticle.class, "getQuadSize", float.class)
                    && !isOverridden(cls, BaseAshSmokeParticle.class, "getLayer")) {
                flags |= FLAG_ASH_SMOKE;
            } else if (cls == CampfireSmokeParticle.class) {
                flags |= FLAG_CAMPFIRE;
            }
            return flags;
        }
    };

    private static Class<?> lastClass;
    private static byte lastFlags;
    private static QuadParticleRenderState cachedRs;
    private static SingleQuadParticle.Layer cachedLayer;
    private static QuadParticleStorageAccess cachedStorage;

    private IsomorphParticleFastExtract() {}

    public static void clearBatchLayerCache() {
        cachedRs = null;
        cachedLayer = null;
        cachedStorage = null;
    }

    public static byte flagsOf(Class<?> cls) {
        if (cls == lastClass) {
            return lastFlags;
        }
        byte f = CLASS_FLAGS.get(cls);
        lastClass = cls;
        lastFlags = f;
        return f;
    }

    public static byte flagsOfParticle(SingleQuadParticle p) {
        if (p instanceof IsomorphParticleFlags pf) {
            byte f = pf.isomorph$extractFlags();
            if (f >= 0) {
                return f;
            }
        }
        return flagsOfParticleSlow(p);
    }

    private static byte flagsOfParticleSlow(SingleQuadParticle p) {
        byte f = flagsOf(p.getClass());
        if (p instanceof IsomorphParticleFlags pf) {
            pf.isomorph$setExtractFlags(f);
        }
        return f;
    }

    public static byte flagsOfThreadSafe(SingleQuadParticle p) {
        if (p instanceof IsomorphParticleFlags pf) {
            byte f = pf.isomorph$extractFlags();
            if (f >= 0) {
                return f;
            }
        }
        return flagsOfThreadSafeSlow(p);
    }

    private static byte flagsOfThreadSafeSlow(SingleQuadParticle p) {
        byte f = CLASS_FLAGS.get(p.getClass());
        if (p instanceof IsomorphParticleFlags pf) {
            pf.isomorph$setExtractFlags(f);
        }
        return f;
    }

    public static float conservativeQuadSizeThreadSafe(SingleQuadParticle p, byte flags) {
        if ((flags & (FLAG_STD_SIZE | FLAG_FLAME | FLAG_PORTAL | FLAG_ASH_SMOKE)) != 0) {
            return ((SingleQuadParticleAccessor) p).isomorph$quadSize();
        }
        return Float.NaN;
    }

    public static boolean extractWorkerThreadSafe(
            SingleQuadParticle p,
            byte flags,
            SpatialLightCache lightCache,
            ClientLevel expectedLevel,
            double camX, double camY, double camZ,
            float camQx, float camQy, float camQz, float camQw,
            float partialTick,
            WorkerSoaBuffer buf) {
        if ((flags & FLAG_DIRECT_OK) == 0) {
            return false;
        }
        int kind = flags & (FLAG_FLAME | FLAG_PORTAL | FLAG_ASH_SMOKE | FLAG_CAMPFIRE);
        if (kind == 0) {
            return false;
        }
        if ((kind & (FLAG_ASH_SMOKE | FLAG_CAMPFIRE)) != 0 && (flags & FLAG_STD_LIGHT) == 0) {
            return false;
        }
        SingleQuadParticleAccessor qAcc = (SingleQuadParticleAccessor) p;
        if (qAcc.isomorph$sprite() == null) {
            return false;
        }
        ParticlePosAccessor pos = (ParticlePosAccessor) p;
        if (pos.isomorph$level() != expectedLevel) {
            return false;
        }
        double x = pos.isomorph$x();
        double y = pos.isomorph$y();
        double z = pos.isomorph$z();
        int bx = Mth.floor(x);
        int by = Mth.floor(y);
        int bz = Mth.floor(z);
        int baseLight;
        if (bx == buf.lastBx && by == buf.lastBy && bz == buf.lastBz) {
            baseLight = buf.lastBaseLight;
            buf.lightHits++;
        } else {
            baseLight = lightCache.getReadOnly(bx, by, bz);
            if (baseLight == SpatialLightCache.MISS) {
                buf.lightMisses++;
                return false;
            }
            buf.lastBx = bx;
            buf.lastBy = by;
            buf.lastBz = bz;
            buf.lastBaseLight = baseLight;
            buf.lightHits++;
        }

        double dt = partialTick;
        float px = (float) (Mth.lerp(dt, pos.isomorph$xo(), x) - camX);
        float py = (float) (Mth.lerp(dt, pos.isomorph$yo(), y) - camY);
        float pz = (float) (Mth.lerp(dt, pos.isomorph$zo(), z) - camZ);

        float qx = camQx, qy = camQy, qz = camQz, qw = camQw;
        float roll = qAcc.isomorph$roll();
        if (roll != 0.0f) {
            Quaternionf q = buf.quat;
            q.set(camQx, camQy, camQz, camQw).rotateZ(Mth.lerp(partialTick, qAcc.isomorph$oRoll(), roll));
            qx = q.x;
            qy = q.y;
            qz = q.z;
            qw = q.w;
        }

        SingleQuadParticle.Layer layer;
        float size;
        int light;
        if ((kind & FLAG_FLAME) != 0) {
            layer = SingleQuadParticle.Layer.OPAQUE;
            float f = ((float) pos.isomorph$age() + partialTick) / (float) pos.isomorph$lifetime();
            size = qAcc.isomorph$quadSize() * (1.0f - f * f * 0.5f);
            light = LightCoordsUtil.addSmoothBlockEmission(baseLight, f);
        } else if ((kind & FLAG_PORTAL) != 0) {
            layer = SingleQuadParticle.Layer.OPAQUE;
            float age = (float) pos.isomorph$age();
            float life = (float) pos.isomorph$lifetime();
            float s = 1.0f - (age + partialTick) / life;
            size = qAcc.isomorph$quadSize() * (1.0f - s * s);
            float lf = age / life;
            lf = lf * lf;
            lf = lf * lf;
            light = LightCoordsUtil.addSmoothBlockEmission(baseLight, lf);
        } else if ((kind & FLAG_ASH_SMOKE) != 0) {
            layer = SingleQuadParticle.Layer.OPAQUE;
            size = qAcc.isomorph$quadSize() * Math.clamp(
                    ((float) pos.isomorph$age() + partialTick) / (float) pos.isomorph$lifetime() * 32.0f,
                    0.0f, 1.0f);
            light = baseLight;
        } else {
            layer = SingleQuadParticle.Layer.TRANSLUCENT;
            size = qAcc.isomorph$quadSize();
            light = baseLight;
        }

        int idx = buf.outCount;
        buf.px[idx] = px;
        buf.py[idx] = py;
        buf.pz[idx] = pz;
        buf.qx[idx] = qx;
        buf.qy[idx] = qy;
        buf.qz[idx] = qz;
        buf.qw[idx] = qw;
        buf.size[idx] = size;
        buf.u0[idx] = qAcc.isomorph$getU0();
        buf.u1[idx] = qAcc.isomorph$getU1();
        buf.v0[idx] = qAcc.isomorph$getV0();
        buf.v1[idx] = qAcc.isomorph$getV1();
        buf.argb[idx] = ARGB.colorFromFloat(
                qAcc.isomorph$alpha(), qAcc.isomorph$rCol(), qAcc.isomorph$gCol(), qAcc.isomorph$bCol());
        buf.light[idx] = light;
        buf.layers[idx] = layer;
        if (idx == 0) {
            buf.firstLayer = layer;
            buf.uqx = qx;
            buf.uqy = qy;
            buf.uqz = qz;
            buf.uqw = qw;
        } else {
            if (buf.uniformLayer && layer != buf.firstLayer) {
                buf.uniformLayer = false;
            }
            if (buf.uniformQuat && (qx != buf.uqx || qy != buf.uqy || qz != buf.uqz || qw != buf.uqw)) {
                buf.uniformQuat = false;
            }
        }
        buf.outCount = idx + 1;
        return true;
    }

    public static float conservativeQuadSize(SingleQuadParticle p, float partialTick) {
        return conservativeQuadSize(p, flagsOfParticle(p), partialTick);
    }

    public static float conservativeQuadSize(SingleQuadParticle p, byte flags, float partialTick) {
        if ((flags & (FLAG_STD_SIZE | FLAG_FLAME | FLAG_PORTAL)) != 0) {
            return ((SingleQuadParticleAccessor) p).isomorph$quadSize();
        }
        return p.getQuadSize(partialTick);
    }

    public static boolean tryExtractDirect(
            SingleQuadParticle p,
            QuadParticleRenderState renderState,
            IsomorphQuadRenderStateAccess rsAccess,
            double camX,
            double camY,
            double camZ,
            float camQx,
            float camQy,
            float camQz,
            float camQw,
            float partialTick) {
        return tryExtractDirectFused(
                p, flagsOf(p.getClass()), renderState, rsAccess,
                camX, camY, camZ, camQx, camQy, camQz, camQw, partialTick);
    }

    public static boolean tryExtractDirectFused(
            SingleQuadParticle p,
            byte flags,
            QuadParticleRenderState renderState,
            IsomorphQuadRenderStateAccess rsAccess,
            double camX,
            double camY,
            double camZ,
            float camQx,
            float camQy,
            float camQz,
            float camQw,
            float partialTick) {
        if ((flags & FLAG_DIRECT_OK) == 0) {
            return false;
        }
        SingleQuadParticleAccessor qAcc = (SingleQuadParticleAccessor) p;
        TextureAtlasSprite sprite = qAcc.isomorph$sprite();
        if (sprite == null) {
            return false;
        }
        SingleQuadParticle.Layer layer = (flags & (FLAG_FLAME | FLAG_PORTAL)) != 0
                ? SingleQuadParticle.Layer.OPAQUE
                : qAcc.isomorph$getLayer();
        QuadParticleStorageAccess storage;
        if (renderState == cachedRs && layer == cachedLayer) {
            storage = cachedStorage;
        } else {
            storage = rsAccess.isomorph$getActiveSoaStorage(layer);
            if (storage != null) {
                cachedRs = renderState;
                cachedLayer = layer;
                cachedStorage = storage;
            }
        }

        ParticlePosAccessor pos = (ParticlePosAccessor) p;
        double x = pos.isomorph$x();
        double y = pos.isomorph$y();
        double z = pos.isomorph$z();
        double dt = partialTick;
        float px = (float) (Mth.lerp(dt, pos.isomorph$xo(), x) - camX);
        float py = (float) (Mth.lerp(dt, pos.isomorph$yo(), y) - camY);
        float pz = (float) (Mth.lerp(dt, pos.isomorph$zo(), z) - camZ);

        float qx = camQx, qy = camQy, qz = camQz, qw = camQw;
        float roll = qAcc.isomorph$roll();
        if (roll != 0.0f) {
            SCRATCH_QUAT.set(camQx, camQy, camQz, camQw).rotateZ(Mth.lerp(partialTick, qAcc.isomorph$oRoll(), roll));
            qx = SCRATCH_QUAT.x;
            qy = SCRATCH_QUAT.y;
            qz = SCRATCH_QUAT.z;
            qw = SCRATCH_QUAT.w;
        }

        float size;
        int light;
        if ((flags & FLAG_FLAME) != 0) {
            float f = ((float) pos.isomorph$age() + partialTick) / (float) pos.isomorph$lifetime();
            size = qAcc.isomorph$quadSize() * (1.0f - f * f * 0.5f);
            int base = IsomorphModules.LIGHT
                    ? IsomorphLightCache.getDirectRenderThread(x, y, z, pos.isomorph$level())
                    : pos.isomorph$getLightCoords(partialTick);
            light = IsomorphModules.LIGHT ? LightCoordsUtil.addSmoothBlockEmission(base, f) : base;
        } else if ((flags & FLAG_PORTAL) != 0) {
            float age = (float) pos.isomorph$age();
            float life = (float) pos.isomorph$lifetime();
            float s = 1.0f - (age + partialTick) / life;
            size = qAcc.isomorph$quadSize() * (1.0f - s * s);
            if (IsomorphModules.LIGHT) {
                float lf = age / life;
                lf = lf * lf;
                lf = lf * lf;
                int base = IsomorphLightCache.getDirectRenderThread(x, y, z, pos.isomorph$level());
                light = LightCoordsUtil.addSmoothBlockEmission(base, lf);
            } else {
                light = pos.isomorph$getLightCoords(partialTick);
            }
        } else {
            size = (flags & FLAG_STD_SIZE) != 0 ? qAcc.isomorph$quadSize() : p.getQuadSize(partialTick);
            if ((flags & FLAG_STD_LIGHT) != 0 && IsomorphModules.LIGHT) {
                light = IsomorphLightCache.getDirectRenderThread(x, y, z, pos.isomorph$level());
            } else {
                light = pos.isomorph$getLightCoords(partialTick);
            }
        }

        float u0 = qAcc.isomorph$getU0();
        float u1 = qAcc.isomorph$getU1();
        float v0 = qAcc.isomorph$getV0();
        float v1 = qAcc.isomorph$getV1();

        int argb = ARGB.colorFromFloat(
                qAcc.isomorph$alpha(), qAcc.isomorph$rCol(), qAcc.isomorph$gCol(), qAcc.isomorph$bCol());

        if (storage != null && storage.isomorph$addParticle(
                px, py, pz, qx, qy, qz, qw, size, u0, u1, v0, v1, argb, light)) {
            rsAccess.isomorph$incParticleCount();
            return true;
        }
        cachedRs = null;
        renderState.add(layer, px, py, pz, qx, qy, qz, qw, size, u0, u1, v0, v1, argb, light);
        return true;
    }

    public static boolean tryExtractDirect(
            SingleQuadParticle p, QuadParticleRenderState renderState, Camera camera, float partialTick) {
        Vec3 camPos = camera.position();
        Quaternionf rot = camera.rotation();
        return tryExtractDirect(
                p, renderState, (IsomorphQuadRenderStateAccess) (Object) renderState,
                camPos.x(), camPos.y(), camPos.z(),
                rot.x, rot.y, rot.z, rot.w, partialTick);
    }

    private static boolean isOverridden(Class<?> cls, Class<?> baseDeclarer, String name, Class<?>... params) {
        Class<?> c = cls;
        while (c != null && c != baseDeclarer && c != Object.class) {
            try {
                Method m = c.getDeclaredMethod(name, params);
                if (m != null) {
                    return true;
                }
            } catch (NoSuchMethodException ignored) {
            }
            c = c.getSuperclass();
        }
        return false;
    }
}
