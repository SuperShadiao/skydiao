package pers.XiaoShadiao.skydiao.compat.rei;

import me.shedaniel.math.Point;
import me.shedaniel.math.Rectangle;
import me.shedaniel.rei.api.client.gui.Renderer;
import me.shedaniel.rei.api.client.gui.widgets.Label;
import me.shedaniel.rei.api.client.gui.widgets.Slot;
import me.shedaniel.rei.api.client.gui.widgets.Widget;
import me.shedaniel.rei.api.client.gui.widgets.Widgets;
import me.shedaniel.rei.api.client.registry.display.DisplayCategory;
import me.shedaniel.rei.api.common.category.CategoryIdentifier;
import me.shedaniel.rei.api.common.util.EntryStacks;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;

/**
 * “Reforge”分类：输入物品 + Reforge 石头/铁砧 → 带前缀名的输出物品，右侧按稀有度列出属性。
 */
public class ReforgeCategory implements DisplayCategory<ReforgeDisplay> {

    private static final ItemStack ICON = new ItemStack(Items.ANVIL);
    private static final int MAX_STAT_LINES = 6;

    @Override
    public CategoryIdentifier<? extends ReforgeDisplay> getCategoryIdentifier() {
        return CategoryIdentifier.of(ReforgeDisplay.CATEGORY_ID);
    }

    @Override
    public Component getTitle() {
        return Component.literal("Reforge");
    }

    @Override
    public Renderer getIcon() {
        return EntryStacks.of(ICON);
    }

    @Override
    public int getDisplayHeight() {
        return 96;
    }

    @Override
    public int getDisplayWidth(ReforgeDisplay display) {
        return 168;
    }

    @Override
    public List<Widget> setupDisplay(ReforgeDisplay display, Rectangle bounds) {
        List<Widget> widgets = new ArrayList<>();
        widgets.add(Widgets.createRecipeBase(bounds));

        int centerY = bounds.getY() + bounds.getHeight() / 2 - 8;
        int inputX = bounds.getX() + 10;
        int middleX = inputX + 24;
        int outputX = middleX + 24;

        Slot input = Widgets.createSlot(new Point(inputX, centerY))
                .backgroundEnabled(true)
                .entries(display.getInputEntries().isEmpty()
                        ? List.of()
                        : display.getInputEntries().getFirst());
        input.markInput();
        widgets.add(input);

        ItemStack stone = display.stoneStack();
        Slot middle = Widgets.createSlot(new Point(middleX, centerY - 10))
                .backgroundEnabled(true)
                .entry(stone.isEmpty() ? EntryStacks.of(Items.ANVIL) : EntryStacks.of(stone));
        middle.markInput();
        widgets.add(middle);

        Slot output = Widgets.createSlot(new Point(outputX, centerY))
                .backgroundEnabled(true)
                .entries(display.getOutputEntries().isEmpty()
                        ? List.of()
                        : display.getOutputEntries().getFirst());
        output.markOutput();
        widgets.add(output);

        List<Component> statLines = display.statLines();
        int lines = Math.min(statLines.size(), MAX_STAT_LINES);
        int textX = outputX + 22;
        for (int i = 0; i < lines; i++) {
            widgets.add(Widgets.createLabel(
                            new Point(textX, bounds.getY() + 10 + i * 11),
                            statLines.get(i))
                    .horizontalAlignment(Label.LEFT_ALIGNED));
        }

        widgets.add(Widgets.createLabel(
                new Point(bounds.getCenterX(), bounds.getY() + bounds.getHeight() - 13),
                Component.literal(display.footerText()).withStyle(ChatFormatting.GRAY)
        ));
        return widgets;
    }
}
