package top.niunaijun.blackbox.fake.hook;

import android.content.Context;
import android.util.Base64;
import android.util.Log;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.Key;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.IvParameterSpec;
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
    private static final String RSA_PUB_FILE = "manual_rsa_pub.b64";
    private static final String RSA_PRIV_FILE = "manual_rsa_priv.b64";
    private static final String AES_PERSIST_FILE = "manual_aes_key.hex";

    private static final ConcurrentHashMap<String, String> VIRTUAL_ENTRIES = new ConcurrentHashMap<>();
    private static volatile boolean sInstalled = false;
    private static volatile File sVirtualKeyStoreDir = null;
    private static volatile KeyPair sManualRsaPair = null;
    private static volatile SecretKey sManualAesKey = null;

    private VirtualKeyStoreHook() {
    }

    // केवल टारगेट VSK पैकेज पर ही ट्रिगर होगा, अन्य ऐप्स पर नहीं
    public static boolean isTargetPackage() {
        String pkg = BActivityThread.getAppPackageName();
        return TARGET_PKG.equals(pkg);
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

    public static synchronized KeyPair getOrCreateManualRsaKeyPair(Context context) {
        if (sManualRsaPair != null) {
            return sManualRsaPair;
        }
        File dir = getVirtualKeyStoreDir(context);
        File pubFile = new File(dir, RSA_PUB_FILE);
        File privFile = new File(dir, RSA_PRIV_FILE);
        try {
            if (pubFile.exists() && privFile.exists() && pubFile.length() > 0 && privFile.length() > 0) {
                byte[] pubBytes = Base64.decode(readTextFile(pubFile).trim(), Base64.NO_WRAP);
                byte[] privBytes = Base64.decode(readTextFile(privFile).trim(), Base64.NO_WRAP);
                KeyFactory kf = KeyFactory.getInstance("RSA");
                PublicKey pub = kf.generatePublic(new X509EncodedKeySpec(pubBytes));
                PrivateKey priv = kf.generatePrivate(new PKCS8EncodedKeySpec(privBytes));
                sManualRsaPair = new KeyPair(pub, priv);
                return sManualRsaPair;
            }

            KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
            kpg.initialize(2048, new SecureRandom());
            KeyPair pair = kpg.generateKeyPair();

            String pubB64 = Base64.encodeToString(pair.getPublic().getEncoded(), Base64.NO_WRAP);
            String privB64 = Base64.encodeToString(pair.getPrivate().getEncoded(), Base64.NO_WRAP);
            writeTextFile(pubFile, pubB64);
            writeTextFile(privFile, privB64);

            sManualRsaPair = pair;
            recordAndPersistValue("manual_rsa_2048", toHex(pair.getPublic().getEncoded()), pubB64, "2048-bit RSA KeyPair");
            return sManualRsaPair;
        } catch (Throwable t) {
            Slog.e(TAG, "RSA KeyPair init error: " + t.getMessage());
            return null;
        }
    }

    public static synchronized SecretKey getOrCreatePersistentAesKey(Context context, int keyBits) {
        if (sManualAesKey != null) {
            return sManualAesKey;
        }
        File dir = getVirtualKeyStoreDir(context);
        File aesFile = new File(dir, AES_PERSIST_FILE);
        int lenBytes = (keyBits == 256) ? 32 : 16;
        try {
            if (aesFile.exists() && aesFile.length() > 0) {
                String savedHex = readTextFile(aesFile).trim();
                byte[] raw = hexToBytes(savedHex);
                if (raw != null && (raw.length == 16 || raw.length == 32)) {
                    sManualAesKey = new SecretKeySpec(raw, "AES");
                    return sManualAesKey;
                }
            }

            byte[] keyBytes = new byte[lenBytes];
            new SecureRandom().nextBytes(keyBytes);
            String hex = toHex(keyBytes);
            String b64 = Base64.encodeToString(keyBytes, Base64.NO_WRAP);
            writeTextFile(aesFile, hex);

            sManualAesKey = new SecretKeySpec(keyBytes, "AES");
            recordAndPersistValue("manual_aes_key", hex, b64, "AES-" + (lenBytes * 8));
            AesKeyCaptureHook.captureCandidateBytes("ManualVirtualKeyStore", keyBytes);
            return sManualAesKey;
        } catch (Throwable t) {
            Slog.e(TAG, "AES Key init error: " + t.getMessage());
            return null;
        }
    }

    public static String decryptAesBase64(Context context, String base64Payload) {
        try {
            SecretKey key = getOrCreatePersistentAesKey(context, 256);
            if (key == null || base64Payload == null || base64Payload.trim().isEmpty()) {
                return "[!] AES Key या इनपुट डेटा खाली है";
            }
            byte[] all = Base64.decode(base64Payload.trim(), Base64.DEFAULT);
            if (all.length <= 16) {
                return "[!] डेटा 16 बाइट (IV) से छोटा है";
            }
            byte[] iv = Arrays.copyOfRange(all, 0, 16);
            byte[] cipherBytes = Arrays.copyOfRange(all, 16, all.length);
            Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
            cipher.init(Cipher.DECRYPT_MODE, key, new IvParameterSpec(iv));
            return new String(cipher.doFinal(cipherBytes), StandardCharsets.UTF_8);
        } catch (Throwable t) {
            return "[!] Decrypt Failed: " + t.getMessage();
        }
    }

    public static String getKeySummaryForUi(Context context) {
        KeyPair rsa = getOrCreateManualRsaKeyPair(context);
        SecretKey aes = getOrCreatePersistentAesKey(context, 256);
        StringBuilder sb = new StringBuilder();
        sb.append("Target Package: ").append(TARGET_PKG).append("\n");
        sb.append("Store Dir: ").append(getVirtualKeyStoreDir(context).getAbsolutePath()).append("\n\n");

        if (aes != null && aes.getEncoded() != null) {
            byte[] raw = aes.getEncoded();
            sb.append("=== Decrypted / Active AES Key ===\n");
            sb.append("Hex: ").append(toHex(raw)).append("\n");
            sb.append("Base64: ").append(Base64.encodeToString(raw, Base64.NO_WRAP)).append("\n\n");
        }

        if (rsa != null) {
            sb.append("=== Manual 2048-bit RSA Key ===\n");
            sb.append("Public (Base64):\n")
              .append(Base64.encodeToString(rsa.getPublic().getEncoded(), Base64.NO_WRAP))
              .append("\n\n");
            sb.append("Private (Base64):\n")
              .append(Base64.encodeToString(rsa.getPrivate().getEncoded(), Base64.NO_WRAP))
              .append("\n");
        }
        return sb.toString();
    }

    public static String toHex(byte[] bytes) {
        if (bytes == null) return "";
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(String.format(Locale.US, "%02x", b & 0xff));
        }
        return sb.toString();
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
            writeTextFile(txtFile, allTxt.toString());

            JSONObject jsonRoot = new JSONObject();
            for (Map.Entry<String, String> entry : VIRTUAL_ENTRIES.entrySet()) {
                jsonRoot.put(entry.getKey(), entry.getValue());
            }
            File jsonFile = new File(dir, VK_JSON_FILE);
            writeTextFile(jsonFile, jsonRoot.toString(2));
        } catch (Throwable t) {
            Slog.w(TAG, "Failed persisting virtual keystore value: " + t.getMessage());
        }
    }

    public static SecretKey getOrCreateVirtualAesKey(String alias, int keyBits) {
        return getOrCreatePersistentAesKey(BlackBoxCore.getContext(), keyBits);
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

    private static void writeTextFile(File file, String content) throws Exception {
        try (OutputStream out = new FileOutputStream(file, false)) {
            out.write(content.getBytes(StandardCharsets.UTF_8));
            out.flush();
        }
    }

    private static String readTextFile(File file) throws Exception {
        try (FileInputStream fis = new FileInputStream(file)) {
            byte[] buf = new byte[(int) file.length()];
            int read = fis.read(buf);
            return new String(buf, 0, Math.max(read, 0), StandardCharsets.UTF_8);
        }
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
        String hex = encoded != null ? toHex(encoded) : "non_exportable_or_null";
        String b64 = encoded != null ? Base64.encodeToString(encoded, Base64.NO_WRAP) : "";
        String algo = key != null ? key.getAlgorithm() : "null";
        recordAndPersistValue(source + ":" + (alias != null ? alias : "key"), hex, b64, "algo=" + algo);
        if (encoded != null) {
            AesKeyCaptureHook.captureCandidateBytes(source, encoded);
        }
    }

    public static void onBytesProcessed(String source, byte[] data) {
        if (!isTargetPackage() || data == null || data.length == 0) return;
        String hex = toHex(data);
        String b64 = Base64.encodeToString(data, Base64.NO_WRAP);
        recordAndPersistValue(source + ":len=" + data.length, hex, b64, "bytes");
        AesKeyCaptureHook.captureCandidateBytes(source, data);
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
        getOrCreateManualRsaKeyPair(context);
        getOrCreatePersistentAesKey(context, 256);
        recordAndPersistValue("virtual_keystore_init", "", "", "dir=" + dir.getAbsolutePath());
        Slog.d(TAG, "VirtualKeyStoreHook installed at " + dir.getAbsolutePath());
    }
}