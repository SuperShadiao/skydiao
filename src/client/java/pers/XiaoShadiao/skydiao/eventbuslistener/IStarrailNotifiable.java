package pers.XiaoShadiao.skydiao.eventbuslistener;

import pers.XiaoShadiao.skydiao.hud.StarRailNotification;
import pers.XiaoShadiao.skydiao.hud.XSDHUD;

public interface IStarrailNotifiable {

    public default boolean addStarRailNotification(String msg, StarRailNotification.Type type) {
        return XSDHUD.starRailNotification.updateMessage(msg, type);
    }

}
