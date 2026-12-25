package pers.XiaoShadiao.skydiao.utils.web;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.lwjgl.BufferUtils;
import org.lwjgl.sdl.SDLMouse;

import java.nio.FloatBuffer;

/**
 * 透明输入界面：只转发键鼠给网页，右下角有退出按钮。
 * Esc 会转发给页面（游戏用它开菜单并释放鼠标）。
 */
public final class WebInputScreen extends Screen {

    private static final int EXIT_WIDTH = 56;
    private static final int EXIT_HEIGHT = 20;
    private static final int EXIT_MARGIN = 10;

    private final FloatBuffer relativeX = BufferUtils.createFloatBuffer(1);
    private final FloatBuffer relativeY = BufferUtils.createFloatBuffer(1);
    private boolean relative;

    public WebInputScreen() {
        super(Component.literal("Web Input"));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor guiGraphics, int mouseX, int mouseY, float partialTick) {
        int bx = exitX();
        int by = exitY();
        boolean hovered = mouseX >= bx && mouseX < bx + EXIT_WIDTH
                && mouseY >= by && mouseY < by + EXIT_HEIGHT;
        guiGraphics.fill(bx, by, bx + EXIT_WIDTH, by + EXIT_HEIGHT,
                hovered ? 0xD0603030 : 0xC0303030);
        guiGraphics.outline(bx, by, bx + EXIT_WIDTH, by + EXIT_HEIGHT, 0xFFFFFFFF);
        guiGraphics.centeredText(font, Component.literal("退出"),
                bx + EXIT_WIDTH / 2, by + (EXIT_HEIGHT - 8) / 2, 0xFFFFFFFF);
        updateRelativeInput();
    }

    private int exitX() {
        return width - EXIT_WIDTH - EXIT_MARGIN;
    }

    private int exitY() {
        return height - EXIT_HEIGHT - EXIT_MARGIN;
    }

    /**
     * 页面说进入 pointer lock 后，把窗口切成 SDL 相对鼠标模式，并每帧把累计位移转发给页面。
     * 不走 MouseHandler 的 grab，避免 MC 自己的视角跟着转。
     */
    private void updateRelativeInput() {
        boolean locked = WebInputState.isLocked();
        if (locked != relative) {
            relative = locked;
            var window = Minecraft.getInstance().getWindow();
            double cx = window.getScreenWidth() / 2.0D;
            double cy = window.getScreenHeight() / 2.0D;
            if (locked) {
                InputConstants.grabMouse(window, cx, cy);
                pollRelative(); // 丢掉进入前累计的位移
            } else {
                InputConstants.releaseMouse(window, cx, cy);
            }
        }
        if (!relative) {
            return;
        }
        float dx = pollRelative();
        float dy = relativeY.get(0);
        if (dx != 0.0F || dy != 0.0F) {
            WebInputState.moveRelative(dx, dy);
        }
    }

    private float pollRelative() {
        relativeX.clear();
        relativeY.clear();
        SDLMouse.SDL_GetRelativeMouseState(relativeX, relativeY);
        return relativeX.get(0);
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a) {

    }

    @Override
    protected void extractBlurredBackground(GuiGraphicsExtractor graphics) {

    }

    @Override
    protected void extractMenuBackground(GuiGraphicsExtractor graphics) {

    }

    @Override
    protected void extractMenuBackground(GuiGraphicsExtractor graphics, int x, int y, int width, int height) {

    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        // Esc 等按键都转发给页面；游戏用 Esc/长按 Alt 自己会释放鼠标，右下角按钮即可退出
        WebInputState.key(event.key(), event.modifiers(), true);
        return true;
    }

    @Override
    public boolean keyReleased(KeyEvent event) {
        WebInputState.key(event.key(), event.modifiers(), false);
        return true;
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        WebInputState.text(event.codepointAsString());
        return true;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubled) {
        if (isExitButton(event.x(), event.y())) {
            onClose();
            return true;
        }
        WebInputState.mouseButton(event.button(), true, event.x(), event.y(), width, height);
        return true;
    }

    private boolean isExitButton(double x, double y) {
        int bx = exitX();
        int by = exitY();
        return x >= bx && x < bx + EXIT_WIDTH && y >= by && y < by + EXIT_HEIGHT;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        WebInputState.mouseButton(event.button(), false, event.x(), event.y(), width, height);
        return true;
    }

    @Override
    public void mouseMoved(double x, double y) {
        WebInputState.mouseMove(x, y, width, height);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
        WebInputState.mouseWheel(x, y, scrollX, scrollY, width, height);
        return true;
    }

    @Override
    public void onClose() {
        if (relative) {
            var window = Minecraft.getInstance().getWindow();
            InputConstants.releaseMouse(window,
                    window.getScreenWidth() / 2.0D, window.getScreenHeight() / 2.0D);
            relative = false;
        }
        WebInputState.onScreenClosed();
        super.onClose();
    }
}
