package pers.XiaoShadiao.skydiao.utils;

import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

public final class RenderUtils {

    private RenderUtils() {
    }

    /**
     * 判断一个世界坐标点是否能被相机看到（不在相机背后，且位于视锥内）。
     * 只做几何判定，不考虑距离和方块遮挡，内部不产生额外分配。
     */
    public static boolean canBeSeenOnWorld(Vec3 pos, CameraRenderState camera) {
        if (isBehindCamera(pos, camera)) {
            return false;
        }
        return camera.cullFrustum.pointInFrustum(pos.x, pos.y, pos.z);
    }

    /**
     * 带包围盒半径的版本，用于文字这类有宽高的 billboard：
     * 中心点已经在视锥外，但边缘还有一部分可见时不会被整块裁掉。
     * 注意会分配一个 AABB。
     */
    public static boolean canBeSeenOnWorld(Vec3 pos, float radius, CameraRenderState camera) {
        if (isBehindCamera(pos, camera)) {
            return false;
        }
        if (radius <= 0) {
            return camera.cullFrustum.pointInFrustum(pos.x, pos.y, pos.z);
        }
        return camera.cullFrustum.isVisible(new AABB(pos, pos).inflate(radius));
    }

    /**
     * 目标是否在相机背后。视线方向 = viewRotationMatrix 第三行取负（世界转视图的 -Z）。
     */
    private static boolean isBehindCamera(Vec3 pos, CameraRenderState camera) {
        double dx = pos.x - camera.pos.x;
        double dy = pos.y - camera.pos.y;
        double dz = pos.z - camera.pos.z;
        Matrix4f view = camera.viewRotationMatrix;
        return dx * -view.m20() + dy * -view.m21() + dz * -view.m22() <= 0;
    }
}
