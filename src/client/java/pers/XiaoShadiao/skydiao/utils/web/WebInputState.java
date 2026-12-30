package pers.XiaoShadiao.skydiao.utils.web;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import pers.XiaoShadiao.skydiao.utils.ToolList;

/**
 * 网页输入开关与事件转发。
 * /skydiao switchwebinput 切换；打开时用一个透明 Screen 接管键鼠。
 */
public final class WebInputState {

    private static final int VIEW_WIDTH = 1280;
    private static final int VIEW_HEIGHT = 720;

    private static volatile boolean active;
    private static volatile CefBrowser browser;

    private WebInputState() {
    }

    public static boolean isActive() {
        return active;
    }

    public static void setBrowser(CefBrowser value) {
        browser = value;
    }

    public static void toggle() {
        ToolList.mc.schedule(() -> {
            if (active) {
                active = false;
                if (ToolList.mc.gui.screen() instanceof WebInputScreen) {
                    ToolList.mc.gui.setScreen(null);
                }
            } else {
                active = true;
                ToolList.mc.gui.setScreen(new WebInputScreen());
            }
        });
    }

    static void onScreenClosed() {
        active = false;
    }

    static void key(int glfwKey, int modifiers, boolean down) {
        CefBrowser current = browser;
        if (active && current != null) {
            current.key(glfwKey, modifiers, down);
        }
    }

    static void text(String value) {
        CefBrowser current = browser;
        if (active && current != null) {
            current.text(value);
        }
    }

    static void mouseMove(double x, double y, int width, int height) {
        CefBrowser current = browser;
        if (!active || current == null) {
            return;
        }
        if (current.isPointerLocked()) {
            // 锁定期间由 WebInputScreen 轮询 SDL 相对位移，这里不处理绝对坐标
            return;
        }
        float[] uv = project(x, y, width, height);
        if (uv != null) {
            current.mouseMove((int) (uv[0] * VIEW_WIDTH), (int) (uv[1] * VIEW_HEIGHT));
        }
    }

    /**
     * pointer lock 期间把 SDL 的相对位移转给页面。
     */
    static void moveRelative(double dx, double dy) {
        CefBrowser current = browser;
        if (active && current != null && current.isPointerLocked()) {
            current.moveRelative(dx, dy);
        }
    }

    static boolean isLocked() {
        CefBrowser current = browser;
        return active && current != null && current.isPointerLocked();
    }

    /**
     * 让页面退出 pointer lock（长按 Esc、关闭输入界面时用），系统鼠标随之恢复。
     */
    static void exitPointerLock() {
        CefBrowser current = browser;
        if (current != null && current.isPointerLocked()) {
            current.exitPointerLock();
        }
    }

    static void mouseButton(int button, boolean down, double x, double y, int width, int height) {
        CefBrowser current = browser;
        if (!active || current == null) {
            return;
        }
        boolean locked = current.isPointerLocked();
        float[] uv = locked ? new float[] { 0.5F, 0.5F } : project(x, y, width, height);
        if (uv != null) {
            // MC 的鼠标键是 1=左 2=中 3=右，native 侧按 0=左 1=右 2=中 处理
            int cefButton = switch (button) {
                case InputConstants.MOUSE_BUTTON_RIGHT -> 1;
                case InputConstants.MOUSE_BUTTON_MIDDLE -> 2;
                default -> 0;
            };
            current.mouseButton((int) (uv[0] * VIEW_WIDTH), (int) (uv[1] * VIEW_HEIGHT),
                    cefButton, down);
        }
    }

    static void mouseWheel(double x, double y, double deltaX, double deltaY,
                           int width, int height) {
        CefBrowser current = browser;
        if (!active || current == null) {
            return;
        }
        float[] uv = project(x, y, width, height);
        if (uv != null) {
            current.mouseWheel((int) (uv[0] * VIEW_WIDTH), (int) (uv[1] * VIEW_HEIGHT),
                    (int) (deltaX * 100), (int) (deltaY * 100));
        }
    }

    /**
     * 把 GUI 鼠标坐标投影到世界屏幕；不在屏幕内返回 null。
     */
    private static float[] project(double x, double y, int width, int height) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null) {
            return null;
        }
        return WebScreenProjector.project(mc.gameRenderer.mainCamera(), x, y, width, height);
    }
}
