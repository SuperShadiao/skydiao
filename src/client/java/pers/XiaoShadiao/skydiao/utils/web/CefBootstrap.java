package pers.XiaoShadiao.skydiao.utils.web;

/**
 * 引导 DLL：把 CEF 运行时目录加入 DLL 搜索路径，加载完后再恢复。
 */
public final class CefBootstrap {

    private CefBootstrap() {
    }

    public static native void nativeSetDllDirectory(String path);

    public static native void nativeResetDllDirectory();
}
