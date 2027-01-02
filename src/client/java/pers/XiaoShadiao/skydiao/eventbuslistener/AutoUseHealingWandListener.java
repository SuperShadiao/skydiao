package pers.XiaoShadiao.skydiao.eventbuslistener;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLevelEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import pers.XiaoShadiao.skydiao.config.ConfigManager;
import pers.XiaoShadiao.skydiao.utils.ToolList;
import pers.XiaoShadiao.skydiao.utils.statusbar.StatusBarTracker;

public class AutoUseHealingWandListener extends AbstractListener {

    private static final int VITALITY_COST = 25;

    private enum HealingWand {
        WAND_OF_ATONEMENT(120),
        WAND_OF_RESTORATION(120),
        WAND_OF_MENDING(100),
        WAND_OF_HEALING(100);

        final int durationTicks;

        HealingWand(int durationTicks) {
            this.durationTicks = durationTicks;
        }
    }

    private int cooldownTick = 0;

    @Override
    public String getListenerName() {
        return "AutoUseHealingWandListener";
    }

    @Override
    public void registerListeners() {
        ClientTickEvents.START_CLIENT_TICK.register(this::onStartClientTick);
        ClientLevelEvents.AFTER_CLIENT_LEVEL_CHANGE.register(this::onUnload);
    }

    private void onUnload(Minecraft mc, ClientLevel level) {
        cooldownTick = 0;
    }

    private void onStartClientTick(Minecraft mc) {
        if (cooldownTick > 0) {
            cooldownTick--;
            return;
        }

        if (!ConfigManager.autoUseHealingWand.getValue()) {
            return;
        }
        if (mc.player == null || mc.level == null || mc.player.isDeadOrDying() || mc.player.getHealth() <= 0) {
            return;
        }
        if (!ToolList.isInSkyblock() && !ToolList.getInstance().isDevEnvironment()) {
            return;
        }
        if (mc.gui.screen() != null || mc.gui.overlay() != null) {
            return;
        }

        int threshold = Mth.clamp(ConfigManager.autoUseHealingWandHealthThreshold.getValue(), 1, 100);
        if (threshold < 100) {
            float maxHealth = mc.player.getMaxHealth();
            if (maxHealth <= 0 || (mc.player.getHealth() / maxHealth) * 100.0 > threshold) {
                return;
            }
        }

        if (ConfigManager.statusBars.getValue()
                && StatusBarTracker.hasVitalityData()
                && StatusBarTracker.getVitality().value() < VITALITY_COST) {
            return;
        }

        HealingWand wand = findBestHealingWand(mc.player);
        if (wand != null && autoUseItemListener.tryStartUseItem(wand.name())) {
            cooldownTick = wand.durationTicks;
        }
    }

    private HealingWand findBestHealingWand(Player player) {
        HealingWand best = null;
        for (int i = 0; i < 9; i++) {
            String id = ToolList.getInstance().tryGetSkyblockItemId(player.getInventory().getItem(i));
            for (HealingWand candidate : HealingWand.values()) {
                if (candidate.name().equals(id) && (best == null || candidate.ordinal() < best.ordinal())) {
                    best = candidate;
                    break;
                }
            }
        }
        return best;
    }

}
