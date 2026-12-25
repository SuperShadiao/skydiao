package pers.XiaoShadiao.skydiao.compat.rei;

import me.shedaniel.rei.api.client.registry.display.DynamicDisplayGenerator;
import me.shedaniel.rei.api.common.entry.EntryStack;
import net.minecraft.world.item.ItemStack;
import pers.XiaoShadiao.skydiao.config.ConfigManager;
import pers.XiaoShadiao.skydiao.utils.neu.NeuIds;
import pers.XiaoShadiao.skydiao.utils.neu.NeuItemRepository;
import pers.XiaoShadiao.skydiao.utils.neu.Reforge;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * “用途”视图的 Reforge 生成器：
 * <ul>
 *     <li>右键 Reforge 石头 → 该石头对应的前缀（输入槽列出可打该前缀的物品）</li>
 *     <li>右键武器/工具 → 它能打的所有前缀</li>
 * </ul>
 *
 * <p>按需求不提供“左键查询配方”视图。</p>
 */
public class ReforgeDisplayGenerator implements DynamicDisplayGenerator<ReforgeDisplay> {

    @Override
    public Optional<List<ReforgeDisplay>> getRecipeFor(EntryStack<?> entry) {
        return Optional.empty();
    }

    @Override
    public Optional<List<ReforgeDisplay>> getUsageFor(EntryStack<?> entry) {
        if (!ConfigManager.reiReforge.getValue()) {
            return Optional.empty();
        }
        if (!(entry.getValue() instanceof ItemStack stack)) {
            return Optional.empty();
        }
        String neuId = NeuIds.of(stack);
        if (neuId.isEmpty()) {
            return Optional.empty();
        }

        NeuItemRepository repository = NeuItemRepository.INSTANCE;
        Reforge stoneReforge = repository.reforgeForStone(neuId);
        if (stoneReforge != null) {
            return Optional.of(List.of(new ReforgeDisplay(stoneReforge, null)));
        }

        return repository.find(neuId)
                .map(item -> {
                    List<Reforge> reforges = repository.reforgesFor(item);
                    if (reforges.isEmpty()) {
                        return Optional.<List<ReforgeDisplay>>empty();
                    }
                    List<ReforgeDisplay> displays = new ArrayList<>(reforges.size());
                    for (Reforge reforge : reforges) {
                        displays.add(new ReforgeDisplay(reforge, item));
                    }
                    return Optional.of(displays);
                })
                .orElseGet(Optional::empty);
    }
}
