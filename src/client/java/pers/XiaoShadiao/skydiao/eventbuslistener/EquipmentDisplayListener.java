package pers.XiaoShadiao.skydiao.eventbuslistener;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import pers.XiaoShadiao.skydiao.config.ConfigManager;
import pers.XiaoShadiao.skydiao.utils.ToolList;
import pers.XiaoShadiao.skydiao.utils.equipment.EquipmentCache;
import pers.XiaoShadiao.skydiao.utils.screen.EquipmentSlotWidget;

/**
 * 在背包界面盔甲栏左侧显示 4 个装备槽，并持续缓存玩家在 {@code /stats} /
 * {@code /equipment} 界面里看到的装备。
 */
public class EquipmentDisplayListener extends AbstractListener {

    private boolean collecting;

    @Override
    public String getListenerName() {
        return "EquipmentDisplay";
    }

    @Override
    public void registerListeners() {
        ScreenEvents.AFTER_INIT.register(this::onScreenInit);
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (!ConfigManager.equipmentDisplay.getValue() || !ToolList.isInSkyblock()) {
                if (collecting) {
                    EquipmentCache.INSTANCE.resetScreen();
                    collecting = false;
                }
                return;
            }
            collecting = true;
            EquipmentCache.INSTANCE.captureCurrentScreen();
        });
    }

    private void onScreenInit(Minecraft client, Screen screen, int scaledWidth, int scaledHeight) {
        if (!ConfigManager.equipmentDisplay.getValue() || !ToolList.isInSkyblock()) {
            return;
        }
        if (!(screen instanceof InventoryScreen inventory)) {
            return;
        }
        for (int i = 0; i < EquipmentCache.SLOT_COUNT; i++) {
            Screens.getWidgets(screen).add(new EquipmentSlotWidget(inventory, i));
        }
    }
}
