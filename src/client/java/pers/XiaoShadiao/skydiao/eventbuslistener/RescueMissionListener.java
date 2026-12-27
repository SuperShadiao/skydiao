package pers.XiaoShadiao.skydiao.eventbuslistener;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.phys.Vec3;
import pers.XiaoShadiao.skydiao.config.ConfigManager;
import pers.XiaoShadiao.skydiao.eventbuslistener.macro.MacroManagerListener;
import pers.XiaoShadiao.skydiao.utils.StatusManager;
import pers.XiaoShadiao.skydiao.utils.ToolList;
import pers.XiaoShadiao.skydiao.utils.renderutils.PathRenderer;

import java.awt.*;
import java.util.*;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 地狱（Crimson Isle）营救任务（Rescue Mission）人质路线数据。
 * <p>
 * 硬编码自 SkyHanni-REPO 仓库的 {@code constants/RescueMissionWaypoints.json}（2026-12-26 拉取），
 * 每个坐标是玩家脚下的方块，按数组顺序即为路线。
 * <p>
 * 路线由「阵营 + 阶位」唯一确定；野蛮人 S 阶有两套不同的路线（S1 / S2），
 * 游戏内无法自动区分，需要调用方自行选择。
 * <p>
 * 同时负责从任务板「Rescue」界面读取当前营救任务的阶位（{@link #getTier()}）。
 */
public class RescueMissionListener extends AbstractListener {

    /** 法师阵营。 */
    public static final String MAGE = "mage";
    /** 野蛮人阵营。 */
    public static final String BARB = "barb";

    /** 野蛮人 A 阶路线（41 个点）。 */
    private static final List<String> BARB_A = List.of(
            "2:113:-930", "6:113:-932", "11:113:-936", "11:113:-946", "13:113:-952",
            "14:113:-956", "9:117:-956", "9:117:-953", "13:120:-954", "13:120:-956",
            "9:123:-956", "9:123:-954", "13:125:-954", "13:125:-956", "9:128:-956",
            "9:128:-953", "13:131:-953", "14:131:-952", "14:135:-948", "11:135:-948",
            "11:134:-939", "12:134:-936", "12:130:-934", "12:130:-932", "13:130:-931",
            "17:134:-931", "17:134:-929", "15:137:-929", "15:139:-931", "14:139:-936",
            "12:140:-936", "8:139:-936", "5:139:-933", "4:139:-931", "4:146:-930",
            "5:147:-928", "7:147:-926", "10:147:-925", "14:147:-925", "16:147:-927",
            "16:147:-930"
    );

    /** 野蛮人 B 阶路线（34 个点）。 */
    private static final List<String> BARB_B = List.of(
            "-63:113:-932", "-60:113:-930", "-60:113:-927", "-54:113:-926", "-48:113:-926",
            "-47:113:-924", "-41:113:-923", "-36:113:-934", "-36:113:-937", "-32:113:-944",
            "-34:113:-958", "-34:114:-960", "-38:114:-973", "-39:113:-976", "-46:113:-981",
            "-43:113:-989", "-50:113:-990", "-51:113:-992", "-51:113:-1003", "-48:114:-1006",
            "-43:114:-1008", "-37:113:-1009", "-36:113:-1017", "-34:113:-1022", "-33:113:-1031",
            "-32:113:-1037", "-42:113:-1036", "-41:117:-1028", "-43:117:-1030", "-43:121:-1034",
            "-43:121:-1045", "-32:121:-1045", "-34:121:-1025", "-38:121:-1021"
    );

    /** 野蛮人 C 阶路线（29 个点）。 */
    private static final List<String> BARB_C = List.of(
            "-8:113:-897", "-8:113:-892", "-8:113:-884", "-9:113:-881", "-9:116:-877",
            "-5:119:-877", "-5:122:-881", "-9:125:-881", "-9:128:-877", "-5:131:-877",
            "-5:134:-881", "-5:134:-883", "-7:134:-883", "-7:134:-886", "-5:134:-890",
            "-8:134:-896", "-13:134:-896", "-13:134:-899", "-13:134:-912", "-15:134:-912",
            "-15:134:-914", "-14:134:-917", "-16:134:-919", "-19:134:-918", "-22:136:-917",
            "-26:136:-914", "-26:136:-905", "-26:136:-894", "-30:136:-888"
    );

    /** 野蛮人 D 阶路线（39 个点）。 */
    private static final List<String> BARB_D = List.of(
            "-44:113:-873", "-45:113:-884", "-56:113:-885", "-63:113:-883", "-67:113:-881",
            "-67:116:-877", "-71:119:-877", "-71:122:-881", "-67:125:-881", "-67:128:-877",
            "-71:131:-877", "-71:134:-881", "-69:134:-883", "-69:134:-886", "-71:134:-888",
            "-71:134:-895", "-67:134:-896", "-63:134:-896", "-56:134:-890", "-56:135:-887",
            "-52:135:-886", "-47:135:-882", "-40:137:-882", "-36:137:-882", "-27:135:-882",
            "-20:135:-882", "-15:134:-885", "-15:134:-887", "-12:134:-887", "-9:134:-886",
            "-9:134:-881", "-9:137:-877", "-5:140:-877", "-5:143:-881", "-9:146:-881",
            "-9:149:-877", "-5:152:-877", "-5:155:-881", "-7:155:-882"
    );

    /** 野蛮人 S1 阶路线（20 个点）。 */
    private static final List<String> BARB_S1 = List.of(
            "-63:113:-932", "-60:113:-931", "-58:113:-920", "-51:113:-912", "-52:113:-908",
            "-58:113:-908", "-59:113:-905", "-59:113:-897", "-58:113:-890", "-57:113:-886",
            "-44:113:-885", "-39:113:-885", "-34:113:-885", "-29:113:-885", "-16:113:-885",
            "-13:113:-887", "-13:118:-893", "-15:118:-893", "-15:122:-888", "-16:122:-886"
    );

    /** 野蛮人 S2 阶路线（60 个点）。 */
    private static final List<String> BARB_S2 = List.of(
            "-59:113:-993", "-53:113:-993", "-45:113:-992", "-37:113:-975", "-37:114:-973",
            "-34:114:-960", "-34:113:-958", "-34:113:-955", "-25:113:-946", "-19:113:-935",
            "-18:113:-927", "-18:113:-919", "-19:113:-916", "-23:113:-916", "-24:113:-912",
            "-23:113:-909", "-18:113:-906", "-18:113:-896", "-18:113:-889", "-14:113:-883",
            "-11:113:-883", "-10:113:-881", "-10:116:-877", "-9:116:-876", "-6:119:-876",
            "-4:119:-877", "-4:122:-880", "-5:122:-882", "-8:125:-882", "-10:125:-881",
            "-10:128:-878", "-9:128:-876", "-6:131:-876", "-4:131:-877", "-4:134:-880",
            "-6:134:-882", "-8:134:-883", "-9:134:-887", "-16:134:-903", "-16:134:-914",
            "-19:134:-916", "-22:136:-916", "-25:136:-912", "-26:136:-906", "-26:136:-892",
            "-44:136:-892", "-44:137:-894", "-46:127:-900", "-50:127:-900", "-50:125:-898",
            "-50:113:-897", "-53:113:-892", "-57:113:-892", "-59:113:-888", "-63:113:-887",
            "-63:118:-892", "-62:118:-893", "-62:122:-888", "-59:122:-888", "-59:122:-893"
    );

    /** 法师 A 阶路线（84 个点）。 */
    private static final List<String> MAGE_A = List.of(
            "-677:123:-978", "-679:124:-980", "-682:126:-980", "-683:127:-983", "-683:126:-985",
            "-683:125:-989", "-685:126:-993", "-684:127:-997", "-684:127:-1004", "-688:128:-1005",
            "-692:129:-1005", "-696:128:-1005", "-699:129:-1006", "-703:129:-1007", "-706:130:-1007",
            "-712:130:-1007", "-714:131:-1007", "-718:135:-1008", "-720:135:-1010", "-720:136:-1012",
            "-720:137:-1014", "-719:138:-1014", "-717:138:-1015", "-715:138:-1017", "-714:139:-1019",
            "-713:140:-1021", "-712:141:-1021", "-709:141:-1024", "-708:142:-1024", "-706:142:-1026",
            "-704:142:-1026", "-705:143:-1027", "-702:144:-1026", "-701:145:-1027", "-699:146:-1030",
            "-697:147:-1030", "-695:147:-1030", "-693:148:-1031", "-691:150:-1031", "-689:150:-1031",
            "-685:152:-1031", "-683:153:-1031", "-679:154:-1031", "-675:155:-1031", "-670:153:-1031",
            "-667:155:-1030", "-662:154:-1028", "-659:155:-1027", "-653:154:-1026", "-653:155:-1025",
            "-650:154:-1023", "-648:154:-1023", "-644:152:-1022", "-636:150:-1019", "-627:147:-1019",
            "-622:147:-1018", "-621:147:-1018", "-618:146:-1018", "-612:146:-1004", "-618:152:-1004",
            "-633:152:-997", "-635:153:-996", "-639:155:-993", "-643:155:-989", "-645:155:-984",
            "-652:150:-984", "-653:150:-993", "-645:144:-993", "-644:144:-985", "-649:140:-985",
            "-652:139:-983", "-653:139:-983", "-654:139:-983", "-655:139:-983", "-656:139:-983",
            "-657:139:-983", "-658:139:-983", "-659:139:-983", "-660:139:-983", "-661:140:-983",
            "-661:134:-984", "-663:132:-982", "-666:127:-980", "-665:123:-980"
    );

    /** 法师 B 阶路线（94 个点）。 */
    private static final List<String> MAGE_B = List.of(
            "-678:123:-978", "-680:125:-980", "-682:126:-981", "-683:126:-982", "-683:127:-983",
            "-683:126:-985", "-682:124:-985", "-682:126:-987", "-683:126:-989", "-685:126:-993",
            "-683:127:-996", "-683:127:-1000", "-685:127:-1004", "-692:129:-1005", "-701:129:-1006",
            "-713:130:-1007", "-716:133:-1007", "-720:135:-1010", "-720:136:-1012", "-718:137:-1013",
            "-717:138:-1015", "-715:138:-1017", "-712:141:-1021", "-708:142:-1024", "-705:143:-1027",
            "-702:145:-1027", "-699:146:-1030", "-697:147:-1030", "-694:147:-1031", "-692:149:-1031",
            "-688:150:-1031", "-685:152:-1031", "-683:153:-1031", "-679:154:-1031", "-674:155:-1031",
            "-669:154:-1031", "-667:155:-1030", "-663:154:-1030", "-658:153:-1031", "-654:153:-1031",
            "-651:151:-1038", "-648:148:-1043", "-645:139:-1047", "-643:130:-1048", "-645:123:-1049",
            "-643:123:-1044", "-643:124:-1043", "-641:125:-1044", "-639:126:-1045", "-639:126:-1046",
            "-639:126:-1047", "-639:126:-1048", "-639:126:-1049", "-640:126:-1049", "-641:126:-1049",
            "-641:126:-1050", "-642:126:-1050", "-642:126:-1051", "-642:126:-1052", "-642:126:-1053",
            "-642:126:-1054", "-641:126:-1054", "-641:126:-1055", "-641:126:-1056", "-640:126:-1056",
            "-639:126:-1056", "-639:126:-1057", "-638:126:-1057", "-637:126:-1057", "-636:126:-1057",
            "-635:126:-1057", "-634:126:-1057", "-633:126:-1057", "-632:126:-1057", "-627:124:-1056",
            "-624:126:-1057", "-624:129:-1062", "-625:129:-1063", "-631:134:-1063", "-632:136:-1060",
            "-624:143:-1060", "-624:145:-1063", "-630:150:-1064", "-632:150:-1066", "-633:152:-1067",
            "-636:152:-1065", "-638:152:-1062", "-642:153:-1059", "-644:154:-1057", "-647:155:-1055",
            "-647:156:-1052", "-647:157:-1049", "-644:160:-1048", "-638:159:-1054"
    );

    /** 法师 C 阶路线（16 个点）。 */
    private static final List<String> MAGE_C = List.of(
            "-622:137:-1031", "-623:130:-1030", "-626:131:-1023", "-630:128:-1016", "-636:123:-1014",
            "-637:123:-1011", "-648:123:-1011", "-672:123:-1019", "-685:123:-1032", "-692:123:-1036",
            "-706:123:-1030", "-713:123:-1026", "-718:123:-1014", "-724:123:-1011", "-727:122:-1004",
            "-728:122:-998"
    );

    /** 法师 D 阶路线（25 个点）。 */
    private static final List<String> MAGE_D = List.of(
            "-631:123:-993", "-629:123:-1003", "-627:123:-1012", "-623:123:-1021", "-629:123:-1027",
            "-633:123:-1027", "-636:123:-1029", "-634:123:-1032", "-635:123:-1036", "-638:123:-1039",
            "-642:123:-1039", "-643:124:-1042", "-644:123:-1045", "-650:123:-1048", "-655:123:-1051",
            "-659:123:-1052", "-662:124:-1051", "-668:124:-1049", "-669:123:-1044", "-673:123:-1041",
            "-676:123:-1038", "-682:123:-1037", "-688:123:-1036", "-687:123:-1042", "-685:123:-1049"
    );

    /**
     * 全部路线：key = 阵营（{@link #MAGE} / {@link #BARB}），
     * value = 阶位（A/B/C/D，野蛮人额外有 S1/S2）。
     */
    public static final Map<String, Map<String, List<BlockPos>>> ROUTES = buildRoutes();

    /** 名字含 Rescue 的界面里任务书所在的槽位（0 基，与 SkyHanni 一致）。 */
    private static final int QUEST_SLOT = 22;
    /** 任务界面标题关键字段。 */
    private static final String MENU_NAME = "Rescue";

    /** 当前读到的阶位，未读到为 null。 */
    private static volatile String tier;

    /** 野蛮人阵营 Undercover Agent 位置（取自 SkyHanni 岛屿图 "Undercover Agent (Barbarian)" 节点）。 */
    private static final BlockPos AGENT_BARB = new BlockPos(-16, 94, -844);
    /** 法师阵营 Undercover Agent 位置（"Undercover Agent (Mage)" 节点）。 */
    private static final BlockPos AGENT_MAGE = new BlockPos(-626, 120, -960);
    /** 标记颜色，对应 §5 深紫。 */
    private static final Color AGENT_COLOR = new Color(0xAA00AA);


    // ============================================

    private boolean trackingAgent;
    private BlockPos currentTrackingAgentPos;
    private String currentFaction;
    private boolean trackingHostage;

    @Override
    public String getListenerName() {
        return "RescueMissionListener";
    }

    @Override
    public void registerListeners() {
        ScreenEvents.AFTER_INIT.register(this::onScreenInit);
        ClientTickEvents.START_CLIENT_TICK.register(this::onTick);
        ClientReceiveMessageEvents.GAME.register(this::onChat);
        LevelRenderEvents.END_MAIN.register(this::onLastRender);
    }

    private void onLastRender(LevelRenderContext context) {
        if(trackingHostage && mc.player != null && ConfigManager.isleRescueMissionTracker.getValue()) {
            String tier1 = getTier();
            if("S".equals(tier1)) {
                tier1 = "S1";
            }

            List<BlockPos> route = getRoute(currentFaction, tier1);

            BlockPos nearestNode = route.stream()
                    .filter(node -> mc.player.distanceToSqr(Vec3.atLowerCornerOf(node)) < 49)
                    .min(Comparator.comparingDouble(node -> mc.player.distanceToSqr(Vec3.atLowerCornerOf(node))))
                    .orElse(null);

            if(nearestNode != null) {
                int fromIndex = route.indexOf(nearestNode);
                if(fromIndex != -1) {
                    route = route.subList(fromIndex, route.size() - 1);
                }
            }

            PathRenderer.renderPath(context, route, 255, 255, 255, true, true);
        }
    }

    private void onChat(Component component, boolean overlay) {
        if(mc.player != null && ConfigManager.isleRescueMissionTracker.getValue()) {
            String message = ToolList.getInstance().deleteColorCode(component.getString());

            if (message.startsWith("[NPC] Rescue Recruiter: ")) {
                if (mc.player.distanceToSqr(Vec3.atLowerCornerOf(AGENT_BARB)) < mc.player.distanceToSqr(Vec3.atLowerCornerOf(AGENT_MAGE))) {
                    currentTrackingAgentPos = AGENT_MAGE;
                    currentFaction = MAGE;
                } else {
                    currentTrackingAgentPos = AGENT_BARB;
                    currentFaction = BARB;
                }
                trackingAgent = true;
            } else if(message.startsWith("[NPC] Undercover Agent: ")) {
                trackingHostage = true;
            } else if(message.startsWith("[NPC] Hostage: ")) {
                trackingHostage = false;
            } else if(message.equals("You took too long and the agents found someone else.") || message.equals("The guards took the hostage away.")) {
                if(trackingAgent) {
                    MacroManagerListener.pathFinderV2Executor.stopExecution();
                }
                trackingHostage = false;
                trackingAgent = false;
            }
        }
    }

    /** 在地狱时给两个 Undercover Agent 挂上路径点，离开世界自动清除。 */
    private void onTick(Minecraft minecraft) {
        if (!"crimson_isle".equals(StatusManager.get().getMode()) || mc.player == null || !ConfigManager.isleRescueMissionTracker.getValue()) {
            trackingHostage = false;
            trackingAgent = false;
            return;
        }
//        markAgent(AGENT_BARB, "Undercover Agent (Barbarian)");
//        markAgent(AGENT_MAGE, "Undercover Agent (Mage)");


        if (trackingAgent) {
            if (tier == null) {
                trackingAgent = false;
                ToolList.printChatMessage(Component.literal("§a[小沙雕] §c请先打开委托墙上的救援任务面板, 让Mod读取阶位后, 再与NPC对话, 否则Mod不知道需要往哪里走!"));
                return;
            }
            if(!MacroManagerListener.pathFinderV2Executor.isRunning()) {
                MacroManagerListener.pathFinderV2Executor.startExecution(currentTrackingAgentPos);
                MacroManagerListener.pathFinderV2Executor.pauseExecution();
            } else if(mc.player.distanceToSqr(Vec3.atCenterOf(currentTrackingAgentPos)) < 25) {
                MacroManagerListener.pathFinderV2Executor.stopExecution();
                trackingAgent = false;
            }
        }
    }

//    private static void markAgent(BlockPos pos, String name) {
//        WaypointListener waypointListener = WaypointListener.waypointListener;
//        if (waypointListener.hasWaypoint(pos)) {
//            return;
//        }
//        waypointListener.addTempWaypoint(name, pos, AGENT_COLOR, true);
//    }


    /** 当前营救任务的阶位（S / A / B / C / D），没读到过就是 null。 */
    public static String getTier() {
        return tier;
    }

    private void onScreenInit(Minecraft minecraft, Screen screen, int width, int height) {
        if(!ConfigManager.isleRescueMissionTracker.getValue()) {
            return;
        }

        if (!(screen instanceof AbstractContainerScreen<?> container)) {
            return;
        }
        if (!ToolList.getInstance().deleteColorCode(screen.getTitle().getString()).contains(MENU_NAME)) {
            return;
        }
        // 界面刚打开时物品数据可能还没到（甚至要等鼠标悬停才下发），每 tick 补读一次
        boolean[] found = {false};
        ScreenEvents.afterTick(screen).register(ignored -> {
            if (!found[0]) {
                found[0] = updateTier(container);
            }
        });
    }

    /** 读到阶位就更新并返回 true。 */
    private static boolean updateTier(AbstractContainerScreen<?> container) {
        String parsed = parseTier(itemName(container.getMenu(), QUEST_SLOT));
        if (parsed == null) {
            parsed = scanTier(container.getMenu());
        }
        if (parsed == null) {
            return false;
        }
        tier = parsed;
        return true;
    }

    private static String itemName(AbstractContainerMenu menu, int index) {
        if (index < 0 || index >= menu.slots.size()) {
            return null;
        }
        Slot slot = menu.slots.get(index);
        return slot.hasItem() ? slot.getItem().getHoverName().getString() : null;
    }

    /** 兜底：槽位对不上时在容器里找名字符合「<阶位> Rescue Mission」的物品。 */
    private static String scanTier(AbstractContainerMenu menu) {
        for (Slot slot : menu.slots) {
            if (!slot.hasItem()) {
                continue;
            }
            String parsed = parseTier(slot.getItem().getHoverName().getString());
            if (parsed != null) {
                return parsed;
            }
        }
        return null;
    }

    /**
     * 取指定阵营、阶位的路线，取不到时返回空列表。
     *
     * @param faction {@link #MAGE} 或 {@link #BARB}
     * @param tier    A / B / C / D；野蛮人 S 阶请传 S1 或 S2（法师没有 S 阶数据）
     */
    public static List<BlockPos> getRoute(String faction, String tier) {
        return ROUTES.getOrDefault(faction.toLowerCase(Locale.ROOT), Collections.emptyMap())
                .getOrDefault(tier.toUpperCase(Locale.ROOT), Collections.emptyList());
    }

    /** 带圈阶位字母（任务板物品名显示的就是这种字符）→ 阶位字母。 */
    private static final Map<Character, String> CIRCLED_TIERS = Map.of(
            '\u24C8', "S", // Ⓢ
            '\u24B6', "A", // Ⓐ
            '\u24B7', "B", // Ⓑ
            '\u24B8', "C", // Ⓒ
            '\u24B9', "D"  // Ⓓ
    );

    /** 匹配「<阶位字符> Rescue Mission」，匹配前会先去掉颜色代码。 */
    private static final Pattern TIER_PATTERN =
            Pattern.compile("[\u24B6-\u24B9\u24C8SABCD]\\s*Rescue Mission");

    /**
     * 从任务板物品名解析阶位，兼容带圈字母（Ⓐ/Ⓑ/Ⓒ/Ⓓ/Ⓢ）和普通字母。
     *
     * @param itemName 物品显示名，可带颜色代码，例如 {@code "§5Ⓐ §cRescue Mission"}
     * @return S / A / B / C / D，名字里没有阶位或不是营救任务时返回 null
     */
    public static String parseTier(String itemName) {
        if (itemName == null) {
            return null;
        }
        Matcher matcher = TIER_PATTERN.matcher(ChatFormatting.stripFormatting(itemName));
        return matcher.find() ? toTierLetter(matcher.group().charAt(0)) : null;
    }

    /** 带圈字母转阶位字母；普通字母原样返回；其它字符返回 null。 */
    public static String toTierLetter(char tierChar) {
        String circled = CIRCLED_TIERS.get(tierChar);
        if (circled != null) {
            return circled;
        }
        return "SABCD".indexOf(tierChar) >= 0 ? String.valueOf(tierChar) : null;
    }

    private static Map<String, Map<String, List<BlockPos>>> buildRoutes() {
        Map<String, List<BlockPos>> barb = new LinkedHashMap<>();
        barb.put("A", parse(BARB_A));
        barb.put("B", parse(BARB_B));
        barb.put("C", parse(BARB_C));
        barb.put("D", parse(BARB_D));
        barb.put("S1", parse(BARB_S1));
        barb.put("S2", parse(BARB_S2));

        Map<String, List<BlockPos>> mage = new LinkedHashMap<>();
        mage.put("A", parse(MAGE_A));
        mage.put("B", parse(MAGE_B));
        mage.put("C", parse(MAGE_C));
        mage.put("D", parse(MAGE_D));

        Map<String, Map<String, List<BlockPos>>> routes = new LinkedHashMap<>();
        routes.put(BARB, Collections.unmodifiableMap(barb));
        routes.put(MAGE, Collections.unmodifiableMap(mage));
        return Collections.unmodifiableMap(routes);
    }

    /** 把 {@code "x:y:z"} 形式的原始数据转成方块坐标，只在类初始化时跑一次。 */
    private static List<BlockPos> parse(List<String> raw) {
        List<BlockPos> result = new ArrayList<>(raw.size());
        for (String point : raw) {
            String[] parts = point.split(":");
            result.add(new BlockPos(toInt(parts[0]), toInt(parts[1]), toInt(parts[2])));
        }
        return Collections.unmodifiableList(result);
    }

    private static int toInt(String value) {
        return (int) Math.round(Double.parseDouble(value));
    }
}
