package pers.XiaoShadiao.skydiao.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * 可配置岛屿装饰品（视频）配置。
 *
 * <p>配置文件和所有视频文件都放在 XiaoShadiaoIslandCosmetic 使用的 videos 文件夹下。
 * 每一项视频贴在指定方块的面上，以方块面中心为中心，实际尺寸由三个轴偏移中与该贴面相关的两个决定。
 * 方块验证列表中的方块全部存在时才会渲染，用来确认这是自己的岛屿。
 */
public final class IslandCosmeticConfig {

    /** 配置文件名 */
    public static final String CONFIG_FILE_NAME = "IslandCosmetic.json";
    /** 默认视频文件名 */
    public static final String DEFAULT_VIDEO_FILE_NAME = "custom.mp4";
    /** 默认验证方块 */
    public static final String DEFAULT_BLOCK = "minecraft:glowstone";

    private static final Logger log = LogManager.getLogger();
    private static final Gson GSON = new GsonBuilder()
            .setPrettyPrinting()
            .disableHtmlEscaping()
            .create();

    /** 视频列表，每项对应 videos 文件夹下的一个视频文件 */
    public List<Entry> videos = new ArrayList<>();

    public static File folder() {
        return ConfigManager.getCustomConfigFileName("videos");
    }

    public static File configFile() {
        return new File(folder(), CONFIG_FILE_NAME);
    }

    public static File videoFile(String videoName) {
        return new File(folder(), videoName);
    }

    public static boolean exists() {
        return configFile().isFile();
    }

    public static IslandCosmeticConfig load() {
        File file = configFile();
        if (!file.isFile()) {
            return defaults();
        }
        try {
            JsonObject jo = JsonParser.parseString(Files.readString(file.toPath(), StandardCharsets.UTF_8)).getAsJsonObject();
            IslandCosmeticConfig config = GSON.fromJson(jo, IslandCosmeticConfig.class);
            if (config == null) {
                return defaults();
            }
            if (config.videos == null) config.videos = new ArrayList<>();
            for (Entry entry : config.videos) {
                if (entry != null && entry.blocks == null) entry.blocks = new ArrayList<>();
            }
            migrateLegacy(config, jo);
            return config;
        } catch (Exception e) {
            log.warn("读取岛屿装饰品配置失败: {}", file, e);
            return defaults();
        }
    }

    /**
     * 兼容旧版配置：旧版直接在最外层写 x/y/z 等字段，验证方块也是全局一份。
     */
    private static void migrateLegacy(IslandCosmeticConfig config, JsonObject jo) {
        if (config.videos.isEmpty() && jo.has("x")) {
            Entry entry = new Entry();
            entry.x = getDouble(jo, "x", entry.x);
            entry.y = getDouble(jo, "y", entry.y);
            entry.z = getDouble(jo, "z", entry.z);
            entry.sizeX = getDouble(jo, "sizeX", entry.sizeX);
            entry.sizeY = getDouble(jo, "sizeY", entry.sizeY);
            entry.sizeZ = getDouble(jo, "sizeZ", entry.sizeZ);
            entry.rotation = getDouble(jo, "rotation", entry.rotation);
            if (jo.has("face")) {
                try {
                    entry.face = Face.valueOf(jo.get("face").getAsString());
                } catch (Exception ignored) {
                }
            }
            config.videos.add(entry);
        }

        List<BlockCondition> legacyBlocks = parseLegacyBlocks(jo);
        if (legacyBlocks.isEmpty()) return;
        // 旧版所有视频共用一份验证方块，迁移时分发给还没有验证列表的视频
        for (Entry entry : config.videos) {
            if (entry == null || !entry.blocks.isEmpty()) continue;
            for (BlockCondition condition : legacyBlocks) {
                entry.blocks.add(condition.copy());
            }
        }
    }

    private static List<BlockCondition> parseLegacyBlocks(JsonObject jo) {
        List<BlockCondition> legacyBlocks = new ArrayList<>();
        JsonElement element = jo.get("blocks");
        if (element == null || !element.isJsonArray()) return legacyBlocks;

        for (JsonElement blockElement : element.getAsJsonArray()) {
            try {
                JsonObject blockJo = blockElement.getAsJsonObject();
                legacyBlocks.add(new BlockCondition(
                        blockJo.get("block").getAsString(),
                        blockJo.get("x").getAsInt(),
                        blockJo.get("y").getAsInt(),
                        blockJo.get("z").getAsInt()));
            } catch (Exception ignored) {
            }
        }
        return legacyBlocks;
    }

    private static double getDouble(JsonObject jo, String name, double fallback) {
        try {
            return jo.has(name) ? jo.get(name).getAsDouble() : fallback;
        } catch (Exception e) {
            return fallback;
        }
    }

    public static IslandCosmeticConfig defaults() {
        IslandCosmeticConfig config = new IslandCosmeticConfig();

        Entry entry = new Entry();
        entry.blocks.add(new BlockCondition(DEFAULT_BLOCK, -18, 118, -6));
        entry.blocks.add(new BlockCondition(DEFAULT_BLOCK, -18, 118, -23));
        config.videos.add(entry);
        return config;
    }

    public void save() {
        File file = configFile();
        try {
            Files.createDirectories(file.getParentFile().toPath());
            Files.writeString(file.toPath(), GSON.toJson(this), StandardCharsets.UTF_8);
        } catch (IOException e) {
            log.warn("保存岛屿装饰品配置失败", e);
        }
    }

    public IslandCosmeticConfig copy() {
        IslandCosmeticConfig copy = new IslandCosmeticConfig();
        for (Entry entry : videos) {
            copy.videos.add(entry.copy());
        }
        return copy;
    }

    /**
     * 一项视频装饰。
     */
    public static final class Entry {

        /** videos 文件夹下的视频文件名 */
        public String video = DEFAULT_VIDEO_FILE_NAME;

        /** 视频贴附方块的坐标，支持小数 */
        public double x = -17.0D;
        public double y = 117.0D;
        public double z = -7.0D;

        /** 三个轴上的尺寸偏移（格），实际使用哪两个由贴面决定 */
        public double sizeX = 16.0D;
        public double sizeY = 9.0D;
        public double sizeZ = 16.0D;

        /** 贴面 */
        public Face face = Face.WEST;

        /** 旋转角度（度），仅贴在顶部或底部时生效 */
        public double rotation = 0.0D;

        /** 声音最大可听距离（格），0 表示不按距离衰减 */
        public int audioMaxDistance = 25;

        /** 该项视频自己的岛主方块验证列表，全部匹配才渲染；留空表示不验证 */
        public List<BlockCondition> blocks = new ArrayList<>();

        public Entry copy() {
            Entry copy = new Entry();
            copy.video = video;
            copy.x = x;
            copy.y = y;
            copy.z = z;
            copy.sizeX = sizeX;
            copy.sizeY = sizeY;
            copy.sizeZ = sizeZ;
            copy.face = face;
            copy.rotation = rotation;
            copy.audioMaxDistance = audioMaxDistance;
            for (BlockCondition condition : blocks) {
                copy.blocks.add(condition.copy());
            }
            return copy;
        }

        /**
         * 视频在贴面水平方向上的尺寸，按贴面取对应轴上的偏移。
         */
        public double quadWidth() {
            return switch (face) {
                case NORTH, SOUTH, TOP, BOTTOM -> sizeX;
                case EAST, WEST -> sizeZ;
            };
        }

        /**
         * 视频在贴面竖直方向上的尺寸，按贴面取对应轴上的偏移。
         */
        public double quadHeight() {
            return switch (face) {
                case TOP, BOTTOM -> sizeZ;
                default -> sizeY;
            };
        }

        /**
         * 渲染时使用的 yaw：贴在四个侧面时固定朝外，贴在顶部/底部时由旋转角度决定。
         */
        public float renderYaw() {
            return face.isTopOrBottom() ? (float) rotation : face.yaw();
        }
    }

    /**
     * 岛主方块验证：指定坐标必须是指定方块。
     */
    public static final class BlockCondition {

        /** 方块 ID，例如 minecraft:glowstone */
        public String block = DEFAULT_BLOCK;
        public int x;
        public int y;
        public int z;

        public BlockCondition() {
        }

        public BlockCondition(String block, int x, int y, int z) {
            this.block = block;
            this.x = x;
            this.y = y;
            this.z = z;
        }

        public BlockCondition copy() {
            return new BlockCondition(block, x, y, z);
        }
    }

    /**
     * 贴面。四个侧面不可旋转，顶部/底部可绕竖直轴旋转。
     */
    public enum Face {
        NORTH("北面", 180.0F, 0.0F),
        SOUTH("南面", 0.0F, 0.0F),
        EAST("东面", 90.0F, 0.0F),
        WEST("西面", 270.0F, 0.0F),
        TOP("顶部", 0.0F, -90.0F),
        BOTTOM("底部", 0.0F, 90.0F);

        private final String displayName;
        private final float yaw;
        private final float pitch;

        Face(String displayName, float yaw, float pitch) {
            this.displayName = displayName;
            this.yaw = yaw;
            this.pitch = pitch;
        }

        public String displayName() {
            return displayName;
        }

        public float yaw() {
            return yaw;
        }

        public float pitch() {
            return pitch;
        }

        public boolean isTopOrBottom() {
            return this == TOP || this == BOTTOM;
        }

        public Face next() {
            Face[] faces = values();
            return faces[(ordinal() + 1) % faces.length];
        }
    }
}
