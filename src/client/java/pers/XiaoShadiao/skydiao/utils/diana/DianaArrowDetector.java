package pers.XiaoShadiao.skydiao.utils.diana;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Predicate;

/**
 * 复刻 SkyHanni 的 ArrowGuessBurrow：
 * 从一组 DUST 粒子点中识别出 Hypixel 挖完埋点后射出的粒子箭，
 * 再把箭的射线和 Hub 地面方块求交，得到下一个埋点的候选位置。
 */
public final class DianaArrowDetector {

    private static final int SHAFT_LENGTH = 20;
    private static final double PARTICLE_DETECTION_TOLERANCE = 0.12;
    private static final int COUNT_NEAR_TIP = 4;
    private static final int COUNT_NEAR_BASE = 2;
    private static final double EPSILON = 1e-6;

    private DianaArrowDetector() {
    }

    public record Range(int min, int max) {
    }

    public record Ray(Vec3 origin, Vec3 direction) {
    }

    public static Range rangeFromColor(float x, float y, float z) {
        if (near(x, 0) && near(y, 128) && near(z, 0)) {
            return new Range(0, 117);
        }
        if (near(x, 255) && near(y, 255) && near(z, 0)) {
            return new Range(112, 282);
        }
        if (near(x, 255) && near(y, 0) && near(z, 0)) {
            return new Range(281, 600);
        }
        return null;
    }

    private static boolean near(float value, float expected) {
        return Math.abs(value - expected) < 0.5f;
    }

    /**
     * @return 识别出的箭射线；没有找到完整箭杆时返回 null
     */
    public static Ray detectArrow(Collection<Vec3> points) {
        List<Vec3> line = findLine(points);
        if (line.isEmpty()) {
            return null;
        }

        // 箭头尖端附近有 4 个粒子，箭尾附近有 2 个
        Vec3 candidate1 = line.get(1);
        Vec3 candidate2 = line.get(line.size() - 2);
        int count1 = countNear(points, candidate1);
        int count2 = countNear(points, candidate2);
        if (!((count1 == COUNT_NEAR_TIP && count2 == COUNT_NEAR_BASE)
                || (count1 == COUNT_NEAR_BASE && count2 == COUNT_NEAR_TIP))) {
            return null;
        }

        Vec3 base;
        Vec3 tip;
        if (count1 == COUNT_NEAR_TIP) {
            tip = line.get(0);
            base = line.get(line.size() - 1);
        } else {
            tip = line.get(line.size() - 1);
            base = line.get(0);
        }

        // 粒子箭整体比方块中心高 1.5 格
        Vec3 adjustedBase = base.subtract(0, 1.5, 0);
        Vec3 adjustedTip = tip.subtract(0, 1.5, 0);
        Vec3 direction = adjustedTip.subtract(adjustedBase);
        if (direction.lengthSqr() < EPSILON) {
            return null;
        }
        return new Ray(adjustedBase, direction.normalize());
    }

    private static List<Vec3> findLine(Collection<Vec3> points) {
        for (Vec3 point : points) {
            List<Vec3> line = new ArrayList<>();
            line.add(point);
            if (extendLine(line, points)) {
                return line;
            }
        }
        return List.of();
    }

    private static boolean extendLine(List<Vec3> line, Collection<Vec3> points) {
        if (line.size() == SHAFT_LENGTH) {
            return true;
        }

        Vec3 nextPoint = null;
        double minDistance = Double.MAX_VALUE;
        Vec3 last = line.get(line.size() - 1);
        Vec3 second = line.size() > 1 ? line.get(1) : line.get(0);

        for (Vec3 point : points) {
            if (line.contains(point)) {
                continue;
            }
            double distance = last.distanceTo(point);
            if (distance > PARTICLE_DETECTION_TOLERANCE) {
                continue;
            }
            if (!isCollinear(line.get(0), second, point)) {
                continue;
            }
            if (distance < minDistance) {
                minDistance = distance;
                nextPoint = point;
            }
        }

        if (nextPoint != null) {
            line.add(nextPoint);
            if (extendLine(line, points)) {
                return true;
            }
            line.remove(line.size() - 1);
        }
        return false;
    }

    private static boolean isCollinear(Vec3 a, Vec3 b, Vec3 c) {
        Vec3 ab = b.subtract(a);
        Vec3 ac = c.subtract(a);
        return ab.cross(ac).lengthSqr() < EPSILON;
    }

    private static int countNear(Collection<Vec3> points, Vec3 origin) {
        int count = 0;
        double maxDistSq = PARTICLE_DETECTION_TOLERANCE * PARTICLE_DETECTION_TOLERANCE;
        for (Vec3 point : points) {
            if (!point.equals(origin) && point.distanceToSqr(origin) <= maxDistSq) {
                count++;
            }
        }
        return count;
    }

    /**
     * 沿箭的射线逐格采样，找出所有“合法地面方块”，再按到射线的距离打分取最优。
     */
    public static List<BlockPos> findCandidates(Ray ray, Range range, Predicate<BlockPos> isBlockValid) {
        Vec3 origin = ray.origin();
        Vec3 direction = ray.direction();
        Vec3 end = origin.add(direction.scale(range.max()));

        double[] diff = {end.x - origin.x, end.y - origin.y, end.z - origin.z};
        int axis = -1;
        double minChange = Double.MAX_VALUE;
        for (int i = 0; i < 3; i++) {
            double change = Math.abs(diff[i]);
            if (change > 0.9 && change < minChange) {
                minChange = change;
                axis = i;
            }
        }
        if (axis < 0) {
            return List.of();
        }

        double originAxis = axis == 0 ? origin.x : axis == 1 ? origin.y : origin.z;
        double directionAxis = axis == 0 ? direction.x : axis == 1 ? direction.y : direction.z;
        int iterations = (int) Math.abs(diff[axis]);
        if (iterations <= 0 || iterations > 2000) {
            return List.of();
        }

        Map<BlockPos, Candidate> candidates = new LinkedHashMap<>();
        for (int i = 1; i <= iterations; i++) {
            double axisValue = originAxis + i * Math.signum(directionAxis);
            double t = (axisValue - originAxis) / directionAxis;
            if (t < 0) {
                continue;
            }
            Vec3 point = origin.add(direction.scale(t));
            BlockPos blockPos = BlockPos.containing(point.x, point.y, point.z);
            if (!isBlockValid.test(blockPos)) {
                continue;
            }

            Vec3 blockCenter = Vec3.atCenterOf(blockPos);
            double distanceToRay = distanceToRay(ray, blockCenter);
            double distanceFromOrigin = point.distanceTo(origin);
            if (distanceFromOrigin < 1e-9) {
                continue;
            }
            double scaledDistance = Math.round(distanceToRay * 500000 / distanceFromOrigin * 100) / 100.0;
            candidates.put(blockPos.immutable(), new Candidate(scaledDistance, distanceFromOrigin));
        }

        if (candidates.isEmpty()) {
            return List.of();
        }

        double minValue = candidates.values().stream().mapToDouble(Candidate::score).min().orElse(0);
        List<BlockPos> result = new ArrayList<>();
        for (Map.Entry<BlockPos, Candidate> entry : candidates.entrySet()) {
            Candidate candidate = entry.getValue();
            if (candidate.score() == minValue && (int) candidate.distanceFromOrigin() >= range.min()
                    && (int) candidate.distanceFromOrigin() <= range.max()) {
                result.add(entry.getKey());
            }
        }
        return result;
    }

    private static double distanceToRay(Ray ray, Vec3 point) {
        Vec3 toPoint = point.subtract(ray.origin());
        double along = toPoint.dot(ray.direction());
        if (along < 0) {
            return Double.MAX_VALUE;
        }
        Vec3 closest = ray.origin().add(ray.direction().scale(along));
        return closest.distanceTo(point);
    }

    public static String rayKey(Ray ray) {
        return String.format(
                Locale.ROOT,
                "%.2f,%.2f,%.2f|%.3f,%.3f,%.3f",
                ray.origin().x, ray.origin().y, ray.origin().z,
                ray.direction().x, ray.direction().y, ray.direction().z
        );
    }

    private record Candidate(double score, double distanceFromOrigin) {
    }
}
