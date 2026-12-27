package pers.XiaoShadiao.skydiao.config.option;

import pers.XiaoShadiao.skydiao.config.ConfigManager;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

import static pers.XiaoShadiao.skydiao.utils.i18n.CrowdinI18nManager.translate;

public class ConfigOption<T> {

    private boolean isMacroFeature;
    protected ModDepends requiredMod;
    protected boolean isRequiredModInstalled;

    protected final String name;
    protected final T defaultValue;
    protected T value;
    private boolean locked;

    private ConfigOption<?> parent;
    private final List<ConfigOption<?>> childrens = new ArrayList<>();
    private final List<ConfigOption<?>> unmodifiableChildrens = Collections.unmodifiableList(childrens);

    public ConfigOption(String name, T defaultValue) {
        this.name = name;
        this.defaultValue = defaultValue;
        this.value = defaultValue;
    }

    public <S> S setParent(ConfigOption<?> parent) {
        if(this.parent != null) {
            throw new IllegalArgumentException("ConfigOption " + name + " already has a parent");
        }
        this.parent = parent;
        parent.childrens.add(this);
        return cast(this);
    }

    public List<ConfigOption<?>> getChildrens() {
        return unmodifiableChildrens;
    }

    public ConfigOption<?> getParent() {
        return parent;
    }

    public void reset() {
        this.value = defaultValue;
    }

    public T getValue() {
        return value;
    }

    /** 用户设置的原始值, 不受远程禁用影响, 用于持久化 */
    public T getRawValue() {
        return value;
    }

    public void setValue(T value) {
        this.value = value;
    }

    public void resetToDefault() {
        setValue(getDefaultValue());
    }

    public String getName() {
        return name;
    }

    public T getDefaultValue() {
        return defaultValue;
    }

    @Override
    public String toString() {
        return "ConfigOption{" +
                "name='" + name + '\'' +
                ", defaultValue=" + defaultValue +
                ", value=" + value +
                '}';
    }

    public String getI18nName() {
        return translate("config." + name + ".configname");
    }

    public String getI18nDesc() {
        return translate("config." + name + ".description");
    }

    public String getI18nValue() {
        return value.toString();
    }

    public boolean isMacroFeature() {
        return isMacroFeature;
    }

    public ModDepends getRequiredMod() {
        return requiredMod;
    }

    public <S> S flagAsMacroFeature() {
        isMacroFeature = true;
        return cast(this);
    }

    public <S> S setRequiredMod(ModDepends requiredMod) {
        this.requiredMod = requiredMod;
        return cast(this);
    }

    @SuppressWarnings("unchecked")
    private <S> S cast(ConfigOption<T> i) {
        return (S) i;
    }

    public boolean isRequiredModInstalled() {
        return isRequiredModInstalled;
    }

    public void setRequiredModInstalled() {
        isRequiredModInstalled = true;
    }

    public boolean isDefaultValue() {
        return Objects.equals(defaultValue, value);
    }

    public void setLocked(boolean locked) {
        this.locked = locked;
    }

    public boolean isLocked() {
        return locked;
    }

    public record ModDepends(String modId, String requiredVersion, String downloadUrl) { }

    public boolean isForceDisabled() {
        return ConfigManager.isForceDisabled(this);
    }

}