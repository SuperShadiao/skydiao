package pers.XiaoShadiao.skydiao.eventbuslistener;

import net.minecraft.client.Minecraft;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import pers.XiaoShadiao.skydiao.appendage.eventbuslistener.EditingPListListener;
import pers.XiaoShadiao.skydiao.eventbuslistener.bilibili.BLiveReqMusicListener;
import pers.XiaoShadiao.skydiao.eventbuslistener.bossbar.dungeon.*;
import pers.XiaoShadiao.skydiao.eventbuslistener.bossbar.kuudra.KuudraBossbar;
import pers.XiaoShadiao.skydiao.eventbuslistener.diana.DianaHelperListener;
import pers.XiaoShadiao.skydiao.eventbuslistener.diana.MythologicalMobESPListener;
import pers.XiaoShadiao.skydiao.eventbuslistener.dungeon.*;
import pers.XiaoShadiao.skydiao.eventbuslistener.fishing.FishingBigMobRenderListener;
import pers.XiaoShadiao.skydiao.eventbuslistener.fishing.FishingHotSpotListener;
import pers.XiaoShadiao.skydiao.eventbuslistener.fishing.LotusAtollHelper;
import pers.XiaoShadiao.skydiao.eventbuslistener.foraging.*;
import pers.XiaoShadiao.skydiao.eventbuslistener.garden.GardenPlotsListener;
import pers.XiaoShadiao.skydiao.eventbuslistener.kuudra.KuudraAutoGFSListener;
import pers.XiaoShadiao.skydiao.eventbuslistener.macro.MacroManagerListener;
import pers.XiaoShadiao.skydiao.eventbuslistener.mining.*;
import pers.XiaoShadiao.skydiao.eventbuslistener.quicknav.QuickNavListener;
import pers.XiaoShadiao.skydiao.utils.Register;
import pers.XiaoShadiao.skydiao.utils.ToolList;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public abstract class AbstractListener extends Thread {

    public static final Minecraft mc = ToolList.mc;
    public static List<AbstractListener> listeners = new ArrayList<>();
    public final Logger logger = LogManager.getLogger(getListenerName());

    public static final MacroManagerListener mml = new MacroManagerListener();

    public static final PlayerProfileListener playerProfileListener = new PlayerProfileListener();
    public static final BasicListener basicListener = new BasicListener();
    public static final MineshaftShareListener mineshaftShareListener = new MineshaftShareListener();
    public static final DungeonMobESPListener dungeonMobESPListener = new DungeonMobESPListener();
    public static final E2AMappingListener e2AMappingListener = new E2AMappingListener();
    public static final PrivateIslandProtectorListener privateIslandProtectorListener = new PrivateIslandProtectorListener();
    public static final DungeonTrapRenderListener dungeonTrapRenderListener = new DungeonTrapRenderListener();
    public static final AutoEnchantmentTableGameListener autoEnchantmentTableGameListener = new AutoEnchantmentTableGameListener();
    public static final ChocolateFactoryShortcut chocolateFactoryShortcut = new ChocolateFactoryShortcut();
    public static final InventoryItemFilter inventoryItemFilter = new InventoryItemFilter();
    public static final AutoHarpListener autoHarpListener = new AutoHarpListener();
    public static final NecronLadderNotification necronLadderNotification = new NecronLadderNotification();
    public static final F7AutoTerminal f7AutoTerminal = new F7AutoTerminal();
    public static final AutoClickerListener autoClickerListener = new AutoClickerListener();
    public static final GalateaShulkerESPListener galateaShulkerESPListener = new GalateaShulkerESPListener();
    public static final MineshaftHelperListener mineshaftHelperListener = new MineshaftHelperListener();
    public static final CorpseProfitListener corpseProfitListener = new CorpseProfitListener();
    public static final RiftAutoDanceRoomListener riftAutoDanceRoomListener = new RiftAutoDanceRoomListener();
    public static final TooltipScrollController tooltipScrollController = new TooltipScrollController();
    public static final ItemPriceTooltipListener itemPriceTooltipListener = new ItemPriceTooltipListener();
    public static final RareDropListener rareDropListener = new RareDropListener();
    public static final RareDropChatListener rareDropChatListener = new RareDropChatListener();
    public static final MuseumTooltipListener museumTooltipListener = new MuseumTooltipListener();
    public static final EnchantTooltipListener enchantTooltipListener = new EnchantTooltipListener();
    public static final DungeonItemInfoTooltipListener dungeonItemInfoTooltipListener = new DungeonItemInfoTooltipListener();
    public static final RiftTimeGunRightClickHolderListener riftTimeGunRightClickHolderListener = new RiftTimeGunRightClickHolderListener();
    public static final ResurrectionItemListener resurrectionItemListener = new ResurrectionItemListener();
    public static final SlayerTogetherListener slayerTogetherListener = new SlayerTogetherListener();
    public static final HubRatESPListener hubRatESPListener = new HubRatESPListener();
    public static final GardenTrapListener gardenTrapListener = new GardenTrapListener();
    public static final DungeonAutoCloseChest dungeonAutoCloseChest = new DungeonAutoCloseChest();
    public static final DungeonSomePuzzleSolverListener dungeonSomePuzzleSolverListener = new DungeonSomePuzzleSolverListener();
    public static final FishingHotSpotListener fishingHotSpotListener = new FishingHotSpotListener();
    public static final TitleChanger titleChanger = new TitleChanger();
    public static final WorldRenderCrashFix worldRenderCrashFix = new WorldRenderCrashFix();
    public static final GhostEntityFixer ghostEntityFixer = new GhostEntityFixer();
    public static final DungeonMiscMessageListener dungeonMiscMessageListener = new DungeonMiscMessageListener();
    public static final DungeonMapScanListener dungeonMapScanListener = new DungeonMapScanListener();
    public static final DungeonSecretWaypointListener dungeonSecretWaypointListener = new DungeonSecretWaypointListener();
    public static final DungeonChestProfitListener dungeonChestProfitListener = new DungeonChestProfitListener();
    public static final CroesusHelperListener croesusHelperListener = new CroesusHelperListener();
    public static final DungeonPuzzleSolverListener dungeonPuzzleSolverListener = new DungeonPuzzleSolverListener();
    public static final DungeonScoreListener dungeonScoreListener = new DungeonScoreListener();
    public static final DungeonDoorESPListener dungeonDoorESPListener = new DungeonDoorESPListener();
    public static final DungeonLeapMenuListener dungeonLeapMenuListener = new DungeonLeapMenuListener();
    public static final LotusAtollHelper lotusAtollHelper = new LotusAtollHelper();
    public static final FishingBigMobRenderListener fishingBigMobRenderListener = new FishingBigMobRenderListener();
    public static final BliveModeChatHandler bliveModeChatHandler = new BliveModeChatHandler();
    public static final TPSListener tpsListener = new TPSListener();
    public static final DungeonTrashTPSListener dungeonTrashTPSListener = new DungeonTrashTPSListener();
    public static final BlacklistRenderer blacklistRenderer = new BlacklistRenderer();
    public static final CrystalHollowHelperListener crystalHollowHelperListener = new CrystalHollowHelperListener();
    public static final CrystalHollowMetalDetectorListener crystalHollowMetalDetectorListener = new CrystalHollowMetalDetectorListener();
    public static final DungeonTTTFailListener dungeonTTTFailListener = new DungeonTTTFailListener();
    public static final XiaoShadiaoCommandListener xiaoShadiaoCommandListenerListener = new XiaoShadiaoCommandListener();
    public static final AutoLoadoutListener autoLoadoutListener = new AutoLoadoutListener();
    public static final F7InactiveTerminalRenderListener f7InactiveTerminalRenderListener = new F7InactiveTerminalRenderListener();
    public static final BetterAFKPlaceListener betterAFKPlaceListener = new BetterAFKPlaceListener();
    public static final FastClearMiningStash fastClearMiningStash = new FastClearMiningStash();
    public static final FreecamAndFreelook freecamAndFreelook = new FreecamAndFreelook();
    public static final RavengardHelper ravengardHelper = new RavengardHelper();
    public static final AutoReelListener autoReelListener = new AutoReelListener();
    public static final TorrhusCanyonHelperListener torrhusCanyonHelperListener = new TorrhusCanyonHelperListener();
    public static final iPhoneBrowserHelperListener iPhoneBrowserHelperListener = new iPhoneBrowserHelperListener();
    public static final FloorDroppingRenderListener floorDroppingRenderListener = new FloorDroppingRenderListener();
    public static final CrimsonIsleCataclysmicFinderListener crismonIsleCataclysmicFinderListener = new CrimsonIsleCataclysmicFinderListener();
    public static final RescueMissionListener rescueMissionListener = new RescueMissionListener();
    public static final MiningCommissionEntityESPListener miningCommissionEntityESPListener = new MiningCommissionEntityESPListener();
    public static final HiddenSomething hiddenSomething = new HiddenSomething();
    public static final AutoBoardcastBliveDankmu autoBoardcastBliveDankmu = new AutoBoardcastBliveDankmu();
    public static final EndIslandDragonESPListener endIslandDragonESPListener = new EndIslandDragonESPListener();
    public static final AutoPickupPhoneRingListener autoPickupPhoneRingListener = new AutoPickupPhoneRingListener();
    public static final DelayTickExecutor delayTickExecutor = new DelayTickExecutor();
    public static final TreeGiftProgressListener treeGiftProgressListener = new TreeGiftProgressListener();
    public static final F7ArrowAlignListener f7ArrowAlignListener = new F7ArrowAlignListener();
    public static final BLiveReqMusicListener bliveReqMusicListener = new BLiveReqMusicListener();
    public static final AutoHypeTrainInLobby autoHypeTrainInLobby = new AutoHypeTrainInLobby();
    public static final AutoSwitchPetListener autoSwitchPetListener = new AutoSwitchPetListener();
    public static final AutoSwapReviveHeadListener autoSwapReviveHeadListener = new AutoSwapReviveHeadListener();
    public static final GardenPestESPListener gardenPestESPListener = new GardenPestESPListener();
    public static final CustomSettingEntityESPListener customSettingEntityESPListener = new CustomSettingEntityESPListener();
    public static final AutoEvaluateScrapListener autoEvaluateScrapListener = new AutoEvaluateScrapListener();
    public static final DungeonTrollListener dungeonTrollListener = new DungeonTrollListener();
    public static final AutoFindLobbyEventEgg autoFindLobbyEventEgg = new AutoFindLobbyEventEgg();
    public static final NodeGraphTriggerListener nodeGraphTriggerListener = new NodeGraphTriggerListener();
    public static final DungeonAutoGFSListener dungeonAutoGFSListener = new DungeonAutoGFSListener();
    public static final DungeonNoSwapItemInEndListener dungeonNoSwapItemInEndListener = new DungeonNoSwapItemInEndListener();
    public static final AutoPetToDynamicSpotListener autoPetToDynamicSpotListener = new AutoPetToDynamicSpotListener();
    public static final AutoTipListener autoTipListener = new AutoTipListener();
    public static final ShaftHOTMSwitchListener shaftHOTMSwitchListener = new ShaftHOTMSwitchListener();
    public static final BlazeSlayerFirePillarRender blazeSlayerFirePillarRender = new BlazeSlayerFirePillarRender();
    public static final EndermanSlayerBeaconRender endermanSlayerBeaconRender = new EndermanSlayerBeaconRender();
    public static final RiftAutoDigMushroom riftAutoDigMushroom = new RiftAutoDigMushroom();
    public static final ForagingSweepToDynamicSpotListener foragingSweepToDynamicSpotListener = new ForagingSweepToDynamicSpotListener();
    public static final WaypointListener waypointListener = new WaypointListener();
    public static final ItemRarityRenderListener itemRarityRenderListener = new ItemRarityRenderListener();
    public static final GardenPlotsListener gardenPlotsListener = new GardenPlotsListener();
    public static final MiningAbilitiesReadyListener miningAbilitiesReadyListener = new MiningAbilitiesReadyListener();
    public static final ItemStarCount itemStarCount = new ItemStarCount();
    public static final EnchantedBookPreview enchantedBookPreview = new EnchantedBookPreview();
    public static final SlayerBossESPListener slayerBossESPListener = new SlayerBossESPListener();
    public static final BlockOverlayListener blockOverlayListener = new BlockOverlayListener();
    public static final QuickNavListener quickNavListener = new QuickNavListener();
    public static final EquipmentDisplayListener equipmentDisplayListener = new EquipmentDisplayListener();
    public static final ContainerStoragePreviewListener containerStoragePreviewListener = new ContainerStoragePreviewListener();
    public static final AuctionBazaarSearchListener auctionBazaarSearchListener = new AuctionBazaarSearchListener();
    public static final SignNumberInputListener signNumberInputListener = new SignNumberInputListener();
    public static final AccessoryTooltipListener accessoryTooltipListener = new AccessoryTooltipListener();
    public static final EtherwarpPreviewerListener etherwarpPreviewerListener = new EtherwarpPreviewerListener();
    public static final AutoCombineEnchantbookListener autoCombineEnchantbookListener = new AutoCombineEnchantbookListener();
    public static final SyncScreenListener syncScreenListener = new SyncScreenListener();
    public static final AutoUseItemListener autoUseItemListener = new AutoUseItemListener();
    public static final AutoUseFireVeilWandListener autoUseFireVeilWandListener = new AutoUseFireVeilWandListener();
    public static final AutoUseHealingWandListener autoUseHealingWandListener = new AutoUseHealingWandListener();
    public static final NPCTrackerListener npcTrackerListener = new NPCTrackerListener();
    public static final F7九宫格射箭 f7九宫格射箭 = new F7九宫格射箭();
    public static final XiaoShadiaoIslandCosmetic xiaoShadiaoIslandCosmetic = new XiaoShadiaoIslandCosmetic();
    public static final XiaoShadiaoIslandWebListener xiaoShadiaoIslandWebListener = new XiaoShadiaoIslandWebListener();
    public static final IslandCosmeticListener islandCosmeticListener = new IslandCosmeticListener();
    public static final DianaHelperListener dianaHelperListener = new DianaHelperListener();
    public static final MythologicalMobESPListener mythologicalMobESPListener = new MythologicalMobESPListener();
    public static final FastWarpListener fastWarpListener = new FastWarpListener();
    public static final PetLevelRender petLevelRender = new PetLevelRender();
    public static final WolfSlayerSolverListener wolfSlayerSolverListener = new WolfSlayerSolverListener();
    public static final PreventMoveAfterDeath preventMoveAfterDeath = new PreventMoveAfterDeath();
    public static final FairySoulTracker fairySoulTracker = new FairySoulTracker();
    public static final AutoFusionListener autoFusionListener = new AutoFusionListener();
    public static final CrystalHollowJungleTempleClipListener crystalHollowJungleTempleClipListener = new CrystalHollowJungleTempleClipListener();
    public static final PartyMatchListener partyMatchListener = new PartyMatchListener();
    public static final AntiWormFishingBomber antiWormFishingBomber = new AntiWormFishingBomber();
    public static final CustomDamageDisplay customDamageDisplay = new CustomDamageDisplay();
    public static final KuudraAutoGFSListener kuudraAutoGFSListener = new KuudraAutoGFSListener();

    public static final DungeonF1BossbarListener dungeonF1Bossbar = new DungeonF1BossbarListener();
    public static final DungeonF2BossbarListener dungeonF2Bossbar = new DungeonF2BossbarListener();
    public static final DungeonF3BossbarListener dungeonF3Bossbar = new DungeonF3BossbarListener();
    public static final DungeonF4BossbarListener dungeonF4Bossbar = new DungeonF4BossbarListener();
    public static final DungeonF5BossbarListener dungeonF5Bossbar = new DungeonF5BossbarListener();
    public static final DungeonF6BossbarListener dungeonF6Bossbar = new DungeonF6BossbarListener();
    public static final DungeonF7BossbarListener dungeonF7Bossbar = new DungeonF7BossbarListener();
    public static final KuudraBossbar kuudraBossbar = new KuudraBossbar();

    public static final FoxModelLoaderAdapter foxModelLoaderAdapter = new FoxModelLoaderAdapter();
    public static final SPMLoaderAdapter spmlLoaderAdapter = new SPMLoaderAdapter();

    public static final EditingPListListener editingPListListener = new EditingPListListener();

    public static final List<ICustomSkinModelLoader> modelLoaderAdapters = List.of(
            foxModelLoaderAdapter,
            spmlLoaderAdapter
    );

    public AbstractListener() {
        setName("LT_" + getListenerName());
        start();
    }

    public static void initListeners() {
//        listeners = List.of(
//                basicListener,
//                mineshaftShareListener
//        );
//
//        for (AbstractListener listener : listeners) {
//            listener.registerListeners();
//        }
        Register.execRegister(AbstractListener.class, AbstractListener.class, listener -> {
            listeners.add(listener);
            listener.registerListeners();
        });
        listeners = Collections.unmodifiableList(listeners);
    }

    public abstract String getListenerName();

    public abstract void registerListeners();

    @Override
    public void run() {
    }

    public static <T> T printThis(T t) {
        System.out.println(t);
        return t;
    }

    public String toString() {
        return "Listener " + getListenerName() + " | " + super.toString();
    }

}
