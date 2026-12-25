package pers.XiaoShadiao.skydiao.utils.web;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.textures.FilterMode;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiConsumer;

/**
 * 网页画面纹理：后台线程写入 RGBA 帧，渲染线程上传并提交到世界。
 * 固定尺寸（默认 1280x720），与投射到方块上的 16:9 区域一一对应。
 */
public final class WebDisplay {

    private static final AtomicLong NEXT_ID = new AtomicLong(1L);
    private static Identifier blackTextureId;

    private final int width;
    private final int height;
    private final Identifier textureId;
    private final Object lock = new Object();

    private ByteBuffer front;
    private ByteBuffer back;
    private boolean frameReady;
    private boolean uploaded;
    private boolean closed;
    private WebTexture texture;

    public WebDisplay(int width, int height) {
        this.width = width;
        this.height = height;
        this.textureId = Identifier.fromNamespaceAndPath(
                "skydiao", "web/" + Long.toHexString(NEXT_ID.getAndIncrement()));
        this.front = MemoryUtil.memAlloc(width * height * 4);
        this.back = MemoryUtil.memAlloc(width * height * 4);
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    /**
     * 由浏览器回调线程调用，推入一帧 RGBA 数据。
     */
    public void pushFrame(byte[] rgba) {
        if (rgba == null || rgba.length < width * height * 4) {
            return;
        }
        synchronized (lock) {
            if (closed || front == null) {
                return;
            }
            front.clear();
            front.put(rgba, 0, width * height * 4);
            front.flip();
            frameReady = true;
        }
    }

    public void submitWorld(LevelRenderContext context, PoseStack poseStack,
                            BiConsumer<PoseStack.Pose, VertexConsumer> vertexWriter) {
        Identifier renderTexture = prepareRenderTexture();
        if (renderTexture == null) {
            return;
        }
        context.submitNodeCollector().submitCustomGeometry(
                poseStack, RenderTypes.text(renderTexture), (pose, buffer) -> vertexWriter.accept(pose, buffer));
    }

    private Identifier prepareRenderTexture() {
        if (closed) {
            return blackTextureId();
        }
        ensureTexture();
        synchronized (lock) {
            if (frameReady && front != null && texture != null) {
                ByteBuffer swap = back;
                back = front;
                front = swap;
                frameReady = false;
                texture.upload(back);
                uploaded = true;
            }
        }
        return uploaded ? textureId : blackTextureId();
    }

    private void ensureTexture() {
        if (texture != null) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc == null) {
            return;
        }
        WebTexture created = new WebTexture("skydiao-web-" + textureId.getPath(), width, height);
        mc.getTextureManager().register(textureId, created);
        texture = created;
    }

    public void close() {
        synchronized (lock) {
            if (closed) {
                return;
            }
            closed = true;
            frameReady = false;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc == null) {
            return;
        }
        mc.execute(() -> {
            if (texture != null) {
                mc.getTextureManager().release(textureId);
                texture = null;
            }
            synchronized (lock) {
                if (front != null) {
                    MemoryUtil.memFree(front);
                    front = null;
                }
                if (back != null) {
                    MemoryUtil.memFree(back);
                    back = null;
                }
            }
        });
    }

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
        Identifier id = Identifier.fromNamespaceAndPath("skydiao", "web/black");
        mc.getTextureManager().register(id, new DynamicTexture(() -> "skydiao-web-black", image));
        blackTextureId = id;
        return id;
    }

    private static final class WebTexture extends AbstractTexture {

        private final int width;
        private final int height;

        private WebTexture(String label, int width, int height) {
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
