package dev.isomorph.mc;

import net.minecraft.client.renderer.state.level.QuadParticleRenderState;

public interface QuadParticleStorageAccess {
    float[] isomorph$floats();
    int[] isomorph$ints();
    int isomorph$count();
    void isomorph$forEachVanilla(QuadParticleRenderState.ParticleConsumer consumer);

    boolean isomorph$addParticle(
            float px, float py, float pz,
            float qx, float qy, float qz, float qw,
            float size, float u0, float u1, float v0, float v1,
            int argb, int light);

    boolean isomorph$appendSoaBulk(
            float[] px, float[] py, float[] pz,
            float[] qx, float[] qy, float[] qz, float[] qw,
            float[] size, float[] u0, float[] u1, float[] v0, float[] v1,
            int[] argb, int[] light,
            int srcOff, int count,
            boolean sliceUniformQuat, float uqx, float uqy, float uqz, float uqw);

    void isomorph$vanillaAdd(
            float px, float py, float pz,
            float qx, float qy, float qz, float qw,
            float size, float u0, float u1, float v0, float v1,
            int argb, int light);

    boolean isomorph$usedSoa();
    boolean isomorph$uniformQuat();
    float isomorph$uqx();
    float isomorph$uqy();
    float isomorph$uqz();
    float isomorph$uqw();

    float[] isomorph$px();
    float[] isomorph$py();
    float[] isomorph$pz();
    float[] isomorph$qx();
    float[] isomorph$qy();
    float[] isomorph$qz();
    float[] isomorph$qw();
    float[] isomorph$size();
    float[] isomorph$u0();
    float[] isomorph$u1();
    float[] isomorph$v0();
    float[] isomorph$v1();
    int[] isomorph$argb();
    int[] isomorph$light();
}
