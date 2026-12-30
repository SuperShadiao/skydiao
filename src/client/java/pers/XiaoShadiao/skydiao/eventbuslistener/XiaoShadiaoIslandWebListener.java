package pers.XiaoShadiao.skydiao.eventbuslistener;

import com.mojang.blaze3d.vertex.PoseStack;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLevelEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import pers.XiaoShadiao.skydiao.fabriccustomevent.CustomFabricEvents;
import pers.XiaoShadiao.skydiao.utils.StatusManager;
import pers.XiaoShadiao.skydiao.utils.web.CefBrowser;
import pers.XiaoShadiao.skydiao.utils.web.CefRuntime;
import pers.XiaoShadiao.skydiao.utils.web.WebDisplay;
import pers.XiaoShadiao.skydiao.utils.web.WebInputState;
import pers.XiaoShadiao.skydiao.utils.web.WebScreenProjector;

import java.nio.file.Path;

/**
 * 岛屿上的网页屏幕：两块萤石之间投射一个 16:9 的网页画面。
 * 输入由 /skydiao switchwebinput 切换。
 */
public class XiaoShadiaoIslandWebListener extends AbstractListener {

    private static final int VIEW_WIDTH = 1280;
    private static final int VIEW_HEIGHT = 720;
    // 屏幕中心，用于距离衰减
    private static final Vec3 SCREEN_CENTER = new Vec3(-19.0D, 113.5D, -36.0D);
    private static final int AUDIO_MAX_DISTANCE = 25;

    private static final String CLOUD_YS_URL = "https://ys.mihoyo.com/cloud/?utm_source=default#/";
    private static final String CLOUD_SR_URL = "https://sr.mihoyo.com/cloud/?utm_source=default#/";
    // 切换页面 / 刷新页面的木质按钮
    private static final BlockPos SWITCH_BUTTON_POS = new BlockPos(-20, 111, -46);
    private static final BlockPos RELOAD_BUTTON_POS = new BlockPos(-20, 109, -46);

    // 当前页面：监听器是单例，重载世界不会重置；重启客户端后回到默认的原神
    private volatile String pageUrl = CLOUD_YS_URL;
    // 按住右键时 startUseItem 每 tick 都会触发，松开后才允许下一次操作
    private boolean clickArmed = true;

    private WebDisplay display;
    private volatile CefBrowser browser;
    private volatile boolean starting;
    private volatile boolean started;
    private long failedUntil;

    @Override
    public String getListenerName() {
        return "XiaoShadiaoIslandWebListener";
    }

    @Override
    public void registerListeners() {
        LevelRenderEvents.COLLECT_SUBMITS.register(this::onCollectSubmits);
        ClientTickEvents.START_CLIENT_TICK.register(this::onClientTick);
        ClientLevelEvents.AFTER_CLIENT_LEVEL_CHANGE.register(this::onUnload);
        CustomFabricEvents.ON_INGAME_CLICK.register(this::onIngameClick);
    }

    private boolean disabled() {
        if (!"dynamic".equals(StatusManager.get().getMode())) {
            return true;
        }
        if (mc.level == null) {
            return true;
        }
        return !(mc.level.getBlockState(new BlockPos(-21, 118, -28)).is(Blocks.GLOWSTONE)
                && mc.level.getBlockState(new BlockPos(-21, 118, -45)).is(Blocks.GLOWSTONE));
    }

    private void ensureStarted() {
        if (started || browser != null) {
            return;
        }
        if (starting || System.currentTimeMillis() < failedUntil) {
            return;
        }
        starting = true;
        if (display == null) {
            display = new WebDisplay(VIEW_WIDTH, VIEW_HEIGHT);
        }
        Path gameDir = mc.gameDirectory.toPath();
        CefBrowser created = new CefBrowser(display, VIEW_WIDTH, VIEW_HEIGHT);
        browser = created;
        WebInputState.setBrowser(created);

        // CEF 运行时下载、初始化与页面创建都会阻塞，放到后台线程，避免卡住客户端 tick
        Thread thread = new Thread(() -> {
            try {
                Path runtimeDir = CefBrowser.resolveRuntimeDir(gameDir);
                if (runtimeDir == null) {
                    // 系统不支持，或运行时下载/校验失败：禁用网页屏幕，不要留下半初始化的浏览器
                    onRuntimeUnavailable(created);
                    return;
                }
                if (created.start(runtimeDir, runtimeDir, pageUrl)) {
                    started = true;
                } else {
                    logger.error("CEF 启动失败，网页屏幕暂不可用");
                    onStartFailed(created);
                }
            } catch (Throwable t) {
                logger.error("启动网页屏幕时出错", t);
                onStartFailed(created);
            } finally {
                starting = false;
            }
        }, "skydiao-cef-start");
        thread.setDaemon(true);
        thread.start();
    }

    /**
     * 运行时无法准备（系统不支持 / 网络下载失败 / 校验失败），静默失败只写日志。
     * 下载重试间隔拉长，避免一直重复下 170MB；系统不支持时不再重试。
     */
    private void onRuntimeUnavailable(CefBrowser created) {
        failedUntil = CefRuntime.isSupportedPlatform()
                ? System.currentTimeMillis() + 300_000L
                : Long.MAX_VALUE;
        discard(created);
    }

    private void onStartFailed(CefBrowser created) {
        failedUntil = System.currentTimeMillis() + 60_000L;
        discard(created);
    }

    /**
     * 清掉启动失败的浏览器实例，下一次 ensureStarted 会重新创建。
     */
    private void discard(CefBrowser created) {
        if (browser == created) {
            browser = null;
            WebInputState.setBrowser(null);
        }
        try {
            created.close();
        } catch (Throwable t) {
            logger.error("清理 CEF 浏览器失败", t);
        }
    }

    private void onClientTick(Minecraft client) {
        // 右键松开后才允许下一次切换/刷新，避免按住按钮时每 tick 都触发
        if (!client.options.keyUse.isDown()) {
            clickArmed = true;
        }
        if (disabled()) {
            closeAll();
            return;
        }
        ensureStarted();
    }

    /**
     * 右键木按钮：-20 111 -46 在原神/星穹铁道云游戏页面之间切换，-20 109 -46 重启浏览器（销毁并重新拉起）。
     */
    private boolean onIngameClick(CustomFabricEvents.ClickType clickType) {
        if (clickType != CustomFabricEvents.ClickType.RIGHT) {
            return false;
        }
        if (!(mc.hitResult instanceof BlockHitResult hitResult) || hitResult.getType() != HitResult.Type.BLOCK) {
            return false;
        }
        BlockPos pos = hitResult.getBlockPos();
        boolean switchButton = pos.equals(SWITCH_BUTTON_POS);
        boolean reloadButton = pos.equals(RELOAD_BUTTON_POS);
        if (!switchButton && !reloadButton) {
            return false;
        }
        if (mc.level == null || !mc.level.getBlockState(pos).is(Blocks.OAK_BUTTON)) {
            return false;
        }
        if (!clickArmed) {
            return false;
        }
        clickArmed = false;

        if (switchButton) {
            pageUrl = CLOUD_YS_URL.equals(pageUrl) ? CLOUD_SR_URL : CLOUD_YS_URL;
            CefBrowser current = browser;
            if (current != null) {
                current.navigate(pageUrl);
            }
        } else {
            restartBrowser();
        }
        return false;
    }

    /**
     * 重载按钮：销毁当前浏览器实例并重新拉起一个（renderer 子进程随之重建），
     * 比页面内 location.reload 更彻底，能清掉卡死的页面状态。
     * CEF 的 browser 进程就是游戏进程本身，无法单独结束/重启，这里重建的是
     * browser 实例和它的渲染子进程；profile（Cookie、登录态）保留。
     */
    private void restartBrowser() {
        if (starting) {
            return;
        }
        CefBrowser old = browser;
        browser = null;
        started = false;
        failedUntil = 0L;
        WebInputState.setBrowser(null);
        if (old != null) {
            try {
                old.close();
            } catch (Throwable t) {
                logger.error("重启网页屏幕时关闭旧浏览器失败", t);
            }
        }
        ensureStarted();
    }

    private void onCollectSubmits(LevelRenderContext context) {
        if (disabled() || display == null) {
            return;
        }

        PoseStack poseStack = context.poseStack();
        Vec3 camera = context.levelState().cameraRenderState.pos;

        poseStack.pushPose();
        poseStack.translate(-camera.x, -camera.y, -camera.z);
        display.submitWorld(context, poseStack, (pose, vertexConsumer) -> {
            // 比方块面外移 1/512 格，避免与方块贴图共面导致深度冲突闪烁
            float x = WebScreenProjector.SCREEN_X + 1.0F / 512.0F;
            float top = WebScreenProjector.TOP_Y;
            float bottom = WebScreenProjector.BOTTOM_Y;
            float left = WebScreenProjector.LEFT_Z;
            float right = WebScreenProjector.RIGHT_Z;

            // 法线朝 +X：左上 -> 左下 -> 右下 -> 右上；v=0 为纹理顶部
            vertexConsumer.addVertex(pose, x, top, left).setColor(0xFFFFFFFF).setUv(0.0f, 0.0f).setLight(LightCoordsUtil.FULL_BRIGHT);
            vertexConsumer.addVertex(pose, x, bottom, left).setColor(0xFFFFFFFF).setUv(0.0f, 1.0f).setLight(LightCoordsUtil.FULL_BRIGHT);
            vertexConsumer.addVertex(pose, x, bottom, right).setColor(0xFFFFFFFF).setUv(1.0f, 1.0f).setLight(LightCoordsUtil.FULL_BRIGHT);
            vertexConsumer.addVertex(pose, x, top, right).setColor(0xFFFFFFFF).setUv(1.0f, 0.0f).setLight(LightCoordsUtil.FULL_BRIGHT);
        });

        poseStack.popPose();

        applyAudioVolume();
    }

    /**
     * 按玩家到屏幕中心的距离衰减网页音量：maxDistance/6 以内满音量，之后线性降到 maxDistance 处静音。
     */
    private void applyAudioVolume() {
        CefBrowser current = browser;
        if (current == null) {
            return;
        }
        float volume = 0.0F;
        if (mc.player != null) {
            double distance = mc.player.position().distanceTo(SCREEN_CENTER);
            double start = AUDIO_MAX_DISTANCE / 6.0D;
            if (distance <= start) {
                volume = 1.0F;
            } else if (distance < AUDIO_MAX_DISTANCE) {
                volume = (float) ((AUDIO_MAX_DISTANCE - distance) / (AUDIO_MAX_DISTANCE - start));
            }
        }
        current.setAudioVolume(volume);
    }

    private void onUnload(Minecraft client, ClientLevel level) {
        // 这个方法在世界切换期间被调用，任何异常都会让 Minecraft 当成登录错误直接崩端
        try {
            closeAll();
        } catch (Throwable t) {
            logger.error("卸载网页屏幕时出错", t);
        }
    }

    private void closeAll() {
        starting = false;
        started = false;
        failedUntil = 0L;
        if (browser == null && display == null) {
            return;
        }
        if (WebInputState.isActive()) {
            WebInputState.toggle();
        }
        WebInputState.setBrowser(null);
        CefBrowser current = browser;
        browser = null;
        if (current != null) {
            try {
                current.close();
            } catch (Throwable t) {
                logger.error("关闭 CEF 浏览器失败", t);
            }
        }
        WebDisplay currentDisplay = display;
        display = null;
        if (currentDisplay != null) {
            try {
                currentDisplay.close();
            } catch (Throwable t) {
                logger.error("关闭网页纹理失败", t);
            }
        }
    }
}
