package pers.XiaoShadiao.skydiao.eventbuslistener;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import pers.XiaoShadiao.skydiao.config.ConfigManager;
import pers.XiaoShadiao.skydiao.fabriccustomevent.CustomFabricEvents;
import pers.XiaoShadiao.skydiao.screen.ContainerStoragePreviewScreen;
import pers.XiaoShadiao.skydiao.utils.ToolList;
import pers.XiaoShadiao.skydiao.utils.storage.ContainerStorageCache;

/**
 * 持续捕获当前打开的末影箱/背包内容，并定期落盘。
 *
 * <p>同时把 Hypixel 的 Storage/Ender Chest/Backpack 容器界面替换成存储预览界面，
 * 参考 Firmament 的 StorageOverlay。
 */
public class ContainerStoragePreviewListener extends AbstractListener {

    private boolean collecting;

    @Override
    public String getListenerName() {
        return "ContainerStoragePreview";
    }

    @Override
    public void registerListeners() {
        CustomFabricEvents.REPLACE_SCREEN.register(this::replaceScreen);
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (!ConfigManager.betterStorage.getValue()) {
                if (collecting) {
                    // 关闭时保存节流窗口内尚未落盘的改动。
                    ContainerStorageCache.INSTANCE.flushBeforeProfileChange();
                    collecting = false;
                }
                return;
            }
            collecting = true;
            ContainerStorageCache.INSTANCE.captureCurrentScreen();
            ContainerStorageCache.INSTANCE.flushIfDirty();
        });
    }

    /** 把 Hypixel 自带的存储容器替换成预览界面，但保留真实菜单以支持直接操作物品。 */
    private Screen replaceScreen(Screen screen) {
        if (!ConfigManager.betterStorage.getValue()) {
            return null;
        }
        if (!(screen instanceof ContainerScreen container) || ToolList.mc.player == null) {
            return null;
        }
        String title = ToolList.getInstance().deleteColorCode(container.getTitle().getString()).trim();
        if (!ContainerStorageCache.isStorageOverview(title) && ContainerStorageCache.parsePage(title) == null) {
            return null;
        }
        return new ContainerStoragePreviewScreen(container.getMenu(), container.getTitle());
    }
}
