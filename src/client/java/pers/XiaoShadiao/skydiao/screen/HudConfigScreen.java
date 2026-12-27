package pers.XiaoShadiao.skydiao.screen;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.layouts.HeaderAndFooterLayout;
import net.minecraft.client.gui.layouts.LinearLayout;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import org.jspecify.annotations.NonNull;
import pers.XiaoShadiao.skydiao.fabriccustomevent.CustomFabricEvents;
import pers.XiaoShadiao.skydiao.hud.XSDHUD;

import java.util.List;

/**
 * HUD 编辑界面：左键拖动改变位置，右键拖动改变大小。
 *
 * <p>HUD 多了以后一个一个轮换不现实，所以左侧改成可滚动的 HUD 列表，点谁就选谁；
 * 左下角按钮收起/展开这个列表，列表宽度和按钮保持一致。
 */
public class HudConfigScreen extends Screen {

    private static final int LIST_X = 8;
    /** 列表和左下角按钮同宽。 */
    private static final int LIST_WIDTH = 100;
    private static final int ROW_HEIGHT = 18;
    private static final int LIST_TOP = 36;
    /** 底部留出的高度：左下角按钮 + 边距。 */
    private static final int BOTTOM_MARGIN = 36;

    private final HeaderAndFooterLayout layout = new HeaderAndFooterLayout(this);
    private final Screen parent;
    /** 只列出有名字的 HUD，没名字的不参与配置。 */
    private final List<XSDHUD> hudEntries = XSDHUD.huds.stream().filter(hud -> hud.getHudName() != null).toList();

    private XSDHUD currentSelected;
    private boolean listExpanded = true;
    private int listScroll;
    private Button toggleButton;
    /** 这次按下是从列表开始的，拖动时不要顺带移动 HUD。 */
    private boolean listClickActive;

    public HudConfigScreen(Screen parent) {
        super(Component.literal("编辑Hud (左键拖动改变位置, 右键拖动改变大小)"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        layout.addTitleHeader(title, font);
        layout.arrangeElements();

        LinearLayout linearLayout = this.layout.addToFooter(LinearLayout.horizontal().spacing(8));
        linearLayout.addChild(Button.builder(Component.literal("返回"), (b) -> minecraft.gui.setScreen(parent)).size(50, 20).build());
        linearLayout.addChild(Button.builder(Component.literal("重置"), (b) -> {
            if (currentSelected != null) XSDHUD.resetHudSetting(currentSelected);
        }).size(50, 20).build());

        toggleButton = Button.builder(toggleMessage(), b -> {
            listExpanded = !listExpanded;
            b.setMessage(toggleMessage());
        }).size(LIST_WIDTH, 20).build();

        addRenderableWidget(toggleButton);
        this.layout.visitWidgets(abstractWidget -> {
            abstractWidget.setTabOrderGroup(1);
            this.addRenderableWidget(abstractWidget);
        });
        this.repositionElements();
    }

    private Component toggleMessage() {
        return Component.literal(listExpanded ? "收起列表" : "展开列表");
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor guiGraphics, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(guiGraphics, mouseX, mouseY, partialTick);
        if (currentSelected != null) {
            currentSelected.extractRenderState(guiGraphics, DeltaTracker.ZERO, true);
        }
        if (listExpanded) {
            renderList(guiGraphics, mouseX, mouseY);
        }
    }

    private void renderList(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
        int bottom = listBottom();
        if (bottom <= LIST_TOP) return;

        int scroll = Mth.clamp(listScroll, 0, maxScroll());
        int panelLeft = LIST_X - 3;
        int panelRight = LIST_X + LIST_WIDTH + 3;
        graphics.fill(panelLeft, LIST_TOP - 3, panelRight, bottom + 3, 0xA0000000);
        graphics.fill(panelLeft, LIST_TOP - 3, panelRight, LIST_TOP - 2, 0x60FFFFFF);
        graphics.fill(panelLeft, bottom + 2, panelRight, bottom + 3, 0x60FFFFFF);

        int hovered = indexAt(mouseX, mouseY, scroll);
        graphics.enableScissor(LIST_X, LIST_TOP, LIST_X + LIST_WIDTH, bottom);
        for (int i = 0; i < hudEntries.size(); i++) {
            int rowTop = LIST_TOP + i * ROW_HEIGHT - scroll;
            if (rowTop + ROW_HEIGHT <= LIST_TOP || rowTop >= bottom) continue;

            XSDHUD hud = hudEntries.get(i);
            if (hud == currentSelected) {
                graphics.fill(LIST_X, rowTop, LIST_X + LIST_WIDTH, rowTop + ROW_HEIGHT - 1, 0xFF2E6DB4);
            } else if (i == hovered) {
                graphics.fill(LIST_X, rowTop, LIST_X + LIST_WIDTH, rowTop + ROW_HEIGHT - 1, 0x50FFFFFF);
            }
            graphics.text(font, fitIntoList(hud.getHudName()), LIST_X + 5, rowTop + 5,
                    hud == currentSelected ? 0xFFFFFFFF : 0xFFE0E0E0, false);
        }
        graphics.disableScissor();

        int maxScroll = maxScroll();
        if (maxScroll > 0) {
            int trackHeight = bottom - LIST_TOP;
            int contentHeight = hudEntries.size() * ROW_HEIGHT;
            int thumbHeight = Math.max(16, trackHeight * trackHeight / contentHeight);
            int thumbTop = LIST_TOP + (trackHeight - thumbHeight) * scroll / maxScroll;
            int barX = LIST_X + LIST_WIDTH - 2;
            graphics.fill(barX, LIST_TOP, barX + 2, bottom, 0x30FFFFFF);
            graphics.fill(barX, thumbTop, barX + 2, thumbTop + thumbHeight, 0xC0FFFFFF);
        }
    }

    private int listBottom() {
        return Math.max(LIST_TOP, height - BOTTOM_MARGIN);
    }

    /** 列表窄，名字太长就截断加省略号。 */
    private String fitIntoList(String name) {
        int limit = LIST_WIDTH - 9;
        if (font.width(name) <= limit) return name;
        String cut = name;
        while (!cut.isEmpty() && font.width(cut + "…") > limit) {
            cut = cut.substring(0, cut.length() - 1);
        }
        return cut + "…";
    }

    private int maxScroll() {
        return Math.max(0, hudEntries.size() * ROW_HEIGHT - (listBottom() - LIST_TOP));
    }

    /** 鼠标所在的列表行，不在列表里返回 -1。 */
    private int indexAt(double mouseX, double mouseY, int scroll) {
        if (mouseX < LIST_X || mouseX >= LIST_X + LIST_WIDTH) return -1;
        if (mouseY < LIST_TOP || mouseY >= listBottom()) return -1;
        int index = (int) ((mouseY - LIST_TOP + scroll) / ROW_HEIGHT);
        return index >= 0 && index < hudEntries.size() ? index : -1;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (super.mouseClicked(event, doubleClick)) return true;
        if (listExpanded && CustomFabricEvents.ClickType.from(event.buttonInfo()) == CustomFabricEvents.ClickType.LEFT) {
            int index = indexAt(event.x(), event.y(), Mth.clamp(listScroll, 0, maxScroll()));
            if (index >= 0) {
                currentSelected = hudEntries.get(index);
                listClickActive = true;
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)) return true;
        if (!listExpanded) return false;
        if (mouseX < LIST_X || mouseX >= LIST_X + LIST_WIDTH) return false;
        if (mouseY < LIST_TOP || mouseY >= listBottom()) return false;
        listScroll = Mth.clamp(listScroll - (int) Math.round(scrollY * ROW_HEIGHT), 0, maxScroll());
        return true;
    }

    @Override
    public void repositionElements() {
        this.layout.arrangeElements();
        if (toggleButton != null) {
            toggleButton.setPosition(LIST_X, height - 30);
        }
        listScroll = Mth.clamp(listScroll, 0, maxScroll());
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        listClickActive = false;
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseDragged(@NonNull MouseButtonEvent event, double dx, double dy) {
        if (listClickActive) return true;
        if (super.mouseDragged(event, dx, dy)) return true;
        if (currentSelected != null) {
            if (CustomFabricEvents.ClickType.from(event.buttonInfo()) == CustomFabricEvents.ClickType.LEFT) {
                XSDHUD.saveHudAppendOffset(currentSelected, (float) dx, (float) dy);
                return true;
            } else if (CustomFabricEvents.ClickType.from(event.buttonInfo()) == CustomFabricEvents.ClickType.RIGHT) {
                XSDHUD.saveHudAppendScale(currentSelected, (float) (dx + dy) / 1000);
                return true;
            }
        }
        return false;
    }
}
