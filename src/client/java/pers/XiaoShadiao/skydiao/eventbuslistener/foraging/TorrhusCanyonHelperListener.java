package pers.XiaoShadiao.skydiao.eventbuslistener.foraging;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.armadillo.Armadillo;
import net.minecraft.world.entity.animal.bee.Bee;
import net.minecraft.world.level.block.BeehiveBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FenceBlock;
import net.minecraft.world.level.block.state.BlockState;
import pers.XiaoShadiao.skydiao.config.ConfigManager;
import pers.XiaoShadiao.skydiao.utils.renderutils.CustomRenderPipeline;
import pers.XiaoShadiao.skydiao.utils.renderutils.RenderUtils;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public class TorrhusCanyonHelperListener extends AbstractForagingListener {

    private ClientLevel scanLevel;
    private Thread tikiScannerThread;
    private Thread honeyScannerThread;

    // 仅客户端线程修改集合，后台扫描完成后一次性提交结果。
    private final Set<BlockPos> tikiPoses = new LinkedHashSet<>();
    private final Set<BlockPos> honeyPoses = new LinkedHashSet<>();

    @Override
    public String getListenerName() {
        return "TorrhusCanyonHelperListener";
    }

    @Override
    public void registerListeners() {
        ClientTickEvents.START_CLIENT_TICK.register(this::onClientTick);
        LevelRenderEvents.END_MAIN.register(this::onLastRender);
    }

    private void onLastRender(LevelRenderContext context) {
        if (!canScan(scanLevel)) return;

        RenderUtils.WorldRender wr1 = RenderUtils.createWorldRenderInstance(context, CustomRenderPipeline.THROUGH_WALLS_LINE);
        RenderUtils.WorldRender wr2 = RenderUtils.createWorldRenderInstance(context, CustomRenderPipeline.THROUGH_WALLS_FILL);

        for (BlockPos pos : tikiPoses) {
            if (pos != null) {
                float distance = (float) Math.sqrt(pos.distToCenterSqr(mc.player.position()));
                float alpha = (Mth.clamp(distance, 8, 20) - 8) / 12;
                // RenderUtils.renderTrace(wr1, pos, 1, 0, 0, alpha);
                RenderUtils.renderESP(wr1, pos, 1, 0, 0, alpha, false);
                RenderUtils.renderESP(wr2, pos, 1, 0, 0, alpha, true);
            }
        }
        for (BlockPos pos : honeyPoses) {
            if (pos != null) {
                RenderUtils.renderESP(wr1, pos, 1, 1, 0, 1, false);
            }
        }

        for (Entity entity : mc.level.entitiesForRendering()) {
            if(entity instanceof Bee bee) {
                if(bee.getScale() > 2) {
                    RenderUtils.renderTrace(wr1, entity, 1, 1, 0, 1);
                    RenderUtils.renderESP(wr1, entity, 1, 1, 0, 1, false);
                    RenderUtils.renderESP(wr2, entity, 1, 1, 0, 1, true);
                }
            } else if(entity instanceof Armadillo) {
                RenderUtils.renderESP(wr1, entity, 1, 0.4f, 0, 1, false);
                RenderUtils.renderESP(wr2, entity, 1, 0.4f, 0, 1, true);
            }
        }

        wr1.finishDraw();
        wr2.finishDraw();
    }

    private void onClientTick(Minecraft mc) {
        if (scanLevel != mc.level && scanLevel != null) stopScanning();
        if (!canScan(mc.level)) {
            if (scanLevel != null) stopScanning();
            return;
        }
        ClientLevel level = mc.level;
        scanLevel = level;
        if (tikiScannerThread == null || !tikiScannerThread.isAlive()) {
            tikiScannerThread = new Thread(() -> scan(level, false), "Torrhus Canyon Tiki Scanner");
            tikiScannerThread.setDaemon(true);
            tikiScannerThread.start();
        }
        if (honeyScannerThread == null || !honeyScannerThread.isAlive()) {
            honeyScannerThread = new Thread(() -> scan(level, true), "Torrhus Canyon Honey Scanner");
            honeyScannerThread.setDaemon(true);
            honeyScannerThread.start();
        }

        tikiPoses.removeIf(pos -> !mc.level.getBlockState(pos).is(Blocks.PLAYER_HEAD));
        honeyPoses.removeIf(pos -> !mc.level.getBlockState(pos).is(Blocks.BEE_NEST) || !mc.level.getBlockState(pos).getValueOrElse(BeehiveBlock.HONEY_LEVEL, 0).equals(BeehiveBlock.MAX_HONEY_LEVELS));
    }

    private boolean canScan(ClientLevel level) {
        return level != null && level == mc.level && mc.player != null
                && ConfigManager.torrhusCanyonHelper.getValue() && isInTorrhusCanyon();
    }

    private void stopScanning() {
        if (tikiScannerThread != null) tikiScannerThread.interrupt();
        if (honeyScannerThread != null) honeyScannerThread.interrupt();
        tikiScannerThread = honeyScannerThread = null;
        scanLevel = null;
        tikiPoses.clear();
        honeyPoses.clear();
    }

    private void scan(ClientLevel level, boolean honey) {
        Thread worker = Thread.currentThread();
        while (!worker.isInterrupted() && canScan(level)) {
            try {
                Thread.sleep(10000);
                if (!canScan(level)) return;
                BlockPos pos = BlockPos.containing(mc.player.position());
                List<BlockPos> found = new ArrayList<>();
                if (honey) scanHoney(level, pos, found);
                else scanTiki(level, pos, found);
                if (worker.isInterrupted() || !canScan(level)) return;
                if (!found.isEmpty()) {
                    mc.execute(() -> {
                        // 即使在同一世界快速关开，旧任务也不能写回。
                        if (worker != (honey ? honeyScannerThread : tikiScannerThread) || !canScan(level)) return;
                        (honey ? honeyPoses : tikiPoses).addAll(found);
                    });
                }
            } catch (InterruptedException cancelled) {
                return;
            } catch (Exception e) {
                logger.catching(e);
            }
        }
    }

    private void scanHoney(ClientLevel level, BlockPos pos, List<BlockPos> found) {
        for (int offX = -65; offX < 65; offX++) {
            if (!canScan(level)) return;
            for (int y = 80; y < 160; y++) {
                if (Thread.currentThread().isInterrupted()) return;
                for (int offZ = -65; offZ < 65; offZ++) {
                    BlockPos targetBlockPos = pos.atY(y).offset(offX, 0, offZ);
                    BlockState state = level.getBlockState(targetBlockPos);
                    if(state.is(Blocks.BEE_NEST) &&
                            state.getValueOrElse(BeehiveBlock.HONEY_LEVEL, 0) == BeehiveBlock.MAX_HONEY_LEVELS &&
                            level.getBlockState(targetBlockPos.below()).getBlock() instanceof FenceBlock
                    ) {
                        found.add(targetBlockPos);
                    }
                }
            }
        }
    }

    private void scanTiki(ClientLevel level, BlockPos pos, List<BlockPos> found) {
        for (int offX = -65; offX < 65; offX++) {
            if (!canScan(level)) return;
            for (int y = 80; y < 160; y += 3) {
                if (Thread.currentThread().isInterrupted()) return;
                for (int offZ = -65; offZ < 65; offZ++) {
                    BlockPos targetBlockPos = pos.atY(y).offset(offX, 0, offZ);
                    if(level.getBlockState(targetBlockPos).is(Blocks.PLAYER_HEAD)) {
                        int tikiPart = 1;
                        for (int offY = 1; offY <= 2; offY++) {
                            if(level.getBlockState(targetBlockPos.offset(0, offY, 0)).is(Blocks.PLAYER_HEAD)) {
                                tikiPart++;
                            } else {
                                break;
                            }
                        }
                        for (int offY = -1; offY >= -2; offY--) {
                            if(level.getBlockState(targetBlockPos.offset(0, offY, 0)).is(Blocks.PLAYER_HEAD)) {
                                tikiPart++;
                            } else {
                                break;
                            }
                        }
                        if(tikiPart == 3) {
                            found.add(targetBlockPos.immutable());
                        }
                    }
                }
            }
        }
    }
}
