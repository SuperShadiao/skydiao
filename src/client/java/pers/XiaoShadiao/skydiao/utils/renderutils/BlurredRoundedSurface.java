package pers.XiaoShadiao.skydiao.utils.renderutils;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.textures.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import net.minecraft.resources.Identifier;
import org.joml.Matrix3x2f;
import org.joml.Vector2f;
import org.lwjgl.system.MemoryStack;
import org.slf4j.LoggerFactory;

import java.util.*;

/**
 * 同帧磨砂玻璃效果：绘制带圆角的矩形，并在其周围做 GPU 模糊与辉光/阴影。
 *
 * <p>提取阶段（{@link #draw}）只记录一块圆角面板的几何信息，并往 {@link GuiRenderState} 里放一个
 * 「哨兵」GUI 元素，让它像普通 GUI 元素一样参与 z-order 排序，因此在正确的图层位置被绘制。
 * 真正的绘制发生在 GUI 渲染器执行该哨兵元素时：{@code GuiRenderer.executeDraw} 绑定我们的管线时，
 * 会顺带绑定模糊结果与面板参数（见 {@link #bindGlassComposite}）。世界渲染完成、GUI 绘制之前的
 * {@link #renderPending} 负责把当前画面拷贝并按 {@link #DOWNSAMPLE} 降采样后做两趟可分离高斯模糊。
 *
 * <p>调用方需保证在 {@link GuiRenderState} 对应的一帧内先 {@link #draw}，并在渲染器关闭时调用
 * {@link #close} 释放资源。
 */
public final class BlurredRoundedSurface {
    private static final float BLUR_SIGMA = 2F;
    private static final float GLOW_EXTENT = 8F;
    private static final int DOWNSAMPLE = 4;
    private static final int UNIFORM_FLOATS = 160;
    /** 默认玻璃底色：0x98000000（中性黑，不透明度 152/255），保持原有观感。 */
    private static final float DEFAULT_R = 0F;
    private static final float DEFAULT_G = 0F;
    private static final float DEFAULT_B = 0F;
    private static final float DEFAULT_A = 152F / 255F;
    /** 默认辉光颜色（原硬编码冷蓝）与强度，保持原有观感。 */
    private static final float DEFAULT_GLOW_R = 0.43F;
    private static final float DEFAULT_GLOW_G = 0.55F;
    private static final float DEFAULT_GLOW_B = 0.74F;
    private static final float DEFAULT_GLOW_A = 1F;
    private static final float DEFAULT_GLOW_RADIUS = 1.8F;
    /** 整圆的扫过角（度）。 */
    private static final float FULL_SWEEP = 360F;
    /** 每个 GUI 状态每帧待处理的面板；顺序即哨兵管线槽位顺序。 */
    private static final Map<GuiRenderState, List<Panel>> PENDING = new WeakHashMap<>();
    private static final RenderPipeline BLUR = RenderPipelines.registerOptional(pipeline("blurred_rounded_blur", false));
    /**
     * 供哨兵元素使用的管线。每个槽位一条独立管线，这样 {@code executeDraw} 里只凭管线就能定位到
     * 对应面板的参数；同时也避免 {@code GuiRenderer} 把多个面板合批进同一次绘制。
     */
    private static final List<RenderPipeline> GUI_PIPELINES = new ArrayList<>();
    private static final GpuTexture[] TEXTURES = new GpuTexture[3];
    private static final GpuTextureView[] VIEWS = new GpuTextureView[3];
    /** 0=降采样拷贝，1=水平高斯，2=垂直高斯。 */
    private static final GpuBuffer[] BLUR_UNIFORMS = new GpuBuffer[3];
    /** 每个槽位一份玻璃合成参数（面板位置、圆角、颜色、辉光等）。 */
    private static final List<GpuBuffer> GLASS_UNIFORMS = new ArrayList<>();
    private static GpuSampler sampler;
    private static int width;
    private static int height;
    private static int sampleWidth;
    private static int sampleHeight;
    private static boolean failed;

    private BlurredRoundedSurface() { }

    /** Coordinates use the current GUI pose, including the user's HUD scale/offset. */
    public static void draw(GuiGraphicsExtractor graphics, float x, float y, float w, float h, float radius) {
        draw(graphics, x, y, w, h, radius, DEFAULT_R, DEFAULT_G, DEFAULT_B, DEFAULT_A);
    }

    /**
     * Coordinates use the current GUI pose, including the user's HUD scale/offset.
     * {@code r/g/b/a} 为 0~1 的玻璃底色与不透明度，用于给圆角模糊区域着色（{@code a} 同时作为底色混合强度）。
     */
    public static void draw(GuiGraphicsExtractor graphics, float x, float y, float w, float h, float radius,
                            float r, float g, float b, float a) {
        drawInternal(graphics, x, y, w, h, true, true, radius, r, g, b, a,
                DEFAULT_GLOW_R, DEFAULT_GLOW_G, DEFAULT_GLOW_B, DEFAULT_GLOW_A, DEFAULT_GLOW_RADIUS, false,
                0F, 0F, FULL_SWEEP, null, null, 0);
    }

    /**
     * 自定义辉光：{@code useLiquidGlassblur} 位于 {@code radius} 之前，控制当底色 alpha 非 1 时是否预模糊该区域；
     * {@code overwriteBeforeColors} 紧随其后，控制是否覆盖此前已绘制的颜色（false 时与之混合）；
     * {@code glowRadius} 控制辉光距离，{@code glowR/g/b/a}（0~1）为辉光颜色与强度。
     */
    public static void drawWithCustomGlow(GuiGraphicsExtractor graphics, float x, float y, float w, float h,
                                          boolean useLiquidGlassblur, boolean overwriteBeforeColors, float radius,
                                          float glowRadius, float r, float g, float b, float a,
                                          float glowR, float glowG, float glowB, float glowA) {
        drawInternal(graphics, x, y, w, h, useLiquidGlassblur, overwriteBeforeColors, radius, r, g, b, a, glowR, glowG, glowB, glowA, glowRadius, true, 0F, 0F, FULL_SWEEP, null, null, 0);
    }

    /** 自定义辉光：未指定辉光颜色时辉光跟随内部颜色，强度取默认 1。 */
    public static void drawWithCustomGlow(GuiGraphicsExtractor graphics, float x, float y, float w, float h,
                                          boolean useLiquidGlassblur, boolean overwriteBeforeColors, float radius,
                                          float glowRadius, float r, float g, float b, float a) {
        drawWithCustomGlow(graphics, x, y, w, h, useLiquidGlassblur, overwriteBeforeColors, radius, glowRadius, r, g, b, a, r, g, b, a);
    }

    /**
     * 以 {@code (x, y)} 为圆心绘制半径 {@code radius}、夹角 {@code [startDeg, endDeg]}（度，0 指向右方、正角顺时针）
     * 的实心圆。坐标、半径与角度全部按浮点参与 GPU 计算，不存在原版 {@code fill} 的整数量化锯齿。
     * {@code a} 为整体不透明度（含辉光），{@code a = 0} 时完全不可见。
     */
    public static void drawCircle(GuiGraphicsExtractor graphics, float x, float y, float startDeg, float endDeg, float radius) {
        drawCircle(graphics, x, y, startDeg, endDeg, radius, DEFAULT_R, DEFAULT_G, DEFAULT_B, DEFAULT_A);
    }

    /** 同上，{@code r/g/b/a}（0~1）为圆体颜色与不透明度，不发光。 */
    public static void drawCircle(GuiGraphicsExtractor graphics, float x, float y, float startDeg, float endDeg, float radius,
                                  float r, float g, float b, float a) {
        drawCircleInternal(graphics, x, y, startDeg, endDeg, radius, 0F, 0F, 0, r, g, b, a);
    }

    /**
     * 以 {@code (x, y)} 为圆心绘制外半径 {@code radius}、环宽 {@code thickness}（向内收缩）的圆环，
     * 角度语义与 {@link #drawCircle} 相同，默认不发光。
     */
    public static void drawRoundedCircle(GuiGraphicsExtractor graphics, float x, float y, float startDeg, float endDeg,
                                         float radius, float thickness) {
        drawRoundedCircle(graphics, x, y, startDeg, endDeg, radius, thickness, DEFAULT_R, DEFAULT_G, DEFAULT_B, DEFAULT_A);
    }

    /** 同上，{@code r/g/b/a}（0~1）为圆环颜色与不透明度，不发光。 */
    public static void drawRoundedCircle(GuiGraphicsExtractor graphics, float x, float y, float startDeg, float endDeg,
                                         float radius, float thickness, float r, float g, float b, float a) {
        drawCircleInternal(graphics, x, y, startDeg, endDeg, radius, Math.clamp(thickness, 0F, radius), 0F, 0, r, g, b, a);
    }

    /**
     * 带发光的圆环：{@code glowRadius} 为辉光扩散距离（与坐标同单位），辉光颜色取自圆环体色、
     * 强度取体色 alpha；{@code glowRadius <= 0} 表示不发光。
     */
    public static void drawRoundedCircle(GuiGraphicsExtractor graphics, float x, float y, float startDeg, float endDeg,
                                         float radius, float thickness, float glowRadius,
                                         float r, float g, float b, float a) {
        drawCircleInternal(graphics, x, y, startDeg, endDeg, radius, Math.clamp(thickness, 0F, radius),
                Math.max(glowRadius, 0F), 0, r, g, b, a);
    }

    /**
     * 沿角度渐隐的圆环：{@code fadeOutward = true} 时 alpha 从起点最实逐渐淡到终点全透明，
     * false 时反过来；其余参数与 {@link #drawRoundedCircle} 相同（{{@code radius} 为外半径，不发光）。
     */
    public static void drawRoundedCircleFadeToNoAlpha(GuiGraphicsExtractor graphics, float x, float y,
                                                      float startDeg, float endDeg, float radius, float thickness,
                                                      boolean fadeOutward, float r, float g, float b, float a) {
        drawCircleInternal(graphics, x, y, startDeg, endDeg, radius, Math.clamp(thickness, 0F, radius), 0F,
                fadeOutward ? 1 : 2, r, g, b, a);
    }

    /**
     * 圆/圆环/线段共用：不走液态玻璃采样、不覆盖已有颜色，体色直接取传入的 rgba；
     * {@code glowRadius > 0} 时辉光跟随体色与 alpha，为 0 时完全不发光。
     * {@code fadeMode}：0 不渐隐，1 沿角度淡出，2 沿角度淡入。
     */
    private static void drawCircleInternal(GuiGraphicsExtractor graphics, float x, float y, float startDeg, float endDeg,
                                           float radius, float thickness, float glowRadius, int fadeMode,
                                           float r, float g, float b, float a) {
        float sweep = endDeg - startDeg;
        if (radius <= 0 || sweep <= 0) return;
        drawInternal(graphics, x - radius, y - radius, radius * 2, radius * 2, false, false, radius,
                r, g, b, a, r, g, b, a, glowRadius, true,
                thickness, startDeg, Math.min(sweep, FULL_SWEEP), null, null, fadeMode);
    }

    /**
     * 在 {@code (x1, y1)} 与 {@code (x2, y2)} 之间绘制一条圆头线段：坐标与粗度均为浮点，
     * 线段 SDF 在着色器里计算，端点半径取 {@code thickness / 2}，因此斜线同样有抗锯齿，不发光。
     */
    public static void drawLine(GuiGraphicsExtractor graphics, float x1, float y1, float x2, float y2, float thickness,
                                float r, float g, float b, float a) {
        float half = Math.max(thickness, 0F) * 0.5F;
        if (half <= 0F) return;
        drawInternal(graphics, Math.min(x1, x2) - half, Math.min(y1, y2) - half,
                Math.abs(x2 - x1) + half * 2, Math.abs(y2 - y1) + half * 2, false, false, half,
                r, g, b, a, r, g, b, a, 0F, true,
                0F, 0F, FULL_SWEEP, new Segment(x1, y1, x2, y2), null, 0);
    }

    /**
     * 以三个顶点绘制实心三角形：坐标与颜色全部按浮点参与 GPU 计算，着色器用三角形 SDF 求覆盖度，
     * 三条边都有抗锯齿（退化三角形直接跳过）。默认不发光。
     */
    public static void drawTriangle(GuiGraphicsExtractor graphics, float x1, float y1, float x2, float y2, float x3, float y3,
                                    float r, float g, float b, float a) {
        drawTriangle(graphics, x1, y1, x2, y2, x3, y3, 0F, r, g, b, a);
    }

    /**
     * 带发光的三角形：{@code glowRadius} 为辉光扩散距离（与坐标同单位），辉光颜色取自体色、
     * 强度取体色 alpha；{@code glowRadius <= 0} 表示不发光。
     */
    public static void drawTriangle(GuiGraphicsExtractor graphics, float x1, float y1, float x2, float y2, float x3, float y3,
                                    float glowRadius, float r, float g, float b, float a) {
        float area = (x2 - x1) * (y3 - y1) - (y2 - y1) * (x3 - x1);
        if (Math.abs(area) < 1.0E-4F) return;
        float minX = Math.min(x1, Math.min(x2, x3));
        float minY = Math.min(y1, Math.min(y2, y3));
        float w = Math.max(x1, Math.max(x2, x3)) - minX;
        float h = Math.max(y1, Math.max(y2, y3)) - minY;
        if (w <= 0 || h <= 0) return;
        drawInternal(graphics, minX, minY, w, h, false, false, 0F,
                r, g, b, a, r, g, b, a, Math.max(glowRadius, 0F), true,
                0F, 0F, FULL_SWEEP, null, new Triangle(x1, y1, x2, y2, x3, y3), 0);
    }

    private static void drawInternal(GuiGraphicsExtractor graphics, float x, float y, float w, float h,
                                     boolean useLiquidGlassblur, boolean overwriteBeforeColors, float radius,
                                     float r, float g, float b, float a,
                                     float glowR, float glowG, float glowB, float glowA,
                                     float glowRadius, boolean customGlow,
                                     float thickness, float startDeg, float sweepDeg, Segment segment, Triangle triangle,
                                     int fadeMode) {
        if (w <= 0 || h <= 0) return;
        if (failed) {
            // 回退路径只支持圆角矩形/圆环，线段与三角形直接跳过。
            if (segment == null && triangle == null) fallback(graphics, x, y, w, h, radius, thickness, r, g, b, a);
            return;
        }
        var pose = graphics.pose();
        Vector2f start = pose.transformPosition(x, y, new Vector2f());
        Vector2f end = pose.transformPosition(x + w, y + h, new Vector2f());
        Segment screenSegment = null;
        if (segment != null) {
            Vector2f lineStart = pose.transformPosition(segment.ax(), segment.ay(), new Vector2f());
            Vector2f lineEnd = pose.transformPosition(segment.bx(), segment.by(), new Vector2f());
            screenSegment = new Segment(lineStart.x, lineStart.y, lineEnd.x, lineEnd.y);
        }
        Triangle screenTriangle = null;
        if (triangle != null) {
            Vector2f v1 = pose.transformPosition(triangle.x1(), triangle.y1(), new Vector2f());
            Vector2f v2 = pose.transformPosition(triangle.x2(), triangle.y2(), new Vector2f());
            Vector2f v3 = pose.transformPosition(triangle.x3(), triangle.y3(), new Vector2f());
            screenTriangle = new Triangle(v1.x, v1.y, v2.x, v2.y, v3.x, v3.y);
        }
        float sx = Math.abs(pose.m00());
        float sy = Math.abs(pose.m11());
        float poseScale = Math.min(sx, sy);
        Panel panel = new Panel(Math.min(start.x, end.x), Math.min(start.y, end.y),
                Math.abs(end.x - start.x), Math.abs(end.y - start.y),
                Math.max(0, Math.min(radius, Math.min(w, h) / 2)) * poseScale,
                graphics.guiWidth(), graphics.guiHeight(), r, g, b, a,
                useLiquidGlassblur, overwriteBeforeColors, glowR, glowG, glowB, glowA, glowRadius, customGlow,
                thickness * poseScale, startDeg, sweepDeg, screenSegment, screenTriangle, fadeMode);
        if (!Float.isFinite(panel.x + panel.y + panel.width + panel.height + panel.radius)) return;
        synchronized (PENDING) {
            // There is one surface per GUI state. Re-extraction while minimized replaces it.
            // 面板数量不设上限：每个槽位的哨兵管线与 uniform 缓冲都按需惰性创建。
            List<Panel> panels = PENDING.computeIfAbsent(graphics.guiRenderState, _ -> new ArrayList<>());
            int slot = panels.size();
            ScreenRectangle clip = graphics.scissorStack.peek();
            // 辉光会扩散到形状包围盒之外：scissor 必须按实际辉光半径（约 3σ）外扩，
            // 否则辉光会被裁成硬边矩形，小尺寸形状（星芒三角等）尤其明显。
            float glowExtent = Math.max(GLOW_EXTENT, glowRadius * 3F);
            int left = (int) Math.floor(panel.x - glowExtent);
            int top = (int) Math.floor(panel.y - glowExtent);
            int right = (int) Math.ceil(panel.x + panel.width + glowExtent);
            int bottom = (int) Math.ceil(panel.y + panel.height + glowExtent);
            ScreenRectangle region = new ScreenRectangle(left, top, Math.max(1, right - left), Math.max(1, bottom - top));
            ScreenRectangle scissor = clip == null ? region : clip.intersection(region);
            if (scissor == null) return;
            panels.add(panel);
            // 哨兵元素：几何本身没有意义（着色器只依赖 gl_VertexID 画全屏三角形），
            // 它存在的意义是把玻璃合成排进 GUI 的 z-order，并在 executeDraw 时提供管线标识。
            graphics.guiRenderState.addGuiElement(new GlassPanelElement(
                    guiPipeline(slot), TextureSetup.noTexture(), scissor, region));
        }
    }

    /** Called at GuiRenderer.render HEAD, after the world and before native GUI draws. */
    public static void renderPending(GuiRenderState state) {
        List<Panel> panelList;
        synchronized (PENDING) {
            panelList = PENDING.remove(state);
        }
        if (panelList == null || panelList.isEmpty()) return;
        Minecraft client = Minecraft.getInstance();
        var target = client.gameRenderer.mainRenderTarget();
        if (target == null || target.getColorTextureView() == null) return;
        // GuiRenderer's projection uses physical size / integer GUI scale, not
        // the rounded-up GUI dimensions returned during extraction.
        var window = client.gameRenderer.gameRenderState().windowRenderState;
        if (window.guiScale <= 0 || window.width <= 0 || window.height <= 0) return;
        float guiWidth = window.width / (float) window.guiScale;
        float guiHeight = window.height / (float) window.guiScale;
        try {
            var device = RenderSystem.getDevice();
            // 管线在使用时惰性编译；编译失败会抛出异常并走下方的回退逻辑
            RenderSystem.getCompiledPipeline(BLUR);
            resize(target.width, target.height);
            var encoder = device.createCommandEncoder();
            // 全屏拷贝（顺便 4x 降采样）后做两趟可分离高斯；面板在合成时按需采样结果。
            boolean anyBlur = false;
            for (Panel panel : panelList) {
                if (panel.useLiquidGlassblur && panel.a < 1F) { anyBlur = true; break; }
            }
            if (anyBlur) {
                float[] copy = new float[UNIFORM_FLOATS];
                copy[16] = 1F;
                pass(encoder, target.getColorTextureView(), VIEWS[0], copy, 0);
                float[] kernel = kernel(BLUR_SIGMA * sampleWidth / guiWidth);
                kernel[0] = 1F / sampleWidth;
                pass(encoder, VIEWS[0], VIEWS[1], kernel, 1);
                kernel[0] = 0;
                kernel[1] = 1F / sampleHeight;
                pass(encoder, VIEWS[1], VIEWS[2], kernel, 2);
            }

            for (int i = 0; i < panelList.size(); i++) {
                Panel original = panelList.get(i);
                Panel panel = new Panel(original.x, original.y, original.width, original.height, original.radius,
                        guiWidth, guiHeight, original.r, original.g, original.b, original.a,
                        original.useLiquidGlassblur, original.overwriteBeforeColors, original.glowR, original.glowG, original.glowB, original.glowA,
                        original.glowRadius, original.customGlow, original.thickness, original.startDeg, original.sweepDeg,
                        original.segment, original.triangle, original.fadeMode);
                float sx = width / panel.guiWidth;
                float sy = height / panel.guiHeight;
                float[] glass = new float[UNIFORM_FLOATS];
                glass[3] = 1;
                glass[4] = width;
                glass[5] = height;
                glass[8] = panel.x * sx;
                glass[9] = panel.y * sy;
                glass[10] = panel.width * sx;
                glass[11] = panel.height * sy;
                glass[12] = panel.radius * Math.min(sx, sy);
                // data[3].y：环宽（物理像素），0 表示实心形状（圆角矩形恒为 0）。
                glass[13] = panel.thickness * Math.min(sx, sy);
                glass[14] = Math.min(sx, sy);
                // data[5]：0~1 的玻璃底色与不透明度，供着色器给模糊区域着色。
                glass[20] = panel.r;
                glass[21] = panel.g;
                glass[22] = panel.b;
                glass[23] = panel.a;
                // data[6]：辉光颜色 rgb 与强度 a（0~1）。
                glass[24] = panel.glowR;
                glass[25] = panel.glowG;
                glass[26] = panel.glowB;
                glass[27] = panel.glowA;
                // data[7]：x=辉光距离，y=1 使用自定义彩色辉光（0 保持原中性阴影+冷辉光）。
                glass[28] = panel.glowRadius;
                glass[29] = panel.customGlow ? 1F : 0F;
                // data[7].z：1 表示采样预模糊场景（液态玻璃），0 表示直接以半透明底色叠加到现有画面。
                glass[30] = panel.useLiquidGlassblur && panel.a < 1F ? 1F : 0F;
                // data[7].w：1 表示覆盖此前已绘制的颜色（玻璃体不透明），0 表示与之混合。
                glass[31] = panel.overwriteBeforeColors ? 1F : 0F;
                // data[8]：x=圆弧起始角，y=扫过角（弧度）；扫过整周时着色器跳过角度裁剪。
                glass[32] = (float) Math.toRadians(panel.startDeg);
                glass[33] = (float) Math.toRadians(panel.sweepDeg);
                // data[8].z=1 表示线段模式；data[9] 为线段两端点（物理像素）。
                glass[34] = panel.segment != null ? 1F : 0F;
                if (panel.segment != null) {
                    glass[36] = panel.segment.ax() * sx;
                    glass[37] = panel.segment.ay() * sy;
                    glass[38] = panel.segment.bx() * sx;
                    glass[39] = panel.segment.by() * sy;
                }
                // data[8].w=1 表示三角形模式；data[10].xy/.zw 与 data[11].xy 为三个顶点（物理像素）。
                glass[35] = panel.triangle != null ? 1F : 0F;
                if (panel.triangle != null) {
                    glass[40] = panel.triangle.x1() * sx;
                    glass[41] = panel.triangle.y1() * sy;
                    glass[42] = panel.triangle.x2() * sx;
                    glass[43] = panel.triangle.y2() * sy;
                    glass[44] = panel.triangle.x3() * sx;
                    glass[45] = panel.triangle.y3() * sy;
                }
                // data[11].z：角度渐隐模式，0 不渐隐、1 沿角度淡出、2 沿角度淡入。
                glass[46] = panel.fadeMode;
                writeUniform(encoder, glassUniform(i), glass);
            }
        } catch (RuntimeException failure) {
            failed = true;
            LoggerFactory.getLogger("skydiao").warn("BlurredRounded backdrop blur unavailable; using translucent glass", failure);
        }
    }

    /** True 表示该管线是 {@link BlurredRoundedSurface} 为哨兵元素创建的玻璃合成管线。 */
    public static boolean isGlassGuiPipeline(RenderPipeline pipeline) {
        return GUI_PIPELINES.contains(pipeline);
    }

    /**
     * 在 {@code GuiRenderer.executeDraw} 绑定哨兵管线后调用：补上玻璃合成所需的采样器与参数。
     * 任一资源不可用时退回 {@link RenderPipelines#GUI}（哨兵顶点全为退化三角形，因此不可见）。
     */
    public static void bindGlassComposite(RenderPass pass, CompiledRenderPipeline compiled) {
        int slot = -1;
        for (int i = 0; i < GUI_PIPELINES.size(); i++) {
            if (RenderSystem.getCompiledPipelineNullable(GUI_PIPELINES.get(i)) == compiled) {
                slot = i;
                break;
            }
        }
        GpuTextureView scene = VIEWS[2] != null ? VIEWS[2] : VIEWS[0];
        if (slot < 0) return;
        if (failed || slot >= GLASS_UNIFORMS.size() || GLASS_UNIFORMS.get(slot) == null
                || scene == null || scene.isClosed() || sampler == null) {
            pass.setPipeline(RenderSystem.getCompiledPipeline(RenderPipelines.GUI));
            return;
        }
        pass.setUniform("Scene", scene, sampler);
        pass.setUniform("Blur", GLASS_UNIFORMS.get(slot));
    }

    private static RenderPipeline pipeline(String name, boolean translucent) {
        return RenderPipeline.builder()
                .withLocation(Identifier.fromNamespaceAndPath("skydiao", "pipeline/" + name))
                .withVertexShader("core/screenquad")
                .withFragmentShader(Identifier.fromNamespaceAndPath("skydiao", "core/blurred_rounded"))
                .withBindGroupLayout(glassBindGroupLayout())
                .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
                .withCull(false)
                .withDepthStencilState(Optional.empty())
                .withColorTargetState(translucent ? new ColorTargetState(BlendFunction.TRANSLUCENT) : ColorTargetState.DEFAULT)
                .build();
    }

    private static BindGroupLayout glassBindGroupLayout() {
        return BindGroupLayout.builder()
                .withUniform("Scene", UniformType.COMBINED_IMAGE_SAMPLER)
                .withUniform("Blur", UniformType.UNIFORM_BUFFER)
                .build();
    }

    private static RenderPipeline guiPipeline(int slot) {
        while (GUI_PIPELINES.size() <= slot) {
            int index = GUI_PIPELINES.size();
            GUI_PIPELINES.add(RenderPipelines.registerOptional(RenderPipeline.builder()
                    .withLocation(Identifier.fromNamespaceAndPath("skydiao", "pipeline/blurred_rounded_gui_" + index))
                    // 不能用 core/screenquad：它靠 gl_VertexID 生成三角形，而 GuiRenderer 会用非零
                    // baseVertex 绘制哨兵网格，导致 gl_VertexID 整体偏移、三角形沿屏幕对角线被切掉。
                    .withVertexShader(Identifier.fromNamespaceAndPath("skydiao", "core/blurred_rounded_gui"))
                    .withFragmentShader(Identifier.fromNamespaceAndPath("skydiao", "core/blurred_rounded"))
                    .withBindGroupLayout(BindGroupLayouts.GLOBALS)
                    .withBindGroupLayout(glassBindGroupLayout())
                    // 顶点着色器直接消费 Position（当作 NDC），哨兵写入一个覆盖全屏的三角形。
                    .withVertexBinding(0, DefaultVertexFormat.POSITION_COLOR)
                    .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
                    .withCull(false)
                    .withDepthStencilState(Optional.empty())
                    .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
                    .build()));
        }
        return GUI_PIPELINES.get(slot);
    }

    private static void resize(int w, int h) {
        var device = RenderSystem.getDevice();
        if (sampler == null) {
            sampler = device.createSampler(AddressMode.CLAMP_TO_EDGE, AddressMode.CLAMP_TO_EDGE,
                    FilterMode.LINEAR, FilterMode.LINEAR, 1, OptionalDouble.empty());
        }
        for (int i = 0; i < BLUR_UNIFORMS.length; i++) {
            if (BLUR_UNIFORMS[i] == null) {
                BLUR_UNIFORMS[i] = device.createBuffer(() -> "skydiao/blurred-rounded-uniform",
                        GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, UNIFORM_FLOATS * Float.BYTES);
            }
        }
        if (w == width && h == height && VIEWS[0] != null) return;
        closeTextures();
        width = w;
        height = h;
        sampleWidth = Math.max(1, (w + DOWNSAMPLE - 1) / DOWNSAMPLE);
        sampleHeight = Math.max(1, (h + DOWNSAMPLE - 1) / DOWNSAMPLE);
        for (int i = 0; i < TEXTURES.length; i++) {
            TEXTURES[i] = device.createTexture("skydiao/blurred-rounded-" + i,
                    GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_RENDER_ATTACHMENT,
                    GpuFormat.RGBA8_UNORM, sampleWidth, sampleHeight, 1, 1);
            VIEWS[i] = device.createTextureView(TEXTURES[i]);
        }
    }

    private static GpuBuffer glassUniform(int slot) {
        while (GLASS_UNIFORMS.size() <= slot) GLASS_UNIFORMS.add(null);
        GpuBuffer buffer = GLASS_UNIFORMS.get(slot);
        if (buffer == null) {
            buffer = RenderSystem.getDevice().createBuffer(() -> "skydiao/blurred-rounded-glass-uniform",
                    GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, UNIFORM_FLOATS * Float.BYTES);
            GLASS_UNIFORMS.set(slot, buffer);
        }
        return buffer;
    }

    private static void writeUniform(CommandEncoder encoder, GpuBuffer buffer, float[] values) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            var bytes = stack.malloc(UNIFORM_FLOATS * Float.BYTES);
            bytes.asFloatBuffer().put(values);
            encoder.writeToBuffer(buffer.slice(), bytes);
        }
    }

    private static void pass(CommandEncoder encoder, GpuTextureView source, GpuTextureView target,
                             float[] values, int uniformIndex) {
        writeUniform(encoder, BLUR_UNIFORMS[uniformIndex], values);
        try (var pass = encoder.createRenderPass(() -> "skydiao/blurred-rounded-blur", target, Optional.empty())) {
            pass.setPipeline(RenderSystem.getCompiledPipeline(BLUR));
            pass.setUniform("Scene", source, sampler);
            pass.setUniform("Blur", BLUR_UNIFORMS[uniformIndex]);
            pass.draw(3, 1, 0, 0);
        }
    }

    /** Adjacent Gaussian taps share a linear sample; weights remain normalized. */
    private static float[] kernel(float sigma) {
        sigma = Math.max(.5F, sigma);
        int radius = Math.min(64, (int) Math.ceil(sigma * 3));
        float[] values = new float[UNIFORM_FLOATS];
        values[16] = 1;
        float total = 1;
        int taps = 0;
        for (int i = 1; i <= radius; i += 2) {
            float first = (float) Math.exp(-i * i / (2F * sigma * sigma));
            float second = i + 1 <= radius ? (float) Math.exp(-(i + 1) * (i + 1) / (2F * sigma * sigma)) : 0;
            float weight = first + second;
            taps++;
            values[16 + taps * 4] = weight;
            values[17 + taps * 4] = i + second / weight;
            total += 2 * weight;
        }
        for (int i = 0; i <= taps; i++) values[16 + i * 4] /= total;
        values[2] = taps;
        return values;
    }

    private static void fallback(GuiGraphicsExtractor graphics, float x, float y, float w, float h, float r,
                                 float thickness, float cr, float cg, float cb, float ca) {
        r = Math.clamp(r, 0, Math.min(w, h) / 2);
        int color = (Math.round(ca * 255F) << 24) | (Math.round(cr * 255F) << 16)
                | (Math.round(cg * 255F) << 8) | Math.round(cb * 255F);
        // 回退路径不具备角度裁剪能力；圆环则按行拆成左右两段填充。
        float inner = Math.clamp(r - thickness, 0, r);
        boolean ring = inner > 0;
        float centerX = x + w / 2;
        for (int row = 0; row < Math.ceil(h); row++) {
            float offsetY = row + .5F - h / 2;
            float dy = Math.max(0, Math.abs(offsetY) - (h / 2 - r));
            float inset = r - (float) Math.sqrt(Math.max(0, r * r - dy * dy));
            int left = (int) Math.ceil(x + inset);
            int right = (int) Math.floor(x + w - inset);
            if (!ring) {
                graphics.fill(left, (int) (y + row), right, (int) (y + row + 1), color);
                continue;
            }
            float hollow = Math.abs(offsetY) < inner
                    ? (float) Math.sqrt(inner * inner - offsetY * offsetY) : 0;
            int innerLeft = (int) Math.floor(centerX - hollow);
            int innerRight = (int) Math.ceil(centerX + hollow);
            if (left < innerLeft) graphics.fill(left, (int) (y + row), innerLeft, (int) (y + row + 1), color);
            if (innerRight < right) graphics.fill(innerRight, (int) (y + row), right, (int) (y + row + 1), color);
        }
    }

    private static void closeTextures() {
        for (int i = 0; i < TEXTURES.length; i++) {
            if (VIEWS[i] != null) { VIEWS[i].close(); VIEWS[i] = null; }
            if (TEXTURES[i] != null) { TEXTURES[i].close(); TEXTURES[i] = null; }
        }
    }

    public static void close() {
        synchronized (PENDING) { PENDING.clear(); }
        closeTextures();
        for (int i = 0; i < BLUR_UNIFORMS.length; i++) {
            if (BLUR_UNIFORMS[i] != null) { BLUR_UNIFORMS[i].close(); BLUR_UNIFORMS[i] = null; }
        }
        for (int i = 0; i < GLASS_UNIFORMS.size(); i++) {
            if (GLASS_UNIFORMS.get(i) != null) { GLASS_UNIFORMS.get(i).close(); GLASS_UNIFORMS.set(i, null); }
        }
        if (sampler != null) { sampler.close(); sampler = null; }
        width = height = 0;
        failed = false;
    }

    /** 一块待合成面板；{@code segment} 非空时按线段（两端点 + 半宽半径）绘制而不是圆角矩形。 */
    private record Panel(float x, float y, float width, float height, float radius,
                         float guiWidth, float guiHeight,
                         float r, float g, float b, float a,
                         boolean useLiquidGlassblur, boolean overwriteBeforeColors,
                         float glowR, float glowG, float glowB, float glowA,
                         float glowRadius, boolean customGlow,
                         float thickness, float startDeg, float sweepDeg,
                         Segment segment, Triangle triangle, int fadeMode) { }

    /** 线段的两个端点（与面板坐标同为当前 GUI pose 下的浮点坐标）。 */
    private record Segment(float ax, float ay, float bx, float by) { }

    /** 三角形的三个顶点（与面板坐标同为当前 GUI pose 下的浮点坐标）。 */
    private record Triangle(float x1, float y1, float x2, float y2, float x3, float y3) { }

    /**
     * 只用于占位的 GUI 元素：三个顶点坐标直接作为 NDC 组成覆盖整个屏幕的三角形（着色器只依赖
     * Position，不依赖 gl_VertexID，因此不受 GuiRenderer 传入的 baseVertex 影响）。它把玻璃合成排进
     * GUI 的 z-order，并让 {@link BlurredRoundedSurface#bindGlassComposite} 能在绘制时认出对应槽位。
     */
    private record GlassPanelElement(RenderPipeline pipeline, TextureSetup textureSetup,
                                     ScreenRectangle scissorArea, ScreenRectangle bounds)
            implements GuiElementRenderState {
        @Override
        public void buildVertices(VertexConsumer vertexConsumer) {
            Matrix3x2f pose = new Matrix3x2f();
            writeVertex(vertexConsumer, pose, -1F, -1F);
            writeVertex(vertexConsumer, pose, 3F, -1F);
            writeVertex(vertexConsumer, pose, -1F, 3F);
        }

        private static void writeVertex(VertexConsumer vertexConsumer, Matrix3x2f pose, float x, float y) {
            vertexConsumer.addVertexWith2DPose(pose, x, y).setColor(0);
        }
    }
}