package pers.XiaoShadiao.skydiao.eventbuslistener;

import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.SignEditScreen;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignTextSlot;
import pers.XiaoShadiao.skydiao.config.ConfigManager;
import pers.XiaoShadiao.skydiao.fabriccustomevent.CustomFabricEvents;
import pers.XiaoShadiao.skydiao.mixin.client.MixinAbstractSignEditScreenAccessor;
import pers.XiaoShadiao.skydiao.screen.AuctionBazaarSearchScreen;
import pers.XiaoShadiao.skydiao.utils.ToolList;

/**
 * 把 Bazaar / 拍卖行的搜索告示牌编辑页替换成自定义搜索界面。
 *
 * <p>判断依据：当前界面标题包含 Bazaar / Auction / Cosmetics，且告示牌第四行是
 * {@code enter query}。这里只负责替换界面，真正写回告示牌（发货包）由
 * {@link AuctionBazaarSearchScreen} 在确认时统一处理。
 */
public class AuctionBazaarSearchListener extends AbstractListener {

    @Override
    public String getListenerName() {
        return "AuctionBazaarSearch";
    }

    @Override
    public void registerListeners() {
        CustomFabricEvents.REPLACE_SCREEN.register(this::replaceScreen);
    }

    private Screen replaceScreen(Screen screen) {
        if (!(screen instanceof SignEditScreen signScreen)) {
            return null;
        }
        if (!ConfigManager.auctionBazaarSearch.getValue()) {
            return null;
        }
        if (ToolList.mc.player == null) {
            return null;
        }

        // 该回调发生在 Gui.setScreen 之前，此时 gui.screen() 仍是打开告示牌前的容器界面
        Screen previous = ToolList.mc.gui.screen();
        if (previous == null) {
            return null;
        }
        String title = ToolList.getInstance().deleteColorCode(previous.getTitle().getString());
        AuctionBazaarSearchScreen.SearchLocation location;
        if (title.contains("Bazaar")) {
            location = AuctionBazaarSearchScreen.SearchLocation.BAZAAR;
        } else if (title.contains("Auction") || title.contains("Cosmetics")) {
            location = AuctionBazaarSearchScreen.SearchLocation.AUCTION;
        } else {
            return null;
        }

        MixinAbstractSignEditScreenAccessor accessor = (MixinAbstractSignEditScreenAccessor) signScreen;
        String[] lines = accessor.getMessages().clone();
        if (lines.length != 4) {
            return null;
        }
        String hint = lines[3] == null ? "" : lines[3].trim();
        if (!AuctionBazaarSearchScreen.SEARCH_HINT.equalsIgnoreCase(hint)) {
            return null;
        }

        SignBlockEntity sign = accessor.getSign();
        SignTextSlot slot = accessor.getSlot();
        if (sign == null || slot == null) {
            return null;
        }
        return new AuctionBazaarSearchScreen(sign, slot, lines, location);
    }
}
