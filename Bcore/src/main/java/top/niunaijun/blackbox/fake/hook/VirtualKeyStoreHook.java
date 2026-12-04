package top.niunaijun.blackbox.fake.hook;

import android.content.Context;
import android.util.Base64;
import android.util.Log;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.Key;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.KeyStoreSpi;
import java.security.PrivateKey;
import java.security.Provider;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Security;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.RSAKeyGenParameterSpec;
import java.security.spec.X509EncodedKeySpec;
import java.text.SimpleDateFormat;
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

    public static final int RSA_KEY_BITS = 2048;
    public static final BigInteger RSA_PUBLIC_EXPONENT = BigInteger.valueOf(65537L);
    public static final String RSA_TRANSFORMATION = "RSA/ECB/PKCS1Padding";

    public static final int AES_128_BITS = 128;
    public static final int AES_128_BYTES = 16;
    public static final int IV_SIZE_BYTES = 16;
    public static final String AES_TRANSFORMATION = "AES/CBC/PKCS5Padding";
    public static final String DEFAULT_AES_128_HEX = "5f65bc40a7b5f1f5ab8be3155c4d3f64";

    private static final String VK_DIR_NAME = "virtual_keystore";
    private static final String VK_LOG_FILE = "virtual_keystore_values.txt";
    private static final String VK_JSON_FILE = "virtual_keystore_store.json";
    private static final String RSA_PUB_FILE = "custom_rsa_2048_public.b64";
    private static final String RSA_PRIV_PKCS8_FILE = "custom_rsa_2048_pkcs8.der";
    private static final String AES_128_HEX_FILE = "custom_aes_128.hex";

    private static final ConcurrentHashMap<String, String> VIRTUAL_ENTRIES = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, byte[]> VIRTUAL_RAW_KEYS = new ConcurrentHashMap<>();
    private static volatile boolean sInstalled = false;
    private static volatile File sVirtualKeyStoreDir = null;
    private static volatile KeyPair sCustomRsa2048KeyPair = null;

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

    public static byte[] hexToBytes(String hex) {
        if (hex == null) return null;
        String clean = hex.trim().replaceAll("\\s+", "");
        if (clean.length() % 2 != 0 || clean.isEmpty()) {
            return null;
        }
        int len = clean.length() / 2;
        byte[] out = new byte[len];
        for (int i = 0; i < len; i++) {
            int hi = Character.digit(clean.charAt(i * 2), 16);
            int lo = Character.digit(clean.charAt(i * 2 + 1), 16);
            if (hi < 0 || lo < 0) return null;
            out[i] = (byte) ((hi << 4) + lo);
        }
        return out;
    }

    public static byte[] parseKeyBytes(String hexOrB64Key) {
        if (hexOrB64Key == null) return null;
        String trimmed = hexOrB64Key.trim();
        if (trimmed.isEmpty()) return null;

        byte[] hexBytes = hexToBytes(trimmed);
        if (hexBytes != null && (hexBytes.length == 16 || hexBytes.length == 32)) {
            return hexBytes;
        }
        try {
            byte[] b64Bytes = Base64.decode(trimmed, Base64.DEFAULT);
            if (b64Bytes != null && (b64Bytes.length == 16 || b64Bytes.length == 32)) {
                return b64Bytes;
            }
        } catch (Throwable ignored) {
        }
        byte[] utf8Bytes = trimmed.getBytes(StandardCharsets.UTF_8);
        if (utf8Bytes.length == 16 || utf8Bytes.length == 32) {
            return utf8Bytes;
        }
        return null;
    }

    public static synchronized KeyPair getOrCreateCustomRsa2048KeyPair() {
        if (sCustomRsa2048KeyPair != null) {
            return sCustomRsa2048KeyPair;
        }
        File dir = getVirtualKeyStoreDir(BlackBoxCore.getContext());
        File privFile = new File(dir, RSA_PRIV_PKCS8_FILE);
        File pubFile = new File(dir, RSA_PUB_FILE);

        try {
            KeyFactory kf = KeyFactory.getInstance("RSA");
            if (privFile.exists() && pubFile.exists() && privFile.length() > 0 && pubFile.length() > 0) {
                byte[] privDer = readAllBytes(privFile);
                String pubB64 = new String(readAllBytes(pubFile), StandardCharsets.UTF_8).trim();
                byte[] pubDer = Base64.decode(pubB64, Base64.DEFAULT);

                PrivateKey privKey = kf.generatePrivate(new PKCS8EncodedKeySpec(privDer));
                PublicKey pubKey = kf.generatePublic(new X509EncodedKeySpec(pubDer));
                sCustomRsa2048KeyPair = new KeyPair(pubKey, privKey);
                recordAndPersistValue(
                        "custom_rsa_2048_pkcs8",
                        toHex(privDer),
                        Base64.encodeToString(privDer, Base64.NO_WRAP),
                        "2048-bit PKCS#8 DER (e=65537, RSA/ECB/PKCS1Padding)"
                );
                return sCustomRsa2048KeyPair;
            }

            KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
            kpg.initialize(new RSAKeyGenParameterSpec(RSA_KEY_BITS, RSA_PUBLIC_EXPONENT), new SecureRandom());
            KeyPair kp = kpg.generateKeyPair();
            byte[] pkcs8Der = kp.getPrivate().getEncoded();
            byte[] x509Der = kp.getPublic().getEncoded();
            String pubB64 = Base64.encodeToString(x509Der, Base64.NO_WRAP);

            writeAllBytes(privFile, pkcs8Der);
            writeAllBytes(pubFile, pubB64.getBytes(StandardCharsets.UTF_8));

            sCustomRsa2048KeyPair = kp;
            recordAndPersistValue(
                    "custom_rsa_2048_pkcs8",
                    toHex(pkcs8Der),
                    Base64.encodeToString(pkcs8Der, Base64.NO_WRAP),
                    "Generated 2048-bit PKCS#8 DER (e=65537, RSA/ECB/PKCS1Padding)"
            );
            recordAndPersistValue(
                    "custom_rsa_2048_public",
                    toHex(x509Der),
                    pubB64,
                    "X.509 Public Key (e=65537)"
            );
            return sCustomRsa2048KeyPair;
        } catch (Throwable t) {
            Slog.w(TAG, "Failed creating/loading RSA-2048 keypair: " + t.getMessage());
            return null;
        }
    }

    public static byte[] wrapAesKeyWithCustomRsa(byte[] aesKeyBytes) throws Exception {
        KeyPair kp = getOrCreateCustomRsa2048KeyPair();
        if (kp == null || aesKeyBytes == null) {
            throw new IllegalStateException("Custom RSA-2048 keypair or AES key bytes unavailable");
        }
        Cipher cipher = Cipher.getInstance(RSA_TRANSFORMATION);
        cipher.init(Cipher.ENCRYPT_MODE, kp.getPublic());
        return cipher.doFinal(aesKeyBytes);
    }

    public static byte[] unwrapAesKeyWithCustomRsa(byte[] wrappedBlob) throws Exception {
        KeyPair kp = getOrCreateCustomRsa2048KeyPair();
        if (kp == null || wrappedBlob == null) {
            throw new IllegalStateException("Custom RSA-2048 keypair or wrapped blob unavailable");
        }
        Cipher cipher = Cipher.getInstance(RSA_TRANSFORMATION);
        cipher.init(Cipher.DECRYPT_MODE, kp.getPrivate());
        return cipher.doFinal(wrappedBlob);
    }

    public static byte[] encryptAes128CbcWithIv(byte[] plainBytes, byte[] aes128Key) throws Exception {
        if (aes128Key == null || aes128Key.length != AES_128_BYTES) {
            throw new IllegalArgumentException("AES-128 key must be exactly 16 bytes");
        }
        byte[] iv = new byte[IV_SIZE_BYTES];
        new SecureRandom().nextBytes(iv);

        Cipher cipher = Cipher.getInstance(AES_TRANSFORMATION);
        cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(aes128Key, "AES"), new IvParameterSpec(iv));
        byte[] encrypted = cipher.doFinal(plainBytes);

        byte[] combined = new byte[IV_SIZE_BYTES + encrypted.length];
        System.arraycopy(iv, 0, combined, 0, IV_SIZE_BYTES);
        System.arraycopy(encrypted, 0, combined, IV_SIZE_BYTES, encrypted.length);
        return combined;
    }

    public static byte[] decryptAes128CbcWithIv(byte[] ivPlusCiphertext, byte[] aes128Key) throws Exception {
        if (aes128Key == null || aes128Key.length != AES_128_BYTES) {
            throw new IllegalArgumentException("AES-128 key must be exactly 16 bytes");
        }
        if (ivPlusCiphertext == null || ivPlusCiphertext.length <= IV_SIZE_BYTES) {
            throw new IllegalArgumentException("Payload must include 16-byte IV prefix and ciphertext");
        }
        byte[] iv = new byte[IV_SIZE_BYTES];
        byte[] cipherBytes = new byte[ivPlusCiphertext.length - IV_SIZE_BYTES];
        System.arraycopy(ivPlusCiphertext, 0, iv, 0, IV_SIZE_BYTES);
        System.arraycopy(ivPlusCiphertext, IV_SIZE_BYTES, cipherBytes, 0, cipherBytes.length);

        Cipher cipher = Cipher.getInstance(AES_TRANSFORMATION);
        cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(aes128Key, "AES"), new IvParameterSpec(iv));
        return cipher.doFinal(cipherBytes);
    }

    public static String decryptAesBase64(String base64Payload) {
        return decryptAesBase64(base64Payload, (byte[]) null);
    }

    public static String decryptAesBase64(String base64Payload, byte[] aesKey) {
        if (base64Payload == null || base64Payload.trim().isEmpty()) {
            return null;
        }
        try {
            byte[] key = aesKey;
            if (key == null || key.length != AES_128_BYTES) {
                key = getOrCreateVirtualAes128Key("vsk_aes_128").getEncoded();
            }
            byte[] raw = Base64.decode(base64Payload.trim(), Base64.DEFAULT);
            byte[] plain = decryptAes128CbcWithIv(raw, key);
            return new String(plain, StandardCharsets.UTF_8);
        } catch (Throwable t) {
            Slog.w(TAG, "decryptAesBase64(byte[]) failed: " + t.getMessage());
            return null;
        }
    }

    public static String decryptAesBase64(String base64Payload, String hexOrB64Key) {
        byte[] parsed = parseKeyBytes(hexOrB64Key);
        return decryptAesBase64(base64Payload, parsed);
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
            writeAllBytes(txtFile, allTxt.toString().getBytes(StandardCharsets.UTF_8));

            JSONObject jsonRoot = new JSONObject();
            for (Map.Entry<String, String> entry : VIRTUAL_ENTRIES.entrySet()) {
                jsonRoot.put(entry.getKey(), entry.getValue());
            }
            File jsonFile = new File(dir, VK_JSON_FILE);
            writeAllBytes(jsonFile, jsonRoot.toString(2).getBytes(StandardCharsets.UTF_8));
        } catch (Throwable t) {
            Slog.w(TAG, "Failed persisting virtual keystore value to explorer file: " + t.getMessage());
        }
    }

    public static synchronized SecretKey getOrCreateVirtualAes128Key(String alias) {
        String safeAlias = (alias == null || alias.trim().isEmpty()) ? "default_vk_aes128" : alias.trim();

        byte[] keyBytes = VIRTUAL_RAW_KEYS.get(safeAlias);
        if (keyBytes == null || keyBytes.length != AES_128_BYTES) {
            File hexFile = new File(getVirtualKeyStoreDir(BlackBoxCore.getContext()), AES_128_HEX_FILE);
            if (hexFile.exists() && hexFile.length() > 0) {
                try {
                    String savedHex = new String(readAllBytes(hexFile), StandardCharsets.UTF_8).trim();
                    byte[] fromDisk = hexToBytes(savedHex);
                    if (fromDisk != null && fromDisk.length == AES_128_BYTES) {
                        keyBytes = fromDisk;
                    }
                } catch (Throwable ignored) {
                }
            }
        }

        if (keyBytes == null || keyBytes.length != AES_128_BYTES) {
            keyBytes = hexToBytes(DEFAULT_AES_128_HEX);
        }

        if (keyBytes == null || keyBytes.length != AES_128_BYTES) {
            keyBytes = new byte[AES_128_BYTES];
            new SecureRandom().nextBytes(keyBytes);
        }

        try {
            File hexFile = new File(getVirtualKeyStoreDir(BlackBoxCore.getContext()), AES_128_HEX_FILE);
            writeAllBytes(hexFile, toHex(keyBytes).getBytes(StandardCharsets.UTF_8));
        } catch (Throwable ignored) {
        }

        VIRTUAL_RAW_KEYS.put(safeAlias, keyBytes);
        String hex = toHex(keyBytes);
        String b64 = Base64.encodeToString(keyBytes, Base64.NO_WRAP);
        recordAndPersistValue("vk_aes128:" + safeAlias, hex, b64, "VirtualKeyStore AES-128 (16 bytes, CBC/PKCS5Padding, IV=16B)");
        AesKeyCaptureHook.captureCandidateBytes("VirtualKeyStore:" + safeAlias, keyBytes);
        return new SecretKeySpec(keyBytes, "AES");
    }

    public static String getKeySummaryForUi() {
        return getKeySummaryForUi((Context) null, null);
    }

    public static String getKeySummaryForUi(Context context) {
        return getKeySummaryForUi(context, null);
    }

    public static String getKeySummaryForUi(Object ignoredArg) {
        if (ignoredArg instanceof Context) {
            return getKeySummaryForUi((Context) ignoredArg, null);
        }
        return getKeySummaryForUi((Context) null, ignoredArg != null ? String.valueOf(ignoredArg) : null);
    }

    public static String getKeySummaryForUi(Context context, String extraInfo) {
        Context ctx = context != null ? context : BlackBoxCore.getContext();
        install(ctx);
        SecretKey aesKey = getOrCreateVirtualAes128Key("vsk_aes_128");
        byte[] aesBytes = aesKey != null && aesKey.getEncoded() != null
                ? aesKey.getEncoded()
                : hexToBytes(DEFAULT_AES_128_HEX);
        String aesHex = aesBytes != null ? toHex(aesBytes) : DEFAULT_AES_128_HEX;
        String aesB64 = aesBytes != null ? Base64.encodeToString(aesBytes, Base64.NO_WRAP) : "";

        KeyPair kp = getOrCreateCustomRsa2048KeyPair();
        String pubB64 = kp != null && kp.getPublic() != null && kp.getPublic().getEncoded() != null
                ? Base64.encodeToString(kp.getPublic().getEncoded(), Base64.NO_WRAP)
                : "";
        String privPkcs8B64 = kp != null && kp.getPrivate() != null && kp.getPrivate().getEncoded() != null
                ? Base64.encodeToString(kp.getPrivate().getEncoded(), Base64.NO_WRAP)
                : "";

        StringBuilder sb = new StringBuilder();
        sb.append("Target Package: ").append(TARGET_PKG).append("\n");
        sb.append("Store Dir: ").append(getVirtualKeyStoreDir(ctx).getAbsolutePath()).append("\n");
        if (extraInfo != null && !extraInfo.trim().isEmpty()) {
            sb.append("Extra Info: ").append(extraInfo.trim()).append("\n");
        }
        sb.append("\n=== Active AES-128 Key (CBC/PKCS5Padding, IV=16B) ===\n");
        sb.append("Hex (32 chars): ").append(aesHex).append("\n");
        sb.append("Base64: ").append(aesB64).append("\n\n");
        sb.append("=== Custom RSA-2048 Key (e=65537, RSA/ECB/PKCS1Padding) ===\n");
        sb.append("Public (X.509 Base64):\n").append(pubB64).append("\n\n");
        sb.append("Private (PKCS#8 DER Base64):\n").append(privPkcs8B64);
        return sb.toString();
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
                    "algo=" + (key != null ? key.getAlgorithm() : "null") + "; bytes=" + encoded.length);
            AesKeyCaptureHook.captureCandidateBytes(source, encoded);
        } else {
            SecretKey vkAes = getOrCreateVirtualAes128Key(safeAlias);
            byte[] vkBytes = vkAes.getEncoded();
            recordAndPersistValue(source + ":" + safeAlias,
                    toHex(vkBytes),
                    Base64.encodeToString(vkBytes, Base64.NO_WRAP),
                    "on_demand_virtual_aes128 (16 bytes); origAlgo=" + (key != null ? key.getAlgorithm() : "null"));
        }
    }

    public static void onBytesProcessed(String source, byte[] data) {
        if (!isTargetPackage() || data == null || data.length == 0) return;
        String hex = toHex(data);
        String b64 = Base64.encodeToString(data, Base64.NO_WRAP);
        String asciiPreview = previewAscii(data);
        recordAndPersistValue(source + ":len=" + data.length, hex, b64, "ascii=" + asciiPreview);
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

    private static void inspectKeyStoreEnvironment() {
        try {
            Provider[] providers = Security.getProviders();
            if (providers != null) {
                for (Provider p : providers) {
                    if (p != null && "AndroidKeyStore".equalsIgnoreCase(p.getName())) {
                        recordAndPersistValue("keystore_provider_found", "", "",
                                "provider=" + p.getName() + " v=" + p.getVersion());
                    }
                }
            }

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
        } catch (Throwable t) {
            recordAndPersistValue("vk_intercept_error", "", "", t.getMessage());
        }
    }

    private static byte[] readAllBytes(File file) throws Exception {
        try (FileInputStream fis = new FileInputStream(file)) {
            byte[] buf = new byte[(int) file.length()];
            int off = 0;
            while (off < buf.length) {
                int r = fis.read(buf, off, buf.length - off);
                if (r < 0) break;
                off += r;
            }
            return buf;
        }
    }

    private static void writeAllBytes(File file, byte[] data) throws Exception {
        try (OutputStream out = new FileOutputStream(file, false)) {
            out.write(data);
            out.flush();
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
        inspectKeyStoreEnvironment();
        getOrCreateVirtualAes128Key("vsk_aes_128");
        getOrCreateCustomRsa2048KeyPair();
        Slog.d(TAG, "VirtualKeyStoreHook installed at " + dir.getAbsolutePath());
    }
}