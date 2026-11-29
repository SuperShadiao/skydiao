#include <stdio.h>
#include "../jni_lib/jni.h"
#include "jni_cache.h"

JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM* vm, void* reserved) {
    jni_cache_init(vm);
    return JNI_VERSION_1_6;
}

JNIEXPORT void JNICALL JNI_OnUnload(JavaVM* vm, void* reserved) {
    jni_cache_destroy(&g_cache);
}

JNIEXPORT void JNICALL Java_JNITest_main(JNIEnv * env, jclass clazz, jobjectArray args) {
    JNIEnv j = *env;
    printf("Hello JNI!\n");

    jmethodID mid = jni_cache_getStaticMethodID(&g_cache, "JNITest", "test2", "()V");
    j->CallStaticVoidMethod(env, jni_cache_getClass(&g_cache, "JNITest"), mid);
    mid = jni_cache_getStaticMethodID(&g_cache, "JNITest", "test3", "()V");
    j->CallStaticVoidMethod(env, jni_cache_getClass(&g_cache, "JNITest"), mid);
}


JNIEXPORT jobject JNICALL Java_JNITest_test(JNIEnv * env, jclass clazz) {
    JNIEnv j = *env;
    // jclass objectClass = (*env)->FindClass(env, "java/lang/Object");
    // return (*env)->NewObject(env, objectClass, (*env)->GetMethodID(env, objectClass, "<init>", "()V"));
    // jclass exception = j->FindClass(env, "java/lang/Exception");
    // jobject obj = j->NewObject(env, exception, j->GetMethodID(env, exception, "<init>", "(Ljava/lang/String;)V"), j->NewStringUTF(env, "咕咕嘎嘎!"));
    // j->Throw(env, obj);

    jint arr[100] = {};
    jint* p = arr;

    jintArray intArray = j->NewIntArray(env, 100);
    j->SetIntArrayRegion(env, intArray, (jint) 0, (jint) 100, p);

    return intArray;
}

JNIEXPORT jobject JNICALL Java_TestObject_awa(JNIEnv * env, jobject this) {
    JNIEnv j = *env;
    static jclass c_java_lang_Object;
    static jmethodID m_java_lang_Object_$init$;
    if(c_java_lang_Object == NULL) c_java_lang_Object = jni_cache_getClass(&g_cache, "java/lang/Object");
    if(m_java_lang_Object_$init$ == NULL) m_java_lang_Object_$init$ = jni_cache_getMethodID(&g_cache, "java/lang/Object", "<init>", "()V");

    return j->NewObject(env, c_java_lang_Object, m_java_lang_Object_$init$);
}