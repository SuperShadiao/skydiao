package pers.XiaoShadiao.skydiao.hud;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import org.joml.Matrix3x2fStack;
import org.joml.Vector2i;
import org.joml.Vector2ic;
import org.jspecify.annotations.Nullable;
import pers.XiaoShadiao.skydiao.config.ConfigManager;
import pers.XiaoShadiao.skydiao.eventbuslistener.AbstractListener;
import pers.XiaoShadiao.skydiao.eventbuslistener.mining.CrystalHollowHelperListener;
import pers.XiaoShadiao.skydiao.eventbuslistener.mining.CrystalHollowHelperListener.StructureType;

import java.util.Map;

/**
 * 水晶矿洞地图 HUD。
 *
 * <p>底图是一张纯色示意图：左上 Jungle、右上 Mithril Deposits、左下 Goblin Holdout、右下 Precursor
 * Remnants，中间是 Nucleus 圆。纹理 {@code crystal_hollow_map.png} 是 621×621 像素，正好 1 像素 =
 * 1 方块，对应世界 X/Z 202~822，渲染时整体压到 {@value #MAP_SIZE} 个 GUI 像素（1 GUI 像素 = 10 方块）。
 *
 * <p>图上的标记不读 Waypoint，而是直接读 {@code CrystalHollowHelperListener} 里扫描结果的独立存储，
 * 这样 Waypoint 开关、临时点过期都不会影响地图。玩家指针复用原版地图的箭头材质，并按原版地图的
 * 16 方位量化旋转，和 F3 里看地图物品的手感一致。
 */
public class CrystalHollowMapHUD extends XSDHUD {

    private static final Identifier MAP_TEXTURE =
            Identifier.fromNamespaceAndPath("skydiao", "textures/gui/crystal_hollow_map.png");
    /** 原版地图上的玩家指针。 */
    private static final Identifier PLAYER_ICON =
            Identifier.withDefaultNamespace("textures/map/decorations/player.png");

    /** 地图在屏幕上的边长（GUI 像素），和纹理的 621 个方块成 1:10。 */
    private static final int MAP_SIZE = 62;
    /** 水晶矿洞在 X/Z 上的起点，终点是 202 + 621 - 1 = 822。 */
    private static final int WORLD_MIN = 202;
    private static final int WORLD_SPAN = 621;
    /** 结构标记：6×6 纯色方块，不带描边。 */
    private static final int MARKER_SIZE = 6;

    @Override
    public void runRegister() {
        HudElementRegistry.addFirst(Identifier.fromNamespaceAndPath("skydiao", "crystal_hollow_map"), this);
    }

    @Override
    public void render(GuiGraphicsExtractor context, DeltaTracker tickCounter, boolean force) {
        if (!force && (!AbstractListener.crystalHollowHelperListener.inCN
                || !ConfigManager.crystalHollowMapHudRender.getValue())) {
            return;
        }

        context.blit(RenderPipelines.GUI_TEXTURED, MAP_TEXTURE, 0, 0, 0, 0, MAP_SIZE, MAP_SIZE, MAP_SIZE, MAP_SIZE);

        for (Map.Entry<StructureType, BlockPos> entry : CrystalHollowHelperListener.getDiscoveredStructures().entrySet()) {
            Vector2ic renderPos = transformLocation(entry.getValue().getX(), entry.getValue().getZ());
            int half = MARKER_SIZE / 2;
            context.fill(renderPos.x() - half, renderPos.y() - half,
                    renderPos.x() - half + MARKER_SIZE, renderPos.y() - half + MARKER_SIZE,
                    entry.getKey().mapColor());
        }

        if (mc.player == null) return;

        Vector2ic playerPos = transformLocation(mc.player.getX(), mc.player.getZ());
        Matrix3x2fStack pose = context.pose();
        pose.pushMatrix();
        pose.translate(playerPos.x() - 2, playerPos.y() - 3);
        pose.scale(0.75f, 0.75f);
        pose.rotateAbout(Mth.DEG_TO_RAD * yaw2Cardinal(mc.player.getYRot()), 2.5f, 3.5f);
        context.blit(RenderPipelines.GUI_TEXTURED, PLAYER_ICON, 0, 0, 2, 0, 5, 7, 8, 8);
        pose.popMatrix();
    }

    /** 世界 X/Z -> 地图像素坐标，超出矿洞范围就贴到边缘。 */
    private static Vector2ic transformLocation(double x, double z) {
        int mapX = Mth.clamp((int) ((x - WORLD_MIN) / WORLD_SPAN * MAP_SIZE), 0, MAP_SIZE);
        int mapY = Mth.clamp((int) ((z - WORLD_MIN) / WORLD_SPAN * MAP_SIZE), 0, MAP_SIZE);
        return new Vector2i(mapX, mapY);
    }

    /** 把 yaw 量化成原版地图指针的 16 个朝向（N, NNE, NE ...），逻辑和原版 MapRenderer 一致。 */
    private static float yaw2Cardinal(float yaw) {
        yaw += 180;
        byte clipped = (byte) ((yaw + (yaw < 0.0 ? -8.0 : 8.0)) * 16.0 / 360.0);
        return (clipped * 360f) / 16f;
    }

    @Override
    public void renderEffect(GuiGraphicsExtractor context, DeltaTracker tickCounter, boolean force, HudOffsetAndScale settings) {
    }

    @Override
    public @Nullable String getHudName() {
        return "CrystalHollowMap";
    }
}
