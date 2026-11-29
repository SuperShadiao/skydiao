#ifndef WINRT_ASYNC_HELPERS_H
#define WINRT_ASYNC_HELPERS_H

#include <asyncinfo.h>
#include <windows.h>
#include <objidl.h>
#include <inspectable.h> // 确保 IInspectable 可用

// ---------- 1. UserConsentVerificationResult 枚举 ----------
// 这个枚举必须在 IAsyncOperationVtbl 之前定义
typedef enum UserConsentVerificationResult {
    UserConsentVerificationResult_Verified          = 0,
    UserConsentVerificationResult_DeviceNotPresent  = 1,
    UserConsentVerificationResult_NotConfiguredForUser = 2,
    UserConsentVerificationResult_DisabledByPolicy  = 3,
    UserConsentVerificationResult_DeviceBusy        = 4,
    UserConsentVerificationResult_RetriesExhausted  = 5,
    UserConsentVerificationResult_Canceled          = 6
} UserConsentVerificationResult;

typedef struct IAsyncInfo IAsyncInfo;
typedef struct IAsyncOperation IAsyncOperation;

// ---------- 2. IAsyncInfo 的 vtable 定义 ----------
typedef struct IAsyncInfoVtbl {
    // IUnknown 方法
    HRESULT (STDMETHODCALLTYPE *QueryInterface)(IAsyncInfo *This, REFIID riid, void **ppvObject);
    ULONG   (STDMETHODCALLTYPE *AddRef)(IAsyncInfo *This);
    ULONG   (STDMETHODCALLTYPE *Release)(IAsyncInfo *This);
    // IInspectable 方法
    HRESULT (STDMETHODCALLTYPE *GetIids)(IAsyncInfo *This, ULONG *iidCount, IID **iids);
    HRESULT (STDMETHODCALLTYPE *GetRuntimeClassName)(IAsyncInfo *This, HSTRING *className);
    HRESULT (STDMETHODCALLTYPE *GetTrustLevel)(IAsyncInfo *This, TrustLevel *trustLevel);
    // IAsyncInfo 方法
    HRESULT (STDMETHODCALLTYPE *get_Id)(IAsyncInfo *This, UINT32 *id);
    HRESULT (STDMETHODCALLTYPE *get_Status)(IAsyncInfo *This, AsyncStatus *status);
    HRESULT (STDMETHODCALLTYPE *get_ErrorCode)(IAsyncInfo *This, HRESULT *errorCode);
    HRESULT (STDMETHODCALLTYPE *Cancel)(IAsyncInfo *This);
    HRESULT (STDMETHODCALLTYPE *Close)(IAsyncInfo *This);
} IAsyncInfoVtbl;

// ---------- 3. IAsyncOperation 的 vtable 定义 ----------
typedef struct IAsyncOperationVtbl {
    // 直接包含 IAsyncInfo 的完整 vtable（顺序必须一致）
    IAsyncInfoVtbl asyncInfoVtbl;
    // IAsyncOperation 自己的方法
    HRESULT (STDMETHODCALLTYPE *put_Completed)(IAsyncOperation *This, void *handler);
    HRESULT (STDMETHODCALLTYPE *get_Completed)(IAsyncOperation *This, void **handler);
    HRESULT (STDMETHODCALLTYPE *GetResults)(IAsyncOperation *This, UserConsentVerificationResult *results);
} IAsyncOperationVtbl;

// ---------- 4. IAsyncOperation 结构体定义 ----------
struct IAsyncOperation {
    const IAsyncOperationVtbl *lpVtbl;
};

// ---------- 5. IAsyncOperation 的 IID ----------
static const GUID IID_IAsyncOperation = 
    { 0x3D8B0590, 0xF691, 0x11d2, { 0x8E, 0xA9, 0x00, 0x60, 0x97, 0xDF, 0x5B, 0xD4 } };

#endif // WINRT_ASYNC_HELPERS_H