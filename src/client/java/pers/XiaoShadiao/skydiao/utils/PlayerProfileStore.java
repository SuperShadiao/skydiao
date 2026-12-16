package pers.XiaoShadiao.skydiao.utils;

import pers.XiaoShadiao.skydiao.config.ConfigManager;

import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 全局的玩家 UUID / Profile ID 状态，供各本地缓存共用。
 *
 * <p>身份由 {@code PlayerProfileListener} 统一写入（每 tick 同步玩家 UUID，
 * 聊天栏 {@code Profile ID: <uuid>} 同步 Profile ID），缓存只需注册 {@link ProfileAwareCache}
 * 就能在切号/切存档时落盘并重新加载自己的数据。
 *
 * <p>文件布局：{@code config/小沙雕_config/skydiao/<缓存名>/<玩家UUID>/<ProfileID>.json}；
 * 玩家 UUID 未就绪或 Profile ID 未知时分别落到 {@code unknown-player} / {@code unknown}。
 */
public final class PlayerProfileStore {

    public static final String UNKNOWN_PLAYER = "unknown-player";
    public static final String UNKNOWN_PROFILE = "unknown";

    private static final Pattern PROFILE_ID_PATTERN = Pattern.compile(
            "(?i)Profile ID:\\s*([0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12})");

    private static final List<ProfileAwareCache> CACHES = new CopyOnWriteArrayList<>();

    private static String playerId;
    private static String profileId;

    private PlayerProfileStore() {
    }

    /** 需要跟随身份切换的缓存。 */
    public interface ProfileAwareCache {
        /** 身份切换前调用：把旧存档里还没落盘的数据写回旧文件。 */
        default void flushBeforeProfileChange() {
        }

        /**
         * 身份切换后调用：清空内存并按当前身份重新加载。
         *
         * @param migrateUnknownData 是否把切换前未知存档的数据迁移到新存档
         */
        void reloadForProfile(boolean migrateUnknownData);
    }

    public static void register(ProfileAwareCache cache) {
        CACHES.add(cache);
    }

    /** 从聊天栏文本中提取 {@code Profile ID: <uuid>}；没有时返回 null。 */
    public static String parseProfileId(String text) {
        if (text == null || text.isEmpty()) {
            return null;
        }
        Matcher matcher = PROFILE_ID_PATTERN.matcher(text);
        return matcher.find() ? matcher.group(1) : null;
    }

    /**
     * 同步当前玩家 UUID；玩家变化时清空 Profile ID 并通知缓存重新加载。
     *
     * @return 玩家是否发生变化
     */
    public static boolean syncPlayer() {
        String current = currentPlayerId();
        if (Objects.equals(playerId, current)) {
            return false;
        }
        flushAll();
        playerId = current;
        profileId = null;
        reloadAll(false);
        return true;
    }

    /**
     * 设置 Profile ID（内部统一小写）；变化时通知缓存落盘并重新加载。
     *
     * @return Profile ID 是否发生变化
     */
    public static boolean setProfileId(String rawProfileId) {
        if (rawProfileId == null || rawProfileId.isBlank()) {
            return false;
        }
        syncPlayer();

        String normalized = rawProfileId.toLowerCase(Locale.ROOT);
        if (normalized.equals(profileId)) {
            return false;
        }
        flushAll();
        boolean migrateUnknownData = isUnknownProfile();
        profileId = normalized;
        reloadAll(migrateUnknownData);
        return true;
    }

    public static String playerId() {
        return playerId;
    }

    public static String profileId() {
        return profileId;
    }

    public static boolean isUnknownProfile() {
        return profileId == null || UNKNOWN_PROFILE.equals(profileId);
    }

    /** 指定缓存目录下当前玩家/存档的缓存文件。 */
    public static Path currentFile(String folderName) {
        String player = playerId == null || playerId.isBlank() ? UNKNOWN_PLAYER : playerId;
        String profile = profileId == null || profileId.isBlank() ? UNKNOWN_PROFILE : profileId;
        return ConfigManager.getCustomConfigFileName(folderName).toPath()
                .resolve(player)
                .resolve(profile + ".json");
    }

    private static void flushAll() {
        for (ProfileAwareCache cache : CACHES) {
            cache.flushBeforeProfileChange();
        }
    }

    private static void reloadAll(boolean migrateUnknownData) {
        for (ProfileAwareCache cache : CACHES) {
            cache.reloadForProfile(migrateUnknownData);
        }
    }

    private static String currentPlayerId() {
        return ToolList.mc.getUser() == null
                ? null
                : ToolList.mc.getUser().getProfileId().toString();
    }
}
