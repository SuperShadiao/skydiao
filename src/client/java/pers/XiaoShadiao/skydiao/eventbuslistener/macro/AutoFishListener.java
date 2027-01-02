package pers.XiaoShadiao.skydiao.eventbuslistener.macro;

import it.unimi.dsi.fastutil.ints.IntIterator;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLevelEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.network.PacketListener;
import net.minecraft.network.PacketProcessor;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundMoveEntityPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.network.protocol.game.VecDelta;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import pers.XiaoShadiao.skydiao.config.ConfigManager;
import pers.XiaoShadiao.skydiao.eventbuslistener.AbstractListener;
import pers.XiaoShadiao.skydiao.eventbuslistener.E2AMappingListener;
import pers.XiaoShadiao.skydiao.eventbuslistener.fishing.AbstractFishingListener;
import pers.XiaoShadiao.skydiao.fabriccustomevent.CustomFabricEvents;
import pers.XiaoShadiao.skydiao.hud.XSDHUD;
import pers.XiaoShadiao.skydiao.mixin.client.MixinFishHookEntityHookedAccessor;
import pers.XiaoShadiao.skydiao.utils.PartyManager;
import pers.XiaoShadiao.skydiao.utils.StatusManager;
import pers.XiaoShadiao.skydiao.utils.ToolList;
import pers.XiaoShadiao.skydiao.utils.playerinput.InputSimulator;
import pers.XiaoShadiao.skydiao.utils.renderutils.CustomRenderPipeline;
import pers.XiaoShadiao.skydiao.utils.renderutils.RenderUtils;

import java.util.*;
import java.util.function.Consumer;

public class AutoFishListener extends AbstractFishingListener implements IMacro {

    private static final double MAX_SIMULATE_OFFSET = 1.2;
    public boolean mythicalFishModeFlag;
    public boolean mythicalFishMode;

    private long lastThrowTime;

    private final AntiAFKThread antiAFKMove = new AntiAFKThread(AntiAFKThread.MOVE);
    private final AntiAFKThread antiAFKJump = new AntiAFKThread(AntiAFKThread.JUMP);
    private final AntiAFKThread antiAFKRotation = new AntiAFKThread(AntiAFKThread.ROTATION);
    private final AntiAFKThread antiAFKExchangeAirMode = new AntiAFKThread(AntiAFKThread.EXCHANGE_AIR);
    private final LotusAtollJumpKeeper lotusAtollJumpKeeper = new LotusAtollJumpKeeper();

    private int catchFishCount;
    private int remainUseFlayCatchFishCount;

    private boolean isEmergencyStopped;
    private int fishHookOnGroundTick;
    private int fishHookOnGroundCount;

    class AntiAFKThread extends Thread {

        public static final int
                JUMP = 0,
                MOVE = 1,
                ROTATION = 2,
                EXCHANGE_AIR = 3
                        ;

        private final int type;
        private boolean flag;
        public boolean sneakFlag;

        AntiAFKThread(int type) {
            setName("AutoFish AntiAFK Thread");
            start();

            this.type = type;
        }

        @Override
        public void run() {

            while(true) {
                try {
                    try {
                        Thread.sleep(Long.MAX_VALUE);
                    } catch (InterruptedException e) {
                    }
                    ToolList.getInstance().log.info("AntiAFK called");
                    try {
                        Thread.sleep((4000 + ToolList.getInstance().random.nextInt(3500) + ToolList.getInstance().random.nextInt(500)) / (type == EXCHANGE_AIR ? 6 : 1));
                    } catch (InterruptedException e) {
                    }

                    if (shouldContinueRun()) {
                        if (type == MOVE) {
                            Consumer<Boolean> key = (flag = !flag) ? InputSimulator::setLeft : InputSimulator::setRight;

                            InputSimulator.setShift(true);

                            try {
                                Thread.sleep(500);
                            } catch (InterruptedException e) {
                            }
                            boolean pressed = shouldContinueRun();
                            if (pressed) key.accept(true);

                            try {
                                Thread.sleep(1500);
                            } catch (InterruptedException e) {
                            }

                            if (pressed) key.accept(false);

                            try {
                                Thread.sleep(1000);
                            } catch (InterruptedException e) {
                            }
                            InputSimulator.setShift(false);
                        } else if (type == JUMP) {
                            try {
                                Thread.sleep(1000);
                            } catch (InterruptedException e) {
                            }

                            if (shouldContinueRun())
                                InputSimulator.setJump(true);

                            try {
                                Thread.sleep(500);
                            } catch (InterruptedException e) {
                            }

                            InputSimulator.setJump(false);
                        } else if (type == ROTATION) {

                            float tempP = InputSimulator.getPlayerPitch();
                            float tempY = InputSimulator.getPlayerYaw();

                            try {
                                Thread.sleep(1000);
                            } catch (InterruptedException e) {
                            }

                            float afterChangePitch = tempP + 1.3453f * ToolList.getInstance().random.nextInt(3) * (ToolList.getInstance().random.nextBoolean() ? 1 : -1);
                            float afterChangeYaw = tempY + 1.3453f * ToolList.getInstance().random.nextInt(3) * (ToolList.getInstance().random.nextBoolean() ? 1 : -1);
                            if (shouldContinueRun()) {
                                InputSimulator.setPlayerPitch(afterChangePitch);
                            }
                            if (shouldContinueRun()) {
                                InputSimulator.setPlayerYaw(afterChangeYaw);
                            }

                            try {
                                Thread.sleep(2000 + ToolList.getInstance().random.nextInt(3000));
                            } catch (InterruptedException e) {
                            }

                            if (Math.abs(afterChangePitch - InputSimulator.getPlayerPitch()) > 15 || Math.abs(afterChangeYaw - InputSimulator.getPlayerYaw()) % 360 > 15) {
                                return;
                            }

                            if (shouldContinueRun())
                                InputSimulator.setPlayerPitch(tempP);
                            if (shouldContinueRun())
                                InputSimulator.setPlayerYaw(tempY);

                        } else if(type == EXCHANGE_AIR) {
                            while (shouldContinueRun() && mc.player.isUnderWater()) {
                                InputSimulator.setJump(true);
                                try {
                                    Thread.sleep(100);
                                } catch (InterruptedException e) {
                                }
                            }
                            InputSimulator.setJump(false);
                            if(shouldContinueRun() && ConfigManager.autoFishAutoDiving.getValue()) {
                                while (shouldContinueRun() && !mc.player.onGround()) {
                                    InputSimulator.setShift(true);
                                    try {
                                        Thread.sleep(100);
                                    } catch (InterruptedException e) {
                                    }
                                }
                                InputSimulator.setShift(false);
                            }
                        }
                    }
                } catch (Exception e) {

                }

            }
        }

        private boolean shouldContinueRun() {
            return ConfigManager.autoFish.getValue() && isHoldingFishRod() && !InputSimulator.isInventoryOpen();
        }
    }

    class LotusAtollJumpKeeper extends Thread {

        LotusAtollJumpKeeper() {
            setName("Lotus Atoll Jump Keeper");

            start();
        }

        @Override
        public void run() {
            while(true) {
                try {
                    try {
                        Thread.sleep(Long.MAX_VALUE);
                    } catch (InterruptedException e) {
                    }
                    if (!shouldKeepJumping()) continue;
                    ToolList.printChatMessage(Component.literal("§a[小沙雕] 保持跳跃已激活, 若要关闭可在设置里的自动类关闭!"));
                    while (shouldKeepJumping()) {
                        try {
                            Thread.sleep(1000);
                        } catch (InterruptedException e) {
                        }
                        if (shouldKeepJumping()) InputSimulator.setJump(true);
                    }

                    InputSimulator.setJump(false);
                } catch (Exception e) {

                }

            }
        }

    }

    private boolean shouldKeepJumping() {
        return ConfigManager.autoFish.getValue() && ConfigManager.lotusAtollAutofishKeepJump.getValue()
                && isInLotusAtoll() && isHoldingFishRod() && !isEmergencyStopped;
    }

    private boolean isThreadWorking;

    private void triggerFishHook() {
        if(System.currentTimeMillis() - lastThrowTime < ConfigManager.autofishDelayRetraction.getValue()) return;
        if(!isThreadWorking) this.interrupt();
    }

    @Override
    public void run() {
        while (true) {
            lastThrowTime = System.currentTimeMillis();
            isThreadWorking = false;
            try { Thread.sleep(Long.MAX_VALUE); } catch (InterruptedException e) {}
            try {
                executeThread();
            } catch (Throwable e) {
                e.printStackTrace();
            }
        }
    }

    private int fishTriggeredCount;

    private void executeThread() {

        isReady = false;
        isThreadWorking = true;
        if (!ConfigManager.autoFish.getValue()) return;
        if (isEmergencyStopped) {
            ensureHookUnsummoned();
            ToolList.printChatMessage(Component.literal("§a[小沙雕] §c当前自动钓鱼处于急停状态, 脱离AFK状态后将自动重新启用"));
            return;
        }
        if (ConfigManager.lotusAtollAutofishKeepJump.getValue() && isInLotusAtoll()) {
            lotusAtollJumpKeeper.interrupt();
        }
        if (InputSimulator.isInventoryOpen() || "kuudra".equals(StatusManager.get().getMode())) return;
        if (ToolList.getInstance().random.nextInt(3) == 1) {
            if(ConfigManager.autoFishAutoJump.getValue()) antiAFKJump.interrupt();
        } else if(ToolList.getInstance().random.nextInt(10) == 5) {
            if(ConfigManager.autoFishAutoMove.getValue()) antiAFKMove.interrupt();
        }
        if(catchFishCount++ % (2 + ToolList.getInstance().random.nextInt(2)) == 0) {
            if(ConfigManager.autoFishAutoRotation.getValue()) antiAFKRotation.interrupt();
        }
        if(mc.player.onGround() &&
                ConfigManager.autoFishAutoExchangeAirMode.getValue() &&
                mc.player.isUnderWater() &&
                1d * mc.player.getAirSupply() / mc.player.getMaxAirSupply() < ConfigManager.autoFishAutoExchangeAirThreshold.getValue()
        ) {
            antiAFKExchangeAirMode.interrupt();
        }

        fishTriggeredCount++;
        if(remainUseFlayCatchFishCount > 0) remainUseFlayCatchFishCount--;
        activeThisMacro();
        try {
            double random = Math.abs(Math.sin(System.currentTimeMillis() / 1000d));
            Thread.sleep((long) (20 * random * random));
            if(fishTriggeredCount > 12 && ToolList.getInstance().random.nextInt(10) == 5) {
                fishTriggeredCount = 0;
                Thread.sleep((long) (150 * random));
            }
        } catch (InterruptedException e) {

        }
        if (!ConfigManager.autoFish.getValue()) return;
        logger.info("收杆...");
        InputSimulator.singleRightClick();

        if(ConfigManager.autoFishAutoFlay.getValue()) {
            boolean shouldUseFlay = false;

            if(!ConfigManager.autoFishAutoFlayTimingMode.getValue()) {
                shouldUseFlay = true;
            } else if(ConfigManager.autoFishAutoFlayTimingAlwaysEnableInIsle.getValue() && isInIsle()) {
                shouldUseFlay = true;
            } else {
                boolean hasBigFishNearby = false;
                IntIterator iterator = fishingBigMobRenderListener.getBigMobEntities().iterator();
                while (iterator.hasNext()) {
                    int entityId = iterator.nextInt();
                    Entity entity = mc.level.getEntity(entityId);
                    if (entity != null) {
                        HitResult hitResult = ToolList.getInstance().predictPlayerAimBlock(mc.player.getEyePosition(), entity.getEyePosition());
                        if(!(hitResult instanceof BlockHitResult blockHitResult && blockHitResult.getType() == HitResult.Type.BLOCK)) {
                            hasBigFishNearby = true;
                            break;
                        }
                    }
                }
                boolean partyFlag = !PartyManager.isInParty();
                if(!partyFlag) {
                    Boolean disable2 = ConfigManager.autoFishAutoFlayTimingDisableInPartyIfBigFishNearby.getValue();
                    Boolean disable1 = ConfigManager.autoFishAutoFlayTimingDisableInParty.getValue();
                    if (!disable1) {
                        partyFlag = true;
                    } else if (disable2) {
                        partyFlag = !hasBigFishNearby;
                    }
                }
                if(partyFlag) {
                    if(ConfigManager.autoFishAutoFlayTimingUseIfBigFishNearby.getValue() && hasBigFishNearby) {
                        shouldUseFlay = true;
                    } else if(ConfigManager.autoFishAutoFlayTimingCatch.getValue()) {
                        if(remainUseFlayCatchFishCount <= 0) {
                            shouldUseFlay = true;
                            int min = ConfigManager.autoFishAutoFlayTimingCatchMinTime.getValue();
                            int max = ConfigManager.autoFishAutoFlayTimingCatchMaxTime.getValue();

                            if(min > max) {
                                int temp = max;
                                max = min;
                                min = temp;
                            }

                            remainUseFlayCatchFishCount = ToolList.getInstance().random.nextInt(min, max + 1);
                        }
                    } else {
                        shouldUseFlay = true;
                    }
                }
            }

            if(shouldUseFlay) {
                int flaySlot = -1;
                for (int i = 0; i < 9; i++) {
                    ItemStack item = mc.player.getInventory().getItem(i);
                    if (isFlay(item)) {
                        flaySlot = i;
                        break;
                    }
                }

                if (flaySlot != -1) {
                    Integer minUse = ConfigManager.autoFishAutoFlayMinUse.getValue();
                    Integer maxUse = ConfigManager.autoFishAutoFlayMaxUse.getValue();

                    if(minUse > maxUse) {
                        int temp = maxUse;
                        maxUse = minUse;
                        minUse = temp;
                    }

                    int useCount = ToolList.getInstance().random.nextInt(minUse, maxUse + 1);

                    while (true) {
                        try {
                            Thread.sleep(100 + ToolList.getInstance().random.nextInt(40));
                            break;
                        } catch (InterruptedException e) {
                        }
                    }
                    if (!ConfigManager.autoFish.getValue()) return;
                    int originalSlot = InputSimulator.getCurrentItemSlotIndex();
                    InputSimulator.switchItem(flaySlot);
                    while (true) {
                        try {
                            Thread.sleep(100 + ToolList.getInstance().random.nextInt(40));
                            break;
                        } catch (InterruptedException e) {
                        }
                    }
                    while (true) {
                        if (!ConfigManager.autoFish.getValue()) {
                            if (InputSimulator.getCurrentItemSlotIndex() == flaySlot) InputSimulator.switchItem(originalSlot);
                            return;
                        }
                        if (useCount > 0) {
                            useCount--;
                            InputSimulator.singleRightClick();
                            if (useCount > 0) {
                                try {
                                    Thread.sleep(620 + ToolList.getInstance().random.nextInt(100));
                                } catch (InterruptedException e) {
                                }
                            }
                        } else {
                            try {
                                Thread.sleep(150 + ToolList.getInstance().random.nextInt(60));
                            } catch (InterruptedException e) {
                            }
                            InputSimulator.switchItem(originalSlot);
                            break;
                        }
                    }
                }
            }
        }

        while(true) {
            try {
                Thread.sleep(200 + ToolList.getInstance().random.nextInt(280));
                Thread.sleep(ConfigManager.autofishrethrowhookdelay.getValue());
                break;
            } catch (InterruptedException e) {

            }
        }

        if (!ConfigManager.autoFish.getValue()) return;
        logger.info("抛竿...");
        InputSimulator.singleRightClick();

        if(!StatusManager.get().isInSkyblock()) {
            for (int i = 0; i < 20; i++) {
                if (!ConfigManager.autoFish.getValue()) return;
                if (mythicalFishModeFlag) break;
                try {
                    Thread.sleep(100);
                } catch (InterruptedException e) {
                }
            }

            if (mythicalFishModeFlag) {
                mythicalFishModeFlag = false;
                mythicalFishMode = true;
                int count = 0;
                int currentCount = 10;
                FishingHook fishEntityFlag = mc.player.fishing;
                while (mythicalFishMode && mc.player != null && isHoldingFishRod()) {

                    try {
                        Thread.sleep(100);
                    } catch (InterruptedException e) {
                    }
                    count++;

                    if (!ConfigManager.autoFish.getValue()) return;
                    FishingHook fishEntity = mc.player.fishing;
                    if (fishEntity != fishEntityFlag) {
                        mythicalFishMode = false;
                        break;
                    }
                    List<ArmorStand> fish = mc.level.getEntitiesOfClass(ArmorStand.class, fishEntity.getBoundingBox().inflate(1.1));
                    fish.sort(Comparator.comparingDouble(e -> e.distanceTo(fishEntity)));
                    boolean flag = false;

                    for (ArmorStand e : fish) {
                        Component component = e.getName();
                        String nameNoColor = ToolList.getInstance().deleteColorCode(component.getString());
                        if (nameNoColor.matches("\\[\\|+\\]")) {
                            for (Component c : component.getSiblings()) {
                                String name = Optional.of(c.getStyle()).map(Style::getColor).map(TextColor::toString).orElse("");
                                if (name.equals("red")) {
                                    if (count != 0 && count % currentCount == 0) {
                                        currentCount = 7 + ToolList.getInstance().random.nextInt(6);
                                        count = 0;
                                        flag = true;
                                    } else {
                                        flag = false;
                                        break;
                                    }
                                    ;
                                }
                                if (name.equals("green")) {
                                    flag = true;
                                }
                            }

                        }
                    }
                    if (flag) {
                        InputSimulator.singleRightClick();
                    }
                }

                try {
                    Thread.sleep(1000);
                } catch (InterruptedException e) {

                }
                ensureHookSummoned();
            }
        }

        try {
            Thread.sleep(1000);
        } catch (InterruptedException e) {

        }
        ensureHookSummoned();
    }

    private void ensureHookSummoned() {
        while(ConfigManager.autoFish.getValue() && isHoldingFishRod() && mc.player != null && mc.player.fishing == null) {
            logger.info("鱼钩未抛出, 重新抛出...");
            InputSimulator.singleRightClick();
            try {
                Thread.sleep(500 + ToolList.getInstance().random.nextInt(500));
            } catch (InterruptedException e) {

            }
        }
    }

    private void ensureHookUnsummoned() {
        while(ConfigManager.autoFish.getValue() && isHoldingFishRod() && mc.player != null && mc.player.fishing != null) {
            logger.info("当前急停已启动, 但鱼钩处于抛出状态, 尝试收回...");
            InputSimulator.singleRightClick();
            try {
                Thread.sleep(500 + ToolList.getInstance().random.nextInt(500));
            } catch (InterruptedException e) {

            }
        }
    }


    private boolean isHoldingFishRod() {
        if(mc.player == null) return false;

        ItemStack itemStack = mc.player.getMainHandItem();
        if(!(itemStack.getItem() == Items.FISHING_ROD)) return false;
        if(isFlay(itemStack)) return false;
        if(itemStack.getHoverName().getString().contains("Carnival")) return false;

        return true;
    }

    private boolean isHoldingFlay() {
        if(mc.player == null) return false;
        ItemStack itemStack = mc.player.getMainHandItem();
        return isFlay(itemStack);
    }

    public boolean isFlay(ItemStack itemStack) {
        String id = ToolList.getInstance().tryGetSkyblockItemId(itemStack);
        return Set.of("SOUL_WHIP", "FLAMING_FLAY").contains(id);
    }

    @Override
    public String getListenerName() {
        return "AutoFishListener";
    }

    @Override
    public void registerListeners() {
        CustomFabricEvents.CLIENT_PACKET_EVENT.register(this::onPacket);
        ClientTickEvents.START_CLIENT_TICK.register(this::onStartClientTick);
        ClientLevelEvents.AFTER_CLIENT_LEVEL_CHANGE.register(this::worldUnload);
        LevelRenderEvents.END_MAIN.register(this::onLastRender);
        ClientReceiveMessageEvents.GAME.register(this::onChat);
        ClientReceiveMessageEvents.GAME_CANCELED.register(this::onChat);
    }

    private void onChat(Component component, boolean b) {
        if(ConfigManager.autoFish.getValue() && isThisMacroEnabled()) {
            String msg = ToolList.getInstance().deleteColorCode(component.getString());
            if ("There is not enough space for another Sea Creature! Kill some to make space for new ones!".equals(msg)) {
                XSDHUD.bigTitle.updateTitleMsg("到达海怪上限!", 3000, SoundEvents.BLAZE_DEATH);
            }
        }
    }

    private void onLastRender(LevelRenderContext context) {
        if(mc.player == null || mc.player.fishing == null || mc.level == null || !ConfigManager.autoFish.getValue() || "kuudra".equals(StatusManager.get().getMode())) return;
        if(fakeFishHook != null && !isHookInLiquid() && lockedHookedEntity == null && mc.player.fishing.getHookedIn() instanceof ArmorStand) {
            RenderUtils.WorldRender wr = RenderUtils.createWorldRenderInstance(context, CustomRenderPipeline.THROUGH_WALLS_LINE);
            RenderUtils.renderESP(wr, fakeFishHook, 1, 0, 0, 1, false);
            RenderUtils.renderESP(wr, mc.player.fishing, 0, 1, 1, 1, false);
            RenderUtils.renderWorldLine(wr, fakeFishHook.position(), mc.player.fishing.position(),
                    1, 0, 0, 1,
                    0, 1, 1, 1);
            wr.finishDraw();
        }
    }

    private void worldUnload(Minecraft mc, ClientLevel level) {
        resetFishingState();
    }

    private void resetFishingState() {
        mythicalFishMode = mythicalFishModeFlag = isReady = false;
        lastRecordFishHookMotion = null;
        lastHookEntityId = hookedEntityTick = 0;
        fishHookOnGroundTick = fishHookOnGroundCount = 0;
        isEmergencyStopped = false;
        clearHookSimulation();
    }

    private void clearHookSimulation() {
        if (fakeFishHook != null && mc.level != null && mc.level.getEntity(fakeFishHook.getId()) == fakeFishHook) {
            mc.level.removeEntity(fakeFishHook.getId(), Entity.RemovalReason.DISCARDED);
        }
        fakeFishHook = null;
        failedToSimulateTick = failedToSimulateCounter = 0;
        lockedHookedEntity = fishHookCarrier = null;
        fakeFishHookPath.clear();
    }

    private int lastHookEntityId;

    private ArmorStand fishHookCarrier;
    private Entity lockedHookedEntity;
    private FishingHook fakeFishHook;
    private int hookedEntityTick;
    private int failedToSimulateTick;
    private int failedToSimulateCounter;
    private Vec3 lastRecordFishHookMotion;

    private final List<Vec3> fakeFishHookPath = new ArrayList<>();

    private boolean trackingFishing;

    private void onStartClientTick(Minecraft mc) {
        if (!ConfigManager.autoFish.getValue()) {
            if (trackingFishing) resetFishingState();
            trackingFishing = false;
            return;
        }
        trackingFishing = true;
        if(mc.player == null || mc.player.fishing == null || mc.level == null || "kuudra".equals(StatusManager.get().getMode())) {
            clearHookSimulation();
            return;
        }

        if(fakeFishHook == null && !Vec3.ZERO.equals(mc.player.fishing.getDeltaMovement())) {
            fakeFishHook = ToolList.getInstance().cloneEntity(mc.player.fishing);
            fakeFishHook.setId(-999);
            fakeFishHook.setUUID(UUID.randomUUID());
            fakeFishHook.setInvisible(true);
            ((MixinFishHookEntityHookedAccessor) fakeFishHook).setHookedEntity0(null);
        }
        if(fakeFishHook != null) {
            fakeFishHook.setOnGround(false);
            fakeFishHook.setOldPosAndRot();
            for (int i = 0; i < (mc.player.fishing.distanceTo(fakeFishHook) > MAX_SIMULATE_OFFSET && fakeFishHook.getY() > mc.player.fishing.getY() == fakeFishHook.getDeltaMovement().y() < 0 ? 2 : 1); i++) {
                fakeFishHook.tick();
            }
            fakeFishHookPath.add(fakeFishHook.position());
            if(fakeFishHookPath.size() > 60) fakeFishHookPath.removeFirst();
        }
        for (Entity entity : mc.level.entitiesForRendering()) {
            if(!(entity instanceof ArmorStand armorStand)) continue;

            if(mc.player.fishing.distanceTo(armorStand) < 2) {
                if(armorStand.getName().getString().contains("!!!")) {
                    if (lastHookEntityId != armorStand.getId()) {
                        lastHookEntityId = armorStand.getId();
                        triggerFishHook();
                        fishHookOnGroundTick = 0;
                        fishHookOnGroundCount = 0;
                        return;
                    }
                }
            }
        }

        if(lockedHookedEntity != null && !ToolList.getInstance().isEntityOnWorld(lockedHookedEntity)) lockedHookedEntity = null;
        Entity hooked = lockedHookedEntity != null ? lockedHookedEntity : mc.player.fishing.getHookedIn();
        if(hooked != null) {
            // class_1531['[Lv65] ⚓☮♃ gorF 33,000/40,000❤'/924037, l='ClientLevel', x=16.45, y=64.48, z=3.47]
            if(hooked instanceof ArmorStand carrier) fishHookCarrier = carrier;
            E2AMappingListener.MobInfo mobInfo = e2AMappingListener.getMobInfo(hooked.asLivingEntity());
            if ((mobInfo != null && mobInfo.armorStand.getName().getString().contains("❤") /* 包含❤符号证明是海怪, 自动重抛 */) || (hooked instanceof LivingEntity livingEntity && livingEntity.getMaxHealth() >= 500_000_000)) {
                lockedHookedEntity = hooked;
                if(hookedEntityTick < 5) {
                    hookedEntityTick++;
                } else {
                    hookedEntityTick = 0;
                    triggerFishHook();
                }
            }
        } else {
            hookedEntityTick = 0;
        }

        if(mc.player.fishing.onGround()) {
            fishHookOnGroundTick++;
            if(fishHookOnGroundTick > 60) {
                fishHookOnGroundTick = 0;
                fishHookOnGroundCount++;
                if(fishHookOnGroundCount > 3) {
                    fishHookOnGroundCount = 0;
                    ToolList.printChatMessage(Component.literal("§a[小沙雕] §c警告: 当前鱼钩未能成功甩入水中, 已进入急停状态!"));
                    isEmergencyStopped = true;
                }
                triggerFishHook();
            }
        }

        if(fakeFishHook != null && !isHookInLiquid() && lockedHookedEntity == null && hooked instanceof ArmorStand) {
            double distanceSqr = fakeFishHookPath.stream().mapToDouble(v -> mc.player.fishing.distanceToSqr(v)).min().orElse(mc.player.fishing.distanceToSqr(fakeFishHook));
            if(distanceSqr > MAX_SIMULATE_OFFSET * MAX_SIMULATE_OFFSET) {
                failedToSimulateTick++;
                if(failedToSimulateTick > 5) {
                    failedToSimulateCounter++;
                    if(ToolList.getInstance().isXiaoShadiao()) ToolList.printChatMessage(Component.literal("§a[小沙雕] §e鱼钩脱离正常的轨迹, 尝试第" + failedToSimulateCounter + "次校正..."));
                    if(failedToSimulateCounter > 2) {
                        if (isThisMacroEnabled()) {
                            AbstractListener.mml.triggerAlert("鱼钩脱离正常的轨迹, 疑似马口检查!");
                        } else {
                            ToolList.printChatMessage(Component.literal("§a[小沙雕] §e注意: 请保证§c红色 (预测位置)§e 和§b青色 (鱼钩位置)§e 靠在一起, 防止Macro警报误触发."));
                            ToolList.printChatMessage(Component.literal("§a[小沙雕] §e若成功靠在一起, 该消息不会弹出"));
                        }
                    }
                    if(fakeFishHook != null && lastRecordFishHookMotion != null && !lastRecordFishHookMotion.equals(Vec3.ZERO)) {
                        fakeFishHook.setPos(mc.player.fishing.position());
                        fakeFishHook.setDeltaMovement(lastRecordFishHookMotion);
                    }
                    failedToSimulateTick = -30;
                }
            } else {
                failedToSimulateTick = 0;
            }
        } else {
            failedToSimulateTick = 0;
        }

        isEmergencyStopped &= basicListener.isAFK();
    }

    private boolean isHookInLiquid() {
        if (mc.level == null || mc.player == null || mc.player.fishing == null) {
            return false;
        }
        if (!StatusManager.get().hasStatus()) {
            return mc.player.fishing.isInLiquid();
        }
        Vec3 posB = mc.player.fishing.position();
        Vec3 posA = posB.add(0, -0.3, 0);



        return mc.level.getFluidState(BlockPos.containing(posA)).is(FluidTags.WATER) || mc.level.getFluidState(BlockPos.containing(posB)).is(FluidTags.WATER)
                || mc.level.getFluidState(BlockPos.containing(posA)).is(FluidTags.LAVA) || mc.level.getFluidState(BlockPos.containing(posB)).is(FluidTags.LAVA);
    }

    private boolean isReady;

    private boolean onPacket(Packet<?> packet, PacketListener packetListener, PacketProcessor packetProcessor) {
        if(!ConfigManager.autoFish.getValue() || mc.level == null || mc.player == null) {
            isReady = false;
            return false;
        }
        Component title = ToolList.getInstance().tryGetTitleFromPacket(packet);
        if(title != null) {
            String str = ToolList.getInstance().deleteColorCode(title.getString());
            if (str.toLowerCase().matches("(.*)(mythical fish|神话鱼)(.*)")) {
                mythicalFishModeFlag = true;
            }
        } else if(packet instanceof ClientboundMoveEntityPacket movePacket && !StatusManager.get().isInSkyblock()) {
            Entity entity = movePacket.getEntity(mc.level);
            if(entity != null && mc.player.fishing == entity) {
                if(entity.isInLiquid()) {
                    short y = switch (movePacket.getPositionDelta()) {
                        case VecDelta.Linear(short xa, short ya, short za) -> ya;
                        case VecDelta.Stepped stepped -> stepped.steps().isEmpty() ? 0 : stepped.steps().get(stepped.steps().size() - 1).ya();
                    };
                    if(y > 0) isReady = true; else if(isReady && y < -300) {
                        isReady = false;
                        fishHookOnGroundTick = 0;
                        fishHookOnGroundCount = 0;
                        triggerFishHook();
                    }
                }
            }
        } else if(packet instanceof ClientboundSetEntityMotionPacket(int id, Vec3 movement)) {
            Entity entity = mc.level.getEntity(id);
            if(entity != null) {
                if(mc.player.fishing == entity) {
                    // logger.info("Hook: " + motionPacket.getMovement());
                    lastRecordFishHookMotion = movement;
                }
            }
        }

        return false;
    }

    @Override
    public boolean isMacroActive() {
        return ConfigManager.autoFish.getValue() && (isHoldingFishRod() || isHoldingFlay());
    }

    @Override
    public boolean onMacroCheck(PositionInfo beforeTP, PositionInfo afterTP) {
        boolean flag = mc.player != null && mc.player.fishing == null;
        if(flag) isEmergencyStopped = true;
        return flag;
    }

    @Override
    public boolean onMacroCheck(int beforeSlot, int afterSlot) {
        boolean flag = mc.player != null && mc.player.fishing == null;
        if(flag) isEmergencyStopped = true;
        return flag;
    }

    @Override
    public String getMacroName() {
        return "Auto Fish";
    }

}
