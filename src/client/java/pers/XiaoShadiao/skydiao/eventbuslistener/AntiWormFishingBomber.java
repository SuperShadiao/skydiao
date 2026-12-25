package pers.XiaoShadiao.skydiao.eventbuslistener;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.PacketListener;
import net.minecraft.network.PacketProcessor;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import pers.XiaoShadiao.skydiao.config.ConfigManager;
import pers.XiaoShadiao.skydiao.eventbuslistener.mining.AbstractMiningListener;
import pers.XiaoShadiao.skydiao.fabriccustomevent.CustomFabricEvents;
import pers.XiaoShadiao.skydiao.utils.ToolList;

import java.util.List;
import java.util.function.BiConsumer;

public class AntiWormFishingBomber extends AbstractMiningListener {

    private int delayTipTick;

    @Override
    public String getListenerName() {
        return "AntiWormFishingBomber";
    }

    @Override
    public void registerListeners() {
        ClientTickEvents.START_CLIENT_TICK.register(this::onStartClientTick);
        CustomFabricEvents.CLIENT_PACKET_EVENT.register(this::onPacket);
    }

    private boolean onPacket(Packet<?> packet, PacketListener packetListener, PacketProcessor packetProcessor) {
        if(mc.level != null && mc.player != null && ConfigManager.antiWormFishingBomber.getValue()) {
            BiConsumer<BlockPos, BlockState> consumer = (pos, state) -> {
                if(mc.level != null && mc.player != null) {
                    if(mc.player.distanceToSqr(Vec3.atCenterOf(pos).add(0, -1, 0)) < 4) {
                        BlockState original = mc.level.getBlockState(pos);
                        if (!original.is(Blocks.AIR) && state.is(Blocks.AIR)) {
                            flag("周围的方块消失");
                        }
                    }
                }
            };
            if(mc.player.getMainHandItem().is(Items.FISHING_ROD)) {
                if(packet instanceof ClientboundBlockUpdatePacket clientboundBlockUpdatePacket) {
                    consumer.accept(clientboundBlockUpdatePacket.getPos(), clientboundBlockUpdatePacket.getBlockState());
                } else if(packet instanceof ClientboundSectionBlocksUpdatePacket clientboundSectionBlocksUpdatePacket) {
                    clientboundSectionBlocksUpdatePacket.runUpdates(consumer);
                }
            }
        }
        return false;
    }

    private void onStartClientTick(Minecraft mc) {
        if(mc.level == null || mc.player == null || !isInCrystalHollows() || !ConfigManager.antiWormFishingBomber.getValue()) return;

        if(mc.player.getMainHandItem().is(Items.FISHING_ROD)) {
            if(delayTipTick > 0) {
                delayTipTick--;
            }
            if (!mc.level.getEntitiesOfClass(PrimedTnt.class, mc.player.getBoundingBox().inflate(15)).isEmpty()) {
                flag("周围有TNT");
            }
        }
    }

    private void flag(String message) {
        if(mc.level == null || mc.player == null || !isInCrystalHollows() || !ConfigManager.antiWormFishingBomber.getValue()) return;
        List<RemotePlayer> players = mc.level.getEntitiesOfClass(RemotePlayer.class, mc.player.getBoundingBox().inflate(32));
        List<String> playerNames = players.stream().map(RemotePlayer::getName).map(Component::getString).toList();
        if(delayTipTick <= 0 && !playerNames.isEmpty()) {
            delayTipTick = 20;
            ToolList.printChatMessage(Component.literal("§a[小沙雕] §c警告: 检测到" + message + ", 疑似爆破水晶洞钓虫点玩家..."));
            ToolList.printChatMessage(Component.literal("§a[小沙雕] §c警告: 距离32内的玩家列表: §e" + playerNames));
        }
    }

}
