// jni_cache.h
#ifndef JNI_CACHE_H
#define JNI_CACHE_H

#include "../jni_lib/jni.h"
#include <stdlib.h>
#include <string.h>
#include "uthash.h"

#ifdef _WIN32
    #include <windows.h>
    typedef CRITICAL_SECTION mutex_t;
    #define mutex_init(m) InitializeCriticalSection(m)
    #define mutex_destroy(m) DeleteCriticalSection(m)
    #define mutex_lock(m) EnterCriticalSection(m)
    #define mutex_unlock(m) LeaveCriticalSection(m)
#else
    #include <pthread.h>
    typedef pthread_mutex_t mutex_t;
    #define mutex_init(m) pthread_mutex_init(m, NULL)
    #define mutex_destroy(m) pthread_mutex_destroy(m)
    #define mutex_lock(m) pthread_mutex_lock(m)
    #define mutex_unlock(m) pthread_mutex_unlock(m)
#endif

// 缓存条目结构
typedef struct {
    char* key;
    jclass clazz;
    jmethodID methodID;
    jfieldID fieldID;
    UT_hash_handle hh;
} CacheEntry;

// 全局状态
typedef struct {
    CacheEntry* classCache;
    CacheEntry* methodCache;
    CacheEntry* fieldCache;
    mutex_t mutex;
    JavaVM* vm;
} JNICache;

// 接口函数
JNICache* jni_cache_init(JavaVM* vm);
void jni_cache_destroy(JNICache* cache);
jclass jni_cache_getClass(JNICache* cache, const char* className);
jmethodID jni_cache_getMethodID(JNICache* cache, const char* className, const char* methodName, const char* signature);
jmethodID jni_cache_getStaticMethodID(JNICache* cache, const char* className, const char* methodName, const char* signature);
jfieldID jni_cache_getFieldID(JNICache* cache, const char* className, const char* fieldName, const char* signature);
jfieldID jni_cache_getStaticFieldID(JNICache* cache, const char* className, const char* fieldName, const char* signature);
extern JNICache g_cache;

#endif