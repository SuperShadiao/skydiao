package pers.XiaoShadiao.skydiao.eventbuslistener;

import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.TooltipFlag;
import pers.XiaoShadiao.skydiao.config.ConfigManager;
import pers.XiaoShadiao.skydiao.fabriccustomevent.CustomFabricEvents;
import pers.XiaoShadiao.skydiao.screen.ContainerStoragePreviewScreen;
import pers.XiaoShadiao.skydiao.screen.InventoryRegexSearcherConfigScreen;
import pers.XiaoShadiao.skydiao.utils.ToolList;
import pers.XiaoShadiao.skydiao.utils.renderutils.RenderUtils;

import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

import static pers.XiaoShadiao.skydiao.utils.i18n.CrowdinI18nManager.translate;

public class InventoryItemFilter extends AbstractListener {

    private static final int HIGHLIGHT = 0x96FF8000;
    private static final int SHADE = 0x96000000;
    private boolean enabled;
    private final List<String> hints = List.of("搜索物品", "可使用正则表达式", "可使用\\n分割以创建多个搜索条件, 用于跨行搜索");

    @Override
    public String getListenerName() {
        return "InventoryItemFilter";
    }

    @Override
    public void registerListeners() {
        ScreenEvents.AFTER_INIT.register(this::afterScreenInit);
        CustomFabricEvents.ON_SLOT_RENDER.register(this::renderSlots);
    }

    private Screen filterScreen;
    private EditBox filterTextBox;
    private FilterQuery query;

    private void clearFilter() {
        filterScreen = null;
        filterTextBox = null;
        query = null;
    }

    private boolean hasFilter(Screen screen) {
        return ConfigManager.inventoryFilter.getValue() && screen == filterScreen && filterTextBox != null;
    }

    private void afterScreenInit(Minecraft mc, Screen screen, int scaledWidth, int scaledHeight) {
        if (!ConfigManager.inventoryFilter.getValue()) {
            enabled = false;
            clearFilter();
            return;
        }
        if(!(screen instanceof AbstractContainerScreen)) return;
        if(screen instanceof CreativeModeInventoryScreen) return;
        // 存储预览界面没有真实槽位，不需要物品过滤器 UI。
        if(screen instanceof ContainerStoragePreviewScreen) return;

        filterScreen = screen;
        ScreenKeyboardEvents.allowKeyPress(screen).register(this::allowKeyPress);
        ScreenMouseEvents.afterMouseClick(screen).register(this::postMouseClick);
        ScreenEvents.remove(screen).register(removed -> {
            if (filterScreen != removed || filterTextBox == null) return;
            String value = filterTextBox.getValue();
            clearFilter();
            if (!value.equals(ConfigManager.inventoryFilterRegex.getValue())) {
                ConfigManager.inventoryFilterRegex.setValue(value);
                ConfigManager.saveConfig();
            }
        });

        List<AbstractWidget> buttons = Screens.getWidgets(screen);
        filterTextBox = new EditBox(mc.font, 0, 0, Component.literal("搜索框"));
        filterTextBox.setWidth(100);
        filterTextBox.setHeight(20);
        filterTextBox.setHint(Component.literal("输入搜索内容..."));
        filterTextBox.setX(10);
        filterTextBox.setY(screen.height / 2 - 20);
        filterTextBox.setMaxLength(Integer.MAX_VALUE);
        filterTextBox.setValue(ConfigManager.inventoryFilterRegex.getValue());
        filterTextBox.setTooltip(Tooltip.create(Component.literal(String.join(", ", hints))));

        buttons.add(filterTextBox);
        buttons.add(Button.builder(Component.literal(translate("skydiao.gui.itemfilter.buttonentrance")), (button) -> mc.gui.setScreen(new InventoryRegexSearcherConfigScreen(mc.gui.screen()))).bounds(10, screen.height / 2, 80, 20).build());
        MutableComponent enabledCom = Component.literal("§a■");
        MutableComponent disabledCom = Component.literal("§c■");
        buttons.add(Button.builder(enabled ? enabledCom : disabledCom, (button) -> button.setMessage((enabled = !enabled) ? enabledCom : disabledCom)).bounds(10 + 80, screen.height / 2, 20, 20).build());
    }

    private boolean postMouseClick(Screen screen, MouseButtonEvent mouseButtonEvent, boolean b) {
        if (hasFilter(screen) && filterTextBox.isFocused() && !filterTextBox.mouseClicked(mouseButtonEvent, false)) {
            screen.setFocused(null);
        }
        return false;
    }

    private boolean allowKeyPress(Screen screen, KeyEvent keyEvent) {
        if (hasFilter(screen) && filterTextBox.isFocused()) {
            filterTextBox.keyPressed(keyEvent);
            if(keyEvent.isEscape()) {
                screen.setFocused(null);
            }
            return false;
        }
        return true;
    }

    public void renderSlots(Screen screen, GuiGraphicsExtractor guiGraphics, int mouseX, int mouseY, float tickDelta) {
        if (!enabled || !hasFilter(screen) || !(screen instanceof AbstractContainerScreen<?> container)) return;

        String text = filterTextBox.getValue().trim();
        if (text.isEmpty()) return;
        if (query == null || !query.text().equals(text)) query = FilterQuery.compile(text);

        AbstractContainerMenu menu = container.getMenu();
        for (Slot slot : menu.slots) {
            boolean matches = slot.getItem().getItem() != Items.AIR && matchItems(slot);
            RenderUtils.renderSlot(guiGraphics, container, slot, matches ? HIGHLIGHT : SHADE);
        }
    }

    private boolean matchItems(Slot slot) {
        try {
            List<Component> tooltip = slot.getItem().getTooltipLines(Item.TooltipContext.of(mc.level), mc.player, TooltipFlag.Default.NORMAL);
            return query.matches(tooltip);
        } catch (Exception e) {
            e.printStackTrace();
            return false;
        }
    }

    private record FilterQuery(String text, String[] terms, Pattern[] patterns) {
        static FilterQuery compile(String text) {
            String[] terms = text.toLowerCase().split("\\\\n");
            try {
                Pattern[] patterns = Arrays.stream(text.split("\\\\n")).map(Pattern::compile).toArray(Pattern[]::new);
                return new FilterQuery(text, terms, patterns);
            } catch (PatternSyntaxException ignored) {
                // 不完整的正则仍然可以作为普通文本匹配。
                return new FilterQuery(text, terms, null);
            }
        }

        boolean matches(List<Component> tooltip) {
            String[] lines = new String[tooltip.size()];
            String[] lower = new String[lines.length];
            for (String term : terms) {
                boolean found = false;
                for (int i = 0; i < lines.length; i++) {
                    if (lines[i] == null) {
                        lines[i] = ToolList.getInstance().deleteColorCode(tooltip.get(i).getString());
                        lower[i] = lines[i].toLowerCase();
                    }
                    if (lower[i].contains(term)) {
                        found = true;
                        break;
                    }
                }
                // 一个词未命中时已读完全部行，复用原大小写文本做整组正则匹配。
                if (!found) {
                    return patterns != null && Arrays.stream(patterns)
                            .allMatch(pattern -> Arrays.stream(lines).anyMatch(line -> pattern.matcher(line).find()));
                }
            }
            return true;
        }
    }
}
