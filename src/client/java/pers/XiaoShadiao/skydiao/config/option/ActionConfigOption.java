package pers.XiaoShadiao.skydiao.config.option;

import pers.XiaoShadiao.skydiao.screen.ConfigScreen;
import pers.XiaoShadiao.skydiao.utils.ToolList;

import java.util.List;

public class ActionConfigOption extends ConfigOption<Object> {

    private final Runnable action;
    private final List<ConfigOption<?>> subOptions;

    public ActionConfigOption(String name, Runnable action) {
        super(name, null);
        this.action = action;
        this.subOptions = List.of();
    }

    public ActionConfigOption(String name, List<? extends ConfigOption<?>> subOptions) {
        super(name, null);
        this.subOptions = List.copyOf(subOptions);
        this.action = () -> ToolList.mc.setScreenAndShow(new ConfigScreen(ToolList.mc.gui.screen(), this));
    }

    public List<ConfigOption<?>> getSubOptions() {
        return subOptions;
    }

    @Override
    public void setValue(Object anything) {
        action.run();
    }

    @Override
    public Object getValue() {
        throw new UnsupportedOperationException("getValue is not supported");
    }

    @Override
    public String getI18nValue() {
        return "->";
    }

}
