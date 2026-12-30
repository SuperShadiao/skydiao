package pers.XiaoShadiao.skydiao.eventbuslistener;

import net.minecraft.network.chat.Component;
import pers.XiaoShadiao.skydiao.utils.PartyManager;
import pers.XiaoShadiao.skydiao.utils.StatusManager;
import pers.XiaoShadiao.skydiao.utils.ToolList;

public interface IDungeonListener extends IStarrailNotifiable {

    public abstract int getFloor();

    public default boolean isInMasterDungeonFloor() {
        return (StatusManager.get().isInDungeon() && ToolList.getInstance().fetchScoreboardLinesNoColor().stream().anyMatch(line -> line.contains("The Catacombs (M")));
    }

    public default boolean isInCorrectDungeon() {
        if(ToolList.getInstance().isDevEnvironment()) return true;
        return (StatusManager.get().isInDungeon() && ToolList.getInstance().fetchScoreboardLinesNoColor().stream()
                .anyMatch(line -> line.contains("The Catacombs (M" + getFloor()) || line.contains("The Catacombs (F" + getFloor())));
    }

    public default boolean isSoloingDungeon() {
        return (StatusManager.get().isInDungeon() && ToolList.getInstance().fetchScoreboardLinesNoColor().stream()
                .anyMatch(line -> line.trim().equalsIgnoreCase("Solo")));
    }

    public default void sendDungeonF7ChatMessage(String message) {
        if(!StatusManager.get().isInDungeon()) return;

        if(/*ConfigManager.dungeonf7msgbot.getValue()*/true) {
            if(!message.trim().isEmpty()) {
                if(ToolList.getInstance().isDevEnvironment()) {
                    ToolList.printChatMessage(Component.literal(message));
                } else {
                    ToolList.getInstance().log.info(message);
                }
            }
            if(ToolList.mc.player != null && !message.trim().isEmpty() && PartyManager.isInParty()) ToolList.mc.player.connection.sendChat("/pc [SkyDiao] " + message);
        }
    }

}
