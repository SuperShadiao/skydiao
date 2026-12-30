package pers.XiaoShadiao.skydiao.eventbuslistener.dungeon;

import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.network.PacketListener;
import net.minecraft.network.PacketProcessor;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import pers.XiaoShadiao.skydiao.config.ConfigManager;
import pers.XiaoShadiao.skydiao.eventbuslistener.AbstractListener;
import pers.XiaoShadiao.skydiao.eventbuslistener.IDungeonListener;
import pers.XiaoShadiao.skydiao.fabriccustomevent.CustomFabricEvents;
import pers.XiaoShadiao.skydiao.utils.renderutils.CustomRenderPipeline;
import pers.XiaoShadiao.skydiao.utils.renderutils.RenderUtils;

import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiConsumer;

public class F7九宫格射箭 extends AbstractListener implements IDungeonListener {

    private final Set<BlockPos> targets = Set.of(
            new BlockPos(68, 130, 50),new BlockPos(66, 130, 50),new BlockPos(64, 130, 50),
            new BlockPos(68, 128, 50),new BlockPos(66, 128, 50),new BlockPos(64, 128, 50),
            new BlockPos(68, 126, 50),new BlockPos(66, 126, 50),new BlockPos(64, 126, 50)
            );

    private final List<BlockPos> targetDone = new CopyOnWriteArrayList<>();

    private final AABB deviceActiveArea = new AABB(
            62.8, 127, 34.8,
            64.2, 130, 36.2
    );

    @Override
    public String getListenerName() {
        return "F7九宫格射箭";
    }

    @Override
    public void registerListeners() {
        LevelRenderEvents.END_MAIN.register(this::onLastRender);
        CustomFabricEvents.CLIENT_PACKET_EVENT.register(this::onPacket);
    }

    private void onLastRender(LevelRenderContext context) {
        if (!ConfigManager.dungeonf7DeviceI4Solver.getValue()) {
            return;
        }
        if (mc.level == null || mc.player == null || !isInCorrectDungeon() || !deviceActiveArea.contains(mc.player.position()) || !mc.player.onGround()) {
            targetDone.clear();
            return;
        }

        RenderUtils.WorldRender wrFill = RenderUtils.createWorldRenderInstance(context, CustomRenderPipeline.THROUGH_WALLS_FILL);
        RenderUtils.WorldRender wrLine = RenderUtils.createWorldRenderInstance(context, CustomRenderPipeline.THROUGH_WALLS_LINE);

        for (BlockPos target : targets) {
            int r, g, b;
            if(mc.level.getBlockState(target).is(Blocks.EMERALD_BLOCK)) {
                r = 0;
                g = 1;
                b = 0;
            } else if(targetDone.contains(target)) {
                r = 1;
                g = 0;
                b = 0;
            } else {
                r = 1;
                g = 1;
                b = 1;
            }
            RenderUtils.renderESP(wrFill, target, r, g, b, 1, true);
            RenderUtils.renderESP(wrLine, target, r, g, b, 1, false);
        }
    }

    private boolean onPacket(Packet<?> packet, PacketListener packetListener, PacketProcessor packetProcessor) {
        if(isInCorrectDungeon() && ConfigManager.dungeonf7DeviceI4Solver.getValue()) {
            BiConsumer<BlockPos, BlockState> consumer = (pos, state) -> {
                if (targets.contains(pos)) {
                    if (!state.is(Blocks.EMERALD_BLOCK)) {
                        targetDone.add(pos.immutable());
                    }
                }
            };
            if (packet instanceof ClientboundBlockUpdatePacket blockUpdatePacket) {
                consumer.accept(blockUpdatePacket.getPos(), blockUpdatePacket.getBlockState());
            } else if (packet instanceof ClientboundSectionBlocksUpdatePacket blockUpdatePacket) {
                blockUpdatePacket.runUpdates(consumer);
            }
        }

        return false;
    }

    @Override
    public int getFloor() {
        return 7;
    }

}
