#include <windows.h>
#include <wincrypt.h>              // CryptProtectData / CryptUnprotectData / SHA-256
#include <winstring.h>
#include <shlobj.h>                // SHCreateDirectoryExW
#include "winrt_compat.h"          // 包含 inspectable.h, activation.h, Ro* 声明
#include <asyncinfo.h>             // IAsyncInfo / IAsyncInfoVtbl / AsyncStatus
#include "../jni_lib/jni.h"

#pragma comment(lib, "advapi32.lib")
#pragma comment(lib, "crypt32.lib")
#pragma comment(lib, "runtimeobject.lib")

// activation.h 只声明 IID_IActivationFactory，这里提供定义
const IID IID_IActivationFactory =
    { 0x00000035, 0x0000, 0x0000, { 0xC0, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x46 } };

// IAsyncInfo 的 IID（asyncinfo.h 只 extern 声明，这里提供定义）
const IID IID_IAsyncInfo =
    { 0x00000036, 0x0000, 0x0000, { 0xC0, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x46 } };

// ============================================================
// 一、WinRT KeyCredential 相关类型定义（全部内联）
// ============================================================

// 1. 枚举
typedef enum KeyCredentialCreationOption {
    KeyCredentialCreationOption_ReplaceExisting = 0,
    KeyCredentialCreationOption_FailIfExists    = 1,
} KeyCredentialCreationOption;

typedef enum KeyCredentialStatus {
    KeyCredentialStatus_Success                 = 0,
    KeyCredentialStatus_UnknownError            = 1,
    KeyCredentialStatus_NotFound                = 2,
    KeyCredentialStatus_UserCanceled            = 3,
    KeyCredentialStatus_UserPrefersPassword     = 4,
    KeyCredentialStatus_CredentialAlreadyExists = 5,
    KeyCredentialStatus_SecurityDeviceLocked    = 6,
} KeyCredentialStatus;

// 2. 接口 IID
static const GUID IID_IKeyCredentialManagerStatics =
    { 0x6aac468b, 0x0ef1, 0x4ce0, { 0x82, 0x90, 0x41, 0x06, 0xda, 0x6a, 0x63, 0xb5 } };
static const GUID IID_IKeyCredential =
    { 0x9585ef8d, 0x457b, 0x4847, { 0xb1, 0x1a, 0xfa, 0x96, 0x0b, 0xbd, 0xb1, 0x38 } };
static const GUID IID_IKeyCredentialOperationResult =
    { 0xf53786c1, 0x5261, 0x4cdd, { 0x97, 0x6d, 0xcc, 0x90, 0x9a, 0xc7, 0x16, 0x20 } };
static const GUID IID_IKeyCredentialRetrievalResult =
    { 0x58cd7703, 0x8d87, 0x4249, { 0x9b, 0x58, 0xf6, 0x59, 0x8c, 0xc9, 0x64, 0x4e } };
static const GUID IID_IBuffer =
    { 0x905a0fe0, 0xbc53, 0x11df, { 0x8c, 0x49, 0x00, 0x1e, 0x4f, 0xc6, 0x86, 0xda } };
static const GUID IID_IBufferByteAccess =
    { 0x905a0fef, 0xbc53, 0x11df, { 0x8c, 0x49, 0x00, 0x1e, 0x4f, 0xc6, 0x86, 0xda } };
static const GUID IID_IBufferFactory =
    { 0x71af914d, 0xc10f, 0x484b, { 0xbc, 0x50, 0x14, 0xbc, 0x62, 0x3b, 0x3a, 0x27 } };

// 3. 泛型 IAsyncOperation<T> 的 IID（接口指针类型结果）
static const GUID IID_IAsyncOperation_KeyCredentialOperationResult =
    { 0x6576e5b3, 0x9535, 0x50d6, { 0x98, 0xf6, 0xc6, 0x7d, 0x6a, 0xac, 0xa2, 0xc5 } };
static const GUID IID_IAsyncOperation_KeyCredentialRetrievalResult =
    { 0x89d0ad1e, 0xbd4c, 0x55b4, { 0x81, 0x0e, 0xbd, 0xdd, 0x4c, 0xec, 0x7a, 0x2a } };

// 4. IInspectable 的 6 个前导槽位（所有继承 IInspectable 的接口共用）
#define INSPECTABLE_VTBL_PREFIX(IFace) \
    HRESULT (STDMETHODCALLTYPE *QueryInterface)(IFace *This, REFIID riid, void **ppvObject); \
    ULONG   (STDMETHODCALLTYPE *AddRef)(IFace *This); \
    ULONG   (STDMETHODCALLTYPE *Release)(IFace *This); \
    HRESULT (STDMETHODCALLTYPE *GetIids)(IFace *This, ULONG *iidCount, IID **iids); \
    HRESULT (STDMETHODCALLTYPE *GetRuntimeClassName)(IFace *This, HSTRING *className); \
    HRESULT (STDMETHODCALLTYPE *GetTrustLevel)(IFace *This, TrustLevel *trustLevel)

// 5. IKeyCredentialManagerStatics
typedef struct IKeyCredentialManagerStatics IKeyCredentialManagerStatics;
typedef struct IKeyCredentialManagerStaticsVtbl {
    INSPECTABLE_VTBL_PREFIX(IKeyCredentialManagerStatics);
    HRESULT (STDMETHODCALLTYPE *IsSupportedAsync)(IKeyCredentialManagerStatics *This, void **value);
    HRESULT (STDMETHODCALLTYPE *RenewAttestationAsync)(IKeyCredentialManagerStatics *This, void **operation);
    HRESULT (STDMETHODCALLTYPE *RequestCreateAsync)(IKeyCredentialManagerStatics *This, HSTRING name,
                                                    KeyCredentialCreationOption option, void **value);
    HRESULT (STDMETHODCALLTYPE *OpenAsync)(IKeyCredentialManagerStatics *This, HSTRING name, void **value);
    HRESULT (STDMETHODCALLTYPE *DeleteAsync)(IKeyCredentialManagerStatics *This, HSTRING name, void **operation);
} IKeyCredentialManagerStaticsVtbl;
struct IKeyCredentialManagerStatics { const IKeyCredentialManagerStaticsVtbl *lpVtbl; };

// 6. IKeyCredential
typedef struct IKeyCredential IKeyCredential;
typedef struct IKeyCredentialVtbl {
    INSPECTABLE_VTBL_PREFIX(IKeyCredential);
    HRESULT (STDMETHODCALLTYPE *get_Name)(IKeyCredential *This, HSTRING *value);
    HRESULT (STDMETHODCALLTYPE *RetrievePublicKeyWithDefaultBlobType)(IKeyCredential *This, void **value);
    HRESULT (STDMETHODCALLTYPE *RetrievePublicKeyWithBlobType)(IKeyCredential *This, int blobType, void **value);
    HRESULT (STDMETHODCALLTYPE *RequestSignAsync)(IKeyCredential *This, void *data, void **value);
    HRESULT (STDMETHODCALLTYPE *GetAttestationAsync)(IKeyCredential *This, void **value);
} IKeyCredentialVtbl;
struct IKeyCredential { const IKeyCredentialVtbl *lpVtbl; };

// 7. IKeyCredentialOperationResult（RequestSignAsync 的结果）
typedef struct IKeyCredentialOperationResult IKeyCredentialOperationResult;
typedef struct IKeyCredentialOperationResultVtbl {
    INSPECTABLE_VTBL_PREFIX(IKeyCredentialOperationResult);
    HRESULT (STDMETHODCALLTYPE *get_Result)(IKeyCredentialOperationResult *This, void **value); // IBuffer**
    HRESULT (STDMETHODCALLTYPE *get_Status)(IKeyCredentialOperationResult *This, KeyCredentialStatus *value);
} IKeyCredentialOperationResultVtbl;
struct IKeyCredentialOperationResult { const IKeyCredentialOperationResultVtbl *lpVtbl; };

// 8. IKeyCredentialRetrievalResult（OpenAsync / RequestCreateAsync 的结果）
typedef struct IKeyCredentialRetrievalResult IKeyCredentialRetrievalResult;
typedef struct IKeyCredentialRetrievalResultVtbl {
    INSPECTABLE_VTBL_PREFIX(IKeyCredentialRetrievalResult);
    HRESULT (STDMETHODCALLTYPE *get_Credential)(IKeyCredentialRetrievalResult *This, IKeyCredential **value);
    HRESULT (STDMETHODCALLTYPE *get_Status)(IKeyCredentialRetrievalResult *This, KeyCredentialStatus *value);
} IKeyCredentialRetrievalResultVtbl;
struct IKeyCredentialRetrievalResult { const IKeyCredentialRetrievalResultVtbl *lpVtbl; };

// 9. IBuffer（Windows.Storage.Streams.IBuffer）
typedef struct IBuffer IBuffer;
typedef struct IBufferVtbl {
    INSPECTABLE_VTBL_PREFIX(IBuffer);
    HRESULT (STDMETHODCALLTYPE *get_Capacity)(IBuffer *This, UINT32 *value);
    HRESULT (STDMETHODCALLTYPE *get_Length)(IBuffer *This, UINT32 *value);
    HRESULT (STDMETHODCALLTYPE *put_Length)(IBuffer *This, UINT32 value);
} IBufferVtbl;
struct IBuffer { const IBufferVtbl *lpVtbl; };

// 10. IBufferByteAccess（取 IBuffer 的底层字节指针）
typedef struct IBufferByteAccess IBufferByteAccess;
typedef struct IBufferByteAccessVtbl {
    HRESULT (STDMETHODCALLTYPE *QueryInterface)(IBufferByteAccess *This, REFIID riid, void **ppvObject);
    ULONG   (STDMETHODCALLTYPE *AddRef)(IBufferByteAccess *This);
    ULONG   (STDMETHODCALLTYPE *Release)(IBufferByteAccess *This);
    HRESULT (STDMETHODCALLTYPE *Buffer)(IBufferByteAccess *This, BYTE **value);
} IBufferByteAccessVtbl;
struct IBufferByteAccess { const IBufferByteAccessVtbl *lpVtbl; };

// 11. IBufferFactory（创建 Buffer）
typedef struct IBufferFactory IBufferFactory;
typedef struct IBufferFactoryVtbl {
    INSPECTABLE_VTBL_PREFIX(IBufferFactory);
    HRESULT (STDMETHODCALLTYPE *Create)(IBufferFactory *This, UINT32 capacity, IBuffer **value);
} IBufferFactoryVtbl;
struct IBufferFactory { const IBufferFactoryVtbl *lpVtbl; };

// 12. IAsyncOperation<T>（结果类型为接口指针，GetResults 用 void** 承接）
//     注意：IAsyncOperation<T> 与 IAsyncInfo 是独立接口，前者 vtable 不含
//     get_Status/get_ErrorCode，轮询状态必须先 QueryInterface(IID_IAsyncInfo)。
typedef struct IAsyncOperation IAsyncOperation;
typedef struct IAsyncOperationVtbl {
    INSPECTABLE_VTBL_PREFIX(IAsyncOperation);
    HRESULT (STDMETHODCALLTYPE *put_Completed)(IAsyncOperation *This, void *handler);
    HRESULT (STDMETHODCALLTYPE *get_Completed)(IAsyncOperation *This, void **handler);
    HRESULT (STDMETHODCALLTYPE *GetResults)(IAsyncOperation *This, void **results);
} IAsyncOperationVtbl;
struct IAsyncOperation { const IAsyncOperationVtbl *lpVtbl; };

// ============================================================
// 二、常量
// ============================================================
static const wchar_t* KEY_CRED_MANAGER_CLASS = L"Windows.Security.Credentials.KeyCredentialManager";
static const wchar_t* BUFFER_CLASS          = L"Windows.Storage.Streams.Buffer";
static const wchar_t* KEY_CRED_NAME         = L"XiaoShadiao.AccountSelect.HelloKey";

// 固定 challenge：Hello 私钥对它签名，签名（经 SHA-256）作为解密熵。
// RSA-2048 PKCS#1 v1.5 签名是确定的，同一私钥签同一 challenge 结果恒定。
static const BYTE SIGN_CHALLENGE[] = "XiaoShadiao/AccountSelect/KeyWrap/v1";
#define SIGN_CHALLENGE_LEN ((UINT32)(sizeof(SIGN_CHALLENGE) - 1))

// 数据文件路径
static const wchar_t* DATA_DIR_NAME  = L"XiaoShadiao\\AccountSelect";
static const wchar_t* DATA_FILE_NAME = L"blob.dat";

// read0 是否已被调用过（进程内只允许读取一次）
static BOOL hasReadFile = FALSE;

static BOOL GetDataFilePath(wchar_t* buf, size_t bufChars) {
    wchar_t localAppData[MAX_PATH];
    DWORD n = GetEnvironmentVariableW(L"LOCALAPPDATA", localAppData, MAX_PATH);
    if (n == 0 || n >= MAX_PATH) return FALSE;
    swprintf_s(buf, bufChars, L"%ls\\%ls\\%ls", localAppData, DATA_DIR_NAME, DATA_FILE_NAME);
    return TRUE;
}

// ============================================================
// 三、辅助函数
// ============================================================

// 轮询等待 IAsyncOperation 完成（处理消息泵，避免 Hello UI 卡死）
static HRESULT WaitForAsync(IAsyncOperation* op, IAsyncInfo* info,
                            char* errBuf, size_t errBufSize, const char* what) {
    int loopCount = 0;
    for (;;) {
        AsyncStatus st = (AsyncStatus)0;
        HRESULT hr = info->lpVtbl->get_Status(info, &st);
        if (FAILED(hr)) return hr;

        if (st == Completed) return S_OK;
        if (st == Error) {
            HRESULT ec = 0;
            info->lpVtbl->get_ErrorCode(info, &ec);
            sprintf_s(errBuf, errBufSize, "%s: async Status=Error, ErrorCode=0x%08lX",
                      what, (unsigned long)ec);
            return ec;
        }
        if (st == Canceled) {
            sprintf_s(errBuf, errBufSize, "%s: async Status=Canceled", what);
            return (HRESULT)0x800704C7L; // HRESULT_FROM_WIN32(ERROR_CANCELLED)
        }

        MSG m;
        while (PeekMessageW(&m, NULL, 0, 0, PM_REMOVE)) {
            TranslateMessage(&m);
            DispatchMessageW(&m);
        }
        MsgWaitForMultipleObjects(0, NULL, FALSE, 30, QS_ALLINPUT);
        loopCount++;
    }
}

// 创建含数据的 IBuffer（返回的 buf 由调用方 Release）
static IBuffer* CreateBufferWithData(const void* data, UINT32 len, HRESULT* hrOut) {
    HSTRING cls = NULL;
    IActivationFactory* factory = NULL;
    IBufferFactory* bufFactory = NULL;
    IBuffer* buf = NULL;
    IBufferByteAccess* bba = NULL;
    HRESULT hr = E_FAIL;

    hr = WindowsCreateString(BUFFER_CLASS, (UINT32)wcslen(BUFFER_CLASS), &cls);
    if (FAILED(hr)) goto fail;
    hr = RoGetActivationFactory(cls, &IID_IActivationFactory, (void**)&factory);
    if (FAILED(hr)) goto fail;
    hr = factory->lpVtbl->QueryInterface(factory, &IID_IBufferFactory, (void**)&bufFactory);
    if (FAILED(hr)) goto fail;
    hr = bufFactory->lpVtbl->Create(bufFactory, len, &buf);
    if (FAILED(hr)) goto fail;
    hr = buf->lpVtbl->QueryInterface(buf, &IID_IBufferByteAccess, (void**)&bba);
    if (FAILED(hr)) goto fail;
    {
        BYTE* p = NULL;
        bba->lpVtbl->Buffer(bba, &p);
        if (p && data && len) memcpy(p, data, len);
    }
    buf->lpVtbl->put_Length(buf, len);

fail:
    if (bba) bba->lpVtbl->Release(bba);
    if (bufFactory) bufFactory->lpVtbl->Release(bufFactory);
    if (factory) factory->lpVtbl->Release(factory);
    if (cls) WindowsDeleteString(cls);
    if (FAILED(hr)) { if (buf) { buf->lpVtbl->Release(buf); buf = NULL; } }
    *hrOut = hr;
    return buf;
}

// 打开（不存在则创建）Hello 密钥，返回 IKeyCredential（调用方 Release）
static IKeyCredential* OpenOrCreateKeyCredential(IKeyCredentialManagerStatics* statics,
                                                 HSTRING name,
                                                 char* errBuf, size_t errBufSize) {
    IKeyCredential* credential = NULL;
    IAsyncOperation* op = NULL;
    IAsyncInfo* info = NULL;
    IKeyCredentialRetrievalResult* ret = NULL;
    HRESULT hr;

    // 先尝试打开
    hr = statics->lpVtbl->OpenAsync(statics, name, (void**)&op);
    if (FAILED(hr)) { sprintf_s(errBuf, errBufSize, "OpenAsync failed, hr=0x%08lX", (unsigned long)hr); goto fail; }
    hr = op->lpVtbl->QueryInterface(op, &IID_IAsyncInfo, (void**)&info);
    if (FAILED(hr)) goto fail;
    hr = WaitForAsync(op, info, errBuf, errBufSize, "OpenAsync");
    if (FAILED(hr)) goto fail;
    hr = op->lpVtbl->GetResults(op, (void**)&ret);
    if (FAILED(hr)) goto fail;

    {
        KeyCredentialStatus status = KeyCredentialStatus_UnknownError;
        ret->lpVtbl->get_Status(ret, &status);

        if (status == KeyCredentialStatus_NotFound) {
            // 释放打开结果，改走创建
            ret->lpVtbl->Release(ret); ret = NULL;
            info->lpVtbl->Release(info); info = NULL;
            op->lpVtbl->Release(op); op = NULL;

            hr = statics->lpVtbl->RequestCreateAsync(statics, name,
                    KeyCredentialCreationOption_ReplaceExisting, (void**)&op);
            if (FAILED(hr)) { sprintf_s(errBuf, errBufSize, "RequestCreateAsync failed, hr=0x%08lX", (unsigned long)hr); goto fail; }
            hr = op->lpVtbl->QueryInterface(op, &IID_IAsyncInfo, (void**)&info);
            if (FAILED(hr)) goto fail;
            hr = WaitForAsync(op, info, errBuf, errBufSize, "RequestCreateAsync");
            if (FAILED(hr)) goto fail;
            hr = op->lpVtbl->GetResults(op, (void**)&ret);
            if (FAILED(hr)) goto fail;

            status = KeyCredentialStatus_UnknownError;
            ret->lpVtbl->get_Status(ret, &status);
            if (status != KeyCredentialStatus_Success) {
                sprintf_s(errBuf, errBufSize, "RequestCreateAsync: status=%d", (int)status);
                goto fail;
            }
        } else if (status != KeyCredentialStatus_Success) {
            sprintf_s(errBuf, errBufSize, "OpenAsync: status=%d", (int)status);
            goto fail;
        }

        ret->lpVtbl->get_Credential(ret, &credential);
    }

    ret->lpVtbl->Release(ret);
    info->lpVtbl->Release(info);
    op->lpVtbl->Release(op);
    return credential;

fail:
    if (ret) ret->lpVtbl->Release(ret);
    if (info) info->lpVtbl->Release(info);
    if (op) op->lpVtbl->Release(op);
    return NULL;
}

// 用 Hello 私钥签名固定 challenge，SHA-256(签名) 作为 32 字节熵。
// 返回 TRUE 时 out->pbData 已分配（调用方 LocalFree）。
static BOOL GetHelloDerivedEntropy(DATA_BLOB* out, char* errBuf, size_t errBufSize) {
    HRESULT initHr, hr;
    BOOL needUninitRo = FALSE;
    HSTRING cls = NULL, name = NULL;
    IActivationFactory* factory = NULL;
    IKeyCredentialManagerStatics* statics = NULL;
    IKeyCredential* credential = NULL;
    IBuffer* challengeBuf = NULL;
    IAsyncOperation* signOp = NULL;
    IAsyncInfo* signInfo = NULL;
    IKeyCredentialOperationResult* signResult = NULL;
    IBuffer* sigBuf = NULL;
    IBufferByteAccess* sigBba = NULL;
    BYTE* entropy = NULL;
    BOOL ok = FALSE;

    out->pbData = NULL;
    out->cbData = 0;

    // 在本线程初始化 WinRT 公寓（不要在 DllMain 里做）
    initHr = RoInitialize(RO_INIT_MULTITHREADED);
    if (initHr == S_OK || initHr == S_FALSE) needUninitRo = TRUE;

    // 1. 拿到 KeyCredentialManager 静态接口
    hr = WindowsCreateString(KEY_CRED_MANAGER_CLASS, (UINT32)wcslen(KEY_CRED_MANAGER_CLASS), &cls);
    if (FAILED(hr)) { sprintf_s(errBuf, errBufSize, "WindowsCreateString failed, hr=0x%08lX", (unsigned long)hr); goto cleanup; }
    hr = RoGetActivationFactory(cls, &IID_IActivationFactory, (void**)&factory);
    if (FAILED(hr)) { sprintf_s(errBuf, errBufSize, "RoGetActivationFactory failed, hr=0x%08lX", (unsigned long)hr); goto cleanup; }
    hr = factory->lpVtbl->QueryInterface(factory, &IID_IKeyCredentialManagerStatics, (void**)&statics);
    if (FAILED(hr)) { sprintf_s(errBuf, errBufSize, "QI(IKeyCredentialManagerStatics) failed, hr=0x%08lX", (unsigned long)hr); goto cleanup; }

    hr = WindowsCreateString(KEY_CRED_NAME, (UINT32)wcslen(KEY_CRED_NAME), &name);
    if (FAILED(hr)) { sprintf_s(errBuf, errBufSize, "WindowsCreateString(name) failed, hr=0x%08lX", (unsigned long)hr); goto cleanup; }

    // 2. 打开/创建密钥
    credential = OpenOrCreateKeyCredential(statics, name, errBuf, errBufSize);
    if (!credential) goto cleanup;

    // 3. 构造 challenge buffer
    {
        HRESULT hb = E_FAIL;
        challengeBuf = CreateBufferWithData(SIGN_CHALLENGE, SIGN_CHALLENGE_LEN, &hb);
        if (!challengeBuf) { sprintf_s(errBuf, errBufSize, "CreateBufferWithData failed, hr=0x%08lX", (unsigned long)hb); goto cleanup; }
    }

    // 4. 签名（会触发 Windows Hello 验证 UI）
    hr = credential->lpVtbl->RequestSignAsync(credential, challengeBuf, (void**)&signOp);
    if (FAILED(hr)) { sprintf_s(errBuf, errBufSize, "RequestSignAsync failed, hr=0x%08lX", (unsigned long)hr); goto cleanup; }
    hr = signOp->lpVtbl->QueryInterface(signOp, &IID_IAsyncInfo, (void**)&signInfo);
    if (FAILED(hr)) goto cleanup;
    hr = WaitForAsync(signOp, signInfo, errBuf, errBufSize, "RequestSignAsync");
    if (FAILED(hr)) goto cleanup;
    hr = signOp->lpVtbl->GetResults(signOp, (void**)&signResult);
    if (FAILED(hr)) { sprintf_s(errBuf, errBufSize, "RequestSignAsync GetResults failed, hr=0x%08lX", (unsigned long)hr); goto cleanup; }

    {
        KeyCredentialStatus status = KeyCredentialStatus_UnknownError;
        signResult->lpVtbl->get_Status(signResult, &status);
        if (status != KeyCredentialStatus_Success) {
            if (status == KeyCredentialStatus_UserCanceled)
                sprintf_s(errBuf, errBufSize, "Windows Hello verification canceled by user");
            else
                sprintf_s(errBuf, errBufSize, "RequestSignAsync: status=%d", (int)status);
            goto cleanup;
        }
        signResult->lpVtbl->get_Result(signResult, (void**)&sigBuf);
    }

    // 5. 取签名字节
    {
        UINT32 sigLen = 0;
        BYTE* sigPtr = NULL;
        hr = sigBuf->lpVtbl->QueryInterface(sigBuf, &IID_IBufferByteAccess, (void**)&sigBba);
        if (FAILED(hr)) goto cleanup;
        sigBba->lpVtbl->Buffer(sigBba, &sigPtr);
        sigBuf->lpVtbl->get_Length(sigBuf, &sigLen);
        if (!sigPtr || sigLen == 0) {
            sprintf_s(errBuf, errBufSize, "empty signature buffer");
            goto cleanup;
        }

        // 6. SHA-256(签名) -> 32 字节熵
        entropy = (BYTE*)LocalAlloc(LPTR, 32);
        if (!entropy) goto cleanup;
        {
            HCRYPTPROV hProv = 0;
            HCRYPTHASH hHash = 0;
            DWORD cb = 32;
            if (!CryptAcquireContextW(&hProv, NULL, NULL, PROV_RSA_AES, CRYPT_VERIFYCONTEXT) ||
                !CryptCreateHash(hProv, CALG_SHA_256, 0, 0, &hHash) ||
                !CryptHashData(hHash, sigPtr, sigLen, 0) ||
                !CryptGetHashParam(hHash, HP_HASHVAL, entropy, &cb, 0)) {
                sprintf_s(errBuf, errBufSize, "SHA-256 failed, GetLastError=%lu", (unsigned long)GetLastError());
                if (hHash) CryptDestroyHash(hHash);
                if (hProv) CryptReleaseContext(hProv, 0);
                goto cleanup;
            }
            CryptDestroyHash(hHash);
            CryptReleaseContext(hProv, 0);
        }
    }

    out->pbData = entropy;
    out->cbData = 32;
    entropy = NULL;
    ok = TRUE;

cleanup:
    if (entropy) LocalFree(entropy);
    if (sigBba) sigBba->lpVtbl->Release(sigBba);
    if (sigBuf) sigBuf->lpVtbl->Release(sigBuf);
    if (signResult) signResult->lpVtbl->Release(signResult);
    if (signInfo) signInfo->lpVtbl->Release(signInfo);
    if (signOp) signOp->lpVtbl->Release(signOp);
    if (challengeBuf) challengeBuf->lpVtbl->Release(challengeBuf);
    if (credential) credential->lpVtbl->Release(credential);
    if (statics) statics->lpVtbl->Release(statics);
    if (factory) factory->lpVtbl->Release(factory);
    if (name) WindowsDeleteString(name);
    if (cls) WindowsDeleteString(cls);
    if (needUninitRo) RoUninitialize();
    return ok;
}

// 抛出 Java 内部类 NativeOperationException（用于验证失败/取消等需要区分的情况）
static void ThrowNativeOperationException(JNIEnv* env, const char* msg) {
    jclass ex = (*env)->FindClass(env,
        "pers/XiaoShadiao/skydiao/screen/mircosoftaccount/AccountSelectScreen$NativeOperationException");
    if (ex) {
        (*env)->ThrowNew(env, ex, msg);
    }
}

// ============================================================
// 四、写入
// ============================================================
JNIEXPORT void JNICALL
Java_pers_XiaoShadiao_skydiao_screen_mircosoftaccount_AccountSelectScreen_save0
  (JNIEnv* env, jclass cls, jstring jData)
{
    if (!jData) return;

    const jchar* data = (*env)->GetStringChars(env, jData, NULL);
    jsize len = (*env)->GetStringLength(env, jData);

    DATA_BLOB entropy = { 0 };
    DATA_BLOB out = { 0 };
    HANDLE hFile = INVALID_HANDLE_VALUE;
    BOOL ok = FALSE;
    BOOL verifyFailed = FALSE;
    char errMsg[160] = {0};

    // 1. 先经 Windows Hello 签名派生解密熵（这一步删不掉：没有签名就没有熵）
    if (!GetHelloDerivedEntropy(&entropy, errMsg, sizeof(errMsg))) {
        verifyFailed = TRUE;
        goto cleanup;
    }

    // 2. 用该熵做 DPAPI 加密（熵不落盘，只有通过 Hello 才能重现）
    {
        DATA_BLOB in = { (DWORD)(len * sizeof(jchar)), (BYTE*)data };
        if (!CryptProtectData(&in, L"AccountSelect", &entropy, NULL, NULL,
                              CRYPTPROTECT_UI_FORBIDDEN, &out)) {
            sprintf_s(errMsg, sizeof(errMsg), "CryptProtectData failed, GetLastError=%lu",
                      (unsigned long)GetLastError());
            goto cleanup;
        }
    }

    // 3. 写文件
    {
        wchar_t path[MAX_PATH];
        if (!GetDataFilePath(path, MAX_PATH)) {
            sprintf_s(errMsg, sizeof(errMsg), "failed to locate LOCALAPPDATA");
            goto cleanup;
        }
        wchar_t* slash = wcsrchr(path, L'\\');
        if (slash) *slash = L'\0';
        SHCreateDirectoryExW(NULL, path, NULL);
        *slash = L'\\';

        hFile = CreateFileW(path, GENERIC_WRITE, 0, NULL, CREATE_ALWAYS,
                            FILE_ATTRIBUTE_NORMAL, NULL);
        if (hFile == INVALID_HANDLE_VALUE) {
            sprintf_s(errMsg, sizeof(errMsg), "CreateFileW failed, GetLastError=%lu",
                      (unsigned long)GetLastError());
            goto cleanup;
        }

        DWORD written = 0;
        if (!WriteFile(hFile, out.pbData, out.cbData, &written, NULL) ||
            written != out.cbData) {
            sprintf_s(errMsg, sizeof(errMsg), "WriteFile failed, GetLastError=%lu",
                      (unsigned long)GetLastError());
            goto cleanup;
        }
        ok = TRUE;
    }

cleanup:
    if (hFile != INVALID_HANDLE_VALUE) CloseHandle(hFile);
    if (out.pbData) LocalFree(out.pbData);
    if (entropy.pbData) LocalFree(entropy.pbData);
    (*env)->ReleaseStringChars(env, jData, data);

    if (!ok) {
        if (verifyFailed) {
            ThrowNativeOperationException(env, errMsg[0] ? errMsg : "save0 failed");
        } else {
            jclass ex = (*env)->FindClass(env, "java/lang/RuntimeException");
            (*env)->ThrowNew(env, ex, errMsg[0] ? errMsg : "save0 failed");
        }
    }
}

// ============================================================
// 五、读取（Windows Hello 签名派生熵后解密）
// ============================================================
JNIEXPORT jstring JNICALL
Java_pers_XiaoShadiao_skydiao_screen_mircosoftaccount_AccountSelectScreen_read0
  (JNIEnv* env, jclass cls, jlong hwnd)
{
    (void)hwnd;  // KeyCredential 的 Hello UI 由系统托管，无需窗口句柄

    // 进程内只允许读取一次，防止账号数据被反复读取
    if (hasReadFile) {
        ThrowNativeOperationException(env, "read0() is already invoked, is your pc ratted?");
        return NULL;
    }
    hasReadFile = TRUE;

    char errBuf[256] = {0};
    DATA_BLOB entropy = { 0 };

    // 1. Windows Hello 签名派生熵（无签名则解密必然失败）
    if (!GetHelloDerivedEntropy(&entropy, errBuf, sizeof(errBuf))) {
        ThrowNativeOperationException(env, errBuf);
        return NULL;
    }

    wchar_t path[MAX_PATH];
    if (!GetDataFilePath(path, MAX_PATH)) {
        LocalFree(entropy.pbData);
        return NULL;
    }

    HANDLE hFile = CreateFileW(path, GENERIC_READ, FILE_SHARE_READ, NULL,
                               OPEN_EXISTING, FILE_ATTRIBUTE_NORMAL, NULL);
    if (hFile == INVALID_HANDLE_VALUE) {
        LocalFree(entropy.pbData);
        return NULL;
    }

    BYTE* buf = NULL;
    DATA_BLOB out = { 0 };
    jstring result = NULL;

    {
        DWORD size = GetFileSize(hFile, NULL);
        if (size == INVALID_FILE_SIZE || size == 0) goto cleanup;

        buf = (BYTE*)LocalAlloc(LPTR, size);
        if (!buf) goto cleanup;

        DWORD read = 0;
        if (!ReadFile(hFile, buf, size, &read, NULL) || read != size) goto cleanup;

        DATA_BLOB in = { size, buf };
        // 2. 用同样的熵解密。熵错误（例如绕过 Hello）会返回失败。
        if (CryptUnprotectData(&in, NULL, &entropy, NULL, NULL,
                               CRYPTPROTECT_UI_FORBIDDEN, &out)) {
            result = (*env)->NewString(env,
                                      (const jchar*)out.pbData,
                                      (jsize)(out.cbData / sizeof(jchar)));
        }
    }

cleanup:
    if (out.pbData) LocalFree(out.pbData);
    if (buf) LocalFree(buf);
    LocalFree(entropy.pbData);
    CloseHandle(hFile);
    return result;
}

// ============================================================
// 六、DLL 入口
// ============================================================
BOOL WINAPI DllMain(HINSTANCE h, DWORD reason, LPVOID r) {
    (void)r;
    if (reason == DLL_PROCESS_ATTACH) {
        DisableThreadLibraryCalls(h);
    }
    return TRUE;
}