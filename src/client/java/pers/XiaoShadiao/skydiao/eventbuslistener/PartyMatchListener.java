package pers.XiaoShadiao.skydiao.eventbuslistener;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLevelEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import pers.XiaoShadiao.skydiao.config.ConfigManager;
import pers.XiaoShadiao.skydiao.fabriccustomevent.CustomFabricEvents;
import pers.XiaoShadiao.skydiao.irc.XSDIRCConfig;
import pers.XiaoShadiao.skydiao.ircinner.api.v1.ChatPacket;
import pers.XiaoShadiao.skydiao.mixin.client.MixinAbstractContainerScreenPosGetter;
import pers.XiaoShadiao.skydiao.screen.PartyMatchingConfirmScreen;
import pers.XiaoShadiao.skydiao.utils.PageSwitchCallback;
import pers.XiaoShadiao.skydiao.utils.PartyManager;
import pers.XiaoShadiao.skydiao.utils.StatusManager;
import pers.XiaoShadiao.skydiao.utils.ToolList;
import pers.XiaoShadiao.skydiao.utils.partymatching.PartyMatchingInfo;

import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;

public class PartyMatchListener extends AbstractListener {

    private PartyMatchingInfo currentSession;
    private PartyMatchingConfirmScreen currentSessionScreen;
    private PartyMatchingInfo pendingSession;
    private PartyMatchingConfirmScreen pendingShowScreen;

    private boolean notified = false;
    private long inDungeonOrKuudraTime = 0;

    @Override
    public String getListenerName() {
        return "PartyMatchListener";
    }

    @Override
    public void registerListeners() {
        ClientTickEvents.START_CLIENT_TICK.register(this::onTick);
        ClientLevelEvents.AFTER_CLIENT_LEVEL_CHANGE.register(this::onUnload);
        ClientReceiveMessageEvents.GAME.register(this::onChat);
        ScreenEvents.AFTER_INIT.register(this::onScreenInit);
    }

    private void onScreenInit(Minecraft minecraft, Screen screen, int mouseX, int mouseY) {
        if(screen instanceof ContainerScreen containerScreen) {
            ScreenMouseEvents.allowMouseClick(containerScreen).register(this::onMouseClickContainer);
        }
    }

    private boolean onMouseClickContainer(Screen screen, MouseButtonEvent mouseButtonEvent) {
        CustomFabricEvents.ClickType type = CustomFabricEvents.ClickType.from(mouseButtonEvent.buttonInfo());

        if(screen instanceof ContainerScreen containerScreen) {
            if(PartyManager.getPartyLeader() == null || !PartyManager.getPartyLeader().name().equals(mc.getUser().getName())) return true;
            ChestMenu menu = containerScreen.getMenu();
            double leftPos = mouseButtonEvent.x() - ((MixinAbstractContainerScreenPosGetter) containerScreen).getLeftPos();
            double topPos = mouseButtonEvent.y() - ((MixinAbstractContainerScreenPosGetter) containerScreen).getTopPos();
            for (Slot slot : menu.slots) {
                if(slot.x - 1 <= leftPos && leftPos <= slot.x + 17 &&
                        slot.y - 1 <= topPos && topPos <= slot.y + 17) {

                    List<String> requireIsland = List.of();
                    String title = null;
                    if(System.currentTimeMillis() - inDungeonOrKuudraTime > 120000 || ToolList.getInstance().isDevEnvironment()) {
                        if (ConfigManager.dungeonUseReadyScreen.getValue() && ToolList.getInstance().deleteColorCode(screen.getTitle().getString()).equals("Catacombs Gate")) {
                            requireIsland = List.of("dungeon", "dungeon_hub");
                            title = switch (ToolList.getInstance().deleteColorCode(slot.getItem().getHoverName().getString())) {
                                case "The Catacombs - Entrance" -> "副本加入 - §aDungeon Entrance";
                                case "The Catacombs - Floor I" -> "副本加入 - §aDungeon F1";
                                case "The Catacombs - Floor II" -> "副本加入 - §aDungeon F2";
                                case "The Catacombs - Floor III" -> "副本加入 - §aDungeon F3";
                                case "The Catacombs - Floor IV" -> "副本加入 - §aDungeon F4";
                                case "The Catacombs - Floor V" -> "副本加入 - §aDungeon F5";
                                case "The Catacombs - Floor VI" -> "副本加入 - §aDungeon F6";
                                case "The Catacombs - Floor VII" -> "副本加入 - §aDungeon F7";
                                case "MM The Catacombs - Floor I" -> "副本加入 - §cMungeon M1";
                                case "MM The Catacombs - Floor II" -> "副本加入 - §cMungeon M2";
                                case "MM The Catacombs - Floor III" -> "副本加入 - §cMungeon M3";
                                case "MM The Catacombs - Floor IV" -> "副本加入 - §cMungeon M4";
                                case "MM The Catacombs - Floor V" -> "副本加入 - §cMungeon M5";
                                case "MM The Catacombs - Floor VI" -> "副本加入 - §cMungeon M6";
                                case "MM The Catacombs - Floor VII" -> "副本加入 - §cMungeon M7";
                                default -> null;
                            };
                        } else if (ConfigManager.kuudraUseReadyScreen.getValue() && ToolList.getInstance().deleteColorCode(screen.getTitle().getString()).equals("Select Tier")) {
                            requireIsland = List.of("dungeon", "dungeon_hub", "crimson_isle", "kuudra");
                            title = switch (ToolList.getInstance().deleteColorCode(slot.getItem().getHoverName().getString())) {
                                case "Kuudra's Hollow - Basic Tier" -> "副本加入 - §6Kuudra Basic Tier (T1)";
                                case "Kuudra's Hollow - Hot Tier" -> "副本加入 - §6Kuudra Hot Tier (T2)";
                                case "Kuudra's Hollow - Burning Tier" -> "副本加入 - §6Kuudra Burning Tier (T3)";
                                case "Kuudra's Hollow - Fiery Tier" -> "副本加入 - §6Kuudra Fiery Tier (T4)";
                                case "Kuudra's Hollow - Infernal Tier" -> "副本加入 - §6Kuudra Infernal Tier (T5)";
                                default -> null;
                            };
                        }
                    }

                    if(title != null) {
                        startPartyMatchConfirmSession(new PartyMatchingInfo(
                                UUID.randomUUID(),
                                title,
                                PartyManager.getPartyLeader().name(),
                                PartyManager.getPartyMembers().stream().map(PartyManager.Member::name).toList(),
                                List.of(PartyManager.getPartyLeader().name()),
                                requireIsland,
                                15000
                        ), confirmResult -> {
                            delayTickExecutor.delayExec(() -> {
                                if(confirmResult == PartyMatchingConfirmScreen.ConfirmResult.CONFIRM) {
                                    if (mc.gameMode != null && mc.gui.screen() == containerScreen) {
                                        mc.gameMode.handleContainerInput(menu.containerId, slot.index, 0, ContainerInput.PICKUP, mc.player);
                                    }

                                    ToolList.addThreadedTask(() -> {
                                        PageSwitchCallback pageSwitchCallback = syncScreenListener.createScreenListener();

                                        if (pageSwitchCallback.getScreen() instanceof ContainerScreen confirmScreen && ToolList.getInstance().deleteColorCode(confirmScreen.getTitle().getString()).equals("Undersized party!")) {
                                            delayTickExecutor.delayExec(() -> {
                                                if (mc.gameMode != null && mc.gui.screen() == confirmScreen) {
                                                    mc.gameMode.handleContainerInput(confirmScreen.getMenu().containerId, 13, 0, ContainerInput.PICKUP, mc.player);
                                                }
                                            }, 5);
                                        }

                                        return null;
                                    });
                                } else if(confirmResult == PartyMatchingConfirmScreen.ConfirmResult.CANCELLED) {
                                    ToolList.printChatMessage(Component.literal("§a[小沙雕] §c有人未准备好, 请稍后再试!"));
                                } else if(confirmResult == PartyMatchingConfirmScreen.ConfirmResult.TIMEOUT) {
                                    ToolList.printChatMessage(Component.literal("§a[小沙雕] §c有人超时未响应, 请稍后再试!"));
                                }
                            }, 0);
                        });

                        return false;
                    }
                }
            }
        }

        return true;
    }

    private void onChat(Component component, boolean overlay) {
        String msg = ToolList.getInstance().deleteColorCode(component.getString());
        ToolList.PartyMessage partyMessage = ToolList.getInstance().tryMatchPartyMessage(msg);
        if(partyMessage != null) {
            if(partyMessage.msg().equalsIgnoreCase("r") && currentSession != null) {
                onPartyMatchConfirm(currentSession.partyMatchId(), partyMessage.senderPlayerName(), true);
            } else if(partyMessage.msg().equalsIgnoreCase("nr") && currentSession != null) {
                onPartyMatchConfirm(currentSession.partyMatchId(), partyMessage.senderPlayerName(), false);
            } else if(ConfigManager.partyWarpUseReadyScreen.getValue() && partyMessage.msg().equalsIgnoreCase("warp") && mc.getUser().getName().equals(partyMessage.senderPlayerName())) {
                ChatPacket chatPacket = new ChatPacket();
                chatPacket.packetType = "party_warp_request";
                chatPacket.initSender();
                XSDIRCConfig.IRC.trySend(chatPacket, false);
            }
        }
    }

    private void onUnload(Minecraft mc, ClientLevel level) {
        notified = false;
        if(pendingSession != null) {
            if(pendingSession.allowedIslandIDs().isEmpty() || pendingSession.isExpired()) {
                pendingSession = null;
                pendingShowScreen = null;
            }
        }
    }

    private void onTick(Minecraft mc) {
        if(StatusManager.get().hasStatus()) {
            if(StatusManager.get().isInDungeon() || "kuudra".equals(StatusManager.get().getMode())) {
                inDungeonOrKuudraTime = System.currentTimeMillis();
            }
        }
        if(pendingShowScreen != null && pendingSession != null && (ToolList.getInstance().isDevEnvironment() || StatusManager.get().hasStatus())) {
            boolean isMeLeader = pendingSession.partyLeaderName().equalsIgnoreCase(mc.getUser().getName());
            boolean shouldHandle = isMeLeader || pendingShowScreen.containsMe();
            if(shouldHandle) {
                if((pendingSession.allowedIslandIDs().isEmpty() || pendingSession.allowedIslandIDs().contains(StatusManager.get().getMode() + ""))) {
                    pendingShowScreen.setParentScreen(mc.gui.screen());
                    if(pendingShowScreen.containsMe()) {
                        mc.gui.setScreen(pendingShowScreen);
                    } else {
                        pendingShowScreen.onClose();
                    }
                    for (String playerName : pendingSession.defaultConfirmedMemberNames()) {
                        onPartyMatchConfirm(pendingSession.partyMatchId(), playerName, true);
                    }
                    if (isMeLeader) {
                        if(PartyManager.isInParty()) {
                            ToolList.sendChatMessage("/pc [SkyDiao] 发送r以确认操作, 发送nr以取消操作...");
                        }
                    }
                    ChatPacket chatPacket = new ChatPacket();
                    chatPacket.packetType = "party_match_session";
                    chatPacket.message = pendingSession.toJson().toString();
                    chatPacket.initSender();
                    XSDIRCConfig.IRC.trySend(chatPacket, false);

                    pendingShowScreen = null;
                    pendingSession = null;
                } else if(!notified) {
                    notified = true;
                    ToolList.printChatMessage(Component.literal("§a[小沙雕] 当前队伍有新的准备请求, 若你已经准备好, 请前往§e" + currentSession.allowedIslandIDs() + "§a任意一个岛屿进行批准. 你也可以直接在组队消息发送r (确认/同意) 或发送nr (取消/拒绝) 进行操作"));
                }
            } else {
                pendingShowScreen = null;
                pendingSession = null;
            }
        }
    }

    public void onPartyMatchConfirm(UUID sessionId, String playerName, boolean accept) {
        if(sessionId.equals(currentSession.partyMatchId())) {
            currentSessionScreen.flagPlayerConfirm(playerName, accept);
        }
    }

    public void startPartyMatchConfirmSession(PartyMatchingInfo info, Consumer<PartyMatchingConfirmScreen.ConfirmResult> callback) {
        if(!Objects.equals(currentSession, info)) {
            currentSession = pendingSession = info;
            currentSessionScreen = pendingShowScreen = new PartyMatchingConfirmScreen(
                    mc.getUser().getName(),
                    info,
                    callback
            );
        }
    }

    public void onPartyWarpRequest(String requesterPlayerName, String[] players) {
        onPartyWarpRequest(requesterPlayerName, List.of(players));
    }

    public void onPartyWarpRequest(String requesterPlayerName, List<String> players) {
        if(players.isEmpty()) return;
        startPartyMatchConfirmSession(new PartyMatchingInfo(
                UUID.randomUUID(),
                "有人发出请求队长/p warp",
                mc.getUser().getName(),
                players,
                List.of(requesterPlayerName),
                List.of(),
                10000
        ), (result) -> {
            if(result == PartyMatchingConfirmScreen.ConfirmResult.CONFIRM) {
                ToolList.printChatMessage(Component.literal("§a[小沙雕] 有人请求你执行warp操作, 且所有人均已同意!"));
                ToolList.sendChatMessage("/p warp");
            }
        });
    }

}
