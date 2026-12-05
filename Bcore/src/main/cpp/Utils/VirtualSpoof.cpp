#include <sys/system_properties.h>
#include <sys/socket.h>
#include <unistd.h>
#include <dlfcn.h>
#include <jni.h>
#include <cstring>
#include <cstdio>
#include <cstdlib>
#include <android/log.h>

#define LOG_TAG "VirtualSpoof"
#define LOGD(...) __android_log_print(ANDROID_LOG_DEBUG, LOG_TAG, __VA_ARGS__)
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)

static bool g_native_initialized = false;

static void init_native_environment() {
    if (g_native_initialized) {
        return;
    }
    g_native_initialized = true;
    LOGI("VirtualSpoof native environment initialized for virtualized apps");
}

extern "C" JNIEXPORT jstring JNICALL
Java_top_niunaijun_blackbox_utils_NativeCore_getSpoofStatus(JNIEnv* env, jclass clazz) {
    init_native_environment();
    return env->NewStringUTF("VirtualSpoof active (clean mode)");
}

__attribute__((constructor)) void on_library_load() {
    init_native_environment();
    LOGD("libvirtualspoof loaded cleanly");
}
