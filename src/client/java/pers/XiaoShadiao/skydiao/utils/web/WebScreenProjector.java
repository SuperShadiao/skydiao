package pers.XiaoShadiao.skydiao.utils.web;

import net.minecraft.client.Camera;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector4f;

/**
 * 世界内网页屏幕的几何定义与鼠标投影。
 * 屏幕平面 x = -19，z 从 -28 到 -44（宽 16），y 从 118 到 109（16:9 高 9）。
 */
public final class WebScreenProjector {

    public static final float SCREEN_X = -19.0F;
    public static final float TOP_Y = 118.0F;
    public static final float BOTTOM_Y = 109.0F;
    public static final float LEFT_Z = -28.0F;
    public static final float RIGHT_Z = -44.0F;

    private WebScreenProjector() {
    }

    /**
     * 把鼠标位置反投影成一条世界射线，与该屏幕平面求交，再把交点换算成网页 UV。
     * 鼠标没有落在屏幕面上时返回 null。
     */
    public static float[] project(Camera camera, double mouseX, double mouseY,
                                  int screenWidth, int screenHeight) {
        if (camera == null || screenWidth <= 0 || screenHeight <= 0) {
            return null;
        }
        Vec3 origin = camera.position();
        if (origin == null) {
            return null;
        }

        // 相机矩阵只含旋转与投影，不含平移，所以射线方向是相对相机的
        Matrix4f inverse = new Matrix4f(camera.getViewRotationProjectionMatrix(new Matrix4f())).invert();
        float ndcX = (float) (mouseX / screenWidth * 2.0 - 1.0);
        float ndcY = 1.0F - (float) (mouseY / screenHeight * 2.0);

        Vector4f near = inverse.transform(new Vector4f(ndcX, ndcY, -1.0F, 1.0F));
        Vector4f far = inverse.transform(new Vector4f(ndcX, ndcY, 1.0F, 1.0F));
        if (near.w == 0.0F || far.w == 0.0F) {
            return null;
        }
        near.div(near.w);
        far.div(far.w);
        float dirX = far.x - near.x;
        float dirY = far.y - near.y;
        float dirZ = far.z - near.z;

        if (Math.abs(dirX) < 1.0E-6F) {
            return null;
        }
        double t = (SCREEN_X - origin.x) / dirX;
        if (t <= 0.0) {
            return null;
        }
        double hitY = origin.y + dirY * t;
        double hitZ = origin.z + dirZ * t;
        if (hitY > TOP_Y || hitY < BOTTOM_Y || hitZ > LEFT_Z || hitZ < RIGHT_Z) {
            return null;
        }

        float u = (float) ((LEFT_Z - hitZ) / (LEFT_Z - RIGHT_Z));
        float v = (float) ((TOP_Y - hitY) / (TOP_Y - BOTTOM_Y));
        return new float[] { u, v };
    }
}
