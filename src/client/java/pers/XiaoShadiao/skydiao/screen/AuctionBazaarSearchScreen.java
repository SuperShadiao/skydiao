package pers.XiaoShadiao.skydiao.screen;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundSignUpdatePacket;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignTextSlot;
import pers.XiaoShadiao.skydiao.utils.ToolList;
import pers.XiaoShadiao.skydiao.utils.itemprice.PriceDataManager;
import pers.XiaoShadiao.skydiao.utils.neu.NeuItemRepository;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Bazaar / 拍卖行告示牌搜索界面。
 *
 * <p>由 {@code CustomFabricEvents.REPLACE_SCREEN} 替换原版 {@code SignEditScreen} 得到：
 * 输入框 + 可滚动的 NEU 物品建议列表（带图标和悬浮预览）。
 *
 * <p>建议列表按当前界面过滤：Bazaar 只列 Bazaar 商品，拍卖行只列拍卖行物品，
 * 两个列表互不重叠（数据未加载时不过滤）。
 *
 * <p>只有「确认」路径会发送 {@link ServerboundSignUpdatePacket}，且发送前会重新校验
 * 告示牌是否仍可使用、是否仍是带 {@code enter query} 的搜索牌、行数是否为 4；
 * Esc 或其它方式关闭界面不会发送任何数据包。
 */
public class AuctionBazaarSearchScreen extends Screen {

    public enum SearchLocation {
        AUCTION("拍卖行搜索"),
        BAZAAR("Bazaar 搜索");

        private final String title;

        SearchLocation(String title) {
            this.title = title;
        }

        public String title() {
            return title;
        }
    }

    /** 告示牌搜索词提示行，只有这种告示牌才会被替换。 */
    public static final String SEARCH_HINT = "enter query";

    private static final int MAX_RESULTS = 50;
    /** Hypixel 告示牌每行大约能容纳 15 个字符，超过则拆到第二行。 */
    private static final int MAX_LINE_LENGTH = 15;
    private static final int ROW_HEIGHT = 18;
    private static final int PADDING = 8;
    private static final int EDIT_BOX_MAX_LENGTH = 30;
    /** 列表最多占用的行数，避免在小窗口里把面板撑出屏幕。 */
    private static final int MAX_VISIBLE_ROWS = 40;
    /** 宠物显示名形如 {@code [Lvl {LVL}] Wolf}，搜索时只保留 "Wolf" */
    private static final Pattern PET_LEVEL_PREFIX = Pattern.compile("^\\s*\\[Lvl[^\\]]*\\]\\s*");
    /** 上一次确认的搜索词，Bazaar / 拍卖行分开记录，重开界面时回填 */
    private static final Map<SearchLocation, String> LAST_SEARCH = new EnumMap<>(SearchLocation.class);

    private final SignBlockEntity sign;
    private final SignTextSlot slot;
    private final String[] originalLines;
    private final SearchLocation location;
    private final NeuItemRepository repository = NeuItemRepository.INSTANCE;

    private final List<NeuItemRepository.NeuItem> results = new ArrayList<>(MAX_RESULTS);
    private final ItemStack[] resultIcons = new ItemStack[MAX_RESULTS];
    /** 列表中展示并用于搜索的名字（宠物去掉 [Lvl ...] 前缀） */
    private final String[] resultNames = new String[MAX_RESULTS];

    private EditBox searchBox;
    private int panelX;
    private int panelY;
    private int panelWidth;
    private int panelHeight;
    private int listX;
    private int listY;
    private int listWidth;
    private int listHeight;
    private int listScroll;
    private int tooltipIndex = -1;
    private ItemStack tooltipStack;
    /** 防止同一界面重复发送告示牌更新包。 */
    private boolean sending;

    public AuctionBazaarSearchScreen(SignBlockEntity sign, SignTextSlot slot, String[] originalLines, SearchLocation location) {
        super(Component.literal(location.title()));
        this.sign = sign;
        this.slot = slot;
        this.originalLines = originalLines.clone();
        this.location = location;
    }

    @Override
    protected void init() {
        repository.ensureLoaded();

        panelWidth = Math.min(360, Math.max(220, width - 40));
        panelX = (width - panelWidth) / 2;

        int boxY = 24;
        int listTop = boxY + ROW_HEIGHT + 6;
        int available = height - 16 - listTop - 22;
        listHeight = Math.max(ROW_HEIGHT * 4, Math.min(MAX_VISIBLE_ROWS * ROW_HEIGHT, available));
        panelHeight = listTop + listHeight + 22;
        panelY = Math.max(8, (height - panelHeight) / 2);

        searchBox = new EditBox(font, panelX + PADDING, panelY + boxY, panelWidth - PADDING * 2, ROW_HEIGHT,
                Component.literal("搜索物品"));
        searchBox.setMaxLength(EDIT_BOX_MAX_LENGTH);
        searchBox.setHint(Component.literal("输入物品名…"));
        searchBox.setResponder(this::refreshResults);
        addRenderableWidget(searchBox);

        listX = panelX + PADDING;
        listY = panelY + listTop;
        listWidth = panelWidth - PADDING * 2 - 6;

        searchBox.setValue(previousSearch());
        refreshResults(searchBox.getValue());
        setInitialFocus(searchBox);
    }

    /** 优先回填该界面上一次搜索过的内容，没有则沿用告示牌上已有的第一/第二行。 */
    private String previousSearch() {
        String remembered = LAST_SEARCH.get(location);
        if (remembered != null && !remembered.isBlank()) {
            return remembered;
        }
        String first = originalLines[0] == null ? "" : originalLines[0].trim();
        String second = originalLines[1] == null ? "" : originalLines[1].trim();
        if (first.isEmpty()) {
            return second;
        }
        return second.isEmpty() ? first : first + " " + second;
    }

    private void refreshResults(String value) {
        results.clear();
        Arrays.fill(resultIcons, null);
        Arrays.fill(resultNames, null);
        listScroll = 0;
        tooltipIndex = -1;
        tooltipStack = null;

        String query = value == null ? "" : value.trim();
        if (query.isEmpty()) {
            return;
        }
        Set<String> seenPets = new HashSet<>();
        for (NeuItemRepository.NeuItem item : repository.search(query, Integer.MAX_VALUE)) {
            if (results.size() >= MAX_RESULTS) {
                break;
            }
            if (!matchesLocation(item)) {
                continue;
            }
            String name = searchName(item);
            // 同一只宠物的 5 个稀有度只保留一条建议
            if (isPet(item) && location == SearchLocation.AUCTION && !seenPets.add(name)) {
                continue;
            }
            resultNames[results.size()] = name;
            resultIcons[results.size()] = repository.createItemStack(item);
            results.add(item);
        }
    }

    private static boolean isPet(NeuItemRepository.NeuItem item) {
        return item.internalName().indexOf(';') > 0;
    }

    /** 宠物显示名带 {@code [Lvl {LVL}]} 前缀，写回告示牌时要去掉。 */
    private static String searchName(NeuItemRepository.NeuItem item) {
        String name = item.cleanName();
        if (isPet(item)) {
            name = PET_LEVEL_PREFIX.matcher(name).replaceFirst("").trim();
        }
        return name.isEmpty() ? item.internalName() : name;
    }

    /** BZ 只保留 Bazaar 商品，AH 只保留拍卖行物品；对应数据未加载时不做过滤。 */
    private boolean matchesLocation(NeuItemRepository.NeuItem item) {
        String id = item.internalName();
        if (location == SearchLocation.BAZAAR) {
            return !PriceDataManager.isBazaarReady() || PriceDataManager.isBazaarItem(id);
        }
        if (!PriceDataManager.isAuctionDataReady()) {
            return true;
        }
        return PriceDataManager.isAuctionItem(id);
    }

    private boolean filteringUnavailable() {
        return location == SearchLocation.BAZAAR
                ? !PriceDataManager.isBazaarReady()
                : !PriceDataManager.isAuctionDataReady();
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        super.extractBackground(graphics, mouseX, mouseY, delta);
        graphics.fill(panelX, panelY, panelX + panelWidth, panelY + panelHeight, 0xEE1B1B1B);
        int border = 0xFF4A4A4A;
        graphics.fill(panelX, panelY, panelX + panelWidth, panelY + 1, border);
        graphics.fill(panelX, panelY + panelHeight - 1, panelX + panelWidth, panelY + panelHeight, border);
        graphics.fill(panelX, panelY, panelX + 1, panelY + panelHeight, border);
        graphics.fill(panelX + panelWidth - 1, panelY, panelX + panelWidth, panelY + panelHeight, border);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        super.extractRenderState(graphics, mouseX, mouseY, delta);
        graphics.centeredText(font, title, panelX + panelWidth / 2, panelY + PADDING, 0xFFFFC66D);

        extractResultList(graphics, mouseX, mouseY);

        String hint = filteringUnavailable()
                ? "Enter 确认 · Esc 取消 · 价格未就绪"
                : "Enter 确认 · Esc 取消";
        graphics.text(font, hint, listX, panelY + panelHeight - PADDING - 8, 0xFF888888);
    }

    private void extractResultList(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
        int first = listScroll / ROW_HEIGHT;
        int shift = listScroll % ROW_HEIGHT;

        graphics.enableScissor(listX, listY, listX + listWidth, listY + listHeight);
        for (int i = first; i < results.size(); i++) {
            int y = listY + (i - first) * ROW_HEIGHT - shift;
            if (y >= listY + listHeight) {
                break;
            }
            boolean hovered = isInside(mouseX, mouseY, listX, y, listWidth, ROW_HEIGHT);
            if (hovered) {
                graphics.fill(listX, y, listX + listWidth, y + ROW_HEIGHT, 0x33FFFFFF);
            }
            ItemStack icon = resultIcons[i];
            if (icon != null && !icon.isEmpty()) {
                graphics.item(icon, listX + 2, y + 1);
                graphics.itemDecorations(font, icon, listX + 2, y + 1);
            }
            graphics.text(font, resultNames[i], listX + 22, y + 5,
                    hovered ? 0xFFFFFFA0 : 0xFFDDDDDD);
            if (hovered) {
                graphics.setTooltipForNextFrame(font, tooltipStack(i), mouseX, mouseY);
            }
        }
        graphics.disableScissor();

        extractScrollBar(graphics);

        if (results.isEmpty()) {
            String tip;
            if (searchBox == null || searchBox.getValue().isBlank()) {
                tip = "输入物品名开始搜索";
            } else if (repository.isLoaded()) {
                tip = "没有匹配的物品，回车直接按输入内容搜索";
            } else {
                tip = "NEU 数据未加载，回车直接按输入内容搜索";
            }
            graphics.centeredText(font, tip, listX + listWidth / 2, listY + 4, 0xFF999999);
        }
    }

    private void extractScrollBar(GuiGraphicsExtractor graphics) {
        if (maxScroll() <= 0) {
            return;
        }
        int trackX = listX + listWidth + 2;
        graphics.fill(trackX, listY, trackX + 2, listY + listHeight, 0x40FFFFFF);
        int contentHeight = results.size() * ROW_HEIGHT;
        int thumbHeight = Math.max(12, listHeight * listHeight / contentHeight);
        int thumbY = listY + (listHeight - thumbHeight) * listScroll / maxScroll();
        graphics.fill(trackX, thumbY, trackX + 2, thumbY + thumbHeight, 0xFFAAAAAA);
    }

    /** 悬浮预览用的完整物品（带名称/lore），只缓存当前鼠标所在的那一条。 */
    private ItemStack tooltipStack(int index) {
        if (tooltipIndex != index || tooltipStack == null) {
            tooltipIndex = index;
            tooltipStack = repository.createDisplayStack(results.get(index));
        }
        return tooltipStack;
    }

    private int maxScroll() {
        return Math.max(0, results.size() * ROW_HEIGHT - listHeight);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        if (verticalAmount != 0 && maxScroll() > 0) {
            listScroll = Math.max(0, Math.min(maxScroll(),
                    listScroll - (int) Math.round(verticalAmount * ROW_HEIGHT)));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent click, boolean doubled) {
        if (click.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            int index = resultIndexAt(click.x(), click.y());
            if (index >= 0 && resultNames[index] != null) {
                confirm(resultNames[index]);
                return true;
            }
        }
        return super.mouseClicked(click, doubled);
    }

    private int resultIndexAt(double mouseX, double mouseY) {
        if (mouseX < listX || mouseX >= listX + listWidth || mouseY < listY || mouseY >= listY + listHeight) {
            return -1;
        }
        int index = ((int) (mouseY - listY) + listScroll) / ROW_HEIGHT;
        return index >= 0 && index < results.size() ? index : -1;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.isConfirmation()) {
            confirm(searchBox == null ? "" : searchBox.getValue());
            return true;
        }
        // Esc 交给 Screen 默认处理：直接关闭界面，不发送任何数据包
        return super.keyPressed(event);
    }

    private void confirm(String query) {
        if (sending) {
            return;
        }
        String value = query == null ? "" : query.trim();
        if (value.isEmpty()) {
            return;
        }
        sending = true;
        LAST_SEARCH.put(location, value);
        sendSignUpdate(value);
        minecraft.gui.setScreen(null);
    }

    /**
     * 写回搜索词。所有校验都集中在这里，任何一项不满足都不会发包。
     */
    private boolean sendSignUpdate(String search) {
        if (ToolList.mc.player == null || ToolList.mc.player.connection == null) {
            return false;
        }
        if (sign == null || sign.isRemoved() || slot == null) {
            return false;
        }
        if (sign.playerIsTooFarAwayToEdit(ToolList.mc.player.getUUID())) {
            return false;
        }
        if (originalLines.length != 4) {
            return false;
        }
        String line3 = originalLines[2] == null ? "" : originalLines[2];
        String line4 = originalLines[3] == null ? "" : originalLines[3];
        if (!SEARCH_HINT.equalsIgnoreCase(line4.trim())) {
            return false;
        }

        String value = search;
        // Hypixel 对以 null 开头的搜索词解析异常（如 null ovoid），加引号规避
        if (value.toLowerCase(Locale.ROOT).startsWith("null")) {
            value = "\"" + value + "\"";
        }
        String[] split = splitAcrossLines(value);
        if (split[0].isEmpty()) {
            return false;
        }

        List<String> lines = List.of(split[0], split[1], line3, line4);
        ToolList.mc.player.connection.send(new ServerboundSignUpdatePacket(sign.getBlockPos(), lines, slot));
        return true;
    }

    /** 拆成两行且不切断单词，每行最多 {@link #MAX_LINE_LENGTH} 个字符。 */
    private static String[] splitAcrossLines(String value) {
        if (value.length() <= MAX_LINE_LENGTH) {
            return new String[]{value, ""};
        }
        int index = value.lastIndexOf(' ', MAX_LINE_LENGTH);
        if (index <= 0) {
            return new String[]{value.substring(0, MAX_LINE_LENGTH), ""};
        }
        return new String[]{
                value.substring(0, index),
                value.substring(index + 1, Math.min(index + 1 + MAX_LINE_LENGTH, value.length())).trim()
        };
    }

    private static boolean isInside(int mouseX, int mouseY, int x, int y, int width, int height) {
        return mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + height;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public boolean isInGameUi() {
        return true;
    }
}
