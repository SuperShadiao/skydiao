package pers.XiaoShadiao.skydiao.utils.screen;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import pers.XiaoShadiao.skydiao.mixin.client.MixinAbstractContainerScreenPosGetter;
import pers.XiaoShadiao.skydiao.utils.ToolList;
import pers.XiaoShadiao.skydiao.utils.equipment.EquipmentCache;

/**
 * 背包界面盔甲栏左侧的装备槽位：只读展示缓存的装备，点击打开 {@code /equipment}。
 */
public class EquipmentSlotWidget extends AbstractWidget {

    static final int SIZE = 18;
    static final int PANEL_WIDTH = 24;
    static final int PANEL_TOP = 6;
    static final int PANEL_HEIGHT = EquipmentCache.SLOT_COUNT * SIZE + 6;
    static final Identifier SLOT_TEXTURE = Identifier.withDefaultNamespace("container/slot");

    private final AbstractContainerScreen<?> parent;
    private final int index;

    public EquipmentSlotWidget(AbstractContainerScreen<?> parent, int index) {
        super(0, 0, SIZE, SIZE, Component.empty());
        this.parent = parent;
        this.index = index;
    }

    @Override
    public void extractWidgetRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        updateCoordinates();

        // 4 个槽位共用一块面板，只由第一个槽位绘制，避免重复画 4 次。
        if (index == 0) {
            renderPanel(graphics);
        }
        graphics.blitSprite(RenderPipelines.GUI_TEXTURED, SLOT_TEXTURE, getX(), getY(), SIZE, SIZE);

        ItemStack stack = EquipmentCache.INSTANCE.get(index);
        boolean hovered = isInside(mouseX, mouseY);
        if (hovered) {
            graphics.fill(getX(), getY(), getX() + SIZE, getY() + SIZE, 0x40FFFFFF);
        }
        if (!stack.isEmpty() && ToolList.mc.player != null) {
            graphics.item(ToolList.mc.player, stack, getX() + 1, getY() + 1, 0);
        }

        if (hovered) {
            if (!stack.isEmpty()) {
                graphics.setTooltipForNextFrame(ToolList.mc.font, stack, mouseX, mouseY);
            } else {
                graphics.setTooltipForNextFrame(
                        ToolList.mc.font,
                        Component.literal(EquipmentCache.slotName(index)).withStyle(ChatFormatting.GRAY),
                        mouseX,
                        mouseY
                );
            }
        }
    }

    @Override
    public void onClick(MouseButtonEvent click, boolean doubled) {
        ToolList.sendChatMessage("/equipment");
    }

    /**
     * 槽位背后的面板：原版 GUI 的浅灰底 + 左上亮边/右下暗边，与背包贴图风格一致。
     */
    private void renderPanel(GuiGraphicsExtractor graphics) {
        MixinAbstractContainerScreenPosGetter accessor = (MixinAbstractContainerScreenPosGetter) parent;
        int x0 = accessor.getLeftPos() - PANEL_WIDTH;
        int y0 = accessor.getTopPos() + PANEL_TOP;
        drawPanel(graphics, x0, y0, x0 + PANEL_WIDTH, y0 + PANEL_HEIGHT);
    }

    static void drawPanel(GuiGraphicsExtractor graphics, int x0, int y0, int x1, int y1) {
        graphics.fill(x0, y0, x1, y1, 0xFFC6C6C6);
        graphics.fill(x0, y0, x1, y0 + 1, 0xFFFFFFFF);
        graphics.fill(x0, y0, x0 + 1, y1, 0xFFFFFFFF);
        graphics.fill(x0, y1 - 1, x1, y1, 0xFF555555);
        graphics.fill(x1 - 1, y0, x1, y1, 0xFF555555);
    }

    private boolean isInside(int mouseX, int mouseY) {
        return mouseX >= getX() && mouseX < getX() + SIZE
                && mouseY >= getY() && mouseY < getY() + SIZE;
    }

    private void updateCoordinates() {
        MixinAbstractContainerScreenPosGetter accessor = (MixinAbstractContainerScreenPosGetter) parent;
        // 盔甲栏在 x=8，左侧没有空间，因此贴在 GUI 左边界外一列；面板宽 24，槽位留 3px 边距。
        setX(accessor.getLeftPos() - 21);
        setY(accessor.getTopPos() + 8 + index * 18);
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput builder) {
    }
}
