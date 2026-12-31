package pers.XiaoShadiao.skydiao.eventbuslistener.mining;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import it.unimi.dsi.fastutil.objects.Object2IntLinkedOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLevelEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.Style;
import pers.XiaoShadiao.skydiao.config.ConfigManager;
import pers.XiaoShadiao.skydiao.hud.XSDHUD;
import pers.XiaoShadiao.skydiao.irc.XSDIRCConfig;
import pers.XiaoShadiao.skydiao.ircinner.api.v1.ChatPacket;
import pers.XiaoShadiao.skydiao.utils.StatusManager;
import pers.XiaoShadiao.skydiao.utils.ToolList;
import pers.XiaoShadiao.skydiao.utils.tab.TabReader;

import java.util.*;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class MineshaftShareListener extends AbstractMiningListener {

    private static final int MAX_SHAFT_PLAYERS = 4;
    private static final int MAX_INVITE_BATCH = MAX_SHAFT_PLAYERS - 1;

    private static final long CHAT_ACTION_DELAY_MS = 100L;
    private static final long PARTY_WARP_COOLDOWN_MS = 5000L;
    private static final long PARTY_WARP_COOLDOWN_MARGIN_MS = 300L;

    private static final long PARTY_LEAVE_TIMEOUT_MS = 1500L;
    private static final long PARTY_JOIN_TIMEOUT_MS = 5000L;
    private static final long PARTY_WARP_TIMEOUT_MS = 3000L;
    private static final long MINESHAFT_ENTER_TIMEOUT_MS = 2000L;
    private static final long PARTY_DISBAND_TIMEOUT_MS = 1500L;
    private static final long SELF_JOIN_INVITE_TIMEOUT_MS = 5000L;
    private static final long SELF_JOIN_CONFIRM_TIMEOUT_MS = 2000L;
    private static final long SELF_INVITE_EXPIRE_MS = 60000L;

    private static final String CLOSED_MESSAGE = "The mineshaft entrance has caved in... it doesn't look like anyone else will be able to get in here.";

    private static final String RANK_PREFIX = "(?:\\[[^\\]]*]\\s*)*";
    private static final String PLAYER_NAME = "[A-Za-z0-9_]+";
    private static final Pattern PARTY_JOINED_REGEX = Pattern.compile("^\\s*" + RANK_PREFIX + "(?<name>" + PLAYER_NAME + ") joined the party\\.\\s*$");
    private static final Pattern SELF_JOINED_PARTY_REGEX = Pattern.compile("You have joined .*'s party!");
    private static final Pattern PARTY_INVITE_REGEX = Pattern.compile(RANK_PREFIX + "(?<name>" + PLAYER_NAME + ") has invited you to join their party!");
    private static final Pattern PARTY_LEFT_REGEX = Pattern.compile("^\\s*You left the party\\.\\s*$");
    private static final Pattern NOT_IN_PARTY_REGEX = Pattern.compile("^\\s*You are not (?:currently )?in a party\\.\\s*$");
    private static final Pattern PARTY_DISBANDED_REGEX = Pattern.compile("has disbanded the party!|The party was disbanded");
    private static final Pattern WARPED_REGEX = Pattern.compile("^\\s*⚔\\s*" + RANK_PREFIX + "(?<name>" + PLAYER_NAME + ") warped to your instance\\s*$");
    private static final Pattern ON_SERVER_REGEX = Pattern.compile("^\\s*✮\\s*" + RANK_PREFIX + "(?<name>" + PLAYER_NAME + ") is on your server\\s*$");
    private static final Pattern NOT_ALLOWED_REGEX = Pattern.compile("^\\s*✖\\s*" + RANK_PREFIX + "(?<name>" + PLAYER_NAME + ") is not allowed on your server!\\s*$");
    private static final Pattern ENTERED_MINESHAFT_REGEX = Pattern.compile("^\\s*⛏\\s*(?<name>" + PLAYER_NAME + ") entered the mineshaft!\\s*$");
    private static final Pattern WARP_COOLDOWN_REGEX = Pattern.compile("Please wait 5 seconds between SkyBlock warps!");

    private final ReentrantLock partyLock = new ReentrantLock();
    private final BlockingQueue<String> chatQueue = new LinkedBlockingQueue<>();
    private final AtomicInteger chatCaptureCount = new AtomicInteger();
    private final Set<String> shaftOccupants = ConcurrentHashMap.newKeySet();
    private final Map<String, Long> recentPartyInvites = new ConcurrentHashMap<>();

    private final Map<Long, String> availableShaftPlayerNames = new HashMap<>();
    public Queue<String> playerList = new ConcurrentLinkedDeque<>();

    public Collection<String> getAvailableShaftPlayerNames() {
        return availableShaftPlayerNames.values();
    }

    public boolean inMineshaftDebug;

    private final List<CorpseType> corpses = new ArrayList<>();
    private MineshaftType currentShaftType;
    private boolean isShaftTypeCorpseInited;

    private volatile boolean allowShare;
    private volatile boolean mineshaftClosed;
    private volatile boolean inParty;
    private volatile boolean wasInMineshaft;
    private volatile long lastPartyWarpAt;

    private volatile boolean inviteThreadRunning;

    enum CorpseType {
        UMBER("§6"),
        TUNGSTEN("§7"),
        LAPIS("§9"),
        ;
        public final String color;

        CorpseType(String color) {
            this.color = color;
        }
    }

    enum MineshaftType {
        TOPA_1("§e", "Topaz 1"),
        TOPA_2("§e", "Topaz 2"),
        SAPP_1("§b", "Sapphire 1"),
        SAPP_2("§b", "Sapphire 2"),
        AMET_1("§5", "Amethyst 1"),
        AMET_2("§5", "Amethyst 2"),
        AMBE_1("§6", "Amber 1"),
        AMBE_2("§6", "Amber 2"),
        JADE_1("§a", "Jade 1"),
        JADE_2("§a", "Jade 2"),
        TITA_1("§7", "Titanium 1"),
        UMBE_1("§6", "Umber 1"),
        TUNG_1("§7", "Tungsten 1"),
        FAIR_1("§f", "Vanguard"),
        RUBY_1("§c", "Ruby 1"),
        RUBY_2("§c", "Ruby 2"),
        RUBY_C("§c", "Ruby Crystal"),
        ONYX_1("§0", "Onyx 1"),
        ONYX_2("§0", "Onyx 2"),
        ONYX_C("§0", "Onyx Crystal"),
        AQUA_1("§9", "Aquamarine 1"),
        AQUA_2("§9", "Aquamarine 2"),
        AQUA_C("§9", "Aquamarine Crystal"),
        CITR_1("§4", "Citrine 1"),
        CITR_2("§4", "Citrine 2"),
        CITR_C("§4", "Citrine Crystal"),
        PERI_1("§2", "Peridot 1"),
        PERI_2("§2", "Peridot 2"),
        PERI_C("§2", "Peridot Crystal"),
        JASP_1("§d", "Jasper 1"),
        JASP_C("§d", "Jasper Crystal"),
        OPAL_1("§f", "Opal 1"),
        OPAL_C("§f", "Opal Crystal"),
        LITT_L("§b", "Littlefoot's Den"),
                ;

        public final String color;
        public final String rawName;
        MineshaftType(String s, String s1) {
            color = s;
            rawName = s1;
        }
        public String displayName() {
            return color + rawName;
        }
        @Override
        public String toString() {
            return displayName();
        }
    }

    @Override
    public String getListenerName() {
        return "MineshaftShareListener";
    }

    @Override
    public void registerListeners() {
        ClientLevelEvents.AFTER_CLIENT_LEVEL_CHANGE.register(this::worldUnload);
        ClientReceiveMessageEvents.GAME.register(this::onChat);
        ClientReceiveMessageEvents.GAME_CANCELED.register(this::onChat);
        ClientTickEvents.START_CLIENT_TICK.register(this::onTick);
    }

    public void onIRCMineshaftSharePacket(ChatPacket p) {

        if("0".equals(p.message) && ConfigManager.mineshaftSharing.getValue()) {

            // if(mc.getSession().getUsername().equals(p.sender)) return;

            if(shouldPopMessage()) {
                Style cs = Style.EMPTY
                        .withClickEvent(new ClickEvent.RunCommand("/hhjoinmineshaft " + p.sender))
                        .withHoverEvent(new HoverEvent.ShowText(Component.literal("§a点击后会立即加入§bGlacite Mineshaft§a, 请确保你手里的工作都完成了哦!\n§6注意! 点击后你当前的组队队伍会自动退出!\n§6如果响应后你没能成功进入Mineshaft, 请再点击试一次!\n§c若你没收到组队邀请, 使用/settings检查组队权限设置 (例如可能是禁止非好友和你组队)")));

                ToolList.printChatMessage(Component.literal("").withStyle(cs));
                ToolList.printChatMessage(Component.literal("§b===============[§aXSD§bMS]===============").withStyle(cs));
                ToolList.printChatMessage(Component.literal("§e" + p.sender + "§a的§bGlacite Mineshaft§a可以加入! §e[点击这里]").withStyle(cs));
                ToolList.printChatMessage(Component.literal("§b=====================================").withStyle(cs));
                ToolList.printChatMessage(Component.literal("§b").withStyle(cs));
            } else {
                Style cs = Style.EMPTY
                        .withClickEvent(new ClickEvent.SuggestCommand("/hhjoinmineshaft " + p.sender))
                        .withHoverEvent(new HoverEvent.ShowText(Component.literal("§a点击这条消息快速填充指令")));

                ToolList.printChatMessage(Component.literal("§a[XSD§bMS§a] §e" + p.sender + "§a的§bGlacite Mineshaft§a可以加入, 但你可能不在对应的环境, 为了防止误触, 你可以输入§e/skydiaojoinmineshaft " + p.sender + "§a加入.").withStyle(cs));
            }

            availableShaftPlayerNames.put(System.currentTimeMillis(), p.sender);
        } else if(p.message.startsWith("2_") && ConfigManager.mineshaftSharing.getValue()) {

            StringBuilder extraShaftInfo = new StringBuilder();
            MineshaftType type = null;
            try {
                JsonObject jo = JsonParser.parseString(p.message.substring(2)).getAsJsonObject();
                type = MineshaftType.valueOf(jo.get("shaft").getAsString());

                JsonArray ja = jo.get("corpses").getAsJsonArray();
                Object2IntMap<CorpseType> count = new Object2IntLinkedOpenHashMap<>();
                for (JsonElement jsonElement : ja) {
                    String string = jsonElement.getAsString();
                    CorpseType corpseType = CorpseType.valueOf(string);
                    count.put(corpseType, count.getOrDefault(corpseType, 0) + 1);
                }
                if(!count.isEmpty()) {
                    extraShaftInfo.append("§a尸体: ");
                    for (Object2IntMap.Entry<CorpseType> entry : count.object2IntEntrySet()) {
                        extraShaftInfo.append(entry.getKey().color).append(entry.getIntValue()).append(" ").append(entry.getKey().name()).append(" ");
                    }
                    extraShaftInfo.append("\n\n");
                }
            } catch (Exception e) {
                logger.error("Fail to parse shaft extra info");
                logger.catching(e);
                type = null;
                extraShaftInfo = new StringBuilder();
            }

            if(shouldPopMessage()) {
                Style cs = Style.EMPTY
                        .withClickEvent(new ClickEvent.RunCommand("/hhjoinmineshaft " + p.sender))
                        .withHoverEvent(new HoverEvent.ShowText(Component.literal(extraShaftInfo + "§a点击后会立即加入§bGlacite Mineshaft§a, 请确保你手里的工作都完成了哦!\n§6注意! 点击后你当前的组队队伍会自动退出!\n§6如果响应后你没能成功进入Mineshaft, 请再点击试一次!\n§c若你没收到组队邀请, 使用/settings检查组队权限设置 (例如可能是禁止非好友和你组队)")));

                ToolList.printChatMessage(Component.literal("").withStyle(cs));
                ToolList.printChatMessage(Component.literal("§b===============[§aXSD§bMS]===============").withStyle(cs));
                ToolList.printChatMessage(Component.literal("§e" + p.sender + "§a的" + (type == null ? "§bGlacite" : type.displayName()) + " §bMineshaft§a可以加入! §e[点击这里]").withStyle(cs));
                if(ConfigManager.mineshaftShareCorpseInChat.getValue() && !extraShaftInfo.isEmpty()) {
                    ToolList.printChatMessage(Component.literal(extraShaftInfo.toString().stripTrailing()).withStyle(cs));
                }
                ToolList.printChatMessage(Component.literal("§b=====================================").withStyle(cs));
                ToolList.printChatMessage(Component.literal("§b").withStyle(cs));
            } else {
                Style cs = Style.EMPTY
                        .withClickEvent(new ClickEvent.SuggestCommand("/hhjoinmineshaft " + p.sender))
                        .withHoverEvent(new HoverEvent.ShowText(Component.literal(extraShaftInfo + "§a点击这条消息快速填充指令")));

                ToolList.printChatMessage(Component.literal("§a[XSD§bMS§a] §e" + p.sender + "§a的" + (type == null ? "§bGlacite" : type.displayName()) + " §bMineshaft§a可以加入, 但你可能不在对应的环境, 为了防止误触, 你可以输入§e/skydiaojoinmineshaft " + p.sender + "§a加入.").withStyle(cs));
                if(ConfigManager.mineshaftShareCorpseInChat.getValue() && !extraShaftInfo.isEmpty()) {
                    ToolList.printChatMessage(Component.literal("§a[XSD§bMS§a] " + extraShaftInfo.toString().stripTrailing()).withStyle(cs));
                }
            }
        } else {
            String selfName = mc.getUser().getName();
            if(("1_" + selfName).equals(p.message)) {

                if(mineshaftClosed) {
                    sendMineshaftSharePacket("REJECT_" + p.sender + "_" + selfName + ": Mineshaft入口已关闭! 无法加入!");
                } else if(!allowShare || !ConfigManager.mineshaftSharing.getValue()) {
                    sendMineshaftSharePacket("REJECT_" + p.sender + "_" + selfName + ": 人家没有发现Mineshaft, 或者不愿意分享给你!");
                } else if(remainingSlots() <= 0) {
                    sendMineshaftSharePacket("REJECT_" + p.sender + "_" + selfName + ": Mineshaft已满员! 无法加入!");
                } else {
                    ToolList.printChatMessage(Component.literal("§a[XSD§bMS§a] §a玩家§e" + p.sender + "§a请求加入§bMineshaft§a!"));
                    playerList.add(p.sender);
                }

            } else if(p.message.startsWith("REJECT_" + selfName + "_")) {
                String message = p.message.replace("REJECT_" + selfName + "_", "");
                ToolList.printChatMessage(Component.literal("§a[XSD§bMS§a] §c" + message));
            } else if(p.message.equals("100_" + selfName)) {
                joinOtherParty(p.sender);
            }
        }

    }

    private boolean shouldPopMessage() {
        return isInMines() || isInMineshaft();
    }

    public void worldUnload(Minecraft mc, ClientLevel clientLevel) {
        mineshaftClosed = false;
        if (wasInMineshaft) {
            allowShare = false;
            shaftOccupants.clear();
        }
        wasInMineshaft = false;
        inMineshaftDebug = false;
        isShaftTypeCorpseInited = false;
        currentShaftType = null;
        corpses.clear();
    }

    private void trackPartyState(String message) {
        Matcher inviteMatcher = PARTY_INVITE_REGEX.matcher(message);
        if (inviteMatcher.find()) {
            recentPartyInvites.put(inviteMatcher.group("name"), System.currentTimeMillis());
        }
        Matcher joinedMatcher = PARTY_JOINED_REGEX.matcher(message);
        if (joinedMatcher.matches()) {
            inParty = true;
            addOccupant(joinedMatcher.group("name"));
        } else if (SELF_JOINED_PARTY_REGEX.matcher(message).find()) {
            inParty = true;
        } else if (PARTY_LEFT_REGEX.matcher(message).matches()
                || NOT_IN_PARTY_REGEX.matcher(message).matches()
                || PARTY_DISBANDED_REGEX.matcher(message).find()) {
            inParty = false;
        }
    }

    private void trackShaftOccupant(String message) {
        Matcher matcher = ENTERED_MINESHAFT_REGEX.matcher(message);
        if (matcher.matches()) {
            addOccupant(matcher.group("name"));
        }
    }

    private void addOccupant(String name) {
        String selfName = mc.getUser().getName();
        if (!name.equalsIgnoreCase(selfName)) {
            shaftOccupants.add(name.toLowerCase(Locale.ROOT));
        }
    }

    private int remainingSlots() {
        return Math.max(0, MAX_INVITE_BATCH - shaftOccupants.size());
    }

    private void rejectQueuedFull() {
        String selfName = mc.getUser().getName();
        String player;
        while ((player = playerList.poll()) != null) {
            sendMineshaftSharePacket("REJECT_" + player + "_" + selfName + ": Mineshaft已满员! 无法加入!");
        }
    }


    private void beginChatCapture() {
        if (chatCaptureCount.getAndIncrement() == 0) drainChat();
    }

    private void endChatCapture() {
        if (chatCaptureCount.decrementAndGet() == 0) drainChat();
    }

    private void drainChat() {
        chatQueue.clear();
    }

    private String awaitChat(long timeoutMs, Predicate<String> predicate) {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (true) {
            long remaining = deadline - System.currentTimeMillis();
            if (remaining <= 0) return null;
            String message;
            try {
                message = chatQueue.poll(remaining, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                return null;
            }
            if (message == null) return null;
            if (predicate.test(message)) return message;
        }
    }

    public void onChat(Component component, boolean b) {
        String message = ToolList.getInstance().deleteColorCode(component.getString());

        trackPartyState(message);
        trackShaftOccupant(message);
        if (chatCaptureCount.get() > 0) chatQueue.offer(message);

        if(message.startsWith("MINESHAFT! A Mineshaft portal spawned nearby!")) {
            flagFoundShaft();
        } else if(message.trim().equals(CLOSED_MESSAGE)) {
            mineshaftClosed = true;
        } else if(message.contains("[SkyDiao] [ANNOUNCE] ")) {
            ToolList.addThreadedTask(() -> {
                Thread.sleep(4500);
                String announce = message.split("\\[SkyDiao] \\[ANNOUNCE] ")[1];
                if(!announce.isBlank() && isInMineshaft()) {
                    ToolList.printChatMessage(Component.literal("§b"));
                    ToolList.printChatMessage(Component.literal("§b========[§aXSD§bMS §eAnnounce§b]========="));
                    ToolList.printChatMessage(Component.literal("§7此§bShaft§7包含下面的公告信息:"));
                    ToolList.printChatMessage(Component.literal("§e"));
                    ToolList.printChatMessage(Component.literal("§e* " + announce));
                    ToolList.printChatMessage(Component.literal("§b====================================="));
                    ToolList.printChatMessage(Component.literal("§b"));
                    XSDHUD.bigTitle.updateTitleMsg("§c留意§bShaft§c公告!", 2000);
                }
                return null;
            });
        }
    }

    public void flagFoundShaft() {
        if(ConfigManager.mineshaftSharing.getValue()) {
            allowShare = true;
            playerList.clear();
            shaftOccupants.clear();
            // sendMineshaftSharePacket("0");
            ToolList.printChatMessage(Component.literal("§a[XSD§bMS§a] §a你的§bGlacite Mineshaft§a已被广播!"));
        } else {
            allowShare = false;
            ToolList.printChatMessage(Component.literal("§a[XSD§bMS§a] §c因为你的设置, 你的§bGlacite Mineshaft§c未被广播. 但同时你也看不到其他人的Shaft广播."));
        }
    }

    public void debugFoundShaft() {
        inMineshaftDebug = true;
        flagFoundShaft();
    }

    public void onTick(Minecraft mc) {
        wasInMineshaft = isInMineshaft();
        if (!ConfigManager.mineshaftSharing.getValue()) {
            allowShare = false;
            playerList.clear();
        }
        if(!inviteThreadRunning && !mineshaftClosed && isInMineshaft() && allowShare) {
            interrupt();
        }

        availableShaftPlayerNames.entrySet().removeIf(entry -> System.currentTimeMillis() - entry.getKey() > 60000);

        if(isInMineshaft() && !isShaftTypeCorpseInited) {
            if(currentShaftType == null) {
                for (MineshaftType value : MineshaftType.values()) {
                    if (ToolList.getInstance().fetchScoreboardLinesNoColor().stream().anyMatch(line -> line.contains(value.name()))) {
                        currentShaftType = value;
                        break;
                    }
                }
            }
            List<MineshaftShareListener.CorpseType> tempCorpses = new ArrayList<>();

                for (String line : TabReader.getLines()) {
                    if(line.contains("Tungsten:")) {
                        tempCorpses.add(CorpseType.TUNGSTEN);
                    } else if(line.contains("Lapis:")) {
                        tempCorpses.add(CorpseType.LAPIS);
                    } else if(line.contains("Umber:")) {
                        tempCorpses.add(CorpseType.UMBER);
                    }
                }

            if(currentShaftType != null && ((!corpses.isEmpty() && tempCorpses.equals(corpses)) || currentShaftType == MineshaftType.FAIR_1)) {
                isShaftTypeCorpseInited = true;
                if(allowShare && ConfigManager.mineshaftSharing.getValue()) {
                    JsonObject object = new JsonObject();
                    object.addProperty("shaft", currentShaftType.name());
                    JsonArray cs = new JsonArray();
                    for (CorpseType corps : corpses) {
                        cs.add(corps.name());
                    }
                    object.add("corpses", cs);
                    sendMineshaftSharePacket("2_" + object);
                }
            }
            corpses.clear();
            corpses.addAll(tempCorpses);
        }
    }

    public void run() {
        while (true) {
            try {
                inviteThreadRunning = false;
                Thread.sleep(Long.MAX_VALUE);
            } catch (InterruptedException ignored) {

            }
            try {
                executeThread();
            } catch (Exception e) {
                e.printStackTrace();
            }
        }
    }

    private void executeThread() {
        inviteThreadRunning = true;
        beginChatCapture();
        try {
            while (!mineshaftClosed && isInMineshaft() && allowShare) {
                if (playerList.isEmpty()) {
                    drainChat();
                    Thread.sleep(150L);
                    continue;
                }
                int slots = remainingSlots();
                if (slots <= 0) {
                    rejectQueuedFull();
                    continue;
                }
                List<String> batch = new ArrayList<>();
                while (batch.size() < slots) {
                    String player = playerList.poll();
                    if (player == null) break;
                    if (batch.stream().noneMatch(p -> p.equalsIgnoreCase(player))) batch.add(player);
                }
                if (!batch.isEmpty()) {
                    partyLock.lock();
                    try {
                        serveBatch(batch);
                    } finally {
                        partyLock.unlock();
                    }
                }
            }
        } catch (InterruptedException ignored) {
        } finally {
            endChatCapture();
            inviteThreadRunning = false;
        }
    }

    private void serveBatch(List<String> batch) throws InterruptedException {
        if (inParty) leaveParty();
        drainChat();
        runCommand("/p invite " + String.join(" ", batch));
        for (String player : batch) {
            sendMineshaftSharePacket("100_" + player);
        }

        Set<String> joined = new LinkedHashSet<>();
        awaitChat(PARTY_JOIN_TIMEOUT_MS, message -> {
            Matcher matcher = PARTY_JOINED_REGEX.matcher(message);
            if (!matcher.matches()) return false;
            String name = matcher.group("name");
            for (String player : batch) {
                if (player.equalsIgnoreCase(name)) {
                    joined.add(player);
                }
            }
            return joined.size() == batch.size();
        });
        if (joined.isEmpty()) return;

        Thread.sleep(CHAT_ACTION_DELAY_MS);
        if (!isInMineshaft()) {
            runCommand("/pc [SkyDiao] 由于我不小心提前离开了Mineshaft, 后续的warp无法进行");
            Thread.sleep(300L);
            disbandParty();
            return;
        }

        Set<String> warpPending = new HashSet<>(joined);
        Set<String> warpedNames = new HashSet<>();
        warpParty();
        awaitWarpResults(joined, warpPending, warpedNames);
        if (!warpPending.isEmpty()) {
            drainChat();
            warpParty();
            awaitWarpResults(joined, warpPending, warpedNames);
        }

        Set<String> enterPending = new HashSet<>(warpedNames);
        if (!enterPending.isEmpty()) {
            awaitChat(MINESHAFT_ENTER_TIMEOUT_MS, message -> {
                Matcher matcher = ENTERED_MINESHAFT_REGEX.matcher(message);
                if (!matcher.matches()) return false;
                String name = matcher.group("name");
                enterPending.removeIf(n -> n.equalsIgnoreCase(name));
                return enterPending.isEmpty();
            });
        }

        Thread.sleep(CHAT_ACTION_DELAY_MS);
        String announceMsg = ConfigManager.mineshaftShareAnnounce.getValue().trim();
        if (!announceMsg.isEmpty() && isInMineshaft()) {
            runCommand("/pc [SkyDiao] [ANNOUNCE] " + announceMsg);
        }

        disbandParty();
    }

    private void warpParty() throws InterruptedException {
        long elapsed = System.currentTimeMillis() - lastPartyWarpAt;
        if (lastPartyWarpAt > 0 && elapsed < PARTY_WARP_COOLDOWN_MS) {
            Thread.sleep(PARTY_WARP_COOLDOWN_MS - elapsed + PARTY_WARP_COOLDOWN_MARGIN_MS);
        }
        runCommand("/p warp");
        lastPartyWarpAt = System.currentTimeMillis();
    }

    private void awaitWarpResults(Set<String> members, Set<String> pending, Set<String> warped) {
        awaitChat(PARTY_WARP_TIMEOUT_MS, message -> {
            if (WARP_COOLDOWN_REGEX.matcher(message).find()) return true;
            String name = null;
            boolean isWarped = false;
            boolean isOnServer = false;
            Matcher matcher = WARPED_REGEX.matcher(message);
            if (matcher.matches()) {
                name = matcher.group("name");
                isWarped = true;
            }
            if (name == null) {
                matcher = ON_SERVER_REGEX.matcher(message);
                if (matcher.matches()) {
                    name = matcher.group("name");
                    isOnServer = true;
                }
            }
            if (name == null) {
                matcher = NOT_ALLOWED_REGEX.matcher(message);
                if (matcher.matches()) {
                    name = matcher.group("name");
                }
            }
            if (name == null) return false;
            String matchedName = name;
            String member = null;
            for (String m : members) {
                if (m.equalsIgnoreCase(matchedName)) {
                    member = m;
                    break;
                }
            }
            if (member == null) return false;
            String finalMember = member;
            pending.removeIf(n -> n.equalsIgnoreCase(finalMember));
            if (isWarped) warped.add(finalMember);
            if (isOnServer) addOccupant(finalMember);
            return pending.isEmpty();
        });
    }

    private void leaveParty() throws InterruptedException {
        drainChat();
        runCommand("/p leave");
        boolean done = awaitChat(PARTY_LEAVE_TIMEOUT_MS, message ->
                PARTY_LEFT_REGEX.matcher(message).matches() || NOT_IN_PARTY_REGEX.matcher(message).matches()) != null;
        if (done) {
            Thread.sleep(CHAT_ACTION_DELAY_MS);
        } else {
            inParty = false;
        }
    }

    private void disbandParty() throws InterruptedException {
        if (!inParty) return;
        drainChat();
        runCommand("/p disband");
        boolean done = awaitChat(PARTY_DISBAND_TIMEOUT_MS, message ->
                PARTY_DISBANDED_REGEX.matcher(message).find()) != null;
        if (done) {
            Thread.sleep(CHAT_ACTION_DELAY_MS);
        } else {
            inParty = false;
        }
    }


    private void joinOtherParty(String sender) {
        allowShare = false;
        playerList.clear();
        new Thread(() -> {
            try {
                partyLock.lock();
                try {
                    beginChatCapture();
                    try {
                        if (inParty) leaveParty();
                        drainChat();
                        boolean invited = takeRecentInvite(sender) || awaitChat(SELF_JOIN_INVITE_TIMEOUT_MS, message -> {
                            Matcher matcher = PARTY_INVITE_REGEX.matcher(message);
                            return matcher.find() && matcher.group("name").equalsIgnoreCase(sender);
                        }) != null;
                        if (invited) {
                            Thread.sleep(CHAT_ACTION_DELAY_MS);
                            runCommand("/p join " + sender);
                            awaitChat(SELF_JOIN_CONFIRM_TIMEOUT_MS, message ->
                                    SELF_JOINED_PARTY_REGEX.matcher(message).find());
                        }
                    } finally {
                        endChatCapture();
                    }
                } finally {
                    partyLock.unlock();
                }
            } catch (InterruptedException ignored) {
            } catch (Exception e) {
                logger.error("mineshaft join party thread error", e);
            }
        }, "XSD-MineshaftJoin").start();
    }

    private boolean takeRecentInvite(String name) {
        long now = System.currentTimeMillis();
        String key = null;
        for (String k : recentPartyInvites.keySet()) {
            if (k.equalsIgnoreCase(name)) {
                key = k;
                break;
            }
        }
        if (key == null) return false;
        Long time = recentPartyInvites.remove(key);
        return time != null && now - time <= SELF_INVITE_EXPIRE_MS;
    }

    public boolean isInMineshaft() {
        return inMineshaftDebug || "mineshaft".equals(StatusManager.get().getMode());
    }

    private void sendMineshaftSharePacket(String customMessage) {
        ChatPacket p = new ChatPacket();
        p.packetType = "glacite_mineshaft_share";
        p.message = customMessage;
        p.initSender();

        XSDIRCConfig.IRC.trySendOrWarning(p);
    }

    public void tryToJoinPlayersMineshaft(String playerName) {
        ChatPacket p = new ChatPacket();

        p.packetType = "glacite_mineshaft_share";
        p.message = "1_" + playerName;
        p.initSender();

        XSDIRCConfig.IRC.trySendOrWarning(p);
    }

    private void runCommand(String s) {
        ToolList.printChatMessage(Component.literal("§a[XSD§bMS§a] 执行命令: §e" + s));
        ToolList.sendChatMessage(s);
    }

}
