package pers.XiaoShadiao.skydiao.eventbuslistener;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLevelEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import pers.XiaoShadiao.skydiao.utils.ToolList;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class E2AMappingListener extends AbstractListener {

    public static final Pattern timeMatcher = Pattern.compile("[\\d]+:[\\d]+");
    public boolean toggleRecord = true;

    private int tickCount = 0;
    private final E2AMapping e2aMapping = new E2AMapping();

    @Override
    public String getListenerName() {
        return "E2AMappingListener";
    }

    @Override
    public void registerListeners() {
        ClientTickEvents.START_CLIENT_TICK.register(this::onClientTick);
        ClientLevelEvents.AFTER_CLIENT_LEVEL_CHANGE.register(this::onWorldUnload);
    }

    private void onWorldUnload(Minecraft minecraft, ClientLevel clientLevel) {
        e2aMapping.clear();
        toggleRecord = true;
    }

    private void onClientTick(Minecraft mc) {
        e2aMapping.selfCleaningAndUpdate();
        if(mc.level != null && toggleRecord) {

            // 获取所有盔甲架实体
            java.util.List<ArmorStand> armorStands = new java.util.ArrayList<>();
            java.util.List<ArmorStand> armorStandsForBoss = new java.util.ArrayList<>();
            java.util.List<ArmorStand> armorStandsForBossType = new java.util.ArrayList<>();
            for (Entity entity : mc.level.entitiesForRendering()) {
                if (entity instanceof ArmorStand armorStand) {
                    // 跳过已被绑定的盔甲架
                    if (!armorStand.hasCustomName() || getLivingEntity(armorStand) != null) {
                        continue;
                    }
                    String name = armorStand.getName().getString();
                    if (name.contains("by:") || name.contains("%") || name.contains("Bleed:") || !name.contains(" ")) {
                        continue;
                    }
                    if (name.contains("BOSS")) {
                        armorStandsForBossType.add(armorStand);
                        continue;
                    }
                    Matcher matcher = timeMatcher.matcher(name);
                    if (matcher.find()) {
                        armorStandsForBoss.add(armorStand);
                        continue;
                    }
                    // System.out.println(armorStand.getName().getString());
                    armorStands.add(armorStand);
                }
            }
            // 为每个非盔甲架实体找到最近的盔甲架
            for (Entity entity : mc.level.entitiesForRendering()) {

                MobInfo info = null;
                // 跳过盔甲架本身
                infoLabel: {
                    if (entity instanceof ArmorStand || entity == mc.player) {
                        continue;
                    }

                    // 跳过已经是映射中的实体
                    if (entity instanceof LivingEntity livingEntity) {
                        info = getMobInfo(livingEntity);
                        if (info != null) {
                            break infoLabel;
                        }
                        if (Double.isInfinite(livingEntity.getMaxHealth())) {
                            continue;
                        }
                    }

                    // 查找距离0.5内最近的未绑定盔甲架
                    ArmorStand closestArmorStand = null;
                    double minDistance = 1;

                    double currentDistance = Integer.MAX_VALUE;
                    for (ArmorStand armorStand : armorStands) {
                        double distance = getXZDistance(entity, armorStand);
                        if (distance <= minDistance && armorStand.getY() + 2 >= entity.getY() &&
                                (closestArmorStand == null || distance < currentDistance)) {
                            currentDistance = distance;
                            closestArmorStand = armorStand;
                        }
                    }

                    // 如果找到了符合条件的盔甲架，建立绑定
                    if (closestArmorStand != null && entity instanceof LivingEntity livingEntity) {
                        if(livingEntity.getHealth() < 2E9 || Float.isFinite(livingEntity.getMaxHealth()) || livingEntity.isInvisible()) {
                            info = e2aMapping.addMapping(livingEntity, closestArmorStand);
                            armorStands.remove(closestArmorStand);
                        } else {
                            // logger.info(livingEntity.getHealth() + "/" + livingEntity.getMaxHealth());
                        }
                    }
                }

                if(info != null) {
                    double currentDistance = Integer.MAX_VALUE;
                    double minDistance = 1;
                    ArmorStand closestArmorStandForBoss = null;
                    for (ArmorStand armorStand : armorStandsForBoss) {
                        double distance = getXZDistance(entity, armorStand);
                        if (distance <= minDistance && armorStand.getY() + 1 >= entity.getY() &&
                                (closestArmorStandForBoss == null || distance < currentDistance)) {
                            currentDistance = distance;
                            closestArmorStandForBoss = armorStand;
                        }
                    }
                    if (closestArmorStandForBoss != null) {
                        info.armorStandForBoss = closestArmorStandForBoss;
                    }

                    currentDistance = Integer.MAX_VALUE;
                    ArmorStand closestArmorStandForBossType = null;
                    for (ArmorStand armorStand : armorStandsForBossType) {
                        double distance = getXZDistance(entity, armorStand);
                        if (distance <= minDistance && armorStand.getY() + 1 >= entity.getY() &&
                                (closestArmorStandForBossType == null || distance < currentDistance)) {
                            currentDistance = distance;
                            closestArmorStandForBossType = armorStand;
                        }
                    }
                    if (closestArmorStandForBossType != null) {
                        info.armorStandForBossType = closestArmorStandForBossType;
                    }
                }

            }
        }
    }

    public ArmorStand getArmorStand(LivingEntity e) {
        MobInfo mobInfo = getMobInfo(e);
        return mobInfo == null ? null : mobInfo.armorStand;
    }

    public LivingEntity getLivingEntity(ArmorStand a) {
        return e2aMapping.getLivingEntity(a);
    }

    public MobInfo getMobInfo(LivingEntity e) {
        if(e == null) return null;

        if(e.getVehicle() == null && e.getPassengers().isEmpty()) {
            return e2aMapping.getMobInfo(e);
        }

        for (Entity entity : flatPassagers(e)) {
            if(entity instanceof LivingEntity livingEntity) {
                MobInfo mobInfo = e2aMapping.getMobInfo(livingEntity);
                if(mobInfo != null) return mobInfo;
            }
        }
        return null;
    }

    private Iterable<Entity> flatPassagers(LivingEntity entity) {
        return flatPassagers(entity, null);
    }

    private Iterable<Entity> flatPassagers(LivingEntity entity, Entity from) {
        if(entity == null) return null;

        Entity rootVehicle = from == null ? entity.getRootVehicle() : from;

        return () -> new Iterator<>() {
            boolean isIterateSelf = true;
            Entity next = null;

            List<Entity> currentPassengerList = null;
            int passengerIndex = 0;
            Iterator<Entity> currentIterator = null;

            @Override
            public boolean hasNext() {
                updateNext();
                return next != null;
            }

            private boolean consumed = true;

            private void updateNext() {
                if(!consumed) return;
                consumed = false;

                if(isIterateSelf) {
                    isIterateSelf = false;
                    next = rootVehicle;
                } else {
                    if(currentPassengerList == null) {
                        currentPassengerList = rootVehicle.getPassengers();
                    }
                    if(currentIterator != null && currentIterator.hasNext()) {
                        next = currentIterator.next();
                    } else {
                        do {
                            if(currentIterator != null) passengerIndex++;
                            if (passengerIndex < currentPassengerList.size()) {
                                currentIterator = flatPassagers(entity, currentPassengerList.get(passengerIndex)).iterator();
                                if(currentIterator.hasNext()) {
                                    next = currentIterator.next();
                                    break;
                                }
                            } else {
                                next = null;
                                break;
                            }
                        } while(true);
                    }
                }
            }

            @Override
            public Entity next() {
                if(!hasNext()) {
                    throw new NoSuchElementException("您, 实体已经被你榨干了, 没有东西给你压榨了");
                }
                consumed = true;
                return next;
            }
        };
    }

    public static class E2AMapping {
        private final Map<LivingEntity, ArmorStand> e2a = new HashMap<>();
        private final Map<ArmorStand, LivingEntity> a2e = new HashMap<>();
        private final Map<LivingEntity, MobInfo> e2Info = new HashMap<>();

        public MobInfo addMapping(LivingEntity e, ArmorStand a) {
            if(e == null || a == null) return null;
            e2a.put(e, a);
            a2e.put(a, e);
            MobInfo mobInfo = new MobInfo();
            mobInfo.theEntity = e;
            mobInfo.armorStand = a;
            mobInfo.health = e.getHealth();
            mobInfo.maxHealth = Math.max(e.getMaxHealth(), Math.max(mobInfo.health, mobInfo.maxHealth));
            mobInfo.hasHittingAttr = false;
            mobInfo.hit = -1;
            mobInfo.maxHit = -1;
            mobInfo.isBoss = false;
            e2Info.put(e, mobInfo);
            return mobInfo;
        }

        public void clear() {
            e2a.clear();
            a2e.clear();
        }

        public void selfCleaningAndUpdate() {
            e2a.entrySet().removeIf(entry -> {
                boolean flag = mc.level == null || (!ToolList.getInstance().isEntityOnWorld(entry.getKey()) || !ToolList.getInstance().isEntityOnWorld(entry.getValue()) || getXZDistance(entry.getKey(), entry.getValue()) >= 2);
                if(flag) a2e.remove(entry.getValue());
                return flag;
            });
            // a2e.entrySet().removeIf(entry -> mc.level == null || (!ToolList.getInstance().isEntityOnWorld(entry.getKey()) || !ToolList.getInstance().isEntityOnWorld(entry.getValue()) || getXZDistance(entry.getKey(), entry.getValue()) >= 2));

            e2Info.entrySet().removeIf(entry -> mc.level == null || !e2a.containsKey(entry.getKey()) || !ToolList.getInstance().isEntityOnWorld(entry.getKey()));
            e2Info.forEach((key, mobInfo) -> {
                mobInfo.health = key.getHealth();
                mobInfo.maxHealth = Math.max(key.getMaxHealth(), Math.max(mobInfo.health, mobInfo.maxHealth));
                mobInfo.theEntity = key;

                if(mobInfo.armorStand != null) {
                    if(mobInfo.armorStandForBoss != null) {
                        if(getXZDistance(key, mobInfo.armorStandForBoss) >= 1) {
                            mobInfo.armorStandForBoss = null;
                        }
                    }
                    if(mobInfo.armorStandForBossType != null) {
                        if(getXZDistance(key, mobInfo.armorStandForBossType) >= 1) {
                            mobInfo.armorStandForBossType = null;
                        }
                    }
                }
            });
        }

        public ArmorStand getArmorStand(LivingEntity e) {
            if(e == null) return null;
            return e2a.get(e);
        }

        public MobInfo getMobInfo(LivingEntity e) {
            if(e == null) return null;
            return e2Info.get(e);
        }

        public LivingEntity getLivingEntity(ArmorStand a) {
            if(a == null) return null;
            return a2e.get(a);
        }
    }

    private static double getXZDistance(Entity e1, Entity e2) {
        return Math.sqrt((e1.getX() - e2.getX()) * (e1.getX() - e2.getX()) + (e1.getZ() - e2.getZ()) * (e1.getZ() - e2.getZ()));
    }

    private double getYDistance(Entity e1, Entity e2) {
        return Math.abs(e1.getY() - e2.getY());
    }

    public static class MobInfo {
        public LivingEntity theEntity;
        public ArmorStand armorStand;
        public double maxHealth;
        public double health;
        public int hit;
        public int maxHit;
        public boolean isBoss;
        public ArmorStand armorStandForBoss;
        public ArmorStand armorStandForBossType;
        public boolean hasHittingAttr;

        public String toString() {
            return health + "/" + maxHealth;
        }

        public void replaceWith(MobInfo mobInfo) {
            this.theEntity = mobInfo.theEntity;
            this.armorStand = mobInfo.armorStand;
            this.maxHealth = mobInfo.maxHealth;
            this.health = mobInfo.health;
            this.hit = mobInfo.hit;
            this.maxHit = mobInfo.maxHit;
            this.isBoss = mobInfo.isBoss;
            this.armorStandForBoss = mobInfo.armorStandForBoss;
            this.hasHittingAttr = mobInfo.hasHittingAttr;
        }
    }

}