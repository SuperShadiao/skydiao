package pers.XiaoShadiao.skydiao.hud;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLevelEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import org.joml.Matrix3x2fStack;
import org.jspecify.annotations.Nullable;
import pers.XiaoShadiao.skydiao.config.ConfigManager;
import pers.XiaoShadiao.skydiao.eventbuslistener.AbstractListener;
import pers.XiaoShadiao.skydiao.utils.OreTypes;
import pers.XiaoShadiao.skydiao.utils.StatusManager;
import pers.XiaoShadiao.skydiao.utils.ToolList;
import pers.XiaoShadiao.skydiao.utils.playerinput.InputSimulator;
import pers.XiaoShadiao.skydiao.utils.renderutils.CustomRenderPipeline;
import pers.XiaoShadiao.skydiao.utils.renderutils.RenderUtils;
import pers.XiaoShadiao.skydiao.utils.tab.TabReader;

import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class PinglessMiningHUD extends XSDHUD {

    private static final Pattern DIGITS = Pattern.compile("\\d+");

    private static final Set<String> MINING_AREAS = Set.of("mining_3", "crystal_hollows", "mineshaft");

    private @Nullable BlockPos lastAimingPos;
    private float breakTotalTick = 0;
    private boolean increaseBreakTotalTick;
    private int totalBreakTickNeeded = 0;

    private int miningSpeed = 1000;
    private int cantReadMiningSpeedTick = 0;

    @Override
    public void runRegister() {
        HudElementRegistry.addFirst(Identifier.fromNamespaceAndPath("skydiao", "pinglessmining"), this);

        ClientLevelEvents.AFTER_CLIENT_LEVEL_CHANGE.register((client, level) -> resetTarget());
        ClientTickEvents.START_CLIENT_TICK.register(this::onStartTick);
        LevelRenderEvents.END_MAIN.register(this::onLastRender);
    }

    private void resetTarget() {
        lastAimingPos = null;
        totalBreakTickNeeded = 0;
        breakTotalTick = 0;
        increaseBreakTotalTick = false;
    }

    private boolean isEnabled() {
        return ConfigManager.pinglessMining.getValue() && mc.level != null && mc.player != null
                && MINING_AREAS.contains(String.valueOf(StatusManager.get().getMode()));
    }

    private void onLastRender(LevelRenderContext context) {
        if (lastAimingPos == null || totalBreakTickNeeded <= 0 || breakTotalTick < totalBreakTickNeeded || !isEnabled()) return;

        RenderUtils.WorldRender wrLine = RenderUtils.createWorldRenderInstance(context, CustomRenderPipeline.NO_THROUGH_WALLS_LINE);
        RenderUtils.WorldRender wrFill = RenderUtils.createWorldRenderInstance(context, CustomRenderPipeline.NO_THROUGH_WALLS_FILL);

        RenderUtils.renderESP(wrLine, lastAimingPos, 0, 0, 0, 1, false, true);
        RenderUtils.renderESP(wrFill, lastAimingPos, 0, 0, 0, 2, true, true);

        wrLine.finishDraw();
        wrFill.finishDraw();
    }

    @Override
    public void render(GuiGraphicsExtractor context, DeltaTracker tickCounter, boolean force) {

    }

    @Override
    public void renderEffect(GuiGraphicsExtractor context, DeltaTracker tickCounter, boolean force, HudOffsetAndScale settings) {
        if (!force && (lastAimingPos == null || !isEnabled())) return;
        if(increaseBreakTotalTick) {
            breakTotalTick += tickCounter.getGameTimeDeltaTicks();
            if(breakTotalTick > totalBreakTickNeeded) {
                breakTotalTick = totalBreakTickNeeded;
            }
        }
        if(breakTotalTick > 0 || force) {
            Matrix3x2fStack pose = context.pose();
            pose.pushMatrix();

            pose.translate(context.guiWidth() / 2f, context.guiHeight() / 2f);
            if(settings != null) {
                pose.scale(settings.scale());
                pose.translate(settings.x(), settings.y());
            }
            int r = 12;
            int t = 2;
            boolean isFull = breakTotalTick >= totalBreakTickNeeded;
            RenderUtils.drawRoundedCircle(context, 0, 0, 0 - 90, 360 - 90, r, t, 0xFF000000);
            RenderUtils.drawRoundedCircle(context, 0, 0, 0 - 90, (int) Mth.clampedLerp(totalBreakTickNeeded > 0 ? breakTotalTick / totalBreakTickNeeded : 0, 0, 360) - 90, r, t, isFull ? 0xFF00FF00 : 0xFFFF6600);
            context.centeredText(mc.font, AbstractListener.tpsListener.getCurrentTPS() < 16 ? "§clf tps..." : (int) breakTotalTick + "/" + totalBreakTickNeeded + "t", 0, 20, -1);

            pose.popMatrix();
        }
    }

    @Override
    public @Nullable String getHudName() {
        return "pinglessmining";
    }

    private void onStartTick(Minecraft mc) {
        if (!isEnabled()) {
            resetTarget();
            cantReadMiningSpeedTick = 0;
            return;
        }

        if (
                (mc.options.keyAttack.isDown() || InputSimulator.isMouseLeftHolding) &&
                        (mc.hitResult instanceof BlockHitResult blockHitResult && mc.hitResult.getType() == HitResult.Type.BLOCK)
        ) {
            OreTypes oreType = OreTypes.byBlock(mc.level.getBlockState(blockHitResult.getBlockPos()).getBlock());
            if (oreType != null) {
                totalBreakTickNeeded = oreType.getTotalBreakTick(miningSpeed);
                if(miningSpeed < oreType.getMinMiningSpeed()) {
                    totalBreakTickNeeded = Math.max(totalBreakTickNeeded, 4); // Soft Cap强制限制为4t
                }
                increaseBreakTotalTick = breakTotalTick < totalBreakTickNeeded;
                if (!blockHitResult.getBlockPos().equals(lastAimingPos)) {
                    lastAimingPos = blockHitResult.getBlockPos();
                    breakTotalTick = 0;
                    increaseBreakTotalTick = false;
                }
            } else {
                resetTarget();
            }
        } else {
            resetTarget();
        }

        TabReader.findLineWith("Mining Speed:").ifPresentOrElse(line -> {
            Matcher matcher = DIGITS.matcher(ToolList.getInstance().deleteColorCode(line));
            if (matcher.find()) {
                miningSpeed = Integer.parseInt(matcher.group());
                cantReadMiningSpeedTick = 0;
            }
        }, () -> {
            cantReadMiningSpeedTick++;
            if(cantReadMiningSpeedTick % (20 * 20) == 0) {
                ToolList.printChatMessage(Component.literal("§a[小沙雕] §cPingless Mining无法从Tab读取Mining Speed, 请使用§6/tab§c将Stats分类显示在Tab并显示Mining Speed"));
            }
        });
    }
}
