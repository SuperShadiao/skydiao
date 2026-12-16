package pers.XiaoShadiao.skydiao.eventbuslistener;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.wolf.Wolf;
import pers.XiaoShadiao.skydiao.config.ConfigManager;
import pers.XiaoShadiao.skydiao.utils.ToolList;
import pers.XiaoShadiao.skydiao.utils.renderutils.CustomRenderPipeline;
import pers.XiaoShadiao.skydiao.utils.renderutils.RenderUtils;

import java.util.HashSet;
import java.util.Set;

public class WolfSlayerSolverListener extends AbstractListener {

    private final Set<Wolf> realBossEntities = new HashSet<>();
    private final Set<Wolf> guessAvaterBossEntities = new HashSet<>();
    private final Set<Wolf> avaterBossEntities = new HashSet<>();

    @Override
    public String getListenerName() {
        return "WolfSlayerSolverListener";
    }

    @Override
    public void registerListeners() {
        ClientTickEvents.START_CLIENT_TICK.register(this::onTick);
        LevelRenderEvents.END_MAIN.register(this::onLastRender);
    }

    private void onLastRender(LevelRenderContext context) {
        if(mc.player == null || mc.level == null || !ConfigManager.wolfSlayerSolver.getValue()) return;

        RenderUtils.WorldRender wrLine = RenderUtils.createWorldRenderInstance(context, CustomRenderPipeline.THROUGH_WALLS_LINE);
        RenderUtils.WorldRender wrFill = RenderUtils.createWorldRenderInstance(context, CustomRenderPipeline.THROUGH_WALLS_FILL);

        for (Wolf entity : guessAvaterBossEntities) {
            RenderUtils.renderESP(wrFill, entity, 0f, 1f, 1f, 1, true);
            RenderUtils.renderESP(wrLine, entity, 0f, 1f, 1f, 1, false);
            // RenderUtils.renderTrace(wrLine, entity, 0f, 1f, 1f, 1);
            slayerBossESPListener.addIgnoreEntity(entity);
        }

        wrFill.finishDraw();
        wrLine.finishDraw();
    }

    private void onTick(Minecraft mc) {
        if(mc.player == null || mc.level == null || !ConfigManager.wolfSlayerSolver.getValue()) return;

        guessAvaterBossEntities.removeIf(wolf -> {
            if(wolf.isInvisible()) {
                avaterBossEntities.add(wolf);
                return true;
            }
            return !ToolList.getInstance().isEntityOnWorld(wolf);
        });
        avaterBossEntities.removeIf(wolf -> {
            for (Wolf realBossEntity : realBossEntities) {
                if(realBossEntity != null && realBossEntity.distanceTo(wolf) < 1) {
                    guessAvaterBossEntities.add(wolf);
                    return true;
                }
            }
            return !ToolList.getInstance().isEntityOnWorld(wolf);
        });

        for (Entity entity : mc.level.entitiesForRendering()) {
            if(entity instanceof Wolf wolf) {
                E2AMappingListener.MobInfo mobInfo = e2AMappingListener.getMobInfo(wolf);
                if(mobInfo == null) continue;
                if(mobInfo.armorStandForBossType == null) continue;
                if(mobInfo.armorStand == null) continue;
                String string = mobInfo.armorStandForBossType.getName().getString();
                if(string.endsWith("SLAYER BOSS")) {
                    if(wolf.isInvisible()) {
                        avaterBossEntities.add(wolf);
                    } else if(mobInfo.armorStand.getName().getString().contains("Packmaster Soul")) {
                        realBossEntities.add(wolf);
                        guessAvaterBossEntities.removeIf(entity2 -> {
                            if(wolf.distanceTo(entity2) < 5) {
                                avaterBossEntities.add(entity2);
                                return true;
                            }
                            return false;
                        });
                        guessAvaterBossEntities.add(wolf);
                    }
                }
            }
        }

        realBossEntities.removeIf(realBossEntity -> !ToolList.getInstance().isEntityOnWorld(realBossEntity));
        avaterBossEntities.forEach(slayerBossESPListener::addIgnoreEntity);
    }

}
