package pers.XiaoShadiao.skydiao.utils.screen;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.util.Util;
import pers.XiaoShadiao.skydiao.config.ConfigManager;

/**
 * 全局记录并恢复鼠标位置。
 *
 * <p>很多界面关闭时会被另一个界面直接替换（例如服务端先关旧容器再打开新容器），
 * 原版在这段过程中会把鼠标吸到窗口中心。这里在任意界面关闭前记录鼠标位置，
 * 新界面弹出时放回原处；如果无界面状态超过 1 秒，则丢弃记录。
 */
public final class ScreenCursorRestorer {

    private static final long NULL_SCREEN_TIMEOUT_MS = 1000L;

    private static double cursorX = Double.NaN;
    private static double cursorY = Double.NaN;
    /** 最近一次进入“无界面”状态的时间，-1 表示没有记录中的空窗期。 */
    private static long nullSince = -1L;

    private ScreenCursorRestorer() {
    }

    /** 界面关闭/替换前调用：记录当前鼠标位置（窗口像素）。 */
    public static void record(Minecraft minecraft) {
        if (!ConfigManager.restoreScreenCursor.getValue()) {
            clear();
            return;
        }
        cursorX = minecraft.mouseHandler.xpos();
        cursorY = minecraft.mouseHandler.ypos();
    }

    /** setScreen 完成后调用：有新界面弹出时把鼠标放回记录的位置。 */
    public static void afterScreenChange(Minecraft minecraft, boolean hadScreen, Screen screen) {
        if (!ConfigManager.restoreScreenCursor.getValue()) {
            clear();
            nullSince = -1L;
            return;
        }
        if (screen == null) {
            if (hadScreen || nullSince < 0L) {
                nullSince = Util.getMillis();
            }
            return;
        }
        if (!hadScreen && Util.getMillis() - nullSince > NULL_SCREEN_TIMEOUT_MS) {
            // 无界面超过 1 秒，记录作废，下次界面弹出不再恢复。
            clear();
            nullSince = -1L;
            return;
        }
        nullSince = -1L;
        if (Double.isNaN(cursorX)) {
            return;
        }
        double x = cursorX;
        double y = cursorY;
        clear();
        // 窗口未激活（如切到其他程序）时不移动鼠标，避免抢焦点或把光标拽回游戏窗口。
        if (!minecraft.isWindowActive()) {
            return;
        }
        InputConstants.releaseMouse(minecraft.getWindow(), x, y);
        minecraft.mouseHandler.resyncMousePosition();
    }

    private static void clear() {
        cursorX = Double.NaN;
        cursorY = Double.NaN;
    }
}
