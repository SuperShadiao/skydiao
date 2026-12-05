package pers.XiaoShadiao.skydiao.utils;

import pers.XiaoShadiao.skydiao.config.ConfigManager;

import java.nio.file.Path;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 玩家 UUID / Profile ID 的存储路径解析，供各本地缓存共用。
 *
 * <p>目录取 {@link ConfigManager#getCustomConfigFileName(String)}，即
 * {@code config/小沙雕_config/skydiao/<folder>}；文件布局为
 * {@code <目录>/<玩家UUID>/<ProfileID>.json}。
 * 玩家 UUID 未就绪或 Profile ID 未知时分别落到 {@code unknown-player} / {@code unknown}。
 */
public final class PlayerProfileStore {

    public static final String UNKNOWN_PLAYER = "unknown-player";
    public static final String UNKNOWN_PROFILE = "unknown";

    private static final Pattern PROFILE_ID_PATTERN = Pattern.compile(
            "(?i)Profile ID:\\s*([0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12})");

    private final String folderName;
    /** 延迟到首次读写时再解析，避免缓存单例先于 ConfigManager 初始化。 */
    private Path directory;
    private String playerId;
    private String profileId;

    public PlayerProfileStore(String folderName) {
        this.folderName = folderName;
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
     * 同步当前玩家 UUID；玩家变化时把 Profile ID 重置为未知。
     *
     * @return 玩家是否发生变化
     */
    public boolean ensureIdentity() {
        String current = currentPlayerId();
        if (!Objects.equals(playerId, current)) {
            playerId = current;
            profileId = null;
            return true;
        }
        return false;
    }

    /**
     * 设置 Profile ID（内部统一小写）。
     *
     * @return Profile ID 是否发生变化
     */
    public boolean setProfileId(String rawProfileId) {
        if (rawProfileId == null || rawProfileId.isBlank()) {
            return false;
        }
        String normalized = rawProfileId.toLowerCase(Locale.ROOT);
        if (normalized.equals(profileId)) {
            return false;
        }
        profileId = normalized;
        return true;
    }

    public boolean isUnknownProfile() {
        return profileId == null || UNKNOWN_PROFILE.equals(profileId);
    }

    public String playerId() {
        return playerId;
    }

    public String profileId() {
        return profileId;
    }

    public Path directory() {
        if (directory == null) {
            directory = ConfigManager.getCustomConfigFileName(folderName).toPath();
        }
        return directory;
    }

    public Path currentFile() {
        String player = playerId == null || playerId.isBlank() ? UNKNOWN_PLAYER : playerId;
        String profile = profileId == null || profileId.isBlank() ? UNKNOWN_PROFILE : profileId;
        return directory().resolve(player).resolve(profile + ".json");
    }

    private static String currentPlayerId() {
        return ToolList.mc.getUser() == null
                ? null
                : ToolList.mc.getUser().getProfileId().toString();
    }
}
