package pers.XiaoShadiao.skydiao.compat.rei;

import com.mojang.blaze3d.Blaze3D;
import me.shedaniel.math.Point;
import me.shedaniel.math.Rectangle;
import me.shedaniel.rei.api.client.gui.Renderer;
import me.shedaniel.rei.api.client.gui.widgets.Widget;
import me.shedaniel.rei.api.client.gui.widgets.Widgets;
import me.shedaniel.rei.api.client.registry.display.DisplayCategory;
import me.shedaniel.rei.api.common.category.CategoryIdentifier;
import me.shedaniel.rei.api.common.util.EntryStacks;
import me.shedaniel.rei.api.client.gui.widgets.Button;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import pers.XiaoShadiao.skydiao.utils.ToolList;
import pers.XiaoShadiao.skydiao.utils.itemprice.PriceDataManager;
import pers.XiaoShadiao.skydiao.utils.neu.NeuItemRepository;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;

/**
 * “Wiki”分类：卡片中心放打开 Wiki 和在 AH / BZ 中搜索的按钮。
 */
public class WikiCategory implements DisplayCategory<WikiDisplay> {

    private static final ItemStack ICON = new ItemStack(Items.BOOK);

    @Override
    public CategoryIdentifier<? extends WikiDisplay> getCategoryIdentifier() {
        return CategoryIdentifier.of(WikiDisplay.CATEGORY_ID);
    }

    @Override
    public Component getTitle() {
        return Component.literal("Wiki");
    }

    @Override
    public Renderer getIcon() {
        return EntryStacks.of(ICON);
    }

    @Override
    public int getDisplayHeight() {
        return 90;
    }

    @Override
    public int getDisplayWidth(WikiDisplay display) {
        return 160;
    }

    /**
     * 宠物展示名形如 {@code [Lvl {LVL}] Griffin}、{@code Enderman ✦}，搜索时只保留名字。
     */
    private static String searchName(NeuItemRepository.NeuItem item) {
        String name = item.cleanName();
        name = name.replaceAll("^\\[Lvl [^\\]]*\\]\\s*", "");
        name = name.replaceAll("\\s*[✦✧]+\\s*$", "");
        return name.trim();
    }

    @Override
    public List<Widget> setupDisplay(WikiDisplay display, Rectangle bounds) {
        List<Widget> widgets = new ArrayList<>();
        widgets.add(Widgets.createRecipeBase(bounds));

        widgets.add(Widgets.createSlot(new Point(bounds.getCenterX() - 9, bounds.getY() + 8))
                .backgroundEnabled(true)
                .entry(EntryStacks.of(display.stack())));

        String url = display.url();
        Button wikiButton = Widgets.createButton(
                new Rectangle(bounds.getCenterX() - 50, bounds.getY() + 38, 100, 20),
                url == null ? Component.literal("无 Wiki 页面") : Component.literal("打开 Wiki"));
        wikiButton.setEnabled(url != null);
        wikiButton.setOnClick(b -> {
            if (url != null) {
                Blaze3D.openUri(URI.create(url));
            }
        });
        widgets.add(wikiButton);

        // BZ 物品优先走 /bz；没有 BZ 产品但有 AH 价格时走 /ahs；两者都没有则禁用。
        // NEU 的内部名不一定是价格 key（宠物是 "GRIFFIN;4"），优先用物品上的 Skyblock id。
        String apiId = ToolList.getInstance().tryGetSkyblockItemApiId(display.stack());
        if (apiId.isEmpty()) apiId = display.item().internalName();
        boolean hasBazaarPrice = PriceDataManager.getBazaarProduct(apiId) != null;
        boolean hasAuctionPrice = PriceDataManager.getLowestBin(apiId) != null;

        Button searchButton = Widgets.createButton(
                new Rectangle(bounds.getCenterX() - 50, bounds.getY() + 62, 100, 20),
                Component.literal("在AH/BZ查找"));
        searchButton.setEnabled(hasBazaarPrice || hasAuctionPrice);
        searchButton.setOnClick(b -> {
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft.player == null || minecraft.player.connection == null) return;
            String name = searchName(display.item());
            if (hasBazaarPrice) {
                minecraft.player.connection.sendCommand("bz " + name);
            } else if (hasAuctionPrice) {
                minecraft.player.connection.sendCommand("ahs " + name);
            }
        });
        widgets.add(searchButton);

        return widgets;
    }
}
