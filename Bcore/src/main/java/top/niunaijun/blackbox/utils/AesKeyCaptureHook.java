package top.niunaijun.blackbox.utils;

import android.util.Base64;
import android.util.Log;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.security.Key;
import java.security.Provider;
import java.security.Security;

import javax.crypto.Cipher;
import javax.crypto.spec.SecretKeySpec;

import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.fake.hook.VirtualKeyStoreHook;

public class AesKeyCaptureHook {
    private static final String TAG = "AesKeyCapture";
    private static final String TARGET_PKG = "com.vsk_teacher_attendance";
    private static volatile boolean sInstalled = false;
    private static volatile String sLastCapturedHex = null;

    private static boolean isTarget() {
        String pkg = BActivityThread.getAppPackageName();
        return pkg == null || TARGET_PKG.equals(pkg);
    }

    private static String toHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(String.format("%02x", b & 0xff));
        }
        return sb.toString();
    }

    public static void captureCandidateBytes(String source, byte[] raw) {
        if (!isTarget() || raw == null || raw.length == 0) {
            return;
        }

        VirtualKeyStoreHook.onBytesProcessed("AesCandidate:" + source, raw);

        if (raw.length == 24 || raw.length == 44) {
            try {
                String text = new String(raw, StandardCharsets.US_ASCII).trim();
                byte[] decoded = Base64.decode(text, Base64.DEFAULT);
                if (decoded.length == 16 || decoded.length == 32) {
                    emitKey(source + ":b64", decoded);
                    return;
                }
            } catch (Throwable ignored) {
            }
        }

        if (raw.length == 16 || raw.length == 32) {
            emitKey(source, raw);
        }
    }

    public static void captureKeyObject(String source, Key key) {
        if (!isTarget() || key == null) {
            return;
        }
        VirtualKeyStoreHook.onKeyProvided("AesKeyObj:" + source, key.getAlgorithm(), key);
        try {
            if (key instanceof SecretKeySpec) {
                SecretKeySpec spec = (SecretKeySpec) key;
                String algo = spec.getAlgorithm();
                byte[] encoded = spec.getEncoded();
                if (encoded != null && algo != null && algo.toUpperCase().contains("AES")) {
                    captureCandidateBytes(source + ":SecretKeySpec", encoded);
                    return;
                }
            }
            byte[] encoded = key.getEncoded();
            if (encoded != null) {
                captureCandidateBytes(source + ":Key", encoded);
            }
        } catch (Throwable ignored) {
        }
    }

    public static void inspectCipherInstance(String source, Cipher cipher) {
        if (!isTarget() || cipher == null) {
            return;
        }
        try {
            Field[] fields = Cipher.class.getDeclaredFields();
            for (Field f : fields) {
                if (Key.class.isAssignableFrom(f.getType())) {
                    f.setAccessible(true);
                    Object val = f.get(cipher);
                    if (val instanceof Key) {
                        captureKeyObject(source + ":" + f.getName(), (Key) val);
                    }
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static void emitKey(String source, byte[] keyBytes) {
        String hex = toHex(keyBytes);
        String b64 = Base64.encodeToString(keyBytes, Base64.NO_WRAP);
        if (!hex.equals(sLastCapturedHex)) {
            sLastCapturedHex = hex;
            String msg = "[" + source + "] AES-" + (keyBytes.length * 8)
                    + " hex=" + hex + " b64=" + b64;
            Log.i(TAG, msg);
            VirtualKeyStoreHook.recordAndPersistValue(
                    "aes_capture:" + source,
                    hex,
                    b64,
                    "bits=" + (keyBytes.length * 8)
            );
        }
    }

    public static void install() {
        if (sInstalled) {
            return;
        }
        sInstalled = true;

        try {
            Class<?> keySpecClass = Class.forName("javax.crypto.spec.SecretKeySpec");
            Method getAlg = keySpecClass.getMethod("getAlgorithm");
            Method getEnc = keySpecClass.getMethod("getEncoded");
            Class<?> cipherClass = Class.forName("javax.crypto.Cipher");
            Method getProv = cipherClass.getMethod("getProvider");

            Provider[] providers = Security.getProviders();
            if (providers != null) {
                for (Provider p : providers) {
                    if (p != null) {
                        Log.d(TAG, "Provider: " + p.getName());
                    }
                }
            }
            Log.d(TAG, "AesKeyCaptureHook ready (reflection verified: "
                    + getAlg.getName() + ", " + getEnc.getName() + ", " + getProv.getName() + ")");
        } catch (Throwable t) {
            Log.w(TAG, "AesKeyCaptureHook init warning: " + t.getMessage());
        }
    }
}