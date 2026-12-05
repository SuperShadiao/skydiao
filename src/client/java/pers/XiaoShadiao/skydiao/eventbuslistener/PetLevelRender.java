package pers.XiaoShadiao.skydiao.eventbuslistener;

import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;
import pers.XiaoShadiao.skydiao.config.ConfigManager;
import pers.XiaoShadiao.skydiao.fabriccustomevent.CustomFabricEvents;
import pers.XiaoShadiao.skydiao.utils.ToolList;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class PetLevelRender extends AbstractListener {

    private static final Pattern levelPattern = Pattern.compile("\\[Lvl (\\d+)\\] .*");

    @Override
    public String getListenerName() {
        return "PetLevelRender";
    }

    @Override
    public void registerListeners() {
        CustomFabricEvents.RENDER_ITEM_COUNT_OVERRIDE.register(this::replaceAsPetLevel);
    }

    private String replaceAsPetLevel(ItemStack itemStack, @Nullable String s) {
        if (ConfigManager.petLevelRender.getValue()) {
            Matcher matcher = levelPattern.matcher(ToolList.getInstance().deleteColorCode(itemStack.getHoverName().getString()));
            if (matcher.find()) {
                String group = matcher.group(1);
                if(!"100".equals(group) && !"200".equals(group)) {
                    return group;
                }
            }
        }
        return s;
    }

}
