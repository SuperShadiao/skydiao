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
    private long escapeHeldSince;

    public WebInputScreen() {
        super(Component.literal("Web Input"));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor guiGraphics, int mouseX, int mouseY, float partialTick) {
        updateRelativeInput();
        if (relative) {
            // 鼠标被页面锁住时不画退出按钮：玩游戏期间的所有点击都属于页面，避免误触退出
            drawHint(guiGraphics);
            return;
        }
        drawExitButton(guiGraphics, mouseX, mouseY);
    }

    private void drawExitButton(GuiGraphicsExtractor guiGraphics, double pointerX, double pointerY) {
        int bx = exitX();
        int by = exitY();
        boolean hovered = pointerX >= bx && pointerX < bx + EXIT_WIDTH
                && pointerY >= by && pointerY < by + EXIT_HEIGHT;
        guiGraphics.fill(bx, by, bx + EXIT_WIDTH, by + EXIT_HEIGHT,
                hovered ? 0xD0603030 : 0xC0303030);
        guiGraphics.outline(bx, by, bx + EXIT_WIDTH, by + EXIT_HEIGHT, 0xFFFFFFFF);
        guiGraphics.centeredText(font, Component.literal("退出"),
                bx + EXIT_WIDTH / 2, by + (EXIT_HEIGHT - 8) / 2, 0xFFFFFFFF);
    }

    private void drawHint(GuiGraphicsExtractor guiGraphics) {
        guiGraphics.centeredText(font, Component.literal("长按ESC呼出鼠标"),
                width / 2, height - 26, 0xFFFFFFFF);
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
        updateEscapeHold();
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

    /**
     * 鼠标被隐藏时，长按 Esc 半秒强制退出页面的 pointer lock，把系统鼠标放出来。
     */
    private void updateEscapeHold() {
        if (escapeHeldSince == 0L || !relative) {
            return;
        }
        if (System.currentTimeMillis() - escapeHeldSince >= 500L) {
            escapeHeldSince = 0L;
            WebInputState.exitPointerLock();
        }
    }

    private float pollRelative() {        relativeX.clear();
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
        // Esc 等按键都转发给页面；长按 Esc 由 updateEscapeHold 强制放出鼠标
        if (event.key() == InputConstants.KEY_ESCAPE && escapeHeldSince == 0L) {
            escapeHeldSince = System.currentTimeMillis();
        }
        WebInputState.key(event.key(), event.modifiers(), true);
        return true;
    }

    @Override
    public boolean keyReleased(KeyEvent event) {
        if (event.key() == InputConstants.KEY_ESCAPE) {
            escapeHeldSince = 0L;
        }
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
        // 鼠标被页面锁住时所有点击都属于页面，不能触发退出按钮
        if (!relative && isExitButton(event.x(), event.y())) {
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
        // 关闭输入界面时让页面一并退出 pointer lock，否则下次打开会立刻又被锁住
        WebInputState.exitPointerLock();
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
