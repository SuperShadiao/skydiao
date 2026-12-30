package pers.XiaoShadiao.skydiao.utils.web;

import pers.XiaoShadiao.skydiao.utils.MultiThreadDownloader;
import pers.XiaoShadiao.skydiao.utils.ToolList;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Enumeration;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * CEF 运行时（libcef、资源、宿主 DLL）不打包进 mod，首次使用时下载到游戏目录。
 */
public final class CefRuntime {

    /** 运行时版本：DLL 有改动时递增，旧运行时会重新解压覆盖。 */
    private static final String RUNTIME_VERSION = "8";
    /**
     * 每个运行时版本用独立 URL（文件名带版本号）：服务器上只新增、不覆盖旧包，
     * 否则已发布的旧版本会下载到新包、MD5 校验失败而一直拿不到运行时。
     */
    private static final String ZIP_URL =
            "https://assets.xiaoshadiao.club/cef/skydiao-cef-windows64_v" + RUNTIME_VERSION + ".zip";
    private static final String ZIP_MD5 = "367F7AA5D099FAD6C70FD825130FDD0F";
    private static final String VERSION_FILE = "version.txt";
    /** 下载前的磁盘余量要求：压缩包 + 解压后的文件，留一点冗余。 */
    private static final long REQUIRED_FREE_BYTES = 600L * 1024 * 1024;

    private CefRuntime() {
    }

    /**
     * 运行时包只有 Windows x64 版本，其它系统（Linux/Mac、32 位 JVM）直接跳过，
     * 既不会下载也不会尝试加载 DLL。
     */
    public static boolean isSupportedPlatform() {
        String os = System.getProperty("os.name", "");
        String arch = System.getProperty("os.arch", "");
        boolean windows = os.toLowerCase(Locale.ROOT).contains("win");
        boolean x64 = "amd64".equalsIgnoreCase(arch) || "x86_64".equalsIgnoreCase(arch);
        return windows && x64;
    }

    /**
     * 确保运行时可用。
     *
     * @return 运行时目录；系统不支持或下载解压失败时返回 null（调用方必须处理 null）
     */
    public static Path ensure(Path gameDir) {
        Path cefDir = gameDir.resolve("skydiao").resolve("cef");
        Path runtime = cefDir.resolve("runtime");
        Path marker = runtime.resolve(VERSION_FILE);
        if (Files.isRegularFile(runtime.resolve("skydiao_cef.dll"))
                && RUNTIME_VERSION.equals(readVersion(marker))) {
            return runtime;
        }
        if (!isSupportedPlatform()) {
            ToolList.getInstance().log.warn("当前系统不支持网页屏幕（仅提供 Windows x64 运行时），跳过下载: "
                    + System.getProperty("os.name") + " / " + System.getProperty("os.arch"));
            return null;
        }

        Path zip = cefDir.resolve("skydiao-cef-windows64.zip");
        try {
            Files.createDirectories(cefDir);
            if (Files.getFileStore(cefDir).getUsableSpace() < REQUIRED_FREE_BYTES) {
                ToolList.getInstance().log.error("磁盘剩余空间不足，跳过 CEF 运行时下载: " + cefDir);
                return null;
            }
            boolean zipValid = Files.isRegularFile(zip)
                    && Files.size(zip) >= 1024L
                    && ToolList.getInstance().verifyFileWithMD5(zip.toFile(), ZIP_MD5);
            if (!zipValid) {
                Files.deleteIfExists(zip);
                ToolList.getInstance().log.info("下载 CEF 运行时: " + ZIP_URL);
                MultiThreadDownloader.download(ZIP_URL, zip.toFile(), ZIP_MD5)
                        .addToTitle().waitOrThrowThrowableIfFailed();
                if (!Files.isRegularFile(zip)
                        || !ToolList.getInstance().verifyFileWithMD5(zip.toFile(), ZIP_MD5)) {
                    throw new IOException("CEF 运行时下载校验失败");
                }
            }
            ToolList.getInstance().log.info("解压 CEF 运行时");
            unzip(zip, runtime);
            Files.deleteIfExists(zip);
            if (Files.isRegularFile(runtime.resolve("skydiao_cef.dll"))) {
                Files.writeString(marker, RUNTIME_VERSION);
                return runtime;
            }
            ToolList.getInstance().log.error("CEF 运行时解压后缺少 skydiao_cef.dll");
        } catch (Throwable t) {
            // 网络失败/校验失败/磁盘错误都在这里兜住：只禁用网页屏幕，绝不向调用方抛异常
            ToolList.getInstance().log.error("准备 CEF 运行时失败（网络或磁盘问题），网页屏幕本次不可用");
            ToolList.getInstance().log.catching(t);
        }
        try {
            // 删掉残缺的包，避免下次把坏包当成有效缓存
            Files.deleteIfExists(zip);
        } catch (IOException ignored) {
        }
        return null;
    }

    private static String readVersion(Path marker) {
        try {
            return Files.isRegularFile(marker) ? Files.readString(marker).trim() : null;
        } catch (IOException e) {
            return null;
        }
    }

    /**
     * 用 ZipFile（读中央目录）解压，而不是 ZipInputStream（只信本地文件头）。
     * 7z 之类的工具打出来的包，某些条目本地头里的原始大小是错的（例如
     * chrome_100_percent.pak 写成 1.6GB），ZipInputStream 会直接抛 invalid entry size，
     * 中央目录里的长度和 CRC 才是可靠的。
     */
    private static void unzip(Path zip, Path target) throws IOException {
        try (ZipFile zipFile = new ZipFile(zip.toFile())) {
            Enumeration<? extends ZipEntry> entries = zipFile.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                Path out = target.resolve(entry.getName()).normalize();
                if (!out.startsWith(target)) {
                    continue;
                }
                if (entry.isDirectory()) {
                    Files.createDirectories(out);
                    continue;
                }
                Files.createDirectories(out.getParent());
                try (InputStream in = zipFile.getInputStream(entry)) {
                    Files.copy(in, out, StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
    }
}
