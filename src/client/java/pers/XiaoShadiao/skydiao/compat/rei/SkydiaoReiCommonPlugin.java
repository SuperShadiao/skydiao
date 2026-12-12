package pers.XiaoShadiao.skydiao.compat.rei;

import me.shedaniel.rei.api.common.entry.comparison.ItemComparatorRegistry;
import me.shedaniel.rei.api.common.plugins.REICommonPlugin;
import net.fabricmc.api.EnvType;
import net.fabricmc.loader.api.FabricLoader;
import pers.XiaoShadiao.skydiao.config.ConfigManager;

import java.util.Collection;
import java.util.List;

/**
 * REI 公共阶段插件：注册按 NEU id 比较物品的比较器。
 */
public class SkydiaoReiCommonPlugin implements REICommonPlugin {

    @Override
    public Collection<REICommonPlugin> provide() {
        if (FabricLoader.getInstance().getEnvironmentType() != EnvType.CLIENT
                || !ConfigManager.reiComparator.getValue()) {
            return List.of();
        }
        return REICommonPlugin.super.provide();
    }

    @Override
    public void registerItemComparators(ItemComparatorRegistry registry) {
        registry.registerGlobal(new SkyblockItemComparator());
    }
}
