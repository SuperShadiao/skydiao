package pers.XiaoShadiao.skydiao.eventbuslistener.bossbar.dungeon;

import it.unimi.dsi.fastutil.objects.Object2LongLinkedOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.ObjectIterator;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLevelEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Hud;
import net.minecraft.client.gui.components.LerpingBossEvent;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.PacketListener;
import net.minecraft.network.PacketProcessor;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.projectile.hurtingprojectile.Fireball;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import pers.XiaoShadiao.skydiao.config.ConfigManager;
import pers.XiaoShadiao.skydiao.eventbuslistener.E2AMappingListener;
import pers.XiaoShadiao.skydiao.fabriccustomevent.CustomFabricEvents;
import pers.XiaoShadiao.skydiao.hud.CustomBossbar;
import pers.XiaoShadiao.skydiao.hud.StarRailNotification;
import pers.XiaoShadiao.skydiao.mixin.client.MixinBossbarEventGetter;
import pers.XiaoShadiao.skydiao.utils.StatusManager;
import pers.XiaoShadiao.skydiao.utils.ToolList;
import pers.XiaoShadiao.skydiao.utils.i18n.CrowdinI18nManager;
import pers.XiaoShadiao.skydiao.utils.renderutils.CustomRenderPipeline;
import pers.XiaoShadiao.skydiao.utils.renderutils.RenderUtils;

import java.awt.*;
import java.util.*;
import java.util.List;
import java.util.stream.Stream;

public class DungeonF7BossbarListener extends AbstractDungeonBossbar {

    public static final Identifier F7_BOSS_ICON = Objects.requireNonNull(Identifier.tryBuild("skydiao", "textures/skyblock/boss/wither.png"));
    public static final Component[] NAMES = new Component[]{Component.literal("Maxor"), Component.literal("Storm"), Component.literal("Goldor"), Component.literal("Necron"), Component.literal("Wither King")};
    public static final double[] HEALTHES = new double[]{100_000_000, 400_000_000, 750_000_000, 1_000_000_000, 5_000_000_000d};
    public static final double[] MM_HEALTHES = new double[]{800_000_000, 1_000_000_000, 1_200_000_000, 1_400_000_000, 5_000_000_000d};

    private LerpingBossEvent f7Boss;
    private ArmorStand f7BossRealHealth;
    private boolean tempDisableRealHealthDetect;
    private WitherBoss f7BossTarget;

    private int remainTerminal = 29;
    private int terminals = 29;

    private volatile int currentStage;
    private int currentWeakness = 0;
    private int stopTick = 0;
    private Vec3 stage2LastPosition;

    private boolean stage3LeapTip;

    private boolean stage4PlatformHasBlock;
    private boolean stage4PlatformTip;
    //  53 64 113 56 64 116
    private final BlockPos stage4PlatformCorn1 = new BlockPos(53, 64, 113);
    private final BlockPos stage4PlatformCorn2 = new BlockPos(56 - 1, 64 - 1, 116 - 1);

    private final BlockPos stage3LeapPositionCorn1 = new BlockPos(110, 125, 88);
    private final BlockPos stage3LeapPositionCorn2 = new BlockPos(102, 120, 99);

    private final BoundingBox stage3area1 = new BoundingBox(112, 152, 124, 88, 103, 55);
    private final BoundingBox stage3Area2 = new BoundingBox(112, 152, 146, 19, 103, 121);
    private final BoundingBox stage3Area3 = new BoundingBox(-4, 152, 49, 19, 103, 147);
    private final BoundingBox stage3Area4 = new BoundingBox(-5, 152, 51, 90, 103, 28);
    private final List<BoundingBox> stage3Areas = List.of(stage3area1, stage3Area2, stage3Area3, stage3Area4);

    private BoundingBox stage3CurrentArea = null;

    private boolean isNecronUsingUltimateSkill;

    private int stage5DragonCount = 0;
    private int ssCursor;

    private double bossLockingHealthScale = 1;

    private record WitherDragonData(int entityId, ColorType colorType) {
        private enum ColorType {
            GREEN(new BlockPos(26, 6, 94), new BlockPos(32, 23, 94), Color.GREEN, "Apex Dragon", "绿色", "§a"),
            RED(new BlockPos(26, 6, 59), new BlockPos(32, 22, 59), Color.RED, "Power Dragon", "红色", "§c"),
            ORANGE(new BlockPos(86, 6, 56), new BlockPos(80, 23, 56), Color.ORANGE, "Flame Dragon", "橙色", "§6"),
            BLUE(new BlockPos(85, 6, 94), new BlockPos(79, 23, 94), Color.BLUE, "Ice Dragon", "蓝色", "§b"),
            PURPLE(new BlockPos(56, 8, 126), new BlockPos(56, 22, 120), Color.MAGENTA, "Soul Dragon", "紫色", "§5"),
            ;
            private final BlockPos spawnPos;
            private final BlockPos deathDetection;
            private final Color color;
            private final String name;
            private final String chineseName;
            private final String colorCode;
            ColorType(BlockPos pos, BlockPos deathDetection, Color color, String name, String chineseName, String colorCode) {
                this.spawnPos = pos;
                this.deathDetection = deathDetection;
                this.color = color;
                this.name = name;
                this.chineseName = chineseName;
                this.colorCode = colorCode;
            }

            private double horizontalSpawnDistanceSqrToEntity(Entity entity) {
                return entity.position().horizontal().distanceToSqr(spawnPos.getX() + 0.5, 0, spawnPos.getZ() + 0.5);
            }

            private Vec3 spawnCountdownPos() {
                return new Vec3(spawnPos.getX() + 0.5, 15, spawnPos.getZ() + 0.5);
            }

            private String englishColorName() {
                String n = name();
                return n.charAt(0) + n.substring(1).toLowerCase(Locale.ROOT);
            }

            private boolean matchesSpawnParticle(double x, double z) {
                return Math.abs(x - spawnPos.getX()) <= 3 && Math.abs(z - spawnPos.getZ()) <= 3;
            }

            private boolean isDragonInSpawnArea(EnderDragon dragon) {
                return horizontalSpawnDistanceSqrToEntity(dragon) < 100;
            }

            private boolean isDragonNearbySpawnArea(EnderDragon dragon) {
                return horizontalSpawnDistanceSqrToEntity(dragon) < 784;
            }

            private boolean isDragonDead() {
                return mc.level != null && mc.level.getBlockState(deathDetection).isAir();
            }

            public static ColorType guessColor(EnderDragon dragon, List<WitherDragonData> excludeDragons) {
                return Stream.of(values()).filter(ColorType::existOnScoreboard).filter(type -> excludeDragons.stream().noneMatch(exclude -> exclude.colorType == type)).min(Comparator.comparingDouble(type -> type.horizontalSpawnDistanceSqrToEntity(dragon))).orElse(null);
            }

            public boolean existOnScoreboard() {
                return ToolList.getInstance().fetchScoreboardLinesNoColor().stream().anyMatch(line -> line.contains(name));
            }
        }
    }
    private final List<WitherDragonData> witherDragons = new ArrayList<>();
    /** 凋零龙生成点 -> 预计生成时的 tick(检测到生成粒子后 100 tick, 即 5 秒) */
    private final Map<WitherDragonData.ColorType, Long> dragonSpawnCountdown = new EnumMap<>(WitherDragonData.ColorType.class);
    private long dragonTimerTick;

    @Override
    public int getStage() {
        return currentStage;
    }

    @Override
    public int getMaxStage() {
        return masterFloorFlag ? 5 : 4;
    }

    @Override
    public double getHealth() {
        // float health = f7Boss.getHealth();
        if (currentStage == 5 && Arrays.stream(WitherDragonData.ColorType.values()).allMatch(WitherDragonData.ColorType::isDragonDead)) {
            return 0;
        }
        if (tempDisableRealHealthDetect) return 0;
        if(f7BossRealHealth != null) {
            // System.out.println("f7BossRealHealth: " + f7BossRealHealth.getHealth() + " / " + f7BossRealHealth.getMaxHealth());
//            if(f7Boss != null) {
//                System.out.println("f7Boss: " + f7Boss.getProgress());
//            }
            double scale = f7BossRealHealth.getHealth() / f7BossRealHealth.getMaxHealth();
            // System.out.println("scale: " + scale);
            double v = scale < 0.008 ? 0 : getMaxHealth() * scale;
            if(v <= 0) tempDisableRealHealthDetect = true;
            return v;
        } else if(f7Boss != null) {
            double scale = f7Boss.getProgress();
            return getMaxHealth() * (scale < 0.02 ? 0 : scale);
        }
        return 0;
    }

    @Override
    public double getMaxHealth() {
        // maxHealth = Math.max(maxHealth, Math.max(f7Boss.getHealth(), f7Boss.getMaxHealth()));
        return (masterFloorFlag ? MM_HEALTHES : HEALTHES)[currentStage - 1];
    }

    @Override
    public boolean hasWeakness() {
        return currentStage <= 2;
    }

    @Override
    public int getWeakness() {
        return currentWeakness;
    }

    @Override
    public int getMaxWeakness() {
        return currentStage == 1 ? 2 : currentStage == 2 ? 1 : 0;
    }

    @Override
    public Identifier getHeadIcon() {
        return F7_BOSS_ICON;
    }

    @Override
    public boolean isImmune() {
        return (currentStage <= 2 && getWeakness() > 0) || (currentStage == 3 && remainTerminal > 0) || (currentStage == 4 && isNecronUsingUltimateSkill) || (currentStage == 5 && stage5DragonCount == 5);
    }

    @Override
    public boolean isPowerUpAvaliable() {
        return currentStage >= 3;
    }

    @Override
    public boolean isPowerUp() {
        return (currentStage == 3 && remainTerminal > 0) ||
                (currentStage == 4 && isNecronUsingUltimateSkill) ||
                (currentStage == 5 && stage5DragonCount == 5);
    }

    @Override
    public Identifier getPowerUpPotionIcon() {
        return Hud.getMobEffectSprite(currentStage >= 4 ? MobEffects.STRENGTH : MobEffects.RESISTANCE);
    }

    @Override
    public int getPowerUp() {
        if(currentStage == 5) return stage5DragonCount;
        return remainTerminal;
    }

    @Override
    public CustomBossbar.PowerUpStyle getPowerUpStyle() {
        return currentStage == 5 && stage5DragonCount < 5 ? CustomBossbar.PowerUpStyle.CHARGING : CustomBossbar.PowerUpStyle.READY;
    }

    @Override
    public int getMaxPowerUp() {
        if(currentStage == 5) return 5;
        return terminals;
    }

    @Override
    public CustomBossbar.PowerUpTextState getPowerUpTextState() {
        return currentStage == 3 || currentStage == 5 ? CustomBossbar.PowerUpTextState.NUMBER_WITH_MAX : CustomBossbar.PowerUpTextState.NONE;
    }

    @Override
    public boolean isBattleOver() {
        if(masterFloorFlag) return false;
        return currentStage == 4 && f7Boss == null;
    }

    @Override
    public void onBattleOver() {
        f7Boss = null;
        f7BossTarget = null;
        currentStage = 0;
    }

    @Override
    public LivingEntity getTargetEntity() {
        return f7BossTarget;
    }

    @Override
    public Component getDisplayName() {
        return NAMES[currentStage - 1];
    }

    @Override
    public void onStageEnter(int stage) {
        tempDisableRealHealthDetect = false;
        if(stage == 1) currentStage = 1;
        bossLockingHealthScale = 1;
        f7BossTarget = null;
        if(stage == 1) {
            currentWeakness = 2;
        }
        if(stage == 2) {
            currentWeakness = 1;
            bossLockingHealthScale -= 0.55;
        }
        if(stage == 3) {
            remainTerminal = terminals = 29;
            visitedTerminalMsg.clear();
            stage3BreakGateFlag = true;
            ToolList.addThreadedTask(() -> {
                Thread.sleep(2000);
                if(remainTerminal == terminals) addStarRailNotification("通过完成所有Terminal, Device和拉杆来解除Goldor的免疫状态!", StarRailNotification.Type.warning);
                Thread.sleep(3000);
                if(remainTerminal == terminals) addStarRailNotification("靠近Goldor将受到大量伤害, 通过攻击Goldor可延缓其移动速度!", StarRailNotification.Type.warning);
                return null;
            });
        }
        if(stage == 4) {
            bossLockingHealthScale -= 0.2;
        }

        if(currentStage == 2) {
            addStarRailNotification("第二阶段", StarRailNotification.Type.warning);
        }
        if(currentStage == 3) {
            addStarRailNotification("第三阶段", StarRailNotification.Type.warning);
        }
        if(currentStage == 4) {
            addStarRailNotification(masterFloorFlag ? "第四阶段" : "最终阶段", StarRailNotification.Type.warning);
        }
        if(currentStage == 5) {
            addStarRailNotification("最终阶段", StarRailNotification.Type.warning);
            ToolList.addThreadedTask(() -> {
                Thread.sleep(2000);
                addStarRailNotification("在对应凋零龙生成点击杀对应凋零龙即可削减凋零王生命值!", StarRailNotification.Type.warning);
                return null;
            });
            if(ConfigManager.f7AutoSwapEnderDragonInWitherKing.getValue()) {
                autoSwitchPetListener.switchPet("Ender Dragon", null);
            }
        }
    }

    @Override
    public double getHealthFlagScale() {
        double DEFAULT_SCALE = super.getHealthFlagScale();
        if(currentStage == 1) {
            if(getWeakness() == 0) {
                return bossLockingHealthScale;
            }
        }
        if(currentStage == 2) {
            if(getWeakness() == 0) {
                return bossLockingHealthScale;
            }
        }
        if(currentStage == 4) {
            return bossLockingHealthScale;
        }
        return DEFAULT_SCALE;
    }

    @Override
    public boolean shouldNotRenderOtherBoss(LivingEntity e) {
        boolean flag1 = e instanceof WitherBoss;
        if(flag1) return true;
        boolean flag2 = e.getHealth() <= 0;
        if(flag2) return true;
        boolean flag3 = currentStage == 5 && !(e instanceof EnderDragon);
        if(flag3) return true;
        return false;
    }

    @Override
    public boolean shouldXRayBoss() {
        return currentStage != 5;
    }

    private final BlockPos simonSaysStartButton = new BlockPos(110, 121, 91);
    private int lastSimonSaysButtonCount;
    private int simonSaysButtonCount;
    private final List<BlockPos> targetsimonSaysButton = new ArrayList<>();
    private boolean isDoingSimonSays = false;

    private boolean enteredGoldorCoreTunnel;

    private boolean passWatcherFlag;

    private boolean masterFloorFlag;

    private boolean stage3BreakGateFlag;
    private boolean stage3InGateCD;

    @Override
    public String getListenerName() {
        return "SRBDungeonF7Bossbar";
    }

    @Override
    public void registerListeners() {
        ClientTickEvents.START_CLIENT_TICK.register(this::onClientTick);
        ClientLevelEvents.AFTER_CLIENT_LEVEL_CHANGE.register(this::onWorldUnload);
        ClientReceiveMessageEvents.GAME.register(this::onChat);
        ClientReceiveMessageEvents.GAME_CANCELED.register(this::onChat);
        CustomFabricEvents.CLIENT_PACKET_EVENT.register(this::onPacket);
        ClientLevelEvents.AFTER_CLIENT_LEVEL_CHANGE.register((a,b) -> {
            passWatcherFlag = false;
            masterFloorFlag = false;
            tempDisableRealHealthDetect = false;
            stage5DragonCount = 0;
            witherDragons.clear();
            dragonSpawnCountdown.clear();
            dragonTimerTick = 0;
        });
        LevelRenderEvents.END_MAIN.register(this::onLastRender);
        CustomFabricEvents.ON_INGAME_CLICK.register(this::onIngameClick);
    }

    private long lastMsgTime;

    private boolean shouldTrackSimonSays() {
        if (ConfigManager.f7SimonSaysSolver.getValue()) return true;
        // 独立的进度播报只在玩家按下开始按钮后需要读取灯和按钮。
        if (!isDoingSimonSays) return false;
        for (var message : ConfigManager.dungeonf7msgbotsimonsays) {
            if (!message.getValue().isBlank()) return true;
        }
        return false;
    }

    private boolean onIngameClick(CustomFabricEvents.ClickType clickType) {

        if(mc.player == null || mc.level == null /*|| isInMasterDungeonFloor() */|| (!passWatcherFlag && !isInCorrectDungeon())) return false;
        if(clickType == CustomFabricEvents.ClickType.RIGHT && mc.hitResult instanceof BlockHitResult blockHitResult && blockHitResult.getType() == HitResult.Type.BLOCK && blockHitResult.getBlockPos().equals(simonSaysStartButton)) {
            sendDungeonF7ChatMessage(ConfigManager.dungeonf7msgbotsimonsaysstart.getValue());
            targetsimonSaysButton.clear();
            ssCursor = 0;
            isDoingSimonSays = true;
        }

        if (!ConfigManager.f7SimonSaysSolver.getValue()) return false;
        if(clickType == CustomFabricEvents.ClickType.RIGHT) {
            if (mc.hitResult instanceof BlockHitResult hitResult) {
                BlockPos pos = hitResult.getBlockPos();
                int index = targetsimonSaysButton.indexOf(pos.offset(1, 0, 0));

                boolean sneak = mc.player.hasPose(Pose.CROUCHING);
                if (((index != ssCursor && index != -1) || (index == -1 && BoundingBox.fromCorners(new BlockPos(110, 123, 92), new BlockPos(110, 120, 95)).isInside(pos)))) {
                    if (sneak || !ConfigManager.f7SimonSaysSolverBlockWrongClicks.getValue()) return false;
                    if(System.currentTimeMillis() - lastMsgTime > 1000) {
                        lastMsgTime = System.currentTimeMillis();
                        ToolList.printChatMessage(Component.literal("§a[小沙雕] §e小沙雕阻止了你错误的点击, 若要绕过限制, 保持潜行后点击即可"));
                    }
                    return true;
                } else if (index != -1) {
                    ssCursor++;
                }
            }
        }
        return false;
    }

    private void onLastRender(LevelRenderContext context) {
        if(mc.level == null || mc.player == null || (!masterFloorFlag && !isInCorrectDungeon())) return;

        RenderUtils.WorldRender wr1 = RenderUtils.createWorldRenderInstance(context, CustomRenderPipeline.NO_THROUGH_WALLS_LINE);
        RenderUtils.WorldRender wrThrough1 = RenderUtils.createWorldRenderInstance(context, CustomRenderPipeline.THROUGH_WALLS_LINE);
        RenderUtils.WorldRender wr2 = RenderUtils.createWorldRenderInstance(context, CustomRenderPipeline.NO_THROUGH_WALLS_FILL);
        boolean flag = false;
        for (BlockPos pos : BlockPos.betweenClosed(stage4PlatformCorn1, stage4PlatformCorn2)) {
            if(mc.level.getBlockState(pos).getBlock() != Blocks.AIR) {
                RenderUtils.renderESP(wr2, pos, 200 / 255f, 0, 1f, 1f, true);
                RenderUtils.renderESP(wr1, pos, 200 / 255f, 0, 1f, 1f, false);
                flag = true;
            }
        }
        if(ToolList.getInstance().isDevEnvironment()) {
            if(f7BossRealHealth != null) RenderUtils.renderTrace(wrThrough1, f7BossRealHealth, 1, 1, 1, 1);
        }
        if(currentStage == 1 && ConfigManager.f7MaxorCrystalESP.getValue()) {
            for (Entity entity : mc.level.entitiesForRendering()) {
                if (!(entity instanceof EndCrystal endCrystal)) continue;
                if(endCrystal.getY() <= 227) continue;

                RenderUtils.renderTrace(wr1, endCrystal, 0.4f, 0.11f, 1f, 1f);
                RenderUtils.renderESP(wr2, endCrystal, 0.4f, 0.11f, 1f, 1f, true);
                RenderUtils.renderESP(wr1, endCrystal, 0.4f, 0.11f, 1f, 1f, false);
            }
        }
        if(currentStage == 2 && ConfigManager.f7DrawStormFireballTarget.getValue()) {
            for (Entity entity : mc.level.entitiesForRendering()) {
                if(!(entity instanceof Fireball fireball)) continue;

                Vec3 fireballEyePos = fireball.getEyePosition();
                HitResult hitResult = ToolList.getInstance().predictPlayerAimBlock(fireballEyePos, fireballEyePos.add(fireball.getDeltaMovement().multiply(70, 70, 70)));
                if(hitResult.getType() == HitResult.Type.BLOCK && hitResult instanceof BlockHitResult blockHitResult) {
                    BlockPos target = blockHitResult.getBlockPos();
                    Vec3 location = blockHitResult.getLocation();
                    for (BlockPos pos : BlockPos.betweenClosed(target.offset(-4, -4, -4), target.offset(4, 4, 4))) {
                        if(!mc.level.getBlockState(pos).isAir()) {
                            RenderUtils.renderESP(wr2, pos, 1, 0, 0f, 1f, true);
                            RenderUtils.renderESP(wr1, pos, 1, 0, 0f, 1f, false);
                        }
                    }
                    RenderUtils.renderWorldLine(wr1, fireballEyePos, location, 1, 0, 0, 1);
                }
            }
        }
        if (trackDragonLightning()) {
            Set<BlockPos> finalCollectRenderPos = new HashSet<>();
            ObjectIterator<Object2LongMap.Entry<BlockPos>> it = stage5CollectedLightningPoint.object2LongEntrySet().iterator();
            while(it.hasNext()) {
                Object2LongMap.Entry<BlockPos> entry = it.next();
                // BlockState blockState = mc.level.getBlockState(entry.getKey());
                if(System.currentTimeMillis() - entry.getLongValue() > 7000) {
                    it.remove();
                    continue;
                }

                BlockPos pos = entry.getKey();
                for (BlockPos pos2 : BlockPos.betweenClosed(pos.offset(-3, -3, -3), pos.offset(3, 3, 3))) {
                    if(!mc.level.getBlockState(pos2).isAir() && mc.level.getBlockState(pos2.above()).isAir()) {
                        finalCollectRenderPos.add(pos2.immutable());
                    }
                }
            }
            for (BlockPos pos : finalCollectRenderPos) {
                RenderUtils.renderESP(wr2, pos, 1f, 1, 0f, 1f, true, true);
                RenderUtils.renderESP(wr1, pos, 1f, 1, 0f, 1f, false, true);

                if (mc.player.distanceToSqr(Vec3.atCenterOf(pos)) < 50) {
                    RenderUtils.renderESP(wr1, pos.atY(13), 1f, 1, 0f, 1f, false);
                }
            }
        }
        if(ConfigManager.f7DrawWitherDragonESP.getValue()) {
            Iterator<WitherDragonData> it = witherDragons.iterator();
            while(it.hasNext()) {
                WitherDragonData data = it.next();
                Entity entity = mc.level.getEntity(data.entityId);
                if (!(entity instanceof EnderDragon enderDragon) || data.colorType.isDragonDead()) continue;
                if (enderDragon.getHealth() <= 0) {
                    it.remove();
                    continue;
                }
                if (data.colorType.isDragonNearbySpawnArea(enderDragon)) {
                    RenderUtils.renderESP(wr1, enderDragon, data.colorType.color.getRed() / 255f, data.colorType.color.getGreen() / 255f, data.colorType.color.getBlue() / 255f, 1f, false);
                    if (data.colorType.isDragonInSpawnArea(enderDragon)) {
                        RenderUtils.renderESP(wr2, enderDragon, data.colorType.color.getRed() / 255f, data.colorType.color.getGreen() / 255f, data.colorType.color.getBlue() / 255f, 1f, true);
                    }
                    RenderUtils.renderTrace(wr1, enderDragon, data.colorType.color.getRed() / 255f, data.colorType.color.getGreen() / 255f, data.colorType.color.getBlue() / 255f, 1f);
                } else {
                    float witherDragonHealthPercent = enderDragon.getHealth() / enderDragon.getMaxHealth();
                    if (witherDragonHealthPercent > 0.2) {
                        if(witherDragonHealthPercent > 0.5) {
                            RenderUtils.renderESP(wr1, enderDragon, 1, 1, 1, 1f, false);
                        } else {
                            RenderUtils.renderESP(wr1, enderDragon, 1, 1, 1, Mth.clampedLerp((witherDragonHealthPercent - 0.2f) / 0.3f, 0.25f, 1f),  false);
                        }
                    } else {
                        RenderUtils.renderESP(wr1, enderDragon, 0, 0, 0, 1f, false);
                    }
                }
            }
        }
        if(currentStage == 3 && isDoingSimonSays && ConfigManager.f7SimonSaysSolver.getValue()) {
            int i = 0;
            int skip = ssCursor;
            for (BlockPos pos0 : targetsimonSaysButton) {
                if(skip > 0) {
                    skip--;
                    continue;
                }
                BlockPos pos = pos0.offset(-1, 0, 0);
                Color c = switch(i) {
                    case 0 -> Color.green;
                    case 1 -> Color.yellow;
                    default -> Color.red;
                };
                if(!mc.level.getBlockState(pos).isAir()) {
                    RenderUtils.renderESP(wr2, pos, c.getRed() / 255f, c.getGreen() / 255f, c.getBlue() / 255f, 1f, true, true);
                    RenderUtils.renderESP(wr1, pos, c.getRed() / 255f, c.getGreen() / 255f, c.getBlue() / 255f, 1f, false, true);
                } else {
                    RenderUtils.renderESP(wr2, pos0, c.getRed() / 255f, c.getGreen() / 255f, c.getBlue() / 255f, 1f, true, true);
                    RenderUtils.renderESP(wr1, pos0, c.getRed() / 255f, c.getGreen() / 255f, c.getBlue() / 255f, 1f, false, true);
                }
                i++;
            }
        }
        if(ConfigManager.f7WitherDragonSpawnWaypoint.getValue() && !dragonSpawnCountdown.isEmpty()) {
            for (Map.Entry<WitherDragonData.ColorType, Long> entry : dragonSpawnCountdown.entrySet()) {
                long remainTick = entry.getValue() - dragonTimerTick;
                if(remainTick <= 0) continue;
                String timerColor = remainTick <= 20 ? "§c" : remainTick <= 60 ? "§e" : "§a";
                Component label = Component.literal(entry.getKey().colorCode + entry.getKey().englishColorName() + " " + timerColor + String.format("%.1fs", remainTick / 20f));
                RenderUtils.renderWaypoint(context, entry.getKey().spawnCountdownPos(), label, 2.3f);
            }
        }
        wr2.finishDraw();
        wr1.finishDraw();
        stage4PlatformHasBlock = flag;
    }

    private double greenWitherDragonTotalDeltaY = 0;
    private boolean greenWitherDragonDivingToPlayerNotification = false;

    private void onClientTick(Minecraft mc) {
        if (!stage5CollectedLightningPoint.isEmpty() && !trackDragonLightning()) {
            stage5CollectedLightningPoint.clear();
        }
        if(mc.player == null || mc.level == null || /*isInMasterDungeonFloor() || */(!passWatcherFlag && !isInCorrectDungeon())) return;

        masterFloorFlag |= isInMasterDungeonFloor();

        dragonTimerTick++;
        dragonSpawnCountdown.entrySet().removeIf(entry -> entry.getValue() <= dragonTimerTick);

        MixinBossbarEventGetter bossbarEventGetter = (MixinBossbarEventGetter) mc.gui.hud.getBossOverlay();
        boolean[] flag = new boolean[] {false};
        bossbarEventGetter.getEvents().forEach((uuid, bossEvent) -> {
            String name = ToolList.getInstance().deleteColorCode(bossEvent.getName().getString());
            int bossIndex = getBossIndex(name);
            if(bossIndex != -1) {
                if(bossEvent.getProgress() > 0.01) currentStage = bossIndex + 1;
                f7Boss = bossEvent;
                setCurrentStarRailBossBar(this);
                flag[0] = true;
            }
        });
        if(!flag[0]) {
            f7Boss = null;
        }

        for (Entity temp : mc.level.entitiesForRendering()) {
            LivingEntity living = temp.asLivingEntity();
            E2AMappingListener.MobInfo mobInfo = e2AMappingListener.getMobInfo(living);
            if(temp instanceof WitherBoss) {
                if(f7BossTarget != temp) {
                    if(!temp.isInvisible() && Math.max(ToolList.getInstance().isDevEnvironment() ? getBossIndex(temp.getName().getString()) : -1, Optional.ofNullable(mobInfo).map(b -> b.armorStand).map(info -> getBossIndex(info.getName().getString())).orElse(-1)) >= currentStage - 1) {
                        f7BossTarget = (WitherBoss) temp;
                    } else {
                        f7BossTarget = null;
                    }
                }
            }
            if(temp instanceof ArmorStand armorStand) {
                if(armorStand.position().equals(new Vec3(63.5, 69, 57.5))) {
                    f7BossRealHealth = armorStand;
                }
            }
        }
        if(!ToolList.getInstance().isEntityOnWorld(f7BossRealHealth)) {
            f7BossRealHealth = null;
        }

        if (f7BossTarget != null) {
            if(stage1LaserFlag && (f7BossTarget.distanceToSqr(73, 227, 73) < 5 * 5) && currentStage == 1) {
                stage1LaserFlag = false;
                currentWeakness = 0;
            }
            if(stormThunderAfterTipTick > 0) {
                stormThunderAfterTipTick--;
                if(stormThunderAfterTipTick == 1) {
                    if(currentStage == 2) {
                        addStarRailNotification("通过踩下对应压板使柱子下落压中Storm使其眩晕!", StarRailNotification.Type.warning);
                    }
                }
            }
            if(currentStage == 2) {
                Vec3 position = f7BossTarget.position();
                if(!position.equals(stage2LastPosition)) {
                    stopTick = 0;
                    stormThunderFlagTime = 0;
                } else {
                    stopTick++;
                }
                stage2LastPosition = f7BossTarget.position();

                if(stopTick >= 5) {
                    if(f7BossTarget.distanceToSqr(72, 179, 53) <= 5 * 5) {
                        if(System.currentTimeMillis() - stormThunderFlagTime >= 1500) {
                            stormThunderFlagTime = System.currentTimeMillis();
                            stormThunderAfterTipTick = 50;
                            addStarRailNotification("Storm正在准备释放致命落雷, 站在完整的柱子下以避免死亡!", StarRailNotification.Type.warning);
                        }
                    }
                }
            }
            if(currentStage == 3) {
                if(getHealth() == 0 && !stage4PlatformTip) {
                    stage4PlatformTip = true;
                    if(stage4PlatformHasBlock) addStarRailNotification("在第四阶段开始前通过用Dungeonbreaker破坏9个被紫色标注的方块, 来防止平台坍塌!", StarRailNotification.Type.success);
                }
            } else {
                stage4PlatformTip = false;
            }
        }
        if (currentStage == 4) {
            if (!isNecronUsingUltimateSkill && mc.player.hasEffect(MobEffects.BLINDNESS)) {
                addStarRailNotification("Necron陷入狂暴且不断增加杀伤范围, 使用高频攻击削弱其范围!", StarRailNotification.Type.warning);
                isNecronUsingUltimateSkill = true;
                delayTickExecutor.delayExec(() -> {
                    bossLockingHealthScale -= 0.55;
                }, 20);
            }
        }

        if(currentStage == 2) {
            if(getHealth() == 0 && !stage3LeapTip) {
                if(mc.player.onGround() && ToolList.getInstance().isEntityInArea(mc.player, stage3LeapPositionCorn1, stage3LeapPositionCorn2)) {
                    stage3LeapTip = true;
                    if(!mc.player.isInvisible()) if(!ConfigManager.dungeonf7msgbotssleap.getValue().isEmpty()) sendDungeonF7ChatMessage(ConfigManager.dungeonf7msgbotssleap.getValue() + " (SS Leap)");
                }
            }
        } else {
            stage3LeapTip = false;
        }
        if (currentStage == 3 && shouldTrackSimonSays()) {
            lastSimonSaysButtonCount = simonSaysButtonCount;
            int temp = 0;
            for (BlockPos pos : BlockPos.betweenClosed(new BlockPos(110, 123, 92), new BlockPos(110, 120, 95))) {
                if (mc.level.getBlockState(pos).getBlock().equals(Blocks.STONE_BUTTON)) temp++;
            }
            boolean hasLantern = false;
            for (BlockPos pos : BlockPos.betweenClosed(new BlockPos(111, 123, 92), new BlockPos(111, 120, 95))) {
                if (mc.level.getBlockState(pos).getBlock().equals(Blocks.SEA_LANTERN)) {
                    if(!targetsimonSaysButton.contains(pos)) targetsimonSaysButton.add(pos.immutable());
                    hasLantern = true;
                }
            }
            simonSaysButtonCount = temp;

            if (isDoingSimonSays && simonSaysButtonCount != 16 && lastSimonSaysButtonCount == 16 && (hasLantern || targetsimonSaysButton.size() >= 4)) {
                sendDungeonF7ChatMessage(ConfigManager.dungeonf7msgbotsimonsays[Mth.clamp(targetsimonSaysButton.size() - 1, 0, 4)].getValue());
                if(targetsimonSaysButton.size() >= 4 && !hasLantern) {
                    isDoingSimonSays = false;
                }
                targetsimonSaysButton.clear();
                ssCursor = 0;
            }
        } else if (currentStage == 3) {
            isDoingSimonSays = false;
            targetsimonSaysButton.clear();
            ssCursor = 0;
            simonSaysButtonCount = 0;
        }
        if (currentStage == 3) {
            boolean inArea = ToolList.getInstance().isEntityInArea(mc.player, new BlockPos(50, 115, 54), new BlockPos(58, 122, 57));
            if (inArea && !enteredGoldorCoreTunnel) {
                enteredGoldorCoreTunnel = true;
                if(!mc.player.isInvisible() && getHealth() > 0 && currentStage >= 3) sendDungeonF7ChatMessage(ConfigManager.dungeonf7msgbotcoretunnel.getValue());
            } else if(!inArea && enteredGoldorCoreTunnel) {
                enteredGoldorCoreTunnel = false;
            }
        }
        if(currentStage == 5) {
            int tempCount = 0;
            for (String s : ToolList.getInstance().fetchScoreboardLinesNoColor()) {
                if(s.contains("Dragon") && !s.contains("Dragons")) tempCount++;
            }
            if(stage5DragonCount != tempCount) {
                if(tempCount == 5) {
                    addStarRailNotification("五条凋零龙已生成! 请尽快击杀一条龙, 否则此次地牢将直接失败!", StarRailNotification.Type.warning);
                }
            }
            if(!(stage5DragonCount == 5 && (tempCount == 0))) stage5DragonCount = tempCount;
            if(getHealth() == 0 && tempCount == 0) stage5DragonCount = 0;

            boolean addedY = false;
            for (WitherDragonData dragon : witherDragons) {
                Entity entity = mc.level.getEntity(dragon.entityId);
                if(dragon.colorType == WitherDragonData.ColorType.GREEN && entity instanceof EnderDragon enderDragon) {
                    double moveY = enderDragon.oldPosition().subtract(enderDragon.position()).y();
                    if(moveY > 0) {
                        greenWitherDragonTotalDeltaY += moveY;
                        addedY = true;
                    }
                }
            }
            if(!addedY && greenWitherDragonTotalDeltaY > 0) {
                if(greenWitherDragonTotalDeltaY < 0.8) {
                    greenWitherDragonTotalDeltaY -= 0.02;
                } else {
                    greenWitherDragonTotalDeltaY *= 0.88;
                }
            }
            if(!greenWitherDragonDivingToPlayerNotification && greenWitherDragonTotalDeltaY > 0.6) {
                greenWitherDragonDivingToPlayerNotification = true;
                addStarRailNotification("§a绿色凋零龙§f正在进行俯冲攻击! 将其诱引到对应出生点或许可以更快击杀...", StarRailNotification.Type.warning);
            }
            if(greenWitherDragonTotalDeltaY <= 0) {
                greenWitherDragonDivingToPlayerNotification = false;
            }
        }

        if(getHealth() > 0 && currentStage >= 3) {
            for (BoundingBox area : stage3Areas) {
                if(area.isInside(mc.player.blockPosition())) {
                    if(!Objects.equals(stage3CurrentArea, area)) {
                        if(!mc.player.isInvisible()) {
                            if (Objects.equals(area, stage3Area2)) {
                                sendDungeonF7ChatMessage(ConfigManager.dungeonf7Stage3EnterArea2.getValue());
                            } else if (Objects.equals(area, stage3Area3)) {
                                sendDungeonF7ChatMessage(ConfigManager.dungeonf7Stage3EnterArea3.getValue());
                            } else if (Objects.equals(area, stage3Area4)) {
                                sendDungeonF7ChatMessage(ConfigManager.dungeonf7Stage3EnterArea4.getValue());
                            }
                        }
                        stage3CurrentArea = area;
                    }
                    break;
                }
            }
        }
        if(stage3CurrentArea != null && !stage3CurrentArea.isInside(mc.player.blockPosition())) {
            stage3CurrentArea = null;
        }

    }

    private void onWorldUnload(Minecraft mc, ClientLevel level) {
        f7Boss = null;
        f7BossTarget = null;
        currentStage = 0;
        visitedTerminalMsg.clear();
        isDoingSimonSays = false;
        targetsimonSaysButton.clear();
        ssCursor = 0;
        stage5CollectedLightningPoint.clear();
        dragonSpawnCountdown.clear();
        dragonTimerTick = 0;
    }

    private boolean stage1LaserFlag = false;
    private final Set<String> visitedTerminalMsg = new HashSet<>();

    private void onChat(Component component, boolean b) {
        String message = ToolList.getInstance().deleteColorCode(component.getString());
        if (message.equals("[BOSS] The Watcher: You have proven yourself. You may pass.")) {
            passWatcherFlag = true;
        }
        if(currentStage == 1) {
            if (message.equals("1/2 Energy Crystals are now active!")) {
                if(currentWeakness > 1) currentWeakness = 1;
            }
            if (message.equals("The Energy Laser is charging up!")) {
                stage1LaserFlag = true;
            }
        }
        if(currentStage == 2) {
            if(message.equals("[BOSS] Storm: Oof") || message.equals("[BOSS] Storm: Ouch, that hurt!")) {
                currentWeakness = 0;
            }
        }
        if(currentStage == 3) {
            if (!message.contains(">") && (message.contains("activated a terminal") || message.contains("activated a lever") || message.contains("completed a device"))) {
                if(!visitedTerminalMsg.contains(message)) {
                    visitedTerminalMsg.add(message);
                    remainTerminal--;
                }
            }
            if (message.contains("(7/7)") || message.contains("(8/8)")) visitedTerminalMsg.clear();
        }
        if(currentStage == 4) {
            if(message.equals("[BOSS] Necron: ARGH!")) {
                addStarRailNotification("Necron狂暴终止, 全力输出!", StarRailNotification.Type.success);
                isNecronUsingUltimateSkill = false;
            } else if(message.equals("[BOSS] Necron: Let's make some space!")) {
                delayTickExecutor.delayExec(() -> {
                    bossLockingHealthScale = getHealth() / getMaxHealth() - 0.2;
                }, 20);
            }
        }
        if(currentStage == 5) {
            if (Set.of(
                    "[BOSS] Wither King: Futile.",
                    "[BOSS] Wither King: You just made a terrible mistake!",
                    "[BOSS] Wither King: I am not impressed.",
                    "[BOSS] Wither King: Your skills have faded humans.").contains(message)) {
                addStarRailNotification("未在对应出生点击杀凋零龙, 未能对凋零王造成伤害!", StarRailNotification.Type.warning);
            }
            if (Set.of(
                    "[BOSS] Wither King: Foolish! That statue has already crumbled!",
                    "[BOSS] Wither King: The soul in that statue has already left."
            ).contains(message)) {
                addStarRailNotification("此凋零龙的灵魂已经消散, 无法再次对凋零王造成伤害...", StarRailNotification.Type.warning);
            }
        }
        if(message.contains(">") && message.contains("[SkyDiao]") && message.contains("(SS Leap)")) {
            stage3LeapTip = true;
        }

        if("[BOSS] Maxor: DON'T DISAPPOINT ME, I HAVEN'T HAD A GOOD FIGHT IN A WHILE.".equals(message)) {
            addStarRailNotification("通过反复获取两个能量水晶并分别置于两个充能台上激活激光!", StarRailNotification.Type.warning);
        }
        if((mc.getUser().getName() + " picked up an Energy Crystal!").equals(message)) {
            addStarRailNotification("你获取了一个水晶! 将其放置在充能台上!", StarRailNotification.Type.success);
        }
    }

    private long stormThunderFlagTime = 0;
    private int stormThunderAfterTipTick = 0;
    private final Object2LongMap<BlockPos> stage5CollectedLightningPoint = new Object2LongLinkedOpenHashMap<>();

    private boolean trackDragonLightning() {
        return currentStage == 5 && ConfigManager.f7DrawWitherDragonLightning.getValue();
    }

    private void collectLightning(BlockPos pos, BlockState state) {
        if (pos.getY() > 8 || state.getBlock() != Blocks.GLOWSTONE) return;
        // 批量更新会复用坐标，转到客户端线程后再写入渲染使用的表。
        BlockPos point = pos.immutable();
        ClientLevel level = mc.level;
        long time = System.currentTimeMillis();
        mc.execute(() -> {
            if (level != null && level == mc.level && trackDragonLightning()) {
                stage5CollectedLightningPoint.put(point, time);
            }
        });
    }

    private boolean onPacket(Packet<?> packet, PacketListener packetListener, PacketProcessor packetProcessor) {
        if(mc.level == null || !StatusManager.get().isInDungeon()) {
            return false;
        }
        if(packet instanceof ClientboundLevelParticlesPacket particlesPacket && isDragonSpawnParticle(particlesPacket)) {
            delayTickExecutor.delayExec(() -> onDragonSpawnParticle(particlesPacket), 0);
        }
        if(packet instanceof ClientboundAddEntityPacket addEntityPacket) {
            if (addEntityPacket.getType() == EntityTypes.ENDER_DRAGON) {
                delayTickExecutor.delayExec(() -> {
                    int id = addEntityPacket.getId();
                    for (WitherDragonData witherDragon : witherDragons) {
                        if(witherDragon.entityId == id) {
                            return;
                        }
                    }
                    Entity entity = mc.level.getEntity(id);
                    if(entity instanceof EnderDragon dragon) {
                        WitherDragonData.ColorType colorType = WitherDragonData.ColorType.guessColor(dragon, witherDragons);
                        if(colorType != null) {
                            witherDragons.removeIf(data -> data.colorType == colorType);
                            witherDragons.add(new WitherDragonData(id, colorType));
                        }
                    }
                }, 30);
            }
        }

        if (trackDragonLightning()) {
            if (packet instanceof ClientboundBlockUpdatePacket update) {
                collectLightning(update.getPos(), update.getBlockState());
            } else if (packet instanceof ClientboundSectionBlocksUpdatePacket updates) {
                updates.runUpdates(this::collectLightning);
            }
        }

        Map.Entry<String, StarRailNotification.Type> turnItToStarRailMsg = null;
        boolean cancelFlag = true;

        Component ic = ToolList.getInstance().tryGetTitleFromPacket(packet);
        if(ic == null) return false;
        String message = ToolList.getInstance().deleteColorCode(ic.getString());
        if(message.contains("enraged")) {
            turnItToStarRailMsg = new AbstractMap.SimpleEntry<>(message, StarRailNotification.Type.warning);
            currentWeakness = getMaxWeakness();
            if(CrowdinI18nManager.getCurrentLang() == CrowdinI18nManager.LangCode.chinese) {
                if (message.contains("Maxor")) {
                    turnItToStarRailMsg = new AbstractMap.SimpleEntry<>("Maxor陷入了狂暴, 其附近所有玩家将受到大量伤害!", StarRailNotification.Type.warning);
                    delayTickExecutor.delayExec(() -> {
                        bossLockingHealthScale = getHealth() / getMaxHealth();
                    }, 20);
                } else if (message.contains("Storm")) {
                    turnItToStarRailMsg = new AbstractMap.SimpleEntry<>("Storm陷入了狂暴, 其附近所有玩家将受到大量伤害!", StarRailNotification.Type.warning);
                    delayTickExecutor.delayExec(() -> {
                        bossLockingHealthScale = getHealth() / getMaxHealth() - 0.55;
                    }, 20);
                }
            }
        }
        if(
                message.contains("Energy") ||
                        message.contains("activated a terminal") || message.contains("activated a lever") || message.contains("completed a device") || message.contains("The gate") || message.contains("The Core entrance")
        ) {
            turnItToStarRailMsg = new AbstractMap.SimpleEntry<>(message, StarRailNotification.Type.success);
            if(CrowdinI18nManager.getCurrentLang() == CrowdinI18nManager.LangCode.chinese) {
                if(message.contains("1/2 Energy Crystals are now active!")) {
                    turnItToStarRailMsg = new AbstractMap.SimpleEntry<>("一个水晶已激活!", StarRailNotification.Type.success);
                } else if(message.contains("2/2 Energy Crystals are now active!")) {
                    turnItToStarRailMsg = new AbstractMap.SimpleEntry<>("两个水晶已激活, 激光即将进入充能完成!", StarRailNotification.Type.success);
                } else if(message.contains("The Energy Laser is charging up!")) {
                    bossLockingHealthScale -= 0.75;
                    turnItToStarRailMsg = new AbstractMap.SimpleEntry<>("激光已充能, 将Maxor牵引至红色信标柱处使其眩晕!", StarRailNotification.Type.success);
                } else if(message.contains("The Core entrance")) {
                    turnItToStarRailMsg = new AbstractMap.SimpleEntry<>("Goldor的金色核心入口已开启, 进入以解除Goldor的免疫状态!", StarRailNotification.Type.success);
                } else if(message.contains("The gate will open in 5 seconds!")) {
                    if(stage3BreakGateFlag) {
                        turnItToStarRailMsg = new AbstractMap.SimpleEntry<>("门将在5秒后开启, 可使用Superboom TNT或Archer的爆炸箭技能提前炸开...", StarRailNotification.Type.success);
                    } else {
                        turnItToStarRailMsg = new AbstractMap.SimpleEntry<>("门将在5秒后开启!", StarRailNotification.Type.success);
                    }
                    stage3BreakGateFlag = false;
                    stage3InGateCD = true;
                } else if(message.contains("The gate has been destroyed!")) {
                    if(stage3InGateCD) {
                        turnItToStarRailMsg = new AbstractMap.SimpleEntry<>("通往下一个区域的门已开启!", StarRailNotification.Type.success);
                    } else {
                        turnItToStarRailMsg = new AbstractMap.SimpleEntry<>("通往下一个区域的门已被摧毁, 完成当前区域所有终端来开启大门!", StarRailNotification.Type.success);
                    }
                    stage3BreakGateFlag = false;
                    stage3InGateCD = false;
                }
            }
        }
        if(message.contains("The Core entrance")) {
            ToolList.addThreadedTask(() -> {
                Thread.sleep(100);
                remainTerminal = 0;
                return null;
            });
        }
        if(currentStage == 2) {
            if(message.trim().matches("[2-7]")) {
                if(System.currentTimeMillis() - stormThunderFlagTime >= 1000) {
                    stormThunderFlagTime = System.currentTimeMillis();
                    stormThunderAfterTipTick = 50;
                    turnItToStarRailMsg = new AbstractMap.SimpleEntry<>("Storm正在准备释放致命落雷, 站在完整的柱子下以避免死亡!", StarRailNotification.Type.warning);
                    cancelFlag = false;
                }
            } else if(message.trim().equals("1")) {
                stormThunderFlagTime = 0;
            }
        }
        if(currentStage == 5) {
            if(message.contains("TNT")) {
                turnItToStarRailMsg = new AbstractMap.SimpleEntry<>(message, StarRailNotification.Type.warning);
                if (CrowdinI18nManager.getCurrentLang() == CrowdinI18nManager.LangCode.chinese) {
                    turnItToStarRailMsg = new AbstractMap.SimpleEntry<>("§c红色凋零龙§f正在准备释放超大TNT, 造成足够伤害以阻止TNT蓄力完成!", StarRailNotification.Type.warning);
                }
            }
        }

        if(turnItToStarRailMsg != null) {
            if (addStarRailNotification(turnItToStarRailMsg.getKey(), turnItToStarRailMsg.getValue())) {
                return cancelFlag;
            }
        }

        return false;
    }

    /**
     * 复刻 Odin 的凋零龙生成检测: 龙生成前 5 秒服务端会在生成点上方发送固定参数的 FLAME 粒子
     * (count = 20, y = 19, 分布 2x3x2, 速度为 0, 坐标为整数)。
     */
    private static boolean isDragonSpawnParticle(ClientboundLevelParticlesPacket packet) {
        return packet.count() == 20
                && packet.y() == 19.0
                && packet.particle().getType() == ParticleTypes.FLAME
                && packet.xDist() == 2f
                && packet.yDist() == 3f
                && packet.zDist() == 2f
                && packet.xMaxSpeed() == 0f
                && packet.yMaxSpeed() == 0f
                && packet.zMaxSpeed() == 0f
                && packet.x() % 1 == 0.0
                && packet.z() % 1 == 0.0;
    }

    private void onDragonSpawnParticle(ClientboundLevelParticlesPacket packet) {
        if(currentStage < 4) return;
        for (WitherDragonData.ColorType colorType : WitherDragonData.ColorType.values()) {
            if(!colorType.matchesSpawnParticle(packet.x(), packet.z())) continue;
            if(dragonSpawnCountdown.containsKey(colorType) || colorType.existOnScoreboard()) return;
            dragonSpawnCountdown.put(colorType, dragonTimerTick + 100);
            addStarRailNotification(colorType.colorCode + colorType.chineseName + "凋零龙§f即将生成!", StarRailNotification.Type.warning);
            return;
        }
    }

    private int getBossIndex(String bossName) {
        for (int i = 0; i < NAMES.length; i++) {
            if (ToolList.getInstance().deleteColorCode(bossName).contains(NAMES[i].getString())) {
                return i;
            }
        }
        return -1;
    }

    @Override
    public int getFloor() {
        return 7;
    }

}
