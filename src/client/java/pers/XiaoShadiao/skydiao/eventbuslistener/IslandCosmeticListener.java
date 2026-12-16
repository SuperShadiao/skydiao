package pers.XiaoShadiao.skydiao.eventbuslistener;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLevelEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.Vec3;
import pers.XiaoShadiao.skydiao.config.IslandCosmeticConfig;
import pers.XiaoShadiao.skydiao.utils.StatusManager;
import pers.XiaoShadiao.skydiao.utils.renderutils.Mp4Video;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 可配置的岛屿装饰品：把 videos 文件夹下的多个视频贴在各自配置的方块面上。
 *
 * <p>贴在方块四个侧面时方向固定（与 XiaoShadiaoIslandCosmetic 一致，不能旋转），
 * 贴在顶部或底部时可绕竖直轴旋转。所有岛主方块验证通过后才渲染。
 */
public class IslandCosmeticListener extends AbstractListener {

    private volatile IslandCosmeticConfig config;
    /** 配置里的每项视频 + 该项解析后的岛主方块验证 */
    private volatile List<IslandVideo> islandVideos = List.of();

    /** 视频文件名 -> 播放器，同一个文件被多项引用时共用一份解码 */
    private final Map<String, Mp4Video> videos = new ConcurrentHashMap<>();
    /** 解码失败的视频文件名，避免每 tick 重建 */
    private final Set<String> failedVideos = new HashSet<>();

    @Override
    public String getListenerName() {
        return "IslandCosmetic";
    }

    @Override
    public void registerListeners() {
        LevelRenderEvents.COLLECT_SUBMITS.register(this::onCollectSubmits);
        ClientTickEvents.START_CLIENT_TICK.register(this::onClientTick);
        ClientLevelEvents.AFTER_CLIENT_LEVEL_CHANGE.register(this::onLevelChange);
    }

    public IslandCosmeticConfig getConfig() {
        IslandCosmeticConfig cfg = config;
        if (cfg == null) {
            synchronized (this) {
                cfg = config;
                if (cfg == null) {
                    cfg = IslandCosmeticConfig.load();
                    islandVideos = resolveVideos(cfg);
                    config = cfg;
                }
            }
        }
        return cfg;
    }

    /**
     * 保存并应用设置界面的配置，同时重新加载视频，替换视频文件后保存即可生效。
     */
    public void applyConfig(IslandCosmeticConfig newConfig) {
        newConfig.save();
        synchronized (this) {
            islandVideos = resolveVideos(newConfig);
            config = newConfig;
        }
        failedVideos.clear();
        closeVideos();
    }

    /**
     * 把方块 ID 解析成方块，ID 无效或不存在时返回 null。
     */
    public static Block resolveBlock(String blockId) {
        try {
            return BuiltInRegistries.BLOCK.getOptional(Identifier.parse(blockId)).orElse(null);
        } catch (Exception e) {
            return null;
        }
    }

    private void onLevelChange(Minecraft mc, ClientLevel level) {
        failedVideos.clear();
        closeVideos();
    }

    private void onClientTick(Minecraft mc) {
        if (!inIslandWorld()) return;

        for (IslandVideo islandVideo : islandVideos) {
            if (!satisfied(islandVideo)) continue;

            Mp4Video video = ensureVideo(islandVideo.entry());
            if (video == null) continue;
            if (video.isFailed()) {
                failedVideos.add(islandVideo.entry().video);
                videos.remove(islandVideo.entry().video);
                video.close();
                continue;
            }
            if (!video.isClosed()) {
                video.keepPlaybackAlive();
            }
        }
    }

    private void onCollectSubmits(LevelRenderContext context) {
        if (!inIslandWorld()) return;

        PoseStack poseStack = context.poseStack();
        Vec3 camera = context.levelState().cameraRenderState.pos;
        for (IslandVideo islandVideo : islandVideos) {
            if (!satisfied(islandVideo)) continue;

            IslandCosmeticConfig.Entry entry = islandVideo.entry();
            Mp4Video video = videos.get(entry.video);
            if (video == null || video.isFailed() || video.isClosed()) continue;
            if (entry.quadWidth() <= 0.0D || entry.quadHeight() <= 0.0D) continue;
            renderEntry(context, poseStack, camera, video, entry);
        }
    }

    private void renderEntry(LevelRenderContext context, PoseStack poseStack, Vec3 camera,
                             Mp4Video video, IslandCosmeticConfig.Entry entry) {
        double width = entry.quadWidth();
        double height = entry.quadHeight();

        poseStack.pushPose();
        poseStack.translate(-camera.x + entry.x + 0.5D, -camera.y + entry.y + 0.5D, -camera.z + entry.z + 0.5D);
        poseStack.rotateDegrees(Axis.YP, entry.renderYaw());
        poseStack.rotateDegrees(Axis.XP, entry.face.pitch());
        // 移到方块面中心：以面中心为中心绘制，顶部/底部贴面旋转时也绕面中心旋转
        poseStack.translate(-0.5D, -0.5D, -0.5D);
        poseStack.translate(0.5D + width / 2.0D, 0.5D + height / 2.0D, 0.0D);
        poseStack.rotateDegrees(Axis.ZP, 180.0F);

        video.submitWorld(context, poseStack, (pose, vertexConsumer) -> {
            float z = 1.0F - 1.0F / 512.0F;
            float w = (float) width;
            float h = (float) height;

            vertexConsumer.addVertex(pose, 0.0F, h, z).setColor(0xFFFFFFFF).setUv(0.0F, 1.0F).setLight(LightCoordsUtil.FULL_BRIGHT);
            vertexConsumer.addVertex(pose, w, h, z).setColor(0xFFFFFFFF).setUv(1.0F, 1.0F).setLight(LightCoordsUtil.FULL_BRIGHT);
            vertexConsumer.addVertex(pose, w, 0.0F, z).setColor(0xFFFFFFFF).setUv(1.0F, 0.0F).setLight(LightCoordsUtil.FULL_BRIGHT);
            vertexConsumer.addVertex(pose, 0.0F, 0.0F, z).setColor(0xFFFFFFFF).setUv(0.0F, 0.0F).setLight(LightCoordsUtil.FULL_BRIGHT);
        });

        poseStack.popPose();
    }

    private boolean inIslandWorld() {
        if (mc.level == null) return false;
        if (!"dynamic".equals(StatusManager.get().getMode())) return false;
        if (!IslandCosmeticConfig.exists()) return false;
        getConfig();
        return !islandVideos.isEmpty();
    }

    /**
     * 该项视频自己的岛主方块验证：任意一项不满足（包括方块ID无效）就不渲染该视频。
     */
    private boolean satisfied(IslandVideo islandVideo) {
        for (ResolvedCondition condition : islandVideo.conditions()) {
            if (condition.block() == null) return false;
            if (!mc.level.getBlockState(condition.pos()).is(condition.block())) return false;
        }
        return true;
    }

    private Mp4Video ensureVideo(IslandCosmeticConfig.Entry entry) {
        String videoName = entry.video;
        if (videoName == null || videoName.isBlank()) return null;
        if (entry.quadWidth() <= 0.0D || entry.quadHeight() <= 0.0D) return null;

        Mp4Video video = videos.get(videoName);
        if (video != null) {
            return video.isClosed() ? null : video;
        }
        if (failedVideos.contains(videoName)) return null;

        File file = IslandCosmeticConfig.videoFile(videoName);
        if (!file.isFile()) return null;

        video = new Mp4Video(file.toPath());
        // 声音源取 (x + X偏移/2, y + Y偏移/2, z + Z偏移/2)，最大距离为每项自己的配置
        video.setDistanceModeCenter(new Vec3(
                entry.x + entry.sizeX / 2.0D,
                entry.y + entry.sizeY / 2.0D,
                entry.z + entry.sizeZ / 2.0D), entry.audioMaxDistance);
        videos.put(videoName, video);
        return video;
    }

    private List<IslandVideo> resolveVideos(IslandCosmeticConfig config) {
        List<IslandVideo> resolved = new ArrayList<>();
        for (IslandCosmeticConfig.Entry entry : config.videos) {
            if (entry == null) continue;

            List<ResolvedCondition> conditions = new ArrayList<>();
            for (IslandCosmeticConfig.BlockCondition condition : entry.blocks) {
                Block block = resolveBlock(condition.block);
                if (block == null) {
                    logger.warn("岛屿装饰品验证方块无效: {}", condition.block);
                }
                conditions.add(new ResolvedCondition(block, new BlockPos(condition.x, condition.y, condition.z)));
            }
            resolved.add(new IslandVideo(entry, List.copyOf(conditions)));
        }
        return List.copyOf(resolved);
    }

    private void closeVideos() {
        for (Mp4Video video : videos.values()) {
            video.close();
        }
        videos.clear();
    }

    private record IslandVideo(IslandCosmeticConfig.Entry entry, List<ResolvedCondition> conditions) {
    }

    private record ResolvedCondition(Block block, BlockPos pos) {
    }

}
