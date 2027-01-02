package pers.XiaoShadiao.skydiao;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.hypixel.modapi.HypixelModAPI;
import net.hypixel.modapi.fabric.FabricModAPI;
import net.hypixel.modapi.handler.ClientboundPacketHandler;
import net.hypixel.modapi.packet.impl.clientbound.ClientboundHelloPacket;
import net.hypixel.modapi.packet.impl.clientbound.ClientboundPartyInfoPacket;
import net.hypixel.modapi.packet.impl.clientbound.ClientboundPingPacket;
import net.hypixel.modapi.packet.impl.clientbound.ClientboundPlayerInfoPacket;
import net.hypixel.modapi.packet.impl.clientbound.event.ClientboundLocationPacket;
import net.minecraft.client.User;
import pers.XiaoShadiao.skydiao.commands.CommandManager;
import pers.XiaoShadiao.skydiao.config.ConfigManager;
import pers.XiaoShadiao.skydiao.customsounds.CustomSounds;
import pers.XiaoShadiao.skydiao.eventbuslistener.AbstractListener;
import pers.XiaoShadiao.skydiao.fabriccustomevent.CustomFabricEvents;
import pers.XiaoShadiao.skydiao.hud.XSDHUD;
import pers.XiaoShadiao.skydiao.irc.XSDIRCConfig;
import pers.XiaoShadiao.skydiao.keybinds.KeyBindsManager;
import pers.XiaoShadiao.skydiao.screen.mircosoftaccount.AccountSelectScreen;
import pers.XiaoShadiao.skydiao.utils.ToolList;
import pers.XiaoShadiao.skydiao.utils.accessory.AccessoryCatalog;
import pers.XiaoShadiao.skydiao.utils.autoupdater.AutoUpdater;
import pers.XiaoShadiao.skydiao.utils.autoupdater.ExecuteOfflineThread;
import pers.XiaoShadiao.skydiao.utils.devdebugger.LocalhostHttpDebugger;
import pers.XiaoShadiao.skydiao.utils.dungeon.DungeonMapRepository;
import pers.XiaoShadiao.skydiao.utils.i18n.CrowdinI18nManager;
import pers.XiaoShadiao.skydiao.utils.itemprice.NetworthDataManager;
import pers.XiaoShadiao.skydiao.utils.itemprice.PriceDataManager;
import pers.XiaoShadiao.skydiao.utils.museum.MuseumDataManager;
import pers.XiaoShadiao.skydiao.utils.neu.NeuItemRepository;
import pers.XiaoShadiao.skydiao.utils.mircosoftaccount.MinecraftLogin;
import pers.XiaoShadiao.skydiao.utils.mircosoftaccount.XSDSafeSession;
import pers.XiaoShadiao.skydiao.utils.nodegraphexecutor.NodeGraphManager;

import java.io.IOException;
import java.util.concurrent.TimeUnit;

public class SkyDiaoModClient implements ClientModInitializer {

    public static final int secret = 648219632;

    public static final String MOD_ID = "skydiao";
    public static final String VERSION = FabricLoader.getInstance().getModContainer(MOD_ID).orElseThrow(AssertionError::new).getMetadata().getVersion().getFriendlyString();

    public static final String CONST_QQGROUP_MAIN = "728972740";
    public static final String CONST_QQGROUP_OTHER1 = "1103539591";

    public static String currentNewVersion = VERSION;

    public static void setNewestVersion(String newVer) {
        currentNewVersion = newVer;
    }

    public static String getCurrentNewVersion() {
        return currentNewVersion;
    }

    private boolean neuPrefetched;

    // 共享物品库仅预热一次。REI 和手动更新指令仍可独立刷新。
    private void prefetchNeuItems() {
        if (neuPrefetched || !ToolList.isInSkyblock()) return;
        if (!ConfigManager.corpseProfitTracker.getValue() && !ConfigManager.rareDropDetector.getValue()
                && !ConfigManager.auctionBazaarSearch.getValue() && !ConfigManager.quickNav.getValue()
                && !ConfigManager.gardenPlots.getValue() && !ConfigManager.dungeonChestProfit.getValue()
                && !ConfigManager.dungeonCroesusHelper.getValue() && !ConfigManager.itemPriceTooltip.getValue()) return;
        neuPrefetched = true;
        if (!NeuItemRepository.INSTANCE.isLoaded()) NeuItemRepository.INSTANCE.refreshAsync(false);
    }

    @Override
	public void onInitializeClient() {

        System.out.println("[小沙雕] 当前类加载器: " + SkyDiaoModClient.class.getClassLoader());
        System.out.println("[小沙雕] 加载器父加载器: " + SkyDiaoModClient.class.getClassLoader().getParent());
        System.out.println("[小沙雕] 加载器父类: " + SkyDiaoModClient.class.getClassLoader().getClass().getSuperclass());
        System.out.println("[小沙雕] 加载器父类的父类: " + SkyDiaoModClient.class.getClassLoader().getClass().getSuperclass().getSuperclass());
        SkyDiaoPreLaunch.getInstance().execInitJars();

        AutoUpdater.unlock();
        AutoUpdater.checkUpdate();
        try {
            CrowdinI18nManager.initI18n(CrowdinI18nManager.LangCode.chinese).future.get(10, TimeUnit.SECONDS);
        } catch (Exception e) {
            e.printStackTrace();
        }
        CrowdinI18nManager.initI18nFromConfig();
        User currentInstance = ToolList.mc.getUser();
        if(!(currentInstance instanceof XSDSafeSession)) throw new AssertionError("你的账号可能被老鼠 (盗号) 了。检查一下Mod看看。 (" + currentInstance + ")");
        MinecraftLogin.replaceSession(currentInstance);
        AccountSelectScreen.load();
        AbstractListener.initListeners();
        XSDIRCConfig.IRC.refreshIfNotAvaliable();
        XSDHUD.init();
        // 地牢房间数据不再打进 jar，启动时后台下载到 config 目录（已存在则跳过）
        DungeonMapRepository.INSTANCE.ensureDownloadedAsync();
        PriceDataManager.init();
        MuseumDataManager.init();
        NetworthDataManager.init();
        AccessoryCatalog.init();
        ClientTickEvents.END_CLIENT_TICK.register(client -> prefetchNeuItems());
        CustomSounds.initialize();
        if (FabricLoader.getInstance().isModLoaded("roughlyenoughitems")) {
            pers.XiaoShadiao.skydiao.compat.rei.SkydiaoReiPlugin.bootstrap();
        }

        ClientboundPacketHandler handler = p -> {
            ToolList.getInstance().log.info(p.getIdentifier());
            ToolList.getInstance().log.info("Hyp Packet: " + p);

            CustomFabricEvents.HYPIXEL_PACKET_EVENT.invoker().onPacket(p);
        };

        HypixelModAPI.getInstance().createHandler(ClientboundLocationPacket.class, handler);
        HypixelModAPI.getInstance().createHandler(ClientboundHelloPacket.class, handler);
        HypixelModAPI.getInstance().createHandler(ClientboundPingPacket.class, handler);
        HypixelModAPI.getInstance().createHandler(ClientboundPartyInfoPacket.class, handler);
        HypixelModAPI.getInstance().createHandler(ClientboundPlayerInfoPacket.class, handler);

        HypixelModAPI.getInstance().subscribeToEventPacket(ClientboundLocationPacket.class);

        if(!FabricLoader.getInstance().isModLoaded("hypixel-mod-api")) {
            ToolList.getInstance().log.info("Hypixel Mod API未加载, 手动执行加载中...");
            new FabricModAPI().onInitializeClient();
        } else {
            ToolList.getInstance().log.info("Hypixel Mod API已安装&加载");
        }

        CommandManager.registerCommands();
        KeyBindsManager.registerKeyBinds();
        ExecuteOfflineThread task = new ExecuteOfflineThread();
        Runtime.getRuntime().addShutdownHook(new Thread(task));
        ClientLifecycleEvents.CLIENT_STOPPING.register(task::run);
        try {
            NodeGraphManager.INSTANCE.init();
        } catch (IOException e) {

        }
        LocalhostHttpDebugger.startDebugger();

    }
}