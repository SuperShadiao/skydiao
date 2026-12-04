package pers.XiaoShadiao.skydiao.eventbuslistener;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import pers.XiaoShadiao.skydiao.hud.XSDHUD;
import pers.XiaoShadiao.skydiao.keybinds.KeyBindsManager;
import pers.XiaoShadiao.skydiao.utils.ToolList;

/**
 * 通用快捷传送：
 * 其他功能通过 addPendingCommand 注册一条待执行的传送命令，
 * 屏幕提示按下快捷键传送到对应位置，按下后自动发送该命令。
 */
public class FastWarpListener extends AbstractListener {

    /** 待执行命令的保留时间，超时后按快捷键不会再触发。 */
    private static final long PENDING_COMMAND_TIMEOUT_MS = 12_000L;
    private static final long TITLE_DISPLAY_MS = 3000L;

    private String pendingCommand;
    private String pendingDisplayName;
    private long pendingExpireAt;

    @Override
    public String getListenerName() {
        return "FastWarpListener";
    }

    @Override
    public void registerListeners() {
        ClientTickEvents.END_CLIENT_TICK.register(this::onTick);
    }

    /**
     * 注册一条待执行的传送命令，并提示玩家按下快捷键。
     *
     * @param command     要执行的命令，可以带或不带前导 "/"
     * @param displayName 提示中显示的目的地名称
     */
    public void addPendingCommand(String command, String displayName) {
        if (command == null || command.isBlank()) {
            return;
        }
        pendingCommand = command.startsWith("/") ? command : "/" + command;
        pendingDisplayName = displayName == null || displayName.isBlank() ? pendingCommand : displayName;
        pendingExpireAt = System.currentTimeMillis() + PENDING_COMMAND_TIMEOUT_MS;

        String keyName = KeyBindsManager.fastWarp.getTranslatedKeyMessage().getString();
        XSDHUD.bigTitle.updateTitleMsg("§a按下§e" + keyName + "§a传送到§b" + pendingDisplayName, TITLE_DISPLAY_MS);
    }

    /**
     * 取消当前待执行的传送命令，例如提示条件已经不成立时。
     */
    public void clearPendingCommand() {
        pendingCommand = null;
        pendingDisplayName = null;
    }

    private void onTick(Minecraft client) {
        if (pendingCommand != null && System.currentTimeMillis() > pendingExpireAt) {
            pendingCommand = null;
            pendingDisplayName = null;
        }

        while (KeyBindsManager.fastWarp.consumeClick()) {
            if (pendingCommand == null || client.gui.screen() != null) {
                continue;
            }
            String command = pendingCommand;
            pendingCommand = null;
            pendingDisplayName = null;
            ToolList.sendChatMessage(command);
        }
    }
}
