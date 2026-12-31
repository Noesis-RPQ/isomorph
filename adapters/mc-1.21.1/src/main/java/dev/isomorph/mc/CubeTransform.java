package dev.isomorph.mc;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.isomorph.core.l5.BoxAffineCompiler;
import dev.isomorph.mc.mixin.PoseAccessor;
import net.minecraft.client.model.geom.ModelPart;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

public final class CubeTransform {
    private static final Vector3f TEMP = new Vector3f();

    private CubeTransform() {}

    public static void write(PoseStack.Pose pose, ModelPart.Polygon[] faces, byte[] faceNormals,
            float x0, float y0, float z0, float x1, float y1, float z1,
            boolean useSodiumMath,
            float[] x, float[] y, float[] z, int[] normals) {
        Matrix4f m = pose.pose();
        if (useSodiumMath) {
            Matrix3f n = pose.normal();
            boolean trusted = ((PoseAccessor) (Object) pose).isomorph$trustedNormals();
            BoxAffineCompiler.computeAffineCornersAndNormals(x0, y0, z0, x1, y1, z1,
                    m.m00(), m.m01(), m.m02(), m.m10(), m.m11(), m.m12(),
                    m.m20(), m.m21(), m.m22(), m.m30(), m.m31(), m.m32(),
                    n.m00(), n.m01(), n.m02(), n.m10(), n.m11(), n.m12(),
                    n.m20(), n.m21(), n.m22(), trusted, true, x, y, z, normals);
            return;
        }

        for (int i = 0; i < 8; i++) {
            m.transformPosition((i & 1) == 0 ? x0 : x1, (i & 2) == 0 ? y0 : y1, (i & 4) == 0 ? z0 : z1, TEMP);
            x[i] = TEMP.x;
            y[i] = TEMP.y;
            z[i] = TEMP.z;
        }
        for (int i = 0; i < faces.length; i++) {
            pose.transformNormal(faces[i].normal, TEMP);
            normals[faceNormals[i]] = BoxAffineCompiler.packNormal(TEMP.x, TEMP.y, TEMP.z);
        }
    }
}
