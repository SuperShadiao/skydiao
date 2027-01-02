package pers.XiaoShadiao.skydiao.eventbuslistener.dungeon;

import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.ints.IntSet;
import it.unimi.dsi.fastutil.objects.Object2IntArrayMap;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import pers.XiaoShadiao.skydiao.config.ConfigManager;
import pers.XiaoShadiao.skydiao.eventbuslistener.AbstractListener;
import pers.XiaoShadiao.skydiao.eventbuslistener.IDungeonListener;
import pers.XiaoShadiao.skydiao.fabriccustomevent.CustomFabricEvents;
import pers.XiaoShadiao.skydiao.screen.F7TerminalScreen;
import pers.XiaoShadiao.skydiao.utils.StatusManager;
import pers.XiaoShadiao.skydiao.utils.ToolList;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class F7AutoTerminal extends AbstractListener implements IDungeonListener {

    private final List<Item> CHANGE_COLOR_LIST = List.of(
            Items.STAINED_GLASS_PANE.orange(),
            Items.STAINED_GLASS_PANE.yellow(),
            Items.STAINED_GLASS_PANE.green(),
            Items.STAINED_GLASS_PANE.blue(),
            Items.STAINED_GLASS_PANE.red()
    );

    private int clickedCounter = 0;

    private int calcChangeColorLowestDistance(Item from, Item to) {
        // AI生成。
        int fromIndex = CHANGE_COLOR_LIST.indexOf(from);
        int toIndex = CHANGE_COLOR_LIST.indexOf(to);
        
        if (fromIndex == -1 || toIndex == -1) {
            return 0; // Return 0 if either item is not in the list
        }
        
        int size = CHANGE_COLOR_LIST.size();
        int directDistance = toIndex - fromIndex;
        int wrapDistance;
        
        if (directDistance > 0) {
            wrapDistance = directDistance - size;
        } else {
            wrapDistance = directDistance + size;
        }
        
        // Calculate absolute values to determine which is shorter
        if (Math.abs(directDistance) <= Math.abs(wrapDistance)) {
            return directDistance;
        } else {
            return wrapDistance;
        }
    }

    private TerminalType currentTerminal;

    private long openScreenTime;

    private record Click(boolean addBlacklistAfterClick, int containerId, Slot slot, boolean rightClick) {
        public Click(boolean addBlacklistAfterClick, int containerId, Slot slot) {
            this(addBlacklistAfterClick, containerId, slot, false);
        }
    }

    private Click pendingClick;
    private Click lastClick;
    private long lastClickTime;
    private final IntSet blacklistedSlots = new IntOpenHashSet();

    @Override
    public String getListenerName() {
        return "F7AutoTerminal";
    }

    @Override
    public void registerListeners() {
        ScreenEvents.AFTER_INIT.register(this::afterScreenInit);
        CustomFabricEvents.REPLACE_SCREEN.register(this::replaceScreen);
        ClientTickEvents.START_CLIENT_TICK.register(this::onClientTick);
        ClientReceiveMessageEvents.GAME.register(this::onChat);
        ClientReceiveMessageEvents.GAME_CANCELED.register(this::onChat);
    }

    private Screen replaceScreen(Screen screen) {
        if(ConfigManager.dungeonf7termui.getValue() && screen instanceof ContainerScreen screen1) {
            for (TerminalType value : TerminalType.values()) {
                if (value.testScreen(this, screen)) {
                    return new F7TerminalScreen(screen1.getMenu(), mc.player.getInventory(), screen1.getTitle(), value, ConfigManager.dungeonf7autoterm.getValue());
                }
            }
        }
        return null;
    }

    private void onChat(Component component, boolean b) {
        if (!ConfigManager.dungeonf7autoterm.getValue() || lastClick == null) return;
        String message = ToolList.getInstance().deleteColorCode(component.getString());
        if("Already selected!".equals(message)) {
            blacklistedSlots.add(lastClick.slot.index);
        }
    }

    private int currentMelodyLine;

    private boolean hasMelodyProgressMessages() {
        for (var message : ConfigManager.dungeonf7msgbotmelody) {
            if (!message.getValue().isBlank()) return true;
        }
        return false;
    }

    private void clearAutoClicks() {
        pendingClick = null;
        lastClick = null;
        clickedCounter = 0;
        blacklistedSlots.clear();
    }

    private void onClientTick(Minecraft mc) {
        if (currentTerminal == null) return;
        boolean autoClick = ConfigManager.dungeonf7autoterm.getValue();
        if (!autoClick) {
            clearAutoClicks();
            if (currentTerminal != TerminalType.MELODY || !hasMelodyProgressMessages()) {
                currentTerminal = null;
                return;
            }
        }
        if(mc.player == null || mc.level == null || !(mc.gui.screen() instanceof AbstractContainerScreen<?> containerScreen)) {
            if(currentTerminal == TerminalType.MELODY && mc.gui.screen() == null) {
                if(currentMelodyLine == 2) {
                    sendDungeonF7ChatMessage(ConfigManager.dungeonf7msgbotmelody[3].getValue());
                } else if(currentMelodyLine == 1 && enableNoForceDelayClick()) {
                    sendDungeonF7ChatMessage(ConfigManager.dungeonf7msgbotmelody[2].getValue());
                }
            }
            clearAutoClicks();
            currentTerminal = null;
            return;
        }
        if(System.currentTimeMillis() - openScreenTime < 350) {
            return;
        }

        if(!(containerScreen.getMenu() instanceof ChestMenu menu)) return;
        ItemStack carriedItem = menu.getCarried();      // 牢地服务器喜欢Lag, 所以判断这个东西避免频繁发包

        if(currentTerminal != null) {
            if (carriedItem.isEmpty()) {
                clickedCounter = 0;
            }
            if (carriedItem.isEmpty() || (clickedCounter <= 1 && enableNoForceDelayClick())) {
                if (currentTerminal == TerminalType.MELODY) {
                    updateMelody(menu, autoClick);
                    return;
                }
                List<Slot> slots1 = menu.slots.stream().filter(slot -> slot.container != mc.player.getInventory()).toList();
                switch (currentTerminal) {
                    case ON_OFF -> {
                        for (Slot slot : slots1) {
                            if (slot.getItem().getItem() == Items.STAINED_GLASS_PANE.red() && !blacklistedSlots.contains(slot.index)) {
                                pendingClick = new Click(true, menu.containerId, slot);
                                break;
                            }
                        }
                    }
                    case START_WITH -> {
                        if (ToolList.getInstance().stringHasContext(currentTerminal.arg)) {
                            for (Slot slot : slots1) {
                                ItemStack item = slot.getItem();
                                if (item.getHoverName() != null) {
                                    String s = ToolList.getInstance().deleteColorCode(item.getHoverName().getString());
                                    if (s.toLowerCase().startsWith(currentTerminal.arg.toLowerCase())
                                            && (enableNoForceDelayClick() || !ToolList.hasGlint(item))
                                            && !blacklistedSlots.contains(slot.index)
                                    ) {
                                        pendingClick = new Click(true, menu.containerId, slot);
                                        break;
                                    }
                                }
                            }
                        }
                    }
                    case CLICK_ORDER -> {
                        slots1.stream().filter(slot -> slot.getItem().getItem() == Items.STAINED_GLASS_PANE.red() && (!enableNoForceDelayClick() || !blacklistedSlots.contains(slot.index))).min(Comparator.comparingInt(slot -> slot.getItem().getCount())).ifPresent(slot -> {
                            pendingClick = new Click(true, menu.containerId, slot);
                        });
                    }
                    case CHANGE_COLOR -> {
                        List<Slot> changeColorSlots = new ArrayList<>();
                        for (Slot slot : slots1) {
                            if (CHANGE_COLOR_LIST.contains(slot.getItem().getItem())) {
                                changeColorSlots.add(slot);
                            }
                        }
                        Optional<Item> minColor = CHANGE_COLOR_LIST.stream().min(Comparator.comparingInt(v -> changeColorSlots.stream().mapToInt(slot -> Math.abs(calcChangeColorLowestDistance(slot.getItem().getItem(), v))).sum()));
                        if (minColor.isPresent()) {
                            Object2IntMap<Slot> pendingClicks = new Object2IntArrayMap<>();
                            for (Slot slot : slots1) {
                                int count = calcChangeColorLowestDistance(slot.getItem().getItem(), minColor.get());
                                if (count != 0) {
//                                    pendingClick = new Click(menu.containerId, slot, count < 0);
//                                    break;
                                    pendingClicks.put(slot, count);
                                }
                            }
                            if(pendingClicks.size() > 1 && pendingClick != null) {
                                pendingClicks.removeInt(pendingClick.slot);
                            }
                            if(!pendingClicks.isEmpty()) {
                                Slot next = pendingClicks.keySet().iterator().next();
                                pendingClick = new Click(false, menu.containerId, next, pendingClicks.getInt(next) < 0);
                            }
                        }
                    }
                    case CHOOSE_COLOR -> {
                        if (ToolList.getInstance().stringHasContext(currentTerminal.arg)) {
                            String colorRaw = currentTerminal.arg;
                            colorRaw = colorRaw.replace("SILVER", "LIGHT GRAY");
                            String colorUpperCase = colorRaw.toUpperCase();
                            String colorItemID = colorUpperCase.replace(" ", "_");
                            Optional<DyeColor> dye = Arrays.stream(DyeColor.values()).filter(v -> v.name().equalsIgnoreCase(colorItemID)).findFirst();
                            if (dye.isPresent()) {
                                for (Slot slot : slots1) {
                                    ItemStack item = slot.getItem();
                                    String s = ToolList.getInstance().deleteColorCode(item.getHoverName().getString());
                                    String itemUpCase = s.toUpperCase();

                                    if ((enableNoForceDelayClick() || !ToolList.hasGlint(item))
                                            && !blacklistedSlots.contains(slot.index)
                                            && item.getItem() != Items.STAINED_GLASS_PANE.black()
                                            && (itemUpCase.startsWith(colorUpperCase) || itemUpCase.endsWith(colorUpperCase) || (item.getItem().getDescriptionId().contains(colorItemID.toLowerCase()) && !item.getItem().getDescriptionId().contains("_" + colorItemID.toLowerCase()))
                                            || matchesSpecialCase(dye.get(), item))) {
                                        pendingClick = new Click(true, menu.containerId, slot);
                                        break;
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Melody 播报独立于自动点击，只需读取顶行和目标列。
    private void updateMelody(ChestMenu menu, boolean autoClick) {
        for (int col = 0; col < 9; col++) {
            if (menu.slots.get(col).getItem().getItem() != Items.STAINED_GLASS_PANE.magenta()) continue;
            for (int row = 0; row < menu.getRowCount(); row++) {
                Item pane = menu.slots.get(row * 9 + col).getItem().getItem();
                boolean aligned = pane == Items.STAINED_GLASS_PANE.lime();
                if (!aligned && pane != Items.STAINED_GLASS_PANE.red()) continue;
                int line = Mth.clamp(row - 2, -1, 2);
                if (currentMelodyLine != line) {
                    currentMelodyLine = line;
                    if (line >= 0) sendDungeonF7ChatMessage(ConfigManager.dungeonf7msgbotmelody[line].getValue());
                }
                if (aligned) {
                    Slot button = menu.slots.get(row * 9 + 7);
                    if (button.getItem().getItem() == Items.DYED_TERRACOTTA.lime()) {
                        if (autoClick) pendingClick = new Click(false, menu.containerId, button);
                        return;
                    }
                }
            }
            return;
        }
    }

    private boolean enableNoForceDelayClick() {
        return true;
    }

    private boolean matchesSpecialCase(DyeColor color, ItemStack item) {
        return switch (color) {
            case DyeColor.BLACK -> item.getItem() == Items.INK_SAC;
            case DyeColor.BLUE -> item.getItem() == Items.LAPIS_LAZULI;
            case DyeColor.BROWN -> item.getItem() == Items.COCOA_BEANS;
            case DyeColor.WHITE -> item.getItem() == Items.BONE_MEAL || item.getItem() == Items.WOOL.white();
            case DyeColor.GREEN -> item.getItem() == Items.CACTUS;
            case DyeColor.RED -> item.getItem() == Items.POPPY;
            case DyeColor.YELLOW -> item.getItem() == Items.DANDELION;
            default -> false;
        };
    }

    private void afterScreenInit(Minecraft mc, Screen screen, int scaledWidth, int scaledHeight) {
        boolean autoClick = ConfigManager.dungeonf7autoterm.getValue();
        TerminalType detected = null;
        if (autoClick) {
            for (TerminalType type : TerminalType.values()) {
                if (type.testScreen(this, screen)) {
                    detected = type;
                    break;
                }
            }
        } else if (screen instanceof AbstractContainerScreen<?> && StatusManager.get().isInDungeon()
                && (!ConfigManager.dungeonf7msgbotmelodystart.getValue().isBlank() || hasMelodyProgressMessages())
                && TerminalType.MELODY.testScreen(this, screen)) {
            detected = TerminalType.MELODY;
        }
        if (!autoClick || detected != currentTerminal) clearAutoClicks();
        if (detected != null && detected != currentTerminal) {
            openScreenTime = System.currentTimeMillis();
            if (detected == TerminalType.MELODY) {
                openScreenTime += 150;
                currentMelodyLine = -1;
                sendDungeonF7ChatMessage(ConfigManager.dungeonf7msgbotmelodystart.getValue());
            }
        }
        currentTerminal = detected;
        pendingClick = null;
        if (autoClick && detected != null) {
            ScreenEvents.afterExtract(screen).register(this::afterScreenRender);
        }
    }

    private void afterScreenRender(Screen screen, GuiGraphicsExtractor guiGraphics, int width, int height, float deltaTick) {
        if (!ConfigManager.dungeonf7autoterm.getValue()) return;
        if (currentTerminal == TerminalType.MELODY && System.currentTimeMillis() - lastClickTime < 1000 &&
                Optional.ofNullable(lastClick).map(Click::slot).map(s -> s.index).equals(Optional.ofNullable(pendingClick).map(Click::slot).map(s -> s.index))) {
            pendingClick = null;
            return;
        }
        int delay = Math.max(80, ConfigManager.dungeonf7autotermclickdelay.getValue());
        if (System.currentTimeMillis() - lastClickTime > ToolList.getInstance().random.nextInt(100) + delay) {
            if(pendingClick != null) {
                Click temp = lastClick = pendingClick;
                pendingClick = null;
                lastClickTime = System.currentTimeMillis();

                clickedCounter++;
                logger.info("Clicked Slot " + temp.slot.index);
                if(mc.gameMode != null && mc.player != null) {
                    if(!(screen instanceof F7TerminalScreen f7TerminalScreen)) {
                        mc.gameMode.handleContainerInput(temp.containerId, temp.slot.index, temp.rightClick ? 1 : 0, ContainerInput.PICKUP, mc.player);
                    } else {
                        f7TerminalScreen.clickSlot(temp.slot, temp.rightClick ? 1 : 0);
                    }
                }
                if(temp.addBlacklistAfterClick) blacklistedSlots.add(temp.slot.index);
            } else {
                if(enableNoForceDelayClick() && System.currentTimeMillis() - lastClickTime > 500 + delay && !blacklistedSlots.isEmpty()) {
                    blacklistedSlots.clear();
                    logger.info("Cleared click blp cause no pending clicks");
                }
            }
        }
    }

    @Override
    public int getFloor() {
        return 7;
    }

    public enum TerminalType {
        ON_OFF("^Correct all the panes!$"),
        CHOOSE_COLOR("^Select all the ([\\w ]+) items!$"),
        START_WITH("^What starts with: '(\\w)'\\?$"),
        MELODY("^Click the button on time!$"),
        CHANGE_COLOR("^Change all to same color!$"),
        CLICK_ORDER("^Click in order!$"),
        ;

        public String arg;

        private final Pattern regex;

        TerminalType(String regex) {
            this.regex = Pattern.compile(regex);
        }

        public boolean testScreen(F7AutoTerminal _this, Screen screen) {
            if(!(screen instanceof AbstractContainerScreen<?> containerScreen)) return false;
            Matcher matcher = regex.matcher(containerScreen.getTitle().getString());
            if(matcher.find()) {
                if(matcher.groupCount() == 1) arg = matcher.group(1);
                _this.logger.info("Screen Container " + containerScreen.getMenu().containerId);
                return true;
            } else {
                return false;
            }
        }
    }

}