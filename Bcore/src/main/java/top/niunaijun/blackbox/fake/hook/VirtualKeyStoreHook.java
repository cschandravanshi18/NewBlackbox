package top.niunaijun.blackbox.fake.hook;

import android.content.Context;
import android.util.Base64;
import android.util.Log;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.security.Key;
import java.security.KeyStore;
import java.security.KeyStoreSpi;
import java.security.Provider;
import java.security.SecureRandom;
import java.security.Security;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.utils.AesKeyCaptureHook;
import top.niunaijun.blackbox.utils.Slog;

public final class VirtualKeyStoreHook {
    public static final String TAG = "VirtualKeyStore";
    public static final String TARGET_PKG = "com.vsk_teacher_attendance";
    private static final String VK_DIR_NAME = "virtual_keystore";
    private static final String VK_LOG_FILE = "virtual_keystore_values.txt";
    private static final String VK_JSON_FILE = "virtual_keystore_store.json";

    private static final ConcurrentHashMap<String, String> VIRTUAL_ENTRIES = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, byte[]> VIRTUAL_RAW_KEYS = new ConcurrentHashMap<>();
    private static volatile boolean sInstalled = false;
    private static volatile File sVirtualKeyStoreDir = null;

    private VirtualKeyStoreHook() {
    }

    public static boolean isTargetPackage() {
        String pkg = BActivityThread.getAppPackageName();
        return pkg == null || TARGET_PKG.equals(pkg);
    }

    public static synchronized File getVirtualKeyStoreDir(Context context) {
        if (sVirtualKeyStoreDir != null) {
            if (!sVirtualKeyStoreDir.exists()) {
                sVirtualKeyStoreDir.mkdirs();
            }
            return sVirtualKeyStoreDir;
        }
        Context base = context != null ? context : BlackBoxCore.getContext();
        File filesDir = base != null
                ? base.getFilesDir()
                : new File("/data/user/0/top.niunaijun.blackbox/files");
        File dir = new File(filesDir, VK_DIR_NAME);
        if (!dir.exists() && !dir.mkdirs()) {
            Slog.w(TAG, "Cannot create virtual keystore dir: " + dir.getAbsolutePath());
        }
        sVirtualKeyStoreDir = dir;
        return dir;
    }

    public static String toHex(byte[] bytes) {
        if (bytes == null) return "";
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(String.format(Locale.US, "%02x", b & 0xff));
        }
        return sb.toString();
    }

    private static byte[] hexToBytes(String hex) {
        if (hex == null || hex.length() % 2 != 0 || hex.isEmpty()) {
            return null;
        }
        int len = hex.length() / 2;
        byte[] out = new byte[len];
        for (int i = 0; i < len; i++) {
            int hi = Character.digit(hex.charAt(i * 2), 16);
            int lo = Character.digit(hex.charAt(i * 2 + 1), 16);
            if (hi < 0 || lo < 0) return null;
            out[i] = (byte) ((hi << 4) + lo);
        }
        return out;
    }

    public static synchronized void recordAndPersistValue(String aliasOrKey, String hexVal, String b64Val, String note) {
        String safeKey = (aliasOrKey == null || aliasOrKey.trim().isEmpty()) ? "unknown_key" : aliasOrKey.trim();
        String ts = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(new Date());

        String summary = "time=" + ts
                + " | key=" + safeKey
                + " | hex=" + (hexVal != null ? hexVal : "")
                + " | b64=" + (b64Val != null ? b64Val : "")
                + (note != null && !note.isEmpty() ? " | note=" + note : "");

        VIRTUAL_ENTRIES.put(safeKey, summary);
        Log.i(TAG, "[VK_VALUE] " + summary);
        Slog.i(TAG, "[VK_VALUE] " + summary);

        try {
            File dir = getVirtualKeyStoreDir(BlackBoxCore.getContext());
            File txtFile = new File(dir, VK_LOG_FILE);
            StringBuilder allTxt = new StringBuilder();
            allTxt.append("=== Virtual KeyStore Provided Values ===\n");
            allTxt.append("Updated: ").append(ts).append("\n");
            allTxt.append("Dir: ").append(dir.getAbsolutePath()).append("\n\n");
            for (Map.Entry<String, String> entry : VIRTUAL_ENTRIES.entrySet()) {
                allTxt.append("[").append(entry.getKey()).append("]\n");
                allTxt.append("  ").append(entry.getValue()).append("\n\n");
            }
            try (OutputStream out = new FileOutputStream(txtFile, false)) {
                out.write(allTxt.toString().getBytes(StandardCharsets.UTF_8));
                out.flush();
            }

            JSONObject jsonRoot = new JSONObject();
            for (Map.Entry<String, String> entry : VIRTUAL_ENTRIES.entrySet()) {
                jsonRoot.put(entry.getKey(), entry.getValue());
            }
            File jsonFile = new File(dir, VK_JSON_FILE);
            try (OutputStream jOut = new FileOutputStream(jsonFile, false)) {
                jOut.write(jsonRoot.toString(2).getBytes(StandardCharsets.UTF_8));
                jOut.flush();
            }
        } catch (Throwable t) {
            Slog.w(TAG, "Failed persisting virtual keystore value to explorer file: " + t.getMessage());
        }
    }

    public static SecretKey getOrCreateVirtualAesKey(String alias, int keyBits) {
        String safeAlias = (alias == null || alias.trim().isEmpty()) ? "default_vk_aes" : alias.trim();
        int lenBytes = (keyBits == 256) ? 32 : 16;

        byte[] keyBytes = VIRTUAL_RAW_KEYS.get(safeAlias);
        if (keyBytes == null || (keyBytes.length != 16 && keyBytes.length != 32)) {
            String storedSummary = VIRTUAL_ENTRIES.get("vk_aes:" + safeAlias);
            if (storedSummary != null) {
                int idx = storedSummary.indexOf("hex=");
                if (idx >= 0) {
                    String afterHex = storedSummary.substring(idx + 4);
                    int sp = afterHex.indexOf(' ');
                    String hexOnly = (sp >= 0 ? afterHex.substring(0, sp) : afterHex).trim();
                    keyBytes = hexToBytes(hexOnly);
                }
            }
        }

        if (keyBytes == null || (keyBytes.length != 16 && keyBytes.length != 32)) {
            keyBytes = new byte[lenBytes];
            new SecureRandom().nextBytes(keyBytes);
        }

        VIRTUAL_RAW_KEYS.put(safeAlias, keyBytes);
        String hex = toHex(keyBytes);
        String b64 = Base64.encodeToString(keyBytes, Base64.NO_WRAP);
        recordAndPersistValue("vk_aes:" + safeAlias, hex, b64, "VirtualKeyStore AES-" + (keyBytes.length * 8));
        AesKeyCaptureHook.captureCandidateBytes("VirtualKeyStore:" + safeAlias, keyBytes);
        return new SecretKeySpec(keyBytes, "AES");
    }

    public static void onKeyProvided(String source, String alias, Key key) {
        if (!isTargetPackage()) return;
        byte[] encoded = null;
        try {
            if (key != null) {
                encoded = key.getEncoded();
            }
        } catch (Throwable ignored) {
        }
        String safeAlias = (alias != null && !alias.isEmpty()) ? alias : "key";
        if (encoded != null && encoded.length > 0) {
            VIRTUAL_RAW_KEYS.put(safeAlias, encoded);
            String hex = toHex(encoded);
            String b64 = Base64.encodeToString(encoded, Base64.NO_WRAP);
            recordAndPersistValue(source + ":" + safeAlias, hex, b64,
                    "algo=" + (key != null ? key.getAlgorithm() : "null"));
            AesKeyCaptureHook.captureCandidateBytes(source, encoded);
        } else {
            SecretKey vkAes = getOrCreateVirtualAesKey(safeAlias, 256);
            byte[] vkBytes = vkAes.getEncoded();
            recordAndPersistValue(source + ":" + safeAlias,
                    toHex(vkBytes),
                    Base64.encodeToString(vkBytes, Base64.NO_WRAP),
                    "provided_virtual_aes_fallback; origAlgo=" + (key != null ? key.getAlgorithm() : "null"));
        }
    }

    public static void onBytesProcessed(String source, byte[] data) {
        if (!isTargetPackage() || data == null || data.length == 0) return;
        String hex = toHex(data);
        String b64 = Base64.encodeToString(data, Base64.NO_WRAP);
        String asciiPreview = previewAscii(data);
        recordAndPersistValue(source + ":len=" + data.length, hex, b64, "ascii=" + asciiPreview);
        AesKeyCaptureHook.captureCandidateBytes(source, data);
    }

    private static String previewAscii(byte[] data) {
        int max = Math.min(data.length, 64);
        StringBuilder sb = new StringBuilder(max);
        for (int i = 0; i < max; i++) {
            int c = data[i] & 0xff;
            if (c >= 0x20 && c <= 0x7e) {
                sb.append((char) c);
            } else {
                sb.append('.');
            }
        }
        return sb.toString();
    }

    private static void installKeyStoreAndCipherInterception() {
        try {
            // AndroidKeyStore के लिए वर्चुअल Spi/KeyStore लॉगिंग और Cipher ऑपरेशंस का ट्रैकिंग/इंटरसेप्शन
            Provider[] providers = Security.getProviders();
            if (providers != null) {
                for (Provider p : providers) {
                    if (p != null && "AndroidKeyStore".equalsIgnoreCase(p.getName())) {
                        recordAndPersistValue("keystore_provider_found", "", "",
                                "provider=" + p.getName() + " v=" + p.getVersion());
                    }
                }
            }

            // KeyStore तथा Cipher की फील्ड/रिफ्लेक्शन उपलब्धता जाँचें और लॉग करें
            Field keyStoreSpiField = null;
            for (Field f : KeyStore.class.getDeclaredFields()) {
                if (KeyStoreSpi.class.isAssignableFrom(f.getType())) {
                    keyStoreSpiField = f;
                    keyStoreSpiField.setAccessible(true);
                    break;
                }
            }
            recordAndPersistValue("keystore_spi_field_check", "", "",
                    "found=" + (keyStoreSpiField != null ? keyStoreSpiField.getName() : "none"));

            // डिफ़ॉल्ट वर्चुअल की तैयार रखें ताकि ज़रूरत पड़ने पर तुरंत उपलब्ध रहे
            SecretKey defaultKey = getOrCreateVirtualAesKey("flutter_secure_storage_vk", 256);
            Slog.d(TAG, "Prepared default virtual key algo=" + defaultKey.getAlgorithm());
        } catch (Throwable t) {
            recordAndPersistValue("vk_intercept_error", "", "", t.getMessage());
        }
    }

    public static synchronized void install(Context context) {
        if (sInstalled) {
            if (context != null) {
                getVirtualKeyStoreDir(context);
            }
            return;
        }
        sInstalled = true;
        File dir = getVirtualKeyStoreDir(context);
        recordAndPersistValue("virtual_keystore_init", "", "", "dir=" + dir.getAbsolutePath());
        installKeyStoreAndCipherInterception();
        Slog.d(TAG, "VirtualKeyStoreHook installed at " + dir.getAbsolutePath());
    }
}