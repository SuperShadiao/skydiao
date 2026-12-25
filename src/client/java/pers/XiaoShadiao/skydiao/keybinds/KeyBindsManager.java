package pers.XiaoShadiao.skydiao.keybinds;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.resources.Identifier;
import pers.XiaoShadiao.skydiao.utils.Register;

public class KeyBindsManager {

    public static final KeyMapping.Category skydiaoCategory = KeyMapping.Category.register(Identifier.fromNamespaceAndPath("skydiao", "skydiao"));

    public static final KeyMapping leftAutoClickerSwap = new KeyMapping("key.category.skydiao.leftautoclicker", InputConstants.Type.KEYBOARD, 0, skydiaoCategory);
    public static final KeyMapping rightAutoClickerSwap = new KeyMapping("key.category.skydiao.rightautoclicker", InputConstants.Type.KEYBOARD, 0, skydiaoCategory);

    public static final KeyMapping toggleFarmingScript = new KeyMapping("key.category.skydiao.togglefarmingscript", InputConstants.Type.KEYBOARD, 0, skydiaoCategory);
    public static final KeyMapping toggleKeepSprint = new KeyMapping("key.category.skydiao.toggleSprint", InputConstants.Type.KEYBOARD, 0, skydiaoCategory);

    public static final KeyMapping toggleFreelook = new KeyMapping("key.toggleFreelook", InputConstants.Type.KEYBOARD, 0, skydiaoCategory);
    public static final KeyMapping pressFreelook = new KeyMapping("key.freelook", InputConstants.Type.KEYBOARD, 0, skydiaoCategory);
    public static final KeyMapping toggleFreecam = new KeyMapping("key.toggleFreecam", InputConstants.Type.KEYBOARD, 0, skydiaoCategory);

    public static final KeyMapping musicPlayStop = new KeyMapping("key.musicPlayStop", InputConstants.Type.KEYBOARD, 0, skydiaoCategory);
    public static final KeyMapping musicSwitch = new KeyMapping("key.musicSwitch", InputConstants.Type.KEYBOARD, 0, skydiaoCategory);

    public static final KeyMapping fastMenu = new KeyMapping("key.fastMenu", InputConstants.Type.KEYBOARD, 0, skydiaoCategory);
    public static final KeyMapping fastWarp = new KeyMapping("key.category.skydiao.fastWarp", InputConstants.Type.KEYBOARD, 0, skydiaoCategory);

    public static final KeyMapping openConfigMenu = new KeyMapping("key.openConfigMenu", InputConstants.Type.KEYBOARD, 0, skydiaoCategory);
    public static final KeyMapping openPartyFinderMenu = new KeyMapping("key.openPartyFinderMenu", InputConstants.Type.KEYBOARD, 0, skydiaoCategory);

    public static final KeyMapping toggleAutoUseFireVeilWand = new KeyMapping("key.category.skydiao.toggleAutoUseFireVeilWand", InputConstants.Type.KEYBOARD, 0, skydiaoCategory);
    public static final KeyMapping useFireVeilWandItem = new KeyMapping("key.category.skydiao.useFireVeilWandItem", InputConstants.Type.KEYBOARD, 0, skydiaoCategory);

    public static final KeyMapping autoFusion = new KeyMapping("key.category.skydiao.autoFusion", InputConstants.Type.KEYBOARD, 0, skydiaoCategory);

    /** Leap 菜单四个主按钮的快捷按键（左上/右上/左下/右下）。 */
    public static final KeyMapping leapTopLeft = new KeyMapping("key.category.skydiao.leapTopLeft", InputConstants.Type.KEYBOARD, 0, skydiaoCategory);
    public static final KeyMapping leapTopRight = new KeyMapping("key.category.skydiao.leapTopRight", InputConstants.Type.KEYBOARD, 0, skydiaoCategory);
    public static final KeyMapping leapBottomLeft = new KeyMapping("key.category.skydiao.leapBottomLeft", InputConstants.Type.KEYBOARD, 0, skydiaoCategory);
    public static final KeyMapping leapBottomRight = new KeyMapping("key.category.skydiao.leapBottomRight", InputConstants.Type.KEYBOARD, 0, skydiaoCategory);
    /** Leap 菜单两个推荐槽位的快捷按键（左/右）。 */
    public static final KeyMapping leapRecommendLeft = new KeyMapping("key.category.skydiao.leapRecommendLeft", InputConstants.Type.KEYBOARD, 0, skydiaoCategory);
    public static final KeyMapping leapRecommendRight = new KeyMapping("key.category.skydiao.leapRecommendRight", InputConstants.Type.KEYBOARD, 0, skydiaoCategory);

    public static void registerKeyBinds() {
        Register.execRegister(KeyBindsManager.class, KeyMapping.class, KeyMappingHelper::registerKeyMapping);
    }

}
