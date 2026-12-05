package pers.XiaoShadiao.skydiao.eventbuslistener.garden;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ItemStack;
import pers.XiaoShadiao.skydiao.config.ConfigManager;
import pers.XiaoShadiao.skydiao.eventbuslistener.AbstractListener;
import pers.XiaoShadiao.skydiao.fabriccustomevent.CustomFabricEvents;
import pers.XiaoShadiao.skydiao.utils.PlayerProfileStore;
import pers.XiaoShadiao.skydiao.utils.StatusManager;
import pers.XiaoShadiao.skydiao.utils.ToolList;
import pers.XiaoShadiao.skydiao.utils.garden.GardenPlotsCache;
import pers.XiaoShadiao.skydiao.utils.screen.GardenPlotsWidget;

/**
 * 花园地皮面板入口：背包界面右侧挂载 {@link GardenPlotsWidget}，
 * 关闭 Configure Plots 菜单时缓存地皮数据，并处理 Profile ID 切换与落盘。
 */
public class GardenPlotsListener extends AbstractListener {

    private static final String CONFIGURE_PLOTS_TITLE = "Configure Plots";

    @Override
    public String getListenerName() {
        return "GardenPlots";
    }

    @Override
    public void registerListeners() {
        ScreenEvents.AFTER_INIT.register(this::onScreenInit);
        CustomFabricEvents.ON_RENDER_ITEM.register(this::renderPestBackground);
        ClientReceiveMessageEvents.GAME.register(this::onMessage);
        ClientReceiveMessageEvents.GAME_CANCELED.register(this::onMessage);
        ClientTickEvents.END_CLIENT_TICK.register(client -> GardenPlotsCache.INSTANCE.flushIfDirty());
    }

    private void onScreenInit(Minecraft client, Screen screen, int scaledWidth, int scaledHeight) {
        if (screen instanceof InventoryScreen inventory) {
            if (!ConfigManager.gardenPlots.getValue()
                    || !StatusManager.get().isInSkyblock()
                    || !"garden".equals(StatusManager.get().getMode())) {
                return;
            }
            // 从图标选择页返回会再次触发 AFTER_INIT，先移除旧面板避免重复。
            Screens.getWidgets(screen).removeIf(widget -> widget instanceof GardenPlotsWidget);
            GardenPlotsWidget widget = new GardenPlotsWidget(inventory);
            Screens.getWidgets(screen).add(widget);
            ScreenEvents.remove(screen).register(_ -> GardenPlotsWidget.deactivate(widget));
            return;
        }

        if (!(screen instanceof ContainerScreen container)) {
            return;
        }
        String title = ToolList.getInstance().deleteColorCode(screen.getTitle().getString()).trim();
        if (!CONFIGURE_PLOTS_TITLE.equals(title)) {
            return;
        }
        ChestMenu menu = container.getMenu();
        ScreenEvents.remove(screen).register(_ -> GardenPlotsCache.INSTANCE.captureConfigurePlots(menu));
    }

    /** 地皮有害虫时，在物品渲染前铺一层红色背景（与稀有度染色相同的半透明 fill 风格）。 */
    private void renderPestBackground(GuiGraphicsExtractor graphics, ItemStack stack, int x, int y) {
        if (GardenPlotsWidget.active() == null || !GardenPlotsWidget.isRenderingPestItem(x, y)) {
            return;
        }
        graphics.fill(x, y, x + 16, y + 16, GardenPlotsWidget.PEST_BACKGROUND);
    }

    private void onMessage(Component message, boolean overlay) {
        if (overlay) {
            return;
        }
        String text = ToolList.getInstance().deleteColorCode(message.getString());
        String profileId = PlayerProfileStore.parseProfileId(text);
        if (profileId != null) {
            GardenPlotsCache.INSTANCE.setProfileId(profileId);
        }
    }
}
