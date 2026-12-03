package pers.XiaoShadiao.skydiao.eventbuslistener;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLevelEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import pers.XiaoShadiao.skydiao.config.ConfigManager;
import pers.XiaoShadiao.skydiao.utils.MultiThreadDownloader;
import pers.XiaoShadiao.skydiao.utils.StatusManager;
import pers.XiaoShadiao.skydiao.utils.ToolList;
import pers.XiaoShadiao.skydiao.utils.renderutils.Mp4Video;

import java.awt.*;
import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.file.Files;

public class XiaoShadiaoIslandCosmetic extends AbstractListener {

    private final File videoFolder = ConfigManager.getCustomConfigFileName("videos");
    private final File videoFile = new File(videoFolder, "video.mp4");

    private Mp4Video currentVideo = null;

    private String videoURL = null;
    private String videoMD5 = null;

    private boolean fileExist = false;

    @Override
    public String getListenerName() {
        return "XiaoShadiaoIslandCosmetic";
    }

    @Override
    public void registerListeners() {
        LevelRenderEvents.COLLECT_SUBMITS.register(this::onCollectSubmits);
        ClientTickEvents.START_CLIENT_TICK.register(this::onClientTick);
        ClientLevelEvents.AFTER_CLIENT_LEVEL_CHANGE.register(this::onUnload);

        getVideoURL();
    }

    private void getVideoURL() {
        ToolList.addThreadedTask(() -> {
            if(videoURL != null && videoMD5 != null) return null;

            try (InputStream is = ToolList.getInstance().makeReqToURL("https://assets.xiaoshadiao.club/%E5%B0%8F%E6%B2%99%E9%9B%95%E7%9A%84%E8%A3%85%E9%A5%B0%E5%93%81/v.json")) {
                JsonObject jo = JsonParser.parseReader(new InputStreamReader(is)).getAsJsonObject();
                videoURL = jo.get("video").getAsString();
                videoMD5 = jo.get("md5").getAsString();
            } catch (Exception e) {
                logger.catching(e);
            }
            return null;
        });
    }

    private void onUnload(Minecraft mc, ClientLevel level) {
        if(currentVideo != null) currentVideo.close();
        failed = false;
        getVideoURL();
        checkFileExist();
    }

    private void onClientTick(Minecraft mc) {
        if (disabled()) return;

        currentVideo.keepPlaybackAlive();
    }

    private ToolList.ThreadedTask<Boolean> checkFileExist() {
        return ToolList.addThreadedTask(() -> fileExist = videoFile != null && videoURL != null && ToolList.getInstance().verifyFileWithMD5(videoFile, videoMD5));
    }

    private void onCollectSubmits(LevelRenderContext context) {
        if (disabled()) return;

        PoseStack poseStack = context.poseStack();
        Vec3 pos = new Vec3(-17, 117, -7);

        poseStack.pushPose();
        poseStack.translate(-context.levelState().cameraRenderState.pos.x + pos.x() + 0.5, -context.levelState().cameraRenderState.pos.y + pos.y() + 0.5, -context.levelState().cameraRenderState.pos.z + pos.z() + 0.5);

        poseStack.rotateDegrees(Axis.YP, -90);
        poseStack.rotateDegrees(Axis.XP, 0);

        poseStack.translate(-0.5, -0.5, -0.5);
        poseStack.translate(1, 1, 0);
        poseStack.rotateDegrees(Axis.ZP, 180.0f);

        currentVideo.submitWorld(context, poseStack, (pose, vertexConsumer) -> {
            float z = 1f - 1 / 512f;

            vertexConsumer.addVertex(pose, 0, 9, z).setColor(Color.WHITE.getRGB()).setUv(0.0f, 1.0f).setLight(LightCoordsUtil.FULL_BRIGHT);
            vertexConsumer.addVertex(pose, 16, 9, z).setColor(Color.WHITE.getRGB()).setUv(1.0f, 1.0f).setLight(LightCoordsUtil.FULL_BRIGHT);
            vertexConsumer.addVertex(pose, 16, 0, z).setColor(Color.WHITE.getRGB()).setUv(1.0f, 0.0f).setLight(LightCoordsUtil.FULL_BRIGHT);
            vertexConsumer.addVertex(pose, 0, 0, z).setColor(Color.WHITE.getRGB()).setUv(0.0f, 0.0f).setLight(LightCoordsUtil.FULL_BRIGHT);
        });

        poseStack.popPose();
    }

    private ToolList.ThreadedTask<?> downloadThread = null;
    private boolean failed = false;

    private boolean disabled() {
        if(!"dynamic".equals(StatusManager.get().getMode())) return true;

        if(videoURL == null || videoMD5 == null) return true;
        if(mc.level == null) return true;
        if(failed) return true;

        if(!(
                mc.level.getBlockState(new BlockPos(-18, 118, -6)).is(Blocks.GLOWSTONE) &&
                        mc.level.getBlockState(new BlockPos(-18, 118, -23)).is(Blocks.GLOWSTONE)
        )) return true;

        if((downloadThread == null || downloadThread.future.isDone()) && (currentVideo == null || !currentVideo.isReady()) && !fileExist) {
            downloadThread = ToolList.addThreadedTask(() -> {
                if(fileExist) return;
                try {
                    File tempFile = File.createTempFile("tmpVideo", ".mp4");
                    MultiThreadDownloader.download(videoURL, tempFile, videoMD5)
                            .addToTitle().waitOrThrowThrowableIfFailed();
                    videoFolder.mkdirs();
                    videoFile.delete();
                    Files.move(tempFile.toPath(), videoFile.toPath());
                    checkFileExist().future.get();
                    mc.execute(() -> {
                        if(currentVideo != null) {
                            currentVideo.close();
                        }
                    });
                } catch (Throwable e) {
                    logger.catching(e);
                    failed = true;
                }
            }, null);
            return true;
        }
        if(downloadThread != null && !downloadThread.future.isDone()) return true;

        if(currentVideo == null || currentVideo.isClosed()) {
            genVideo();
        }

        return false;
    }

    private void genVideo() {
        if(currentVideo != null) {
            currentVideo.close();
        }
        currentVideo = new Mp4Video(videoFile.toPath());
        currentVideo.setDistanceModeCenter(new Vec3(-18, 113, -14), 25);
    }

}
