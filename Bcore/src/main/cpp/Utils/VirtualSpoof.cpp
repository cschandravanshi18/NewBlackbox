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

void install_hooks() {
    LOGD("VirtualSpoof native hooks initialized cleanly (payload dump & custom UUID/AES hooks disabled)");
}

__attribute__((constructor)) void init_virtual_spoof() {
    install_hooks();
}
