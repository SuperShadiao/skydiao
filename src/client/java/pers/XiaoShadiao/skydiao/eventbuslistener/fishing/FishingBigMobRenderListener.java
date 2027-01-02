package pers.XiaoShadiao.skydiao.eventbuslistener.fishing;

import it.unimi.dsi.fastutil.ints.IntIterator;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.ints.IntSet;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLevelEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Util;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import pers.XiaoShadiao.skydiao.config.ConfigManager;
import pers.XiaoShadiao.skydiao.eventbuslistener.E2AMappingListener;
import pers.XiaoShadiao.skydiao.hud.XSDHUD;
import pers.XiaoShadiao.skydiao.utils.renderutils.CustomRenderPipeline;
import pers.XiaoShadiao.skydiao.utils.renderutils.RenderUtils;

import java.util.ArrayList;
import java.util.List;

public class FishingBigMobRenderListener extends AbstractFishingListener {

    private final IntSet bigMobEntities = new IntOpenHashSet();

    public static final List<String> legendaryFishes = List.of(
            "Water Hydra", "Alligator", "Puddle Jumper", "The Loch Emperor", "Silkbreeze", "Fiery Scuttler", "Yeti", "Nutcracker", "Reindrake", "Phantom Fisher", "Grim Reaper", "Great White Shark", "Blue Ringed Octopus", "Abyssal Miner"
    );

    public static final List<String> mythicFishes = List.of(
            "Titanoboa", "Frog Prince", "Nessie", "Giant Isopod", "Thunder", "Lord Jawbus", "Ragnarok", "Wiki Tiki", "Plhlegblast"
    );

    public IntSet getBigMobEntities() {
        return bigMobEntities;
    }

    public static final List<String> allBigFishes = Util.make(() -> {
        ArrayList<String> list = new ArrayList<>();
        list.addAll(legendaryFishes);
        list.addAll(mythicFishes);
        return list;
    });

    @Override
    public String getListenerName() {
        return "FishingBigMobRenderListener";
    }

    @Override
    public void registerListeners() {
        ClientLevelEvents.AFTER_CLIENT_LEVEL_CHANGE.register((client, level) -> bigMobEntities.clear());
        ClientTickEvents.START_CLIENT_TICK.register(this::onStartTick);
        LevelRenderEvents.END_MAIN.register(this::onLastRender);
    }

    private void onLastRender(LevelRenderContext context) {
        if(!ConfigManager.fishingBigFishRender.getValue() || bigMobEntities.isEmpty() || mc.level == null || mc.player == null) return;

        RenderUtils.WorldRender wr1 = RenderUtils.createWorldRenderInstance(context, CustomRenderPipeline.THROUGH_WALLS_LINE);

        IntIterator it = bigMobEntities.intIterator();
        while (it.hasNext()) {
            int id = it.nextInt();
            Entity entity = mc.level.getEntity(id);
            if(entity != null) {
                RenderUtils.renderTrace(wr1, entity, 1, 0, 0, 1);
                RenderUtils.renderESP(wr1, entity, 1, 0, 0, 1, false);
            }
        }

        wr1.finishDraw();
    }

    private void onStartTick(Minecraft mc) {
        boolean render = ConfigManager.fishingBigFishRender.getValue();
        // 自动钓鱼仅在按时机使用 Flay 时需要附近的肥鱼列表。
        if (mc.level == null || mc.player == null || (!render && !needsFlayTargets())) {
            bigMobEntities.clear();
            return;
        }

        for (Entity entity : mc.level.entitiesForRendering()) {
            if(isBigMob(entity)) {
                if (!bigMobEntities.contains(entity.getId())) {
                    if(render) {
                        String value = ConfigManager.fishingBigFishTip.getValue().trim();
                        if (!value.isEmpty())
                            XSDHUD.bigTitle.updateTitleMsg(value.replace("&", "§"), 3000, SoundEvents.ANVIL_USE);
                    }
                    bigMobEntities.add(entity.getId());
                }
            }
        }
        bigMobEntities.removeIf(e -> mc.level.getEntity(e) == null);
    }

    private boolean needsFlayTargets() {
        return ConfigManager.autoFish.getValue()
                && ConfigManager.autoFishAutoFlay.getValue()
                && ConfigManager.autoFishAutoFlayTimingMode.getValue()
                && !(ConfigManager.autoFishAutoFlayTimingAlwaysEnableInIsle.getValue() && isInIsle())
                && (ConfigManager.autoFishAutoFlayTimingUseIfBigFishNearby.getValue()
                    || (ConfigManager.autoFishAutoFlayTimingDisableInParty.getValue()
                        && ConfigManager.autoFishAutoFlayTimingDisableInPartyIfBigFishNearby.getValue()));
    }

    public boolean isBigMob(int entityId) {
        if(mc.level == null) return false;
        return isBigMob(mc.level.getEntity(entityId));
    }

    public boolean isBigMob(Entity entity) {
        if(entity instanceof LivingEntity livingEntity) {
            E2AMappingListener.MobInfo mobInfo = e2AMappingListener.getMobInfo(livingEntity);
            if(mobInfo != null) {
                String name = mobInfo.armorStand.getName().getString();
//                if(isInWaterFishingArea()) {
//                    if (name.contains("/") && (name.contains("M❤") || name.contains("k❤"))) {
//                        return true;
//                    }
//                } else if(isInLavaFishingArea()) {
//                    if (livingEntity.getMaxHealth() >= 10_000_000 && livingEntity.getMaxHealth() <= 500_000_000 && !(livingEntity instanceof RemotePlayer)) {
//                        return true;
//                    }
//                }
                return allBigFishes.stream().anyMatch(name::contains);
            }
        }
        return false;
    }

}
