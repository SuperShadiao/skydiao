// 通过 JNI_OnLoad 以及库构造函数主动注册 native 方法。
// 某些 Android JVM（Pojav/Zalith）从非标准目录 System.load 后按名称查找 JNI 符号会失败，
// 这里在库加载阶段直接 RegisterNatives，绕过 dlsym 名称匹配。

#include <jni.h>

#include <cstdio>
#include <cstring>
#include <dlfcn.h>

extern "C" {

JNIEXPORT jlong JNICALL
Java_pers_XiaoShadiao_skydiao_utils_video_NativeVideoDecoder_nativeOpen(
        JNIEnv*, jclass, jstring);
JNIEXPORT jint JNICALL
Java_pers_XiaoShadiao_skydiao_utils_video_NativeVideoDecoder_nativeWidth(
        JNIEnv*, jclass, jlong);
JNIEXPORT jint JNICALL
Java_pers_XiaoShadiao_skydiao_utils_video_NativeVideoDecoder_nativeHeight(
        JNIEnv*, jclass, jlong);
JNIEXPORT jlong JNICALL
Java_pers_XiaoShadiao_skydiao_utils_video_NativeVideoDecoder_nativeDurationMicros(
        JNIEnv*, jclass, jlong);
JNIEXPORT jlong JNICALL
Java_pers_XiaoShadiao_skydiao_utils_video_NativeVideoDecoder_nativeDecode(
        JNIEnv*, jclass, jlong, jlong);
JNIEXPORT jboolean JNICALL
Java_pers_XiaoShadiao_skydiao_utils_video_NativeVideoDecoder_nativeSeek(
        JNIEnv*, jclass, jlong, jlong);
JNIEXPORT jstring JNICALL
Java_pers_XiaoShadiao_skydiao_utils_video_NativeVideoDecoder_nativeLastError(
        JNIEnv*, jclass);
JNIEXPORT void JNICALL
Java_pers_XiaoShadiao_skydiao_utils_video_NativeVideoDecoder_nativeClose(
        JNIEnv*, jclass, jlong);

JNIEXPORT jlong JNICALL
Java_pers_XiaoShadiao_skydiao_utils_video_NativeAudioDecoder_nativeOpen(
        JNIEnv*, jclass, jstring);
JNIEXPORT jint JNICALL
Java_pers_XiaoShadiao_skydiao_utils_video_NativeAudioDecoder_nativeSampleRate(
        JNIEnv*, jclass, jlong);
JNIEXPORT jint JNICALL
Java_pers_XiaoShadiao_skydiao_utils_video_NativeAudioDecoder_nativeChannels(
        JNIEnv*, jclass, jlong);
JNIEXPORT jlong JNICALL
Java_pers_XiaoShadiao_skydiao_utils_video_NativeAudioDecoder_nativeDurationMicros(
        JNIEnv*, jclass, jlong);
JNIEXPORT jint JNICALL
Java_pers_XiaoShadiao_skydiao_utils_video_NativeAudioDecoder_nativeDecode(
        JNIEnv*, jclass, jlong, jlong, jint);
JNIEXPORT jlong JNICALL
Java_pers_XiaoShadiao_skydiao_utils_video_NativeAudioDecoder_nativeTimestampMicros(
        JNIEnv*, jclass, jlong);
JNIEXPORT jboolean JNICALL
Java_pers_XiaoShadiao_skydiao_utils_video_NativeAudioDecoder_nativeSeek(
        JNIEnv*, jclass, jlong, jlong);
JNIEXPORT void JNICALL
Java_pers_XiaoShadiao_skydiao_utils_video_NativeAudioDecoder_nativeClose(
        JNIEnv*, jclass, jlong);

}

namespace {

#define SKYDIAO_FN(name) reinterpret_cast<void*>(name)

const JNINativeMethod kVideoMethods[] = {
        { const_cast<char*>("nativeOpen"), const_cast<char*>("(Ljava/lang/String;)J"),
          SKYDIAO_FN(Java_pers_XiaoShadiao_skydiao_utils_video_NativeVideoDecoder_nativeOpen) },
        { const_cast<char*>("nativeWidth"), const_cast<char*>("(J)I"),
          SKYDIAO_FN(Java_pers_XiaoShadiao_skydiao_utils_video_NativeVideoDecoder_nativeWidth) },
        { const_cast<char*>("nativeHeight"), const_cast<char*>("(J)I"),
          SKYDIAO_FN(Java_pers_XiaoShadiao_skydiao_utils_video_NativeVideoDecoder_nativeHeight) },
        { const_cast<char*>("nativeDurationMicros"), const_cast<char*>("(J)J"),
          SKYDIAO_FN(Java_pers_XiaoShadiao_skydiao_utils_video_NativeVideoDecoder_nativeDurationMicros) },
        { const_cast<char*>("nativeDecode"), const_cast<char*>("(JJ)J"),
          SKYDIAO_FN(Java_pers_XiaoShadiao_skydiao_utils_video_NativeVideoDecoder_nativeDecode) },
        { const_cast<char*>("nativeSeek"), const_cast<char*>("(JJ)Z"),
          SKYDIAO_FN(Java_pers_XiaoShadiao_skydiao_utils_video_NativeVideoDecoder_nativeSeek) },
        { const_cast<char*>("nativeLastError"), const_cast<char*>("()Ljava/lang/String;"),
          SKYDIAO_FN(Java_pers_XiaoShadiao_skydiao_utils_video_NativeVideoDecoder_nativeLastError) },
        { const_cast<char*>("nativeClose"), const_cast<char*>("(J)V"),
          SKYDIAO_FN(Java_pers_XiaoShadiao_skydiao_utils_video_NativeVideoDecoder_nativeClose) },
};

const JNINativeMethod kAudioMethods[] = {
        { const_cast<char*>("nativeOpen"), const_cast<char*>("(Ljava/lang/String;)J"),
          SKYDIAO_FN(Java_pers_XiaoShadiao_skydiao_utils_video_NativeAudioDecoder_nativeOpen) },
        { const_cast<char*>("nativeSampleRate"), const_cast<char*>("(J)I"),
          SKYDIAO_FN(Java_pers_XiaoShadiao_skydiao_utils_video_NativeAudioDecoder_nativeSampleRate) },
        { const_cast<char*>("nativeChannels"), const_cast<char*>("(J)I"),
          SKYDIAO_FN(Java_pers_XiaoShadiao_skydiao_utils_video_NativeAudioDecoder_nativeChannels) },
        { const_cast<char*>("nativeDurationMicros"), const_cast<char*>("(J)J"),
          SKYDIAO_FN(Java_pers_XiaoShadiao_skydiao_utils_video_NativeAudioDecoder_nativeDurationMicros) },
        { const_cast<char*>("nativeDecode"), const_cast<char*>("(JJI)I"),
          SKYDIAO_FN(Java_pers_XiaoShadiao_skydiao_utils_video_NativeAudioDecoder_nativeDecode) },
        { const_cast<char*>("nativeTimestampMicros"), const_cast<char*>("(J)J"),
          SKYDIAO_FN(Java_pers_XiaoShadiao_skydiao_utils_video_NativeAudioDecoder_nativeTimestampMicros) },
        { const_cast<char*>("nativeSeek"), const_cast<char*>("(JJ)Z"),
          SKYDIAO_FN(Java_pers_XiaoShadiao_skydiao_utils_video_NativeAudioDecoder_nativeSeek) },
        { const_cast<char*>("nativeClose"), const_cast<char*>("(J)V"),
          SKYDIAO_FN(Java_pers_XiaoShadiao_skydiao_utils_video_NativeAudioDecoder_nativeClose) },
};

// 直接用 System.out 输出，游戏日志里能看到（stderr 在部分启动器里不可见）
void logMessage(JNIEnv* env, const char* message) {
    if (env == nullptr) {
        return;
    }
    jclass systemClass = env->FindClass("java/lang/System");
    if (systemClass == nullptr) {
        env->ExceptionClear();
        return;
    }
    jfieldID outField = env->GetStaticFieldID(systemClass, "out", "Ljava/io/PrintStream;");
    if (outField == nullptr) {
        env->ExceptionClear();
        env->DeleteLocalRef(systemClass);
        return;
    }
    jobject out = env->GetStaticObjectField(systemClass, outField);
    if (out == nullptr) {
        env->ExceptionClear();
        env->DeleteLocalRef(systemClass);
        return;
    }
    jclass streamClass = env->GetObjectClass(out);
    jmethodID println = env->GetMethodID(streamClass, "println", "(Ljava/lang/String;)V");
    if (println != nullptr) {
        jstring text = env->NewStringUTF(message);
        env->CallVoidMethod(out, println, text);
        env->DeleteLocalRef(text);
    } else {
        env->ExceptionClear();
    }
    env->DeleteLocalRef(streamClass);
    env->DeleteLocalRef(out);
    env->DeleteLocalRef(systemClass);
}

/**
 * 先按 JNI 默认规则找类；失败后改用当前线程的 context ClassLoader。
 */
jclass findClass(JNIEnv* env, const char* slashName, const char* dotName) {
    jclass clazz = env->FindClass(slashName);
    if (clazz != nullptr) {
        return clazz;
    }
    env->ExceptionClear();

    jclass threadClass = env->FindClass("java/lang/Thread");
    if (threadClass == nullptr) {
        env->ExceptionClear();
        return nullptr;
    }
    jmethodID currentThread = env->GetStaticMethodID(
            threadClass, "currentThread", "()Ljava/lang/Thread;");
    if (currentThread == nullptr) {
        env->ExceptionClear();
        env->DeleteLocalRef(threadClass);
        return nullptr;
    }
    jobject thread = env->CallStaticObjectMethod(threadClass, currentThread);
    jmethodID getLoader = env->GetMethodID(
            threadClass, "getContextClassLoader", "()Ljava/lang/ClassLoader;");
    jobject loader = nullptr;
    if (getLoader != nullptr) {
        loader = env->CallObjectMethod(thread, getLoader);
    } else {
        env->ExceptionClear();
    }
    if (loader == nullptr) {
        jclass threadObjClass = env->GetObjectClass(thread);
        jmethodID getClassLoader = env->GetMethodID(
                threadObjClass, "getClassLoader", "()Ljava/lang/ClassLoader;");
        if (getClassLoader != nullptr) {
            loader = env->CallObjectMethod(thread, getClassLoader);
        } else {
            env->ExceptionClear();
        }
        env->DeleteLocalRef(threadObjClass);
    }
    env->DeleteLocalRef(thread);
    env->DeleteLocalRef(threadClass);
    if (loader == nullptr) {
        env->ExceptionClear();
        return nullptr;
    }

    jclass loaderClass = env->FindClass("java/lang/ClassLoader");
    jmethodID loadClass = env->GetMethodID(
            loaderClass, "loadClass", "(Ljava/lang/String;)Ljava/lang/Class;");
    if (loadClass == nullptr) {
        env->ExceptionClear();
        env->DeleteLocalRef(loaderClass);
        env->DeleteLocalRef(loader);
        return nullptr;
    }
    jstring name = env->NewStringUTF(dotName);
    jobject result = env->CallObjectMethod(loader, loadClass, name);
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        result = nullptr;
    }
    env->DeleteLocalRef(name);
    env->DeleteLocalRef(loaderClass);
    env->DeleteLocalRef(loader);
    return reinterpret_cast<jclass>(result);
}

void registerClass(JNIEnv* env, const char* slashName, const char* dotName,
                   const JNINativeMethod* methods, int count, const char* tag) {
    jclass clazz = findClass(env, slashName, dotName);
    char buffer[320];
    if (clazz == nullptr) {
        snprintf(buffer, sizeof(buffer), "[skydiao-jni] %s class not found: %s", tag, dotName);
        logMessage(env, buffer);
        return;
    }
    jint result = env->RegisterNatives(clazz, methods, count);
    env->DeleteLocalRef(clazz);
    if (result != JNI_OK) {
        env->ExceptionClear();
        snprintf(buffer, sizeof(buffer), "[skydiao-jni] %s RegisterNatives failed: %s", tag, dotName);
        logMessage(env, buffer);
    } else {
        snprintf(buffer, sizeof(buffer), "[skydiao-jni] %s registered: %s", tag, dotName);
        logMessage(env, buffer);
    }
}

void registerAll(JNIEnv* env, const char* tag) {
    registerClass(env, "pers/XiaoShadiao/skydiao/utils/video/NativeVideoDecoder",
                  "pers.XiaoShadiao.skydiao.utils.video.NativeVideoDecoder",
                  kVideoMethods,
                  static_cast<int>(sizeof(kVideoMethods) / sizeof(kVideoMethods[0])), tag);
    registerClass(env, "pers/XiaoShadiao/skydiao/utils/video/NativeAudioDecoder",
                  "pers.XiaoShadiao.skydiao.utils.video.NativeAudioDecoder",
                  kAudioMethods,
                  static_cast<int>(sizeof(kAudioMethods) / sizeof(kAudioMethods[0])), tag);
}

/**
 * 构造函数阶段没有 JNIEnv，用外部存储文件 + stderr 记录诊断信息。
 */
void traceLog(const char* message) {
    char package[256] = {0};
    FILE* cmdline = fopen("/proc/self/cmdline", "r");
    if (cmdline != nullptr) {
        size_t read = fread(package, 1, sizeof(package) - 1, cmdline);
        fclose(cmdline);
        if (read == 0) {
            package[0] = '\0';
        }
    }

    FILE* out = nullptr;
    if (package[0] != '\0') {
        char path[512];
        snprintf(path, sizeof(path),
                 "/storage/emulated/0/Android/data/%s/files/skydiao-jni.log", package);
        out = fopen(path, "a");
    }
    if (out == nullptr) {
        out = fopen("/sdcard/skydiao-jni.log", "a");
    }
    if (out != nullptr) {
        fprintf(out, "%s\n", message);
        fclose(out);
    }
    fprintf(stderr, "[skydiao-jni] %s\n", message);
    fflush(stderr);
}

using GetCreatedJavaVMsFn = jint (JNICALL*)(JavaVM**, jsize, jsize*);

/**
 * 依次尝试 RTLD_DEFAULT、libjvm.so、/proc/self/maps 中的绝对路径获取 JVM。
 */
JavaVM* findJavaVm() {
    auto getVMs = reinterpret_cast<GetCreatedJavaVMsFn>(
            dlsym(RTLD_DEFAULT, "JNI_GetCreatedJavaVMs"));
    if (getVMs == nullptr) {
        void* jvm = dlopen("libjvm.so", RTLD_NOW | RTLD_NOLOAD);
        if (jvm != nullptr) {
            getVMs = reinterpret_cast<GetCreatedJavaVMsFn>(
                    dlsym(jvm, "JNI_GetCreatedJavaVMs"));
        }
    }
    if (getVMs == nullptr) {
        FILE* maps = fopen("/proc/self/maps", "r");
        if (maps != nullptr) {
            char line[1024];
            while (fgets(line, sizeof(line), maps) != nullptr) {
                char* hit = strstr(line, "/libjvm.so");
                if (hit == nullptr) {
                    continue;
                }
                char* start = hit;
                while (start > line && start[-1] != ' ') {
                    --start;
                }
                char path[512];
                size_t length = strcspn(start, "\n");
                if (length == 0 || length >= sizeof(path)) {
                    break;
                }
                memcpy(path, start, length);
                path[length] = '\0';
                void* handle = dlopen(path, RTLD_NOW | RTLD_NOLOAD);
                if (handle != nullptr) {
                    getVMs = reinterpret_cast<GetCreatedJavaVMsFn>(
                            dlsym(handle, "JNI_GetCreatedJavaVMs"));
                }
                break;
            }
            fclose(maps);
        }
    }
    if (getVMs == nullptr) {
        return nullptr;
    }
    JavaVM* vm = nullptr;
    jsize count = 0;
    if (getVMs(&vm, 1, &count) != JNI_OK || vm == nullptr || count == 0) {
        return nullptr;
    }
    return vm;
}

/**
 * 某些 JVM 不调用 JNI_OnLoad（或调用时找不到符号），
 * 在构造函数里主动获取 JVM 后直接注册。
 */
__attribute__((constructor))
void skydiaoBootstrap() {
    traceLog("constructor enter");

    Dl_info info = {};
    if (dladdr(reinterpret_cast<void*>(&skydiaoBootstrap), &info) != 0
            && info.dli_fname != nullptr) {
        // 把自身提升到全局符号作用域，兼容按 RTLD_DEFAULT 查找符号的 JVM
        void* self = dlopen(info.dli_fname, RTLD_NOW | RTLD_GLOBAL | RTLD_NOLOAD);
        traceLog(self != nullptr ? "global promote ok" : "global promote failed");
    }

    JavaVM* vm = findJavaVm();
    if (vm == nullptr) {
        traceLog("java vm not found");
        return;
    }
    traceLog("java vm found");

    JNIEnv* env = nullptr;
    if (vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) != JNI_OK || env == nullptr) {
        traceLog("get env failed");
        return;
    }
    registerAll(env, "constructor");
    traceLog("constructor done");
}

} // namespace

JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM* vm, void*) {
    JNIEnv* env = nullptr;
    if (vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) == JNI_OK && env != nullptr) {
        logMessage(env, "[skydiao-jni] JNI_OnLoad");
        registerAll(env, "JNI_OnLoad");
    }
    return JNI_VERSION_1_6;
}
