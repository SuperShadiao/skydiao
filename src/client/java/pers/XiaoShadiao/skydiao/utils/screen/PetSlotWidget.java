package pers.XiaoShadiao.skydiao.utils.screen;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import pers.XiaoShadiao.skydiao.mixin.client.MixinAbstractContainerScreenPosGetter;
import pers.XiaoShadiao.skydiao.utils.ToolList;
import pers.XiaoShadiao.skydiao.utils.pet.PetCache;

import java.util.List;

/**
 * 装备槽下方的宠物槽：展示当前宠物，点击打开宠物菜单。
 */
public class PetSlotWidget extends AbstractWidget {

    private static final int SIZE = EquipmentSlotWidget.SIZE;

    private final AbstractContainerScreen<?> parent;

    public PetSlotWidget(AbstractContainerScreen<?> parent) {
        super(0, 0, SIZE, SIZE, Component.empty());
        this.parent = parent;
    }

    @Override
    public void extractWidgetRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        // 打开配方书会移动背包界面，所以每帧更新位置
        MixinAbstractContainerScreenPosGetter accessor = (MixinAbstractContainerScreenPosGetter) parent;
        int panelX = accessor.getLeftPos() - EquipmentSlotWidget.PANEL_WIDTH;
        int panelY = accessor.getTopPos() + EquipmentSlotWidget.PANEL_TOP + EquipmentSlotWidget.PANEL_HEIGHT;
        setX(panelX + 3);
        setY(panelY + 3);

        EquipmentSlotWidget.drawPanel(graphics, panelX, panelY, panelX + EquipmentSlotWidget.PANEL_WIDTH, panelY + SIZE + 6);
        graphics.blitSprite(RenderPipelines.GUI_TEXTURED, EquipmentSlotWidget.SLOT_TEXTURE, getX(), getY(), SIZE, SIZE);

        boolean hovered = mouseX >= getX() && mouseX < getX() + SIZE && mouseY >= getY() && mouseY < getY() + SIZE;
        if (hovered) {
            graphics.fill(getX(), getY(), getX() + SIZE, getY() + SIZE, 0x40FFFFFF);
        }

        PetCache.Pet pet = PetCache.INSTANCE.current();
        if (pet != null) {
            graphics.fakeItem(pet.stack(), getX() + 1, getY() + 1);
        }
        if (!hovered) {
            return;
        }
        if (pet != null) {
            graphics.setTooltipForNextFrame(ToolList.mc.font, pet.stack(), mouseX, mouseY);
        } else {
            graphics.setComponentTooltipForNextFrame(ToolList.mc.font, List.of(
                    Component.literal("宠物").withStyle(ChatFormatting.GRAY),
                    Component.literal("没有显示? 点击打开宠物菜单同步").withStyle(ChatFormatting.DARK_GRAY)
            ), mouseX, mouseY);
        }
    }

    @Override
    public void onClick(MouseButtonEvent click, boolean doubled) {
        ToolList.sendChatMessage("/petsmenu");
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput builder) {
    }
}
