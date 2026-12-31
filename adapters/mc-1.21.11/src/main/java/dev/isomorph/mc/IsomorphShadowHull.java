package dev.isomorph.mc;

import dev.isomorph.core.visibility.LightHull;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector4f;

public final class IsomorphShadowHull {
    private static final LightHull HULL = new LightHull();
    private static final Matrix4f CAPTURED_VP = new Matrix4f();
    private static final Matrix4f INV_VP = new Matrix4f();
    private static final Vector4f TMP_V4 = new Vector4f();
    private static final float[] CORNERS = new float[24];

    private static double camX, camY, camZ;
    private static float defaultSunX, defaultSunY, defaultSunZ;
    private static boolean frameCaptured;
    private static boolean hullBuilt;

    private IsomorphShadowHull() {}

    public static void captureFrame(
            ClientLevel level, Camera camera, Matrix4f modelView, Matrix4f projection,
            DeltaTracker deltaTracker) {
        hullBuilt = false;
        if (!IsomorphClient.enabled || level == null || camera == null) {
            frameCaptured = false;
            return;
        }
        Vec3 pos = camera.position();
        camX = pos.x;
        camY = pos.y;
        camZ = pos.z;
        CAPTURED_VP.set(projection).mul(modelView);

        float partial = deltaTracker.getGameTimeDeltaPartialTick(false);
        double frac = (((level.getDayTime() % 24000L) + partial) / 24000.0) - 0.25;
        if (frac < 0.0) frac += 1.0;
        double rad = frac * (Math.PI * 2.0);

        defaultSunX = (float) (-Math.sin(rad));
        defaultSunY = (float) Math.cos(rad);
        defaultSunZ = 0.0f;
        frameCaptured = true;
    }

    public static boolean buildForLightDir(float lx, float ly, float lz) {
        if (!frameCaptured) return false;
        INV_VP.set(CAPTURED_VP).invert();
        int k = 0;
        for (int iz = 0; iz < 2; iz++) {
            float nz = iz == 0 ? -1.0f : 1.0f;
            for (int iy = 0; iy < 2; iy++) {
                float ny = iy == 0 ? -1.0f : 1.0f;
                for (int ix = 0; ix < 2; ix++) {
                    float nx = ix == 0 ? -1.0f : 1.0f;
                    TMP_V4.set(nx, ny, nz, 1.0f).mul(INV_VP);
                    float invW = Math.abs(TMP_V4.w) > 1e-7f ? (1.0f / TMP_V4.w) : 1.0f;
                    CORNERS[k++] = TMP_V4.x * invW;
                    CORNERS[k++] = TMP_V4.y * invW;
                    CORNERS[k++] = TMP_V4.z * invW;
                }
            }
        }
        HULL.build(CORNERS, lx, ly, lz);
        hullBuilt = HULL.planeCount() > 0;
        return hullBuilt;
    }

    public static boolean castsVisibleShadow(
            double minX, double minY, double minZ,
            double maxX, double maxY, double maxZ) {
        if (!hullBuilt && !buildForLightDir(defaultSunX, defaultSunY, defaultSunZ)) {
            return true;
        }
        return HULL.canCastVisibleShadow(
                (float) (minX - camX), (float) (minY - camY), (float) (minZ - camZ),
                (float) (maxX - camX), (float) (maxY - camY), (float) (maxZ - camZ));
    }

    public static int cullBatchSoA(
            float[] minX, float[] minY, float[] minZ,
            float[] maxX, float[] maxY, float[] maxZ,
            int count, byte[] outVisible) {
        if (!hullBuilt && !buildForLightDir(defaultSunX, defaultSunY, defaultSunZ)) {
            java.util.Arrays.fill(outVisible, 0, count, (byte) 1);
            return count;
        }
        return HULL.filterShadowCastersSoA(minX, minY, minZ, maxX, maxY, maxZ, count, outVisible);
    }

    public static int activePlaneCount() {
        return hullBuilt ? HULL.planeCount() : 0;
    }
}
