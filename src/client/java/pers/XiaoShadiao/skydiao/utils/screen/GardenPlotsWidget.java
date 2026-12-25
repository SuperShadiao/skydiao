package pers.XiaoShadiao.skydiao.utils.screen;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;
import pers.XiaoShadiao.skydiao.config.ConfigManager;
import pers.XiaoShadiao.skydiao.eventbuslistener.AbstractListener;
import pers.XiaoShadiao.skydiao.mixin.client.MixinAbstractContainerScreenPosGetter;
import pers.XiaoShadiao.skydiao.screen.NeuItemSelectScreen;
import pers.XiaoShadiao.skydiao.utils.ToolList;
import pers.XiaoShadiao.skydiao.utils.garden.GardenPlotsCache;
import pers.XiaoShadiao.skydiao.utils.neu.NeuItemRepository;
import pers.XiaoShadiao.skydiao.utils.tab.TabReader;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 花园地皮传送面板：显示在背包界面右侧的 5×5 地皮网格 + 顶部标题 + 底部三个快捷按钮。
 *
 * <p>背景与槽位复用容器预览的配色和模组自带槽位贴图；地皮图标来自
 * Configure Plots 菜单缓存，害虫槽位由 Tab 列表的 {@code Plots:} 行实时刷新。
 */
public class GardenPlotsWidget extends AbstractWidget {

    private static final Identifier SLOT_TEXTURE =
            Identifier.fromNamespaceAndPath("skydiao", "textures/gui/storage_slot.png");
    private static final Identifier SLOT_HIGHLIGHT_FRONT =
            Identifier.withDefaultNamespace("container/slot_highlight_front");

    private static final int PANEL_WIDTH = 104;
    private static final int PANEL_HEIGHT = 132;
    private static final int GRID_X = 7;
    private static final int GRID_Y = 17;
    private static final int CELL = 18;
    private static final int BUTTON_Y = 110;
    private static final int[] BUTTON_X = {7, 43, 79};
    private static final String[] BUTTON_COMMANDS = {"/desk", "/warp garden", "/setspawn"};

    /** 害虫物品背景色，风格与稀有度染色的半透明 fill 一致。 */
    public static final int PEST_BACKGROUND = 0x66FF3B30;

    private static final long PEST_REFRESH_INTERVAL = 3_000L;

    @Nullable
    private static GardenPlotsWidget active;
    private static int pestRenderX = Integer.MIN_VALUE;
    private static int pestRenderY = Integer.MIN_VALUE;

    private final InventoryScreen parent;
    private final Set<Integer> pestSlots = new HashSet<>();
    private final ItemStack[] items = new ItemStack[GardenPlotsCache.SLOT_COUNT];
    private final ItemStack[] buttonItems = {
            new ItemStack(Items.BOOK),
            new ItemStack(Items.ENDER_EYE),
            new ItemStack(Items.BED.red())
    };

    private int itemsRevision = Integer.MIN_VALUE;
    private boolean itemsNeuLoaded;
    private long lastPestRefresh;
    private int hoveredSlot = -1;
    private int hoveredButton = -1;

    public GardenPlotsWidget(InventoryScreen parent) {
        super(0, 0, PANEL_WIDTH, PANEL_HEIGHT, Component.literal("花园地皮"));
        this.parent = parent;
        active = this;
        updatePosition();
    }

    @Nullable
    public static GardenPlotsWidget active() {
        return active;
    }

    /**
     * 面板是否挂在这个背包界面上，供 REI 排除区判断。
     */
    public boolean isAttachedTo(Screen screen) {
        return parent == screen;
    }

    public static void deactivate(GardenPlotsWidget widget) {
        if (active == widget) {
            active = null;
        }
    }

    /** 当前正在渲染的槽位物品是否是害虫地皮（供 ON_RENDER_ITEM 绘制红色背景）。 */
    public static boolean isRenderingPestItem(int x, int y) {
        return x == pestRenderX && y == pestRenderY;
    }

    private void updatePosition() {
        MixinAbstractContainerScreenPosGetter accessor = (MixinAbstractContainerScreenPosGetter) parent;
        setX(accessor.getLeftPos() + accessor.getImageWidth() + 4);
        setY(accessor.getTopPos());
    }

    @Override
    protected void extractWidgetRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        updatePosition();
        hoveredSlot = -1;
        hoveredButton = -1;

        GardenPlotsCache cache = GardenPlotsCache.INSTANCE;
        cache.ensureLoaded();
        refreshItems(cache);
        refreshPests();

        int x = getX();
        int y = getY();
        Font font = ToolList.mc.font;
        drawPanel(graphics, x, y, font);

        for (int slot = 0; slot < GardenPlotsCache.SLOT_COUNT; slot++) {
            int slotX = x + GRID_X + (slot % 5) * CELL;
            int slotY = y + GRID_Y + (slot / 5) * CELL;
            drawSlot(graphics, slotX, slotY);

            ItemStack stack = items[slot];
            boolean hovered = isInside(mouseX, mouseY, slotX, slotY, CELL);
            if (stack != null && !stack.isEmpty()) {
                boolean infested = pestSlots.contains(slot);
                if (infested) {
                    pestRenderX = slotX + 1;
                    pestRenderY = slotY + 1;
                }
                renderItem(graphics, stack, slotX + 1, slotY + 1);
                pestRenderX = Integer.MIN_VALUE;
                pestRenderY = Integer.MIN_VALUE;
            }

            if (hovered) {
                hoveredSlot = slot;
                graphics.blitSprite(RenderPipelines.GUI_TEXTURED, SLOT_HIGHLIGHT_FRONT,
                        slotX - 3, slotY - 3, 24, 24);
                List<Component> tooltip = tooltipFor(cache, slot);
                if (!tooltip.isEmpty()) {
                    graphics.setComponentTooltipForNextFrame(font, tooltip, mouseX, mouseY);
                }
            }
        }

        for (int button = 0; button < BUTTON_X.length; button++) {
            int buttonX = x + BUTTON_X[button];
            int buttonY = y + BUTTON_Y;
            drawSlot(graphics, buttonX, buttonY);
            renderItem(graphics, buttonItems[button], buttonX + 1, buttonY + 1);
            if (isInside(mouseX, mouseY, buttonX, buttonY, CELL)) {
                hoveredButton = button;
                graphics.blitSprite(RenderPipelines.GUI_TEXTURED, SLOT_HIGHLIGHT_FRONT,
                        buttonX - 3, buttonY - 3, 24, 24);
                graphics.setComponentTooltipForNextFrame(font,
                        List.of(Component.literal(buttonName(button))), mouseX, mouseY);
            }
        }
    }

    private void drawPanel(GuiGraphicsExtractor graphics, int x, int y, Font font) {
        graphics.fill(x, y, x + PANEL_WIDTH, y + PANEL_HEIGHT, 0xEE1B1B1B);
        int border = 0xFF4A4A4A;
        graphics.fill(x, y, x + PANEL_WIDTH, y + 1, border);
        graphics.fill(x, y + PANEL_HEIGHT - 1, x + PANEL_WIDTH, y + PANEL_HEIGHT, border);
        graphics.fill(x, y, x + 1, y + PANEL_HEIGHT, border);
        graphics.fill(x + PANEL_WIDTH - 1, y, x + PANEL_WIDTH, y + PANEL_HEIGHT, border);
        graphics.text(font, "地皮传送", x + 8, y + 5, 0xFFFFC66D);
    }

    private static void drawSlot(GuiGraphicsExtractor graphics, int x, int y) {
        graphics.blit(RenderPipelines.GUI_TEXTURED, SLOT_TEXTURE,
                x, y, 0, 0, CELL, CELL, CELL, CELL);
    }

    private static void renderItem(GuiGraphicsExtractor graphics, ItemStack stack, int x, int y) {
        if (ToolList.mc.player != null) {
            graphics.item(ToolList.mc.player, stack, x, y, 0);
        } else {
            graphics.item(stack, x, y);
        }
        graphics.itemDecorations(ToolList.mc.font, stack, x, y);
    }

    private static boolean isInside(int mouseX, int mouseY, int x, int y, int size) {
        return mouseX >= x && mouseX < x + size && mouseY >= y && mouseY < y + size;
    }

    private void refreshItems(GardenPlotsCache cache) {
        NeuItemRepository.INSTANCE.ensureLoaded();
        boolean neuLoaded = NeuItemRepository.INSTANCE.isLoaded();
        if (cache.revision() == itemsRevision && neuLoaded == itemsNeuLoaded) {
            return;
        }
        itemsRevision = cache.revision();
        itemsNeuLoaded = neuLoaded;
        for (int slot = 0; slot < items.length; slot++) {
            items[slot] = cache.itemFor(slot);
        }
    }

    private void refreshPests() {
        long now = System.currentTimeMillis();
        if (now - lastPestRefresh < PEST_REFRESH_INTERVAL) {
            return;
        }
        lastPestRefresh = now;
        pestSlots.clear();
        for (String line : TabReader.getNoColorLines()) {
            if (!line.startsWith("Plots:")) {
                continue;
            }
            String[] parts = line.split(":", 2);
            if (parts.length < 2) {
                continue;
            }
            for (String value : parts[1].split(",")) {
                try {
                    int slot = GardenPlotsCache.slotForPlot(Integer.parseInt(value.trim()));
                    if (slot >= 0) {
                        pestSlots.add(slot);
                    }
                } catch (NumberFormatException ignored) {
                }
            }
            break;
        }
    }

    private List<Component> tooltipFor(GardenPlotsCache cache, int slot) {
        List<Component> lines = new ArrayList<>();
        if (slot == GardenPlotsCache.BARN_SLOT) {
            lines.add(Component.literal("The Barn"));
            lines.add(Component.empty());
            lines.add(Component.literal("§e左键传送"));
            return lines;
        }
        GardenPlotsCache.GardenPlot plot = cache.plot(slot);
        if (plot == null) {
            return List.of();
        }
        lines.add(Component.literal(plot.name()));
        if (pestSlots.contains(slot)) {
            lines.add(Component.literal("有害虫!").withStyle(ChatFormatting.RED, ChatFormatting.BOLD));
        }
        lines.add(Component.empty());
        lines.add(Component.literal("§e左键传送§7 · 右键选择图标"));
        if (plot.customIcon() != null) {
            lines.add(Component.literal("§7Shift+右键恢复默认图标"));
        }
        return lines;
    }

    private static String buttonName(int button) {
        return switch (button) {
            case 0 -> "打开花园桌面 §7(/desk)";
            case 1 -> "返回花园出生点 §7(/warp garden)";
            default -> "设置花园出生点 §7(/setspawn)";
        };
    }

    @Override
    public void onClick(MouseButtonEvent click, boolean doubled) {
        if (hoveredButton >= 0) {
            runCommand(BUTTON_COMMANDS[hoveredButton]);
            return;
        }
        if (hoveredSlot < 0) {
            return;
        }

        if (click.button() == InputConstants.MOUSE_BUTTON_RIGHT) {
            GardenPlotsCache cache = GardenPlotsCache.INSTANCE;
            if (hoveredSlot == GardenPlotsCache.BARN_SLOT) {
                return;
            }
            if (cache.plot(hoveredSlot) == null) {
                return;
            }
            if (click.hasShiftDown()) {
                cache.setCustomIcon(hoveredSlot, null);
                return;
            }
            int slot = hoveredSlot;
            ToolList.mc.gui.setScreen(new NeuItemSelectScreen(parent, "选择地皮图标",
                    item -> cache.setCustomIcon(slot, item.internalName())));
            return;
        }

        if (click.button() != InputConstants.MOUSE_BUTTON_LEFT) {
            return;
        }
        if (hoveredSlot == GardenPlotsCache.BARN_SLOT) {
            teleport("barn");
            return;
        }
        GardenPlotsCache.GardenPlot plot = GardenPlotsCache.INSTANCE.plot(hoveredSlot);
        if (plot != null) {
            teleport(plot.name());
        }
    }

    private void teleport(String plotName) {
        if (ConfigManager.gardenPlotsCloseScreen.getValue()) {
            Screen screen = ToolList.mc.gui.screen();
            if(screen != null) {
                screen.onClose();
            }
        }
        runCommand("/plottp " + plotName);
    }

    private static void runCommand(String command) {
        AbstractListener.delayTickExecutor.delayExec(() -> ToolList.sendChatMessage(command), 1);
    }

    @Override
    protected boolean isValidClickButton(MouseButtonInfo buttonInfo) {
        return buttonInfo.button() == InputConstants.MOUSE_BUTTON_LEFT
                || buttonInfo.button() == InputConstants.MOUSE_BUTTON_RIGHT;
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput builder) {
    }
}
