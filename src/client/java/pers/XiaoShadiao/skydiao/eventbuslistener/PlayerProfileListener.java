package pers.XiaoShadiao.skydiao.eventbuslistener;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.network.chat.Component;
import pers.XiaoShadiao.skydiao.utils.PlayerProfileStore;
import pers.XiaoShadiao.skydiao.utils.ToolList;

/**
 * 全局身份监听器：每 tick 同步玩家 UUID，并从聊天栏读取 {@code Profile ID: <uuid>}。
 *
 * <p>需要跟随身份切换的缓存通过 {@link PlayerProfileStore#register} 注册，
 * 不再各自解析聊天消息或保存身份状态。
 */
public class PlayerProfileListener extends AbstractListener {

    @Override
    public String getListenerName() {
        return "PlayerProfile";
    }

    @Override
    public void registerListeners() {
        ClientTickEvents.END_CLIENT_TICK.register(client -> PlayerProfileStore.syncPlayer());
        ClientReceiveMessageEvents.GAME.register(this::onMessage);
        ClientReceiveMessageEvents.GAME_CANCELED.register(this::onMessage);
    }

    private void onMessage(Component message, boolean overlay) {
        if (overlay) {
            return;
        }
        String text = ToolList.getInstance().deleteColorCode(message.getString());
        String profileId = PlayerProfileStore.parseProfileId(text);
        if (profileId != null) {
            PlayerProfileStore.setProfileId(profileId);
        }
    }
}
