package pers.XiaoShadiao.skydiao.fabriccustomevent;

import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.EventFactory;
import net.hypixel.modapi.packet.ClientboundHypixelPacket;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.network.PacketListener;
import net.minecraft.network.PacketProcessor;
import net.minecraft.network.protocol.Packet;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import pers.XiaoShadiao.skydiao.utils.StatusManager;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class CustomFabricEvents {

    private CustomFabricEvents() {
        throw new UnsupportedOperationException("默认文本");
    }

    public static final Event<@NotNull HypixelPacketEvent> HYPIXEL_PACKET_EVENT = EventFactory.createArrayBacked(HypixelPacketEvent.class, callbacks -> (packet) -> {
        for (HypixelPacketEvent callback : callbacks) {
            callback.onPacket(packet);
        }
    });

    public interface HypixelPacketEvent {
        public void onPacket(ClientboundHypixelPacket packet);
    }

    public static final Event<@NotNull MouseButtonEvent> MOUSE_BUTTON_EVENT = EventFactory.createArrayBacked(MouseButtonEvent.class, callbacks -> (windowsHandle, mouseButtonInfo, pressState) -> {
        boolean cancelled = false;
        for (MouseButtonEvent callback : callbacks) {
            if (callback.onMouseButton(windowsHandle, mouseButtonInfo, pressState)) {
                cancelled = true;
            }
        }
        return cancelled;
    });

    public interface MouseButtonEvent {
        public boolean onMouseButton(long windowsHandle, ClickType clickType, int pressState);
    }

    public static final Event<@NotNull MouseScrollEvent> MOUSE_SCROLL_EVENT = EventFactory.createArrayBacked(MouseScrollEvent.class, callbacks -> (windowsHandle, idk, scrollCount) -> {
        boolean cancelled = false;
        for (MouseScrollEvent callback : callbacks) {
            if (callback.onMouseScroll(windowsHandle, idk, scrollCount)) {
                cancelled = true;
            }
        }
        return cancelled;
    });

    public interface MouseScrollEvent {
        public boolean onMouseScroll(long windowsHandle, double idk, double scrollCount);
    }

    public static final Event<@NotNull PacketEvent> CLIENT_PACKET_EVENT = EventFactory.createArrayBacked(PacketEvent.class, callbacks -> (packet, packetListener, packetProcessor) -> {
        boolean cancel = false;
        for (PacketEvent callback : callbacks) {
            cancel |= callback.onPacket(packet, packetListener, packetProcessor);
        }
        return cancel;
    });

    public interface PacketEvent {
        public boolean onPacket(Packet<?> packet, PacketListener packetListener, PacketProcessor packetProcessor);
    }

    public static final Event<@NotNull SendPacketEvent> CLIENT_SEND_PACKET_EVENT = EventFactory.createArrayBacked(SendPacketEvent.class, callbacks -> (packet) -> {
        for (SendPacketEvent callback : callbacks) {
            callback.onSendPacket(packet);
        }
    });

    public interface SendPacketEvent {
        public void onSendPacket(Packet<?> packet);
    }

    public static final Event<@NotNull SendPacketCancellableEvent> CLIENT_SEND_CANCELLABLE_PACKET_EVENT = EventFactory.createArrayBacked(SendPacketCancellableEvent.class, callbacks -> (packet) -> {
        boolean cancelled = false;
        for (SendPacketCancellableEvent callback : callbacks) {
            cancelled |= callback.onSendPacket(packet);
        }
        return cancelled;
    });

    public interface SendPacketCancellableEvent {
        public boolean onSendPacket(Packet<?> packet);
    }

    public static final Event<@NotNull TPSUpdate> ON_TPS_UPDATE = EventFactory.createArrayBacked(TPSUpdate.class, callbacks -> (tps, formattedTPS) -> {
        for (TPSUpdate callback : callbacks) {
            callback.update(tps, formattedTPS);
        }
    });

    public interface TPSUpdate {
        public void update(double tps, String formattedTPS);
    }

    /** 单个物品价格达到阈值时视为稀有掉落，默认 10m；不同岛屿/战利品池可以单独覆盖。 */
    public static final double DEFAULT_RARE_ITEM_DROP_THRESHOLD = 10_000_000d;
    private static final Map<String, Double> RARE_ITEM_DROP_THRESHOLDS = new ConcurrentHashMap<>();
    private static final Map<String, Double> ISLAND_RARE_ITEM_DROP_THRESHOLDS = new ConcurrentHashMap<>();

    static {
        // 占位：Hub 10m，其余岛屿暂用默认 10m，后续按实际情况通过 setRareItemDropThresholdForIsland 覆盖
        ISLAND_RARE_ITEM_DROP_THRESHOLDS.put("hub", 10_000_000d);
    }

    public static final Event<@NotNull RareItemDropEvent> ON_RARE_ITEM_DROP = EventFactory.createArrayBacked(RareItemDropEvent.class, callbacks -> (dropFrom, itemId, itemDisplayName, exampleItem, price) -> {
        for (RareItemDropEvent callback : callbacks) {
            callback.onRareItemDrop(dropFrom, itemId, itemDisplayName, exampleItem, price);
        }
    });

    public interface RareItemDropEvent {
        public void onRareItemDrop(String dropFrom, String itemId, String itemDisplayName, ItemStack exampleItem, double price);
    }

    /**
     * 设置某个战利品池的稀有掉落价格阈值，例如 {@code setRareItemDropThreshold("Corpse", 10_000_000)}。
     */
    public static void setRareItemDropThreshold(String dropFrom, double threshold) {
        if (dropFrom == null || dropFrom.isBlank() || threshold < 0) return;
        RARE_ITEM_DROP_THRESHOLDS.put(dropFrom, threshold);
    }

    /**
     * 设置某个岛屿的稀有掉落价格阈值（key 使用 {@link StatusManager#getMode()}，例如 {@code hub}）。
     * 未设置的岛屿使用默认值 10m。
     */
    public static void setRareItemDropThresholdForIsland(String island, double threshold) {
        if (island == null || island.isBlank() || threshold < 0) return;
        ISLAND_RARE_ITEM_DROP_THRESHOLDS.put(island, threshold);
    }

    /**
     * 优先级：当前岛屿阈值 → 战利品池阈值 → 默认 10m。
     */
    public static double getRareItemDropThreshold(String dropFrom) {
        String island = StatusManager.get().getMode();
        if (island != null) {
            Double islandThreshold = ISLAND_RARE_ITEM_DROP_THRESHOLDS.get(island);
            if (islandThreshold != null) return islandThreshold;
        }
        if (dropFrom != null) {
            Double poolThreshold = RARE_ITEM_DROP_THRESHOLDS.get(dropFrom);
            if (poolThreshold != null) return poolThreshold;
        }
        return DEFAULT_RARE_ITEM_DROP_THRESHOLD;
    }

    /**
     * 当单个物品价格达到当前岛屿/战利品池的阈值时触发 {@link #ON_RARE_ITEM_DROP}。
     *
     * @return 是否触发了事件
     */
    public static boolean fireRareItemDropIfRare(String dropFrom, String itemId, String itemDisplayName, ItemStack exampleItem, double price) {
        if (price < getRareItemDropThreshold(dropFrom)) return false;
        ON_RARE_ITEM_DROP.invoker().onRareItemDrop(dropFrom, itemId, itemDisplayName, exampleItem, price);
        return true;
    }

    public enum ClickType {
        LEFT(1),
        MIDDLE(2),
        RIGHT(3),
        ;

        private final int button;

        ClickType(int button) {
            this.button = button;
        }

        public int button() {
            return button;
        }

        public static ClickType from(MouseButtonInfo rawButtonInfo) {
            return switch (rawButtonInfo.input()) {
                case 1 -> LEFT;
                case 3 -> RIGHT;
                default -> MIDDLE;
            };
        }
    }

    public static final Event<@NotNull SimulatorClickEvent> ON_SIMULATOR_CLICK = EventFactory.createArrayBacked(SimulatorClickEvent.class, callbacks -> (type) -> {        boolean cancelled = false;
        for (SimulatorClickEvent callback : callbacks) {
            cancelled |= callback.onSimulatorClick(type);
        }
        return cancelled;
    });

    public interface SimulatorClickEvent {
        public boolean onSimulatorClick(ClickType type);
    }

    public static final Event<@NotNull IngameClickEvent> ON_INGAME_CLICK = EventFactory.createArrayBacked(IngameClickEvent.class, callbacks -> (type) -> {
        boolean cancelled = false;
        for (IngameClickEvent callback : callbacks) {
            cancelled |= callback.onIngameClick(type);
        }
        return cancelled;
    });

    public interface IngameClickEvent {
        public boolean onIngameClick(ClickType type);
    }

    public static final Event<@NotNull ScreenRender> ON_SLOT_RENDER = EventFactory.createArrayBacked(ScreenRender.class, callbacks -> (screen, guiGraphics, mouseX, mouseY, tickDelta) -> {
        for (ScreenRender callback : callbacks) {
            callback.render(screen, guiGraphics, mouseX, mouseY, tickDelta);
        }
    });

    public static final Event<@NotNull ScreenRender> AFTER_BACKGROUND_RENDER = EventFactory.createArrayBacked(ScreenRender.class, callbacks -> (screen, guiGraphics, mouseX, mouseY, tickDelta) -> {
        for (ScreenRender callback : callbacks) {
            callback.render(screen, guiGraphics, mouseX, mouseY, tickDelta);
        }
    });

    public interface ScreenRender {
        public void render(Screen screen, GuiGraphicsExtractor guiGraphics, int mouseX, int mouseY, float tickDelta);
    }

    public static final Event<@NotNull OnRenderItem> ON_RENDER_ITEM = EventFactory.createArrayBacked(OnRenderItem.class, callbacks -> (guiGraphics, item, mouseX, mouseY) -> {
        for (OnRenderItem callback : callbacks) {
            callback.renderSlots(guiGraphics, item, mouseX, mouseY);
        }
    });

    public interface OnRenderItem {
        public void renderSlots(GuiGraphicsExtractor graphics, ItemStack itemStack, int x, int y);
    }

    public static final Event<@NotNull OnRenderItemCountOverride> RENDER_ITEM_COUNT_OVERRIDE = EventFactory.createArrayBacked(OnRenderItemCountOverride.class, callbacks -> (item, text) -> {
        String result = text;
        for (OnRenderItemCountOverride callback : callbacks) {
            String result1 = callback.overrideItemCount(item, result);
            if(result1 != null) result = result1;
        }
        return result;
    });

    public interface OnRenderItemCountOverride {
        public String overrideItemCount(ItemStack itemStack, @Nullable String text);
    }

    public static final Event<@NotNull ScreenReplacer> REPLACE_SCREEN = EventFactory.createArrayBacked(ScreenReplacer.class, (callbacks) -> (beforeScreen) -> {
        Screen afterScreen = null;
        for (ScreenReplacer callback : callbacks) {
            Screen result = callback.replaceScreen(beforeScreen);
            if(result != null) afterScreen = result;
        }
        return afterScreen != null ? afterScreen : beforeScreen;
    });

    public interface ScreenReplacer {
        public Screen replaceScreen(Screen screen);
    }

    public static final Event<@NotNull KeyboardEvent> KEYBOARD_PRESS = EventFactory.createArrayBacked(KeyboardEvent.class, callbacks -> (handle, action, event) -> {
        boolean cancelled = false;
        for (KeyboardEvent callback : callbacks) {
            cancelled |= callback.onKeyboardPress(handle, action, event);
        }
        return cancelled;
    });

    public interface KeyboardEvent {
        public boolean onKeyboardPress(long handle, KeyboardAction action, KeyEvent event);
    }

    public enum KeyboardAction {
        PRESS,
        RELEASE,
        REPEAT,
        ;

        public static KeyboardAction from(int action) {
            return switch (action) {
                case 1 -> PRESS;
                case 0 -> RELEASE;
                default -> REPEAT;
            };
        }
    }

}