package pers.XiaoShadiao.skydiao.eventbuslistener;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import pers.XiaoShadiao.skydiao.keybinds.KeyBindsManager;
import pers.XiaoShadiao.skydiao.utils.ToolList;

public class AutoFusionListener extends AbstractListener {

    private int tickToPress = 0;
    private boolean enabled = false;

    @Override
    public String getListenerName() {
        return "AutoFusionListener";
    }

    @Override
    public void registerListeners() {
        ClientTickEvents.START_CLIENT_TICK.register(this::onStartClientTick);
        ScreenEvents.AFTER_INIT.register(this::onAfterInit);
    }

    private void onAfterInit(Minecraft minecraft, Screen screen, int i, int i1) {
        ContainerScreen containerScreen = isFusionBox();
        if (containerScreen != null) {
            ScreenEvents.afterExtract(containerScreen).register(this::afterScreenRender);
            ScreenKeyboardEvents.beforeKeyPress(containerScreen).register(this::onBeforeKeyPress);
        }
    }

    private void onBeforeKeyPress(Screen screen, KeyEvent keyEvent) {
        if(KeyBindsManager.autoFusion.matches(keyEvent)) {
            enabled = !enabled;
        }
    }

    private void afterScreenRender(Screen screen, GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a) {
        ContainerScreen containerScreen = isFusionBox();
        if (containerScreen != null) {
            Slot slot1 = containerScreen.getMenu().slots.get(47);
            String hoverName = ToolList.getInstance().deleteColorCode(slot1.getItem().getHoverName().getString());
            if ("Repeat Previous Fusion".equals(hoverName)) {
                graphics.centeredText(mc.font, !enabled ? "§a按下§6" + KeyBindsManager.autoFusion.getTranslatedKeyMessage().getString() + "§a开始自动融合Shard" : "§e按下§6" + KeyBindsManager.autoFusion.getTranslatedKeyMessage().getString() + "§e停止自动融合Shard", screen.width / 2, screen.height / 2 + 15, 0xFFFFFFFF);
            }
        }
    }

    private void onStartClientTick(Minecraft mc) {

        if(!enabled || mc.player == null || mc.gameMode == null) {
            return;
        }

        int slot = -999;
        int containerId = -999;

        if(mc.gui.screen() instanceof ContainerScreen containerScreen) {
            ChestMenu menu = containerScreen.getMenu();
            containerId = menu.containerId;
            if(isFusionBox() == containerScreen) {
                Slot slot1 = menu.slots.get(47);
                String hoverName = ToolList.getInstance().deleteColorCode(slot1.getItem().getHoverName().getString());
                if("Repeat Previous Fusion".equals(hoverName)) {
                    slot = slot1.index;
                }
            } else if("Confirm Fusion".equals(containerScreen.getTitle().getString())) {
                Slot slot1 = menu.slots.get(33);
                String hoverName = ToolList.getInstance().deleteColorCode(slot1.getItem().getHoverName().getString());
                if("Fusion".equals(hoverName)) {
                    slot = slot1.index;
                }
            }
        } else enabled = false;

        if(slot == -999 || containerId == -999) {
            tickToPress = 0;
        } else {
            if(tickToPress <= 10) {
                tickToPress++;
            } else {
                tickToPress = 0;
                mc.gameMode.handleContainerInput(containerId, slot, 0, ContainerInput.PICKUP, mc.player);
            }
        }

    }

    private ContainerScreen isFusionBox() {
        return mc.gui.screen() instanceof ContainerScreen containerScreen && containerScreen.getTitle().getString().endsWith("Fusion Box") ? containerScreen : null;
    }

}
