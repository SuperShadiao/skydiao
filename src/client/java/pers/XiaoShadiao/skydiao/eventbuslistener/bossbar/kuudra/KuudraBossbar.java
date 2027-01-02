package pers.XiaoShadiao.skydiao.eventbuslistener.bossbar.kuudra;

import it.unimi.dsi.fastutil.ints.IntIterator;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.ints.IntSet;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Hud;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.monster.Giant;
import net.minecraft.world.entity.monster.cubemob.MagmaCube;
import net.minecraft.world.entity.monster.zombie.Zombie;
import pers.XiaoShadiao.skydiao.config.ConfigManager;
import pers.XiaoShadiao.skydiao.eventbuslistener.bossbar.AbstractBossbarListener;
import pers.XiaoShadiao.skydiao.hud.CustomBossbar;
import pers.XiaoShadiao.skydiao.utils.StatusManager;
import pers.XiaoShadiao.skydiao.utils.ToolList;
import pers.XiaoShadiao.skydiao.utils.renderutils.CustomRenderPipeline;
import pers.XiaoShadiao.skydiao.utils.renderutils.RenderUtils;

import java.awt.*;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class KuudraBossbar extends AbstractBossbarListener {

    private static final Component displayName = Component.literal("Kuudra");
    public static final Identifier KUUDRA_ICON = Objects.requireNonNull(Identifier.tryBuild("skydiao", "textures/skyblock/boss/kuudra.png"));

    private static final Pattern SUPPLY_PATTERN = Pattern.compile("Rescue supplies \\((\\d+)/(\\d+)\\)");
    private static final Pattern BALLISTATE_PATTERN = Pattern.compile("Building Progress ([\\d.]+)%");
    private static final Pattern ENERGY_CHARGE_PATTERN = Pattern.compile("Energy Charge: ([\\d.]+)%");

    private MagmaCube bossEntity;

    private int supplyRetrieved = 0;
    private static final int MAX_SUPPLY_RETRIEVE = 6;
    private double ballistaFixProgress;
    private double ballistaChargeProgress;

    private int innerPhase;
    private double cacheHealth;
    private double cacheMaxHealth;

    private boolean isDead;

    private final IntSet supplyPositions = new IntOpenHashSet();

    @Override
    public String getListenerName() {
        return "KuudraBossbar";
    }

    @Override
    public void registerListeners() {
        ClientTickEvents.START_CLIENT_TICK.register(this::onTick);
        ClientReceiveMessageEvents.GAME.register(this::onChat);
        ClientReceiveMessageEvents.GAME_CANCELED.register(this::onChat);
        LevelRenderEvents.END_MAIN.register(this::onLastRender);
    }

    private void onLastRender(LevelRenderContext context) {
        if (mc.level == null || !"kuudra".equals(StatusManager.get().getMode())
                || !ConfigManager.kuudraSupplyESP.getValue()) return;

        RenderUtils.WorldRender wrLine = new RenderUtils.WorldRender(context, CustomRenderPipeline.THROUGH_WALLS_LINE);
        RenderUtils.WorldRender wrFill = new RenderUtils.WorldRender(context, CustomRenderPipeline.THROUGH_WALLS_FILL);

        IntIterator iterator = supplyPositions.intIterator();
        if (iterator.hasNext()) {
            int entityId = iterator.nextInt();
            boolean drawZombie = false;
            Entity entity = mc.level.getEntity(entityId);
            if(entity != null) {
                for (Zombie zombie : mc.level.getEntitiesOfClass(Zombie.class, entity.getBoundingBox().inflate(13))) {
                    if(zombie.isInvisible()) {
                        RenderUtils.renderESP(wrFill, zombie, 0, 0.6f, 1f, 0.5f, true);
                        RenderUtils.renderESP(wrLine, zombie, 0, 0.6f, 1f, 1f, false);
                        if(!drawZombie) {
                            drawZombie = true;
                            RenderUtils.renderTrace(wrLine, zombie, 0, 0.6f, 1f, 1f);
                        }
                    }
                }
                // RenderUtils.
                if(!drawZombie) {
                    RenderUtils.renderESP(wrLine, entity, 0, 0.6f, 1f, 1f, false);
                    RenderUtils.renderTrace(wrLine, entity, 0, 0.6f, 1f, 1f);
                }
            } else {
                iterator.remove();
            }
        }

        wrLine.finishDraw();
        wrFill.finishDraw();
    }

    private void onChat(Component component, boolean overlay) {
        String message = component.getString();

        switch (message) {
            case "[NPC] Elle: ARGH! All of the supplies fell into the lava! You need to retrieve them quickly!" -> innerPhase = 0;
            case "[NPC] Elle: Phew! The Ballista is finally ready! It should be strong enough to tank Kuudra's blows now!" -> innerPhase = 2;
            case "[NPC] Elle: What just happened!? Is this Kuudra's real lair?" -> innerPhase = 3;
            case "[NPC] Elle: POW! SURELY THAT'S IT! I don't think he has any more in him!" -> isDead = true;
        }
    }

    private void onTick(Minecraft mc) {
        boolean inKuudra = mc.level != null && "kuudra".equals(StatusManager.get().getMode());
        boolean showSupplies = inKuudra && ConfigManager.kuudraSupplyESP.getValue();
        if (!showSupplies && !supplyPositions.isEmpty()) supplyPositions.clear();
        if (!inKuudra) return;

        if(bossEntity != null && !ToolList.getInstance().isEntityOnWorld(bossEntity)) {
            bossEntity = null;
        } else {
            for (Entity entity : mc.level.entitiesForRendering()) {
                if(isKuudraEntity(entity) && Float.isFinite(((MagmaCube) entity).getMaxHealth())) {
                    bossEntity = (MagmaCube) entity;
                    setCurrentStarRailBossBar(this);
                    break;
                }
            }
        }

        if(bossEntity != null && innerPhase == 0) {
            for (String s : ToolList.getInstance().fetchScoreboardLinesNoColor()) {
                if(s.startsWith("Rescue supplies")) {
                    Matcher matcher = SUPPLY_PATTERN.matcher(s);
                    if(matcher.matches()) {
                        supplyRetrieved = Integer.parseInt(matcher.group(1));
                    }
                }
                if(s.startsWith("Protect Elle")) {
                    innerPhase = 1;
                }
            }
        }

        if(supplyRetrieved == MAX_SUPPLY_RETRIEVE) {
            innerPhase = 1;
        }
        boolean trackBallista = innerPhase == 1 || innerPhase == 2;
        boolean trackSupplies = showSupplies && (innerPhase == 0 || innerPhase == 2);
        if (!trackBallista && !trackSupplies) return;
        for (Entity entity : mc.level.entitiesForRendering()) {
            if (trackBallista) {
                if(entity instanceof ArmorStand armorStand) {
                    String name = ToolList.getInstance().deleteColorCode(armorStand.getName().getString()).trim();
                    if(name.startsWith("Building Progress")) {
                        Matcher matcher = BALLISTATE_PATTERN.matcher(name);
                        if (matcher.find()) {
                            ballistaFixProgress = Double.parseDouble(matcher.group(1));
                        }
                    } else if(name.startsWith("Energy Charge")) {
                        Matcher matcher = ENERGY_CHARGE_PATTERN.matcher(name);
                        if (matcher.find()) {
                            ballistaChargeProgress = Double.parseDouble(matcher.group(1));
                        }
                    }
                }
            }
            if (trackSupplies) {
                if(entity instanceof Giant giant && giant.isInvisible() && giant.getY() < 78) {
                    supplyPositions.add(giant.getId());
                }
            }
        }
    }

    private boolean isKuudraEntity(Entity e) {
        return e instanceof MagmaCube magmaCube && magmaCube.getSize() == 30;
    }

    @Override
    public int getStage() {
        return 1;
    }

    @Override
    public int getMaxStage() {
        return 1;
    }

    @Override
    public double getHealth() {
        if(bossEntity != null) {
            cacheHealth = bossEntity.getHealth();
        }
        if(isDead) {
            cacheHealth = 0;
        }
        return cacheHealth;
    }

    @Override
    public double getMaxHealth() {
        if(bossEntity != null) {
            cacheMaxHealth = bossEntity.getMaxHealth();
        }
        return cacheMaxHealth;
    }

    @Override
    public Color getPowerUpColor() {
        if(innerPhase == 0) {
            return Color.ORANGE;
        } else if(innerPhase == 1) {
            return Color.YELLOW;
        }
        return super.getPowerUpColor();
    }

    @Override
    public boolean hasWeakness() {
        return false;
    }

    @Override
    public int getWeakness() {
        return 0;
    }

    @Override
    public int getMaxWeakness() {
        return 0;
    }

    @Override
    public Identifier getHeadIcon() {
        return KUUDRA_ICON;
    }

    @Override
    public boolean isImmune() {
        return innerPhase < 2;
    }

    @Override
    public boolean isPowerUpAvaliable() {
        return innerPhase <= 2;
    }

    @Override
    public boolean isPowerUp() {
        return !(innerPhase <= 1 || getPowerUp() != getMaxPowerUp());
    }

    @Override
    public Identifier getPowerUpPotionIcon() {
        if(innerPhase == 0) {
            return Hud.getMobEffectSprite(MobEffects.HASTE);
        } else if(innerPhase == 1) {
            return Hud.getMobEffectSprite(MobEffects.HASTE);
        } else {
            return Hud.getMobEffectSprite(MobEffects.STRENGTH);
        }
    }

    @Override
    public int getPowerUp() {
        if(innerPhase == 0) {
            return supplyRetrieved;
        } else if(innerPhase == 1) {
            return (int) ballistaFixProgress;
        } else if(ballistaChargeProgress == 2) {
            return (int) ballistaChargeProgress;
        }
        return 0;
    }

    @Override
    public CustomBossbar.PowerUpStyle getPowerUpStyle() {
        return !isPowerUp() ? CustomBossbar.PowerUpStyle.CHARGING : CustomBossbar.PowerUpStyle.READY;
    }

    @Override
    public int getMaxPowerUp() {
        if(innerPhase == 0) {
            return MAX_SUPPLY_RETRIEVE;
        } else if(innerPhase == 1 || innerPhase == 2) {
            return 100;
        }
        return 0;
    }

    @Override
    public CustomBossbar.PowerUpTextState getPowerUpTextState() {
        return innerPhase == 0 ? CustomBossbar.PowerUpTextState.NUMBER_WITH_MAX : CustomBossbar.PowerUpTextState.PERCENT;
    }

    @Override
    public boolean isBattleOver() {
        return false;
    }

    @Override
    public void onBattleOver() {

    }

    @Override
    public LivingEntity getTargetEntity() {
        return bossEntity;
    }

    @Override
    public Component getDisplayName() {
        return displayName;
    }

    @Override
    public void onStageEnter(int stage) {
        innerPhase = 0;
        supplyRetrieved = 0;
        ballistaFixProgress = 0;
        ballistaChargeProgress = 0;
        isDead = false;
    }

    @Override
    public boolean shouldNotRenderOtherBoss(LivingEntity e) {
        return false;
    }

    @Override
    public boolean shouldXRayBoss() {
        return innerPhase >= 2;
    }

}
