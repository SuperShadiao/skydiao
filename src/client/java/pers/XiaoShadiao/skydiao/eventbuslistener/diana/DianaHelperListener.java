package pers.XiaoShadiao.skydiao.eventbuslistener.diana;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientEntityEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLevelEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.PacketListener;
import net.minecraft.network.PacketProcessor;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import pers.XiaoShadiao.skydiao.config.ConfigManager;
import pers.XiaoShadiao.skydiao.config.option.BooleanConfigOption;
import pers.XiaoShadiao.skydiao.eventbuslistener.AbstractListener;
import pers.XiaoShadiao.skydiao.fabriccustomevent.CustomFabricEvents;
import pers.XiaoShadiao.skydiao.hud.XSDHUD;
import pers.XiaoShadiao.skydiao.utils.PartyManager;
import pers.XiaoShadiao.skydiao.utils.Sign;
import pers.XiaoShadiao.skydiao.utils.StatusManager;
import pers.XiaoShadiao.skydiao.utils.ToolList;
import pers.XiaoShadiao.skydiao.utils.blivesensitiveword.ComponentHelper;
import pers.XiaoShadiao.skydiao.utils.diana.DianaArrowDetector;
import pers.XiaoShadiao.skydiao.utils.diana.DianaParticleBezierFitter;
import pers.XiaoShadiao.skydiao.utils.renderutils.CustomRenderPipeline;
import pers.XiaoShadiao.skydiao.utils.renderutils.RenderUtils;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Diana 挖宝辅助：
 * - 铲子粒子猜点：右键 Ancestral Spade 后，对 DRIPPING_LAVA 轨迹做三次多项式拟合并外推。
 * - 粒子箭猜点：挖完埋点后，识别 DUST 粒子组成的箭，沿射线找地面草方块候选。
 * - 埋点类型识别：根据埋点周围 ENCHANT / ENCHANTED_HIT / CRIT / DRIPPING_LAVA 粒子判断 Start / Mob / Treasure。
 */
public class DianaHelperListener extends AbstractListener {

    private static final Pattern BURROW_PROGRESS_PATTERN = Pattern.compile("\\((\\d+)/(\\d+)\\)");
    private static final long BURROW_CHAT_VALID_MS = 500;
    private static final long SPADE_PARTICLE_VALID_MS = 3000;
    private static final long GUESS_EXPIRE_MS = 30 * 60 * 1000L;
    private static final long ARROW_DUPLICATE_MS = 18_000L;
    private static final long INTERACTED_BURROW_VALID_MS = 2000L;
    private static final long GUESS_PARTICLE_TIMEOUT_MS = 2000L;
    private static final long LEAVE_HUB_CLEAR_MS = 20 * 60 * 1000L;
    private static final double PREDICTION_AIR_CHECK_DISTANCE = 80.0;
    private static final double GUESS_PARTICLE_CHECK_DISTANCE = 10.0;
    /** 目标点比最近 warp 点近多少格时才不提示传送。 */
    private static final double WARP_DISTANCE_DIFFERENCE = 10.0;
    /** 自动 warp 模式下，建议出现后延迟多久执行。 */
    private static final long AUTO_WARP_DELAY_MS = 450L;
    /** Hub 挖宝点允许的范围，超出这个范围的猜测一定是错的。 */
    private static final int BURROW_AREA_MIN_X = -283;
    private static final int BURROW_AREA_MAX_X = 183;
    private static final int BURROW_AREA_MIN_Z = -208;
    private static final int BURROW_AREA_MAX_Z = 205;

    private static final long SHARED_WAYPOINT_TIMEOUT_MS = 60_000L;
    private static final double SHARED_WAYPOINT_REMOVE_DISTANCE = 5.0;
    /** 进入 5 格范围后持续多久才移除分享点。 */
    private static final long SHARED_WAYPOINT_NEAR_REMOVE_DELAY_MS = 1000L;
    /** 发送消息后等待自己回显的时间，以及最多发送次数。 */
    private static final long MESSAGE_CONFIRM_WINDOW_MS = 1000L;
    private static final int MAX_MESSAGE_ATTEMPTS = 3;
    /** 玩家周围多少格内的点位会被记录，用于死亡时清理。 */
    private static final double NEARBY_POINT_RADIUS = 6.0;
    /** 收到死亡消息后延迟多少 tick 清理点位。 */
    private static final int FAILED_POINT_REMOVE_DELAY_TICKS = 10;
    private static final double RARE_MOB_SHARE_RANGE = 32.0;
    private static final long RARE_MOB_MATCH_WINDOW_MS = 1500L;
    private static final long RARE_MOB_DEDUPE_MS = 10 * 60 * 1000L;
    /** 追踪自己分享的怪的存活时间，超时后不再等待死亡消息。 */
    private static final long TRACKED_MOB_EXPIRE_MS = 10 * 60 * 1000L;

    private static final Set<String> RARE_DIANA_MOB_NAMES = Set.of(
            "Sphinx", "Minos Inquisitor", "Manticore", "King Minos"
    );

    /** 分享格式: [SkyDiao] Diana <x> <y> <z> | <mob name> | SDS<6位签名> */
    private static final Pattern SHARED_WAYPOINT_PATTERN = Pattern.compile(
            "(?:([^:]+): )?\\[SkyDiao] Diana (-?\\d+) (-?\\d+) (-?\\d+) \\| ([^|]+?) \\| SDS(\\d{6})"
    );
    private static final Pattern DUG_OUT_RARE_MOB_PATTERN = Pattern.compile(
            "You dug out a (Sphinx|Minos Inquisitor|Manticore|King Minos)!"
    );
    /** 自己分享的稀有怪死亡通知: [SkyDiao] Mob died | RM<sign> */
    private static final Pattern MOB_DEATH_PATTERN = Pattern.compile(
            "\\[SkyDiao] Mob died \\| RM(\\d{6})"
    );

    /** Sphinx 问题 -> 正确答案。 */
    public static final Map<String, String> sphinxAnswer = Map.ofEntries(
            Map.entry("How do you obtain the Dark Purple Dye?", "Dark Auction"),
            Map.entry("How many floors are there in The Catacombs?", "7"),
            Map.entry("What does Junker Joel collect?", "Junk"),
            Map.entry("What is the first type of slayer Maddox offers?", "Zombie"),
            Map.entry("What item do you use to kill Pests?", "Vacuum"),
            Map.entry("What type of mob is exclusive to the Fishing Festival?", "Shark"),
            Map.entry("Where is the Titanoboa found?", "Backwater Bayou"),
            Map.entry("Where is Trevor the Trapper found?", "Mushroom Desert"),
            Map.entry("Which item rarity comes after Mythic?", "Divine"),
            Map.entry("Which of these is NOT a pet?", "Slime"),
            Map.entry("Which of these is NOT a type of Gemstone?", "Prismite"),
            Map.entry("Which type of Gemstone has the lowest Breaking Power?", "Ruby"),
            Map.entry("Who helps you apply Rod Parts?", "Roddy"),
            Map.entry("Who owns the Gold Essence Shop?", "Marigold"),
            Map.entry("Who runs the Chocolate Factory?", "Hoppity")
    );

    private static final Set<Block> ALLOWED_BLOCKS_ABOVE = Set.of(
            Blocks.AIR,
            Blocks.DANDELION,
            Blocks.SPRUCE_FENCE,
            Blocks.OAK_LEAVES,
            Blocks.SPRUCE_LEAVES,
            Blocks.BIRCH_LEAVES,
            Blocks.JUNGLE_LEAVES,
            Blocks.ACACIA_LEAVES,
            Blocks.DARK_OAK_LEAVES,
            Blocks.SHORT_GRASS,
            Blocks.FERN,
            Blocks.SUNFLOWER,
            Blocks.LILAC,
            Blocks.TALL_GRASS,
            Blocks.LARGE_FERN,
            Blocks.ROSE_BUSH,
            Blocks.PEONY,
            Blocks.POPPY,
            Blocks.BLUE_ORCHID,
            Blocks.ALLIUM,
            Blocks.AZURE_BLUET,
            Blocks.RED_TULIP,
            Blocks.ORANGE_TULIP,
            Blocks.WHITE_TULIP,
            Blocks.PINK_TULIP,
            Blocks.OXEYE_DAISY,
            Blocks.CORNFLOWER,
            Blocks.LILY_OF_THE_VALLEY
    );

    private final DianaParticleBezierFitter particleFitter = new DianaParticleBezierFitter();
    private final LinkedHashSet<Vec3> arrowPoints = new LinkedHashSet<>();
    private final Map<String, Long> recentArrowRays = new HashMap<>();
    private final Map<BlockPos, BurrowParticleData> burrows = new HashMap<>();

    /** 队友分享过来的稀有怪 waypoint, key 为坐标 + 怪名。 */
    private final Map<String, SharedWaypoint> sharedWaypoints = new LinkedHashMap<>();
    /** 已经分享过的实体, 防止实体反复加载时重复发消息。 */
    private final Map<Integer, Long> sharedRareEntities = new HashMap<>();
    /** 自己分享出去的怪: 实体 id -> 签名, 用于怪死亡时通知队友移除 waypoint。 */
    private final Map<Integer, TrackedMob> trackedSharedMobs = new HashMap<>();
    private String pendingRareMob;
    private long pendingRareMobAt;
    private WarpTarget activeWarpSuggestion;
    private boolean warpCheckPending;
    /** 本次 warp 判断指定的目标点，null 表示取离玩家最近的点位。 */
    private BlockPos warpCheckTarget;
    /** 最近一次发送的消息，用于 1 秒内没收到自己回显时重发。 */
    private String pendingTrackedMessage;
    private String pendingTrackedPayload;
    private long pendingTrackedSentAt;
    private int pendingTrackedAttempts;
    private boolean pendingTrackedConfirmed;

    private final List<Guess> activeGuesses = new ArrayList<>();
    /** 玩家周围 6 格内的点位快照，死亡时用于清理失败点位。 */
    private final List<BlockPos> nearbyPointsSnapshot = new ArrayList<>();
    private BlockPos lastInteractedBurrow;
    private long lastInteractedBurrowTime;

    private long lastBurrowChatMs;
    private long lastLavaParticleMs;
    private long lastSpadeClickMs;
    private long leftHubAt;

    @Override
    public String getListenerName() {
        return "DianaHelperListener";
    }

    @Override
    public void registerListeners() {
        CustomFabricEvents.CLIENT_PACKET_EVENT.register(this::onPacket);
        CustomFabricEvents.ON_INGAME_CLICK.register(this::onIngameClick);
        ClientEntityEvents.ENTITY_LOAD.register(this::onEntityLoad);
        ClientReceiveMessageEvents.GAME.register(this::onChat);
        ClientReceiveMessageEvents.GAME_CANCELED.register(this::onChat);
        ClientTickEvents.END_CLIENT_TICK.register(this::onTick);
        ClientLevelEvents.AFTER_CLIENT_LEVEL_CHANGE.register(this::onLevelChange);
        LevelRenderEvents.END_MAIN.register(this::onRenderWorld);
    }

    private boolean onPacket(Packet<?> packet, PacketListener packetListener, PacketProcessor packetProcessor) {
        if (!(packet instanceof ClientboundLevelParticlesPacket particlesPacket)) {
            return false;
        }
        if (!ConfigManager.dianaHelper.getValue()) {
            return false;
        }

        var particleType = particlesPacket.particle().getType();
        int count = particlesPacket.count();

        BurrowParticle match = matchBurrowParticle(particlesPacket);
        if (match != null) {
            Vec3 location = new Vec3(particlesPacket.x(), particlesPacket.y(), particlesPacket.z());
            mc.execute(() -> onBurrowParticle(location, match));
        }

        if (particleType == ParticleTypes.DRIPPING_LAVA
                && count == 2
                && isSpeed(particlesPacket, -0.5f)) {
            Vec3 location = new Vec3(particlesPacket.x(), particlesPacket.y(), particlesPacket.z());
            mc.execute(() -> onSpadeParticle(location));
        } else if (particleType == ParticleTypes.DUST
                && count == 0
                && isSpeed(particlesPacket, 1.0f)) {
            float offsetX = particlesPacket.xDist();
            float offsetY = particlesPacket.yDist();
            float offsetZ = particlesPacket.zDist();
            DianaArrowDetector.Range range = DianaArrowDetector.rangeFromColor(offsetX, offsetY, offsetZ);
            if (range != null) {
                Vec3 location = new Vec3(particlesPacket.x(), particlesPacket.y(), particlesPacket.z());
                mc.execute(() -> onArrowParticle(location, range));
            }
        }
        return false;
    }

    private static boolean isSpeed(ClientboundLevelParticlesPacket packet, float expected) {
        return Math.abs(packet.xMaxSpeed() - expected) < 1e-4
                && Math.abs(packet.yMaxSpeed() - expected) < 1e-4
                && Math.abs(packet.zMaxSpeed() - expected) < 1e-4;
    }

    /**
     * 复刻 GriffinBurrowParticleFinder 的粒子指纹：
     * ENCHANT 表示这里有埋点，另外三种粒子决定具体类型。
     */
    private static BurrowParticle matchBurrowParticle(ClientboundLevelParticlesPacket packet) {
        var type = packet.particle().getType();
        int count = packet.count();

        if (type == ParticleTypes.ENCHANT
                && count == 5
                && isSpeed(packet, 0.05f)
                && offsetsMatch(packet, 0.5, 0.4, 0.5)) {
            return new BurrowParticle(null, true);
        }
        if (type == ParticleTypes.ENCHANTED_HIT
                && count == 4
                && isSpeed(packet, 0.01f)
                && offsetsMatch(packet, 0.5, 0.1, 0.5)) {
            return new BurrowParticle(BurrowType.START, false);
        } 
        if (type == ParticleTypes.CRIT 
                && count == 3
                && isSpeed(packet, 0.01f)
                && offsetsMatch(packet, 0.5, 0.1, 0.5)) {
            return new BurrowParticle(BurrowType.MOB, false);
        }
        if (type == ParticleTypes.DRIPPING_LAVA
                && count == 2
                && isSpeed(packet, 0.01f)
                && offsetsMatch(packet, 0.35, 0.1, 0.35)) {
            return new BurrowParticle(BurrowType.TREASURE, false);
        }
        return null;
    }

    private static boolean offsetsMatch(ClientboundLevelParticlesPacket packet, double x, double y, double z) {
        return Math.abs(roundTo2(packet.xDist()) - x) < 1e-6
                && Math.abs(roundTo2(packet.yDist()) - y) < 1e-6
                && Math.abs(roundTo2(packet.zDist()) - z) < 1e-6;
    }

    private static double roundTo2(double value) {
        return Math.round(value * 100) / 100.0;
    }

    private void onBurrowParticle(Vec3 location, BurrowParticle match) {
        if (!isEnabled()) {
            return;
        }
        BlockPos pos = BlockPos.containing(location.x, location.y, location.z).below();
        long now = System.currentTimeMillis();

        // 任意埋点粒子都算有效粒子，用来刷新附近猜测的存活时间
        for (Guess guess : activeGuesses) {
            if (guess.candidates.stream().anyMatch(candidate -> candidate.distSqr(pos) <= 4)) {
                guess.lastParticleSeen = now;
            }
        }

        BurrowParticleData data = burrows.computeIfAbsent(pos, ignored -> new BurrowParticleData());
        data.lastSeen = now;
        if (match.enchantMarker()) {
            data.hasEnchant = true;
        } else {
            data.type = match.type();
            data.hasType = true;
        }

        if (!data.hasEnchant || !data.hasType) {
            return;
        }

        data.detected = true;
        data.detectedAt = now;

        // 把附近已有的模糊猜测合并升级成精确坐标 + 已知类型，其他路径上的猜测保持不变
        List<Guess> overlapping = activeGuesses.stream()
                .filter(guess -> guess.candidates.stream().anyMatch(candidate -> candidate.distSqr(pos) <= 1))
                .toList();
        if (overlapping.isEmpty()) {
            return;
        }
        if (overlapping.size() == 1) {
            Guess only = overlapping.get(0);
            if (only.source == Source.DETECTED && only.current().equals(pos) && only.type == data.type) {
                return;
            }
        }

        activeGuesses.removeAll(overlapping);
        activeGuesses.add(new Guess(List.of(pos), Source.DETECTED, data.type));
        logger.debug("[Diana] 粒子识别到{}埋点: {}", data.type.text, pos);
    }

    private BurrowType getDetectedTypeNear(BlockPos pos, double maxDistance) {
        double maxDistSq = maxDistance * maxDistance;
        BurrowType result = BurrowType.UNKNOWN;
        for (Map.Entry<BlockPos, BurrowParticleData> entry : burrows.entrySet()) {
            BurrowParticleData data = entry.getValue();
            if (!data.detected || entry.getKey().distSqr(pos) > maxDistSq) {
                continue;
            }
            result = data.type;
            break;
        }
        return result;
    }

    private void onSpadeParticle(Vec3 location) {
        if (!isEnabled() || !hasSpadeInHand()) {
            return;
        }
        long now = System.currentTimeMillis();
        lastLavaParticleMs = now;
        if (now - lastSpadeClickMs > SPADE_PARTICLE_VALID_MS) {
            return;
        }

        if (!particleFitter.tryAdd(location, 3.0)) {
            return;
        }

        Vec3 solution = particleFitter.solve();
        if (solution == null) {
            return;
        }

        BlockPos guessPos = BlockPos.containing(solution.x, solution.y - 0.5, solution.z);
        if (!isInBurrowArea(guessPos)) {
            return;
        }
        if (distanceToPlayer(guessPos) < 6) {
            return;
        }

        // 不同点位可以同时保留；只跳过完全相同的铲子猜测
        boolean alreadyExists = activeGuesses.stream()
                .anyMatch(guess -> guess.source == Source.SPADE && guess.candidates.contains(guessPos));
        if (alreadyExists) {
            return;
        }

        setGuess(new Guess(List.of(guessPos), Source.SPADE, getDetectedTypeNear(guessPos, 2.0)), "铲子粒子");
    }

    private void onArrowParticle(Vec3 location, DianaArrowDetector.Range range) {
        if (!isEnabled() || mc.player == null) {
            return;
        }
        if (mc.player.position().distanceTo(location) > 6) {
            return;
        }

        arrowPoints.add(location);
        DianaArrowDetector.Ray ray = DianaArrowDetector.detectArrow(arrowPoints);
        if (ray == null) {
            return;
        }

        BlockPos originBlock = BlockPos.containing(ray.origin().x, ray.origin().y, ray.origin().z);
        removeGuessAt(originBlock, "粒子箭起点");
        burrows.remove(originBlock);

        String key = DianaArrowDetector.rayKey(ray);
        long now = System.currentTimeMillis();
        Long lastSeen = recentArrowRays.get(key);
        if (lastSeen != null && now - lastSeen < ARROW_DUPLICATE_MS) {
            return;
        }
        recentArrowRays.put(key, now);
        arrowPoints.clear();

        // 只接受刚挖完埋点后 500ms 内的箭，避免识别到其他玩家的箭
        if (now - lastBurrowChatMs > BURROW_CHAT_VALID_MS) {
            logger.debug("检测到粒子箭，但最近没有挖埋点消息，忽略");
            return;
        }

        List<BlockPos> candidates = DianaArrowDetector.findCandidates(ray, range, this::isBlockValid)
                .stream()
                .filter(DianaHelperListener::isInBurrowArea)
                .toList();
        if (candidates.isEmpty()) {
            logger.debug("粒子箭未找到合法候选方块");
            return;
        }
        if (distanceToPlayer(candidates.get(0)) < 6) {
            return;
        }

        BurrowType type = BurrowType.UNKNOWN;
        for (BlockPos candidate : candidates) {
            type = getDetectedTypeNear(candidate, 1.0);
            if (type != BurrowType.UNKNOWN) {
                break;
            }
        }
        setGuess(new Guess(candidates, Source.ARROW, type), "粒子箭");
    }

    private void setGuess(Guess guess, String source) {
        int candidateCount = guess.candidates.size();
        List<BlockPos> inRange = guess.candidates.stream()
                .filter(DianaHelperListener::isInBurrowArea)
                .toList();
        if (inRange.isEmpty()) {
            logger.debug("[Diana] {}猜测超出挖宝区域，忽略", source);
            return;
        }

        Guess filtered = inRange.size() != candidateCount
                ? new Guess(inRange, guess.source, guess.type)
                : guess;
        if (filtered != guess) {
            logger.debug("[Diana] {}猜测剔除 {} 个超出挖宝区域的候选", source, candidateCount - inRange.size());
        }
        final Guess pending = filtered;

        List<Guess> overlapping = activeGuesses.stream()
                .filter(existing -> overlaps(existing, pending))
                .toList();

        // 精度顺序：粒子识别 > 铲子 > 粒子箭
        if (pending.source == Source.ARROW && overlapping.stream().anyMatch(existing -> existing.source != Source.ARROW)) {
            return;
        }
        if (pending.source == Source.SPADE && overlapping.stream().anyMatch(existing -> existing.source == Source.DETECTED)) {
            return;
        }

        activeGuesses.removeAll(overlapping);
        activeGuesses.add(pending);
        logger.debug("[Diana] 加入{}猜测: {} 个候选, 当前 {}", source, pending.candidates.size(), pending.current());
    }

    private boolean overlaps(Guess first, Guess second) {
        for (BlockPos a : first.candidates) {
            for (BlockPos b : second.candidates) {
                // 只有同一个方块或相邻方块才算同一个埋点，不同点位互不覆盖
                if (a.distSqr(b) <= 1) {
                    return true;
                }
            }
        }
        return false;
    }

    private void advanceGuess(Guess guess, String reason) {
        if (!activeGuesses.contains(guess)) {
            return;
        }
        if (guess.index + 1 < guess.candidates.size()) {
            guess.index++;
            // 新候选重新开始 2 秒粒子观察窗口
            guess.nearSince = 0;
            guess.lastParticleSeen = System.currentTimeMillis();
            logger.debug("[Diana] {}，切换到候选 {}/{}: {}", reason, guess.index + 1, guess.candidates.size(), guess.current());
        } else {
            activeGuesses.remove(guess);
            logger.debug("[Diana] {}，没有更多候选，清除该猜测", reason);
        }
    }

    private void removeGuessAt(BlockPos pos, String reason) {
        boolean removed = activeGuesses.removeIf(guess -> guess.candidates.contains(pos));
        if (removed) {
            logger.debug("[Diana] 移除{}的猜测: {}", reason, pos);
        }
    }

    private void clearAll() {
        activeGuesses.clear();
        burrows.clear();
        leftHubAt = 0;
        resetTransientState();
    }

    private void resetTransientState() {
        lastInteractedBurrow = null;
        lastInteractedBurrowTime = 0;
        particleFitter.reset();
        arrowPoints.clear();
        recentArrowRays.clear();
    }

    /**
     * 检测自己挖出的稀有怪。聊天和实体生成先后顺序不固定，所以两边都可以触发，
     * 只有 1.5 秒内同时出现才认为匹配成功。
     */
    private void handleDugOutRareMob(String message, long now) {
        if (!ConfigManager.dianaRareMobShare.getValue() && !ConfigManager.dianaRareMobPublicShare.getValue()) {
            return;
        }
        Matcher matcher = DUG_OUT_RARE_MOB_PATTERN.matcher(message);
        if (!matcher.find()) {
            return;
        }
        String mobName = canonicalRareMobName(matcher.group(1));
        if (mobName == null) {
            return;
        }
        pendingRareMob = mobName;
        pendingRareMobAt = now;
        trySharePendingRareMob();
    }

    private void trySharePendingRareMob() {
        if (pendingRareMob == null) {
            return;
        }
        if (System.currentTimeMillis() - pendingRareMobAt > RARE_MOB_MATCH_WINDOW_MS) {
            pendingRareMob = null;
            return;
        }
        Entity entity = findRareMobEntity(pendingRareMob);
        if (entity == null) {
            return;
        }
        shareRareMob(entity, pendingRareMob);
        pendingRareMob = null;
    }

    private void onEntityLoad(Entity entity, ClientLevel level) {
        if (pendingRareMob == null || !isEnabled() || mc.player == null) {
            return;
        }
        if (entity instanceof ArmorStand) {
            return;
        }
        String mobName = matchRareDianaMob(entity);
        if (!pendingRareMob.equals(mobName)) {
            return;
        }
        if (System.currentTimeMillis() - pendingRareMobAt > RARE_MOB_MATCH_WINDOW_MS) {
            return;
        }
        if (mc.player.distanceToSqr(entity.position()) > RARE_MOB_SHARE_RANGE * RARE_MOB_SHARE_RANGE) {
            return;
        }
        shareRareMob(entity, mobName);
        pendingRareMob = null;
    }

    private void shareRareMob(Entity entity, String mobName) {
        if (!isEnabled()) {
            return;
        }
        long now = System.currentTimeMillis();
        Long lastSent = sharedRareEntities.get(entity.getId());
        if (lastSent != null && now - lastSent < RARE_MOB_DEDUPE_MS) {
            return;
        }

        BlockPos pos = entity.blockPosition();
        boolean sharePublicly = ConfigManager.dianaRareMobPublicShare.getValue();
        String partySign = canShareWithParty() ? createPartySign(pos, mobName) : null;
        if (!sharePublicly && partySign == null) {
            return;
        }
        sharedRareEntities.put(entity.getId(), now);

        ClientLevel level = mc.level;
        String coordinates = pos.getX() + " " + pos.getY() + " " + pos.getZ();
        Runnable send = () -> {
            if (mc.level != level || !isEnabled()) {
                return;
            }
            // 公开消息只发送一次，回显重试和死亡通知仅用于组队分享。
            if (sharePublicly && ConfigManager.dianaRareMobPublicShare.getValue()) {
                ToolList.sendChatMessage("/ac " + mobName + " " + coordinates);
            }
            if (partySign != null && canShareWithParty()) {
                trackedSharedMobs.put(entity.getId(), new TrackedMob(entity, partySign, System.currentTimeMillis()));
                sendTrackedMessage("/pc [SkyDiao] Diana " + coordinates + " | " + mobName + " | SDS" + partySign);
            }
        };
        int delay = Math.clamp(ConfigManager.dianaShareDelay.getValue(), 0, 1000);
        if (delay == 0) {
            send.run();
        } else {
            CompletableFuture.delayedExecutor(delay, TimeUnit.MILLISECONDS, mc::execute).execute(send);
        }
        logger.debug("[Diana] 分享稀有怪 {} @{}", mobName, pos);
    }

    private static boolean canShareWithParty() {
        return ConfigManager.dianaRareMobShare.getValue() && PartyManager.isInParty();
    }

    private String createPartySign(BlockPos pos, String mobName) {
        String serverId = currentServerId();
        if (serverId == null) {
            logger.debug("[Diana] 当前服务器ID未知, 暂不向队伍分享稀有怪 {}", mobName);
            return null;
        }
        int sign = Sign.gen(signContent(serverId, pos.getX(), pos.getY(), pos.getZ(), mobName));
        return sign < 0 ? null : Sign.format(sign);
    }

    private Entity findRareMobEntity(String mobName) {
        if (mc.level == null || mc.player == null) {
            return null;
        }
        Entity best = null;
        double bestDistanceSq = RARE_MOB_SHARE_RANGE * RARE_MOB_SHARE_RANGE;
        for (Entity entity : mc.level.entitiesForRendering()) {
            if (entity instanceof ArmorStand || !mobName.equals(matchRareDianaMob(entity))) {
                continue;
            }
            double distanceSq = mc.player.distanceToSqr(entity.position());
            if (distanceSq <= bestDistanceSq) {
                bestDistanceSq = distanceSq;
                best = entity;
            }
        }
        return best;
    }

    private static String matchRareDianaMob(Entity entity) {
        String[] candidates = new String[]{
                entity.getCustomName() == null ? null : entity.getCustomName().getString(),
                entity.getName().getString(),
                entity.getDisplayName().getString()
        };
        for (String candidate : candidates) {
            String name = cleanEntityName(candidate);
            for (String mobName : RARE_DIANA_MOB_NAMES) {
                if (mobName.equalsIgnoreCase(name)) {
                    return mobName;
                }
            }
        }
        return null;
    }

    private static String cleanEntityName(String name) {
        if (name == null) {
            return "";
        }
        return ToolList.getInstance().deleteColorCode(name).replace('\u00A0', ' ').trim();
    }

    /**
     * 清理聊天前缀里的频道和段位，例如 "Party > [MVP+] 0Its ♲" -> "0Its ♲"。
     */
    private static String cleanSenderName(String rawName) {
        if (rawName == null) {
            return null;
        }
        String name = rawName.trim();
        name = name.replaceFirst("^(?:Party|Guild|Coop|Co-op|From|Officer) > ", "");
        name = name.replaceFirst("^(?:\\[[^\\]]*]\\s*)+", "");
        return name.trim();
    }

    private static String canonicalRareMobName(String name) {
        if (name == null) {
            return null;
        }
        String cleaned = cleanEntityName(name);
        for (String mobName : RARE_DIANA_MOB_NAMES) {
            if (mobName.equalsIgnoreCase(cleaned)) {
                return mobName;
            }
        }
        return null;
    }

    /**
     * 解析队友分享的稀有怪坐标，校验签名有效后加入 waypoint。
     */
    private void handleSharedWaypointMessage(String message) {
        if (!ConfigManager.dianaHelper.getValue() || !ConfigManager.dianaRareMobShare.getValue()) {
            return;
        }
        Matcher matcher = SHARED_WAYPOINT_PATTERN.matcher(message);
        if (!matcher.find()) {
            return;
        }

        int x;
        int y;
        int z;
        try {
            x = Integer.parseInt(matcher.group(2));
            y = Integer.parseInt(matcher.group(3));
            z = Integer.parseInt(matcher.group(4));
        } catch (NumberFormatException e) {
            return;
        }

        String mobName = canonicalRareMobName(matcher.group(5));
        if (mobName == null) {
            notifyInvalidSign();
            return;
        }
        String serverId = currentServerId();
        if (serverId == null) {
            logger.debug("[Diana] 当前服务器ID未知, 跳过稀有怪分享校验");
            return;
        }
        int sign;
        try {
            sign = Integer.parseInt(matcher.group(6));
        } catch (NumberFormatException e) {
            notifyInvalidSign();
            return;
        }
        if (!Sign.verify(signContent(serverId, x, y, z, mobName), sign)) {
            logger.debug("[Diana] 忽略签名无效的稀有怪分享: {}", message);
            notifyInvalidSign();
            return;
        }

        BlockPos pos = new BlockPos(x, y, z);
        String senderName = cleanSenderName(matcher.group(1));
        String displayName = senderName == null || senderName.isEmpty() ? "未知玩家" : senderName;

        if (!isInBurrowArea(pos)) {
            logger.debug("[Diana] 忽略超出挖宝区域的稀有怪分享: {}", pos);
            return;
        }
        sharedWaypoints.put(x + "," + y + "," + z + "|" + mobName,
                new SharedWaypoint(pos, mobName, displayName, matcher.group(6), System.currentTimeMillis()));
        logger.debug("[Diana] 收到 {} 分享的稀有怪 {} @{}", displayName, mobName, pos);
        notifyChat("§a[小沙雕] §e" + displayName + "§a发现了§d" + mobName + "!");
        XSDHUD.bigTitle.updateTitleMsg("§e" + displayName + "§a发现了§d" + mobName + "§a!", 3000);
        if (ConfigManager.dianaWarpOnShare.getValue()) {
            queueWarpCheck(pos);
        }
    }

    /**
     * 签名内容绑定当前服务器ID, 其他服务器发来的坐标会直接校验失败。
     */
    private static String signContent(String serverId, int x, int y, int z, String mobName) {
        return serverId + "|" + x + "|" + y + "|" + z + "|" + mobName;
    }

    private static String currentServerId() {
        String serverId = StatusManager.get().getServerID();
        return serverId == null || serverId.isEmpty() ? null : serverId;
    }

    private void sendTrackedMessage(String message) {
        pendingTrackedMessage = message;
        pendingTrackedPayload = message.startsWith("/pc ") ? message.substring(4) : message;
        pendingTrackedSentAt = System.currentTimeMillis();
        pendingTrackedAttempts = 1;
        pendingTrackedConfirmed = false;
        ToolList.sendChatMessage(message);
    }

    /**
     * 收到自己发送消息的回显后标记确认，避免 1 秒后误重发。
     */
    private void handlePendingMessageEcho(String message) {
        if (pendingTrackedMessage != null && !pendingTrackedConfirmed
                && message.contains(pendingTrackedPayload)) {
            pendingTrackedConfirmed = true;
        }
    }

    /**
     * 发送 1 秒后仍未收到自己的回显，重发同一条消息，最多总共发送 3 次。
     */
    private void updatePendingMessageRetry(long now) {
        if (pendingTrackedMessage == null) {
            return;
        }
        if (pendingTrackedConfirmed) {
            pendingTrackedMessage = null;
            return;
        }
        if (now - pendingTrackedSentAt < MESSAGE_CONFIRM_WINDOW_MS) {
            return;
        }
        if (pendingTrackedAttempts >= MAX_MESSAGE_ATTEMPTS) {
            pendingTrackedMessage = null;
            return;
        }
        pendingTrackedAttempts++;
        pendingTrackedSentAt = now;
        ToolList.sendChatMessage(pendingTrackedMessage);
        logger.debug("[Diana] 未收到消息回显, 重试第 {} 次", pendingTrackedAttempts);
    }

    /**
     * 自己分享的怪死亡后, 用相同 sign 通知队友移除对应 waypoint。
     */
    private void updateTrackedMobDeaths(long now) {
        if (trackedSharedMobs.isEmpty() || mc.level == null) {
            return;
        }
        Iterator<Map.Entry<Integer, TrackedMob>> iterator = trackedSharedMobs.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<Integer, TrackedMob> entry = iterator.next();
            TrackedMob tracked = entry.getValue();
            if (now - tracked.sharedAt > TRACKED_MOB_EXPIRE_MS) {
                iterator.remove();
                continue;
            }
            boolean onWorld = ToolList.getInstance().isEntityOnWorld(tracked.entity);
            boolean dead = !onWorld
                    || tracked.entity.isRemoved()
                    || (tracked.entity instanceof LivingEntity living && living.getHealth() <= 0);
            if (!dead) {
                continue;
            }
            iterator.remove();
            if (!isEnabled() || !canShareWithParty()) {
                continue;
            }
            sendTrackedMessage("/pc [SkyDiao] Mob died | RM" + tracked.sign);
            logger.debug("[Diana] 分享的稀有怪已死亡, 发送死亡消息 sign={}", tracked.sign);
        }
    }

    private void handleMobDeathMessage(String message) {
        if (!ConfigManager.dianaHelper.getValue() || !ConfigManager.dianaRareMobShare.getValue()) {
            return;
        }
        Matcher matcher = MOB_DEATH_PATTERN.matcher(message);
        if (!matcher.find()) {
            return;
        }
        String sign = matcher.group(1);
        if (sharedWaypoints.values().removeIf(waypoint -> sign.equals(waypoint.sign))) {
            logger.debug("[Diana] 收到死亡消息, 移除对应 waypoint sign={}", sign);
        }
    }

    /**
     * 每 tick 记录玩家周围 6 格内的点位；周围没有点位时保留上一次的快照。
     */
    private void updateNearbyPointsSnapshot() {
        if (mc.player == null) {
            return;
        }
        List<BlockPos> nearby = new ArrayList<>();
        for (Guess guess : activeGuesses) {
            for (BlockPos candidate : guess.candidates) {
                if (distanceToPlayer(candidate) <= NEARBY_POINT_RADIUS) {
                    nearby.add(candidate);
                }
            }
        }
        for (BlockPos pos : burrows.keySet()) {
            if (distanceToPlayer(pos) <= NEARBY_POINT_RADIUS) {
                nearby.add(pos);
            }
        }
        if (!nearby.isEmpty()) {
            nearbyPointsSnapshot.clear();
            nearbyPointsSnapshot.addAll(nearby);
        }
    }

    /**
     * 玩家死亡时，附近正在处理的点位视为失败，延迟 10 tick 后移除。
     */
    private void handlePlayerDeathMessage(String message) {
        if (!message.trim().startsWith("☠ You")) {
            return;
        }
        delayTickExecutor.delayExec(this::removeFailedPoints, FAILED_POINT_REMOVE_DELAY_TICKS);
    }

    private void removeFailedPoints() {
        if (nearbyPointsSnapshot.isEmpty()) {
            return;
        }
        for (BlockPos pos : new ArrayList<>(nearbyPointsSnapshot)) {
            removeDugPointFromGuess(pos);
            burrows.remove(pos);
        }
        logger.debug("[Diana] 玩家死亡, 移除了 {} 个附近点位", nearbyPointsSnapshot.size());
    }

    private void notifyInvalidSign() {
        notifyChat("§a[小沙雕] §c签名验证失败, 该Waypoint显示已跳过");
    }

    private void notifyChat(String message) {
        ToolList.printChatMessage(Component.literal(message));
    }

    private void removeBurrowsNear(BlockPos center, double range) {
        double rangeSq = range * range;
        burrows.entrySet().removeIf(entry -> entry.getKey().distSqr(center) <= rangeSq);
    }

    private void removeGuessesNear(BlockPos center, double range) {
        double rangeSq = range * range;
        activeGuesses.removeIf(guess -> guess.candidates.stream()
                .anyMatch(candidate -> candidate.distSqr(center) <= rangeSq));
    }

    private boolean isKnownPoint(BlockPos pos) {
        return burrows.containsKey(pos)
                || activeGuesses.stream().anyMatch(guess -> guess.candidates.contains(pos));
    }

    /**
     * 右键挖点后立即清理对应点；稍后到达的挖点聊天会再清理一次，逻辑是幂等的。
     */
    private void removeDugPointAt(BlockPos pos) {
        removeDugPointFromGuess(pos);
        removeGuessesNear(pos, 2);
        removeBurrowsNear(pos, 2);
    }

    /**
     * 只移除真正被挖掉的那个候选点，保留其他路径上的猜测点。
     */
    private void removeDugPointFromGuess(BlockPos dugPos) {
        for (int i = activeGuesses.size() - 1; i >= 0; i--) {
            Guess guess = activeGuesses.get(i);
            List<BlockPos> remaining = guess.candidates.stream()
                    .filter(candidate -> candidate.distSqr(dugPos) > 1)
                    .toList();
            if (remaining.size() == guess.candidates.size()) {
                continue;
            }
            if (remaining.isEmpty()) {
                activeGuesses.remove(i);
                continue;
            }

            int newIndex = 0;
            for (int j = 0; j < remaining.size(); j++) {
                if (remaining.get(j).equals(guess.current())) {
                    newIndex = j;
                    break;
                }
            }

            Guess updated = new Guess(remaining, guess.source, guess.type, guess.createdAt);
            updated.index = newIndex;
            activeGuesses.set(i, updated);
        }
    }

    private String currentSphinxQuestion = "";

    private void onChat(Component component, boolean overlay) {
        String message = ToolList.getInstance().deleteColorCode(ComponentHelper.unwrapSensitive(component).getString());
        long now = System.currentTimeMillis();

        handleDugOutRareMob(message, now);
        handleSharedWaypointMessage(message);
        handlePendingMessageEcho(message);
        handleMobDeathMessage(message);
        handlePlayerDeathMessage(message);

        boolean finishedChain = message.contains("You finished the Griffin burrow chain!");
        if (message.contains("You dug out a Griffin Burrow!") || finishedChain) {
            lastBurrowChatMs = now;
            // 每次挖完只做一次 warp 建议判断，延迟 1 tick 等新点位进入列表
            queueWarpCheck();
            arrowPoints.clear();
            particleFitter.reset();

            BlockPos dugPos = lastInteractedBurrow;
            if (dugPos != null && now - lastInteractedBurrowTime > INTERACTED_BURROW_VALID_MS) {
                dugPos = null;
            }
            if (dugPos == null && mc.player != null) {
                dugPos = mc.player.blockPosition();
            }
            lastInteractedBurrow = null;
            lastInteractedBurrowTime = 0;

            if (dugPos != null) {
                removeDugPointFromGuess(dugPos);
                // 完成整条链时只清理终点附近的残留，其他链路的猜测继续保留
                double cleanupRange = finishedChain ? 4 : 2;
                removeGuessesNear(dugPos, cleanupRange);
                removeBurrowsNear(dugPos, cleanupRange);
            }

            Matcher matcher = BURROW_PROGRESS_PATTERN.matcher(message);
            if (matcher.find()) {
                logger.debug("[Diana] 挖到埋点 {}/{}", matcher.group(1), matcher.group(2));
            }
            return;
        }

        if (message.contains("Defeat all the burrow defenders in order to dig it!")) {
            lastBurrowChatMs = now;
            return;
        }

        if (message.contains("You have cleared your griffin burrows!")) {
            clearAll();
            logger.debug("[Diana] 已清空所有埋点，重置猜测");
        }

        if (ConfigManager.dianaSphinxAnswer.getValue()) {
            if (sphinxAnswer.containsKey(message.trim())) {
                currentSphinxQuestion = message.trim();
                logger.info("当前问题: {}", currentSphinxQuestion);
            }
            if(currentSphinxQuestion != null) {
                String answer = sphinxAnswer.get(currentSphinxQuestion);
                if(answer != null) {
                    if (message.contains(answer)) {
                        if (component.getStyle().getClickEvent() instanceof ClickEvent.RunCommand(String command) && command.startsWith("/")) {
                            currentSphinxQuestion = null;
                            ToolList.printChatMessage(Component.literal("§a[小沙雕] 自动作答: §e" + command));
                            ToolList.sendChatMessage(command);
                        }
                    }
                }
            }
        }
    }

    private boolean onIngameClick(CustomFabricEvents.ClickType type) {
        if (!isEnabled() || mc.player == null) {
            return false;
        }

        if (type == CustomFabricEvents.ClickType.RIGHT) {
            if (!hasSpadeInHand()) {
                return false;
            }
            // 右键点击已知点位视为已经挖掉，立即从猜测/埋点里移除
            if (mc.hitResult instanceof BlockHitResult hitResult) {
                BlockPos clicked = hitResult.getBlockPos();
                if (isKnownPoint(clicked)) {
                    lastInteractedBurrow = clicked;
                    lastInteractedBurrowTime = System.currentTimeMillis();
                    removeDugPointAt(clicked);
                }
            }
            // 粒子先到时不要立刻重置，否则会丢掉这一轮已经采集到的点
            if (System.currentTimeMillis() - lastLavaParticleMs < 200) {
                return false;
            }
            particleFitter.reset();
            lastSpadeClickMs = System.currentTimeMillis();
            return false;
        }

        if (type == CustomFabricEvents.ClickType.LEFT) {
            BlockPos clicked = mc.hitResult instanceof BlockHitResult hitResult ? hitResult.getBlockPos() : null;
            if (clicked != null) {
                boolean knownPoint = burrows.containsKey(clicked)
                        || activeGuesses.stream().anyMatch(guess -> guess.candidates.contains(clicked));
                if (knownPoint) {
                    lastInteractedBurrow = clicked;
                    lastInteractedBurrowTime = System.currentTimeMillis();
                }
                burrows.remove(clicked);
            }

            // 铲子猜测误差较大，看着某个铲子猜测左键时直接移除该猜测
            if (activeGuesses.removeIf(guess -> guess.source == Source.SPADE
                    && isLookingAt(Vec3.atCenterOf(guess.current()), 2.0, 80))) {
                return false;
            }

            if (clicked != null) {
                for (Guess guess : activeGuesses) {
                    if (!guess.candidates.contains(clicked)) {
                        continue;
                    }
                    Guess expected = guess;
                    delayTickExecutor.delayExec(() -> {
                        if (activeGuesses.contains(expected) && System.currentTimeMillis() - lastBurrowChatMs > 400) {
                            advanceGuess(expected, "点击的候选没有挖到埋点");
                        }
                    }, 4);
                }
            }
        }
        return false;
    }

    private void onTick(Minecraft minecraft) {
        long now = System.currentTimeMillis();
        updateHubLeaveTimer(now);
        updateSharedWaypoints(now);
        updateTrackedMobDeaths(now);
        updatePendingMessageRetry(now);
        pruneOutOfRangePoints();
        updateNearbyPointsSnapshot();
        updateWarpSuggestion();
        recentArrowRays.entrySet().removeIf(entry -> now - entry.getValue() > ARROW_DUPLICATE_MS);

        boolean spadeInHand = hasSpadeInHand();

        long undetectedExpire = spadeInHand ? 500 : 5000;
        burrows.entrySet().removeIf(entry -> {
            // 超出挖宝范围的埋点一定是误识别
            if (!isInBurrowArea(entry.getKey())) {
                return true;
            }
            BurrowParticleData data = entry.getValue();
            if (data.detected) {
                // 已确认类型的点位如果被挖掉或上方被占用，立即移除
                return isPointInvalid(entry.getKey()) || now - data.detectedAt > GUESS_EXPIRE_MS;
            }
            return now - data.lastSeen > undetectedExpire;
        });

        boolean canCheckParticles = spadeInHand && isEnabled();

        for (Guess guess : new ArrayList<>(activeGuesses)) {
            if (now - guess.createdAt > GUESS_EXPIRE_MS) {
                activeGuesses.remove(guess);
                continue;
            }
            // 已识别出类型的猜测点被挖掉或上方被占用后同样立即移除
            if (guess.type != BurrowType.UNKNOWN && isPointInvalid(guess.current())) {
                activeGuesses.remove(guess);
                continue;
            }
            if (mc.level != null && guess.source == Source.SPADE && !isBlockValid(guess.current())) {
                activeGuesses.remove(guess);
                continue;
            }
            // 箭头猜测的多个候选点也逐个校验：玩家 80 格内已经能确定失效的候选直接剔除
            if (mc.level != null && guess.source == Source.ARROW && guess.candidates.size() > 1) {
                List<BlockPos> remaining = new ArrayList<>();
                for (BlockPos candidate : guess.candidates) {
                    boolean nearby = distanceToPlayer(candidate) <= PREDICTION_AIR_CHECK_DISTANCE;
                    if (nearby && (isPointInvalid(candidate) || !isBlockValid(candidate))) {
                        continue;
                    }
                    remaining.add(candidate);
                }
                if (remaining.size() != guess.candidates.size()) {
                    if (remaining.isEmpty()) {
                        activeGuesses.remove(guess);
                        logger.debug("[Diana] 80格内的箭头候选点全部失效，清除该猜测");
                        continue;
                    }
                    int newIndex = remaining.indexOf(guess.current());
                    if (newIndex < 0) {
                        // 当前候选被剔除后，顺延到它后面的候选
                        newIndex = Math.min(guess.index, remaining.size() - 1);
                    }
                    Guess updated = new Guess(remaining, Source.ARROW, guess.type, guess.createdAt);
                    updated.index = newIndex;
                    activeGuesses.set(activeGuesses.indexOf(guess), updated);
                    logger.debug("[Diana] 剔除 {} 个80格内失效的箭头候选点，剩余 {} 个",
                            guess.candidates.size() - remaining.size(), remaining.size());
                    continue;
                }
            }
            if (guess.source != Source.DETECTED && isAirPredictionNearby(guess.current())) {
                advanceGuess(guess, "预测点位是空气方块");
                continue;
            }
            if (guess.source == Source.DETECTED) {
                continue;
            }

            boolean nearby = distanceToPlayer(guess.current()) <= GUESS_PARTICLE_CHECK_DISTANCE;
            if (!canCheckParticles || !nearby) {
                guess.nearSince = 0;
                continue;
            }
            if (guess.nearSince == 0) {
                guess.nearSince = now;
            }

            long reference = Math.max(guess.nearSince, guess.lastParticleSeen);
            if (now - reference >= GUESS_PARTICLE_TIMEOUT_MS) {
                advanceGuess(guess, "周围10格2秒内没有有效粒子");
            }
        }
    }

    /**
     * 分享的 waypoint 只对当前世界有效，靠近 5 格持续 1 秒或超过 60 秒就移除。
     */
    private void updateSharedWaypoints(long now) {
        sharedRareEntities.entrySet().removeIf(entry -> now - entry.getValue() > RARE_MOB_DEDUPE_MS);
        if (pendingRareMob != null && now - pendingRareMobAt > RARE_MOB_MATCH_WINDOW_MS) {
            pendingRareMob = null;
        }

        if (!ConfigManager.dianaHelper.getValue() || !ConfigManager.dianaRareMobShare.getValue()) {
            sharedWaypoints.clear();
            return;
        }
        // 所有分享点（包括自己发的）靠近 5 格持续 1 秒、超出挖宝范围或超过 60 秒就移除
        sharedWaypoints.values().removeIf(waypoint -> {
            if (now - waypoint.receivedAt > SHARED_WAYPOINT_TIMEOUT_MS || !isInBurrowArea(waypoint.pos)) {
                return true;
            }
            if (mc.player == null || distanceToPlayer(waypoint.pos) > SHARED_WAYPOINT_REMOVE_DISTANCE) {
                waypoint.nearSince = 0;
                return false;
            }
            if (waypoint.nearSince == 0) {
                waypoint.nearSince = now;
            }
            return now - waypoint.nearSince >= SHARED_WAYPOINT_NEAR_REMOVE_DELAY_MS;
        });
    }

    /**
     * 对已经存在的猜测点做范围筛查，剔除超出挖宝范围的候选。
     */
    private void pruneOutOfRangePoints() {
        for (int i = activeGuesses.size() - 1; i >= 0; i--) {
            Guess guess = activeGuesses.get(i);
            boolean hasOutOfRange = guess.candidates.stream().anyMatch(candidate -> !isInBurrowArea(candidate));
            if (!hasOutOfRange) {
                continue;
            }

            List<BlockPos> remaining = guess.candidates.stream()
                    .filter(DianaHelperListener::isInBurrowArea)
                    .toList();
            if (remaining.isEmpty()) {
                activeGuesses.remove(i);
                logger.debug("[Diana] 移除超出挖宝区域的已有猜测: {}", guess.current());
                continue;
            }

            int newIndex = remaining.indexOf(guess.current());
            Guess updated = new Guess(remaining, guess.source, guess.type, guess.createdAt);
            updated.index = newIndex < 0 ? Math.min(guess.index, remaining.size() - 1) : newIndex;
            activeGuesses.set(i, updated);
            logger.debug("[Diana] 剔除已有猜测中超出挖宝区域的候选，剩余 {} 个", remaining.size());
        }
    }

    /**
     * 延迟 1 tick 再触发 warp 建议判断，确保新的点位/分享点已经进入列表。
     */
    private void queueWarpCheck() {
        queueWarpCheck(null);
    }

    /**
     * @param target 指定要传送到哪个点位；null 表示按离玩家最近的点位判断
     */
    private void queueWarpCheck(BlockPos target) {
        warpCheckTarget = target;
        delayTickExecutor.delayExec(() -> warpCheckPending = true, 2);
    }

    /**
     * 参考 SkyHanni：当最近的点位离玩家太远，而某个 warp 点离该点位更近时，提示按快捷键传送。
     */
    private void updateWarpSuggestion() {
        if (!ConfigManager.dianaWarpSuggestion.getValue()) {
            warpCheckPending = false;
            if (activeWarpSuggestion != null) {
                activeWarpSuggestion = null;
                fastWarpListener.clearPendingCommand();
            }
            return;
        }
        if (!warpCheckPending) {
            return;
        }

        BlockPos explicitTarget = warpCheckTarget;
        BlockPos target = explicitTarget != null ? explicitTarget : findNearestTarget();
        if (target == null) {
            // 刚挖完时新的点位可能还没生成，等下一 tick 再判断
            return;
        }
        // 每次挖点/分享只判断一次，避免点位变化导致提示抖动
        warpCheckPending = false;
        warpCheckTarget = null;

        WarpTarget best = findBestWarp(target);
        if (best == null) {
            return;
        }

        if (ConfigManager.dianaWarpAuto.getValue()) {
            startAutoWarp(best, explicitTarget);
        } else {
            activeWarpSuggestion = best;
            fastWarpListener.addPendingCommand(best.command, best.displayName);
        }
    }

    /**
     * 自动传送：等待期间如果最近点位/推荐 warp 发生变化，用最新结果重新计时，避免传送到过期目标。
     */
    private void startAutoWarp(WarpTarget warp, BlockPos explicitTarget) {
        fastWarpListener.clearPendingCommand();
        XSDHUD.bigTitle.updateTitleMsg("§a自动传送你到§b" + warp.displayName, 1000);

        ToolList.addThreadedTask(() -> {
            try {
                Thread.sleep(AUTO_WARP_DELAY_MS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
            mc.execute(() -> {
                if (!ConfigManager.dianaWarpSuggestion.getValue() || !ConfigManager.dianaWarpAuto.getValue()) {
                    return;
                }

                BlockPos target;
                if (explicitTarget != null) {
                    // 分享触发的传送：只针对这个分享点，分享点消失就取消
                    if (!hasSharedWaypointAt(explicitTarget)) {
                        notifyChat("§a[小沙雕] §e传送点变更, 当前传送已取消");
                        XSDHUD.bigTitle.updateTitleMsg("§e传送点变更, 当前传送已取消", 1000);
                        return;
                    }
                    target = explicitTarget;
                } else {
                    target = findNearestTarget();
                }

                WarpTarget latest = target == null ? null : findBestWarp(target);
                if (latest == null) {
                    // 等待期间出现了更近的点位，已经不值得 warp
                    if (target != null) {
                        notifyChat("§a[小沙雕] §e传送点变更, 当前传送已取消");
                        XSDHUD.bigTitle.updateTitleMsg("§e传送点变更, 当前传送已取消", 1000);
                    }
                    return;
                }
                if (latest != warp) {
                    notifyChat("§a[小沙雕] §e传送点变更, 尝试传送到新的位置");
                    startAutoWarp(latest, explicitTarget);
                    return;
                }
                ToolList.sendChatMessage(warp.command);
                logger.debug("[Diana] 自动执行传送: {}", warp.command);
            });
        }, null);
    }

    private boolean hasSharedWaypointAt(BlockPos pos) {
        for (SharedWaypoint waypoint : sharedWaypoints.values()) {
            if (waypoint.pos.equals(pos)) {
                return true;
            }
        }
        return false;
    }

    private WarpTarget findBestWarp(BlockPos target) {
        if (!isEnabled() || mc.player == null) {
            return null;
        }

        Vec3 targetCenter = Vec3.atCenterOf(target);
        double playerDistance = mc.player.position().distanceTo(targetCenter);

        WarpTarget best = null;
        double bestDistance = Double.MAX_VALUE;
        for (WarpTarget warp : WarpTarget.values()) {
            if (!warp.configOption.getValue()) {
                continue;
            }
            double distance = warp.location.distanceTo(targetCenter) + warp.extraBlocks;
            if (distance < bestDistance) {
                bestDistance = distance;
                best = warp;
            }
        }
        return best != null && playerDistance - bestDistance > WARP_DISTANCE_DIFFERENCE ? best : null;
    }

    private BlockPos findNearestTarget() {
        BlockPos best = null;
        double bestDistanceSq = Double.MAX_VALUE;

        for (Guess guess : activeGuesses) {
            double distanceSq = mc.player.distanceToSqr(Vec3.atCenterOf(guess.current()));
            if (distanceSq < bestDistanceSq) {
                bestDistanceSq = distanceSq;
                best = guess.current();
            }
        }
        for (Map.Entry<BlockPos, BurrowParticleData> entry : burrows.entrySet()) {
            if (!entry.getValue().detected) {
                continue;
            }
            double distanceSq = mc.player.distanceToSqr(Vec3.atCenterOf(entry.getKey()));
            if (distanceSq < bestDistanceSq) {
                bestDistanceSq = distanceSq;
                best = entry.getKey();
            }
        }
        for (SharedWaypoint waypoint : sharedWaypoints.values()) {
            double distanceSq = mc.player.distanceToSqr(Vec3.atCenterOf(waypoint.pos));
            if (distanceSq < bestDistanceSq) {
                bestDistanceSq = distanceSq;
                best = waypoint.pos;
            }
        }
        return best;
    }

    private void onLevelChange(Minecraft minecraft, ClientLevel level) {
        // 离开世界/Hub 时先保留点位，由 onTick 中的 20 分钟计时统一清理
        resetTransientState();
        sharedWaypoints.clear();
        sharedRareEntities.clear();
        trackedSharedMobs.clear();
        pendingRareMob = null;
        activeWarpSuggestion = null;
        warpCheckPending = false;
        warpCheckTarget = null;
        pendingTrackedMessage = null;
        nearbyPointsSnapshot.clear();
        fastWarpListener.clearPendingCommand();
    }

    /**
     * 离开 Hub 后保留点位，20 分钟内回到 Hub 会取消清理。
     */
    private void updateHubLeaveTimer(long now) {
        boolean hasPoints = !activeGuesses.isEmpty() || !burrows.isEmpty();
        if (!hasPoints) {
            leftHubAt = 0;
            return;
        }

        boolean inHub = mc.level != null && mc.player != null
                && "hub".equalsIgnoreCase(StatusManager.get().getMode());

        if (inHub) {
            if (leftHubAt != 0 && now - leftHubAt >= LEAVE_HUB_CLEAR_MS) {
                clearAll();
            }
            leftHubAt = 0;
            return;
        }

        if (leftHubAt == 0) {
            leftHubAt = now;
        } else if (now - leftHubAt >= LEAVE_HUB_CLEAR_MS) {
            clearAll();
        }
    }

    private void onRenderWorld(LevelRenderContext context) {
        if (!isEnabled() || mc.player == null) {
            return;
        }

        List<Guess> visibleGuesses = new ArrayList<>(activeGuesses);

        boolean hasDetected = false;
        for (BurrowParticleData data : burrows.values()) {
            if (data.detected) {
                hasDetected = true;
                break;
            }
        }
        if (visibleGuesses.isEmpty() && !hasDetected && sharedWaypoints.isEmpty()) {
            return;
        }

        RenderUtils.WorldRender wrLine = RenderUtils.createWorldRenderInstance(context, CustomRenderPipeline.THROUGH_WALLS_LINE);
        RenderUtils.WorldRender wrFill = RenderUtils.createWorldRenderInstance(context, CustomRenderPipeline.THROUGH_WALLS_FILL);

        SharedWaypoint nearestShared = null;
        double nearestSharedDistanceSq = Double.MAX_VALUE;
        for (SharedWaypoint waypoint : sharedWaypoints.values()) {
            double distanceSq = mc.player.distanceToSqr(Vec3.atBottomCenterOf(waypoint.pos));
            if (distanceSq < nearestSharedDistanceSq) {
                nearestSharedDistanceSq = distanceSq;
                nearestShared = waypoint;
            }
            renderSharedWaypoint(context, wrLine, wrFill, waypoint);
        }

        BlockPos nearestPos = null;
        float nearestRed = 1f;
        float nearestGreen = 1f;
        float nearestBlue = 1f;
        double nearestDistanceSq = Double.MAX_VALUE;

        for (Map.Entry<BlockPos, BurrowParticleData> entry : burrows.entrySet()) {
            BurrowParticleData data = entry.getValue();
            if (!data.detected) {
                continue;
            }
            BlockPos pos = entry.getKey();
            if (visibleGuesses.stream().anyMatch(guess -> guess.current().equals(pos))) {
                continue;
            }
            Vec3 center = Vec3.atBottomCenterOf(pos);
            double distanceSq = mc.player.distanceToSqr(center);
            if (distanceSq < nearestDistanceSq) {
                nearestDistanceSq = distanceSq;
                nearestPos = pos;
                nearestRed = data.type.red;
                nearestGreen = data.type.green;
                nearestBlue = data.type.blue;
            }
            renderBurrow(context, wrLine, wrFill, pos, data.type);
        }

        for (Guess guess : visibleGuesses) {
            BlockPos pos = guess.current();
            Vec3 center = Vec3.atBottomCenterOf(pos);
            boolean spade = guess.source == Source.SPADE;
            BurrowType type = guess.type;

            float red;
            float green;
            float blue;
            String label;
            if (type != BurrowType.UNKNOWN) {
                red = type.red;
                green = type.green;
                blue = type.blue;
                label = type.text;
            } else {
                red = spade ? 1f : 0f;
                green = 1f;
                blue = 1f;
                label = spade
                        ? "§fGuess"
                        : "§bGuess " + (guess.index + 1) + "/" + guess.candidates.size();
            }

            if (guess.candidates.size() > 1) {
                for (int i = 0; i < guess.candidates.size(); i++) {
                    if (i == guess.index) {
                        continue;
                    }
                    RenderUtils.renderESP(wrLine, guess.candidates.get(i), 0.7f, 0.7f, 0.7f, 0.8f, false);
                }
            }

            RenderUtils.renderESP(wrFill, center, red, green, blue, 0.35f, true);
            RenderUtils.renderESP(wrLine, center, red, green, blue, 1f, false);

            RenderUtils.renderWaypoint(context, center.add(0, 1.2, 0), Component.literal(label), 1.414f);

            int distance = (int) Math.round(Math.sqrt(mc.player.distanceToSqr(center)));
            RenderUtils.renderWaypoint(context, center.add(0, 1.2, 0), Component.literal("§e" + distance + "m"), 1.414f, 10);

            double distanceSq = mc.player.distanceToSqr(center);
            if (distanceSq < nearestDistanceSq) {
                nearestDistanceSq = distanceSq;
                nearestPos = pos;
                nearestRed = red;
                nearestGreen = green;
                nearestBlue = blue;
            }
        }

        // 准星连线优先指向队友分享的稀有怪，其次才是自己这边的点位
        if (nearestShared != null) {
            RenderUtils.renderTrace(wrLine, Vec3.atBottomCenterOf(nearestShared.pos), 1f, 0.35f, 1f, 1f);
        } else if (nearestPos != null) {
            RenderUtils.renderTrace(wrLine, Vec3.atBottomCenterOf(nearestPos), nearestRed, nearestGreen, nearestBlue, 1f);
        }

        wrLine.finishDraw();
        wrFill.finishDraw();
    }

    private void renderBurrow(
            LevelRenderContext context,
            RenderUtils.WorldRender wrLine,
            RenderUtils.WorldRender wrFill,
            BlockPos pos,
            BurrowType type
    ) {
        Vec3 center = Vec3.atBottomCenterOf(pos);
        RenderUtils.renderESP(wrFill, center, type.red, type.green, type.blue, 0.35f, true);
        RenderUtils.renderESP(wrLine, center, type.red, type.green, type.blue, 1f, false);
        RenderUtils.renderWaypoint(context, center.add(0, 1.2, 0), Component.literal(type.text), 1.414f);

        int distance = (int) Math.round(Math.sqrt(mc.player.distanceToSqr(center)));
        RenderUtils.renderWaypoint(context, center.add(0, 1.2, 0), Component.literal("§e" + distance + "m"), 1.414f, 10);
    }

    private void renderSharedWaypoint(
            LevelRenderContext context,
            RenderUtils.WorldRender wrLine,
            RenderUtils.WorldRender wrFill,
            SharedWaypoint waypoint
    ) {
        Vec3 center = Vec3.atBottomCenterOf(waypoint.pos);
        RenderUtils.renderESP(wrFill, center, 1f, 0.35f, 1f, 0.35f, true);
        RenderUtils.renderESP(wrLine, center, 1f, 0.35f, 1f, 1f, false);
        RenderUtils.renderWaypoint(context, center.add(0, 1.2, 0),
                Component.literal("§d" + waypoint.playerName + "'s " + waypoint.mobName), 1.414f);

        int distance = (int) Math.round(Math.sqrt(mc.player.distanceToSqr(center)));
        RenderUtils.renderWaypoint(context, center.add(0, 1.2, 0), Component.literal("§e" + distance + "m"), 1.414f, 10);
    }

    private static boolean isInBurrowArea(BlockPos pos) {
        return pos.getX() >= BURROW_AREA_MIN_X && pos.getX() <= BURROW_AREA_MAX_X
                && pos.getZ() >= BURROW_AREA_MIN_Z && pos.getZ() <= BURROW_AREA_MAX_Z;
    }

    private boolean isBlockValid(BlockPos pos) {
        if (mc.level == null) {
            return false;
        }
        if (!mc.level.isLoaded(pos)) {
            return true;
        }
        BlockState state = mc.level.getBlockState(pos);
        if (state.getBlock() != Blocks.GRASS_BLOCK) {
            return false;
        }
        Block blockAbove = mc.level.getBlockState(pos.above()).getBlock();
        return ALLOWED_BLOCKS_ABOVE.contains(blockAbove);
    }

    /**
     * 距离预测点位 80 格内时，如果点位是空气，或上方 1~2 格被非装饰方块占用，
     * 说明这个预测已经明显错误。
     */
    private boolean isAirPredictionNearby(BlockPos pos) {
        if (mc.level == null || mc.player == null) {
            return false;
        }
        if (distanceToPlayer(pos) > PREDICTION_AIR_CHECK_DISTANCE) {
            return false;
        }
        return isPointInvalid(pos);
    }

    /**
     * 点位本身是空气，或者上方 1~2 格出现非装饰方块（箱子、怪物等），都视为无效点位。
     */
    private boolean isPointInvalid(BlockPos pos) {
        if (mc.level == null || !mc.level.isLoaded(pos)) {
            return false;
        }
        if (mc.level.getBlockState(pos).isAir()) {
            return true;
        }
        return isBlockOccupied(pos.above()) || isBlockOccupied(pos.above(2));
    }

    private boolean isBlockOccupied(BlockPos pos) {
        BlockState state = mc.level.getBlockState(pos);
        if (state.isAir()) {
            return false;
        }
        // 花草、树叶、栅栏等装饰方块不算占用，避免误删花丛里的埋点
        return !ALLOWED_BLOCKS_ABOVE.contains(state.getBlock());
    }

    private boolean isLookingAt(Vec3 target, double maxAngleDegrees, double maxDistance) {
        if (mc.player == null) {
            return false;
        }
        Vec3 eye = mc.player.getEyePosition();
        Vec3 toTarget = target.subtract(eye);
        double distance = toTarget.length();
        if (distance > maxDistance || distance < 1e-6) {
            return false;
        }
        Vec3 look = mc.player.getViewVector(1.0f).normalize();
        double dot = Math.max(-1, Math.min(1, look.dot(toTarget.normalize())));
        double angle = Math.toDegrees(Math.acos(dot));
        return angle < maxAngleDegrees;
    }

    private double distanceToPlayer(BlockPos pos) {
        if (mc.player == null) {
            return Double.MAX_VALUE;
        }
        return mc.player.position().distanceTo(Vec3.atCenterOf(pos));
    }

    private boolean hasSpadeInHand() {
        if (mc.player == null) {
            return false;
        }
        ItemStack stack = mc.player.getMainHandItem();
        String itemId = ToolList.getInstance().tryGetSkyblockItemId(stack);
        return itemId != null && itemId.toUpperCase(Locale.ROOT).contains("SPADE");
    }

    private boolean isEnabled() {
        return ConfigManager.dianaHelper.getValue()
                && mc.level != null && mc.player != null
                && "hub".equals(StatusManager.get().getMode());
    }

    private enum Source {
        SPADE,
        ARROW,
        DETECTED,
    }

    private enum BurrowType {
        START("§aStart", 0.2f, 1f, 0.2f),
        MOB("§cMob", 1f, 0.2f, 0.2f),
        TREASURE("§6Treasure", 1f, 0.8f, 0f),
        UNKNOWN("§fGuess", 1f, 1f, 1f),
        ;

        private final String text;
        private final float red;
        private final float green;
        private final float blue;

        BurrowType(String text, float red, float green, float blue) {
            this.text = text;
            this.red = red;
            this.green = green;
            this.blue = blue;
        }
    }

    private record BurrowParticle(BurrowType type, boolean enchantMarker) {
    }

    private static final class SharedWaypoint {
        private final BlockPos pos;
        private final String mobName;
        private final String playerName;
        private final String sign;
        private final long receivedAt;
        /** 玩家进入 5 格范围的起始时间，0 表示当前不在范围内。 */
        private long nearSince;

        private SharedWaypoint(BlockPos pos, String mobName, String playerName, String sign, long receivedAt) {
            this.pos = pos;
            this.mobName = mobName;
            this.playerName = playerName;
            this.sign = sign;
            this.receivedAt = receivedAt;
        }
    }

    private static final class TrackedMob {
        private final Entity entity;
        private final String sign;
        private final long sharedAt;

        private TrackedMob(Entity entity, String sign, long sharedAt) {
            this.entity = entity;
            this.sign = sign;
            this.sharedAt = sharedAt;
        }
    }

    /**
     * Hub 可用 warp 点，坐标和额外惩罚格数参考 SkyHanni 的 Warps 数据。
     */
    private enum WarpTarget {
        HUB("Hub", "/warp hub", 0.5, 77, -0.5, 0, ConfigManager.dianaWarpHub),
        CASTLE("Castle", "/warp castle", -250, 130, 45, 10, ConfigManager.dianaWarpCastle),
        CRYPT("Crypt", "/warp crypt", -160.5, 62, -106.5, 15, ConfigManager.dianaWarpCrypt),
        DARK_AUCTION("Dark Auction", "/warp da", 91.5, 75, 173.5, 2, ConfigManager.dianaWarpDa),
        WIZARD("Wizard", "/warp wizard", 44.5, 119, 93.5, 0, ConfigManager.dianaWarpWizard),
        STONKS("Stonks", "/warp stonks", -36.5, 70, -81.5, 5, ConfigManager.dianaWarpStonks),
        ;

        private final String displayName;
        private final String command;
        private final Vec3 location;
        private final double extraBlocks;
        private final BooleanConfigOption configOption;

        WarpTarget(String displayName, String command, double x, double y, double z,
                   double extraBlocks, BooleanConfigOption configOption) {
            this.displayName = displayName;
            this.command = command;
            this.location = new Vec3(x, y, z);
            this.extraBlocks = extraBlocks;
            this.configOption = configOption;
        }
    }

    private static final class BurrowParticleData {
        private BurrowType type = BurrowType.UNKNOWN;
        private boolean hasEnchant;
        private boolean hasType;
        private boolean detected;
        private long lastSeen;
        private long detectedAt;
    }

    private static final class Guess {
        private final List<BlockPos> candidates;
        private final Source source;
        private final BurrowType type;
        private final long createdAt;
        private int index;
        private long nearSince;
        private long lastParticleSeen;

        private Guess(List<BlockPos> candidates, Source source) {
            this(candidates, source, BurrowType.UNKNOWN);
        }

        private Guess(List<BlockPos> candidates, Source source, BurrowType type) {
            this(candidates, source, type, System.currentTimeMillis());
        }

        private Guess(List<BlockPos> candidates, Source source, BurrowType type, long createdAt) {
            this.candidates = List.copyOf(candidates);
            this.source = source;
            this.type = type;
            this.createdAt = createdAt;
            this.lastParticleSeen = System.currentTimeMillis();
        }

        private BlockPos current() {
            return candidates.get(index);
        }
    }
}
