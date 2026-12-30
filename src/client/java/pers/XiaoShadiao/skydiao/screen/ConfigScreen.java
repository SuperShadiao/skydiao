package pers.XiaoShadiao.skydiao.screen;

import com.mojang.blaze3d.Blaze3D;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.components.tabs.GridLayoutTab;
import net.minecraft.client.gui.components.tabs.Tab;
import net.minecraft.client.gui.components.tabs.TabManager;
import net.minecraft.client.gui.components.tabs.TabNavigationBar;
import net.minecraft.client.gui.layouts.HeaderAndFooterLayout;
import net.minecraft.client.gui.layouts.LinearLayout;
import net.minecraft.client.gui.narration.NarratableEntry;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.InteractionHand;
import org.jetbrains.annotations.NotNull;
import pers.XiaoShadiao.skydiao.config.ConfigManager;
import pers.XiaoShadiao.skydiao.config.option.*;
import pers.XiaoShadiao.skydiao.utils.ToolList;
import pers.XiaoShadiao.skydiao.utils.i18n.CrowdinI18nManager;
import pers.XiaoShadiao.skydiao.utils.renderutils.RenderUtils;
import pers.XiaoShadiao.skydiao.utils.screen.FullWidthTabBar;
import pers.XiaoShadiao.skydiao.utils.screen.XSDSliderButton;

import java.awt.*;
import java.net.URI;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleSupplier;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import static pers.XiaoShadiao.skydiao.utils.i18n.CrowdinI18nManager.translate;

public class ConfigScreen extends Screen {

    private final HeaderAndFooterLayout layout = new HeaderAndFooterLayout(this, 33, 60);
    private final TabManager tabManager = new TabManager(this::addRenderableWidget, this::removeWidget);
    private TabNavigationBar tabNavigationBar;

    private final Screen lastScreen;

    private Tab[] tabs;

    private int previewHandAnimationCD;

    private Runnable delayedSearchHandler;

    private ConfigOption<?> currentEditingKeybindOption;

    private void saveConfig() {
        ConfigManager.saveConfig();
        CrowdinI18nManager.initI18nFromConfig();
    }

    @Override
    public void onClose() {
        saveConfig();
        ToolList.mc.gui.setScreen(lastScreen);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent mouseButtonEvent, boolean bl) {
        if(currentEditingKeybindOption instanceof BooleanConfigOption) {
            currentEditingKeybindOption = null;
            return true;
        }
        boolean b = super.mouseClicked(mouseButtonEvent, bl);
        simulateScroll();
        return b;
    }

    private void simulateScroll() {
        double i = ToolList.mc.mouseHandler.getScaledXPos(ToolList.mc.getWindow());
        double j = ToolList.mc.mouseHandler.getScaledYPos(ToolList.mc.getWindow());
        this.mouseScrolled(i, j + 40, 0, 0);
    }

    private void onClose(Button button) {
        onClose();
    }

    public ConfigScreen(Screen lastScreen) {
        super(Component.literal("SkyDiao Mod"));
        this.lastScreen = lastScreen;
    }

    @Override
    public void tick() {
        previewHandAnimationCD++;
        if(delayedSearchHandler != null) {
            delayedSearchHandler.run();
            delayedSearchHandler = null;
        }
        super.tick();
    }

    @Override
    protected void init() {
        tabs = getTabs();
        this.tabNavigationBar = FullWidthTabBar.builder2(this.tabManager, this.width)
                .addTabs(tabs)
                .build();
        this.addRenderableWidget(this.tabNavigationBar);
        this.tabNavigationBar.selectTab(0, false);

        LinearLayout linearLayout = this.layout.addToFooter(LinearLayout.vertical().spacing(4));

        LinearLayout topFooterButtons = linearLayout.addChild(LinearLayout.horizontal().spacing(6));
        LinearLayout bottomFooterButtons = linearLayout.addChild(LinearLayout.horizontal().spacing(4));

        topFooterButtons.addChild(Button.builder(Component.literal("§c" + translate("gui.configsettings.disableall")), (button) -> {
            minecraft.gui.setScreen(new ConfirmScreen(result -> {
                if(result) {
                    List<ConfigOption<?>> list = ConfigManager.categories.stream().flatMap(entry -> entry.getValue().stream()).toList();
                    for (ConfigOption<?> option : list) {
                        if (option instanceof BooleanConfigOption bool) {
                            if(bool.isLocked()) continue;
                            bool.setValue(false);
                        }
                    }
                    saveConfig();
                }
                minecraft.gui.setScreen(new ConfigScreen(lastScreen));
            }, Component.literal("§c" + translate("gui.configsettings.disableall")), Component.literal("§c" + translate("gui.configsettings.disableallconfirm"))));
        }).size(151, 20).build());

        bottomFooterButtons.addChild(Button.builder(Component.literal("§eQQ | Discord"), (button) -> Blaze3D.openUri(URI.create("https://xiaoshadiao.club/about"))).size(100, 20).build());
        bottomFooterButtons.addChild(Button.builder(Component.literal("§6" + translate("gui.configsettings.buttonsaveback")), this::onClose).size(100, 20).build());
        bottomFooterButtons.addChild(Button.builder(Component.literal("§a" + translate("gui.configsettings.buttonfriendlink")), (button) -> Blaze3D.openUri(URI.create("https://xiaoshadiao.club/friendlinks"))).size(100, 20).build());

        topFooterButtons.addChild(Button.builder(Component.literal("§c" + translate("gui.configsettings.resetalltodefault")), (button) -> {
            minecraft.gui.setScreen(new ConfirmScreen(result -> {
                if(result) {
                    List<ConfigOption<?>> list = ConfigManager.categories.stream().flatMap(entry -> entry.getValue().stream()).toList();
                    for (ConfigOption<?> option : list) {
                        if(option.isLocked()) continue;
                        option.resetToDefault();
                    }
                    saveConfig();
                }
                minecraft.gui.setScreen(new ConfigScreen(lastScreen));
            }, Component.literal("§c" + translate("gui.configsettings.resetalltodefault")), Component.literal("§c" + translate("gui.configsettings.resetalltodefaultconfirm"))));
        }).size(151, 20).build());

        this.layout.visitWidgets(abstractWidget -> {
            abstractWidget.setTabOrderGroup(1);
            this.addRenderableWidget(abstractWidget);
        });
        this.repositionElements();
    }

    @Override
    public void repositionElements() {
        if (this.tabNavigationBar != null) {
            this.tabNavigationBar.arrangeElements(this.width);
            int i = this.tabNavigationBar.getRectangle().bottom();
            ScreenRectangle screenRectangle = new ScreenRectangle(0, i, this.width, this.height - this.layout.getFooterHeight() - i);
            this.tabManager.setTabArea(screenRectangle);
            this.layout.setHeaderHeight(i);
            this.layout.arrangeElements();
            if(tabs != null) {
                for (Tab tab : tabs) {
                    ((ConfigTab) tab).updateConfigList();
                }
            }
        }
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        // if(event.input())
        if(currentEditingKeybindOption instanceof BooleanConfigOption configOption) {
            if(event.input() == InputConstants.KEY_ESCAPE) {
                configOption.setKeyCode(0);
            } else {
                configOption.setKeyCode(event.input());
            }
            currentEditingKeybindOption = null;
            return true;
        }
        return super.keyPressed(event);
    }

    private Tab[] getTabs() {
        List<ConfigTab> list = ConfigManager.categories.stream().map(entry -> new ConfigTab(entry.getKey(), entry.getValue())).collect(Collectors.toList());
        list.add(new SearchConfigTab());
        if(ToolList.getInstance().isDevEnvironment()) {
            List<ConfigOption<?>> test = new ArrayList<>();
            for (int i = 0; i < 50; i++) {
                switch(ToolList.getInstance().random.nextInt(6)) {
                    case 0:
                        test.add(new BooleanConfigOption("___________________test" + i, true));
                        break;
                    case 1:
                        test.add(new BooleanConfigOption("test" + i, false));
                        break;
                    case 2:
                        test.add(new IntConfigOption("test" + i, 0));
                        break;
                    case 3:
                        test.add(new StringConfigOption("test" + i, "awa"));
                        break;
                    case 4:
                        test.add(new SelectConfigOption("test" + i, 0, List.of("a", "b", "c")));
                        break;
                    case 5:
                        test.add(new ColorConfigOption("test" + i, new Color(ToolList.getInstance().random.nextInt(256), ToolList.getInstance().random.nextInt(256), ToolList.getInstance().random.nextInt(256)).getRGB()));
                        break;
                    default:
                }
            }
            list.add(new ConfigTab("test", test));
        }
        return list.toArray(Tab[]::new);
    }

    public abstract static class AbstractConfigEntry extends ContainerObjectSelectionList.Entry<AbstractConfigEntry> {}

    public class SearchConfigTab extends ConfigTab {

        public SearchConfigTab() {
            super("搜索", ConfigManager.optionList);
        }

        @Override
        public ConfigList getListInstance() {
            return new SearchConfigList();
        }

        public class SearchConfigList extends ConfigTab.ConfigList {
            private final EditBox searchBox;
            public SearchConfigList() {
                super(SearchConfigTab.this);
                searchBox = new EditBox(ToolList.mc.font, 0, 0, 200, 20, Component.literal(translate("configcategory.搜索")));
                searchBox.setValue("");
                searchBox.setMaxLength(1000);
                searchBox.setResponder(this::updateSearchResult);
                updateSearchResult("");
            }

            private void updateSearchResult(String text) {
                Optional<SearchConfigEntry> searchEntry = children().stream().filter(child -> child instanceof SearchConfigEntry).map(child -> (SearchConfigEntry) child).findFirst();

                clearEntries();
                String text1 = text.trim();
                addEntryToTop(searchEntry.orElseGet(SearchConfigEntry::new));

                delayedSearchHandler = () -> {
                    for (Tab tab : tabs) {
                        if(tab instanceof SearchConfigTab) continue;
                        for (AbstractConfigEntry child0 : ((ConfigTab) tab).configList.children()) {
                            if(child0 instanceof ConfigEntry child) {
                                if(text1.isEmpty() || child.option.getI18nName().toLowerCase().contains(text1.toLowerCase()) || child.option.getI18nDesc().toLowerCase().contains(text.toLowerCase())) {
                                    addEntry(new RedirectConfigEntry(child));
                                }
                            }
                        }
                    }
                };

            }

            public class SearchConfigEntry extends AbstractConfigEntry {
                @Override
                public @NotNull List<? extends GuiEventListener> children() {
                    return List.of(searchBox);
                }

                @Override
                public void extractContent(GuiGraphicsExtractor guiGraphics, int left, int top, boolean bl, float f) {
                    searchBox.setX(getContentRight() - (getContentWidth() + searchBox.getWidth()) / 2);
                    searchBox.setY(getContentY());
                    searchBox.extractRenderState(guiGraphics, left, top, f);
                }

                @Override
                public @NotNull List<? extends NarratableEntry> narratables() {
                    return List.of(searchBox);
                }
            }

            public class RedirectConfigEntry extends AbstractConfigEntry {

                private final Button widget;
                private final ConfigEntry configEntry;

                public RedirectConfigEntry(ConfigEntry configEntry) {
                    this.configEntry = configEntry;
                    widget = Button.builder(Component.literal("->"), this::redirect).size(70, 20).build();
                }

                private void redirect(Button button) {
                    delayedSearchHandler = () -> {
                        int tabIndex = List.of(tabs).indexOf(configEntry.tab);
                        tabNavigationBar.selectTab(tabIndex, true);
                        configEntry.tab.configList.setSelected(configEntry);
                        ConfigScreen.this.setFocused(configEntry.widget);
                    };
                }

                @Override
                public @NotNull List<? extends NarratableEntry> narratables() {
                    return List.of(widget);
                }

                @Override
                public void extractContent(GuiGraphicsExtractor guiGraphics, int left, int top, boolean bl, float f) {
                    String name = configEntry.option.getI18nName();
                    // guiGraphics.drawString(Minecraft.getInstance().font, name, getContentX() - 5, getContentY() + 5, 0xFFFFFFFF);
                    RenderUtils.renderScrollingString(guiGraphics, ToolList.mc.font, Component.literal(name), getContentX(), getContentX(), getContentY() - 25, getContentX() + 100, getContentY() + 44, 0xFFFFFFFF);
                    widget.setX(getContentRight() - widget.getWidth() + 5);
                    widget.setY(getContentY());
                    widget.extractRenderState(guiGraphics, left, top, f);
                }

                @Override
                public @NotNull List<? extends GuiEventListener> children() {
                    return List.of(widget);
                }
            }
        }
    }


    public class ConfigTab extends GridLayoutTab {
        public final List<ConfigOption<?>> configOptions;
        public ConfigList configList;

        public ConfigTab(String categoryName, List<ConfigOption<?>> configOptions) {
            super(Component.literal(translate("configcategory." + categoryName)));
            this.configOptions = configOptions;
            configList = getListInstance();
            this.layout.addChild(configList,0,0);
        }

        public ConfigList getListInstance() {
            return new ConfigList(this);
        }

        public void updateConfigList() {
            configList.updateSize(ConfigScreen.this.width, ConfigScreen.this.layout);
        }

        @FunctionalInterface
        public interface ConfigEntryAdder {
            void accept(ConfigOption<?> configOption, int tier, int indexInTier);
        }

        public class ConfigList extends ContainerObjectSelectionList<AbstractConfigEntry> {

            public final ConfigTab tab;

            public ConfigList(ConfigTab tab) {
                super(Minecraft.getInstance(), ConfigScreen.this.width, ConfigScreen.this.layout.getContentHeight(), ConfigScreen.this.layout.getHeaderHeight(), 20);
                List<ConfigOption<?>> alreadyAdded = new ArrayList<>();

                ConfigEntryAdder entryAdder = new ConfigEntryAdder() {
                    @Override
                    public void accept(ConfigOption<?> configOption, int tier, int indexInTier) {
                        AbstractConfigEntry entry = configOption instanceof ColorConfigOption colorConfigOption ? new ColorConfigEntry(colorConfigOption, tab, tier, indexInTier) : new ConfigEntry(configOption, tab, tier, indexInTier);
                        addEntry(entry);
                        alreadyAdded.add(configOption);

                        int index = 0;
                        for (ConfigOption<?> children : configOption.getChildrens()) {
                            accept(children, tier + 1, index);
                            index++;
                        }
                    }
                };

                for (ConfigOption<?> configOption : configOptions) {
                    if(!alreadyAdded.contains(configOption)) {
                        entryAdder.accept(configOption, 0, 0);
                    }
                }
                this.tab = tab;
            }

            @Override
            public int getRowWidth() {
                return 375;
            }

            public class ConfigEntry extends AbstractConfigEntry {
                protected final ConfigOption<?> option;
                protected final AbstractWidget widget;
                protected final Button resetConfigButton;
                protected final Button keybindButton;
                protected final LockIconButton lockIconButton;
                protected final ConfigTab tab;

                protected final int tier;
                protected final int indexInTier;

                public ConfigEntry(ConfigOption<?> option, ConfigTab tab, int tier, int indexInTier) {
                    this.option = option;
                    this.tab = tab;
                    this.tier = tier;
                    this.indexInTier = indexInTier;
                    this.widget = switch(option) {
                        case BooleanConfigOption boolOption -> Button.builder(
                                Component.literal(boolOption.getI18nValue()),
                                b -> {
                                    List<BooleanConfigOption> list = boolOption.getUsingThisFeatures().stream().filter(ConfigOption::getValue).toList();
                                    if(!list.isEmpty()) {
                                        ToolList.printChatMessage(Component.literal("§a[小沙雕] §c若要关闭功能§e" + boolOption.getI18nName() + "§c, 请先关闭功能§e" + list.stream().map(ConfigOption::getI18nName).collect(Collectors.joining("§c, §e"))));
                                    } else {
                                        boolOption.setValue(!boolOption.getValue());
                                        b.setMessage(Component.literal(boolOption.getI18nValue()));
                                    }
                                }
                        ).bounds(0, 0, 100, 20).build();
                        case SelectConfigOption selectOption -> Button.builder(
                                Component.literal(selectOption.getCurrentDisplayString()),
                                b -> {
                                    selectOption.switchOption();
                                    b.setMessage(Component.literal(selectOption.getCurrentDisplayString()));
                                }
                        ).bounds(0, 0, 100, 20).build();
                        case IntConfigOption intOption -> {
                            EditBox editBox = new EditBox(ToolList.mc.font, 0, 0, 100, 20, Component.literal(intOption.getI18nName()));
                            editBox.setValue(intOption.getValue().toString());
                            editBox.setResponder(stringx -> {
                                try {
                                    if(stringx.trim().isEmpty()) {
                                        editBox.setValue("0");
                                        intOption.setValue(0);
                                    } else {
                                        int i = Integer.parseInt(stringx);
                                        intOption.setValue(i);
                                    }
                                    editBox.setTextColor(-2039584);
                                } catch (NumberFormatException e) {
                                    editBox.setTextColor(-65536);
                                }
                            });
                            yield editBox;
                        }
                        case DoubleConfigOption doubleOption -> {
                            EditBox editBox = new EditBox(ToolList.mc.font, 0, 0, 100, 20, Component.literal(doubleOption.getI18nName()));
                            editBox.setValue(doubleOption.getValue().toString());
                            editBox.setResponder(stringx -> {
                                try {
                                    if(stringx.trim().isEmpty()) {
                                        editBox.setValue("0");
                                        doubleOption.setValue(0.0);
                                    } else {
                                        double d = Double.parseDouble(stringx);
                                        doubleOption.setValue(d);
                                    }
                                    editBox.setTextColor(-2039584);
                                } catch (NumberFormatException e) {
                                    editBox.setTextColor(-65536);
                                }
                            });
                            yield editBox;
                        }
                        case StringGetterSelectConfigOption stringGetterSelectConfigOption -> Button.builder(
                                Component.literal("->"),
                                (_)->Minecraft.getInstance().setScreenAndShow(
                                        new StringListScreen(stringGetterSelectConfigOption.getI18nName(),CrowdinI18nManager.translate("gui.stringlistscreen.subtitle")+stringGetterSelectConfigOption.getValue(),stringGetterSelectConfigOption))
                        ).bounds(0, 0, 100, 20).build();
                        case StringConfigOption stringOption -> {
                            EditBox editBox = new EditBox(ToolList.mc.font, 0, 0, 100, 20, Component.literal(stringOption.getI18nName()));
                            editBox.setMaxLength(1000);
                            editBox.setValue(stringOption.getValue());
                            editBox.setResponder(stringOption::setValue);
                            yield editBox;
                        }
                        case ActionConfigOption actionOption -> Button.builder(
                                Component.literal(actionOption.getI18nValue()),
                                actionOption::setValue
                        ).bounds(0, 0, 100, 20).build();
                        default -> throw new UnsupportedOperationException(option.getClass().getName());
                    };
                    resetConfigButton = Button.builder(
                            Component.literal("R"),
                            b -> option.resetToDefault()
                    ).bounds(0, 0, 20, 20).build();
                    MutableComponent component = Component.literal(option.getI18nDesc());
                    if(option.isMacroFeature()) {
                        component.append("\n\n");
                        component.append(translate("config.macrofeaturealert"));
                    }
                    if(option instanceof TimeDelayOption) {
                        component.append("\n\n");
                        component.append(translate("config.timedelaydesc"));
                    }
                    if(option.isForceDisabled()) {
                        widget.active = false;
                        component.append("\n\n");
                        component.append(translate("config.forcedisabled"));
                    }
                    widget.setTooltip(Tooltip.create(component));
                    keybindButton = Button.builder(
                            Component.empty(),
                            b -> currentEditingKeybindOption = option
                    ).size(50, 20).build();
                    lockIconButton = new LockIconButton(0, 0, b -> {
                        if(b instanceof LockIconButton button) {
                            button.setLocked(!button.isLocked());
                            option.setLocked(button.isLocked());
                        }
                    });
                }

                @Override
                public void extractContent(GuiGraphicsExtractor guiGraphics, int left, int top, boolean bl, float f) {
                    String name = option.getI18nName();
                    // guiGraphics.drawString(Minecraft.getInstance().font, name, getContentX() - 5, getContentY() + 5, 0xFFFFFFFF);
                    RenderUtils.renderScrollingString(guiGraphics, ToolList.mc.font, Component.literal(name), getContentX() + tier * 10, getContentX() + tier * 10, getContentY() - 25, getContentX() + 160, getContentY() + 44, 0xFFFFFFFF);

                    if(tier > 0) {
                        for (int currentTier = 0; currentTier <= tier - 1; currentTier++) {
                            guiGraphics.fill(getContentX() + 1 + currentTier * 10, getContentY() - (indexInTier == 0 && currentTier == tier - 1 ? 2 : 9), getContentX() + 4 + currentTier * 10, getContentY() + 11, 0xAA777777);
                        }
                        guiGraphics.fill(getContentX() + 4 + (tier - 1) * 10, getContentY() + 8, getContentX() + 8 + (tier - 1) * 10, getContentY() + 11, 0xAA777777);
                    }

                    widget.setX(getContentRight() - widget.getWidth() + 5);
                    widget.setY(getContentY());
                    widget.extractRenderState(guiGraphics, left, top, f);

                    resetConfigButton.active = !option.isDefaultValue();
                    resetConfigButton.setX(widget.getX() - resetConfigButton.getWidth());
                    resetConfigButton.setY(getContentY());
                    resetConfigButton.extractRenderState(guiGraphics, left, top, f);

                    keybindButton.active = option instanceof BooleanConfigOption;
                    keybindButton.setX(widget.getX() - resetConfigButton.getWidth() - keybindButton.getWidth());
                    keybindButton.setY(getContentY());
                    keybindButton.extractRenderState(guiGraphics, left, top, f);
                    Component keybindDisplayName = InputConstants.Type.KEYBOARD.getOrCreate(option instanceof BooleanConfigOption booleanConfigOption ? booleanConfigOption.getKeyCode() : 0).getDisplayName();
                    if (currentEditingKeybindOption == option) {
                        keybindButton.setMessage(Component.literal("> ")
                                .append(keybindDisplayName.copy().withStyle(ChatFormatting.WHITE, ChatFormatting.UNDERLINE))
                                .append(" <")
                                .withStyle(ChatFormatting.YELLOW));
                    } else {
                        keybindButton.setMessage(keybindDisplayName);
                    }

                    lockIconButton.active = !option.isLocked() || InputConstants.isKeyDown(InputConstants.KEY_LSHIFT) || InputConstants.isKeyDown(InputConstants.KEY_RSHIFT);
                    lockIconButton.setX(widget.getX() - resetConfigButton.getWidth() - keybindButton.getWidth() - lockIconButton.getWidth());
                    lockIconButton.setY(getContentY());
                    lockIconButton.extractRenderState(guiGraphics, left, top, f);
                    lockIconButton.setTooltip(Tooltip.create(Component.literal("锁定后, 底部的重置所有配置项和关闭所有配置项将不会作用于被锁定的配置项. 若要解锁配置项, 按住Shift并点击以解锁")));
                    lockIconButton.setLocked(option.isLocked());

                    if(widget instanceof Button button) {
                        button.setMessage(Component.literal(option.getI18nValue()));
                    } else if(widget instanceof EditBox editBox) {
                        String temp = option.getI18nValue();
                        if(!editBox.getValue().equals(temp) && !editBox.isFocused()) editBox.setValue(temp);
                    }

                    if(isFocused() && previewHandAnimationCD % 30 == 0 && Arrays.asList(ConfigManager.handOptions).contains(option)) {
                        if(minecraft.player != null) {
                            minecraft.player.swing(InteractionHand.MAIN_HAND, minecraft.player.getMainHandItem().getAttackAnimation(), false);
                        }
                    }
                }

                @Override
                public @NotNull List<? extends NarratableEntry> narratables() {
                    return List.of(lockIconButton, keybindButton, resetConfigButton, widget);
                }

                @Override
                public @NotNull List<? extends GuiEventListener> children() {
                    return List.of(lockIconButton, keybindButton, resetConfigButton, widget);
                }
            }

            public class ColorConfigEntry extends ConfigEntry {
                private final XSDSliderButton r;
                private final XSDSliderButton g;
                private final XSDSliderButton b;
                protected final Button resetConfigButton;
                private Color color;
                public ColorConfigEntry(ColorConfigOption colorOption, ConfigTab tab, int tier, int indexInTier) {
                    super(colorOption, tab, tier, indexInTier);

                    color = new Color(colorOption.getValue());
                    DoubleSupplier rSupplier = () -> color.getRed() / 255d;
                    DoubleSupplier gSupplier = () -> color.getGreen() / 255d;
                    DoubleSupplier bSupplier = () -> color.getBlue() / 255d;
                    DoubleConsumer rSetter = (r) -> colorOption.setValue((color = new Color((int) (r * 255), color.getGreen(), color.getBlue())).getRGB());
                    DoubleConsumer gSetter = (g) -> colorOption.setValue((color = new Color(color.getRed(), (int) (g * 255), color.getBlue())).getRGB());
                    DoubleConsumer bSetter = (b) -> colorOption.setValue((color = new Color(color.getRed(), color.getGreen(), (int) (b * 255))).getRGB());
                    Supplier<String> rMsg = () -> "§c" + color.getRed();
                    Supplier<String> gMsg = () -> "§a" + color.getGreen();
                    Supplier<String> bMsg = () -> "§1" + color.getBlue();

                    r = new XSDSliderButton(0, 0, 33, 20, Component.empty(), 1)
                            .valueGetter(rSupplier)
                            .valueSetter(rSetter)
                            .stringMsgGetter(rMsg);
                    g = new XSDSliderButton(0, 0, 33, 20, Component.empty(), 1)
                            .valueGetter(gSupplier)
                            .valueSetter(gSetter)
                            .stringMsgGetter(gMsg);
                    b = new XSDSliderButton(0, 0, 33, 20, Component.empty(), 1)
                            .valueGetter(bSupplier)
                            .valueSetter(bSetter)
                            .stringMsgGetter(bMsg);

                    resetConfigButton = Button.builder(
                            Component.literal("R"),
                            _ -> {
                                option.resetToDefault();
                                color = new Color(colorOption.getValue());
                                r.valueGetter(rSupplier);
                                g.valueGetter(gSupplier);
                                b.valueGetter(bSupplier);
                            }
                    ).bounds(0, 0, 20, 20).build();
                    MutableComponent component = Component.literal(option.getI18nDesc());
                    if(option.isMacroFeature()) {
                        component.append("\n\n");
                        component.append(translate("config.macrofeaturealert"));
                    }
                    if(option instanceof TimeDelayOption) {
                        component.append("\n\n");
                        component.append(translate("config.timedelaydesc"));
                    }
                    if(option.isForceDisabled()) {
                        r.active = false;
                        g.active = false;
                        b.active = false;
                        component.append("\n\n");
                        component.append(translate("config.forcedisabled"));
                    }
                    r.setTooltip(Tooltip.create(component));
                    g.setTooltip(Tooltip.create(component));
                    b.setTooltip(Tooltip.create(component));
                }

                @Override
                public @NotNull List<? extends NarratableEntry> narratables() {
                    return List.of(resetConfigButton, r, g, b);
                }

                @Override
                public void extractContent(GuiGraphicsExtractor guiGraphics, int left, int top, boolean bl, float f) {
                    String name = option.getI18nName();
                    // guiGraphics.drawString(Minecraft.getInstance().font, name, getContentX() - 5, getContentY() + 5, 0xFFFFFFFF);
                    RenderUtils.renderScrollingString(guiGraphics, ToolList.mc.font, Component.literal(name), getContentX() + tier * 10, getContentX() + tier * 10, getContentY() - 25, getContentX() + 160, getContentY() + 44, 0xFFFFFFFF);

                    if(tier > 0) {
                        for (int currentTier = 0; currentTier <= tier - 1; currentTier++) {
                            guiGraphics.fill(getContentX() + 1 + currentTier * 10, getContentY() - (indexInTier == 0 && currentTier == tier - 1 ? 2 : 9), getContentX() + 4 + currentTier * 10, getContentY() + 11, 0xAA777777);
                        }
                        guiGraphics.fill(getContentX() + 4 + (tier - 1) * 10, getContentY() + 8, getContentX() + 8 + (tier - 1) * 10, getContentY() + 11, 0xAA777777);
                    }

                    r.setX(getContentRight() - r.getWidth() + 5 - 33 - 33);
                    r.setY(getContentY());
                    r.extractRenderState(guiGraphics, left, top, f);
                    g.setX(getContentRight() - g.getWidth() + 5 - 33);
                    g.setY(getContentY());
                    g.extractRenderState(guiGraphics, left, top, f);
                    b.setX(getContentRight() - b.getWidth() + 5);
                    b.setY(getContentY());
                    b.extractRenderState(guiGraphics, left, top, f);
                    resetConfigButton.active = !option.isDefaultValue();
                    resetConfigButton.setX(r.getX() - resetConfigButton.getWidth());
                    resetConfigButton.setY(getContentY());
                    resetConfigButton.extractRenderState(guiGraphics, left, top, f);
                    if(r.isHoveredOrFocused() || g.isHoveredOrFocused() || b.isHoveredOrFocused()) guiGraphics.fill(getContentRight() - r.getWidth() + 5 - 33 - 33 - 20 - 21, getContentY(), getContentRight() - r.getWidth() + 5 - 33 - 33 - 20 - 1, getContentY() + 20, color.getRGB());
                }

                @Override
                public @NotNull List<? extends GuiEventListener> children() {
                    return List.of(resetConfigButton, r, g, b);
                }
            }

        }

    }

}
