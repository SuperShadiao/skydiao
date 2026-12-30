// skydiao CEF 宿主：离屏渲染 + JNI 桥接。
// 画面通过 OnPaint(BGRA) 转 RGBA 回调 Java，输入通过 CefBrowserHost::Send*Event 注入。

#ifndef NOMINMAX
#define NOMINMAX
#endif

#include <jni.h>

#include "include/cef_app.h"
#include "include/cef_audio_handler.h"
#include "include/cef_browser.h"
#include "include/cef_client.h"
#include "include/cef_display_handler.h"
#include "include/cef_life_span_handler.h"
#include "include/cef_load_handler.h"
#include "include/cef_render_handler.h"
#include "include/cef_task.h"

#include <windows.h>

#include <cstdint>
#include <mutex>
#include <string>
#include <vector>

namespace {

JavaVM* g_vm = nullptr;
jclass g_nativeClass = nullptr;
jmethodID g_onPaint = nullptr;
jmethodID g_onAudio = nullptr;
jmethodID g_onLockState = nullptr;
jmethodID g_onConsole = nullptr;
jmethodID g_onLoadError = nullptr;
int g_audioChannels = 2;
int g_audioSampleRate = 48000;

// CEF 给的是 UTF-8，Java 需要 UTF-16；NewStringUTF 只接受 modified UTF-8，
// 页面日志里出现 emoji 之类的字符会解坏，这里统一走系统转换
jstring Utf8ToJava(JNIEnv* env, const std::string& text) {
    if (text.empty()) {
        return env->NewStringUTF("");
    }
    const int length = static_cast<int>(text.size());
    int wideLength = MultiByteToWideChar(CP_UTF8, 0, text.c_str(), length, nullptr, 0);
    if (wideLength <= 0) {
        return env->NewStringUTF("");
    }
    std::wstring wide(static_cast<size_t>(wideLength), L'\0');
    MultiByteToWideChar(CP_UTF8, 0, text.c_str(), length, &wide[0], wideLength);
    return env->NewString(reinterpret_cast<const jchar*>(wide.data()), wideLength);
}

// OSR 下 requestPointerLock 会被 Chromium 拒绝，这里伪造锁定状态，
// 并暴露 __skydiaoMove(dx, dy) 供 Java 投递带 movementX/Y 的合成 mousemove。
const char kPointerLockShim[] = R"JS((function () {
  if (window.__skydiaoPointerShim) { return; }
  window.__skydiaoPointerShim = true;
  var locked = null;
  function report() {
    try { console.log('skydiao:pl:' + (locked ? '1' : '0')); } catch (e) {}
  }
  try {
    Object.defineProperty(Document.prototype, 'pointerLockElement', {
      configurable: true,
      get: function () { return locked; }
    });
    Element.prototype.requestPointerLock = function () {
      locked = this;
      setTimeout(function () {
        document.dispatchEvent(new Event('pointerlockchange'));
      }, 0);
      return Promise.resolve();
    };
    Document.prototype.exitPointerLock = function () {
      locked = null;
      setTimeout(function () {
        document.dispatchEvent(new Event('pointerlockchange'));
      }, 0);
    };
  } catch (e) {}
  document.addEventListener('pointerlockchange', report);
  window.__skydiaoMove = function (dx, dy) {
    var target = document.pointerLockElement || document.body || document.documentElement;
    if (!target) { return; }
    target.dispatchEvent(new MouseEvent('mousemove', {
      bubbles: true, cancelable: true, view: window,
      clientX: Math.round(window.innerWidth / 2),
      clientY: Math.round(window.innerHeight / 2),
      movementX: dx, movementY: dy
    }));
  };
})();)JS";

// 页面加载完成后把浏览器能力打到 console：Java 侧会把这些 skydiao:diag 前缀的日志
// 转进 mod 日志，用来排查“当前浏览器无法运行云·原神”这类兼容性判断
const char kDiagnosticsScript[] = R"JS((function () {
  function log(s) { try { console.log('skydiao:diag ' + s); } catch (e) {} }
  try {
    log('ua=' + navigator.userAgent);
    log('secure=' + window.isSecureContext + ' visibility=' + document.visibilityState);
    log('rtc=' + (typeof RTCPeerConnection)
        + ' mediaDevices=' + (navigator.mediaDevices ? 'yes' : 'no')
        + ' webdriver=' + navigator.webdriver);
    log('hw=' + navigator.hardwareConcurrency + ' mem=' + (navigator.deviceMemory || '?')
        + ' viewport=' + window.innerWidth + 'x' + window.innerHeight
        + ' screen=' + screen.width + 'x' + screen.height);
    if (window.MediaSource) {
      log('h264=' + MediaSource.isTypeSupported('video/mp4; codecs="avc1.42E01E"')
          + ' h265=' + MediaSource.isTypeSupported('video/mp4; codecs="hvc1.1.6.L93.B0"')
          + ' vp8=' + MediaSource.isTypeSupported('video/webm; codecs="vp8, vorbis"')
          + ' opus=' + MediaSource.isTypeSupported('audio/webm; codecs="opus"'));
    } else {
      log('no-mediasource');
    }
    var canvas = document.createElement('canvas');
    var gl = canvas.getContext('webgl2') || canvas.getContext('webgl');
    log('webgl=' + (gl ? gl.getParameter(gl.VERSION) : 'none'));
    if (window.RTCPeerConnection) {
      try {
        var caps = RTCRtpReceiver.getCapabilities('video');
        var codecs = (caps && caps.codecs ? caps.codecs : []).map(function (c) { return c.mimeType; });
        log('video-codecs=' + codecs.join(','));
      } catch (e) { log('codecs-error ' + e); }
    }
  } catch (e) {
    log('error ' + e);
  }
})();)JS";

std::mutex g_mutex;
CefRefPtr<CefBrowser> g_browser;
int g_viewWidth = 1280;
int g_viewHeight = 720;
bool g_initialized = false;

std::string toUtf8(JNIEnv* env, jstring value) {
    if (value == nullptr) {
        return std::string();
    }
    const char* chars = env->GetStringUTFChars(value, nullptr);
    if (chars == nullptr) {
        return std::string();
    }
    std::string result(chars);
    env->ReleaseStringUTFChars(value, chars);
    return result;
}

// 宿主 jar 与 DLL 版本不一致时缺哪个回调就少哪个功能，不要直接崩
jmethodID findStaticMethod(JNIEnv* env, jclass cls, const char* name, const char* signature) {
    jmethodID id = env->GetStaticMethodID(cls, name, signature);
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        return nullptr;
    }
    return id;
}

CefRefPtr<CefBrowser> currentBrowser() {
    std::lock_guard<std::mutex> lock(g_mutex);
    return g_browser;
}

class SkydiaoApp : public CefApp, public CefBrowserProcessHandler {
public:
    CefRefPtr<CefBrowserProcessHandler> GetBrowserProcessHandler() override {
        return this;
    }
    void OnContextInitialized() override {}
    IMPLEMENT_REFCOUNTING(SkydiaoApp);
};

class SkydiaoAudioHandler : public CefAudioHandler {
public:
    bool GetAudioParameters(CefRefPtr<CefBrowser> browser, CefAudioParameters& params) override {
        return true;
    }

    void OnAudioStreamStarted(CefRefPtr<CefBrowser> browser,
                              const CefAudioParameters& params, int channels) override {
        std::lock_guard<std::mutex> lock(g_mutex);
        g_audioChannels = channels > 0 ? channels : 2;
        g_audioSampleRate = params.sample_rate > 0 ? params.sample_rate : 48000;
    }

    void OnAudioStreamPacket(CefRefPtr<CefBrowser> browser, const float** data,
                             int frames, int64_t pts) override {
        if (data == nullptr || frames <= 0) {
            return;
        }
        // 隐藏的登录/检测弹窗的声音不要混进主页面
        if (browser != nullptr && browser->IsPopup()) {
            return;
        }
        if (g_vm == nullptr || g_nativeClass == nullptr || g_onAudio == nullptr) {
            return;
        }
        const int channels = g_audioChannels > 0 ? g_audioChannels : 2;
        const int rate = g_audioSampleRate > 0 ? g_audioSampleRate : 48000;

        // CEF 给的是每声道独立的 float 采样，这里合成交错的 16 位 PCM
        std::vector<int16_t> pcm(static_cast<size_t>(frames) * channels);
        for (int ch = 0; ch < channels; ++ch) {
            const float* src = data[ch];
            if (src == nullptr) {
                continue;
            }
            for (int i = 0; i < frames; ++i) {
                float v = src[i];
                if (v > 1.0F) {
                    v = 1.0F;
                } else if (v < -1.0F) {
                    v = -1.0F;
                }
                pcm[static_cast<size_t>(i) * channels + ch] = static_cast<int16_t>(v * 32767.0F);
            }
        }

        JNIEnv* env = nullptr;
        bool attached = false;
        if (g_vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_8) != JNI_OK) {
            if (g_vm->AttachCurrentThread(reinterpret_cast<void**>(&env), nullptr) != JNI_OK) {
                return;
            }
            attached = true;
        }
        const jsize byteCount = static_cast<jsize>(pcm.size() * sizeof(int16_t));
        jbyteArray array = env->NewByteArray(byteCount);
        if (array != nullptr) {
            env->SetByteArrayRegion(array, 0, byteCount,
                                    reinterpret_cast<const jbyte*>(pcm.data()));
            env->CallStaticVoidMethod(g_nativeClass, g_onAudio, array, channels, rate);
            env->DeleteLocalRef(array);
        }
        if (env->ExceptionCheck()) {
            env->ExceptionClear();
        }
        if (attached) {
            g_vm->DetachCurrentThread();
        }
    }

    void OnAudioStreamStopped(CefRefPtr<CefBrowser> browser) override {}

    void OnAudioStreamError(CefRefPtr<CefBrowser> browser, const CefString& message) override {}

    IMPLEMENT_REFCOUNTING(SkydiaoAudioHandler);
};

class SkydiaoRenderHandler : public CefRenderHandler {
public:
    SkydiaoRenderHandler(int width, int height) : width_(width), height_(height) {}

    void GetViewRect(CefRefPtr<CefBrowser> browser, CefRect& rect) override {
        std::lock_guard<std::mutex> lock(g_mutex);
        rect = CefRect(0, 0, g_viewWidth, g_viewHeight);
    }

    void OnPaint(CefRefPtr<CefBrowser> browser, PaintElementType type,
                 const RectList& dirtyRects, const void* buffer, int width, int height) override {
        // 弹窗（登录安全检测等）是隐藏的 OSR 浏览器，不要画到主页面的屏幕上
        if (browser != nullptr && browser->IsPopup()) {
            return;
        }
        if (type != PET_VIEW || buffer == nullptr || width <= 0 || height <= 0) {
            return;
        }
        if (g_vm == nullptr || g_nativeClass == nullptr || g_onPaint == nullptr) {
            return;
        }

        const size_t pixelCount = static_cast<size_t>(width) * static_cast<size_t>(height);
        std::vector<uint8_t> rgba(pixelCount * 4);
        const uint8_t* src = static_cast<const uint8_t*>(buffer);
        for (size_t i = 0; i < pixelCount; ++i) {
            rgba[i * 4] = src[i * 4 + 2];
            rgba[i * 4 + 1] = src[i * 4 + 1];
            rgba[i * 4 + 2] = src[i * 4];
            rgba[i * 4 + 3] = src[i * 4 + 3];
        }

        JNIEnv* env = nullptr;
        bool attached = false;
        if (g_vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_8) != JNI_OK) {
            if (g_vm->AttachCurrentThread(reinterpret_cast<void**>(&env), nullptr) != JNI_OK) {
                return;
            }
            attached = true;
        }
        jbyteArray array = env->NewByteArray(static_cast<jsize>(rgba.size()));
        if (array != nullptr) {
            env->SetByteArrayRegion(array, 0, static_cast<jsize>(rgba.size()),
                                    reinterpret_cast<const jbyte*>(rgba.data()));
            env->CallStaticVoidMethod(g_nativeClass, g_onPaint, width, height, array);
            env->DeleteLocalRef(array);
        }
        if (env->ExceptionCheck()) {
            env->ExceptionClear();
        }
        if (attached) {
            g_vm->DetachCurrentThread();
        }
    }

    void SetViewSize(int width, int height) {
        width_ = width;
        height_ = height;
    }

private:
    int width_;
    int height_;
    IMPLEMENT_REFCOUNTING(SkydiaoRenderHandler);
};

class SkydiaoClient : public CefClient,
                      public CefLifeSpanHandler,
                      public CefLoadHandler,
                      public CefDisplayHandler {
public:
    SkydiaoClient(int width, int height)
            : renderHandler_(new SkydiaoRenderHandler(width, height)),
              audioHandler_(new SkydiaoAudioHandler()) {}

    CefRefPtr<CefRenderHandler> GetRenderHandler() override {
        return renderHandler_;
    }
    CefRefPtr<CefAudioHandler> GetAudioHandler() override {
        return audioHandler_;
    }
    CefRefPtr<CefLifeSpanHandler> GetLifeSpanHandler() override {
        return this;
    }
    CefRefPtr<CefLoadHandler> GetLoadHandler() override {
        return this;
    }
    CefRefPtr<CefDisplayHandler> GetDisplayHandler() override {
        return this;
    }

    /**
     * 所有弹窗（安全检测、问题反馈、帮助中心等）都强制成离屏浏览器。
     * 默认行为会给弹窗创建真实窗口，而真实窗口会切走 GPU 合成器，导致主页面
     * WebGL 上下文丢失、GPU 进程连环崩溃（exit_code=0x80000003），
     * 之后整局都是“当前浏览器无法运行云·原神”。离屏弹窗 JS 照常跑、能自动关闭，只是不显示。
     */
    bool OnBeforePopup(CefRefPtr<CefBrowser> browser, CefRefPtr<CefFrame> frame,
                       int popup_id, const CefString& target_url,
                       const CefString& target_frame_name,
                       WindowOpenDisposition target_disposition, bool user_gesture,
                       const CefPopupFeatures& popup_features, CefWindowInfo& window_info,
                       CefRefPtr<CefClient>& client, CefBrowserSettings& settings,
                       CefRefPtr<CefDictionaryValue>& extra_info,
                       bool* no_javascript_access) override {
        window_info.SetAsWindowless(0);
        settings.windowless_frame_rate = 30;
        return false;
    }

    void OnAfterCreated(CefRefPtr<CefBrowser> browser) override {
        // 登录安全检测之类的弹窗（popup）不能顶替主页面的指针：
        // 它关闭时会把 g_browser 清空，导致之后输入、导航、刷新全部失效
        if (!browser->IsPopup()) {
            std::lock_guard<std::mutex> lock(g_mutex);
            g_browser = browser;
            // OSR 没有真实窗口，必须显式给焦点，否则键盘和 pointer lock 请求都会被拒
            browser->GetHost()->SetFocus(true);
        }
    }
    void OnBeforeClose(CefRefPtr<CefBrowser> browser) override {
        std::lock_guard<std::mutex> lock(g_mutex);
        if (g_browser != nullptr && g_browser->IsSame(browser)) {
            g_browser = nullptr;
        }
    }

    void OnLoadEnd(CefRefPtr<CefBrowser> browser, CefRefPtr<CefFrame> frame,
                   int httpStatusCode) override {
        if (frame == nullptr || !frame->IsMain()) {
            return;
        }
        // 页面里的 pointer lock 在 OSR 下必定失败，这里注入一个假的锁定实现，
        // 并提供 __skydiaoMove 用于投递带 movementX/Y 的合成 mousemove
        frame->ExecuteJavaScript(kPointerLockShim, frame->GetURL(), 0);
        // 把浏览器能力打到 console，配合 Java 侧日志排查“当前浏览器无法运行”这类问题
        frame->ExecuteJavaScript(kDiagnosticsScript, frame->GetURL(), 0);
    }

    void OnLoadError(CefRefPtr<CefBrowser> browser, CefRefPtr<CefFrame> frame,
                     ErrorCode errorCode, const CefString& errorText,
                     const CefString& failedUrl) override {
        if (frame == nullptr || !frame->IsMain()) {
            return;
        }
        if (g_onLoadError == nullptr || g_vm == nullptr || g_nativeClass == nullptr) {
            return;
        }
        JNIEnv* env = nullptr;
        bool attached = false;
        if (g_vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_8) != JNI_OK) {
            if (g_vm->AttachCurrentThread(reinterpret_cast<void**>(&env), nullptr) != JNI_OK) {
                return;
            }
            attached = true;
        }
        jstring description = Utf8ToJava(env, errorText.ToString());
        jstring url = Utf8ToJava(env, failedUrl.ToString());
        env->CallStaticVoidMethod(g_nativeClass, g_onLoadError,
                                  static_cast<jint>(errorCode), description, url);
        if (description != nullptr) {
            env->DeleteLocalRef(description);
        }
        if (url != nullptr) {
            env->DeleteLocalRef(url);
        }
        if (env->ExceptionCheck()) {
            env->ExceptionClear();
        }
        if (attached) {
            g_vm->DetachCurrentThread();
        }
    }

    bool OnConsoleMessage(CefRefPtr<CefBrowser> browser, cef_log_severity_t level,
                          const CefString& message, const CefString& source,
                          int line) override {
        if (g_vm == nullptr || g_nativeClass == nullptr) {
            return false;
        }
        const std::string text = message.ToString();
        const std::string prefix = "skydiao:pl:";
        const bool lockReport = text.rfind(prefix, 0) == 0;
        // 普通日志只在警告及以上转发，另外 skydiao:diag 之类的诊断输出总是转发
        const bool diagnostic = text.rfind("skydiao:", 0) == 0;
        if (!lockReport && !diagnostic && level < LOGSEVERITY_WARNING) {
            return false;
        }

        jmethodID method = lockReport ? g_onLockState : g_onConsole;
        if (method == nullptr) {
            return false;
        }
        JNIEnv* env = nullptr;
        bool attached = false;
        if (g_vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_8) != JNI_OK) {
            if (g_vm->AttachCurrentThread(reinterpret_cast<void**>(&env), nullptr) != JNI_OK) {
                return false;
            }
            attached = true;
        }
        if (lockReport) {
            const jboolean locked = text.size() > prefix.size() && text[prefix.size()] == '1'
                                            ? JNI_TRUE : JNI_FALSE;
            env->CallStaticVoidMethod(g_nativeClass, method, locked);
        } else {
            jstring jmessage = Utf8ToJava(env, text);
            jstring jsource = Utf8ToJava(env, source.ToString());
            env->CallStaticVoidMethod(g_nativeClass, method, static_cast<jint>(level),
                                      jmessage, jsource, static_cast<jint>(line));
            if (jmessage != nullptr) {
                env->DeleteLocalRef(jmessage);
            }
            if (jsource != nullptr) {
                env->DeleteLocalRef(jsource);
            }
        }
        if (env->ExceptionCheck()) {
            env->ExceptionClear();
        }
        if (attached) {
            g_vm->DetachCurrentThread();
        }
        return lockReport;
    }

    IMPLEMENT_REFCOUNTING(SkydiaoClient);
    CefRefPtr<SkydiaoRenderHandler> renderHandler_;
    CefRefPtr<SkydiaoAudioHandler> audioHandler_;
};

class CreateBrowserTask : public CefTask {
public:
    CreateBrowserTask(std::string url, int width, int height)
            : url_(std::move(url)), width_(width), height_(height) {}

    void Execute() override {
        CefWindowInfo windowInfo;
        windowInfo.SetAsWindowless(0);
        windowInfo.shared_texture_enabled = false;

        CefBrowserSettings settings;
        settings.windowless_frame_rate = 30;

        CefRefPtr<CefClient> client = new SkydiaoClient(width_, height_);
        CefBrowserHost::CreateBrowser(windowInfo, client, url_, settings, nullptr, nullptr);
    }

    IMPLEMENT_REFCOUNTING(CreateBrowserTask);

private:
    std::string url_;
    int width_;
    int height_;
};

class ResizeTask : public CefTask {
public:
    ResizeTask(int width, int height) : width_(width), height_(height) {}
    void Execute() override {
        std::lock_guard<std::mutex> lock(g_mutex);
        g_viewWidth = width_;
        g_viewHeight = height_;
        if (g_browser != nullptr) {
            g_browser->GetHost()->WasResized();
        }
    }
    IMPLEMENT_REFCOUNTING(ResizeTask);

private:
    int width_;
    int height_;
};

} // namespace

extern "C" {

JNIEXPORT jboolean JNICALL
Java_pers_XiaoShadiao_skydiao_utils_web_CefBrowserNative_nativeStart(
        JNIEnv* env, jclass, jstring jcefDir, jint debugPort) {
    if (g_initialized) {
        return JNI_TRUE;
    }
    env->GetJavaVM(&g_vm);
    if (g_nativeClass == nullptr) {
        jclass local = env->FindClass("pers/XiaoShadiao/skydiao/utils/web/CefBrowserNative");
        if (local == nullptr) {
            return JNI_FALSE;
        }
        g_nativeClass = static_cast<jclass>(env->NewGlobalRef(local));
        g_onPaint = env->GetStaticMethodID(g_nativeClass, "onPaint", "(II[B)V");
        g_onAudio = env->GetStaticMethodID(g_nativeClass, "onAudio", "([BII)V");
        g_onLockState = findStaticMethod(env, g_nativeClass, "onLockState", "(Z)V");
        g_onConsole = findStaticMethod(env, g_nativeClass, "onConsole",
                                       "(ILjava/lang/String;Ljava/lang/String;I)V");
        g_onLoadError = findStaticMethod(env, g_nativeClass, "onLoadError",
                                         "(ILjava/lang/String;Ljava/lang/String;)V");
        env->DeleteLocalRef(local);
        if (g_onPaint == nullptr) {
            return JNI_FALSE;
        }
    }

    std::string dir = toUtf8(env, jcefDir);
    CefMainArgs mainArgs(GetModuleHandle(nullptr));

    CefSettings settings;
    settings.no_sandbox = true;
    settings.windowless_rendering_enabled = true;
    settings.multi_threaded_message_loop = true;
    settings.log_severity = LOGSEVERITY_WARNING;
    // 远程调试：设置端口后可用 Chrome/Edge 打开 http://127.0.0.1:<port> 检查页面
    // （控制台、网络、DOM、JS 执行、内存快照），Java 侧用 -Dskydiao.cef.debugPort=9222 打开
    if (debugPort > 1024 && debugPort < 65536) {
        settings.remote_debugging_port = debugPort;
    }
    CefString(&settings.browser_subprocess_path) = dir + "\\skydiao_cef_subprocess.exe";
    CefString(&settings.resources_dir_path) = dir;
    CefString(&settings.locales_dir_path) = dir + "\\locales";
    CefString(&settings.cache_path) = dir + "\\cache";
    CefString(&settings.log_file) = dir + "\\cef.log";

    CefRefPtr<SkydiaoApp> app = new SkydiaoApp();
    if (!CefInitialize(mainArgs, settings, app.get(), nullptr)) {
        return JNI_FALSE;
    }
    g_initialized = true;
    return JNI_TRUE;
}

JNIEXPORT jboolean JNICALL
Java_pers_XiaoShadiao_skydiao_utils_web_CefBrowserNative_nativeCreate(
        JNIEnv* env, jclass, jstring jurl, jint width, jint height) {
    if (!g_initialized) {
        return JNI_FALSE;
    }
    {
        std::lock_guard<std::mutex> lock(g_mutex);
        g_viewWidth = width > 0 ? width : 1280;
        g_viewHeight = height > 0 ? height : 720;
    }
    CefPostTask(TID_UI, new CreateBrowserTask(toUtf8(env, jurl), width, height));

    for (int i = 0; i < 200; ++i) {
        if (currentBrowser() != nullptr) {
            return JNI_TRUE;
        }
        Sleep(50);
    }
    return JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_pers_XiaoShadiao_skydiao_utils_web_CefBrowserNative_nativeResize(
        JNIEnv*, jclass, jint width, jint height) {
    if (!g_initialized) {
        return;
    }
    CefPostTask(TID_UI, new ResizeTask(width, height));
}

JNIEXPORT void JNICALL
Java_pers_XiaoShadiao_skydiao_utils_web_CefBrowserNative_nativeNavigate(
        JNIEnv* env, jclass, jstring jurl) {
    CefRefPtr<CefBrowser> browser = currentBrowser();
    if (browser == nullptr) {
        return;
    }
    std::string url = toUtf8(env, jurl);
    if (!url.empty()) {
        browser->GetMainFrame()->LoadURL(url);
    }
}

JNIEXPORT void JNICALL
Java_pers_XiaoShadiao_skydiao_utils_web_CefBrowserNative_nativeExecuteJs(
        JNIEnv* env, jclass, jstring jcode) {
    CefRefPtr<CefBrowser> browser = currentBrowser();
    if (browser == nullptr) {
        return;
    }
    std::string code = toUtf8(env, jcode);
    if (code.empty()) {
        return;
    }
    CefRefPtr<CefFrame> frame = browser->GetMainFrame();
    if (frame != nullptr) {
        frame->ExecuteJavaScript(code, frame->GetURL(), 0);
    }
}

JNIEXPORT void JNICALL
Java_pers_XiaoShadiao_skydiao_utils_web_CefBrowserNative_nativeMouseMove(
        JNIEnv*, jclass, jint x, jint y) {
    CefRefPtr<CefBrowser> browser = currentBrowser();
    if (browser == nullptr) {
        return;
    }
    CefMouseEvent event;
    event.x = x;
    event.y = y;
    browser->GetHost()->SendMouseMoveEvent(event, false);
}

JNIEXPORT void JNICALL
Java_pers_XiaoShadiao_skydiao_utils_web_CefBrowserNative_nativeMouseButton(
        JNIEnv*, jclass, jint x, jint y, jint button, jboolean down) {
    CefRefPtr<CefBrowser> browser = currentBrowser();
    if (browser == nullptr) {
        return;
    }
    CefMouseEvent event;
    event.x = x;
    event.y = y;
    CefBrowserHost::MouseButtonType type = MBT_LEFT;
    if (button == 1) {
        type = MBT_RIGHT;
    } else if (button == 2) {
        type = MBT_MIDDLE;
    }
    browser->GetHost()->SendMouseClickEvent(event, type, !down, 1);
}

JNIEXPORT void JNICALL
Java_pers_XiaoShadiao_skydiao_utils_web_CefBrowserNative_nativeMouseWheel(
        JNIEnv*, jclass, jint x, jint y, jint deltaX, jint deltaY) {
    CefRefPtr<CefBrowser> browser = currentBrowser();
    if (browser == nullptr) {
        return;
    }
    CefMouseEvent event;
    event.x = x;
    event.y = y;
    browser->GetHost()->SendMouseWheelEvent(event, deltaX, deltaY);
}

JNIEXPORT void JNICALL
Java_pers_XiaoShadiao_skydiao_utils_web_CefBrowserNative_nativeKey(
        JNIEnv*, jclass, jint key, jint modifiers, jboolean down) {
    CefRefPtr<CefBrowser> browser = currentBrowser();
    if (browser == nullptr) {
        return;
    }
    CefKeyEvent event;
    event.windows_key_code = key;
    event.native_key_code = 0;
    event.modifiers = modifiers;
    event.is_system_key = false;
    event.type = down ? KEYEVENT_RAWKEYDOWN : KEYEVENT_KEYUP;
    browser->GetHost()->SendKeyEvent(event);
}

JNIEXPORT void JNICALL
Java_pers_XiaoShadiao_skydiao_utils_web_CefBrowserNative_nativeText(
        JNIEnv* env, jclass, jstring jtext) {
    CefRefPtr<CefBrowser> browser = currentBrowser();
    if (browser == nullptr) {
        return;
    }
    std::string text = toUtf8(env, jtext);
    if (text.empty()) {
        return;
    }
    CefString cefText;
    cefText.FromString(text);
    std::wstring wide = cefText.ToWString();

    CefKeyEvent event;
    // WM_CHAR 语义：windows_key_code / native_key_code 必须是对应字符的键码，
    // 置 0 的话 Chromium 会把这条文本事件当作无效键丢掉
    int charCode = wide.empty() ? 0 : static_cast<int>(wide[0]);
    UINT vk = static_cast<UINT>(charCode);
    if (vk >= 'a' && vk <= 'z') {
        vk -= ('a' - 'A');
    }
    event.windows_key_code = charCode;
    event.native_key_code = static_cast<int>(MapVirtualKeyW(vk, MAPVK_VK_TO_VSC));
    event.modifiers = 0;
    event.is_system_key = false;
    event.type = KEYEVENT_CHAR;
    CefString(&event.character) = cefText;
    CefString(&event.unmodified_character) = cefText;
    browser->GetHost()->SendKeyEvent(event);
}

JNIEXPORT void JNICALL
Java_pers_XiaoShadiao_skydiao_utils_web_CefBrowserNative_nativeClose(
        JNIEnv*, jclass) {
    CefRefPtr<CefBrowser> browser = currentBrowser();
    if (browser != nullptr) {
        browser->GetHost()->CloseBrowser(true);
    }
}

JNIEXPORT void JNICALL
Java_pers_XiaoShadiao_skydiao_utils_web_CefBrowserNative_nativeShutdown(
        JNIEnv*, jclass) {
    if (!g_initialized) {
        return;
    }
    CefRefPtr<CefBrowser> browser = currentBrowser();
    if (browser != nullptr) {
        browser->GetHost()->CloseBrowser(true);
    }
    g_initialized = false;
    CefShutdown();
    if (g_nativeClass != nullptr) {
        JNIEnv* env = nullptr;
        if (g_vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_8) == JNI_OK && env != nullptr) {
            env->DeleteGlobalRef(g_nativeClass);
        }
        g_nativeClass = nullptr;
        g_onPaint = nullptr;
    }
}

} // extern "C"
