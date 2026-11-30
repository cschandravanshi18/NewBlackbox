#include <sys/system_properties.h>
#include <sys/socket.h>
#include <unistd.h>
#include <dlfcn.h>
#include <link.h>
#include <jni.h>
#include <cstring>
#include <cstdio>
#include <cstdlib>
#include <cctype>
#include <cstdint>
#include "./xdl.h"
#include <android/log.h>
#include "Dobby/dobby.h"

#define LOG_TAG "VirtualSpoof"
#define PAYLOAD_TAG "VskPayloadDump"
#define AES_TAG "AesKeyCapture"

#define LOGD(...) __android_log_print(ANDROID_LOG_DEBUG, LOG_TAG, __VA_ARGS__)
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)
#define LOGP(...) __android_log_print(ANDROID_LOG_INFO, PAYLOAD_TAG, __VA_ARGS__)
#define LOGA(...) __android_log_print(ANDROID_LOG_INFO, AES_TAG, __VA_ARGS__)

// Blutter offsets in libapp.so (arm64)
static constexpr uintptr_t DART_UUIDV4_GENERATE_ADDR      = 0x4dd4c0ULL;
static constexpr uintptr_t DART_SAVE_DEVICE_UUID_ADDR     = 0x4dcf48ULL;
static constexpr uintptr_t DART_READ_DEVICE_UUID_ADDR     = 0x4ddfc0ULL;
static constexpr uintptr_t DART_ONE_BYTE_STRING_DATA_OFF  = 0x0fULL;

static char g_custom_uuid[64] = {0};
static char g_last_aes_hex[129] = {0};
static __thread bool g_in_log = false;
static __thread bool g_in_aes_log = false;
static __thread bool g_in_dart_uuid_patch = false;
static bool g_ssl_write_hooked = false;
static bool g_ssl_write_ex_hooked = false;
static bool g_ssl_logged_status = false;
static bool g_crypto_hooked = false;
static bool g_jni_hooked = false;
static bool g_libapp_hooked = false;
static int g_libapp_retry_count = 0;

typedef struct ssl_st SSL;
typedef struct evp_cipher_ctx_st EVP_CIPHER_CTX;
typedef struct evp_cipher_st EVP_CIPHER;
typedef struct aes_key_st AES_KEY;

static int (*orig_ssl_write)(SSL* ssl, const void* buf, int num) = nullptr;
static int (*orig_ssl_write_ex)(SSL* ssl, const void* buf, size_t num, size_t* written) = nullptr;
static void* (*orig_dlopen)(const char* filename, int flags) = nullptr;
static void* (*orig_android_dlopen_ext)(const char* filename, int flags, const void* extinfo) = nullptr;

static int (*orig_EVP_DecryptInit_ex)(EVP_CIPHER_CTX* ctx, const EVP_CIPHER* type, void* impl,
                                      const uint8_t* key, const uint8_t* iv) = nullptr;
static int (*orig_AES_set_decrypt_key)(const uint8_t* userKey, const int bits, AES_KEY* key) = nullptr;
static int (*orig_AES_set_encrypt_key)(const uint8_t* userKey, const int bits, AES_KEY* key) = nullptr;

static void (*orig_GetByteArrayRegion)(JNIEnv* env, jbyteArray array, jsize start, jsize len, jbyte* buf) = nullptr;
static void (*orig_SetByteArrayRegion)(JNIEnv* env, jbyteArray array, jsize start, jsize len, const jbyte* buf) = nullptr;

static uintptr_t (*orig_dart_uuidv4_generate)(uintptr_t r0, uintptr_t r1, uintptr_t r2, uintptr_t r3) = nullptr;
static uintptr_t (*orig_dart_save_device_uuid)(uintptr_t r0, uintptr_t r1, uintptr_t r2, uintptr_t r3) = nullptr;
static uintptr_t (*orig_dart_read_device_uuid)(uintptr_t r0, uintptr_t r1, uintptr_t r2, uintptr_t r3) = nullptr;

static bool load_custom_uuid() {
    const char* paths[] = {
        "/data/user/0/top.niunaijun.blackbox/files/custom_device_uuid.txt",
        "/data/data/top.niunaijun.blackbox/files/custom_device_uuid.txt",
        "/sdcard/Download/BlackBoxShare/custom_device_uuid.txt",
        "/storage/emulated/0/Download/BlackBoxShare/custom_device_uuid.txt"
    };

    for (size_t idx = 0; idx < sizeof(paths) / sizeof(paths[0]); idx++) {
        FILE* f = fopen(paths[idx], "r");
        if (!f) {
            continue;
        }
        char buf[64] = {0};
        if (fgets(buf, sizeof(buf), f)) {
            size_t len = strlen(buf);
            while (len > 0 && (buf[len - 1] == '\n' || buf[len - 1] == '\r' || buf[len - 1] == ' ' || buf[len - 1] == '\t')) {
                buf[--len] = '\0';
            }
            if (len == 36) {
                memset(g_custom_uuid, 0, sizeof(g_custom_uuid));
                memcpy(g_custom_uuid, buf, 36);
                g_custom_uuid[36] = '\0';
                fclose(f);
                return true;
            }
        }
        fclose(f);
    }
    return false;
}

static void ensure_uuid_loaded() {
    if (g_custom_uuid[0] == '\0') {
        if (load_custom_uuid()) {
            LOGD("Dynamically loaded custom UUID (len=36): %s", g_custom_uuid);
        }
    }
}

static bool is_uuid_v4_like(const char* str, int nBytes) {
    if (!str) {
        return false;
    }
    size_t len = (nBytes < 0) ? strlen(str) : (size_t)nBytes;
    if (len != 36) {
        return false;
    }
    for (size_t i = 0; i < 36; i++) {
        if (i == 8 || i == 13 || i == 18 || i == 23) {
            if (str[i] != '-') {
                return false;
            }
        } else {
            if (!isxdigit((unsigned char)str[i])) {
                return false;
            }
        }
    }
    return true;
}

static bool is_all_zero_or_ff(const uint8_t* b, size_t len) {
    bool all_zero = true;
    bool all_ff = true;
    for (size_t i = 0; i < len; i++) {
        if (b[i] != 0x00) all_zero = false;
        if (b[i] != 0xFF) all_ff = false;
    }
    return all_zero || all_ff;
}

static void log_candidate_aes_bytes(const char* src, const void* data, size_t len) {
    if (g_in_aes_log || !data || (len != 16 && len != 32)) {
        return;
    }
    const uint8_t* b = (const uint8_t*)data;
    if (is_all_zero_or_ff(b, len)) {
        return;
    }

    char hex[129] = {0};
    for (size_t i = 0; i < len && i < 64; i++) {
        snprintf(hex + i * 2, 3, "%02x", b[i]);
    }
    hex[len * 2] = '\0';

    if (strcmp(hex, g_last_aes_hex) == 0) {
        return;
    }
    snprintf(g_last_aes_hex, sizeof(g_last_aes_hex), "%s", hex);

    g_in_aes_log = true;
    LOGA("[%s] AES-%zu hex=%s", src, len * 8, hex);
    g_in_aes_log = false;
}

static bool try_patch_dart_string_obj(uintptr_t tagged_obj, const char* stage) {
    ensure_uuid_loaded();
    if (g_custom_uuid[0] == '\0' || tagged_obj == 0 || (tagged_obj & 0x1ULL) == 0) {
        return false;
    }
    uintptr_t raw_ptr = tagged_obj & ~0x1ULL;
    if (raw_ptr < 0x10000ULL) {
        return false;
    }
    char* str_data = reinterpret_cast<char*>(raw_ptr + DART_ONE_BYTE_STRING_DATA_OFF);
    if (is_uuid_v4_like(str_data, 36) && memcmp(str_data, g_custom_uuid, 36) != 0) {
        memcpy(str_data, g_custom_uuid, 36);
        LOGI("[Dart:%s] Patched 36-char UUID in heap object %p -> %s", stage, (void*)raw_ptr, g_custom_uuid);
        return true;
    }
    return false;
}

static uintptr_t my_dart_uuidv4_generate(uintptr_t r0, uintptr_t r1, uintptr_t r2, uintptr_t r3) {
    uintptr_t ret = orig_dart_uuidv4_generate ? orig_dart_uuidv4_generate(r0, r1, r2, r3) : 0;
    if (!g_in_dart_uuid_patch) {
        g_in_dart_uuid_patch = true;
        try_patch_dart_string_obj(ret, "UuidV4::generate");
        try_patch_dart_string_obj(r2, "UuidV4::generate:r2");
        try_patch_dart_string_obj(r3, "UuidV4::generate:r3");
        g_in_dart_uuid_patch = false;
    }
    return ret;
}

static uintptr_t my_dart_save_device_uuid(uintptr_t r0, uintptr_t r1, uintptr_t r2, uintptr_t r3) {
    if (!g_in_dart_uuid_patch) {
        g_in_dart_uuid_patch = true;
        try_patch_dart_string_obj(r2, "saveDeviceUuid:r2");
        try_patch_dart_string_obj(r3, "saveDeviceUuid:r3");
        g_in_dart_uuid_patch = false;
    }
    uintptr_t ret = orig_dart_save_device_uuid ? orig_dart_save_device_uuid(r0, r1, r2, r3) : 0;
    if (!g_in_dart_uuid_patch) {
        g_in_dart_uuid_patch = true;
        try_patch_dart_string_obj(ret, "saveDeviceUuid:ret");
        g_in_dart_uuid_patch = false;
    }
    return ret;
}

static uintptr_t my_dart_read_device_uuid(uintptr_t r0, uintptr_t r1, uintptr_t r2, uintptr_t r3) {
    uintptr_t ret = orig_dart_read_device_uuid ? orig_dart_read_device_uuid(r0, r1, r2, r3) : 0;
    if (!g_in_dart_uuid_patch) {
        g_in_dart_uuid_patch = true;
        try_patch_dart_string_obj(ret, "readDeviceUuid:ret");
        g_in_dart_uuid_patch = false;
    }
    return ret;
}

static bool is_actual_libapp_so(const char* name) {
    if (!name) {
        return false;
    }
    size_t len = strlen(name);
    const char* s1 = "/libapp.so";
    const char* s2 = "/app.so";
    size_t l1 = strlen(s1);
    size_t l2 = strlen(s2);
    if (len >= l1 && strcmp(name + len - l1, s1) == 0) {
        return true;
    }
    if (len >= l2 && strcmp(name + len - l2, s2) == 0) {
        return true;
    }
    return strcmp(name, "libapp.so") == 0 || strcmp(name, "app.so") == 0;
}

static int hook_libapp_phdr_cb(struct dl_phdr_info* info, size_t size, void* data) {
    if (g_libapp_hooked || !info || !info->dlpi_name) {
        return 0;
    }
    if (!is_actual_libapp_so(info->dlpi_name)) {
        return 0;
    }
    uintptr_t base = (uintptr_t)info->dlpi_addr;
    if (base == 0) {
        return 0;
    }
    void* gen_target = reinterpret_cast<void*>(base + DART_UUIDV4_GENERATE_ADDR);
    void* save_target = reinterpret_cast<void*>(base + DART_SAVE_DEVICE_UUID_ADDR);
    void* read_target = reinterpret_cast<void*>(base + DART_READ_DEVICE_UUID_ADDR);

    int h1 = DobbyHook(gen_target, (void*)my_dart_uuidv4_generate, (void**)&orig_dart_uuidv4_generate);
    int h2 = DobbyHook(save_target, (void*)my_dart_save_device_uuid, (void**)&orig_dart_save_device_uuid);
    int h3 = DobbyHook(read_target, (void*)my_dart_read_device_uuid, (void**)&orig_dart_read_device_uuid);

    LOGI("libapp.so (%s) base=%p: UuidV4::generate=%d, saveDeviceUuid=%d, readDeviceUuid=%d",
         info->dlpi_name, (void*)base, h1, h2, h3);

    g_libapp_hooked = true;
    return 1;
}

static void try_hook_libapp() {
    if (!g_libapp_hooked && g_libapp_retry_count < 100) {
        g_libapp_retry_count++;
        xdl_iterate_phdr(hook_libapp_phdr_cb, nullptr, XDL_DEFAULT);
    }
}

static int my_EVP_DecryptInit_ex(EVP_CIPHER_CTX* ctx, const EVP_CIPHER* type, void* impl,
                                 const uint8_t* key, const uint8_t* iv) {
    if (key != nullptr) {
        log_candidate_aes_bytes("EVP_DecryptInit_ex:16", key, 16);
        log_candidate_aes_bytes("EVP_DecryptInit_ex:32", key, 32);
    }
    return orig_EVP_DecryptInit_ex ? orig_EVP_DecryptInit_ex(ctx, type, impl, key, iv) : 0;
}

static int my_AES_set_decrypt_key(const uint8_t* userKey, const int bits, AES_KEY* key) {
    if (userKey != nullptr && (bits == 128 || bits == 256)) {
        log_candidate_aes_bytes("AES_set_decrypt_key", userKey, (size_t)(bits / 8));
    }
    return orig_AES_set_decrypt_key ? orig_AES_set_decrypt_key(userKey, bits, key) : -1;
}

static int my_AES_set_encrypt_key(const uint8_t* userKey, const int bits, AES_KEY* key) {
    if (userKey != nullptr && (bits == 128 || bits == 256)) {
        log_candidate_aes_bytes("AES_set_encrypt_key", userKey, (size_t)(bits / 8));
    }
    return orig_AES_set_encrypt_key ? orig_AES_set_encrypt_key(userKey, bits, key) : -1;
}

static void my_GetByteArrayRegion(JNIEnv* env, jbyteArray array, jsize start, jsize len, jbyte* buf) {
    try_hook_libapp();
    if (orig_GetByteArrayRegion) {
        orig_GetByteArrayRegion(env, array, start, len, buf);
    }
    if (!g_in_aes_log && buf != nullptr && (len == 16 || len == 32)) {
        log_candidate_aes_bytes("JNI_GetByteArrayRegion", buf, (size_t)len);
    }
    if (buf != nullptr && len == 36) {
        ensure_uuid_loaded();
        if (g_custom_uuid[0] != '\0' && is_uuid_v4_like((const char*)buf, 36)) {
            if (memcmp(buf, g_custom_uuid, 36) != 0) {
                memcpy(buf, g_custom_uuid, 36);
                LOGI("[JNI_GetByteArrayRegion] Replaced 36-byte plain UUID before crypto");
            }
        }
    }
}

static void my_SetByteArrayRegion(JNIEnv* env, jbyteArray array, jsize start, jsize len, const jbyte* buf) {
    try_hook_libapp();
    if (!g_in_aes_log && buf != nullptr && (len == 16 || len == 32)) {
        log_candidate_aes_bytes("JNI_SetByteArrayRegion", buf, (size_t)len);
    }
    if (buf != nullptr && len == 36) {
        ensure_uuid_loaded();
        if (g_custom_uuid[0] != '\0' && is_uuid_v4_like((const char*)buf, 36)) {
            if (memcmp(buf, g_custom_uuid, 36) != 0) {
                LOGI("[JNI_SetByteArrayRegion] Replaced 36-byte plain UUID with custom UUID");
                if (orig_SetByteArrayRegion) {
                    orig_SetByteArrayRegion(env, array, start, 36, (const jbyte*)g_custom_uuid);
                    return;
                }
            }
        }
    }
    if (orig_SetByteArrayRegion) {
        orig_SetByteArrayRegion(env, array, start, len, buf);
    }
}

static void hook_crypto_libs() {
    if (g_crypto_hooked) {
        return;
    }
    const char* crypto_libs[] = {"libcrypto.so", "libboringssl.so", "libssl.so", "libflutter.so"};
    for (size_t i = 0; i < sizeof(crypto_libs) / sizeof(crypto_libs[0]); i++) {
        void* handle = xdl_open(crypto_libs[i], XDL_DEFAULT);
        if (!handle) {
            continue;
        }
        if (!orig_EVP_DecryptInit_ex) {
            void* sym = xdl_dsym(handle, "EVP_DecryptInit_ex", nullptr);
            if (!sym) sym = xdl_sym(handle, "EVP_DecryptInit_ex", nullptr);
            if (sym && DobbyHook(sym, (void*)my_EVP_DecryptInit_ex, (void**)&orig_EVP_DecryptInit_ex) == 0) {
                LOGI("Hooked EVP_DecryptInit_ex in %s at %p", crypto_libs[i], sym);
            }
        }
        if (!orig_AES_set_decrypt_key) {
            void* sym = xdl_dsym(handle, "AES_set_decrypt_key", nullptr);
            if (!sym) sym = xdl_sym(handle, "AES_set_decrypt_key", nullptr);
            if (sym && DobbyHook(sym, (void*)my_AES_set_decrypt_key, (void**)&orig_AES_set_decrypt_key) == 0) {
                LOGI("Hooked AES_set_decrypt_key in %s at %p", crypto_libs[i], sym);
            }
        }
        if (!orig_AES_set_encrypt_key) {
            void* sym = xdl_dsym(handle, "AES_set_encrypt_key", nullptr);
            if (!sym) sym = xdl_sym(handle, "AES_set_encrypt_key", nullptr);
            if (sym && DobbyHook(sym, (void*)my_AES_set_encrypt_key, (void**)&orig_AES_set_encrypt_key) == 0) {
                LOGI("Hooked AES_set_encrypt_key in %s at %p", crypto_libs[i], sym);
            }
        }
        xdl_close(handle);
    }
    if (orig_EVP_DecryptInit_ex || orig_AES_set_decrypt_key || orig_AES_set_encrypt_key) {
        g_crypto_hooked = true;
    }
}

static void hook_jni_byte_array_fns() {
    if (g_jni_hooked) {
        return;
    }
    void* art_handle = xdl_open("libart.so", XDL_DEFAULT);
    if (!art_handle) {
        return;
    }
    const JNINativeInterface* funcs = (const JNINativeInterface*)xdl_dsym(art_handle, "gJniNativeInterface", nullptr);
    if (!funcs) {
        funcs = (const JNINativeInterface*)xdl_sym(art_handle, "gJniNativeInterface", nullptr);
    }
    if (funcs != nullptr) {
        if (funcs->GetByteArrayRegion != nullptr && !orig_GetByteArrayRegion) {
            if (DobbyHook((void*)funcs->GetByteArrayRegion, (void*)my_GetByteArrayRegion, (void**)&orig_GetByteArrayRegion) == 0) {
                LOGI("Hooked JNI GetByteArrayRegion at %p", funcs->GetByteArrayRegion);
            }
        }
        if (funcs->SetByteArrayRegion != nullptr && !orig_SetByteArrayRegion) {
            if (DobbyHook((void*)funcs->SetByteArrayRegion, (void*)my_SetByteArrayRegion, (void**)&orig_SetByteArrayRegion) == 0) {
                LOGI("Hooked JNI SetByteArrayRegion at %p", funcs->SetByteArrayRegion);
            }
        }
        g_jni_hooked = true;
    }
    xdl_close(art_handle);
}

static const char* find_mem_case_insensitive(const char* haystack, size_t haystack_len, const char* needle) {
    size_t needle_len = strlen(needle);
    if (needle_len == 0 || haystack_len < needle_len) {
        return nullptr;
    }
    for (size_t i = 0; i + needle_len <= haystack_len; i++) {
        size_t j = 0;
        while (j < needle_len &&
               tolower((unsigned char)haystack[i + j]) == tolower((unsigned char)needle[j])) {
            j++;
        }
        if (j == needle_len) {
            return haystack + i;
        }
    }
    return nullptr;
}

static bool replace_any_device_uuid_in_buffer(void* buf, size_t len) {
    ensure_uuid_loaded();
    if (!buf || len < 36 || g_custom_uuid[0] == '\0') {
        return false;
    }

    char* data = (char*)buf;

    if (len == 36 && is_uuid_v4_like(data, 36)) {
        if (memcmp(data, g_custom_uuid, 36) != 0) {
            memcpy(data, g_custom_uuid, 36);
            return true;
        }
        return false;
    }

    if (len < 42) {
        return false;
    }

    const char* keys[] = {
        "device_uuid",
        "device-uuid",
        "deviceuuid",
        "device_id",
        "device-id",
        "deviceid",
        "uuid"
    };

    bool replaced = false;
    for (size_t k = 0; k < sizeof(keys) / sizeof(keys[0]); k++) {
        const char* key = keys[k];
        size_t key_len = strlen(key);
        const char* cursor = data;
        size_t remaining = len;

        while (remaining >= key_len + 36) {
            const char* hit = find_mem_case_insensitive(cursor, remaining, key);
            if (!hit) {
                break;
            }
            size_t hit_offset = (size_t)(hit - data);
            size_t search_start = hit_offset + key_len;
            size_t search_end = (search_start + 64 <= len - 36) ? (search_start + 64) : (len - 36);

            for (size_t p = search_start; p <= search_end; p++) {
                if (is_uuid_v4_like(data + p, 36)) {
                    if (memcmp(data + p, g_custom_uuid, 36) != 0) {
                        memcpy(data + p, g_custom_uuid, 36);
                        replaced = true;
                    }
                    break;
                }
            }
            cursor = hit + key_len;
            remaining = len - (size_t)(cursor - data);
        }
    }
    return replaced;
}

static bool is_interesting_http_or_payload(const char* data, size_t len) {
    if (!data || len < 12) {
        return false;
    }

    if (memmem(data, len, PAYLOAD_TAG, strlen(PAYLOAD_TAG)) != nullptr ||
        memmem(data, len, "VirtualSpoof", 12) != nullptr ||
        memmem(data, len, "LOG_FLOWCTRL", 12) != nullptr) {
        return false;
    }

    const char* markers[] = {
        "/attendance-api/",
        "/auth/login",
        "POST /",
        "GET /",
        "HTTP/1.",
        "HTTP/2",
        "device_uuid",
        "device-uuid",
        "deviceId",
        "device_id",
        "teacher_code",
        "password",
        "Authorization:",
        "x-device"
    };

    for (size_t i = 0; i < sizeof(markers) / sizeof(markers[0]); i++) {
        if (find_mem_case_insensitive(data, len, markers[i]) != nullptr) {
            return true;
        }
    }
    return false;
}

static void dump_payload_chunks(const void* buf, size_t len, const char* source_tag, bool replaced_uuid) {
    if (g_in_log || buf == nullptr || len < 12 || len > 32768) {
        return;
    }

    const char* data = (const char*)buf;
    if (!is_interesting_http_or_payload(data, len)) {
        return;
    }

    g_in_log = true;
    LOGP("=== [%s] START (len=%zu, uuid_replaced=%s) ===",
         source_tag, len, replaced_uuid ? "YES" : "NO");

    const size_t chunk_size = 800;
    for (size_t off = 0; off < len; off += chunk_size) {
        size_t part = (len - off < chunk_size) ? (len - off) : chunk_size;
        char copy[816];
        memcpy(copy, data + off, part);
        copy[part] = '\0';

        for (size_t k = 0; k < part; k++) {
            unsigned char c = (unsigned char)copy[k];
            if ((c < 0x20 && c != '\n' && c != '\r' && c != '\t') || c > 0x7E) {
                copy[k] = '.';
            }
        }
        LOGP("[%s +%zu]: %s", source_tag, off, copy);
    }

    LOGP("=== [%s] END ===", source_tag);
    g_in_log = false;
}

int my_ssl_write(SSL* ssl, const void* buf, int num) {
    try_hook_libapp();
    if (buf && num > 0 && num <= 65536 && orig_ssl_write) {
        size_t len = (size_t)num;
        void* mut = malloc(len + 1);
        if (mut) {
            memcpy(mut, buf, len);
            ((char*)mut)[len] = '\0';
            bool replaced = replace_any_device_uuid_in_buffer(mut, len);
            dump_payload_chunks(mut, len, "SSL_write", replaced);
            int ret = orig_ssl_write(ssl, mut, num);
            free(mut);
            return ret;
        }
    }
    return orig_ssl_write ? orig_ssl_write(ssl, buf, num) : -1;
}

int my_ssl_write_ex(SSL* ssl, const void* buf, size_t num, size_t* written) {
    try_hook_libapp();
    if (buf && num > 0 && num <= 65536 && orig_ssl_write_ex) {
        void* mut = malloc(num + 1);
        if (mut) {
            memcpy(mut, buf, num);
            ((char*)mut)[num] = '\0';
            bool replaced = replace_any_device_uuid_in_buffer(mut, num);
            dump_payload_chunks(mut, num, "SSL_write_ex", replaced);
            int ret = orig_ssl_write_ex(ssl, mut, num, written);
            free(mut);
            return ret;
        }
    }
    return orig_ssl_write_ex ? orig_ssl_write_ex(ssl, buf, num, written) : 0;
}

#if defined(__aarch64__)
static uint64_t decode_adrp_addr(uint64_t pc, uint32_t insn) {
    uint64_t immhi = (insn >> 5) & 0x7FFFFULL;
    uint64_t immlo = (insn >> 29) & 0x3ULL;
    int64_t imm = (int64_t)((immhi << 2) | immlo);
    if (imm & (1LL << 20)) {
        imm |= ~((1LL << 21) - 1);
    }
    return (pc & ~0xFFFULL) + (imm << 12);
}

static uintptr_t find_function_start_arm64(const uint8_t* exec_start, size_t exec_len, uintptr_t hit_addr) {
    uintptr_t start_limit = (uintptr_t)exec_start;
    uintptr_t min_scan = (hit_addr > start_limit + 0x800) ? (hit_addr - 0x800) : start_limit;
    for (uintptr_t addr = hit_addr; addr >= min_scan; addr -= 4) {
        uint32_t insn = *(const uint32_t*)addr;
        if ((insn & 0xFFC07FFF) == 0xA9807BFD || (insn & 0xFFC07FFF) == 0xA9007BFD) {
            return addr;
        }
        if ((insn & 0xFF8003FF) == 0xD10003FF && addr >= start_limit + 4) {
            uint32_t prev = *(const uint32_t*)(addr - 4);
            if ((prev & 0xFFC07FFF) == 0xA9807BFD || (prev & 0xFFC07FFF) == 0xA9007BFD) {
                return addr - 4;
            }
        }
    }
    return 0;
}

static uintptr_t scan_exec_for_string_ref_arm64(const uint8_t* rx_start, size_t rx_len, uintptr_t str_va) {
    for (size_t c = 0; c + 8 <= rx_len; c += 4) {
        uintptr_t pc = (uintptr_t)(rx_start + c);
        uint32_t insn1 = *(const uint32_t*)pc;
        if ((insn1 & 0x9F000000) == 0x90000000) {
            uint32_t rd = insn1 & 0x1F;
            uint64_t page = decode_adrp_addr((uint64_t)pc, insn1);

            for (size_t look = 4; look <= 32 && c + look + 4 <= rx_len; look += 4) {
                uint32_t insn2 = *(const uint32_t*)(pc + look);
                uint32_t rn = (insn2 >> 5) & 0x1F;
                if (rn != rd) {
                    continue;
                }
                if ((insn2 & 0xFFC00000) == 0x91000000) {
                    uint64_t imm12 = (insn2 >> 10) & 0xFFFULL;
                    if (insn2 & (1ULL << 22)) {
                        imm12 <<= 12;
                    }
                    if ((uintptr_t)(page + imm12) == str_va) {
                        uintptr_t fn_start = find_function_start_arm64(rx_start, rx_len, pc);
                        if (fn_start != 0) {
                            return fn_start;
                        }
                    }
                }
                if ((insn2 & 0xFFC00000) == 0xF9400000) {
                    uint64_t imm12 = ((insn2 >> 10) & 0xFFFULL) * 8ULL;
                    uintptr_t slot_va = (uintptr_t)(page + imm12);
                    if (slot_va >= (uintptr_t)rx_start - 0x800000 && slot_va <= (uintptr_t)rx_start + rx_len + 0x800000) {
                        const uintptr_t* ptr_slot = (const uintptr_t*)slot_va;
                        if (*ptr_slot == str_va) {
                            uintptr_t fn_start = find_function_start_arm64(rx_start, rx_len, pc);
                            if (fn_start != 0) {
                                return fn_start;
                            }
                        }
                    }
                }
            }
        }
    }
    return 0;
}

static uintptr_t find_ssl_write_via_rodata_arm64(struct dl_phdr_info* info) {
    const char* needles[] = {"SSL_write", "bad write retry", "SSL_write:", "ssl_write"};

    for (int x = 0; x < info->dlpi_phnum; x++) {
        const ElfW(Phdr)* ph_x = &info->dlpi_phdr[x];
        if (ph_x->p_type != PT_LOAD || !(ph_x->p_flags & PF_X)) {
            continue;
        }
        const uint8_t* rx_start = (const uint8_t*)(info->dlpi_addr + ph_x->p_vaddr);
        size_t rx_len = ph_x->p_memsz;
        if (rx_len < 64) {
            continue;
        }

        for (int r_seg = 0; r_seg < info->dlpi_phnum; r_seg++) {
            const ElfW(Phdr)* ph_r = &info->dlpi_phdr[r_seg];
            if (ph_r->p_type != PT_LOAD || (ph_r->p_flags & PF_X) || !(ph_r->p_flags & PF_R)) {
                continue;
            }
            const uint8_t* ro_start = (const uint8_t*)(info->dlpi_addr + ph_r->p_vaddr);
            size_t ro_len = ph_r->p_memsz;
            if (ro_len < 16) {
                continue;
            }

            for (size_t n = 0; n < sizeof(needles) / sizeof(needles[0]); n++) {
                const char* target_str = needles[n];
                size_t target_len = strlen(target_str) + 1;
                for (size_t r = 0; r + target_len <= ro_len; r++) {
                    if (memcmp(ro_start + r, target_str, target_len) == 0) {
                        uintptr_t str_va = (uintptr_t)(ro_start + r);
                        uintptr_t fn = scan_exec_for_string_ref_arm64(rx_start, rx_len, str_va);
                        if (fn != 0) {
                            LOGI("SSL_write debug: Matched '%s' at %p -> fn %p", target_str, (void*)str_va, (void*)fn);
                            return fn;
                        }
                    }
                }
            }
        }
    }
    return 0;
}
#endif

static int phdr_scan_callback(struct dl_phdr_info* info, size_t size, void* data) {
    if (g_ssl_write_hooked || !info || !info->dlpi_name) {
        return 0;
    }
    if (strstr(info->dlpi_name, "libflutter.so") == nullptr &&
        strstr(info->dlpi_name, "libcronet.so") == nullptr) {
        return 0;
    }

#if defined(__aarch64__)
    if (strstr(info->dlpi_name, "libflutter.so") != nullptr) {
        const uintptr_t flutter_offsets[] = { 0x84d18cULL, 0x853110ULL };
        for (size_t i = 0; i < sizeof(flutter_offsets) / sizeof(flutter_offsets[0]); i++) {
            void* target = (void*)(info->dlpi_addr + flutter_offsets[i]);
            if (DobbyHook(target, (void*)my_ssl_write, (void**)&orig_ssl_write) == 0) {
                g_ssl_write_hooked = true;
                LOGI("SSL_write debug: Hooked libflutter.so at offset 0x%lx (va=%p)",
                     (unsigned long)flutter_offsets[i], target);
                return 1;
            }
        }
    }

    uintptr_t fn = find_ssl_write_via_rodata_arm64(info);
    if (fn != 0) {
        if (DobbyHook((void*)fn, (void*)my_ssl_write, (void**)&orig_ssl_write) == 0) {
            g_ssl_write_hooked = true;
            LOGI("SSL_write debug: Hooked stripped SSL_write in %s at %p", info->dlpi_name, (void*)fn);
            return 1;
        }
    }
#endif
    return 0;
}

static void hook_ssl_write_in_lib(const char* libname) {
    if (!libname) {
        return;
    }
    void* handle = xdl_open(libname, XDL_DEFAULT);
    if (!handle) {
        return;
    }

    if (!g_ssl_write_hooked) {
        void* sym = xdl_dsym(handle, "SSL_write", nullptr);
        if (!sym) {
            sym = xdl_sym(handle, "SSL_write", nullptr);
        }
        if (sym) {
            if (DobbyHook(sym, (void*)my_ssl_write, (void**)&orig_ssl_write) == 0) {
                g_ssl_write_hooked = true;
                LOGI("SSL_write debug: Hooked SSL_write in %s at %p", libname, sym);
            }
        }
    }

    if (!g_ssl_write_ex_hooked) {
        void* sym_ex = xdl_dsym(handle, "SSL_write_ex", nullptr);
        if (!sym_ex) {
            sym_ex = xdl_sym(handle, "SSL_write_ex", nullptr);
        }
        if (sym_ex) {
            if (DobbyHook(sym_ex, (void*)my_ssl_write_ex, (void**)&orig_ssl_write_ex) == 0) {
                g_ssl_write_ex_hooked = true;
                LOGI("SSL_write debug: Hooked SSL_write_ex in %s at %p", libname, sym_ex);
            }
        }
    }

    xdl_close(handle);
}

static void try_hook_flutter_ssl() {
    if (!g_ssl_write_hooked) {
        xdl_iterate_phdr(phdr_scan_callback, nullptr, XDL_DEFAULT);
    }

    if (!g_ssl_write_hooked) {
        const char* candidates[] = {"libflutter.so", "libcronet.so", "libboringssl.so", "libssl.so"};
        for (size_t i = 0; i < sizeof(candidates) / sizeof(candidates[0]); i++) {
            hook_ssl_write_in_lib(candidates[i]);
            if (g_ssl_write_hooked) {
                break;
            }
        }
    }

    if (!g_ssl_write_hooked && !g_ssl_logged_status) {
        g_ssl_logged_status = true;
        LOGW("SSL_write debug: SSL_write not found in libflutter.so");
    }
}

static int (*orig_sqlite3_bind_text)(void* stmt, int idx, const char* val, int nBytes, void(*destructor)(void*)) = nullptr;

int my_sqlite3_bind_text(void* stmt, int idx, const char* val, int nBytes, void(*destructor)(void*)) {
    ensure_uuid_loaded();
    if (g_custom_uuid[0] != '\0' && is_uuid_v4_like(val, nBytes)) {
        if (strncmp(val, g_custom_uuid, 36) != 0) {
            LOGI("[sqlite3_bind_text] Replaced UUID at idx=%d", idx);
            return orig_sqlite3_bind_text(stmt, idx, g_custom_uuid, 36, (void(*)(void*))-1);
        }
    }
    return orig_sqlite3_bind_text(stmt, idx, val, nBytes, destructor);
}

static int (*orig_sqlite3_bind_text16)(void* stmt, int idx, const void* val, int nBytes, void(*destructor)(void*)) = nullptr;

int my_sqlite3_bind_text16(void* stmt, int idx, const void* val, int nBytes, void(*destructor)(void*)) {
    ensure_uuid_loaded();
    if (g_custom_uuid[0] != '\0' && val != nullptr) {
        char ascii36[37] = {0};
        const uint16_t* u16 = (const uint16_t*)val;
        size_t maxChars = (nBytes > 0) ? ((size_t)nBytes / 2) : 36;
        if (maxChars == 36) {
            bool ok = true;
            for (size_t i = 0; i < 36; i++) {
                if (u16[i] > 0x7F) {
                    ok = false;
                    break;
                }
                ascii36[i] = (char)u16[i];
            }
            ascii36[36] = '\0';
            if (ok && is_uuid_v4_like(ascii36, 36) && strncmp(ascii36, g_custom_uuid, 36) != 0) {
                uint16_t spoof16[37] = {0};
                for (size_t i = 0; i < 36; i++) {
                    spoof16[i] = (uint16_t)g_custom_uuid[i];
                }
                spoof16[36] = 0;
                LOGI("[sqlite3_bind_text16] Replaced UUID at idx=%d", idx);
                return orig_sqlite3_bind_text16(stmt, idx, spoof16, 72, (void(*)(void*))-1);
            }
        }
    }
    return orig_sqlite3_bind_text16(stmt, idx, val, nBytes, destructor);
}

static ssize_t (*orig_send)(int sockfd, const void *buf, size_t len, int flags) = nullptr;
ssize_t my_send(int sockfd, const void *buf, size_t len, int flags) {
    try_hook_libapp();
    bool replaced = false;
    if (buf && len >= 36 && len <= 32768) {
        void* mut = malloc(len + 1);
        if (mut) {
            memcpy(mut, buf, len);
            ((char*)mut)[len] = '\0';
            replaced = replace_any_device_uuid_in_buffer(mut, len);
            dump_payload_chunks(mut, len, "send", replaced);
            ssize_t ret = orig_send(sockfd, mut, len, flags);
            free(mut);
            return ret;
        }
    }
    dump_payload_chunks(buf, len, "send", replaced);
    return orig_send ? orig_send(sockfd, buf, len, flags) : -1;
}

static ssize_t (*orig_write)(int fd, const void *buf, size_t count) = nullptr;
ssize_t my_write(int fd, const void *buf, size_t count) {
    try_hook_libapp();
    log_candidate_aes_bytes("write_16_32", buf, count);
    bool replaced = false;
    if (buf && count >= 36 && count <= 32768) {
        void* mut = malloc(count + 1);
        if (mut) {
            memcpy(mut, buf, count);
            ((char*)mut)[count] = '\0';
            replaced = replace_any_device_uuid_in_buffer(mut, count);
            dump_payload_chunks(mut, count, "write", replaced);
            ssize_t ret = orig_write(fd, mut, count);
            free(mut);
            return ret;
        }
    }
    dump_payload_chunks(buf, count, "write", replaced);
    return orig_write ? orig_write(fd, buf, count) : -1;
}

static void hook_sqlite_in_lib(const char* libname) {
    void* handle = xdl_open(libname, XDL_DEFAULT);
    if (!handle) {
        return;
    }

    void* bind_sym = xdl_dsym(handle, "sqlite3_bind_text", nullptr);
    if (bind_sym && orig_sqlite3_bind_text == nullptr) {
        DobbyHook(bind_sym, (void*)my_sqlite3_bind_text, (void**)&orig_sqlite3_bind_text);
    }

    void* bind16_sym = xdl_dsym(handle, "sqlite3_bind_text16", nullptr);
    if (bind16_sym && orig_sqlite3_bind_text16 == nullptr) {
        DobbyHook(bind16_sym, (void*)my_sqlite3_bind_text16, (void**)&orig_sqlite3_bind_text16);
    }

    xdl_close(handle);
}

void* my_dlopen(const char* filename, int flags) {
    void* res = orig_dlopen ? orig_dlopen(filename, flags) : nullptr;
    if (filename && (strstr(filename, "sqlite") || strstr(filename, "flutter") ||
                     strstr(filename, "cronet") || strstr(filename, "ssl") ||
                     strstr(filename, "crypto") || strstr(filename, "art") ||
                     strstr(filename, "app.so") || strstr(filename, "libapp.so"))) {
        hook_sqlite_in_lib("libsqlite.so");
        try_hook_flutter_ssl();
        hook_crypto_libs();
        hook_jni_byte_array_fns();
        try_hook_libapp();
    }
    return res;
}

void* my_android_dlopen_ext(const char* filename, int flags, const void* extinfo) {
    void* res = orig_android_dlopen_ext ? orig_android_dlopen_ext(filename, flags, extinfo) : nullptr;
    if (filename && (strstr(filename, "sqlite") || strstr(filename, "flutter") ||
                     strstr(filename, "cronet") || strstr(filename, "ssl") ||
                     strstr(filename, "crypto") || strstr(filename, "art") ||
                     strstr(filename, "app.so") || strstr(filename, "libapp.so"))) {
        hook_sqlite_in_lib("libsqlite.so");
        try_hook_flutter_ssl();
        hook_crypto_libs();
        hook_jni_byte_array_fns();
        try_hook_libapp();
    }
    return res;
}

void install_hooks() {
    if (load_custom_uuid()) {
        LOGD("Loaded custom UUID for injection (len=36): %s", g_custom_uuid);
    } else {
        LOGW("No 36-char custom UUID found at init");
    }

    void* dl_handle = xdl_open("libdl.so", XDL_DEFAULT);
    if (dl_handle) {
        void* dlopen_sym = xdl_dsym(dl_handle, "dlopen", nullptr);
        if (dlopen_sym) {
            DobbyHook(dlopen_sym, (void*)my_dlopen, (void**)&orig_dlopen);
        }
        void* ext_sym = xdl_dsym(dl_handle, "android_dlopen_ext", nullptr);
        if (ext_sym) {
            DobbyHook(ext_sym, (void*)my_android_dlopen_ext, (void**)&orig_android_dlopen_ext);
        }
        xdl_close(dl_handle);
    }

    void* handle = xdl_open("libc.so", XDL_DEFAULT);
    if (handle) {
        void* send_target = xdl_dsym(handle, "send", nullptr);
        if (send_target) {
            DobbyHook(send_target, (void*)my_send, (void**)&orig_send);
        }

        void* write_target = xdl_dsym(handle, "write", nullptr);
        if (write_target) {
            DobbyHook(write_target, (void*)my_write, (void**)&orig_write);
        }
        xdl_close(handle);
    }

    hook_sqlite_in_lib("libsqlite.so");
    try_hook_flutter_ssl();
    hook_crypto_libs();
    hook_jni_byte_array_fns();
    try_hook_libapp();
    LOGD("36-byte UUID & combined native/crypto hooks initialized cleanly");
}

__attribute__((constructor)) void init_virtual_spoof() {
    install_hooks();
}