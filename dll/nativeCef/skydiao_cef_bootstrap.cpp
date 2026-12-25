// 极小的引导 DLL：在加载 libcef 前把运行时目录加入 DLL 搜索路径。
#ifndef NOMINMAX
#define NOMINMAX
#endif

#include <jni.h>
#include <windows.h>

extern "C" JNIEXPORT void JNICALL
Java_pers_XiaoShadiao_skydiao_utils_web_CefBootstrap_nativeSetDllDirectory(
        JNIEnv* env, jclass, jstring jpath) {
    if (jpath == nullptr) {
        return;
    }
    // Java 字符串是 UTF-16，直接用宽字符版本；GetStringUTFChars + SetDllDirectoryA
    // 在含中文等非 ANSI 字符的路径上会拿到错乱的字节，导致目录根本加不进去
    const jchar* path = env->GetStringChars(jpath, nullptr);
    if (path != nullptr) {
        SetDllDirectoryW(reinterpret_cast<LPCWSTR>(path));
        env->ReleaseStringChars(jpath, path);
    }
}

extern "C" JNIEXPORT void JNICALL
Java_pers_XiaoShadiao_skydiao_utils_web_CefBootstrap_nativeResetDllDirectory(
        JNIEnv*, jclass) {
    SetDllDirectoryW(nullptr);
}
