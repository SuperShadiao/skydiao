package pers.XiaoShadiao.skydiao.hud;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLevelEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.PlayerFaceExtractor;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.player.PlayerSkin;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.saveddata.maps.MapDecoration;
import net.minecraft.world.level.saveddata.maps.MapDecorationTypes;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import net.minecraft.world.scores.PlayerTeam;
import org.joml.Matrix3x2fStack;
import org.jspecify.annotations.Nullable;
import pers.XiaoShadiao.skydiao.config.ConfigManager;
import pers.XiaoShadiao.skydiao.eventbuslistener.dungeon.DungeonDoorESPListener;
import pers.XiaoShadiao.skydiao.eventbuslistener.dungeon.DungeonMapScanListener;
import pers.XiaoShadiao.skydiao.utils.ToolList;
import pers.XiaoShadiao.skydiao.utils.dungeon.DungeonCheckmark;
import pers.XiaoShadiao.skydiao.utils.dungeon.DungeonClass;
import pers.XiaoShadiao.skydiao.utils.dungeon.DungeonMapUtils;
import pers.XiaoShadiao.skydiao.utils.dungeon.DungeonRoomType;

import java.lang.reflect.Field;
import java.util.*;
import java.util.regex.Matcher;

/**
 * 地牢地图 HUD，显示风格对齐 Skyblocker：每个房间格上直接写房间名和秘密进度。
 *
 * <p>地图永远按 128x128 的完整大小绘制并整体放大 {@value #MAP_SCALE} 倍，不会因为多识别到房间
 * 就变大。文字再缩小到 {@value #TEXT_SCALE}，一格 16 像素的房间放大后是 48 像素，刚好放下两行
 * 房间名。文字颜色表示清关状态：灰=未清、白=已清、绿=秘密找齐、红=解密失败。
 */
public class DungeonMapHUD extends XSDHUD {

    public static final int MAP_SIZE = 128;
    /** 地图整体放大的倍数。 */
    private static final float MAP_SCALE = 1f;
    /** 文字相对地图的缩放，最终约为原版字号的 1.5 倍。 */
    private static final float TEXT_SCALE = 0.5f;
    /** 允许房间名横向溢出格子的比例，和 Skyblocker 的 MAX_WIDTH_SCALAR 思路一致。 */
    private static final float LABEL_WIDTH_SCALAR = 1.6f;
    /** 地图底色是黑色，透明度由配置控制（0~1）。 */
    private static int surfaceColor() {
        double alpha = ConfigManager.dungeonMapHudBackgroundAlpha.getValue();
        int a = (int) Math.round(Math.max(0, Math.min(1, alpha)) * 255);
        return a << 24;
    }

    private static final int COLOR_BORDER = 0xFF9A9A9A;
    private static final int COLOR_UNKNOWN_TEXT = 0xFFAAAAAA;
    /** 房间之间普通门的连接色。 */
    private static final int COLOR_DOOR = 0xFF888888;
    /** 凋零门的连接色（黄偏绿）。 */
    private static final int COLOR_WITHER_DOOR = 0xFFAEEA00;
    /** 血房门的连接色。 */
    private static final int COLOR_BLOOD_DOOR = 0xFFFF4D4D;
    /** 仙女房门的连接色（粉色）。 */
    private static final int COLOR_FAIRY_DOOR = 0xFFFF69B4;
    /** 玩家名 -> 职业色，缓存一段时间，队友死亡后 tab 行消失也能继续用最后一次的职业色。 */
    private static final Map<String, CachedClass> CLASS_CACHE = new HashMap<>();
    private static final long CLASS_TTL = 1200;
    /** 职业缓存刷新间隔（tick）：tab 行几十条，每帧解析是真的贵。 */
    private static final long CLASS_REFRESH_INTERVAL = 20;
    private static long lastClassRefreshTick = -CLASS_REFRESH_INTERVAL;
    /** 房间名换行结果缓存：key = 名字 + 换行宽度。 */
    private static final Map<String, List<String>> WRAP_CACHE = new HashMap<>();
    /** TAB 里的真实玩家名；Hypixel 的 NPC 是玩家实体，但不会出现在 TAB 里。 */
    private static final Set<String> TAB_PLAYER_NAMES = new HashSet<>();
    /** 当前加载中的真实玩家实体，和职业缓存一起每 20 tick 刷新一次引用。 */
    private static final Map<UUID, Player> REAL_PLAYER_ENTITIES = new HashMap<>();
    /** 当前队伍（自己在前），每 20 tick 重建。 */
    private static List<PlayerInfo> PARTY = List.of();
    /** 实体锚点：实体位置和箭头距离在这个范围内才认为身份确认。 */
    private static final double CONFIRM_RADIUS = 8.0;
    /** 纯缓存匹配的最大距离，超过就不强行绑定。 */
    private static final double CACHE_MATCH_RADIUS = 12.0;

    private record CachedClass(int color, long tick) {
    }

    @Override
    public void runRegister() {
        HudElementRegistry.addFirst(Identifier.fromNamespaceAndPath("skydiao", "dungeon_map"), this);
        ClientLevelEvents.AFTER_CLIENT_LEVEL_CHANGE.register((mc, level) -> {
            PLAYER_MARKERS.clear();
            CLASS_CACHE.clear();
            WRAP_CACHE.clear();
            TAB_PLAYER_NAMES.clear();
            REAL_PLAYER_ENTITIES.clear();
            PARTY = List.of();
            lastClassRefreshTick = -CLASS_REFRESH_INTERVAL;
        });
    }

    @Override
    public void render(GuiGraphicsExtractor context, DeltaTracker tickCounter, boolean force) {
        DungeonMapScanListener.Snapshot snapshot = DungeonMapScanListener.getCurrent();
        if (snapshot == null) {
            // 不在可扫描状态时给 HUD 配置界面留个占位，否则没法拖动定位
            if (force) context.text(mc.font, "DungeonMap", 0, 0, 0xFFFFFFFF, true);
            return;
        }
        if (!force && (!ConfigManager.dungeonMapHudRender.getValue() || customBossbar.getStarRailBossBar() != null)) return;

        Matrix3x2fStack pose = context.pose();
        pose.pushMatrix();
        pose.scale(MAP_SCALE);
        drawMap(context, snapshot, null);
        pose.popMatrix();
    }

    /**
     * 地图当前是否可渲染：不看 HUD 配置开关，只受扫描结果和“进入 Boss 房隐藏地图”这类状态影响。
     * 给 Leap 菜单等自己画地图的地方用。
     */
    public static boolean canRenderMap() {
        return DungeonMapScanListener.getCurrent() != null && customBossbar.getStarRailBossBar() == null;
    }

    /**
     * 在屏幕的 (x, y) 处按 {@code scale} 绘制地图，并返回鼠标悬停到的玩家 UUID。
     *
     * @param buttonHovered 鼠标悬停在菜单按钮上的玩家；该玩家的地图标记会放大显示
     * @param mouseX / mouseY 屏幕坐标
     * @return 悬停到的玩家 UUID；没有命中玩家标记时返回 {@code null}
     */
    public UUID renderMap(GuiGraphicsExtractor context, float x, float y, float scale,
                          int mouseX, int mouseY, UUID buttonHovered) {
        DungeonMapScanListener.Snapshot snapshot = DungeonMapScanListener.getCurrent();
        if (snapshot == null) return null;

        // 用上一帧缓存的标记位置算悬停，绘制时就知道该放大哪个标记
        UUID hovered = hoveredPlayer((mouseX - x) / scale, (mouseY - y) / scale);
        UUID highlight = buttonHovered != null ? buttonHovered : hovered;

        Matrix3x2fStack pose = context.pose();
        pose.pushMatrix();
        pose.translate(x, y);
        pose.scale(scale);
        drawMap(context, snapshot, highlight);
        pose.popMatrix();

        return hovered;
    }

    /** 按地图局部坐标找鼠标下面的玩家标记；多个重叠时取最近的。 */
    private static UUID hoveredPlayer(float mapX, float mapZ) {
        UUID hovered = null;
        double best = 8 * 8;
        for (Map.Entry<UUID, Marker> entry : PLAYER_MARKERS.entrySet()) {
            Marker marker = entry.getValue();
            double dx = marker.mapX() - mapX;
            double dz = marker.mapZ() - mapZ;
            double distance = dx * dx + dz * dz;
            if (distance <= best) {
                best = distance;
                hovered = entry.getKey();
            }
        }
        return hovered;
    }

    /** 绘制整张地图；坐标是地图像素（0~128），由调用方的 pose 决定最终位置和缩放。 */
    private void drawMap(GuiGraphicsExtractor context, DungeonMapScanListener.Snapshot snapshot, UUID highlightedPlayer) {
        MapItemSavedData map = snapshot.map();
        int size = snapshot.mapRoomSize();
        DungeonMapUtils.MapGrid grid = DungeonMapUtils.roomGrid(snapshot.mapEntrance(), size);

        // 地图尺寸固定，不随已识别的房间数量变化
        context.fill(-3, -3, MAP_SIZE + 3, MAP_SIZE + 3, surfaceColor());
        context.fill(-3, -3, MAP_SIZE + 3, -2, COLOR_BORDER);
        context.fill(-3, MAP_SIZE + 2, MAP_SIZE + 3, MAP_SIZE + 3, COLOR_BORDER);
        context.fill(-3, -3, -2, MAP_SIZE + 3, COLOR_BORDER);
        context.fill(MAP_SIZE + 2, -3, MAP_SIZE + 3, MAP_SIZE + 3, COLOR_BORDER);

        drawCells(context, map, grid);
        drawGaps(context, map, grid);
        drawUnknown(context, map, grid);
        drawHiddenRooms(context, snapshot, size);
        drawDoors(context, snapshot);

        for (DungeonMapScanListener.Snapshot.RoomView room : snapshot.rooms()) drawRoom(context, room, map, size);

        drawPlayers(context, snapshot, grid.pitch(), highlightedPlayer);
    }

    /**
     * 逐格填充房间色块。格子之间 4 像素的缝隙由 {@link #drawGaps} 按照地图像素原样补齐，这里只额外
     * 补上四条缝交叉处的 4x4 小方块：2x2 房间中间的洞在这里，而 L 形房间的凹角在地图上是暗的，
     * 采样到 0 就跳过，不会把凹角涂满。
     */
    private void drawCells(GuiGraphicsExtractor context, MapItemSavedData map, DungeonMapUtils.MapGrid grid) {
        for (int cx = 0; cx < grid.cells(); cx++) {
            for (int cz = 0; cz < grid.cells(); cz++) {
                int x = grid.x(cx);
                int z = grid.z(cz);
                if (x >= MAP_SIZE || z >= MAP_SIZE) continue;
                byte color = DungeonMapUtils.color(map, x, z);
                if (color <= 0) continue;
                context.fill(x, z, Math.min(x + grid.size(), MAP_SIZE), Math.min(z + grid.size(), MAP_SIZE), mapColor(color));

                byte corner = DungeonMapUtils.color(map, x + grid.size(), z + grid.size());
                if (corner > 0) {
                    context.fill(x + grid.size(), z + grid.size(), Math.min(x + grid.pitch(), MAP_SIZE),
                            Math.min(z + grid.pitch(), MAP_SIZE), mapColor(corner));
                }
            }
        }
    }

    /** 把房间之间 4 像素缝隙里的门（普通门/凋零门/血房门）按原版地图色画出来。 */
    private void drawGaps(GuiGraphicsExtractor context, MapItemSavedData map, DungeonMapUtils.MapGrid grid) {
        for (int cx = 0; cx < grid.cells(); cx++) {
            for (int cz = 0; cz < grid.cells(); cz++) {
                int x = grid.x(cx);
                int z = grid.z(cz);
                if (x >= MAP_SIZE || z >= MAP_SIZE) continue;
                for (int dz = 0; dz < grid.size(); dz++) {
                    drawGapLine(context, map, x + grid.size(), z + dz, grid.pitch() - grid.size(), true);
                }
                for (int dx = 0; dx < grid.size(); dx++) {
                    drawGapLine(context, map, x + dx, z + grid.size(), grid.pitch() - grid.size(), false);
                }
            }
        }
    }

    /** 画一条 4 像素宽/高的缝隙；同色连通段合并成一次 fill。 */
    private void drawGapLine(GuiGraphicsExtractor context, MapItemSavedData map, int x, int z, int gap, boolean horizontal) {
        int runStart = -1;
        byte runColor = 0;
        for (int i = 0; i <= gap; i++) {
            byte color = i == gap ? 0 : DungeonMapUtils.color(map, horizontal ? x + i : x, horizontal ? z : z + i);
            if (color < 0) color = 0;
            if (color == runColor) continue;
            if (runColor > 0) {
                if (horizontal) {
                    context.fill(x + runStart, z, x + i, z + 1, mapColor(runColor));
                } else {
                    context.fill(x, z + runStart, x + 1, z + i, mapColor(runColor));
                }
            }
            runStart = i;
            runColor = color;
        }
    }

    private void drawUnknown(GuiGraphicsExtractor context, MapItemSavedData map, DungeonMapUtils.MapGrid grid) {
        int half = grid.size() / 2;
        for (int cx = 0; cx < grid.cells(); cx++) {
            for (int cz = 0; cz < grid.cells(); cz++) {
                int x = grid.x(cx);
                int z = grid.z(cz);
                if (x + grid.size() > MAP_SIZE || z + grid.size() > MAP_SIZE) continue;
                if (DungeonMapUtils.color(map, x, z) != DungeonMapUtils.COLOR_UNKNOWN) continue;
                drawLines(context, x + half, z + half, List.of("?"), COLOR_UNKNOWN_TEXT);
            }
        }
    }

    /**
     * 透视扫描识别出来、但地图上还没探索到的房间：用房间类型色打底，再盖一层 alpha 180 的黑色，
     * 和已经探索过的房间区分开。地图上本来就有真实房间色的格子保持原样。
     */
    private void drawHiddenRooms(GuiGraphicsExtractor context, DungeonMapScanListener.Snapshot snapshot, int size) {
        MapItemSavedData map = snapshot.map();
        int pitch = DungeonMapUtils.mapPitch(size);
        int gap = pitch - size;
        for (DungeonMapScanListener.Snapshot.RoomView room : snapshot.rooms()) {
            if (room.type() == null || room.type() == DungeonRoomType.UNKNOWN
                    || room.type() == DungeonRoomType.ENTRANCE) continue;
            int fill = mapColor(room.type().color);
            for (int[] segment : room.segments()) {
                // 地图上已经是真实房间色（已探索）就保持原样，未探索/未知的色块才压暗
                if (DungeonMapUtils.isRevealed(map, segment[0], segment[1])) continue;
                fillHidden(context, segment[0], segment[1], size, size, fill);
                // 同一间房相邻两格之间的缝也补上，否则 1x4/2x2 房间看起来还是几个小方块
                for (int[] neighbor : room.segments()) {
                    if (neighbor[1] == segment[1] && neighbor[0] == segment[0] + pitch) {
                        fillHidden(context, segment[0] + size, segment[1], gap, size, fill);
                    } else if (neighbor[0] == segment[0] && neighbor[1] == segment[1] + pitch) {
                        fillHidden(context, segment[0], segment[1] + size, size, gap, fill);
                    }
                }
            }
        }
    }

    /** 先铺房间色再盖一层半透明黑。 */
    private void fillHidden(GuiGraphicsExtractor context, int x, int z, int width, int height, int color) {
        if (x >= MAP_SIZE || z >= MAP_SIZE) return;
        int x1 = Math.min(x + width, MAP_SIZE);
        int z1 = Math.min(z + height, MAP_SIZE);
        context.fill(x, z, x1, z1, color);
        context.fill(x, z, x1, z1, 0xB4000000);
    }

    /** 房间之间的门：凋零门黄绿色、血房门红色、仙女房门粉色，其余灰色。 */
    private void drawDoors(GuiGraphicsExtractor context, DungeonMapScanListener.Snapshot snapshot) {
        // 这些门属于透视功能，透视关闭时不画
        if (!ConfigManager.dungeonMapXray.getValue()) return;
        // 持有钥匙时，特殊门每秒在白色和原色之间闪一次
        boolean blinkWhite = DungeonDoorESPListener.hasKey() && (System.currentTimeMillis() / 1000) % 2 == 0;
        for (DungeonMapScanListener.Snapshot.DoorView door : snapshot.doors()) {
            int color = switch (door.kind()) {
                case DungeonMapScanListener.DOOR_WITHER -> COLOR_WITHER_DOOR;
                case DungeonMapScanListener.DOOR_BLOOD -> COLOR_BLOOD_DOOR;
                case DungeonMapScanListener.DOOR_FAIRY -> COLOR_FAIRY_DOOR;
                default -> COLOR_DOOR;
            };
            // 只有 ESP 标记的那道门（以及仙女房门）才闪烁
            boolean espMarked = DungeonDoorESPListener.isMarked(door)
                    || door.kind() == DungeonMapScanListener.DOOR_FAIRY;
            if (blinkWhite && espMarked) color = 0xFFFFFFFF;
            // 对齐原版地图的门像素：横向的门（6x4）右移 2，纵向的门（4x6）下移 2
            int x = door.x() + (door.eastWest() ? 0 : 2);
            int z = door.z() + (door.eastWest() ? 2 : 0);
            context.fill(x, z, Math.min(x + door.width(), MAP_SIZE),
                    Math.min(z + door.height(), MAP_SIZE), color);
        }
    }

    /** 在房间文字框中心画房间名和秘密进度，清关状态决定文字颜色。 */
    private void drawRoom(GuiGraphicsExtractor context, DungeonMapScanListener.Snapshot.RoomView room,
                          MapItemSavedData map, int size) {
        if (room.width() <= 0 || room.height() <= 0) return;
        int color = stateColor(room.checkmark());

        // 没识别出房间名（或关掉了房间名）时退回 Skyblocker 风格：只在最左上角那一格的中心画勾叉。
        // 灰色勾不画，未清状态的灰色只通过文字模式下的灰色文字表达。
        if (room.name().isEmpty() || !ConfigManager.dungeonMapHudShowName.getValue()) {
            if (room.checkmark() == DungeonCheckmark.NONE) return;
            int[] icon = topLeftCell(room, size);
            drawStateIcon(context, icon[0], icon[1], iconColor(room.checkmark()),
                    room.checkmark() == DungeonCheckmark.RED);
            return;
        }

        float centerX = room.mapX() + room.width() / 2f;
        float centerY = room.mapZ() + room.height() / 2f;
        float wrapWidth = room.width() * LABEL_WIDTH_SCALAR;

        int[][] segments = room.segments();
        if (segments.length == 3) {
            // L 形：文字放在横着的那 2x1 部分所在行，避免落进缺角
            int barZ = barRowZ(segments);
            int minX = Integer.MAX_VALUE;
            int maxX = Integer.MIN_VALUE;
            for (int[] segment : segments) {
                if (segment[1] != barZ) continue;
                minX = Math.min(minX, segment[0]);
                maxX = Math.max(maxX, segment[0]);
            }
            centerX = (minX + maxX + size) / 2f;
            centerY = barZ + size / 2f;
            wrapWidth = (maxX - minX + size) * LABEL_WIDTH_SCALAR;
        }

        List<String> lines = new ArrayList<>(wrap(room.name(), wrapWidth / TEXT_SCALE));
        // 还没探索到的房间只写名字，秘密数要等真正进去才准
        boolean explored = DungeonMapUtils.isRevealed(map, room.segments()[0][0], room.segments()[0][1]);
        if (explored && (room.type() == DungeonRoomType.ROOM || room.type() == DungeonRoomType.TRAP
                || (room.type() == DungeonRoomType.PUZZLE && room.total() > 0))) {
            lines.add(room.found() + "/" + (room.total() > 0 ? room.total() : "?"));
        }
        drawLines(context, centerX, centerY, lines, color);
    }

    /** 房间最左上角那一格的中心，勾叉画在这里最贴近原版地图。 */
    private static int[] topLeftCell(DungeonMapScanListener.Snapshot.RoomView room, int size) {
        int[] best = null;
        for (int[] segment : room.segments()) {
            if (best == null || segment[0] < best[0] || (segment[0] == best[0] && segment[1] < best[1])) {
                best = segment;
            }
        }
        if (best == null) return new int[]{room.mapX() + size / 2, room.mapZ() + size / 2};
        return new int[]{best[0] + size / 2, best[1] + size / 2};
    }

    /** 找出 L 形房间横着的 2x1 部分所在的行（3 个格子里有 2 个共用同一个 z）。 */
    private static int barRowZ(int[][] segments) {
        int z0 = segments[0][1];
        int z1 = segments[1][1];
        int z2 = segments[2][1];
        if (z0 == z1 || z0 == z2) return z0;
        return z1;
    }

    /** 头像缓存：玩家 UUID -> 最近一次在地图箭头/实体上的位置，实体走出渲染距离后继续用缓存渲染。 */
    private static final Map<UUID, Marker> PLAYER_MARKERS = new HashMap<>();
    /** 箭头和实体都消失后缓存还能保留多久（tick）。 */
    private static final long MARKER_TTL = 400;

    /** MapItemSavedData 的私有 decorations（key -> decoration），用来跨帧跟随同一个箭头。 */
    private static Field decorationsField;

    /**
     * 一名队友在地图上的位置、朝向、职业色和皮肤。
     * {@code arrowKey} 是服务端下发的 decoration id（如 {@code icon-0}），绑定后即使箭头移动很远也继续跟随。
     */
    private record Marker(float mapX, float mapZ, float yaw, int classColor, PlayerSkin skin, long tick,
                          @Nullable String arrowKey) {
    }

    /** 一个带稳定 key 的箭头。 */
    private record ArrowEntry(String key, MapDecoration decoration) {
    }

    /** 一个“玩家-箭头”候选，cost 用于全局排序，distance 用于距离门限。 */
    private record ArrowCandidate(PlayerInfo player, ArrowEntry arrow, double distance, double cost) {
    }

    /**
     * 用地图箭头定位队友，并用 TAB 校验过的玩家实体做身份锚定：
     * 实体可见时，实体换算到地图后的位置和箭头做全局最小距离匹配；
     * 实体不可见时优先沿用上一轮的箭头 key，没有 key 才用缓存位置匹配。
     */
    private void drawPlayers(GuiGraphicsExtractor context, DungeonMapScanListener.Snapshot snapshot, int pitch,
                             UUID highlightedPlayer) {
        if (mc.level == null || mc.getConnection() == null || mc.player == null) return;
        long now = mc.level.getGameTime();
        refreshCaches(mc, now);

        PlayerInfo self = mc.getConnection().getPlayerInfo(mc.player.getUUID());
        boolean canAnchor = snapshot.mapEntrance() != null && snapshot.physicalEntrance() != null && pitch > 0;

        // 带稳定 key 的箭头列表；FRAME 固定是自己
        Map<String, MapDecoration> decorationMap = decorationMap(snapshot.map());
        if (decorationMap == null) {
            decorationMap = new LinkedHashMap<>();
            int index = 0;
            for (MapDecoration decoration : snapshot.map().getDecorations()) {
                decorationMap.put("#" + index++, decoration);
            }
        }

        List<ArrowEntry> arrows = new ArrayList<>();
        Set<UUID> updated = new HashSet<>();
        // 这一轮真正有箭头对应的玩家才渲染；箭头消失（退出/死亡）时隐藏，但缓存保留
        Set<UUID> visible = new HashSet<>();
        for (Map.Entry<String, MapDecoration> entry : decorationMap.entrySet()) {
            String key = entry.getKey();
            MapDecoration decoration = entry.getValue();
            if (decoration.type().value() == MapDecorationTypes.FRAME.value()) {
                if (self == null) continue;
                UUID uuid = self.getProfile().id();
                float mapX;
                float mapZ;
                if (canAnchor) {
                    float[] pos = mapPosition(mc.player, snapshot, pitch);
                    mapX = pos[0];
                    mapZ = pos[1];
                } else {
                    mapX = decoration.x() / 2f + 64f;
                    mapZ = decoration.y() / 2f + 64f;
                }
                PLAYER_MARKERS.put(uuid, new Marker(mapX, mapZ, mc.player.getYRot(),
                        classColor(self.getProfile().name()), self.getSkin(), now, key));
                updated.add(uuid);
                visible.add(uuid);
            } else {
                arrows.add(new ArrowEntry(key, decoration));
            }
        }

        // 除去自己后的候选队友
        List<PlayerInfo> unassigned = new ArrayList<>();
        for (PlayerInfo info : PARTY) {
            if (self == null || !info.getProfile().id().equals(self.getProfile().id())) unassigned.add(info);
        }

        Set<String> usedKeys = new HashSet<>();
        Set<UUID> bound = new HashSet<>();

        // 1) 实体可见的玩家：按实体位置做权威匹配，每帧刷新绑定和缓存（自动纠错）
        List<ArrowCandidate> entityCandidates = new ArrayList<>();
        for (ArrowEntry arrow : arrows) {
            double arrowX = arrowX(arrow);
            double arrowZ = arrowZ(arrow);
            for (PlayerInfo info : unassigned) {
                Player entity = liveEntity(info.getProfile().id());
                if (entity == null || !canAnchor) continue;
                float[] pos = mapPosition(entity, snapshot, pitch);
                double distance = Math.hypot(pos[0] - arrowX, pos[1] - arrowZ);
                if (distance > CONFIRM_RADIUS) continue;
                entityCandidates.add(new ArrowCandidate(info, arrow, distance, distance));
            }
        }
        entityCandidates.sort(Comparator.comparingDouble(ArrowCandidate::distance));
        for (ArrowCandidate candidate : entityCandidates) {
            UUID uuid = candidate.player().getProfile().id();
            if (bound.contains(uuid) || usedKeys.contains(candidate.arrow().key())) continue;
            Player entity = liveEntity(uuid);
            bindMarker(candidate.player(), candidate.arrow(), entity, canAnchor, snapshot, pitch, now,
                    updated, visible);
            usedKeys.add(candidate.arrow().key());
            bound.add(uuid);
        }

        // 2) 实体不可见的玩家：沿用缓存里的箭头 key，箭头还在就一直跟随（死亡/退出导致 key 消失时不抢别人的）
        for (PlayerInfo info : unassigned) {
            UUID uuid = info.getProfile().id();
            if (bound.contains(uuid)) continue;
            if (liveEntity(uuid) != null) continue; // 可见但没匹配上，不猜
            Marker cached = PLAYER_MARKERS.get(uuid);
            if (cached == null || cached.arrowKey() == null) continue;
            ArrowEntry arrow = findArrow(arrows, cached.arrowKey());
            if (arrow == null || usedKeys.contains(arrow.key())) continue;
            bindMarker(info, arrow, null, canAnchor, snapshot, pitch, now, updated, visible);
            usedKeys.add(arrow.key());
            bound.add(uuid);
        }

        // 3) 从没绑定过箭头的玩家：用缓存位置按距离门限做首次匹配
        List<ArrowCandidate> cacheCandidates = new ArrayList<>();
        for (ArrowEntry arrow : arrows) {
            if (usedKeys.contains(arrow.key())) continue;
            double arrowX = arrowX(arrow);
            double arrowZ = arrowZ(arrow);
            for (PlayerInfo info : unassigned) {
                UUID uuid = info.getProfile().id();
                if (bound.contains(uuid)) continue;
                if (liveEntity(uuid) != null) continue;
                Marker cached = PLAYER_MARKERS.get(uuid);
                if (cached == null || cached.arrowKey() != null) continue;
                double distance = Math.hypot(cached.mapX() - arrowX, cached.mapZ() - arrowZ);
                // 缓存越旧越不可信，用很小的惩罚避免抢新数据
                double agePenalty = Math.min(2.0, (now - cached.tick()) / 200.0);
                cacheCandidates.add(new ArrowCandidate(info, arrow, distance, distance + agePenalty));
            }
        }
        cacheCandidates.sort(Comparator.comparingDouble(ArrowCandidate::cost));
        for (ArrowCandidate candidate : cacheCandidates) {
            UUID uuid = candidate.player().getProfile().id();
            if (bound.contains(uuid) || usedKeys.contains(candidate.arrow().key())) continue;
            if (candidate.distance() > CACHE_MATCH_RADIUS) continue;
            bindMarker(candidate.player(), candidate.arrow(), null, canAnchor, snapshot, pitch, now,
                    updated, visible);
            usedKeys.add(candidate.arrow().key());
            bound.add(uuid);
        }

        PLAYER_MARKERS.values().removeIf(marker -> now - marker.tick() > MARKER_TTL);

        // 只渲染这一轮有箭头对应的玩家；箭头消失（退出/死亡）时隐藏
        for (UUID uuid : visible) {
            Marker marker = PLAYER_MARKERS.get(uuid);
            if (marker == null) continue;
            if (marker.mapX() < 0 || marker.mapZ() < 0 || marker.mapX() > MAP_SIZE || marker.mapZ() > MAP_SIZE) continue;

            // Leap 菜单里选中的目标放大约 2 倍
            boolean highlighted = uuid.equals(highlightedPlayer);
            int half = highlighted ? 8 : 4;

            Matrix3x2fStack pose = context.pose();
            pose.pushMatrix();
            pose.translate(marker.mapX() + 0.5f, marker.mapZ() + 0.5f);
            pose.rotate((float) Math.toRadians(marker.yaw() + 180f));
            PlayerFaceExtractor.extractRenderState(context, marker.skin(), -half, -half, half * 2);

            int color = marker.classColor();
            if (color != 0) {
                int outer = half + 1;
                context.fill(-outer, -outer, outer, -half, color);
                context.fill(-outer, half, outer, outer, color);
                context.fill(-outer, -half, -half, half, color);
                context.fill(half, -half, outer, half, color);
                context.fill(-1, -outer - 2, 1, -outer, color);
            }
            pose.popMatrix();
        }
    }

    private static ArrowEntry findArrow(List<ArrowEntry> arrows, String key) {
        for (ArrowEntry arrow : arrows) {
            if (arrow.key().equals(key)) return arrow;
        }
        return null;
    }

    private static double arrowX(ArrowEntry arrow) {
        return arrow.decoration().x() / 2f + 64f;
    }

    private static double arrowZ(ArrowEntry arrow) {
        return arrow.decoration().y() / 2f + 64f;
    }

    private void bindMarker(PlayerInfo info, ArrowEntry arrow, Player entity, boolean canAnchor,
                            DungeonMapScanListener.Snapshot snapshot, float pitch, long now,
                            Set<UUID> updated, Set<UUID> visible) {
        UUID uuid = info.getProfile().id();
        boolean anchored = entity != null && canAnchor;
        float mapX;
        float mapZ;
        float yaw;
        if (anchored) {
            float[] pos = mapPosition(entity, snapshot, pitch);
            mapX = pos[0];
            mapZ = pos[1];
            yaw = entity.getYRot();
        } else {
            MapDecoration decoration = arrow.decoration();
            mapX = decoration.x() / 2f + 64f;
            mapZ = decoration.y() / 2f + 64f;
            yaw = decoration.rot() * 360f / 16f;
        }
        PLAYER_MARKERS.put(uuid, new Marker(mapX, mapZ, yaw, classColor(info.getProfile().name()),
                info.getSkin(), now, arrow.key()));
        updated.add(uuid);
        visible.add(uuid);
    }

    /** 反射读取私有 decorations；读不到返回 null，调用方退回 getDecorations()。 */
    @Nullable
    private static Map<String, MapDecoration> decorationMap(MapItemSavedData map) {
        try {
            if (decorationsField == null) {
                decorationsField = MapItemSavedData.class.getDeclaredField("decorations");
                decorationsField.setAccessible(true);
            }
            Object value = decorationsField.get(map);
            if (value instanceof Map<?, ?> raw) {
                //noinspection unchecked
                return (Map<String, MapDecoration>) raw;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    /** 实体还活着并且还在当前 level 才算可用。 */
    private Player liveEntity(UUID uuid) {
        Player entity = REAL_PLAYER_ENTITIES.get(uuid);
        if (entity == null) return null;
        if (entity.isRemoved() || entity.level() != mc.level) return null;
        return entity;
    }

    private static float[] mapPosition(Player entity, DungeonMapScanListener.Snapshot snapshot, float pitch) {
        float mapX = snapshot.mapEntrance()[0] + (float) (entity.getX() - snapshot.physicalEntrance()[0]) / 32f * pitch;
        float mapZ = snapshot.mapEntrance()[1] + (float) (entity.getZ() - snapshot.physicalEntrance()[1]) / 32f * pitch;
        return new float[]{mapX, mapZ};
    }

    /**
     * 地牢里的玩家行并不在真实 {@link PlayerInfo} 上：Hypixel 把它们塞进名字形如 {@code !A-b} 的假 tab
     * 条目（显示名里有职业），真实条目的显示名是 null。所以这里遍历所有 tab 行，靠
     * {@link DungeonClass#TAB_PATTERN} 反查出「玩家名 -> 职业」。
     *
     * <p>同时每 {@value #CLASS_REFRESH_INTERVAL} tick 重建一次 TAB 名字集合、真实玩家实体引用和队伍列表；
     * Hypixel 的 NPC 也是玩家实体，但名字不会出现在 TAB 里，用这个过滤。
     */
    private static void refreshCaches(Minecraft mc, long now) {
        if (mc.level == null || mc.getConnection() == null || mc.player == null) return;
        // 每帧解析整张 tab 太贵，按固定间隔刷新即可；死亡后颜色靠 TTL 缓存保留
        if (now - lastClassRefreshTick < CLASS_REFRESH_INTERVAL) return;
        lastClassRefreshTick = now;
        ToolList tools = ToolList.getInstance();
        for (PlayerInfo info : mc.getConnection().getOnlinePlayers()) {
            Component display = info.getTabListDisplayName();
            if (display != null) addClassLine(tools.deleteColorCode(display.getString()), now);
            // 老式 tab 行（比如 self）职业可能写在队伍前缀/后缀里
            PlayerTeam team = mc.level.getScoreboard().getPlayersTeam(info.getProfile().name());
            if (team != null) {
                addClassLine(tools.deleteColorCode(team.getPlayerPrefix().getString()
                        + info.getProfile().name() + team.getPlayerSuffix().getString()), now);
            }
        }
        CLASS_CACHE.values().removeIf(cached -> now - cached.tick() > CLASS_TTL);

        // TAB 里的真实玩家名
        TAB_PLAYER_NAMES.clear();
        for (PlayerInfo info : mc.getConnection().getOnlinePlayers()) {
            TAB_PLAYER_NAMES.add(info.getProfile().name());
        }

        // 只缓存名字存在于 TAB 的玩家实体，过滤掉 Crypt Dreadlord 这类 NPC
        REAL_PLAYER_ENTITIES.clear();
        for (AbstractClientPlayer player : mc.level.players()) {
            String name = player.getName().getString();
            if (!TAB_PLAYER_NAMES.contains(name)) name = player.getGameProfile().name();
            if (TAB_PLAYER_NAMES.contains(name)) {
                REAL_PLAYER_ENTITIES.put(player.getUUID(), player);
            }
        }

        // 队伍列表：自己在前，其余是能解析出职业的队友
        List<PlayerInfo> party = new ArrayList<>();
        PlayerInfo self = mc.getConnection().getPlayerInfo(mc.player.getUUID());
        if (self != null) party.add(self);
        for (PlayerInfo info : mc.getConnection().getOnlinePlayers()) {
            if (info != self && classColor(info.getProfile().name()) != 0) party.add(info);
        }
        PARTY = party;
    }

    private static void addClassLine(String line, long now) {
        Matcher matcher = DungeonClass.TAB_PATTERN.matcher(line);
        if (!matcher.find()) return;
        DungeonClass dungeonClass = DungeonClass.from(matcher.group("class"));
        if (dungeonClass != DungeonClass.UNKNOWN) {
            CLASS_CACHE.put(matcher.group("name"), new CachedClass(dungeonClass.color(), now));
        }
    }

    private static int classColor(String playerName) {
        CachedClass cached = CLASS_CACHE.get(playerName);
        return cached == null ? 0 : cached.color();
    }

    /** 在地图坐标里按 {@value #TEXT_SCALE} 缩放绘制多行居中文字。 */
    private void drawLines(GuiGraphicsExtractor context, float centerX, float centerY, List<String> lines, int color) {
        Matrix3x2fStack pose = context.pose();
        pose.pushMatrix();
        pose.translate(centerX, centerY);
        pose.scale(TEXT_SCALE);
        float y = -lines.size() * mc.font.lineHeight / 2f;
        for (String line : lines) {
            float width = mc.font.width(line);
            context.text(mc.font, line, Math.round(-width / 2f), Math.round(y), color, true);
            y += mc.font.lineHeight;
        }
        pose.popMatrix();
    }

    /** 按空格把房间名拆成能放进格子宽度的若干行；房间名和宽度整局不变，按 key 缓存结果。 */
    private static List<String> wrap(String text, float maxWidth) {
        String key = text + '\u0000' + Float.floatToIntBits(maxWidth);
        List<String> cached = WRAP_CACHE.get(key);
        if (cached != null) return cached;

        List<String> lines = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (String word : text.split(" ")) {
            if (word.isEmpty()) continue;
            String candidate = line.length() == 0 ? word : line + " " + word;
            if (line.length() == 0 || mc.font.width(candidate) <= maxWidth) {
                line.setLength(0);
                line.append(candidate);
            } else {
                lines.add(line.toString());
                line.setLength(0);
                line.append(word);
            }
        }
        if (line.length() > 0) lines.add(line.toString());
        List<String> result = List.copyOf(lines);
        WRAP_CACHE.put(key, result);
        return result;
    }

    /** 勾叉图标：不显示房间名时画在房间左上角那一格的中心。 */
    private void drawStateIcon(GuiGraphicsExtractor context, float x, float y, int color, boolean cross) {
        Matrix3x2fStack pose = context.pose();
        pose.pushMatrix();
        pose.translate(x, y);
        if (cross) {
            pose.rotate((float) Math.toRadians(45));
            context.fill(-1, -4, 1, 4, color);
            pose.rotate((float) Math.toRadians(90));
            context.fill(-1, -4, 1, 4, color);
        } else {
            // 再逆时针转 90°，让勾的尖角朝下、长臂朝右上（y 轴向下，所以逆时针是负角度）
            pose.rotate((float) Math.toRadians(-135));
            // 之前用 pose.scale(1, -1) 翻转，矩阵行列式变成负数，这批填充会被背面剔除掉直接看不见；
            // 改成直接把 y 坐标镜像，效果一样但不会丢渲染。左臂短、右臂长才像勾，长度一样会变成 V。
            context.fill(-1, -2, 1, 6, color);
            context.fill(-1, -2, 3, 0, color);
        }
        pose.popMatrix();
    }

    private static int stateColor(DungeonCheckmark checkmark) {
        return switch (checkmark) {
            case GREEN -> 0xFF55FF55;
            case WHITE -> 0xFFFFFFFF;
            case RED -> 0xFFFF5555;
            case NONE -> 0xFF999999;
        };
    }

    /** 勾叉图标的颜色：绿色用深绿，在黄色小 Boss 格、浅色房间背景上更清楚。 */
    private static int iconColor(DungeonCheckmark checkmark) {
        return checkmark == DungeonCheckmark.GREEN ? 0xFF008A00 : stateColor(checkmark);
    }

    /** 地图像素值 -> 原版地图实际颜色，这样门、未探索格、勾叉的颜色都和地图物品一致。 */
    private static int mapColor(byte color) {
        return MapColor.getColorFromPackedId(color & 0xFF) | 0xFF000000;
    }

    @Override
    public void renderEffect(GuiGraphicsExtractor context, DeltaTracker tickCounter, boolean force, HudOffsetAndScale settings) {
    }

    @Override
    public @Nullable String getHudName() {
        return "DungeonMap";
    }
}
