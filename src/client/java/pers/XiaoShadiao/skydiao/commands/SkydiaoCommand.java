package pers.XiaoShadiao.skydiao.commands;

import com.mojang.blaze3d.Blaze3D;
import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.client.User;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.commands.arguments.ResourceArgument;
import net.minecraft.commands.synchronization.SuggestionProviders;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import pers.XiaoShadiao.skydiao.commands.args.ClientBlockPosArgument;
import pers.XiaoShadiao.skydiao.config.ConfigManager;
import pers.XiaoShadiao.skydiao.customsounds.CustomSounds;
import pers.XiaoShadiao.skydiao.eventbuslistener.AbstractListener;
import pers.XiaoShadiao.skydiao.eventbuslistener.AutoSwapReviveHeadListener;
import pers.XiaoShadiao.skydiao.eventbuslistener.AutoSwitchPetListener;
import pers.XiaoShadiao.skydiao.eventbuslistener.CustomSettingEntityESPListener;
import pers.XiaoShadiao.skydiao.eventbuslistener.macro.MacroManagerListener;
import pers.XiaoShadiao.skydiao.hud.StarRailNotification;
import pers.XiaoShadiao.skydiao.hud.XSDHUD;
import pers.XiaoShadiao.skydiao.irc.XSDIRCConfig;
import pers.XiaoShadiao.skydiao.ircinner.api.v1.ChatPacket;
import pers.XiaoShadiao.skydiao.screen.ConfigScreen;
import pers.XiaoShadiao.skydiao.screen.FastCommandMenuScreen;
import pers.XiaoShadiao.skydiao.screen.IslandCosmeticConfigScreen;
import pers.XiaoShadiao.skydiao.screen.QuickNavConfigScreen;
import pers.XiaoShadiao.skydiao.screen.WaypointSettingsScreen;
import pers.XiaoShadiao.skydiao.utils.*;
import pers.XiaoShadiao.skydiao.utils.musicplayer.MusicInfo;
import pers.XiaoShadiao.skydiao.utils.musicplayer.MusicListManager;
import pers.XiaoShadiao.skydiao.utils.musicplayer.PlayerThread;
import pers.XiaoShadiao.skydiao.utils.neu.NeuItemRepository;
import pers.XiaoShadiao.skydiao.utils.nodegraphexecutor.LocalhostWSServer;
import pers.XiaoShadiao.skydiao.utils.nodegraphexecutor.NodeGraphManager;
import pers.XiaoShadiao.skydiao.utils.playerinput.InputSimulator;
import pers.XiaoShadiao.skydiao.utils.web.WebInputState;

import java.awt.*;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.URI;
import java.util.Arrays;
import java.util.List;

public class SkydiaoCommand extends BaseRootRunnableCommand {

    @Override
    public String getCommandName() {
        return "skydiao";
    }

    @Override
    public List<ArgumentBuilder<FabricClientCommandSource, ?>> getArgs() {
        return List.of(
                getArgConstantInstance("translate").redirect(HHT_COMMAND.getCommandNode()),
                getArgConstantInstance("playalert").executes(this::playAlertSound),
                getArgConstantInstance("claimreward").then(getArgInstance("index", IntegerArgumentType.integer(0, 2)).executes(this::executeClaimReward)),
                getArgConstantInstance("editcape").executes(this::executeEditCape),
                getArgConstantInstance("copyitemnbt").executes(this::executeCopyNBT),
                getArgConstantInstance("getblivelistenercode").executes(this::executeGetCode),
                getArgConstantInstance("afk").executes(this::executeAFK),
                getArgConstantInstance("switchwebinput").executes(this::executeSwitchWebInput),
                getArgConstantInstance("viewblp").executes((_) -> AbstractListener.blacklistRenderer.printBLP()),
                getArgConstantInstance("ban").then(getArgInstance("type", StringArgumentType.string()).suggests(((commandContext, builder) -> {
                    Arrays.stream(Banned.BanReason.values()).map(v -> v.name().toLowerCase()).forEach(builder::suggest);
                    return builder.buildFuture();
                })).then(getArgInstance("time", StringArgumentType.string()).suggests(((commandContext, builder) -> {
                    Arrays.stream(Banned.BanTime.values()).map(v -> v.day).forEach(builder::suggest);
                    return builder.buildFuture();
                })).executes(this::executeBan))),
                getArgConstantInstance("想看看盔甲架的世界").executes(this::executeArmorStandWorld),
                getArgConstantInstance("autoclick").then(getArgInstance("action", StringArgumentType.string()).suggests((c, b) -> b.suggest("addleft").suggest("addright").suggest("addleftright").suggest("remove").buildFuture()).executes(this::executeAutoClicker)),
                getArgConstantInstance("loto").then(getArgInstance("index", IntegerArgumentType.integer()).executes(this::openAndChangeLoadout)),
                getArgConstantInstance("petto").then(getArgInstance("petName", StringArgumentType.greedyString()).executes(this::openAndChangePet)),
                getArgConstantInstance("fastclearminingstash").executes(_ -> awa(AbstractListener.fastClearMiningStash::startClearTask)),
                getArgConstantInstance("apd").redirect(APD_COMMAND.getCommandNode()),
                getArgConstantInstance("isleautofindvolcano")
                        .then(getArgConstantInstance("findCataVolcanoOnly").executes(c -> executeIsleAutoFindVolcano(c, 0)))
                        .then(getArgConstantInstance("findAnyVolcano").executes(c -> executeIsleAutoFindVolcano(c, 1)))
                        .then(getArgConstantInstance("stop").executes(c -> executeIsleAutoFindVolcano(c, 2))),
                getArgConstantInstance("lookat").then(getArgInstance("yaw", FloatArgumentType.floatArg(-360, 360)).then(getArgInstance("pitch", FloatArgumentType.floatArg(-90, 90)).executes(this::executeLookAt))),
                getArgConstantInstance("wipe").then(getArgInstance("profile", StringArgumentType.string()).suggests(((commandContext, builder) -> {
                    Arrays.stream(Wiped.WipeProfile.values()).map(Enum::name).forEach(builder::suggest);
                    return builder.buildFuture();
                })).executes(this::executeWipe)),
                getArgConstantInstance("simulategettoken")
                        .then(getArgConstantInstance("get").executes((c) -> {
                            try {
                                String tk = mc.getUser().getAccessToken();
                                StringBuilder builder = new StringBuilder();
                                builder.append("awa" + tk);
                                String token = builder.toString().substring(0, 5);
                                c.getSource().sendFeedback(Component.literal("§a[小沙雕] §e获取到的Token: " + token + "..."));
                            } catch (Throwable e) {
                                e.printStackTrace();
                                c.getSource().sendError(Component.literal("§a[小沙雕] §c获取Token失败: " + e.getMessage()));
                            }
                            return 0;
                        }))
                        .then(getArgConstantInstance("getwithreflection").executes((c) -> {
                            try {
                                Field field = User.class.getDeclaredField("accessToken");
                                field.setAccessible(true);
                                String tk = field.get(mc.getUser()).toString();
                                StringBuilder builder = new StringBuilder();
                                builder.append("awa" + tk);
                                String token = builder.toString().substring(0, 5);
                                c.getSource().sendFeedback(Component.literal("§a[小沙雕] §e获取到的Token: " + token + "..."));
                            } catch (Throwable e) {
                                e.printStackTrace();
                                c.getSource().sendError(Component.literal("§a[小沙雕] §c获取Token失败: " + e.getMessage()));
                            }
                            return 0;
                        })),
                getArgConstantInstance("calc").redirect(HH_CALC_COMMAND.getCommandNode()),
                getArgConstantInstance("sharemusic").executes(this::executeShareMusic),
                getArgConstantInstance("listensharemusic").then(getArgInstance("id", IntegerArgumentType.integer()).executes(this::executeListenShareMusic)),
                getArgConstantInstance("请输入文本1").executes(this::黑潮),
                getArgConstantInstance("请输入文本2").executes(this::敌方目标陷入了狂暴造成的伤害大幅提高),
                getArgConstantInstance("autofillbottle")
                        .then(getArgConstantInstance("water").then(getArgInstance("pos", ClientBlockPosArgument.blockPos()).executes(context -> executeAutoFillBottlePos(context, 0))))
                        .then(getArgConstantInstance("chest").then(getArgInstance("pos", ClientBlockPosArgument.blockPos()).executes(context -> executeAutoFillBottlePos(context, 1))))
                        .then(getArgConstantInstance("start").executes(c -> owo(() -> MacroManagerListener.autoFillBottleOfWater.enabled = true)))
                        .then(getArgConstantInstance("stop").executes(c -> owo(() -> MacroManagerListener.autoFillBottleOfWater.enabled = false))),
                getArgConstantInstance("editfastcommand").executes(this::executeEditFastCommand),
                getArgConstantInstance("changetocreativemode").executes(this::executeChangeCreativeMode),
                getArgConstantInstance("swaprevivehead").executes(this::executeSwapReviveHead),
                getArgConstantInstance("swapgoldordiamondhead").executes(this::executeSwapGoldOrDiamondHead),
                getArgConstantInstance("entityesp")
                        .then(getArgInstance("operation", StringArgumentType.string()).suggests((c, s) -> s.suggest("add").suggest("addTemp").suggest("remove").suggest("removeTemp").buildFuture())
                                .then(getArgConstantInstance("byArmorStand")
                                        .then(getArgInstance("color_red", IntegerArgumentType.integer(0, 255))
                                                .then(getArgInstance("color_green", IntegerArgumentType.integer(0, 255))
                                                        .then(getArgInstance("color_blue", IntegerArgumentType.integer(0, 255))
                                                                .then(getArgInstance("entity", StringArgumentType.string())
                                                                        .executes(c -> executeEntityESP(c, false, StringArgumentType.getString(c, "operation").equals("addTemp"), CustomSettingEntityESPListener.FilterType.ARMORSTAND)))
                                                        ))))
                                .then(getArgConstantInstance("byEntityType")
                                        .then(getArgInstance("color_red", IntegerArgumentType.integer(0, 255))
                                                .then(getArgInstance("color_green", IntegerArgumentType.integer(0, 255))
                                                        .then(getArgInstance("color_blue", IntegerArgumentType.integer(0, 255))
                                                                .then(getArgInstance("entity", ResourceArgument.resource(getCommandBuildContext(), Registries.ENTITY_TYPE))
                                                                        .suggests(SuggestionProviders.cast(SuggestionProviders.SUMMONABLE_ENTITIES))
                                                                        .executes(c -> executeEntityESP(c, false, StringArgumentType.getString(c, "operation").equals("addTemp"), CustomSettingEntityESPListener.FilterType.ENTITY_TYPE)))
                                                        ))))
                                .then(getArgInstance("entity", StringArgumentType.string())
                                        .suggests((c, s) -> {
                                            (StringArgumentType.getString(c, "operation").equals("removeTemp") ? AbstractListener.customSettingEntityESPListener.getTempEntries() : AbstractListener.customSettingEntityESPListener.getEntries()).forEachRemaining(entry -> s.suggest(entry.entityType()));
                                            return s.buildFuture();
                                        })
                                        .executes(c -> executeEntityESP(c, true, StringArgumentType.getString(c, "operation").equals("removeTemp"), null)))
                                .then(getArgInstance("entity_type", ResourceArgument.resource(getCommandBuildContext(), Registries.ENTITY_TYPE))
                                        .suggests((c, s) -> {
                                            (StringArgumentType.getString(c, "operation").equals("removeTemp") ? AbstractListener.customSettingEntityESPListener.getTempEntries() : AbstractListener.customSettingEntityESPListener.getEntries()).forEachRemaining(entry -> s.suggest(entry.entityType()));
                                            return s.buildFuture();
                                        })
                                        .executes(c -> executeEntityESP(c, true, StringArgumentType.getString(c, "operation").equals("removeTemp"), null)))),
                getArgConstantInstance("autofindeventegg")
                        .then(getArgConstantInstance("start").executes(this::executeStartFindEventEgg))
                        .then(getArgConstantInstance("stop").executes(this::executeStopFindEventEgg)),
                getArgConstantInstance("challenge_mc").redirect(HH_CHALLENGE_MC_COMMAND.getCommandNode()),
                getArgConstantInstance("nodegraph")
                        .then(getArgConstantInstance("openfolder").executes(_ -> owo(() -> Blaze3D.openPath(NodeGraphManager.graphsFolder.toPath()))))
                        .then(getArgConstantInstance("reload").executes(_ -> owo(NodeGraphManager.INSTANCE::reloadFolder)))
                        .then(getArgConstantInstance("edit").executes(_ -> {
                            ToolList.printChatMessage(Component.literal("§a[小沙雕] 正在尝试拉起节点图编辑器..."));
                            ToolList.addThreadedTask(() -> {
                                LocalhostWSServer localServer = NodeGraphManager.getLocalServer();
                                if(localServer != null) {
                                    try(InputStream is = ToolList.getInstance().makeReqToURL("http://localhost:8788")) {
                                        is.readAllBytes();
                                        Blaze3D.openUri(URI.create("http://localhost:8788/tools/nodegraph?port=" + localServer.getPort()));
                                    } catch (Throwable e) {
                                        Blaze3D.openUri(URI.create("https://xiaoshadiao.club/tools/nodegraph?port=" + localServer.getPort()));
                                    }
                                } else {
                                    ToolList.printChatMessage(Component.literal("§a[小沙雕] §c当前设备环境不具备支持节点图编辑器的条件。"));
                                }
                                return 0;
                            });
                            return 0;
                        })),
                getArgConstantInstance("testdownloadspeed")
                        .then(getArgInstance("byteSize_MB", IntegerArgumentType.integer(1, 95)).executes(this::executeTestDownloadSpeed))
                        .then(getArgInstance("url", StringArgumentType.greedyString()).executes(this::executeTestDownloadSpeed)),
                getArgConstantInstance("neu")
                        .then(getArgConstantInstance("download").executes(this::executeNeuDownload))
                        .then(getArgConstantInstance("reload").executes(this::executeNeuReload))
                        .then(getArgConstantInstance("info").executes(this::executeNeuInfo))
                        .then(getArgConstantInstance("resolve")
                                .then(getArgInstance("id", StringArgumentType.greedyString()).executes(this::executeNeuResolve))),
                getArgConstantInstance("quicknav").executes(this::executeOpenQuickNavConfig),
                getArgConstantInstance("waypoint")
                        .executes((_) -> owo(() -> mc.schedule(() -> mc.setScreenAndShow(new WaypointSettingsScreen())))),
                getArgConstantInstance("islandcosmetic")
                        .executes((_) -> owo(() -> mc.schedule(() -> mc.setScreenAndShow(new IslandCosmeticConfigScreen(mc.gui.screen()))))),
                getArgConstantInstance("autocombineenchantedbook")
                        .executes(_ -> owo(AbstractListener.autoCombineEnchantbookListener::startCombine)),
                getArgConstantInstance("tracknpc")
                        .then(getArgConstantInstance("cancel").executes(_ -> owo(AbstractListener.npcTrackerListener::cancelTrackingNPC)))
                        .then(getArgConstantInstance("track").then(getArgInstance("npcName", StringArgumentType.greedyString()).executes(c -> {
                            AbstractListener.npcTrackerListener.startTrackingNPC(StringArgumentType.getString(c, "npcName"));
                            return 0;
                        }))),
                getArgConstantInstance("fairysoul")
                        .then(getArgConstantInstance("startwithpf").executes(c -> {
                            AbstractListener.fairySoulTracker.startTrack(true);
                            return 0;
                        }))
                        .then(getArgConstantInstance("start").executes(c -> {
                            AbstractListener.fairySoulTracker.startTrack(false);
                            return 0;
                        }))
                        .then(getArgConstantInstance("stop").executes(c -> {
                            AbstractListener.fairySoulTracker.stopTrack();
                            return 0;
                        }))
                        .then(getArgConstantInstance("reset").executes(c -> {
                            AbstractListener.fairySoulTracker.resetCurrentArea();
                            return 0;
                        }))
        );
    }

    private int executeTestDownloadSpeed(CommandContext<FabricClientCommandSource> context) {
        String url;
        try {
            url = context.getArgument("url", String.class);
        } catch (Exception e) {
            long byteSize = context.getArgument("byteSize_MB", Integer.class) * 1024L * 1024;
            url = "https://speed.cloudflare.com/__down?bytes=" + byteSize;
        }

        context.getSource().sendFeedback(Component.literal("§a[小沙雕] 开始测速, 详情可查看标题栏!"));
        long startTime = System.currentTimeMillis();
        MultiThreadDownloader.DownloadInfo downloadInfo = MultiThreadDownloader.download(url, new OutputStream() {
            @Override public void write(int b) throws IOException {}
        }).addToTitle();
        downloadInfo.getFuture().thenAccept(t -> {
            long byteSize = downloadInfo.getTotalByteSize();
            if(t != null) {
                mc.execute(() -> context.getSource().sendError(Component.literal("§a[小沙雕] §c测速失败:" + t)));
            } else {
                double speed = byteSize * 1000.0 / (System.currentTimeMillis() - startTime);
                mc.execute(() -> context.getSource().sendFeedback(Component.literal("§a[小沙雕] 测速成功, 大小: §e" + ToolList.getInstance().numberToByteString(byteSize) + "§a, 耗时: §e" + ToolList.getInstance().timeToString(System.currentTimeMillis() - startTime) + "§a, 平均速度: §e" + ToolList.getInstance().numberToByteString((long) speed) + "/s")));
            }
        });

        return 0;
    }

    private int executeNeuDownload(CommandContext<FabricClientCommandSource> context) {
        context.getSource().sendFeedback(Component.literal("§a[小沙雕] §e开始更新 NEU 物品数据..."));
        NeuItemRepository.INSTANCE.refreshAsync(true).whenComplete((unused, throwable) -> mc.execute(() -> {
            if (throwable != null) {
                Throwable cause = throwable.getCause() == null ? throwable : throwable.getCause();
                context.getSource().sendError(Component.literal("§a[小沙雕] §cNEU 数据更新失败: " + cause));
            } else {
                context.getSource().sendFeedback(Component.literal("§a[小沙雕] §aNEU 数据更新完成: §e"
                        + NeuItemRepository.INSTANCE.itemCount() + " §a项, 版本 §e"
                        + NeuItemRepository.INSTANCE.version()));
            }
        }));
        return 1;
    }

    private int executeNeuReload(CommandContext<FabricClientCommandSource> context) {
        try {
            NeuItemRepository.INSTANCE.loadLocal();
            context.getSource().sendFeedback(Component.literal("§a[小沙雕] §a已重新加载 NEU 数据: §e"
                    + NeuItemRepository.INSTANCE.itemCount() + " §a项"));
        } catch (Exception e) {
            context.getSource().sendError(Component.literal("§a[小沙雕] §cNEU 数据加载失败: " + e));
        }
        return 1;
    }

    private int executeNeuInfo(CommandContext<FabricClientCommandSource> context) {
        context.getSource().sendFeedback(Component.literal("§a[小沙雕] §eNEU: §f"
                + NeuItemRepository.INSTANCE.itemCount() + " 项, 版本 §f"
                + NeuItemRepository.INSTANCE.version() + "§e, 文件 §f"
                + NeuItemRepository.zipPath()));
        return 1;
    }

    private int executeNeuResolve(CommandContext<FabricClientCommandSource> context) {
        String id = context.getArgument("id", String.class);
        var stack = NeuItemRepository.INSTANCE.createItemStack(id);
        String components = stack.getComponents().toString();
        if (components.length() > 500) {
            components = components.substring(0, 500) + "...";
        }
        context.getSource().sendFeedback(Component.literal("§a[小沙雕] §e" + id + " §7-> §f"
                + stack.getItem() + " §7" + components));
        return 1;
    }

    private int executeOpenQuickNavConfig(CommandContext<FabricClientCommandSource> context) {
        mc.schedule(() -> mc.setScreenAndShow(new QuickNavConfigScreen(mc.gui.screen())));
        return 1;
    }

    private int executeStartFindEventEgg(CommandContext<FabricClientCommandSource> context) {
        AbstractListener.autoFindLobbyEventEgg.startFind();
        return 0;
    }

    private int executeStopFindEventEgg(CommandContext<FabricClientCommandSource> context) {
        AbstractListener.autoFindLobbyEventEgg.stopFind();
        return 0;
    }

    private int executeSwapGoldOrDiamondHead(CommandContext<FabricClientCommandSource> context) {
        AbstractListener.autoSwapReviveHeadListener.switchReviveHead(AutoSwapReviveHeadListener.Type.HEAD, (callbackResult -> {
            if(callbackResult == AutoSwapReviveHeadListener.CallbackResult.DONE) {
                context.getSource().sendFeedback(Component.literal("§a[小沙雕] 已完成切换"));
            } else if(callbackResult == AutoSwapReviveHeadListener.CallbackResult.NOT_FOUND) {
                context.getSource().sendError(Component.literal("§a[小沙雕] §c未能从背包找到§e金/钻头 §c:("));
            } else {
                context.getSource().sendError(Component.literal("§a[小沙雕] §c切换到金/钻头失败 (" + callbackResult + ")"));
            }
        }));
        return 0;
    }

    private int executeEntityESP(CommandContext<FabricClientCommandSource> context, boolean remove, boolean temp, CustomSettingEntityESPListener.FilterType entityType) {

        String entity;
        try {
            entity = context.getArgument("entity", String.class);
        } catch (Exception e) {
            try {
                entity = context.getArgument("entity", Holder.Reference.class).key().identifier().toString();
            } catch (Exception e1) {
                entity = context.getArgument("entity_type", Holder.Reference.class).key().identifier().toString();
            }
        }
        if(remove) {
            if(temp) {
                AbstractListener.customSettingEntityESPListener.removeTemp(entity);
            } else {
                AbstractListener.customSettingEntityESPListener.remove(entity);
            }
            context.getSource().sendFeedback(Component.literal("§a[小沙雕] 已移除" + (temp ? "临时" : "") + "实体§e" + entity + "§a的ESP"));
        } else {
            int color_red = context.getArgument("color_red", Integer.class);
            int color_green = context.getArgument("color_green", Integer.class);
            int color_blue = context.getArgument("color_blue", Integer.class);

            if(temp) {
                AbstractListener.customSettingEntityESPListener.addTemp(entity, entityType, new Color(color_red, color_green, color_blue));
            } else {
                AbstractListener.customSettingEntityESPListener.add(entity, entityType, new Color(color_red, color_green, color_blue));
            }
            context.getSource().sendFeedback(Component.literal("§a[小沙雕] 已添加" + (temp ? "临时" : "") + "实体§e" + entity + "§a的ESP " + (entityType == CustomSettingEntityESPListener.FilterType.ARMORSTAND ? "(根据目标头顶盔甲架搜索包含该内容的目标, 如果目标名字包含空格请使用下划线 (_) 代替, 例如Miner_Zombie)" : "(根据实体类别搜索目标)")));
        }
        return 0;

    }

    private int executeSwapReviveHead(CommandContext<FabricClientCommandSource> context) {
        AbstractListener.autoSwapReviveHeadListener.switchReviveHead(AutoSwapReviveHeadListener.Type.REVIVE, (callbackResult -> {
            if(callbackResult == AutoSwapReviveHeadListener.CallbackResult.DONE) {
                context.getSource().sendFeedback(Component.literal("§a[小沙雕] 已完成切换"));
            } else if(callbackResult == AutoSwapReviveHeadListener.CallbackResult.NOT_FOUND) {
                context.getSource().sendError(Component.literal("§a[小沙雕] §c未能从背包找到§eBonzo Mask§c或者§eSpirit Mask §c:("));
            } else {
                context.getSource().sendError(Component.literal("§a[小沙雕] §c切换到复活头失败 (" + callbackResult + ")"));
            }
        }));
        return 0;
    }

    private int executeChangeCreativeMode(CommandContext<FabricClientCommandSource> context) {
        if (
                BlockPos.betweenClosedStream(new BlockPos(-21, 31, 20), new BlockPos(-21, 33, 22))
                        .allMatch(pos -> {
                            System.out.println(pos);
                            System.out.println(mc.level.getBlockState(pos).is(Blocks.OAK_WALL_SIGN));
                            return mc.level.getBlockState(pos).is(Blocks.OAK_WALL_SIGN) && mc.player.distanceToSqr(Vec3.atCenterOf(pos)) < 100;
                        })
                        &&
                        mc.level.dimension().identifier().equals(Identifier.parse("minecraft:the_end"))
        ) {
            PlayerInfo playerInfoInstance = mc.getConnection().getPlayerInfo(mc.player.getUUID());
            Method setGameModeMethod = null;
            try {
                setGameModeMethod = PlayerInfo.class.getDeclaredMethod("setGameMode", GameType.class);
                setGameModeMethod.setAccessible(true);
                setGameModeMethod.invoke(playerInfoInstance, GameType.CREATIVE);

                mc.player.getAbilities().flying = true;
                mc.player.getAbilities().mayfly = true;
                mc.player.getAbilities().instabuild = true;
                mc.player.getAbilities().invulnerable = true;
                context.getSource().sendFeedback(Component.literal("§a[小沙雕] 已切换到创造模式, 在limbo里狂欢吧。"));
            } catch (NoSuchMethodException | InvocationTargetException | IllegalAccessException e) {
                e.printStackTrace();
                context.getSource().sendError(Component.literal("§a[小沙雕] §c切换到创造模式失败: " + e.getMessage()));
            }
        } else {
            context.getSource().sendError(Component.literal("§a[小沙雕] §c你需要在Limbo内使用此指令"));
        }
        return 0;
    }

    private int executeEditFastCommand(CommandContext<FabricClientCommandSource> context) {
        mc.schedule(() -> mc.gui.setScreen(new FastCommandMenuScreen(true)));
        return 0;
    }

    private int executeAutoFillBottlePos(CommandContext<FabricClientCommandSource> context, int type) {
        switch(type) {
            case 0 -> MacroManagerListener.autoFillBottleOfWater.waterPos = ClientBlockPosArgument.getBlockPos(context, "pos");
            case 1 -> MacroManagerListener.autoFillBottleOfWater.chestPos = ClientBlockPosArgument.getBlockPos(context, "pos");
        }
        context.getSource().sendFeedback(Component.literal("§a[小沙雕] 设置成功!"));
        return 0;
    }

    private int executeListenShareMusic(CommandContext<FabricClientCommandSource> context) {
        int id = IntegerArgumentType.getInteger(context, "id");
        MusicListManager.ensureMusicFolderVaildAndRun(() -> {
            MusicInfo music0 = MusicListManager.getSharingMusic(id);
            if(music0 != null) {
                int index = MusicListManager.getMusics().indexOf(music0);
                if(index != -1) {
                    MusicInfo music1 = MusicListManager.getMusics().get(index);
                    if(music1.canPlay()) music0 = music1;
                }

                if(!music0.canPlay()) {
                    MusicInfo music = music0;
                    MusicListManager.addFixQueue(music0, b -> {
                        if (b) {
                            if(index == -1) MusicListManager.add(music);
                            PlayerThread.playMI(music);
                        }
                    });
                } else {
                    if(index == -1) MusicListManager.add(music0);
                    PlayerThread.playMI(music0);
                }
                context.getSource().sendFeedback(Component.literal("§a[小沙雕] 操作成功, 音乐下载后将自动播放. 可使用/skydiaomusic关闭音乐."));
            }
        });
        return 0;
    }

    private int executeShareMusic(CommandContext<FabricClientCommandSource> context) {
        if(PlayerThread.currentMusic != null) {
            ChatPacket packet = new ChatPacket();
            packet.initSender();
            packet.message = MusicListManager.MIToJson(PlayerThread.currentMusic).toString();
            packet.packetType = "sharemusic";
            XSDIRCConfig.IRC.trySendOrWarning(packet, true);
        }
        return 0;
    }

    private int 敌方目标陷入了狂暴造成的伤害大幅提高(CommandContext<FabricClientCommandSource> context) {
        ToolList.addThreadedTask(() -> {
            XSDHUD.starRailNotification.updateMessage("敌方目标即将陷入狂暴, 造成的伤害将大幅提高...", StarRailNotification.Type.warning);
            Thread.sleep(2500);
            XSDHUD.starRailNotification.updateMessage("敌方目标陷入了狂暴, 造成的伤害大幅提高！", StarRailNotification.Type.warning);
            Thread.sleep(2500);
            XSDHUD.starRailNotification.updateMessage("丰饶玄鹿行动提前...", StarRailNotification.Type.warning);
            return null;
        });
        return 0;
    }

    private int 黑潮(CommandContext<FabricClientCommandSource> context) {
        ToolList.addThreadedTask(() -> {
            XSDHUD.starRailNotification.updateMessage("黑潮蚀斧感受到友军被消灭，发动【仇心忿火】！", StarRailNotification.Type.warning);
            Thread.sleep(2500);
            XSDHUD.starRailNotification.updateMessage("受到致命攻击，战斗倒计时减少！", StarRailNotification.Type.warning);
            return null;
        });
        return 0;
    }

    private int executeWipe(CommandContext<FabricClientCommandSource> context) {
        String profile = StringArgumentType.getString(context, "profile");
        try {
            Wiped.WipeProfile profile1 = Wiped.WipeProfile.valueOf(profile);
            Wiped.wipe(profile1, 0);
        } catch (IllegalArgumentException e) {
            context.getSource().sendError(Component.literal("§a[小沙雕] §c未知档案名称."));
        }

        return 0;
    }

    private int executeLookAt(CommandContext<FabricClientCommandSource> context) {
        float yaw = FloatArgumentType.getFloat(context, "yaw");
        float pitch = FloatArgumentType.getFloat(context, "pitch");
        InputSimulator.setPlayerYaw(yaw);
        InputSimulator.setPlayerPitch(pitch);
        return 0;
    }

    private int executeIsleAutoFindVolcano(CommandContext<FabricClientCommandSource> context, int type) {
        switch (type) {
            case 0:
                context.getSource().sendFeedback(Component.literal("§a[小沙雕] §e使用/skydiao isleautofindvolcano stop来在找到火山前停止!"));
                AbstractListener.crismonIsleCataclysmicFinderListener.startAutoFindVolcano(true);
                break;
            case 1:
                context.getSource().sendFeedback(Component.literal("§a[小沙雕] §e使用/skydiao isleautofindvolcano stop来在找到火山前停止!"));
                AbstractListener.crismonIsleCataclysmicFinderListener.startAutoFindVolcano(false);
                break;
            case 2:
                context.getSource().sendFeedback(Component.literal("§a[小沙雕] §e已停止操作"));
                AbstractListener.crismonIsleCataclysmicFinderListener.stopAutoFindVolcano();
                break;
        }
        return 0;
    }

    private int executeAutoClicker(CommandContext<FabricClientCommandSource> context) {
        switch (StringArgumentType.getString(context, "action")) {
            case "addleft":
                AbstractListener.autoClickerListener.add(true, false);
                break;
            case "addright":
                AbstractListener.autoClickerListener.add(false, true);
                break;
            case "addleftright":
                AbstractListener.autoClickerListener.add(true, true);
                break;
            case "remove":
                AbstractListener.autoClickerListener.remove();
                break;
        }
        return 0;
    }

    private int executeBan(CommandContext<FabricClientCommandSource> context) {
        String type = StringArgumentType.getString(context, "type");
        String time = StringArgumentType.getString(context, "time");
        try {
            Banned.BanReason b = Banned.BanReason.valueOf(type.toUpperCase());
            for (Banned.BanTime t : Banned.BanTime.values()) {
                if (String.valueOf(t.day).equals(time)) {
                    Banned.ban(b, t, 0);
                }
            }
        } catch (IllegalArgumentException e) {

        }
        return 0;
    }

    private int playAlertSound(CommandContext<FabricClientCommandSource> context) {
        ToolList.getInstance().playSound(CustomSounds.ALERT_MACRO_CHECK);
        return 0;
    }

    private int executeAFK(CommandContext<FabricClientCommandSource> context) {
        AbstractListener.basicListener.flagAsAFK();
        return 0;
    }

    private int executeSwitchWebInput(CommandContext<FabricClientCommandSource> context) {
        WebInputState.toggle();
        context.getSource().sendFeedback(Component.literal(
                "§a[小沙雕] 已进入网页输入模式, 请点击右下角退出该模式。(ESC无法退出)"));
        return 0;
    }

    private int executeArmorStandWorld(CommandContext<FabricClientCommandSource> context) {
        for (Entity entity : mc.level.entitiesForRendering()) {
            entity.setInvisible(false);
        }
        context.getSource().sendFeedback(Component.literal("§a[小沙雕] §e好。给你看看盔甲架的世界。"));
        return 0;
    }

    private int executeGetCode(CommandContext<FabricClientCommandSource> context) {
        ToolList.addThreadedTask(() -> {
            mc.execute(() -> context.getSource().sendFeedback(Component.literal("§c咕→咕→嘎→嘎↓!")));
            Thread.sleep(2000);
            mc.execute(() -> context.getSource().sendFeedback(Component.literal("§c咕↓咕↓嘎→嘎↑!!")));
            Thread.sleep(2000);
            mc.execute(() -> context.getSource().sendFeedback(Component.literal("§c咕↑咕↑嘎↑嘎↑!!!!")));
            Blaze3D.openUri(URI.create("https://play-live.bilibili.com/"));
            return null;
        });
        return 0;
    }

    private int executeCopyNBT(CommandContext<FabricClientCommandSource> context) {
        mc.keyboardHandler.setClipboard(mc.player.getItemHeldByArm(HumanoidArm.RIGHT).getComponents().toString());
        context.getSource().sendFeedback(Component.literal("§a[小沙雕] 成功复制NBT到剪切板!"));
        return 0;
    }

    private int executeEditCape(CommandContext<FabricClientCommandSource> context) {
        if (!ConfigManager.capeFile.exists()) AbstractListener.basicListener.resetCape();
        Blaze3D.openPath(ConfigManager.capeFolder.toPath());
        return 0;
    }

    @Override
    public int executeCommand(CommandContext<FabricClientCommandSource> context) {
        mc.schedule(() -> mc.setScreenAndShow(new ConfigScreen(mc.gui.screen())));
        return 1;
    }

    protected int owo(Runnable runnable) {
        runnable.run();
        return 0;
    }

    protected int awa(Runnable runnable) {
        new Thread(runnable).start();
        return 0;
    }

    protected int executeClaimReward(CommandContext<FabricClientCommandSource> context) {
        HypixelRewardClaimer hrc = HypixelRewardClaimer.getCurrent();
        if (hrc != null && hrc.hasData && !hrc.claimed) {
            hrc.setTargetReward(IntegerArgumentType.getInteger(context, "index"));
            hrc.doClaim();
        }
        return 0;
    }

    private int openAndChangeLoadout(CommandContext<FabricClientCommandSource> context) {
        int index = IntegerArgumentType.getInteger(context, "index");
        if (index <= 0 || index > 27) {
            context.getSource().sendError(Component.literal("§a[小沙雕] §cloadout序号必须为1-27"));
            return 1;
        }
        AbstractListener.autoLoadoutListener.switchLoadout(index, null);
        return 0;
    }

    private int openAndChangePet(CommandContext<FabricClientCommandSource> context) {
        String petName = StringArgumentType.getString(context, "petName");
        AbstractListener.autoSwitchPetListener.switchPet(petName, result -> {
            if (result == AutoSwitchPetListener.CallbackResult.DONE) {
                context.getSource().sendFeedback(Component.literal("§a[小沙雕] 成功切换到§e" + petName));
            } else if (result == AutoSwitchPetListener.CallbackResult.NOT_FOUND) {
                context.getSource().sendError(Component.literal("§a[小沙雕] §c未找到§e" + petName));
            } else {
                context.getSource().sendError(Component.literal("§a[小沙雕] §c切换失败 (" + result + ")"));
            }
        });
        return 0;
    }
}
