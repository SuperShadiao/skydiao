package pers.XiaoShadiao.skydiao.config;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.options.controls.KeyBindsScreen;
import net.minecraft.network.chat.Component;
import org.apache.commons.io.FileUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import pers.XiaoShadiao.skydiao.appendage.utils.posrecord.RecordPos;
import pers.XiaoShadiao.skydiao.compat.rei.SkydiaoReiPlugin;
import pers.XiaoShadiao.skydiao.config.option.*;
import pers.XiaoShadiao.skydiao.eventbuslistener.AbstractListener;
import pers.XiaoShadiao.skydiao.eventbuslistener.bilibili.BLiveListener;
import pers.XiaoShadiao.skydiao.screen.HudConfigScreen;
import pers.XiaoShadiao.skydiao.screen.QuickNavConfigScreen;
import pers.XiaoShadiao.skydiao.utils.ToolList;
import pers.XiaoShadiao.skydiao.utils.i18n.CrowdinI18nManager;
import pers.XiaoShadiao.skydiao.utils.playerinput.InputSimulator;

import java.awt.*;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Paths;
import java.util.*;
import java.util.List;
import java.util.function.Function;
import java.util.stream.Collectors;

public class ConfigManager {

    private static final Logger log = LogManager.getLogger();

    // 必须在读取配置的静态初始化块之前声明, 否则初始化期间调用 getValue() 会空指针
    private static volatile List<String> disabledFeatures = Collections.emptyList();

    public static final File config_folder = Paths.get(ToolList.mc.gameDirectory.getPath(), "config", "小沙雕_config", "skydiao").toFile();
    public static final File configFile = getCustomConfigFileName("config.json");
    public static final File configExtraData = getCustomConfigFileName("configExtraData.json");

    public static final File configResetFlag = getCustomConfigFileName("configResetFlag.json");
    public static final File musicGetter = new File(ToolList.mc.gameDirectory, "musicgetter.exe");

    public static File getCustomConfigFileName(String fileName) {
        return new File(ConfigManager.config_folder, fileName);
    }

    public static final BooleanConfigOption blivelistener = new BooleanConfigOption("blivelistener", false) {
        @Override
        public void setValue(Boolean value) {
            if (value) {
                BLiveListener.launch();
            }
            super.setValue(value);
        }
    };
    public static final StringConfigOption blivelistenercode = new StringConfigOption("blivelistenercode", "").setParent(blivelistener);
    public static final BooleanConfigOption cooltitle = new BooleanConfigOption("cooltitle", true) {
        @Override
        public void setValue(Boolean value) {
            if (!value && ToolList.mc.getWindow() != null) ToolList.mc.updateTitle();
            super.setValue(value);
        }
    };
    public static final StringConfigOption customTitleText = new StringConfigOption("customtitletext", "");
    public static final BooleanConfigOption nacc = new BooleanConfigOption("nacc", false);
    public static final BooleanConfigOption debugFPSIssue = new BooleanConfigOption("debugfpsissue", false);

    public static final ColorConfigOption lyricColor1 = new ColorConfigOption("lyriccolor1", new Color(0x00, 0xFF, 0x00).getRGB());
    public static final ColorConfigOption lyricColor2 = new ColorConfigOption("lyriccolor2", new Color(0xFF, 0xFF, 0xFF).getRGB());

    public static final BooleanConfigOption mineshaftSharing = new BooleanConfigOption("skyblockmineshaftsharing", true);
    public static final BooleanConfigOption mineshaftShareCorpseInChat = new BooleanConfigOption("mineshaftsharecorpseinchat", false).setParent(mineshaftSharing);
    public static final BooleanConfigOption corpseProfitTracker = new BooleanConfigOption("corpseprofittracker", true);
    public static final BooleanConfigOption rareDropDetector = new BooleanConfigOption("raredropdetector", true);
    public static final BooleanConfigOption autogg = new BooleanConfigOption("autogg", true);
    public static final SelectConfigOption language = new SelectConfigOption("language", CrowdinI18nManager.fromSystemLanguage().ordinal(), Arrays.stream(CrowdinI18nManager.LangCode.values()).map(v -> v.displayName).toList());
    public static final BooleanConfigOption dungeonRenderDangerousEnemy = new BooleanConfigOption("skyblockdungeonenemydisplay", true);
    public static final BooleanConfigOption skyblockSafeIsland = new BooleanConfigOption("skyblocksafeisland", true);
    public static final BooleanConfigOption dungeonRenderTraps = new BooleanConfigOption("skyblockdungeontraprender", false);
    public static final BooleanConfigOption autoEnchantTableGame = new BooleanConfigOption("sbautoplayenchant", false);
    public static final BooleanConfigOption autoHarp = new BooleanConfigOption("skyblockautoplayharp", false);

    public static final BooleanConfigOption bossbar = new BooleanConfigOption("bossbar", true);
    public static final BooleanConfigOption bossbarShowHealth = new BooleanConfigOption("bossbarshowhealth", true).setParent(bossbar);
    public static final BooleanConfigOption bossbarAddTargetEntity = new BooleanConfigOption("bossbaraddtargetentity", true).setParent(bossbar);
    public static final IntConfigOption bossbarDisplayLimit = new IntConfigOption("bossbardisplaylimit", 3).setParent(bossbar);
    public static final BooleanConfigOption noblind = new BooleanConfigOption("removeblindnessrender", false);
    public static final BooleanConfigOption nosuffoverlay = new BooleanConfigOption("nosuffoverlay", false);
    public static final BooleanConfigOption chocolateFactoryShortcut = new BooleanConfigOption("chocolatefactoryshortcut", false);
    public static final BooleanConfigOption inventoryFilter = new BooleanConfigOption("skyblockinventoryitemfilter", false);
    public static final BooleanConfigOption betterStorage = new BooleanConfigOption("betterstorage", true);
    public static final BooleanConfigOption restoreScreenCursor = new BooleanConfigOption("restorescreencursor", true);
    public static final BooleanConfigOption reiItems = new BooleanConfigOption("reiitems", true);
    public static final BooleanConfigOption reiGroups = new BooleanConfigOption("reigroups", true);
    public static final BooleanConfigOption reiCrafting = new BooleanConfigOption("reicrafting", true);
    public static final BooleanConfigOption reiForge = new BooleanConfigOption("reiforge", true);
    public static final BooleanConfigOption reiNpcShop = new BooleanConfigOption("reinpcshop", true);
    public static final BooleanConfigOption reiKatUpgrade = new BooleanConfigOption("reikatupgrade", true);
    public static final BooleanConfigOption reiNpcLocation = new BooleanConfigOption("reinpclocation", true);
    public static final BooleanConfigOption reiWiki = new BooleanConfigOption("reiwiki", true);
    public static final BooleanConfigOption reiMobDrops = new BooleanConfigOption("reimobdrops", true);
    public static final BooleanConfigOption reiReforge = new BooleanConfigOption("reireforge", true);
    public static final BooleanConfigOption reiTooltip = new BooleanConfigOption("reitooltip", true);
    public static final BooleanConfigOption reiTransfer = new BooleanConfigOption("reitransfer", true);
    public static final BooleanConfigOption reiComparator = new BooleanConfigOption("reicomparator", true);
    public static final BooleanConfigOption reiHideVanilla = new BooleanConfigOption("reihidevanilla", true);
    public static final BooleanConfigOption reiRecipeSync = new BooleanConfigOption("reirecipesync", true);
    public static final List<BooleanConfigOption> reiOptions = List.of(
            reiItems, reiGroups, reiCrafting, reiForge, reiNpcShop, reiKatUpgrade, reiNpcLocation,
            reiWiki, reiMobDrops, reiReforge, reiTooltip, reiTransfer, reiComparator, reiHideVanilla, reiRecipeSync);
    public static final BooleanConfigOption dyingtip = new BooleanConfigOption("dyingtip", false);
    public static final StringConfigOption inventoryFilterRegex = new StringConfigOption("inventoryfilterregex", "");
    public static final StringConfigOption inventoryFilterRegexList = new StringConfigOption("inventoryfilterregexlist", "[]");
    public static final BooleanConfigOption autoFish = new BooleanConfigOption("autofish", false).flagAsMacroFeature();
    public static final BooleanConfigOption autoFishAutoJump = new BooleanConfigOption("autofishautojump", true).<BooleanConfigOption>flagAsMacroFeature().setParent(autoFish);
    public static final BooleanConfigOption autoFishAutoMove = new BooleanConfigOption("autofishautomove", false).<BooleanConfigOption>flagAsMacroFeature().setParent(autoFish);
    public static final BooleanConfigOption autoFishAutoRotation = new BooleanConfigOption("autofishautorotation", true).<BooleanConfigOption>flagAsMacroFeature().setParent(autoFish);
    public static final TimeDelayOption autofishrethrowhookdelay = new TimeDelayOption("autofishrethrowhookdelay", 0).<TimeDelayOption>flagAsMacroFeature().setParent(autoFish);
    public static final BooleanConfigOption autoFishAutoExchangeAirMode = new BooleanConfigOption("autofishautoexchangeairmode", false).<BooleanConfigOption>flagAsMacroFeature().setParent(autoFish);
    public static final BooleanConfigOption autoFishAutoDiving = new BooleanConfigOption("autofishautodiving", false).<BooleanConfigOption>flagAsMacroFeature().setParent(autoFishAutoExchangeAirMode);
    public static final DoubleConfigOption autoFishAutoExchangeAirThreshold = new DoubleConfigOption("autofishautoexchangeairthreshold", 0.25).<DoubleConfigOption>flagAsMacroFeature().setParent(autoFishAutoExchangeAirMode);
    public static final BooleanConfigOption pfAllowBreak = new BooleanConfigOption("pathfinderallowbreak", false);
    public static final BooleanConfigOption pfAllowPlace = new BooleanConfigOption("pathfinderallowplace", false);
    public static final BooleanConfigOption pfStopWhenTP = new BooleanConfigOption("pathfinderstopwhentp", false);
    public static final IntConfigOption pfTimeout = new IntConfigOption("pathfindertimeout", 60000);
    public static final BooleanConfigOption pathfinderallowbreakwhengetslowmining = new BooleanConfigOption("pathfinderallowbreakwhengetslowmining", false);
    public static final BooleanConfigOption pfXRay = new BooleanConfigOption("pathfinderxray", false);
    public static final BooleanConfigOption autoDojo = new BooleanConfigOption("autodojo", false);
    public static final IntConfigOption autoDojoControlPredictDist = new IntConfigOption("autodojocontrolpredictdist", 8).setParent(autoDojo);
    public static final SelectConfigOption autoDojoMasteryShootTiming = new SelectConfigOption("autodojomasteryshoottiming", 2, List.of("0.0s", "0.1s", "0.2s", "0.3s", "0.4s", "0.5s", "0.6s", "0.7s", "0.8s", "0.9s")).setParent(autoDojo);
    public static final BooleanConfigOption necronLadderNotification = new BooleanConfigOption("necronladdernotification", true);
    public static final BooleanConfigOption dungeonf7termui = new BooleanConfigOption("dungeonf7termui", false);
    public static final SelectConfigOption dungeonf7termuibackground = new SelectConfigOption("dungeonf7termuibackground", 0, List.of("config.dungeonf7termuibackground.options.black", "config.dungeonf7termuibackground.options.blur", "config.dungeonf7termuibackground.options.off")).setParent(dungeonf7termui);
    public static final IntConfigOption dungeonf7termuibuttonsize = new IntConfigOption("dungeonf7termuibuttonsize", 24).setParent(dungeonf7termui);
    public static final BooleanConfigOption dungeonf7autoterm = new BooleanConfigOption("dungeonf7autoterm", false);
    public static final BooleanConfigOption enablexsdccommandtip = new BooleanConfigOption("enablexsdccommandtip", true);
    public static final BooleanConfigOption enableircjointip = new BooleanConfigOption("enableircjointip", true);
    public static final BooleanConfigOption enableircafktip = new BooleanConfigOption("enableircafktip", true);
    public static final BooleanConfigOption enableircmacrochecktip = new BooleanConfigOption("enableircmacrochecktip", true);
    public static final BooleanConfigOption enableircheadicon = new BooleanConfigOption("enableircheadicon", true);
    public static final SelectConfigOption fireOverlay = new SelectConfigOption("fireoverlay", 1, List.of("config.fireoverlay.options.normal", "config.fireoverlay.options.lower", "config.fireoverlay.options.remove"));
    public static final BooleanConfigOption skydiaocustomcape = new BooleanConfigOption("skydiaocustomcape", false);
    public static final BooleanConfigOption skyblockriftautodanceroom = new BooleanConfigOption("skyblockriftautodanceroom", false);
    public static final BooleanConfigOption mineshaftHelper = new BooleanConfigOption("mineshafthelper", true);
    public static final BooleanConfigOption galateashulker = new BooleanConfigOption("galateashulker", true);
    public static final TimeDelayOption dungeonf7autotermclickdelay = new TimeDelayOption("dungeonf7autotermclickdelay", 180).setParent(dungeonf7autoterm);
    public static final BooleanConfigOption rifttimegunhelper = new BooleanConfigOption("rifttimegunhelper", false);
    public static final BooleanConfigOption slayerTogether = new BooleanConfigOption("slayertogether", true);
    public static final BooleanConfigOption resurrectionItemTriggeredTitle = new BooleanConfigOption("resurrectionitemtriggeredtitle", true);
    public static final BooleanConfigOption hubratesp = new BooleanConfigOption("hubratesp", true);
    public static final BooleanConfigOption autoSprayonator = new BooleanConfigOption("fsautosprayonator", false).flagAsMacroFeature();
    public static final StringConfigOption autoKillPests = new StringConfigOption("fsautokillpests", "").flagAsMacroFeature();
    public static final BooleanConfigOption halfAutoKillPests = new BooleanConfigOption("fshalfautokillpests", false).flagAsMacroFeature();
    public static final StringConfigOption autoChangeLo = new StringConfigOption("fsautochangelo", "").flagAsMacroFeature();
    public static final BooleanConfigOption gardenTrapPrompt = new BooleanConfigOption("gardentrapprompt", true);
    public static final BooleanConfigOption gardenBonusPrompt = new BooleanConfigOption("gardenbonusprompt", true);
    public static final BooleanConfigOption gardenPestESP = new BooleanConfigOption("gardenpestesp", true);
    public static final BooleanConfigOption dianaHelper = new BooleanConfigOption("dianahelper", true);
    public static final BooleanConfigOption mythologicalMobESP = new BooleanConfigOption("mythologicalmobesp", true).setParent(dianaHelper);
    public static final BooleanConfigOption dianaSphinxAnswer = new BooleanConfigOption("dianasphinxanswer", false).setParent(dianaHelper);
    public static final BooleanConfigOption dianaRareMobShare = new BooleanConfigOption("dianararemobshare", true).setParent(dianaHelper);
    public static final TimeDelayOption dianaShareDelay = new TimeDelayOption("dianasharedelay", 0).setParent(dianaHelper);
    public static final BooleanConfigOption dianaWarpSuggestion = new BooleanConfigOption("dianawarpsuggestion", false).setParent(dianaHelper);
    public static final BooleanConfigOption dianaWarpAuto = new BooleanConfigOption("dianawarpauto", false).setParent(dianaHelper);
    public static final BooleanConfigOption dianaWarpOnShare = new BooleanConfigOption("dianawarponshare", true).setParent(dianaHelper);
    public static final BooleanConfigOption dianaWarpHub = new BooleanConfigOption("dianawarphub", true).setParent(dianaHelper);
    public static final BooleanConfigOption dianaWarpCastle = new BooleanConfigOption("dianawarpcastle", false).setParent(dianaHelper);
    public static final BooleanConfigOption dianaWarpCrypt = new BooleanConfigOption("dianawarpcrypt", false).setParent(dianaHelper);
    public static final BooleanConfigOption dianaWarpDa = new BooleanConfigOption("dianawarpda", false).setParent(dianaHelper);
    public static final BooleanConfigOption dianaWarpWizard = new BooleanConfigOption("dianawarpwizard", false).setParent(dianaHelper);
    public static final BooleanConfigOption dianaWarpStonks = new BooleanConfigOption("dianawarpstonks", true).setParent(dianaHelper);
    public static final BooleanConfigOption fsGardenMoonFlowerMode = new BooleanConfigOption("fsgardenmoonflowermode", true).flagAsMacroFeature();
    public static final BooleanConfigOption fsGardenMoonFlowerModeKeepNightFarming = new BooleanConfigOption("fsgardenmoonflowermodekeepnightfarming", true).flagAsMacroFeature();
    public static final BooleanConfigOption hotspotrender = new BooleanConfigOption("hotspotrender", true);
    public static final BooleanConfigOption dungeonAutoCloseChest = new BooleanConfigOption("dungeonautoclosechest", false);
    public static final BooleanConfigOption dungeonPuzzleHelper = new BooleanConfigOption("dungeonpuzzlehelper", true);
    public static final BooleanConfigOption lotusAtollHelper = new BooleanConfigOption("lotusatollhelper", true);
    public static final BooleanConfigOption lotusAtollAutofishKeepJump = new BooleanConfigOption("lotusatollautofishkeepjump", false).setParent(autoFish);
    public static final TimeDelayOption autofishDelayRetraction = new TimeDelayOption("autofishdelayretraction", 0).setParent(autoFish);
    public static final BooleanConfigOption fishingBigFishRender = new BooleanConfigOption("fishingbigfishrender", true);
    public static final StringConfigOption fishingBigFishTip = new StringConfigOption("fishingbigfishtip", "&e一只肥大的鱼出现了!");
    public static final BooleanConfigOption blivemodetab = new BooleanConfigOption("blivemodetab", false).setParent(blivelistener);
    public static final BooleanConfigOption blivemodeentityname = new BooleanConfigOption("blivemodeentityname", false).setParent(blivelistener);
    public static final BooleanConfigOption blivemodechat = new BooleanConfigOption("blivemodechat", false).setParent(blivelistener);
    public static final BooleanConfigOption blivemodescoreboard = new BooleanConfigOption("blivemodescoreboard", false).setParent(blivelistener);
    public static final BooleanConfigOption bliveboardcastdankumu = new BooleanConfigOption("bliveboardcastdankumu", false).setParent(blivelistener);
    public static final BooleanConfigOption blivemodehideserverid = new BooleanConfigOption("blivemodehideserverid", false).setParent(blivelistener);
    public static final BooleanConfigOption carnivalAutoFruitDigger = new BooleanConfigOption("carnivalfruitdigger", false).flagAsMacroFeature();
    public static final BooleanConfigOption keepSprint = new BooleanConfigOption("sprint", true) {
        @Override
        public void setValue(Boolean value) {
            if (!value) InputSimulator.setSprint(false);
            super.setValue(value);
        }
    };
    public static final BooleanConfigOption crystalHollowHelper = new BooleanConfigOption("crystalhollowhelper", true);
    public static final BooleanConfigOption crystalHollowScanBlue = new BooleanConfigOption("crystalhollows.scan.blue", true).setParent(crystalHollowHelper);
    public static final BooleanConfigOption crystalHollowScanPurple = new BooleanConfigOption("crystalhollows.scan.purple", true).setParent(crystalHollowHelper);
    public static final BooleanConfigOption crystalHollowScanYellow = new BooleanConfigOption("crystalhollows.scan.yellow", true).setParent(crystalHollowHelper);
    public static final BooleanConfigOption crystalHollowScanOrange = new BooleanConfigOption("crystalhollows.scan.orange", true).setParent(crystalHollowHelper);
    public static final BooleanConfigOption crystalHollowScanGreen = new BooleanConfigOption("crystalhollows.scan.green", true).setParent(crystalHollowHelper);
    public static final BooleanConfigOption crystalHollowScanGoblinKing = new BooleanConfigOption("crystalhollows.scan.goblin_king", true).setParent(crystalHollowHelper);
    public static final BooleanConfigOption crystalHollowScanDragonLair = new BooleanConfigOption("crystalhollows.scan.dragon_lair", true).setParent(crystalHollowHelper);
    public static final BooleanConfigOption crystalHollowScanWormFishSpot = new BooleanConfigOption("crystalhollows.scan.worm_fish_spot", true).setParent(crystalHollowHelper);
    public static final BooleanConfigOption crystalHollowScanCorleone = new BooleanConfigOption("crystalhollows.scan.corleone", true).setParent(crystalHollowHelper);
    public static final BooleanConfigOption crystalHollowScanFairyGrotto = new BooleanConfigOption("crystalhollows.scan.fairy_grotto", true).setParent(crystalHollowHelper);
    public static final BooleanConfigOption crystalHollowScanBear3 = new BooleanConfigOption("crystalhollows.scan.bear3", true).setParent(crystalHollowHelper);
    public static final BooleanConfigOption crystalHollowHelperDebug = new BooleanConfigOption("crystalhollowhelperdebug", false).setParent(crystalHollowHelper);
    public static final BooleanConfigOption crystalHollowDupServerTipper = new BooleanConfigOption("crystalhollowdupservertipper", true).setParent(crystalHollowHelper);
    public static final BooleanConfigOption crystalHollowMetalDetector = new BooleanConfigOption("crystalhollowmetaldetector", true).setParent(crystalHollowHelper);
    public static final BooleanConfigOption crystalHollowMapHudRender = new BooleanConfigOption("crystalhollowmaphudrender", true);
    public static final StringConfigOption mineshaftShareAnnounce = new StringConfigOption("mineshaftshareannounce", "");
    public static final BooleanConfigOption skyblockautobloodfiend = new BooleanConfigOption("skyblockautobloodfiend", false).flagAsMacroFeature();
    public static final IntConfigOption skyblockautobloodfiendlowhealth = new IntConfigOption("skyblockautobloodfiendlowhealth", 5).<IntConfigOption>setParent(skyblockautobloodfiend).flagAsMacroFeature();
    public static final BooleanConfigOption crystalHollowHelperDisableThreadLimit = new BooleanConfigOption("crystalhollowhelperdisablethreadlimit", true) {
        @Override
        public void setValue(Boolean value) {
            super.setValue(value);

            ToolList.mc.schedule(() -> Objects.requireNonNull(AbstractListener.crystalHollowHelperListener).updateThreadLimit());
        }
    }.setParent(crystalHollowHelper);
    public static final BooleanConfigOption dungeonf7InactiveTerminalRender = new BooleanConfigOption("skyblockdungeonf7inactiveterminaldisplay", true);
    public static final BooleanConfigOption genshinImpactHeatColdRender = new BooleanConfigOption("genshinimpactheatcoldrender", true);
    public static final BooleanConfigOption autoReconnect = new BooleanConfigOption("autoreconnect", true);
    public static final BooleanConfigOption afkInOtherPlace = new BooleanConfigOption("afkinotherplace", true);
    public static final DoubleConfigOption freecamFlySpeed = new DoubleConfigOption("freecamflyspeed", 1.0);
    public static final BooleanConfigOption ravengardHelper = new BooleanConfigOption("ravengardhelper", true);
    public static final StringConfigOption ravengardQueueMessage = new StringConfigOption("ravengardqueuemessage", "列车即将跃迁, 请大家坐稳扶好!");
    public static final BooleanConfigOption dungeonKeyRender = new BooleanConfigOption("dungeonkeyrender", true);
    public static final BooleanConfigOption autoReel = new BooleanConfigOption("autoreel", false);
    public static final BooleanConfigOption autoReelAutoAim = new BooleanConfigOption("autoreelautoaim", false).setParent(autoReel);
    public static final BooleanConfigOption torrhusCanyonHelper = new BooleanConfigOption("torrhuscanyonhelper", true);
    public static final BooleanConfigOption safariBoardcastHotspot = new BooleanConfigOption("safariboardcasthotspot", true);
    public static final BooleanConfigOption safariBoardcastTradeNPC = new BooleanConfigOption("safariboardcasttradenpc", true);
    public static final BooleanConfigOption safariRenderTargetESP = new BooleanConfigOption("safaritargetrenderepesp", true);
    public static final BooleanConfigOption floorDroppingRender = new BooleanConfigOption("floordroppingrender", true);
    public static final BooleanConfigOption dungeonReviveItemCDRender = new BooleanConfigOption("dungeonreviveitemcdrender", true);
    public static final BooleanConfigOption dungeonMapHudRender = new BooleanConfigOption("dungeonmaphudrender", true);
    public static final DoubleConfigOption dungeonMapHudBackgroundAlpha = new DoubleConfigOption("dungeonmaphudbackgroundalpha", 0.5).setParent(dungeonMapHudRender);
    public static final BooleanConfigOption dungeonMapHudShowName = new BooleanConfigOption("dungeonmaphudshowname", true).setParent(dungeonMapHudRender);
    public static final BooleanConfigOption dungeonMapXray = new BooleanConfigOption("dungeonmapxray", false).setParent(dungeonMapHudRender);
    public static final BooleanConfigOption dungeonScoreHud = new BooleanConfigOption("dungeonscorehud", true).setParent(dungeonMapHudRender);
    public static final BooleanConfigOption dungeonCryptsHud = new BooleanConfigOption("dungeoncryptshud", true).setParent(dungeonMapHudRender);
    public static final BooleanConfigOption dungeonDeathsHud = new BooleanConfigOption("dungeondeathshud", true).setParent(dungeonMapHudRender);
    public static final BooleanConfigOption dungeonSecretsHud = new BooleanConfigOption("dungeonsecretshud", true).setParent(dungeonMapHudRender);
    public static final SelectConfigOption dungeonSecretWaypoint = new SelectConfigOption("dungeonsecretwaypoint", 3,
            List.of("config.dungeonsecretwaypoint.options.off", "config.dungeonsecretwaypoint.options.text",
                    "config.dungeonsecretwaypoint.options.esp", "config.dungeonsecretwaypoint.options.both"));
    public static final BooleanConfigOption dungeonChestProfit = new BooleanConfigOption("dungeonchestprofit", true);
    public static final BooleanConfigOption dungeonCroesusHelper = new BooleanConfigOption("dungeoncroesushelper", true);
    public static final BooleanConfigOption dungeonDoorESP = new BooleanConfigOption("dungeondooresp", true);
    public static final BooleanConfigOption dungeonLeapMenu = new BooleanConfigOption("dungeonleapmenu", true);
    public static final IntConfigOption dungeonLeapMenuButtonSize = new IntConfigOption("dungeonleapmenubuttonsize", 50).setParent(dungeonLeapMenu);
    public static final StringConfigOption dungeonLeapSlotPriority = new StringConfigOption("dungeonleapslotpriority", "").setParent(dungeonLeapMenu);
    public static final BooleanConfigOption dungeonTipIfCleared = new BooleanConfigOption("dungeontipifcleared", false);
    public static final BooleanConfigOption dungeonTipIfAllSecretFound = new BooleanConfigOption("dungeontipifallsecretfound", false);
    public static final BooleanConfigOption isleVolcanoFinder =  new BooleanConfigOption("islevolcanofinder", true);
    public static final BooleanConfigOption isleVolcanoFinderCataOnlyMode = new BooleanConfigOption("islevolcanofindercataonlymode", true).setParent(isleVolcanoFinder);
    public static final BooleanConfigOption isleDupServerTip = new BooleanConfigOption("isledupservertip", true).setParent(isleVolcanoFinder);
    public static final BooleanConfigOption miningCommissionEntityESP = new BooleanConfigOption("miningcommissionentityesp", true);
    public static final BooleanConfigOption fsTPToPest = new BooleanConfigOption("fstopopest", true);
    public static final BooleanConfigOption itemStarCountRender = new BooleanConfigOption("itemstarcountrender", false);
    public static final List<String> COLOR_CODE_CONFIG_LIST = Arrays.stream(ChatFormatting.values()).map(cf -> cf.toString() + cf.toString().replace("§", "&")).toList();
    public static final SelectConfigOption itemStarCountRenderColor1 = new SelectConfigOption("itemstarcountrendercolor1", 14, COLOR_CODE_CONFIG_LIST).setParent(itemStarCountRender);
    public static final SelectConfigOption itemStarCountRenderColor2 = new SelectConfigOption("itemstarcountrendercolor2", 12, COLOR_CODE_CONFIG_LIST).setParent(itemStarCountRender);
    public static final BooleanConfigOption carnivalAutoShootZombie = new BooleanConfigOption("carnivalautoshootzombie", false).flagAsMacroFeature();
    public static final DoubleConfigOption carnivalAutoShootZombieOffset = new DoubleConfigOption("carnivalautoshootzombieoffset", 1.0).flagAsMacroFeature();
    public static final BooleanConfigOption endIslandDragonESPListener = new BooleanConfigOption("endislanddragonesplistener", true);
    public static final BooleanConfigOption autoPickupPhoneRing = new BooleanConfigOption("autopickupphonering", true);
    public static final BooleanConfigOption autoPlayBeachBall = new BooleanConfigOption("autoplaybeachball", false).flagAsMacroFeature();
    public static final BooleanConfigOption autoPlayBeachBallAutoStopAt40 = new BooleanConfigOption("autoplaybeachballautostopat40", false).<BooleanConfigOption>flagAsMacroFeature().setParent(autoPlayBeachBall);
    public static final BooleanConfigOption autoCarnivalAutoRestart = new BooleanConfigOption("autocarnivalautorestart", false).flagAsMacroFeature();
    public static final BooleanConfigOption bossDrawESP = new BooleanConfigOption("bossdrawesp", true);
    public static final BooleanConfigOption f7DrawWitherDragonESP = new BooleanConfigOption("f7drawwitherdragonesp", true);
    public static final BooleanConfigOption f7WitherDragonSpawnWaypoint = new BooleanConfigOption("f7witherdragonspawnwaypoint", true);
    public static final BooleanConfigOption f7DrawStormFireballTarget = new BooleanConfigOption("f7drawstormfireballtarget", true);
    public static final BooleanConfigOption f7DrawWitherDragonLightning = new BooleanConfigOption("f7drawwitherkinglightning", true);
    public static final BooleanConfigOption treeProgress = new BooleanConfigOption("treeprogress", true).addDependFeature(bossbar);
    public static final BooleanConfigOption f7ArrowAlignSolver = new BooleanConfigOption("f7arrowalignsolver", true);
    public static final BooleanConfigOption f7ArrowAlignSolverBlockWrongClicks = new BooleanConfigOption("f7arrowalignsolverblockwrongclicks", true).setParent(f7ArrowAlignSolver);
    public static final BooleanConfigOption f7SimonSaysSolver = new BooleanConfigOption("f7simonsayssolver", true);
    public static final BooleanConfigOption f7SimonSaysSolverBlockWrongClicks = new BooleanConfigOption("f7simonsayssolverblockwrongclicks", true).setParent(f7SimonSaysSolver);
    public static final BooleanConfigOption f7TerminalESPTracer = new BooleanConfigOption("f7terminalesptracer", true);
    public static final BooleanConfigOption customBossESPTracer = new BooleanConfigOption("custombossesptracer", true);
    public static final BooleanConfigOption starrailNotification = new BooleanConfigOption("starrailnotification", true);
    public static final BooleanConfigOption starrailNotificationSound = new BooleanConfigOption("starrailnotificationsound", true).setParent(starrailNotification);
    public static final BooleanConfigOption fastCommandMenuSavePageState = new BooleanConfigOption("fastcommandmenusavepagestate", false);
    public static final IntConfigOption fastCommandMenuDefaultPage = new IntConfigOption("fastcommandmenudefaultpage", 0);
    public static final IntConfigOption fastCommandMenuButtonSize = new IntConfigOption("fastcommandmenubuttonsize", 50);
    public static final StringConfigOption ircBlockPlayers = new StringConfigOption("ircblockplayers", "");
    public static final StringConfigOption customSettingEntityESP = new StringConfigOption("customsettingentityesp", "");
    public static final BooleanConfigOption f7AutoSwapEnderDragonInWitherKing = new BooleanConfigOption("f7autoswapenderdragoninwitherking", false);
    public static final BooleanConfigOption autoEvaluateFossils = new BooleanConfigOption("autoevaluatefossils", false);
    public static final BooleanConfigOption autoEvaluateFossilsAutoRestart = new BooleanConfigOption("autoevaluatefossilsautorestart", false).setParent(autoEvaluateFossils);
    public static final BooleanConfigOption pinglessMining = new BooleanConfigOption("pinglessmining", false);
    public static final BooleanConfigOption dynamicSpot = new BooleanConfigOption("dynamicspot", false);
    public static final BooleanConfigOption dynamicSpotReplaceTabList = new BooleanConfigOption("dynamicspotreplacetablist", false).setParent(dynamicSpot);
    public static final BooleanConfigOption dungeonautogfs = new BooleanConfigOption("dungeonautogfs", false);
    public static final BooleanConfigOption dungeonautogfsleap = new BooleanConfigOption("dungeonautogfsleap", false).setParent(dungeonautogfs);
    public static final BooleanConfigOption dungeonautogfstnt = new BooleanConfigOption("dungeonautogfstnt", false).setParent(dungeonautogfs);
    public static final BooleanConfigOption dungeonautogfsdecoy = new BooleanConfigOption("dungeonautogfsdecoy", false).setParent(dungeonautogfs);
    public static final BooleanConfigOption dungeonautogfsenderpearl = new BooleanConfigOption("dungeonautogfsenderpearl", false).setParent(dungeonautogfs);
    public static final ColorConfigOption dungeonf7termuichoosecolorbuttoncolor = new ColorConfigOption("dungeonf7termuichoosecolorbuttoncolor", 0x00FF00).setParent(dungeonf7termui);
    public static final ColorConfigOption dungeonf7termuistartwithbuttoncolor = new ColorConfigOption("dungeonf7termuistartwithbuttoncolor", 0x00FF00).setParent(dungeonf7termui);
    public static final ColorConfigOption dungeonf7termuionoffbuttoncolor = new ColorConfigOption("dungeonf7termuionoffbuttoncolor", new Color(255, 20, 0).getRGB()).setParent(dungeonf7termui);
    public static final IntConfigOption dungeonf7termuichangecolorbuttonlight = new IntConfigOption("dungeonf7termuichangecolorbuttonlight", 255).setParent(dungeonf7termui);
    public static final ColorConfigOption dungeonf7termuimelodyflagcolor = new ColorConfigOption("dungeonf7termuimelodyflagcolor", 0x00FF00).setParent(dungeonf7termui);
    public static final ColorConfigOption dungeonf7termuimelodybuttoncolor = new ColorConfigOption("dungeonf7termuimelodybuttoncolor", 0x00FF00).setParent(dungeonf7termui);
    public static final ColorConfigOption dungeonf7termuiclickorderfirstbuttoncolor = new ColorConfigOption("dungeonf7termuiclickorderfirstbuttoncolor", 0x00FF00).setParent(dungeonf7termui);
    public static final ColorConfigOption dungeonf7termuiclickordersecondbuttoncolor = new ColorConfigOption("dungeonf7termuiclickordersecondbuttoncolor", 0xFFFF00).setParent(dungeonf7termui);
    public static final ColorConfigOption dungeonf7termuiclickorderthirdbuttoncolor = new ColorConfigOption("dungeonf7termuiclickorderthirdbuttoncolor", 0xFF0000).setParent(dungeonf7termui);
    public static final BooleanConfigOption dungeonautoswitchbackitem = new BooleanConfigOption("dungeonautoswitchbackitem", false);
    public static final BooleanConfigOption preventShortbowDrawing = new BooleanConfigOption("preventshortbowdrawing", true);
    public static final IntConfigOption mineshaftEnterLoadout = new IntConfigOption("mineshaftenterloadout", 0);
    public static final IntConfigOption mineshaftExitLoadout = new IntConfigOption("mineshaftexitloadout", 0);
    public static final BooleanConfigOption endermanSlayerBeaconESP = new BooleanConfigOption("skyblockendermanslayerbeaconrenderer", true);
    public static final BooleanConfigOption endermanSlayerEyeESP = new BooleanConfigOption("endermanslayereyeesp", true);
    public static final BooleanConfigOption blazeSlayerFirePillarESP = new BooleanConfigOption("blazeslayerfirepillaresp", true);
    public static final BooleanConfigOption blazeSlayerShieldColorESP = new BooleanConfigOption("blazeslayershieldcoloresp", true);
    public static final BooleanConfigOption highSpeedDownload = new BooleanConfigOption("highspeeddownload", true);
    public static final BooleanConfigOption dungeonKeyNotification = new BooleanConfigOption("dungeonkeynotification", true);
    public static final BooleanConfigOption riftAutoDigMushroom = new BooleanConfigOption("riftautodigmushroom", false);
    public static final BooleanConfigOption fullBright = new BooleanConfigOption("fullbright", true);
    public static final DoubleConfigOption handOffsetX = new DoubleConfigOption("handoffsetx", 0d);
    public static final DoubleConfigOption handOffsetY = new DoubleConfigOption("handoffsety", 0d);
    public static final DoubleConfigOption handOffsetZ = new DoubleConfigOption("handoffsetz", 0d);
    public static final DoubleConfigOption handSwingPointOffsetX = new DoubleConfigOption("handswingpointoffsetx", 0d);
    public static final DoubleConfigOption handSwingPointOffsetY = new DoubleConfigOption("handswingpointoffsety", 0d);
    public static final DoubleConfigOption handSwingPointOffsetZ = new DoubleConfigOption("handswingpointoffsetz", 0d);
    public static final DoubleConfigOption handSwingSpeedMultiplier = new DoubleConfigOption("handswingspeedmultiplier", 1d);
    public static final BooleanConfigOption crystalHollowWaypoint = new BooleanConfigOption("crystalhollowwaypoint", true);
    public static final BooleanConfigOption itemRarityRender = new BooleanConfigOption("itemrarityrender", true);
    public static final BooleanConfigOption itemPriceTooltip = new BooleanConfigOption("itempricetooltip", true);
    public static final BooleanConfigOption itemMuseumDonateStateTooltip = new BooleanConfigOption("itemmuseumdonatestatetooltip", true);
    public static final BooleanConfigOption accessoryTooltip = new BooleanConfigOption("accessorytooltip", true);
    public static final BooleanConfigOption enchantTooltip = new BooleanConfigOption("enchanttooltip", true);
    public static final BooleanConfigOption enchantTooltipRainbow = new BooleanConfigOption("enchanttooltiprainbow", true).setParent(enchantTooltip);
    public static final BooleanConfigOption enchantTooltipShowMissing = new BooleanConfigOption("enchanttooltipshowmissing", true).setParent(enchantTooltip);
    public static final ColorConfigOption enchantTooltipGreatColor = new ColorConfigOption("enchanttooltipgreatcolor", 0xFFAA00).setParent(enchantTooltip);
    public static final ColorConfigOption enchantTooltipGoodColor = new ColorConfigOption("enchanttooltipgoodcolor", 0x5555FF).setParent(enchantTooltip);
    public static final ColorConfigOption enchantTooltipPoorColor = new ColorConfigOption("enchanttooltippoorcolor", 0xAAAAAA).setParent(enchantTooltip);
    public static final BooleanConfigOption dungeonItemInfoTooltip = new BooleanConfigOption("dungeoniteminfotooltip", true);
    public static final BooleanConfigOption dungeonItemQualityTooltip = new BooleanConfigOption("dungeonitemqualitytooltip", true).setParent(dungeonItemInfoTooltip);
    public static final BooleanConfigOption dungeonItemFloorTooltip = new BooleanConfigOption("dungeonitemfloortooltip", true).setParent(dungeonItemInfoTooltip);
    public static final BooleanConfigOption deployableHUD = new BooleanConfigOption("deployablehud", true);
    public static final BooleanConfigOption statusBars = new BooleanConfigOption("statusbars", true);
    public static final BooleanConfigOption quickNav = new BooleanConfigOption("quicknav", true);
    public static final BooleanConfigOption equipmentDisplay = new BooleanConfigOption("equipmentdisplay", true);
    public static final BooleanConfigOption gardenPlots = new BooleanConfigOption("gardenplots", true);
    public static final BooleanConfigOption gardenPlotsCloseScreen = new BooleanConfigOption("gardenplotsclosescreen", true);
    public static final BooleanConfigOption auctionBazaarSearch = new BooleanConfigOption("auctionbazaarsearch", true);
    public static final BooleanConfigOption signNumberInput = new BooleanConfigOption("signnumberinput", true);
    public static final BooleanConfigOption statusBarsShowHealthMax = new BooleanConfigOption("statusbarsshowhealthmax", true).setParent(statusBars);
    public static final BooleanConfigOption statusBarsShowManaMax = new BooleanConfigOption("statusbarsshowmanamax", true).setParent(statusBars);
    private static final List<String> STATUS_BAR_ICON_OPTIONS = List.of(
            "config.statusbaricon.options.off",
            "config.statusbaricon.options.left",
            "config.statusbaricon.options.right");
    public static final SelectConfigOption statusBarHealthIcon = new SelectConfigOption("statusbarhealthicon", 1, STATUS_BAR_ICON_OPTIONS).setParent(statusBars);
    public static final SelectConfigOption statusBarManaIcon = new SelectConfigOption("statusbarmanaicon", 2, STATUS_BAR_ICON_OPTIONS).setParent(statusBars);
    public static final SelectConfigOption statusBarDefenseIcon = new SelectConfigOption("statusbardefenseicon", 1, STATUS_BAR_ICON_OPTIONS).setParent(statusBars);
    public static final SelectConfigOption statusBarExperienceIcon = new SelectConfigOption("statusbarexperienceicon", 1, STATUS_BAR_ICON_OPTIONS).setParent(statusBars);
    public static final SelectConfigOption statusBarSpeedIcon = new SelectConfigOption("statusbarspeedicon", 1, STATUS_BAR_ICON_OPTIONS).setParent(statusBars);
    public static final SelectConfigOption statusBarAirIcon = new SelectConfigOption("statusbarairicon", 1, STATUS_BAR_ICON_OPTIONS).setParent(statusBars);
    public static final SelectConfigOption statusBarVitalityIcon = new SelectConfigOption("statusbarvitalityicon", 1, STATUS_BAR_ICON_OPTIONS).setParent(statusBars);
    public static final BooleanConfigOption quiverHUD = new BooleanConfigOption("quiverhud", true);
    public static final BooleanConfigOption quiverHUDShowIcon = new BooleanConfigOption("quiverhudshowicon", true).setParent(quiverHUD);
    private static final List<String> QUIVER_WHEN_OPTIONS = List.of(
            "config.quiverhudwhen.options.always",
            "config.quiverhudwhen.options.bowinventory",
            "config.quiverhudwhen.options.bowhand");
    public static final SelectConfigOption quiverHUDWhen = new SelectConfigOption("quiverhudwhen", 2, QUIVER_WHEN_OPTIONS).setParent(quiverHUD);
    public static final BooleanConfigOption deployableExpiredTitle = new BooleanConfigOption("deployableexpiredtitle", true);
    public static final BooleanConfigOption pickaxeAbilityHUD = new BooleanConfigOption("pickaxeabilityhud", false);
    public static final BooleanConfigOption miningTabHUD = new BooleanConfigOption("miningtabhud", false);
    public static final BooleanConfigOption miningAbilitiesAvaliableTitle = new BooleanConfigOption("miningabilitiesavaliabletitle", true);
    public static final BooleanConfigOption enchantTableSuperPairHelper = new BooleanConfigOption("enchanttablesuperpairhelper", true);
    public static final BooleanConfigOption enchantedBookPreview = new BooleanConfigOption("enchantedbookpreview", true);
    public static final BooleanConfigOption noHurtcam = new BooleanConfigOption("nohurtcam", false);
    public static final BooleanConfigOption slayerBossESP = new BooleanConfigOption("slayerbossesp", true);
    public static final BooleanConfigOption blockOverlay = new BooleanConfigOption("blockoverlay", false);
    public static final ColorConfigOption blockOverlayColor = new ColorConfigOption("blockoverlaycolor", 0xFFFFFFFF).setParent(blockOverlay);
    public static final BooleanConfigOption blockOverlayRainbowMode = new BooleanConfigOption("blockoverlayrainbowmode", false).setParent(blockOverlay);
    public static final DoubleConfigOption blockOverlayRainbowModeSpeed = new DoubleConfigOption("blockoverlayrainbowmodespeed", 1d).setParent(blockOverlay);
    public static final BooleanConfigOption blockOverlayAllowInAdvantureMode = new BooleanConfigOption("blockoverlayallowinadvanturemode", false).setParent(blockOverlay);
    public static final DoubleConfigOption blockOverlayAlpha = new DoubleConfigOption("blockoverlayalpha", 0.33).setParent(blockOverlay);
    public static final ColorConfigOption etherwarpCanWarpPreviewColor = new ColorConfigOption("etherwarpcanwarppreviewcolor", 0x00FF00);
    public static final ColorConfigOption etherwarpCannotWarpPreviewColor = new ColorConfigOption("etherwarpcannotwarppreviewcolor", 0xFF0000);
    public static final DoubleConfigOption etherwarpCanWarpPreviewColorAlpha = new DoubleConfigOption("etherwarpcanwarppreviewcoloralpha", 1d);
    public static final DoubleConfigOption etherwarpCannotWarpPreviewColorAlpha = new DoubleConfigOption("etherwarpcannotwarppreviewcoloralpha", 1d);
    public static final BooleanConfigOption f7MaxorCrystalESP = new BooleanConfigOption("f7maxorcrystalesp", true);
    public static final BooleanConfigOption petLevelRender = new BooleanConfigOption("petlevelrender", true);
    public static final BooleanConfigOption wolfSlayerSolver = new BooleanConfigOption("wolfslayersolver", true);
    public static final BooleanConfigOption preventMoveAfterDeath = new BooleanConfigOption("preventmoveafterdeath", false);
    public static final BooleanConfigOption crystalHollowJungleTempleClipWaypoint = new BooleanConfigOption("crystalhollowjungletempleclipwaypoint", true);
    public static final BooleanConfigOption dungeonUseReadyScreen = new BooleanConfigOption("dungeonusereadyscreen", false);
    public static final BooleanConfigOption kuudraUseReadyScreen = new BooleanConfigOption("kuudrausereadyscreen", false);
    public static final BooleanConfigOption partyWarpUseReadyScreen = new BooleanConfigOption("partywarpusereadyscreen", false);
    public static final BooleanConfigOption autoFishAutoFlay = new BooleanConfigOption("autofishautoflay", false).<BooleanConfigOption>flagAsMacroFeature().setParent(autoFish);
    public static final IntConfigOption autoFishAutoFlayMinUse = new IntConfigOption("autofishautoflayminuse", 1).<IntConfigOption>flagAsMacroFeature().setParent(autoFishAutoFlay);
    public static final IntConfigOption autoFishAutoFlayMaxUse = new IntConfigOption("autofishautoflaymaxuse", 1).<IntConfigOption>flagAsMacroFeature().setParent(autoFishAutoFlay);
    public static final BooleanConfigOption autoFishAutoFlayTimingMode = new BooleanConfigOption("autofishautoflaytimingmode", false).<BooleanConfigOption>flagAsMacroFeature().setParent(autoFishAutoFlay);
    public static final BooleanConfigOption autoFishAutoFlayTimingCatch = new BooleanConfigOption("autofishautoflaytimingcatch", false).<BooleanConfigOption>flagAsMacroFeature().setParent(autoFishAutoFlayTimingMode);
    public static final IntConfigOption autoFishAutoFlayTimingCatchMinTime = new IntConfigOption("autofishautoflaytimingcatchmintime", 10).<IntConfigOption>flagAsMacroFeature().setParent(autoFishAutoFlayTimingCatch);
    public static final IntConfigOption autoFishAutoFlayTimingCatchMaxTime = new IntConfigOption("autofishautoflaytimingcatchmaxtime", 10).<IntConfigOption>flagAsMacroFeature().setParent(autoFishAutoFlayTimingCatch);
    public static final BooleanConfigOption autoFishAutoFlayTimingUseIfBigFishNearby = new BooleanConfigOption("autofishautoflaytiminguseifbigfishnearby", false).<BooleanConfigOption>flagAsMacroFeature().setParent(autoFishAutoFlayTimingCatch);
    public static final BooleanConfigOption autoFishAutoFlayTimingDisableInParty = new BooleanConfigOption("autofishautoflaytimingdisableinparty", false).<BooleanConfigOption>flagAsMacroFeature().setParent(autoFishAutoFlayTimingMode);
    public static final BooleanConfigOption autoFishAutoFlayTimingDisableInPartyIfBigFishNearby = new BooleanConfigOption("autofishautoflaytimingdisableinpartyifbigfishnearby", false).<BooleanConfigOption>flagAsMacroFeature().setParent(autoFishAutoFlayTimingDisableInParty);
    public static final BooleanConfigOption autoFishAutoFlayTimingAlwaysEnableInIsle = new BooleanConfigOption("autofishautoflaytimingalwaysenableinisle", false).<BooleanConfigOption>flagAsMacroFeature().setParent(autoFishAutoFlayTimingMode);
    public static final BooleanConfigOption antiWormFishingBomber = new BooleanConfigOption("antiwormfishingbomber", false);
    public static final BooleanConfigOption customDamageEffect = new BooleanConfigOption("customdamageeffect", false);
    public static final BooleanConfigOption customDamageEffectCompact = new BooleanConfigOption("customdamageeffectcompact", false).setParent(customDamageEffect);
    public static final BooleanConfigOption customDamageEffectCompactAll = new BooleanConfigOption("customdamageeffectcompactall", false).setParent(customDamageEffect);
    public static final BooleanConfigOption customDamageEffectDontPopText = new BooleanConfigOption("customdamageeffectdontpoptext", false).setParent(customDamageEffect);
    public static final IntConfigOption customDamageEffectCount = new IntConfigOption("customdamageeffectcount", 100).setParent(customDamageEffect);
    public static final BooleanConfigOption isleRescueMissionTracker = new BooleanConfigOption("islerescuemissiontracker", true);
    public static final BooleanConfigOption dungeonf7DeviceI4Solver = new BooleanConfigOption("dungeonf7devicei4solver", true);
    public static final BooleanConfigOption kuudraautogfs = new BooleanConfigOption("kuudraautogfs", false);
    public static final BooleanConfigOption kuudraautogfsenderpearl = new BooleanConfigOption("kuudraautogfsenderpearl", false).setParent(kuudraautogfs);
    public static final BooleanConfigOption kuudraSupplyESP = new BooleanConfigOption("kuudraupplyesp", true);

    // public static final BooleanConfigOption dungeonf7msgbot = new BooleanConfigOption("dungeonf7msgbot", true);
    public static final StringConfigOption dungeonf7msgbotsimonsaysstart = new StringConfigOption("dungeonf7msgbotsimonsaysstart", "Simon Says开始咯!");
    public static final StringConfigOption dungeonf7msgbotsimonsays1 = new StringConfigOption("dungeonf7msgbotsimonsays1", "Simon Says已完成 1/4...");
    public static final StringConfigOption dungeonf7msgbotsimonsays2 = new StringConfigOption("dungeonf7msgbotsimonsays2", "Simon Says已完成 2/4...");
    public static final StringConfigOption dungeonf7msgbotsimonsays3 = new StringConfigOption("dungeonf7msgbotsimonsays3", "Simon Says已完成 3/4...");
    public static final StringConfigOption dungeonf7msgbotsimonsays4 = new StringConfigOption("dungeonf7msgbotsimonsays4", "Simon Says已完成 4/4...");
    public static final StringConfigOption dungeonf7msgbotsimonsays5 = new StringConfigOption("dungeonf7msgbotsimonsays5", "");
    public static final StringConfigOption dungeonf7msgbotmelodystart = new StringConfigOption("dungeonf7msgbotmelodystart", "Melody终端开始咯!");
    public static final StringConfigOption dungeonf7msgbotmelody1 = new StringConfigOption("dungeonf7msgbotmelody1", "Melody终端已完成 1/3...");
    public static final StringConfigOption dungeonf7msgbotmelody2 = new StringConfigOption("dungeonf7msgbotmelody2", "Melody终端已完成 2/3...");
    public static final StringConfigOption dungeonf7msgbotmelody3 = new StringConfigOption("dungeonf7msgbotmelody3", "Melody终端已完成 3/3...");
    public static final StringConfigOption dungeonf7msgbotmelody4 = new StringConfigOption("dungeonf7msgbotmelody4", "");
    public static final StringConfigOption dungeonf7msgbotcoretunnel = new StringConfigOption("dungeonf7msgbotcoretunnel", "已进入Goldor核心隧道!");
    public static final StringConfigOption dungeonBonzoTriggered = new StringConfigOption("dungeonbonzotriggered", "复活甲爆炸了。(Bonzo)");
    public static final StringConfigOption dungeonSpiritMaskTriggered = new StringConfigOption("dungeonspiritmasktriggered", "复活甲爆炸了。(Spirit)");
    public static final StringConfigOption dungeonPhoenixTriggered = new StringConfigOption("dungeonphoenixtriggered", "复活甲爆炸了。(Phoenix)");
    public static final StringConfigOption dungeonBloodRoomTime = new StringConfigOption("dungeonbloodroomtime", "本次使用了[time]s肘击到血房! 咕咕嘎嘎!");
    public static final StringConfigOption dungeonDrinkPotion = new StringConfigOption("dungeondrinkpotion", "能量饮料真好喝! 我为Dungeon Potion代言!");
    public static final StringConfigOption dungeonTrashTPS = new StringConfigOption("dungeontrashtps", "太强了喵, 我们服务器有很高的[tps] TPS喵!");
    public static final StringConfigOption dungeonf7msgbotssleap = new StringConfigOption("dungeonf7msgbotssleap", "已安全到达Simon Says处, 准许Leap!");
    public static final StringConfigOption dungeonMissingPlayer = new StringConfigOption("dungeonmissingplayer", "玩家[players]未进入服务器!");
    public static final StringConfigOption dungeonCryptsEnough = new StringConfigOption("dungeoncryptsenough", "已获取足够的Crypts!");
    public static final StringConfigOption dungeonf7Stage3EnterArea2 = new StringConfigOption("dungeonf7stage3enterarea2", "已进入第二位面。");
    public static final StringConfigOption dungeonf7Stage3EnterArea3 = new StringConfigOption("dungeonf7stage3enterarea3", "已进入第三位面。");
    public static final StringConfigOption dungeonf7Stage3EnterArea4 = new StringConfigOption("dungeonf7stage3enterarea4", "已进入第四位面。");
    public static final StringConfigOption dungeonUseRagnarock3s = new StringConfigOption("dungeonuseragnarock3s", "大狗大狗大狗...");
    public static final StringConfigOption dungeonUseRagnarock2s = new StringConfigOption("dungeonuseragnarock2s", "");
    public static final StringConfigOption dungeonUseRagnarock1s = new StringConfigOption("dungeonuseragnarock1s", "");
    public static final StringConfigOption dungeonUseRagnarock = new StringConfigOption("dungeonuseragnarock", "叫！！！(+[strength]\uE00D)");
    public static final StringConfigOption dungeonUseRagnarockCancelled = new StringConfigOption("dungeonuseragnarockcancelled", "大狗叫不出来了。");
    public static final StringConfigOption dungeonUseRagnarockRecieveDamage = new StringConfigOption("dungeonuseragnarockrecievedamage", "大狗受到伤害没叫出来。");
    public static final StringConfigOption dungeonScore270Msg = new StringConfigOption("dungeonscore270msg", "270 Score");
    public static final StringConfigOption dungeonScore300Msg = new StringConfigOption("dungeonscore300msg", "300 Score");
    public static final StringConfigOption dungeonLeapMsg = new StringConfigOption("dungeonleapmsg", "Leaped to [player]!");

    public static final StringConfigOption hudOffsetAndScale = new StringConfigOption("hudoffsetandscale", "{}");

    public static final StringConfigOption[] dungeonf7msgbotsimonsays = {
            dungeonf7msgbotsimonsays1,
            dungeonf7msgbotsimonsays2,
            dungeonf7msgbotsimonsays3,
            dungeonf7msgbotsimonsays4,
            dungeonf7msgbotsimonsays5
    };
    public static final StringConfigOption[] dungeonf7msgbotmelody = {
            dungeonf7msgbotmelody1,
            dungeonf7msgbotmelody2,
            dungeonf7msgbotmelody3,
            dungeonf7msgbotmelody4
    };
    public static final DoubleConfigOption[] handOptions = {
            handOffsetX,
            handOffsetY,
            handOffsetZ,
            handSwingPointOffsetX,
            handSwingPointOffsetY,
            handSwingPointOffsetZ,
            handSwingSpeedMultiplier
    };

    public static final BooleanConfigOption macroReplay = new BooleanConfigOption("macroreplay", true);
    public static final BooleanConfigOption macroReplaySelfCleaning = new BooleanConfigOption("macroreplayselfcleaning", true).setParent(macroReplay);

    public static final BooleanConfigOption chatbutton = new BooleanConfigOption("chatbutton", false).setRequiredMod(new ConfigOption.ModDepends("chatpatches", "alpha.8", "https://modrinth.com/mod/chatpatches"));

    public static final StringConfigOption hypixelhelpermusicfolder = new StringConfigOption("hypixelhelpermusicfolder", "");
    public static final BooleanConfigOption musicplayer = new BooleanConfigOption("musicplayer", false);
    public static final SelectConfigOption musicplayermode = new SelectConfigOption("musicplayermode", 0, List.of("顺序播放", "有序随机", "无序随机", "while(true)"));
    public static final IntConfigOption musiclastmusic = new IntConfigOption("musiclastmusic", 0);
    public static final IntConfigOption xsdmusicvolume = new IntConfigOption("xsdmusicvolume", 100);
    public static final BooleanConfigOption enablemusicplayersoundeffect = new BooleanConfigOption("enablemusicplayersoundeffect", false);

    public static final BooleanConfigOption autoHypeTrain = new BooleanConfigOption("autolobbytrain", true);
    public static final BooleanConfigOption autoHypeTrainManbaOut = new BooleanConfigOption("autolobbytrainplaysoundaftercrash", true).setParent(autoHypeTrain);

    public static final Function<String, Runnable> openChat = (msg) -> () -> ToolList.mc.setScreenAndShow(new ChatScreen(msg, false, true));
    public static final Runnable openControl = () -> ToolList.mc.setScreenAndShow(new KeyBindsScreen(ToolList.mc.gui.screen(), ToolList.mc.options));

    public static final ActionConfigOption openFsCommandAction = new ActionConfigOption("openfscommandaction", openChat.apply("/skydiaofs"));
    public static final ActionConfigOption openFreelookAndFreecamAction = new ActionConfigOption("openfreelookandfreecamaction", openControl);
    public static final ActionConfigOption openAutoClickAction = new ActionConfigOption("openautoclickaction", openChat.apply("/skydiao autoclick"));
    public static final ActionConfigOption openAllAutoClickKeybindAction = new ActionConfigOption("openallautoclickkeybindaction", openControl);
    public static final ActionConfigOption openFsKeyBind = new ActionConfigOption("openfskeybind", openControl);
    public static final ActionConfigOption openClearStashCommand = new ActionConfigOption("openclearstashcommand", openChat.apply("/skydiao fastclearminingstash"));
    public static final ActionConfigOption openHud = new ActionConfigOption("openhud", () -> ToolList.mc.setScreenAndShow(new HudConfigScreen(ToolList.mc.gui.screen())));
    public static final ActionConfigOption openQuickNavConfig = new ActionConfigOption("openquicknavconfig",
            () -> ToolList.mc.setScreenAndShow(new QuickNavConfigScreen(ToolList.mc.gui.screen())));
    public static final ActionConfigOption openfastcommandmenukeybinds = new ActionConfigOption("openfastcommandmenukeybinds", openControl);

    public static final BooleanConfigOption iAutoObsidian = new BooleanConfigOption("iautoobsidian", false) {
        @Override
        public void setValue(Boolean value) {
            if(value) ToolList.printChatMessage(Component.literal("§a[小沙雕] §e注意: 此功能非小沙雕编写, 未确定安全性, 请谨慎使用."));
            super.setValue(value);
        }
    }.flagAsMacroFeature();
    public static final BooleanConfigOption iAutoObsidianWR = new BooleanConfigOption("iautoobsidianwithretry", false) {
        @Override
        public void setValue(Boolean value) {
            if(value) ToolList.printChatMessage(Component.literal("§a[小沙雕] §e注意: 此功能非小沙雕编写, 未确定安全性, 请谨慎使用."));
            super.setValue(value);
        }
    }.flagAsMacroFeature();

    public static final ActionConfigOption obsidianPositionHelper = new ActionConfigOption("obsidianpositionhelper", openChat.apply("/apd recpos help")).flagAsMacroFeature();
    public static final StringGetterSelectConfigOption autoObsidianPositionsFile = new StringGetterSelectConfigOption("autoobsidianpositionsfile","", RecordPos::getPListFileNames).flagAsMacroFeature();
    public static final IntConfigOption drillSlot = new IntConfigOption("drillslot", 7).flagAsMacroFeature();
    public static final IntConfigOption lanternSlot = new IntConfigOption("lanternslot", 6).flagAsMacroFeature();
    public static final IntConfigOption obsidianPlayerCheckRange = new IntConfigOption("obsidianplayercheckrange", 15).flagAsMacroFeature();
    public static final BooleanConfigOption obsidianPlayerCheck = new BooleanConfigOption("obsidianplayercheck", true).flagAsMacroFeature();
    public static final BooleanConfigOption obsidianTheEndCheck = new BooleanConfigOption("obsidiantheendcheck", true).flagAsMacroFeature();
    public static final IntConfigOption obsidianCycleTicks = new IntConfigOption("obsidiancycleticks", 9).flagAsMacroFeature();

    public static final BooleanConfigOption autoUseHealingWand = new BooleanConfigOption("autousehealingwand", false);
    public static final IntConfigOption autoUseHealingWandHealthThreshold = new IntConfigOption("autousehealingwandhealththreshold", 80).setParent(autoUseHealingWand);

    public static final List<Map.Entry<String, List<ConfigOption<?>>>> categories = List.of(
            Map.entry("basic", List.of(language, cooltitle, customTitleText)),
            Map.entry("IRC设置", List.of(enablexsdccommandtip, enableircjointip, enableircafktip, enableircmacrochecktip, enableircheadicon)),
            Map.entry("工具类", List.of(inventoryFilter, chocolateFactoryShortcut, itemStarCountRender,

                    itemStarCountRenderColor1, itemStarCountRenderColor2,
                    openfastcommandmenukeybinds, chatbutton, skydiaocustomcape, auctionBazaarSearch, signNumberInput,
                    blivelistener, blivelistenercode, blivemodetab, blivemodeentityname,
                    blivemodechat, blivemodescoreboard, blivemodehideserverid, bliveboardcastdankumu,
                    keepSprint, autoReconnect, afkInOtherPlace,
                    freecamFlySpeed, openFreelookAndFreecamAction,
                    preventShortbowDrawing, deployableHUD, deployableExpiredTitle,
                    highSpeedDownload, openAutoClickAction,
                    openAllAutoClickKeybindAction, openClearStashCommand,
                    enchantTableSuperPairHelper, enchantedBookPreview, petLevelRender,
                    etherwarpCanWarpPreviewColor, etherwarpCannotWarpPreviewColor, rareDropDetector, etherwarpCanWarpPreviewColorAlpha, etherwarpCannotWarpPreviewColorAlpha,

                    preventMoveAfterDeath, restoreScreenCursor,

                    dungeonUseReadyScreen, kuudraUseReadyScreen, partyWarpUseReadyScreen
            )),
            Map.entry("寻路系统", List.of(pfAllowBreak, pfAllowPlace, pfStopWhenTP, pfTimeout, pathfinderallowbreakwhengetslowmining, pfXRay)),
            Map.entry("自动类", List.of(macroReplay, macroReplaySelfCleaning, autoEnchantTableGame, autoHarp,
                    autoFish, autoFishAutoJump, autoFishAutoMove, autoFishAutoRotation, lotusAtollAutofishKeepJump, autofishrethrowhookdelay, autofishDelayRetraction, autoFishAutoExchangeAirMode, autoFishAutoExchangeAirThreshold, autoFishAutoDiving,
                    autoFishAutoFlay, autoFishAutoFlayMinUse, autoFishAutoFlayMaxUse, autoFishAutoFlayTimingMode, autoFishAutoFlayTimingCatch, autoFishAutoFlayTimingCatchMinTime, autoFishAutoFlayTimingDisableInParty, autoFishAutoFlayTimingDisableInPartyIfBigFishNearby, autoFishAutoFlayTimingAlwaysEnableInIsle,
                    autoDojo, autoDojoControlPredictDist, autoDojoMasteryShootTiming,
                    skyblockriftautodanceroom, autoCarnivalAutoRestart, carnivalAutoFruitDigger, carnivalAutoShootZombie, carnivalAutoShootZombieOffset,
                    skyblockautobloodfiend, skyblockautobloodfiendlowhealth,
                    iAutoObsidian, iAutoObsidianWR, obsidianPositionHelper, autoObsidianPositionsFile, drillSlot, lanternSlot, obsidianPlayerCheckRange, obsidianPlayerCheck, obsidianTheEndCheck, obsidianCycleTicks,
                    autoPickupPhoneRing, autoPlayBeachBall, autoPlayBeachBallAutoStopAt40, autoEvaluateFossils, autoEvaluateFossilsAutoRestart)),
            Map.entry("mining", List.of(mineshaftHelper, mineshaftSharing, mineshaftShareCorpseInChat, corpseProfitTracker, mineshaftShareAnnounce,
                    skyblockSafeIsland, mineshaftEnterLoadout, mineshaftExitLoadout,
                    crystalHollowHelper, crystalHollowScanBlue, crystalHollowScanPurple,
                    crystalHollowScanYellow, crystalHollowScanOrange, crystalHollowScanGreen,
                    crystalHollowScanGoblinKing, crystalHollowScanDragonLair, crystalHollowScanWormFishSpot,
                    crystalHollowScanCorleone, crystalHollowScanFairyGrotto, crystalHollowScanBear3,
                    crystalHollowHelperDebug, crystalHollowDupServerTipper, crystalHollowHelperDisableThreadLimit,
                    crystalHollowWaypoint, crystalHollowMapHudRender, crystalHollowMetalDetector, crystalHollowJungleTempleClipWaypoint, antiWormFishingBomber,
                    genshinImpactHeatColdRender, miningCommissionEntityESP, autoEvaluateFossils,
                    autoEvaluateFossilsAutoRestart, pinglessMining, miningAbilitiesAvaliableTitle, miningTabHUD, pickaxeAbilityHUD)),
            Map.entry("combat", List.of(
                    slayerTogether, autoUseHealingWand, autoUseHealingWandHealthThreshold,
                    isleVolcanoFinder, isleVolcanoFinderCataOnlyMode, isleDupServerTip,
                    endIslandDragonESPListener, endermanSlayerBeaconESP, endermanSlayerEyeESP,
                    blazeSlayerFirePillarESP, blazeSlayerShieldColorESP, slayerBossESP, wolfSlayerSolver, isleRescueMissionTracker
            )),
            Map.entry("foraging", List.of(galateashulker, treeProgress, autoReel, autoReelAutoAim, torrhusCanyonHelper, safariBoardcastHotspot, safariBoardcastTradeNPC, safariRenderTargetESP, floorDroppingRender)),
            Map.entry("farming", List.of(openFsCommandAction, openFsKeyBind, hubratesp, gardenPestESP, autoSprayonator, autoChangeLo, halfAutoKillPests, gardenTrapPrompt, gardenBonusPrompt, fsGardenMoonFlowerMode, fsGardenMoonFlowerModeKeepNightFarming, fsTPToPest, gardenPlots, gardenPlotsCloseScreen)),
            Map.entry("diana", List.of(dianaHelper, mythologicalMobESP, dianaSphinxAnswer, dianaRareMobShare, dianaShareDelay, dianaWarpSuggestion, dianaWarpAuto, dianaWarpOnShare,
                    dianaWarpHub, dianaWarpCastle, dianaWarpCrypt, dianaWarpDa, dianaWarpWizard, dianaWarpStonks)),
            Map.entry("fishing", List.of(hotspotrender, autogg, lotusAtollHelper, fishingBigFishRender, fishingBigFishTip)),
            Map.entry("dungeon", List.of(dungeonRenderDangerousEnemy, dungeonKeyRender, dungeonKeyNotification, dungeonRenderTraps, necronLadderNotification,

                    dungeonf7autoterm, dungeonf7autotermclickdelay,

                    dungeonf7termui, dungeonf7termuibackground, dungeonf7termuibuttonsize,
                    dungeonf7termuichoosecolorbuttoncolor, dungeonf7termuistartwithbuttoncolor,
                    dungeonf7termuionoffbuttoncolor, dungeonf7termuichangecolorbuttonlight,
                    dungeonf7termuimelodyflagcolor, dungeonf7termuimelodybuttoncolor,
                    dungeonf7termuiclickorderfirstbuttoncolor, dungeonf7termuiclickordersecondbuttoncolor,
                    dungeonf7termuiclickorderthirdbuttoncolor,

                    dungeonautogfs, dungeonautogfsleap, dungeonautogfstnt, dungeonautogfsdecoy, dungeonautogfsenderpearl,

                    dungeonautoswitchbackitem, resurrectionItemTriggeredTitle,
                    dungeonItemInfoTooltip, dungeonItemQualityTooltip, dungeonItemFloorTooltip,
                    dungeonAutoCloseChest, dungeonPuzzleHelper, dungeonf7InactiveTerminalRender,
                    f7TerminalESPTracer, f7ArrowAlignSolver, f7ArrowAlignSolverBlockWrongClicks, dungeonf7DeviceI4Solver,
                    f7SimonSaysSolver, f7SimonSaysSolverBlockWrongClicks, dungeonReviveItemCDRender,
                    dungeonMapHudRender, dungeonMapHudBackgroundAlpha, dungeonMapHudShowName, dungeonMapXray,
                    dungeonTipIfCleared, dungeonTipIfAllSecretFound, dungeonScoreHud, dungeonCryptsHud,
                    dungeonDeathsHud, dungeonSecretsHud, dungeonSecretWaypoint, dungeonChestProfit, dungeonCroesusHelper, dungeonDoorESP, dungeonLeapMenu, dungeonLeapMenuButtonSize, dungeonLeapSlotPriority,
                    f7DrawWitherDragonESP, f7WitherDragonSpawnWaypoint, f7MaxorCrystalESP, f7DrawStormFireballTarget, f7DrawWitherDragonLightning, f7AutoSwapEnderDragonInWitherKing,

                    dungeonf7msgbotsimonsaysstart, dungeonf7msgbotsimonsays1, dungeonf7msgbotsimonsays2, dungeonf7msgbotsimonsays3,
                    dungeonf7msgbotsimonsays4, dungeonf7msgbotmelodystart, dungeonf7msgbotmelody1,
                    dungeonf7msgbotmelody2, dungeonf7msgbotmelody3, dungeonf7msgbotcoretunnel,
                    dungeonBonzoTriggered, dungeonPhoenixTriggered, dungeonSpiritMaskTriggered,
                    dungeonDrinkPotion, dungeonBloodRoomTime, dungeonTrashTPS,
                    dungeonf7msgbotssleap, dungeonMissingPlayer, dungeonCryptsEnough,
                    dungeonf7Stage3EnterArea2, dungeonf7Stage3EnterArea3, dungeonf7Stage3EnterArea4,
                    dungeonUseRagnarock3s, dungeonUseRagnarock2s, dungeonUseRagnarock1s,
                    dungeonUseRagnarock, dungeonUseRagnarockCancelled, dungeonUseRagnarockRecieveDamage,
                    dungeonScore270Msg, dungeonScore300Msg, dungeonLeapMsg
            )),
            Map.entry("Kuudra", List.of(kuudraautogfs, kuudraautogfsenderpearl, kuudraSupplyESP)),
            Map.entry("rift", List.of(rifttimegunhelper, riftAutoDigMushroom)),
            Map.entry("界面类", List.of(openHud, bossbar, bossbarShowHealth, bossbarAddTargetEntity, bossbarDisplayLimit, bossDrawESP, customBossESPTracer,

                    starrailNotification, starrailNotificationSound,
                    dyingtip, noblind, fullBright, nosuffoverlay,
                    fireOverlay, lyricColor1, lyricColor2,
                    dynamicSpot, dynamicSpotReplaceTabList,
                    handOffsetX, handOffsetY, handOffsetZ,
                    handSwingPointOffsetX, handSwingPointOffsetY, handSwingPointOffsetZ,
                    handSwingSpeedMultiplier,
                    itemRarityRender, itemPriceTooltip, itemMuseumDonateStateTooltip, accessoryTooltip, noHurtcam,
                    enchantTooltip, enchantTooltipRainbow, enchantTooltipShowMissing,
                    enchantTooltipGreatColor, enchantTooltipGoodColor, enchantTooltipPoorColor,
                    quickNav, openQuickNavConfig, equipmentDisplay,
                    betterStorage, customDamageEffect, customDamageEffectCompact, customDamageEffectCompactAll, customDamageEffectDontPopText, customDamageEffectCount,
                    statusBars, statusBarsShowHealthMax, statusBarsShowManaMax,
                    statusBarHealthIcon, statusBarManaIcon, statusBarDefenseIcon,
                    statusBarExperienceIcon, statusBarSpeedIcon, statusBarAirIcon, statusBarVitalityIcon,
                    quiverHUD, quiverHUDShowIcon, quiverHUDWhen,
                    blockOverlay, blockOverlayColor, blockOverlayRainbowMode, blockOverlayRainbowModeSpeed, blockOverlayAllowInAdvantureMode, blockOverlayAlpha
            )),
            Map.entry("ravengard", List.of(ravengardHelper, ravengardQueueMessage)),
            Map.entry("REI", List.<ConfigOption<?>>copyOf(reiOptions)),
            Map.entry("杂项", List.of(autoHypeTrain, autoHypeTrainManbaOut))
    );


    /* ==================init================== */

    public static final List<ConfigOption<?>> optionList = Arrays.stream(ConfigManager.class.getDeclaredFields()).filter(field -> ConfigOption.class.isAssignableFrom(field.getType())).map(field -> {
        try {
            field.setAccessible(true);
            return Objects.requireNonNull((ConfigOption<?>) field.get(null), field.getName());
        } catch (IllegalArgumentException | IllegalAccessException e) {
            throw new RuntimeException("Error getting config option", e);
        }
    }).collect(Collectors.toList());

    public static void saveConfig() {
        JsonObject jo = new JsonObject();
        JsonObject extraDataJo = new JsonObject();
        for (ConfigOption<?> option : optionList) {
            if (option instanceof ActionConfigOption) {
                continue;
            }
            // 保存用户的原始设置, 避免被远程禁用的功能以 false 写入配置
            Object value = option.getRawValue();
            switch (value) {
                case Boolean value2 -> jo.addProperty(option.getName(), value2);
                case Integer value2 -> jo.addProperty(option.getName(), value2);
                case String value2 -> jo.addProperty(option.getName(), value2);
                case Double value2 -> jo.addProperty(option.getName(), value2);
                default -> throw new IllegalArgumentException("Unknown config option type " + value.getClass() + " in option " + option.getName());
            }
            JsonObject extraDataJo2 = new JsonObject();
            if(option instanceof BooleanConfigOption booleanConfigOption) {
                extraDataJo2.addProperty("keyCode", booleanConfigOption.getKeyCode());
            }
            extraDataJo2.addProperty("locked", option.isLocked());
            extraDataJo.add(option.getName(), extraDataJo2);
        }
        try {
            FileUtils.writeStringToFile(configFile, jo.toString(), StandardCharsets.UTF_8);
            FileUtils.writeStringToFile(configExtraData, extraDataJo.toString(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            e.printStackTrace();
        }
        // 一次保存可能修改多项，统一重载一次，避免每次点击都重建物品列表。
        if (savedReiOptions != null && FabricLoader.getInstance().isModLoaded("roughlyenoughitems")) {
            List<Boolean> current = reiOptions.stream().map(BooleanConfigOption::getValue).toList();
            if (!current.equals(savedReiOptions)) {
                savedReiOptions = current;
                ToolList.mc.execute(SkydiaoReiPlugin::onConfigChanged);
            }
        }
    }

    private static final Int2ObjectMap<List<ConfigOption<?>>> tryToResetToDefaultMap = Int2ObjectMap.ofEntries(
            Int2ObjectMap.entry(0, List.of(bossbar, bossbarShowHealth, bossbarAddTargetEntity)),
            Int2ObjectMap.entry(1, List.of(dungeonRenderDangerousEnemy, dungeonKeyRender)),
            Int2ObjectMap.entry(2, List.of(macroReplay, macroReplaySelfCleaning)),
            Int2ObjectMap.entry(3, List.of(bossbar, starrailNotification, starrailNotificationSound)),
            Int2ObjectMap.entry(5, List.of(dungeonf7msgbotsimonsaysstart, dungeonf7msgbotsimonsays1, dungeonf7msgbotsimonsays2, dungeonf7msgbotsimonsays3, dungeonf7msgbotsimonsays4, dungeonf7msgbotsimonsays5, dungeonf7msgbotmelodystart, dungeonf7msgbotmelody1, dungeonf7msgbotmelody2, dungeonf7msgbotmelody3, dungeonf7msgbotmelody4)),
            Int2ObjectMap.entry(6, List.of(dynamicSpot)),
            Int2ObjectMap.entry(7, List.of(statusBars))
    );

    private static List<Boolean> savedReiOptions;

    static {
        readConfig();
        savedReiOptions = reiOptions.stream().map(BooleanConfigOption::getValue).toList();
    }

    private static void readConfig() {
        boolean needSave = false;
        try {
            JsonObject jo = JsonParser.parseString(FileUtils.readFileToString(configFile, StandardCharsets.UTF_8)).getAsJsonObject();
            for (ConfigOption<?> option : optionList) {
                if (jo.has(option.getName())) {
                    try {
                        if (option instanceof BooleanConfigOption booleanOption) {
                            booleanOption.setValue(jo.get(option.getName()).getAsBoolean());
                        } else if (option instanceof SelectConfigOption selectOption) {
                            JsonElement value = jo.get(option.getName());
                            // 兼容旧配置：原来的布尔开关 false -> 关闭，true -> 保持默认选项
                            if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isBoolean()) {
                                if (!value.getAsBoolean()) selectOption.setValue(0);
                            } else {
                                selectOption.setValue(value.getAsInt());
                            }
                        } else if (option instanceof StringConfigOption stringOption) {
                            stringOption.setValue(jo.get(option.getName()).getAsString());
                        } else if (option instanceof IntConfigOption intgOption) {
                            intgOption.setValue(jo.get(option.getName()).getAsInt());
                        } else if (option instanceof DoubleConfigOption doubleOption) {
                            doubleOption.setValue(jo.get(option.getName()).getAsDouble());
                        }
                    } catch (Exception e) {
                        e.printStackTrace();
                    }
                }
            }
            needSave = resetToDefault();
        } catch (Exception e) {
            e.printStackTrace();
        }
        try {
            JsonObject jo = JsonParser.parseString(FileUtils.readFileToString(configExtraData, StandardCharsets.UTF_8)).getAsJsonObject();
            for (ConfigOption<?> option : optionList) {
                if (jo.has(option.getName())) {
                    try {
                        JsonObject extraData = jo.get(option.getName()).getAsJsonObject();
                        if (option instanceof BooleanConfigOption booleanOption) {
                            booleanOption.setKeyCode(extraData.get("keyCode").getAsInt());
                        }
                        option.setLocked(extraData.get("locked").getAsBoolean());
                    } catch (Exception ignored) {}
                }
            }
        } catch (Exception ignored) {}
        // saveConfig 会同时写入 configExtraData, 必须等快捷键和锁定状态读取完再保存, 否则会被清空
        if (needSave) {
            try {
                saveConfig();
            } catch (Exception e) {
                e.printStackTrace();
            }
        }
    }

    public static final File capeFolder;
    public static final File capeFile;

    static {
        capeFolder = getCustomConfigFileName("customcape");
        capeFolder.mkdirs();
        capeFile = new File(capeFolder, "cape.png");

        checkDisabledConfigs();
    }

    private static boolean resetToDefault() {
        JsonArray ja;
        try {
            if (!configResetFlag.exists()) {
                configResetFlag.createNewFile();
                ja = new JsonArray();
            } else {
                ja = JsonParser.parseString(FileUtils.readFileToString(configResetFlag, StandardCharsets.UTF_8)).getAsJsonArray();
            }
            for (JsonElement je : ja) {
                je.getAsInt();
            }
        } catch (Exception e) {
            e.printStackTrace();
            ja = new JsonArray();
        }

        Int2ObjectMap<List<ConfigOption<?>>> temp = new Int2ObjectOpenHashMap<>(tryToResetToDefaultMap);
        for (JsonElement je : ja) {
            temp.remove(je.getAsInt());
        }
        boolean flag = false;
        for (Int2ObjectMap.Entry<List<ConfigOption<?>>> entry : temp.int2ObjectEntrySet()) {
            flag = true;
            ja.add(entry.getIntKey());
            entry.getValue().forEach(ConfigOption::resetToDefault);
        }
        try {
            FileUtils.writeStringToFile(configResetFlag, ja.toString(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            e.printStackTrace();
        }
        return flag;
    }

    private static void checkDisabledConfigs() {
        // 此方法在静态初始化块中调用: 线程里的 lambda 属于 ConfigManager, 必须等类初始化完成才能执行,
        // 所以这里绝不能等待该线程的结果, 否则会互相等待直到超时
        Thread thread = new Thread(() -> {
            int fastRetries = 5;
            while (true) {
                try(InputStream is = ToolList.getInstance().makeReqToURL("https://xiaoshadiao.club/skydiaoDisabledFeatures.json")) {
                    String result = new String(is.readAllBytes(), StandardCharsets.UTF_8);
                    List<String> list = new ArrayList<>();
                    for (JsonElement element : JsonParser.parseString(result).getAsJsonArray()) {
                        list.add(element.getAsString());
                    }
                    setDisabledFeatures(list);
                    return;
                } catch (Exception e) { // makeReqToURL 失败时抛出的是 RuntimeException, 不是 IOException
                    log.error("Can't get disabled features", e);
                }
                try {
                    Thread.sleep(fastRetries-- > 0 ? 5000 : 60000);
                } catch (InterruptedException e) {
                    return;
                }
            }
        }, "Disabled Features Checker");
        thread.setDaemon(true);
        thread.start();
    }

    public static void setDisabledFeatures(List<String> list) {
        disabledFeatures = Collections.unmodifiableList(list);
    }

    public static boolean isForceDisabled(String name) {
        return disabledFeatures.contains(name);
    }

    public static boolean isForceDisabled(ConfigOption<?> option) {
        return disabledFeatures.contains(option.getName());
    }

}
