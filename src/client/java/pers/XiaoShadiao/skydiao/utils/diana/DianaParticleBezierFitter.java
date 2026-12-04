package pers.XiaoShadiao.skydiao.utils.diana;

import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * 复刻 SkyHanni 的 ParticlePathBezierFitter：
 * 对铲子喷出的粒子轨迹按时间参数做三次多项式最小二乘拟合，
 * 再用轨迹起点的导数方向外推出下一个埋点的大致位置。
 */
public class DianaParticleBezierFitter {

    private static final int DEGREE = 3;
    /** 同一个粒子位置重复出现时的判定阈值（平方）。 */
    private static final double REPEAT_TOLERANCE_SQ = 0.0001;

    private final List<Vec3> points = new ArrayList<>();

    public void reset() {
        points.clear();
    }

    public int size() {
        return points.size();
    }

    public List<Vec3> getPoints() {
        return points;
    }

    /**
     * @return 是否真正加入了新点（第一个点和重复点都返回 false）
     */
    public boolean tryAdd(Vec3 location, double maxDistanceToLast) {
        if (points.isEmpty()) {
            points.add(location);
            return false;
        }
        Vec3 last = points.get(points.size() - 1);
        if (last.distanceTo(location) > maxDistanceToLast) {
            return false;
        }
        for (Vec3 point : points) {
            if (point.distanceToSqr(location) < REPEAT_TOLERANCE_SQ) {
                return false;
            }
        }
        points.add(location);
        return true;
    }

    public Vec3 solve() {
        if (points.size() <= DEGREE) {
            return null;
        }

        double[] x = fitAxis(0);
        double[] y = fitAxis(1);
        double[] z = fitAxis(2);
        if (x == null || y == null || z == null) {
            return null;
        }

        // t=0 处的导数就是一次项系数
        Vec3 derivative = new Vec3(x[1], y[1], z[1]);
        double derivativeLength = derivative.length();
        if (derivativeLength < 1e-9) {
            return null;
        }

        double controlPointDistance = computePitchWeight(derivative);
        if (!Double.isFinite(controlPointDistance)) {
            return null;
        }

        double t = 3 * controlPointDistance / derivativeLength;
        if (!Double.isFinite(t)) {
            return null;
        }

        return new Vec3(eval(x, t), eval(y, t), eval(z, t));
    }

    private double[] fitAxis(int axis) {
        int n = points.size();
        double[][] matrix = new double[DEGREE + 1][DEGREE + 1];
        double[] vector = new double[DEGREE + 1];

        for (int i = 0; i < n; i++) {
            double t = i;
            double[] basis = {1, t, t * t, t * t * t};
            double value = axis == 0 ? points.get(i).x : axis == 1 ? points.get(i).y : points.get(i).z;
            for (int row = 0; row <= DEGREE; row++) {
                vector[row] += basis[row] * value;
                for (int col = 0; col <= DEGREE; col++) {
                    matrix[row][col] += basis[row] * basis[col];
                }
            }
        }

        return solveLinear(matrix, vector);
    }

    private static double[] solveLinear(double[][] matrix, double[] vector) {
        int n = vector.length;
        for (int col = 0; col < n; col++) {
            int pivot = col;
            for (int row = col + 1; row < n; row++) {
                if (Math.abs(matrix[row][col]) > Math.abs(matrix[pivot][col])) {
                    pivot = row;
                }
            }
            if (Math.abs(matrix[pivot][col]) < 1e-12) {
                return null;
            }
            if (pivot != col) {
                double[] tmpRow = matrix[pivot];
                matrix[pivot] = matrix[col];
                matrix[col] = tmpRow;
                double tmpValue = vector[pivot];
                vector[pivot] = vector[col];
                vector[col] = tmpValue;
            }

            for (int row = col + 1; row < n; row++) {
                double factor = matrix[row][col] / matrix[col][col];
                for (int k = col; k < n; k++) {
                    matrix[row][k] -= factor * matrix[col][k];
                }
                vector[row] -= factor * vector[col];
            }
        }

        double[] result = new double[n];
        for (int row = n - 1; row >= 0; row--) {
            double sum = vector[row];
            for (int col = row + 1; col < n; col++) {
                sum -= matrix[row][col] * result[col];
            }
            result[row] = sum / matrix[row][row];
        }
        return result;
    }

    private static double eval(double[] coefficients, double t) {
        return ((coefficients[3] * t + coefficients[2]) * t + coefficients[1]) * t + coefficients[0];
    }

    /**
     * 复刻 SkyHanni 的经验俯仰权重公式，用来修正粒子轨迹的抛物线弧度。
     */
    private static double computePitchWeight(Vec3 derivative) {
        double xzLength = Math.sqrt(derivative.x * derivative.x + derivative.z * derivative.z);
        double pitchRadians = -Math.atan2(derivative.y, xzLength);

        // 解 y = atan2(sin(x) - 0.75, cos(x))，二分法求 x
        double guessPitch = pitchRadians;
        double resultPitch = Math.atan2(Math.sin(guessPitch) - 0.75, Math.cos(guessPitch));
        double windowMax = Math.PI / 2;
        double windowMin = -Math.PI / 2;
        for (int i = 0; i < 100; i++) {
            if (resultPitch < pitchRadians) {
                windowMin = guessPitch;
            } else {
                windowMax = guessPitch;
            }
            guessPitch = (windowMin + windowMax) / 2;
            resultPitch = Math.atan2(Math.sin(guessPitch) - 0.75, Math.cos(guessPitch));
            if (resultPitch == pitchRadians) {
                break;
            }
        }

        return Math.sqrt(24 * Math.sin(guessPitch - Math.PI) + 25);
    }
}
