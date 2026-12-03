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

    public static void registerKeyBinds() {
        Register.execRegister(KeyBindsManager.class, KeyMapping.class, KeyMappingHelper::registerKeyMapping);
    }

}
