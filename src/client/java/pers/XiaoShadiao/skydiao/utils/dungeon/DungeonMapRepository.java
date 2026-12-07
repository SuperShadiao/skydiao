package pers.XiaoShadiao.skydiao.utils.dungeon;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import pers.XiaoShadiao.skydiao.config.ConfigManager;
import pers.XiaoShadiao.skydiao.utils.MultiThreadDownloader;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

/**
 * 地牢房间数据仓库。
 *
 * <p>房间数据不再打进 mod jar，而是从 {@link #DOWNLOAD_URL} 下载到
 * {@code config<...>/dungeonMap.zip}，再用 ZipFileSystem 直接读取，不解压落盘。
 * 开发环境如果 zip 还没下载好，会回退到 classpath 下的 {@code assets/skydiao/dungeons}。
 */
public final class DungeonMapRepository {

    public static final DungeonMapRepository INSTANCE = new DungeonMapRepository();
    public static final String DOWNLOAD_URL = "https://xiaoshadiao.club/dungeonMap.zip";

    private static final String USER_AGENT = "skydiao-dungeon-map/1.0";
    private static final String CLASSPATH_ROOT = "/assets/skydiao/dungeons/";
    private static final Logger log = LogManager.getLogger();

    private final Object lock = new Object();
    private FileSystem fileSystem;
    private CompletableFuture<Void> downloadFuture;

    private DungeonMapRepository() {
    }

    public static File zipFile() {
        return ConfigManager.getCustomConfigFileName("dungeonMap.zip");
    }

    public boolean isDownloaded() {
        return zipFile().isFile();
    }

    /** 后台下载到 config 目录；文件已经存在时直接完成。 */
    public CompletableFuture<Void> ensureDownloadedAsync() {
        synchronized (lock) {
            if (downloadFuture != null && !downloadFuture.isDone()) return downloadFuture;
            downloadFuture = CompletableFuture.runAsync(() -> {
                File zip = zipFile();
                if (zip.isFile()) return;

                File temp = new File(zip.getParentFile(), zip.getName() + ".tmp");
                try {
                    zip.getParentFile().mkdirs();
                    Files.deleteIfExists(temp.toPath());
                    MultiThreadDownloader.download(DOWNLOAD_URL, temp, null, Map.of("User-Agent", USER_AGENT))
                            .addToTitle()
                            .waitOrThrowExceptionIfFailed();
                    Files.move(temp.toPath(), zip.toPath(), StandardCopyOption.REPLACE_EXISTING);
                    log.info("地牢房间数据下载完成: {} ({} bytes)", zip, zip.length());
                } catch (Exception e) {
                    try {
                        Files.deleteIfExists(temp.toPath());
                    } catch (IOException ignored) {
                    }
                    log.warn("地牢房间数据下载失败: {}", DOWNLOAD_URL, e);
                    throw new CompletionException(e);
                }
            });
            return downloadFuture;
        }
    }

    /**
     * 按 zip 内路径读取数据，例如 {@code catacombs/index.json}、{@code watertimes.json}。
     * 找不到时返回 {@code null}。
     */
    public InputStream open(String path) {
        FileSystem fs = fileSystem();
        if (fs != null) {
            Path entry = fs.getPath(path);
            try {
                if (Files.isRegularFile(entry)) {
                    return Files.newInputStream(entry);
                }
            } catch (IOException e) {
                log.warn("读取地牢数据失败: {}", path, e);
            }
        }

        // 开发环境兜底：build/resources 里仍然保留原目录
        InputStream stream = DungeonMapRepository.class.getResourceAsStream(CLASSPATH_ROOT + path);
        if (stream == null) {
            log.warn("地牢数据缺失: {}（zip 未下载或缺少该条目）", path);
        }
        return stream;
    }

    private FileSystem fileSystem() {
        FileSystem current = fileSystem;
        if (current != null && current.isOpen()) return current;

        synchronized (lock) {
            if (fileSystem != null && fileSystem.isOpen()) return fileSystem;
            File zip = zipFile();
            if (!zip.isFile()) return null;
            try {
                fileSystem = FileSystems.newFileSystem(zip.toPath(), Map.of());
                log.info("地牢房间数据已挂载: {}", zip);
                return fileSystem;
            } catch (IOException e) {
                log.warn("地牢房间数据 zip 打开失败: {}", zip, e);
                return null;
            }
        }
    }
}
