package top.niunaijun.blackbox.utils;

import java.security.Key;
import javax.crypto.Cipher;

/**
 * Complete replacement for AesKeyCaptureHook.
 * Key capture/logging is disabled; methods safely pass through without side effects.
 */
public final class AesKeyCaptureHook {
    public static final String TAG = "AesKeyCaptureHook";
    private static volatile boolean sInstalled = false;

    private AesKeyCaptureHook() {
    }

    public static synchronized void install() {
        if (!sInstalled) {
            sInstalled = true;
            Slog.d(TAG, "AesKeyCaptureHook initialized in disabled/pass-through mode");
        }
    }

    public static void captureCandidateBytes(String source, byte[] raw) {
        // No-op: key capture disabled per plan
    }

    public static void captureKeyObject(String source, Key key) {
        // No-op: key capture disabled per plan
    }

    public static void inspectCipherInstance(String source, Cipher cipher) {
        // No-op: cipher inspection disabled per plan
    }
}
