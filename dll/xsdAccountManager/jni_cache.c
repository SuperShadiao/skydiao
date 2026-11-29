// jni_cache.c
#include "jni_cache.h"
#include "uthash.h"

JNICache g_cache;

static JNIEnv* getEnv() {
    JNIEnv* env = NULL;
    if (g_cache.vm) {
        (*g_cache.vm)->GetEnv(g_cache.vm, (void**)&env, JNI_VERSION_1_6);
    }
    return env;
}

static char* strdup_safe(const char* s) {
    char* copy = (char*)malloc(strlen(s) + 1);
    if (copy) strcpy(copy, s);
    return copy;
}

JNICache* jni_cache_init(JavaVM* vm) {
    memset(&g_cache, 0, sizeof(g_cache));
    g_cache.vm = vm;
    mutex_init(&g_cache.mutex);
    return &g_cache;
}

void jni_cache_destroy0() {
    jni_cache_destroy(&g_cache);
}

void jni_cache_destroy(JNICache* cache) {
    mutex_lock(&cache->mutex);
    JNIEnv* env = getEnv();
    
    CacheEntry *entry, *tmp;
    
    // 释放 class 缓存
    HASH_ITER(hh, cache->classCache, entry, tmp) {
        if (entry->clazz && env) {
            (*env)->DeleteGlobalRef(env, entry->clazz);
        }
        HASH_DEL(cache->classCache, entry);
        free(entry->key);
        free(entry);
    }
    
    // 释放 method 缓存
    HASH_ITER(hh, cache->methodCache, entry, tmp) {
        HASH_DEL(cache->methodCache, entry);
        free(entry->key);
        free(entry);
    }
    
    // 释放 field 缓存
    HASH_ITER(hh, cache->fieldCache, entry, tmp) {
        HASH_DEL(cache->fieldCache, entry);
        free(entry->key);
        free(entry);
    }
    
    mutex_unlock(&cache->mutex);
    mutex_destroy(&cache->mutex);
}

jclass jni_cache_getClass(JNICache* cache, const char* className) {
    mutex_lock(&cache->mutex);
    
    CacheEntry* entry = NULL;
    HASH_FIND_STR(cache->classCache, className, entry);
    if (entry) {
        mutex_unlock(&cache->mutex);
        return entry->clazz;
    }
    
    JNIEnv* env = getEnv();
    jclass localClass = (*env)->FindClass(env, className);
    if (!localClass) {
        mutex_unlock(&cache->mutex);
        return NULL;
    }
    
    jclass globalClass = (jclass)(*env)->NewGlobalRef(env, localClass);
    (*env)->DeleteLocalRef(env, localClass);
    
    entry = (CacheEntry*)malloc(sizeof(CacheEntry));
    entry->key = strdup_safe(className);
    entry->clazz = globalClass;
    entry->methodID = NULL;
    entry->fieldID = NULL;
    HASH_ADD_KEYPTR(hh, cache->classCache, entry->key, strlen(entry->key), entry);
    
    mutex_unlock(&cache->mutex);
    return globalClass;
}

jmethodID jni_cache_getMethodID(JNICache* cache, const char* className, const char* methodName, const char* signature) {
    mutex_lock(&cache->mutex);
    
    char key[512];
    snprintf(key, sizeof(key), "%s.%s%s", className, methodName, signature);
    
    CacheEntry* entry = NULL;
    HASH_FIND_STR(cache->methodCache, key, entry);
    if (entry) {
        mutex_unlock(&cache->mutex);
        return entry->methodID;
    }
    
    JNIEnv* env = getEnv();
    jclass clazz = jni_cache_getClass(cache, className);
    if (!clazz) {
        mutex_unlock(&cache->mutex);
        return NULL;
    }
    
    jmethodID mid = (*env)->GetMethodID(env, clazz, methodName, signature);
    if (!mid) {
        mutex_unlock(&cache->mutex);
        return NULL;
    }
    
    entry = (CacheEntry*)malloc(sizeof(CacheEntry));
    entry->key = strdup_safe(key);
    entry->clazz = NULL;
    entry->methodID = mid;
    entry->fieldID = NULL;
    HASH_ADD_KEYPTR(hh, cache->methodCache, entry->key, strlen(entry->key), entry);
    
    mutex_unlock(&cache->mutex);
    return mid;
}

jmethodID jni_cache_getStaticMethodID(JNICache* cache, const char* className, const char* methodName, const char* signature) {
    mutex_lock(&cache->mutex);
    
    char key[512];
    snprintf(key, sizeof(key), "%s.%s%s", className, methodName, signature);
    
    CacheEntry* entry = NULL;
    HASH_FIND_STR(cache->methodCache, key, entry);
    if (entry) {
        mutex_unlock(&cache->mutex);
        return entry->methodID;
    }
    
    JNIEnv* env = getEnv();
    jclass clazz = jni_cache_getClass(cache, className);
    if (!clazz) {
        mutex_unlock(&cache->mutex);
        return NULL;
    }
    
    jmethodID mid = (*env)->GetStaticMethodID(env, clazz, methodName, signature);
    if (!mid) {
        mutex_unlock(&cache->mutex);
        return NULL;
    }
    
    entry = (CacheEntry*)malloc(sizeof(CacheEntry));
    entry->key = strdup_safe(key);
    entry->clazz = NULL;
    entry->methodID = mid;
    entry->fieldID = NULL;
    HASH_ADD_KEYPTR(hh, cache->methodCache, entry->key, strlen(entry->key), entry);
    mutex_unlock(&cache->mutex);
    return mid;
}

jfieldID jni_cache_getFieldID(JNICache* cache, const char* className, const char* fieldName, const char* signature) {
    mutex_lock(&cache->mutex);
    
    char key[512];
    snprintf(key, sizeof(key), "%s.%s%s", className, fieldName, signature);
    
    CacheEntry* entry = NULL;
    HASH_FIND_STR(cache->fieldCache, key, entry);
    if (entry) {
        mutex_unlock(&cache->mutex);
        return entry->fieldID;
    }
    
    JNIEnv* env = getEnv();
    jclass clazz = jni_cache_getClass(cache, className);
    if (!clazz) {
        mutex_unlock(&cache->mutex);
        return NULL;
    }
    
    jfieldID fid = (*env)->GetFieldID(env, clazz, fieldName, signature);
    if (!fid) {
        mutex_unlock(&cache->mutex);
        return NULL;
    }
    
    entry = (CacheEntry*)malloc(sizeof(CacheEntry));
    entry->key = strdup_safe(key);
    entry->clazz = NULL;
    entry->methodID = NULL;
    entry->fieldID = fid;
    HASH_ADD_KEYPTR(hh, cache->fieldCache, entry->key, strlen(entry->key), entry);
    
    mutex_unlock(&cache->mutex);
    return fid;
}

jfieldID jni_cache_getStaticFieldID(JNICache* cache, const char* className, const char* fieldName, const char* signature) {
    mutex_lock(&cache->mutex);
    
    char key[512];
    snprintf(key, sizeof(key), "%s.%s%s", className, fieldName, signature);
    
    CacheEntry* entry = NULL;
    HASH_FIND_STR(cache->fieldCache, key, entry);
    if (entry) {
        mutex_unlock(&cache->mutex);
        return entry->fieldID;
    }
    
    JNIEnv* env = getEnv();
    jclass clazz = jni_cache_getClass(cache, className);
    if (!clazz) {
        mutex_unlock(&cache->mutex);
        return NULL;
    }
    
    jfieldID fid = (*env)->GetStaticFieldID(env, clazz, fieldName, signature);
    if (!fid) {
        mutex_unlock(&cache->mutex);
        return NULL;
    }
    
    entry = (CacheEntry*)malloc(sizeof(CacheEntry));
    entry->key = strdup_safe(key);
    entry->clazz = NULL;
    entry->methodID = NULL;
    entry->fieldID = fid;
    HASH_ADD_KEYPTR(hh, cache->fieldCache, entry->key, strlen(entry->key), entry);
    
    mutex_unlock(&cache->mutex);
    return fid;
}