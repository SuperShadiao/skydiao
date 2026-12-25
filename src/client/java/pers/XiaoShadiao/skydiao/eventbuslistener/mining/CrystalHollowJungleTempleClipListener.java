package pers.XiaoShadiao.skydiao.eventbuslistener.mining;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLevelEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.phys.Vec3;
import pers.XiaoShadiao.skydiao.config.ConfigManager;
import pers.XiaoShadiao.skydiao.utils.ToolList;
import pers.XiaoShadiao.skydiao.utils.renderutils.CustomRenderPipeline;
import pers.XiaoShadiao.skydiao.utils.renderutils.RenderUtils;

import java.awt.*;

public class CrystalHollowJungleTempleClipListener extends AbstractMiningListener {

    private BlockPos npcPos = null;

    private final BlockPos.MutableBlockPos renderPos = new BlockPos.MutableBlockPos();

    private final BlockPos clipPosOffset = new BlockPos(335, 83, 462).subtract(new BlockPos(306, 115, 414));

    @Override
    public String getListenerName() {
        return "CrystalHollowJungleTempleListener";
    }

    @Override
    public void registerListeners() {
        ClientLevelEvents.AFTER_CLIENT_LEVEL_CHANGE.register(this::onUnload);
        ClientTickEvents.START_CLIENT_TICK.register(this::onTick);
        LevelRenderEvents.END_MAIN.register(this::onLastRender);
    }

    private void onLastRender(LevelRenderContext context) {
        if(npcPos == null || !ConfigManager.crystalHollowJungleTempleClipWaypoint.getValue()) return;

        renderPos.set(npcPos).move(clipPosOffset);

        RenderUtils.WorldRender wrLine = RenderUtils.createWorldRenderInstance(context, CustomRenderPipeline.THROUGH_WALLS_LINE);
        RenderUtils.WorldRender wrFill = RenderUtils.createWorldRenderInstance(context, CustomRenderPipeline.THROUGH_WALLS_FILL);

        RenderUtils.renderESP(wrFill, renderPos, 0.6f, 0.1f, 1f, 1, true);
        RenderUtils.renderESP(wrLine, renderPos, 0.6f, 0.1f, 1f, 1, false);
        RenderUtils.renderWaypoint(context, Vec3.atCenterOf(renderPos), Component.literal("黑壳点位").withColor(new Color(0.6f, 0.1f, 1f).getRGB()), 1.414f, 2);

        wrLine.finishDraw();
        wrFill.finishDraw();
    }

    private void onTick(Minecraft mc) {
        if(mc.player == null || mc.level == null || !isInCrystalHollows() || !ConfigManager.crystalHollowJungleTempleClipWaypoint.getValue()) return;
        if(!isInJungleTemple()) return;

        for (Entity entity : mc.level.entitiesForRendering()) {
            if(entity instanceof ArmorStand armorStand) {
                if (armorStand.hasCustomName() && ToolList.getInstance().deleteColorCode(armorStand.getName().getString()).equals("Kalhuiki Door Guardian")) {
                    BlockPos pos = armorStand.blockPosition();
                    if(npcPos == null || pos.getX() > npcPos.getX()) {
                        npcPos = pos;
                    }
                }
            }
        }
    }

    private void onUnload(Minecraft mc, ClientLevel level) {
        npcPos = null;
    }

    private boolean isInJungleTemple() {
        if (mc.level == null || mc.player == null) return false;
        return ToolList.getInstance().fetchScoreboardLinesNoColor().stream().anyMatch(line -> line.contains("Jungle Temple"));
    }

}
