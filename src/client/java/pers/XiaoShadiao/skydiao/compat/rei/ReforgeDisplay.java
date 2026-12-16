package pers.XiaoShadiao.skydiao.compat.rei;

import me.shedaniel.rei.api.common.category.CategoryIdentifier;
import me.shedaniel.rei.api.common.display.Display;
import me.shedaniel.rei.api.common.display.DisplaySerializer;
import me.shedaniel.rei.api.common.entry.EntryIngredient;
import me.shedaniel.rei.api.common.util.EntryStacks;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import pers.XiaoShadiao.skydiao.utils.neu.NeuItemRepository;
import pers.XiaoShadiao.skydiao.utils.neu.Reforge;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Reforge 条目：输入物品（或某前缀可打的一批物品）→ 带前缀名的输出物品。
 *
 * <p>{@link #subject()} 为 null 时表示这是从 Reforge 石头进入的用途视图。</p>
 */
public class ReforgeDisplay implements Display {

    public static final Identifier CATEGORY_ID = Identifier.fromNamespaceAndPath("skydiao", "reforge");

    /** 石头用途视图里输入槽最多展示多少个物品，避免整类物品塞进一个槽位。 */
    private static final int MAX_ELIGIBLE_INPUTS = 24;

    private final Reforge reforge;
    private final NeuItemRepository.NeuItem subject;
    private final List<ItemStack> inputs;
    private final List<ItemStack> outputs;
    private final String displayRarity;

    public ReforgeDisplay(Reforge reforge, NeuItemRepository.NeuItem subject) {
        this.reforge = reforge;
        this.subject = subject;

        List<NeuItemRepository.NeuItem> inputItems = new ArrayList<>();
        if (subject != null) {
            inputItems.add(subject);
        } else {
            inputItems.addAll(NeuItemRepository.INSTANCE.eligibleItems(reforge, MAX_ELIGIBLE_INPUTS));
        }
        this.displayRarity = inputItems.isEmpty() ? null : inputItems.getFirst().rarity();

        List<ItemStack> inputStacks = new ArrayList<>(inputItems.size());
        List<ItemStack> outputStacks = new ArrayList<>(inputItems.size());
        for (NeuItemRepository.NeuItem item : inputItems) {
            ItemStack input = NeuItemRepository.INSTANCE.createDisplayStack(item);
            if (input.isEmpty()) {
                continue;
            }
            inputStacks.add(input);
            outputStacks.add(reforged(input, item));
        }
        this.inputs = List.copyOf(inputStacks);
        this.outputs = List.copyOf(outputStacks);
    }

    private ItemStack reforged(ItemStack input, NeuItemRepository.NeuItem item) {
        ItemStack stack = input.copy();
        MutableComponent name = Component.literal(reforge.reforgeName() + " ")
                .withStyle(Reforge.rarityColor(item.rarity()))
                .append(stack.getHoverName());
        stack.set(DataComponents.CUSTOM_NAME, name);
        return stack;
    }

    public Reforge reforge() {
        return reforge;
    }

    public NeuItemRepository.NeuItem subject() {
        return subject;
    }

    public ItemStack stoneStack() {
        if (reforge.stoneId() == null) {
            return ItemStack.EMPTY;
        }
        return NeuItemRepository.INSTANCE.find(reforge.stoneId())
                .map(NeuItemRepository.INSTANCE::createDisplayStack)
                .orElse(ItemStack.EMPTY);
    }

    public String displayRarity() {
        return displayRarity;
    }

    /**
     * 当前展示稀有度下的属性行，例如 {@code ☠ Crit Damage: +30}。
     */
    public List<Component> statLines() {
        Map<String, Double> stats = reforge.statsFor(displayRarity);
        List<Component> lines = new ArrayList<>(stats.size());
        for (Map.Entry<String, Double> entry : stats.entrySet()) {
            Double value = entry.getValue();
            if (value == null) {
                continue;
            }
            lines.add(Component.literal(statName(entry.getKey()) + ": ").withStyle(ChatFormatting.GRAY)
                    .append(Component.literal(formatNumber(value))
                            .withStyle(value >= 0 ? ChatFormatting.GREEN : ChatFormatting.RED)));
        }
        return lines;
    }

    /**
     * 底部说明：石头前缀显示当前稀有度的铁匠花费，基础前缀显示“铁匠处可打”。
     */
    public String footerText() {
        if (!reforge.isStone()) {
            return "基础前缀 · 铁匠处可打";
        }
        Double cost = reforge.costFor(displayRarity);
        if (cost == null) {
            return "Reforge 石头";
        }
        return String.format(Locale.ENGLISH, "%,.0f Coins", cost);
    }

    private static String statName(String statId) {
        String[] segments = statId.split("_");
        StringBuilder builder = new StringBuilder(statId.length());
        for (String segment : segments) {
            if (segment.isEmpty()) {
                continue;
            }
            if (!builder.isEmpty()) {
                builder.append(' ');
            }
            builder.append(Character.toUpperCase(segment.charAt(0))).append(segment.substring(1));
        }
        return builder.toString();
    }

    private static String formatNumber(double value) {
        String sign = value >= 0 ? "+" : "-";
        double absolute = Math.abs(value);
        if (Math.abs(absolute - Math.rint(absolute)) < 1e-6) {
            return sign + String.format(Locale.ENGLISH, "%d", (long) Math.rint(absolute));
        }
        return sign + String.format(Locale.ENGLISH, "%.1f", absolute);
    }

    @Override
    public List<EntryIngredient> getInputEntries() {
        return inputs.isEmpty()
                ? List.of()
                : List.of(EntryIngredient.of(inputs.stream().map(EntryStacks::of).toList()));
    }

    @Override
    public List<EntryIngredient> getOutputEntries() {
        return outputs.isEmpty()
                ? List.of()
                : List.of(EntryIngredient.of(outputs.stream().map(EntryStacks::of).toList()));
    }

    @Override
    public CategoryIdentifier<?> getCategoryIdentifier() {
        return CategoryIdentifier.of(CATEGORY_ID);
    }

    @Override
    public Optional<Identifier> getDisplayLocation() {
        return Optional.empty();
    }

    @Override
    public DisplaySerializer<? extends Display> getSerializer() {
        return null;
    }
}
