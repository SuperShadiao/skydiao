// src/winrt_compat.h
#ifndef WINRT_COMPAT_H
#define WINRT_COMPAT_H

#include <windows.h>
#include <winstring.h>
#include <inspectable.h>
#include <activation.h>

// ============================================================
// Roapi 声明（避免直接包含 SDK 的 <roapi.h>，因为其中有
// #pragma region 出现在 enum 定义内部，GCC 无法解析）
// ============================================================
#ifndef RO_INIT_TYPE_DEFINED
#define RO_INIT_TYPE_DEFINED
typedef enum RO_INIT_TYPE {
    RO_INIT_SINGLETHREADED = 0,
    RO_INIT_MULTITHREADED  = 1
} RO_INIT_TYPE;
#endif

// 这些函数在 runtimeobject.dll 中，用 dlltool 生成导入库后链接
HRESULT WINAPI RoInitialize(RO_INIT_TYPE initType);
void WINAPI RoUninitialize(void);
HRESULT WINAPI RoGetActivationFactory(HSTRING activatableClassId, REFIID iid, void **factory);

// IActivationFactory 的 IID 定义放在 jni_secretstore.c 中（activation.h 只声明不定义）

// MinGW-w64 老版本缺以下头文件，这里手动声明
#ifndef __IUserConsentVerifierInterop_INTERFACE_DEFINED__
#define __IUserConsentVerifierInterop_INTERFACE_DEFINED__

typedef struct IUserConsentVerifierInterop IUserConsentVerifierInterop;

typedef struct IUserConsentVerifierInteropVtbl {
    // IUnknown
    HRESULT (STDMETHODCALLTYPE *QueryInterface)(IUserConsentVerifierInterop *This, REFIID riid, void **ppvObject);
    ULONG   (STDMETHODCALLTYPE *AddRef)(IUserConsentVerifierInterop *This);
    ULONG   (STDMETHODCALLTYPE *Release)(IUserConsentVerifierInterop *This);
    // IInspectable
    HRESULT (STDMETHODCALLTYPE *GetIids)(IUserConsentVerifierInterop *This, ULONG *iidCount, IID **iids);
    HRESULT (STDMETHODCALLTYPE *GetRuntimeClassName)(IUserConsentVerifierInterop *This, HSTRING *className);
    HRESULT (STDMETHODCALLTYPE *GetTrustLevel)(IUserConsentVerifierInterop *This, TrustLevel *trustLevel);
    // IUserConsentVerifierInterop
    HRESULT (STDMETHODCALLTYPE *RequestVerificationForWindowAsync)(
        IUserConsentVerifierInterop *This,
        HWND appWindow,
        HSTRING message,
        REFIID riid,
        void **asyncOperation);
} IUserConsentVerifierInteropVtbl;

struct IUserConsentVerifierInterop {
    const IUserConsentVerifierInteropVtbl *lpVtbl;
};

// IID for IUserConsentVerifierInterop
static const GUID IID_IUserConsentVerifierInterop =
    { 0x39E050C3, 0x4E74, 0x441A, { 0x8D, 0xC0, 0xB8, 0x11, 0x04, 0xDF, 0x94, 0x9C } };

#endif // __IUserConsentVerifierInterop_INTERFACE_DEFINED__

#endif // WINRT_COMPAT_H