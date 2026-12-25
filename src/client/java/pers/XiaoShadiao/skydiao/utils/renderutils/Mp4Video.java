package pers.XiaoShadiao.skydiao.utils.renderutils;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.textures.FilterMode;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.system.MemoryUtil;
import pers.XiaoShadiao.skydiao.utils.ToolList;
import pers.XiaoShadiao.skydiao.utils.video.Mp4Audio;
import pers.XiaoShadiao.skydiao.utils.video.NativeAudioDecoder;
import pers.XiaoShadiao.skydiao.utils.video.NativeVideoDecoder;

import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.LockSupport;
import java.util.function.BiConsumer;

/**
 * 基于 Windows Media Foundation 的 MP4 播放器。
 * 解码在后台线程进行，渲染线程只负责把最新一帧上传到常驻纹理。
 * 解码不可用或失败时渲染纯黑，不会影响客户端其它功能。
 */
public final class Mp4Video implements AutoCloseable {

    private static final int BLACK = 0xFF000000;
    private static final long PLAYBACK_ACTIVE_TIMEOUT_NANOS = 1_000_000_000L;
    // 画面比墙钟晚超过这个值就丢帧追进度，否则延迟会一直留在画面上
    private static final long LATE_FRAME_DROP_NANOS = 100_000_000L;
    // 连续丢帧追了这么久还追不上，说明解码速度就是跟不上，只能接受延迟
    private static final long CATCH_UP_GIVE_UP_NANOS = 700_000_000L;
    private static final AtomicLong NEXT_ID = new AtomicLong(1L);

    private final Identifier textureId;
    private final Path path;
    private final boolean loop;
    private final boolean audioEnabled;
    private volatile Mp4Audio audio;
    private final Object frameLock = new Object();
    private final AtomicBoolean closed = new AtomicBoolean();
    private final CountDownLatch firstFrameReady = new CountDownLatch(1);

    private volatile boolean failed;
    private volatile boolean ready;
    private volatile int width;
    private volatile int height;
    private volatile long durationMicros;
    // 默认音量与点歌台 xsdmusicvolume=100 一致（-15 dB），距离模式再在此基础上乘系数
    private volatile float volume = 0.1778F;
    private volatile float lastAppliedVolume = Float.NaN;
    private volatile Vec3 distanceCenter;
    private volatile int distanceMaxDistance;
    private volatile long lastRenderNanos;
    private volatile long lastPlaybackKeepAliveNanos;
    private volatile long currentTimestampMicros;
    private volatile long lastFrameSwapNanos;

    private ByteBuffer front;
    private ByteBuffer back;
    private boolean frameReady;
    private boolean uploaded;
    private VideoTexture texture;
    private Thread decodeThread;

    public Mp4Video(Path path) {
        this(path, true, true);
    }

    public Mp4Video(Path path, boolean loop) {
        this(path, loop, true);
    }

    public Mp4Video(Path path, boolean loop, boolean audioEnabled) {
        this.path = path;
        this.loop = loop;
        this.audioEnabled = audioEnabled;
        this.textureId = Identifier.fromNamespaceAndPath(
                "skydiao", "video/" + Long.toHexString(NEXT_ID.getAndIncrement()));

        if (!NativeVideoDecoder.isAvailable()) {
            failed = true;
            ToolList.getInstance().log.error("MP4 视频解码器不可用: " + path);
            return;
        }

        decodeThread = new Thread(this::decodeLoop, "skydiao-mp4-" + textureId.getPath());
        decodeThread.setDaemon(true);
        decodeThread.setPriority(Thread.MIN_PRIORITY + 1);
        decodeThread.start();
    }

    private void decodeLoop() {
        NativeVideoDecoder decoder = new NativeVideoDecoder();
        try {
            if (!decoder.open(path)) {
                failed = true;
                String reason = NativeVideoDecoder.lastError();
                ToolList.getInstance().log.error("MP4 视频打开失败: " + path
                        + (reason == null ? "" : "，原因: " + reason));
                return;
            }

            int videoWidth = decoder.width();
            int videoHeight = decoder.height();
            if (videoWidth <= 0 || videoHeight <= 0) {
                failed = true;
                ToolList.getInstance().log.error("MP4 视频尺寸无效: " + path
                        + " (" + videoWidth + "x" + videoHeight + ")");
                return;
            }

            durationMicros = decoder.durationMicros();
            synchronized (frameLock) {
                width = videoWidth;
                height = videoHeight;
                front = MemoryUtil.memAlloc(videoWidth * videoHeight * 4);
                back = MemoryUtil.memAlloc(videoWidth * videoHeight * 4);
            }
            ready = true;

            // 视频打开成功后才启动音频，避免视频不支持时出现只有声音没有画面的情况
            if (audioEnabled && NativeAudioDecoder.isAvailable() && !closed.get()) {
                audio = new Mp4Audio(
                        path, loop,
                        this::isPlaybackActive,
                        this::estimatedMediaTimeMicros,
                        firstFrameReady,
                        this::frameSwapNanos);
                updateAudioVolume();
            }

            long firstTimestamp = -1L;
            long clockStart = 0L;
            long skipToMicros = -1L;
            long dropRunStartNanos = 0L;
            boolean paused = false;

            while (!closed.get()) {
                // 没有 render 也没有 keepPlaybackAlive() 时完全停止解码；
                // 播放时间仍按墙钟推进，恢复时直接跳到当前时间（跳帧 + 跳音频）。
                if (!isPlaybackActive()) {
                    paused = true;
                    LockSupport.parkNanos(50_000_000L);
                    continue;
                }

                if (paused) {
                    paused = false;
                    long target = estimatedMediaTimeMicros();
                    if (!loop && durationMicros > 0L && target >= durationMicros) {
                        break;
                    }
                    if (target > 0L && !decoder.seek(target)) {
                        failed = true;
                        String reason = NativeVideoDecoder.lastError();
                        ToolList.getInstance().log.error("MP4 视频恢复播放时 seek 失败: " + path
                                + "，目标 " + target + "us"
                                + (reason == null ? "" : "，原因: " + reason));
                        break;
                    }
                    skipToMicros = target;
                    firstTimestamp = -1L;
                    clockStart = 0L;
                    currentTimestampMicros = target;
                    lastFrameSwapNanos = System.nanoTime();
                }

                long timestamp = decoder.decode(back);

                if (timestamp == NativeVideoDecoder.FORMAT_CHANGED) {
                    if (!resizeBuffers(decoder)) {
                        failed = true;
                        ToolList.getInstance().log.error("MP4 视频分辨率切换失败: " + path);
                        break;
                    }
                    continue;
                }

                if (timestamp == NativeVideoDecoder.EOF) {
                    if (!loop) {
                        break;
                    }
                    // 先把视频时间归零，再通知音频，避免音频读到上一轮结尾的时间戳
                    currentTimestampMicros = 0L;
                    lastFrameSwapNanos = System.nanoTime();
                    skipToMicros = -1L;
                    if (audio != null) {
                        audio.requestSeek(0L);
                    }
                    if (!decoder.seek(0L)) {
                        failed = true;
                        String reason = NativeVideoDecoder.lastError();
                        ToolList.getInstance().log.error("MP4 视频循环时 seek 到 0 失败: " + path
                                + (reason == null ? "" : "，原因: " + reason));
                        break;
                    }
                    firstTimestamp = -1L;
                    continue;
                }

                if (timestamp < 0L) {
                    failed = true;
                    String reason = NativeVideoDecoder.lastError();
                    ToolList.getInstance().log.error("MP4 视频解码失败: " + path
                            + "，返回码 " + timestamp
                            + (reason == null ? "" : "，原因: " + reason));
                    break;
                }

                // seek 之后关键帧可能落在目标之前，跳过这些帧直接追到目标时间
                if (skipToMicros >= 0L && timestamp < skipToMicros) {
                    continue;
                }
                skipToMicros = -1L;

                if (firstTimestamp < 0L) {
                    firstTimestamp = timestamp;
                    clockStart = System.nanoTime();
                }

                long now = System.nanoTime();
                long dueNanos = clockStart + (timestamp - firstTimestamp) * 1000L;
                long waitNanos = dueNanos - now;
                if (waitNanos > 0L) {
                    LockSupport.parkNanos(waitNanos);
                    if (closed.get()) {
                        break;
                    }
                } else if (waitNanos < -LATE_FRAME_DROP_NANOS) {
                    // 画面已经落后墙钟：丢弃这一帧让内容追上，否则它会一直比声音晚
                    if (dropRunStartNanos == 0L) {
                        dropRunStartNanos = now;
                    }
                    if (now - dropRunStartNanos <= CATCH_UP_GIVE_UP_NANOS) {
                        continue;
                    }
                    // 解码速度实在跟不上，重新对齐时钟，接受当前这点延迟
                    dropRunStartNanos = 0L;
                    clockStart = now - (timestamp - firstTimestamp) * 1000L;
                }
                dropRunStartNanos = 0L;

                synchronized (frameLock) {
                    ByteBuffer swap = front;
                    front = back;
                    back = swap;
                    frameReady = true;
                    currentTimestampMicros = timestamp;
                    lastFrameSwapNanos = System.nanoTime();
                    firstFrameReady.countDown();
                }
            }
        } catch (Throwable t) {
            failed = true;
            ToolList.getInstance().log.error("MP4 解码失败: " + path);
            ToolList.getInstance().log.catching(t);
        } finally {
            firstFrameReady.countDown();
            decoder.close();
            if (audio != null && (failed || closed.get())) {
                // 视频解码失败或实例已关闭时同步停掉音频，避免只有声音没有画面
                audio.close();
            }
        }
    }

    private boolean resizeBuffers(NativeVideoDecoder decoder) {
        int newWidth = decoder.width();
        int newHeight = decoder.height();
        if (newWidth <= 0 || newHeight <= 0) {
            return false;
        }

        synchronized (frameLock) {
            if (newWidth == width && newHeight == height) {
                return true;
            }
            if (front != null) {
                MemoryUtil.memFree(front);
            }
            if (back != null) {
                MemoryUtil.memFree(back);
            }
            width = newWidth;
            height = newHeight;
            front = MemoryUtil.memAlloc(newWidth * newHeight * 4);
            back = MemoryUtil.memAlloc(newWidth * newHeight * 4);
            frameReady = false;
            uploaded = false;
        }
        return true;
    }

    private void ensureTexture() {
        int videoWidth = width;
        int videoHeight = height;
        if (videoWidth <= 0 || videoHeight <= 0) {
            return;
        }

        VideoTexture current = texture;
        if (current != null && current.width == videoWidth && current.height == videoHeight) {
            return;
        }

        Minecraft mc = Minecraft.getInstance();
        if (current != null) {
            mc.getTextureManager().release(textureId);
            texture = null;
        }

        current = new VideoTexture("skydiao-video-" + textureId.getPath(), videoWidth, videoHeight);
        mc.getTextureManager().register(textureId, current);
        texture = current;
    }

    /**
     * 在 GUI/HUD 上绘制视频。解码失败或尚未出帧时绘制纯黑矩形。
     */
    public void render(GuiGraphicsExtractor graphics, int x, int y, int renderWidth, int renderHeight) {
        markRendered();
        if (failed || closed.get() || !ready) {
            graphics.fill(x, y, x + renderWidth, y + renderHeight, BLACK);
            return;
        }

        ensureTexture();
        VideoTexture current = texture;
        if (current == null) {
            graphics.fill(x, y, x + renderWidth, y + renderHeight, BLACK);
            return;
        }

        if (!uploadIfNeeded()) {
            graphics.fill(x, y, x + renderWidth, y + renderHeight, BLACK);
            return;
        }

        int videoWidth = width;
        int videoHeight = height;
        graphics.blit(
                RenderPipelines.GUI_TEXTURED,
                textureId,
                x,
                y,
                0.0F,
                0.0F,
                renderWidth,
                renderHeight,
                videoWidth,
                videoHeight,
                videoWidth,
                videoHeight,
                0xFFFFFFFF
        );
    }

    /**
     * 视频纹理的 Identifier。纹理在首次渲染时惰性注册。
     */
    public Identifier textureId() {
        return textureId;
    }

    /**
     * 低层提交接口：调用者完全控制 pose 和顶点。
     * 提交前会自动上传最新视频帧；解码失败或尚未出帧时改用 1x1 黑色纹理，
     * 因此调用者可以始终按带 UV 的顶点格式写入。
     */
    public void submitWorld(LevelRenderContext context, PoseStack poseStack,
                            BiConsumer<PoseStack.Pose, VertexConsumer> vertexWriter) {
        markRendered();
        Identifier renderTexture = prepareRenderTexture();
        if (renderTexture == null) {
            return;
        }
        RenderType renderType = RenderTypes.text(renderTexture);
        context.submitNodeCollector().submitCustomGeometry(
                poseStack, renderType, (pose, buffer) -> vertexWriter.accept(pose, buffer));
    }

    /**
     * 在世界中渲染到方块侧面，顶点由调用者决定。
     * pose 已经完成与 renderTextureOnBlockSide 相同的变换，
     * 局部坐标范围为 (0,0)~(1,1)，z 约为 1。
     */
    public void renderWorld(LevelRenderContext context, Vec3 blockPos,
                            RenderUtils.SideDirection direction, RenderUtils.TopMode topMode,
                            BiConsumer<PoseStack.Pose, VertexConsumer> vertexWriter) {
        PoseStack poseStack = pushBlockSideTransform(context, blockPos, direction, topMode);
        submitWorld(context, poseStack, vertexWriter);
        poseStack.popPose();
    }

    /**
     * 在世界中渲染到方块侧面，按视频原始比例适配 1x1 的方块面。
     * 需要在 {@code LevelRenderEvents.COLLECT_SUBMITS} 回调里调用。
     */
    public void renderWorld(LevelRenderContext context, Vec3 blockPos,
                            RenderUtils.SideDirection direction, RenderUtils.TopMode topMode) {
        renderAspectFittedQuad(context, blockPos, 1.0F, 1.0F, direction, topMode);
    }

    /**
     * 在世界中渲染到方块侧面，在指定区域内按视频比例居中适配（不拉伸）。
     */
    public void renderWorld(LevelRenderContext context, Vec3 blockPos, float areaWidth, float areaHeight,
                            RenderUtils.SideDirection direction, RenderUtils.TopMode topMode) {
        renderAspectFittedQuad(context, blockPos, areaWidth, areaHeight, direction, topMode);
    }

    /**
     * 在世界中渲染到方块侧面，拉伸填满指定区域。
     */
    public void renderWorldStretch(LevelRenderContext context, Vec3 blockPos, float quadWidth, float quadHeight,
                                   RenderUtils.SideDirection direction, RenderUtils.TopMode topMode) {
        float width = quadWidth > 0.0F ? quadWidth : 1.0F;
        float height = quadHeight > 0.0F ? quadHeight : 1.0F;
        renderWorld(context, blockPos, direction, topMode, (pose, buffer) -> {
            float x0 = (1.0F - width) * 0.5F;
            float y0 = (1.0F - height) * 0.5F;
            writeTexturedQuad(pose, buffer, x0, y0, x0 + width, y0 + height);
        });
    }

    private void renderAspectFittedQuad(LevelRenderContext context, Vec3 blockPos,
                                        float areaWidth, float areaHeight,
                                        RenderUtils.SideDirection direction, RenderUtils.TopMode topMode) {
        float quadWidth = areaWidth > 0.0F ? areaWidth : 1.0F;
        float quadHeight = areaHeight > 0.0F ? areaHeight : 1.0F;

        int videoWidth = width;
        int videoHeight = height;
        if (videoWidth > 0 && videoHeight > 0) {
            float videoAspect = (float) videoWidth / (float) videoHeight;
            float areaAspect = quadWidth / quadHeight;
            if (videoAspect >= areaAspect) {
                quadHeight = quadWidth / videoAspect;
            } else {
                quadWidth = quadHeight * videoAspect;
            }
        }

        float finalWidth = quadWidth;
        float finalHeight = quadHeight;
        renderWorld(context, blockPos, direction, topMode, (pose, buffer) -> {
            float x0 = (1.0F - finalWidth) * 0.5F;
            float y0 = (1.0F - finalHeight) * 0.5F;
            writeTexturedQuad(pose, buffer, x0, y0, x0 + finalWidth, y0 + finalHeight);
        });
    }

    private static void writeTexturedQuad(PoseStack.Pose pose, VertexConsumer buffer,
                                          float x0, float y0, float x1, float y1) {
        // 顶点顺序固定为左上 -> 右上 -> 右下 -> 左下，保证与 RenderTypes.text 的正面朝向一致
        float z = 1.0F - 1.0F / 512.0F;
        buffer.addVertex(pose, x0, y1, z).setColor(0xFFFFFFFF).setUv(0.0F, 1.0F).setLight(LightCoordsUtil.FULL_BRIGHT);
        buffer.addVertex(pose, x1, y1, z).setColor(0xFFFFFFFF).setUv(1.0F, 1.0F).setLight(LightCoordsUtil.FULL_BRIGHT);
        buffer.addVertex(pose, x1, y0, z).setColor(0xFFFFFFFF).setUv(1.0F, 0.0F).setLight(LightCoordsUtil.FULL_BRIGHT);
        buffer.addVertex(pose, x0, y0, z).setColor(0xFFFFFFFF).setUv(0.0F, 0.0F).setLight(LightCoordsUtil.FULL_BRIGHT);
    }

    private static PoseStack pushBlockSideTransform(LevelRenderContext context, Vec3 blockPos,
                                                    RenderUtils.SideDirection direction,
                                                    RenderUtils.TopMode topMode) {
        PoseStack poseStack = context.poseStack();
        Vec3 camera = context.levelState().cameraRenderState.pos;

        poseStack.pushPose();
        poseStack.translate(-camera.x + blockPos.x + 0.5, -camera.y + blockPos.y + 0.5, -camera.z + blockPos.z + 0.5);
        poseStack.rotateDegrees(Axis.YP, direction.getRadius());
        poseStack.rotateDegrees(Axis.XP, topMode.getAngle());
        poseStack.translate(-0.5, -0.5, -0.5);
        poseStack.translate(1, 1, 0);
        poseStack.rotateDegrees(Axis.ZP, 180.0F);
        return poseStack;
    }

    private Identifier prepareRenderTexture() {
        if (failed || closed.get() || !ready) {
            return blackTextureId();
        }

        ensureTexture();
        if (texture == null || !uploadIfNeeded()) {
            return blackTextureId();
        }
        return textureId;
    }

    private static Identifier blackTextureId;

    private static Identifier blackTextureId() {
        if (blackTextureId != null) {
            return blackTextureId;
        }

        Minecraft mc = Minecraft.getInstance();
        if (mc == null) {
            return null;
        }

        NativeImage image = new NativeImage(1, 1, false);
        image.setPixel(0, 0, 0xFF000000);
        Identifier id = Identifier.fromNamespaceAndPath("skydiao", "video/black");
        mc.getTextureManager().register(id, new DynamicTexture(() -> "skydiao-video-black", image));
        blackTextureId = id;
        return id;
    }

    private boolean uploadIfNeeded() {
        synchronized (frameLock) {
            VideoTexture current = texture;
            if (frameReady && front != null && current != null) {
                current.upload(front);
                frameReady = false;
                uploaded = true;
            }
            return uploaded;
        }
    }

    public boolean isFailed() {
        return failed;
    }

    /**
     * 实例是否已经关闭。关闭后解码线程停止，渲染方法只画黑屏。
     */
    public boolean isClosed() {
        return closed.get();
    }

    public boolean isReady() {
        return ready && !failed;
    }

    public int videoWidth() {
        return width;
    }

    public int videoHeight() {
        return height;
    }

    public long durationMicros() {
        return durationMicros;
    }

    /**
     * 线性音量，0~1，作用于视频音轨。
     */
    public void setVolume(float volume) {
        this.volume = Math.max(0.0F, Math.min(1.0F, volume));
        updateAudioVolume();
    }

    public float getVolume() {
        return volume;
    }

    /**
     * 每 tick 调用表示播放仍在继续：视频和音频按墙钟推进。
     * 如果一段时间没有调用（也没有 render），解码会完全暂停；
     * 恢复调用后直接跳到当前时间，跳过中间的视频帧和音频。
     */
    public void keepPlaybackAlive() {
        lastPlaybackKeepAliveNanos = System.nanoTime();
        updateAudioVolume();
    }

    public boolean isAudioAvailable() {
        return audio != null && !audio.isFailed();
    }

    /**
     * 距离模式：以 center 为中心，maxDistance 为最大可听距离。
     * 距离小于 maxDistance/6 时保持原音量，之后线性衰减，到 maxDistance 时音量为 0。
     *
     * @param center      中心点，传 null 关闭距离模式
     * @param maxDistance 最大距离，传入非正数也会关闭距离模式
     */
    public void setDistanceModeCenter(Vec3 center, int maxDistance) {
        if (center == null || maxDistance <= 0) {
            distanceCenter = null;
            distanceMaxDistance = 0;
            updateAudioVolume();
            return;
        }
        distanceCenter = center;
        distanceMaxDistance = maxDistance;
        updateAudioVolume();
    }

    /**
     * 把基础音量和距离系数合成为最终音量，转交给 Mp4Audio -> OpenAlAudioDevice。
     */
    private void updateAudioVolume() {
        if (audio == null) {
            return;
        }
        float effective = volume * (float) distanceVolumeFactor();
        effective = Math.max(0.0F, Math.min(1.0F, effective));

        float last = lastAppliedVolume;
        if (Float.isNaN(last) || Math.abs(effective - last) > 0.00000001F) {
            lastAppliedVolume = effective;
            audio.setVolume(effective);
        }
    }

    /**
     * 最近 1 秒内调用过渲染方法，或调用过 keepPlaybackAlive()，都算播放活跃。
     */
    private boolean isPlaybackActive() {
        long now = System.nanoTime();
        long lastRender = lastRenderNanos;
        if (lastRender != 0L && now - lastRender <= PLAYBACK_ACTIVE_TIMEOUT_NANOS) {
            return true;
        }
        long lastKeepAlive = lastPlaybackKeepAliveNanos;
        return lastKeepAlive != 0L && now - lastKeepAlive <= PLAYBACK_ACTIVE_TIMEOUT_NANOS;
    }

    /**
     * 最近一次成功换帧的时间（System.nanoTime），供音频侧判断画面是否已经就位。
     */
    public long frameSwapNanos() {
        return lastFrameSwapNanos;
    }

    /**
     * 估算当前应播放到的媒体时间：最后解出的帧时间 + 距离该帧交换过去的墙钟时间。
     * 暂停期间 currentTimestampMicros 不再前进，但这里会继续增长，用于恢复时跳帧。
     */
    private long estimatedMediaTimeMicros() {
        long timestamp = currentTimestampMicros;
        long lastSwap = lastFrameSwapNanos;
        if (lastSwap == 0L) {
            return Math.max(0L, timestamp);
        }

        long elapsed = Math.max(0L, (System.nanoTime() - lastSwap) / 1000L);
        long estimated = timestamp + elapsed;

        long duration = durationMicros;
        if (duration > 0L) {
            if (loop) {
                estimated %= duration;
            } else if (estimated > duration) {
                estimated = duration;
            }
        }
        return Math.max(0L, estimated);
    }

    private double distanceVolumeFactor() {
        Vec3 center = distanceCenter;
        int maxDistance = distanceMaxDistance;
        if (center == null || maxDistance <= 0) {
            return 1.0D;
        }
        if (ToolList.mc.player == null) {
            return 0.0D;
        }

        double distance = ToolList.mc.player.position().distanceTo(center);
        double start = maxDistance / 6.0D;
        if (distance <= start) {
            return 1.0D;
        }
        if (distance >= maxDistance) {
            return 0.0D;
        }
        return (maxDistance - distance) / (maxDistance - start);
    }

    private void markRendered() {
        lastRenderNanos = System.nanoTime();
        updateAudioVolume();
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }

        if (audio != null) {
            audio.close();
        }

        Thread thread = decodeThread;
        boolean joined = true;
        if (thread != null) {
            thread.interrupt();
            try {
                thread.join(2000L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            joined = !thread.isAlive();
        }

        boolean canFreeBuffers = joined;
        Minecraft mc = Minecraft.getInstance();
        if (mc == null) {
            return;
        }

        mc.execute(() -> {
            if (texture != null) {
                mc.getTextureManager().release(textureId);
                texture = null;
            }
            if (canFreeBuffers) {
                synchronized (frameLock) {
                    if (front != null) {
                        MemoryUtil.memFree(front);
                        front = null;
                    }
                    if (back != null) {
                        MemoryUtil.memFree(back);
                        back = null;
                    }
                    frameReady = false;
                }
            }
        });
    }

    private static final class VideoTexture extends AbstractTexture {

        private final int width;
        private final int height;

        private VideoTexture(String label, int width, int height) {
            this.width = width;
            this.height = height;
            GpuDevice device = RenderSystem.getDevice();
            this.texture = device.createTexture(label, 5, GpuFormat.RGBA8_UNORM, width, height, 1, 1);
            this.sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
            this.textureView = device.createTextureView(this.texture);
        }

        private void upload(ByteBuffer rgba) {
            rgba.clear();
            RenderSystem.getDevice()
                    .createCommandEncoder()
                    .writeToTexture(this.texture, rgba, 0, 0, 0, 0, width, height);
        }
    }
}

