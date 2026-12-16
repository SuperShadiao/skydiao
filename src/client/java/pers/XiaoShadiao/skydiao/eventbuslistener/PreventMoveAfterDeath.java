package pers.XiaoShadiao.skydiao.eventbuslistener;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import pers.XiaoShadiao.skydiao.config.ConfigManager;
import pers.XiaoShadiao.skydiao.fabriccustomevent.CustomFabricEvents;
import pers.XiaoShadiao.skydiao.utils.ToolList;

public class PreventMoveAfterDeath extends AbstractListener {

    private int preventMoveTick = 0;

    @Override
    public String getListenerName() {
        return "PreventMoveAfterDeath";
    }

    @Override
    public void registerListeners() {
        ClientReceiveMessageEvents.GAME.register(this::onChat);
        CustomFabricEvents.KEYBOARD_PRESS.register(this::onKeyPress);
        ClientTickEvents.START_CLIENT_TICK.register(this::onTick);
    }

    private void onTick(Minecraft mc) {
        if(preventMoveTick > 0) {
            preventMoveTick--;
        }
    }

    private boolean onKeyPress(long handle, CustomFabricEvents.KeyboardAction keyboardAction, KeyEvent keyEvent) {
        if(mc.gui.screen() == null && preventMoveTick > 0) {
            return
//                    mc.options.keyLeft.matches(keyEvent) ||
//                    mc.options.keyRight.matches(keyEvent) ||
//                    mc.options.keyUp.matches(keyEvent) ||
                    mc.options.keyDown.matches(keyEvent);
        }
        return false;
    }

    private void onChat(Component component, boolean b) {
        if(!ConfigManager.preventMoveAfterDeath.getValue()) {
            return;
        }

        String message = ToolList.getInstance().deleteColorCode(component.getString());

        if (!message.trim().startsWith("☠ You ")) {
            return;
        }

        preventMoveTick = 100;

//        mc.options.keyLeft.setDown(false);
//        mc.options.keyRight.setDown(false);
//        mc.options.keyUp.setDown(false);
        mc.options.keyDown.setDown(false);
    }

}
