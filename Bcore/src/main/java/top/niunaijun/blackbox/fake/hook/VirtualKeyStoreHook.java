package top.niunaijun.blackbox.fake.hook;

import android.content.Context;
import top.niunaijun.blackbox.utils.Slog;

/**
 * Complete replacement for VirtualKeyStoreHook.
 * Delegates KeyStore operations directly to standard Android sandbox behavior
 * without custom virtual RSA/AES hooks or payload interception.
 */
public final class VirtualKeyStoreHook {
    public static final String TAG = "VirtualKeyStoreHook";
    private static volatile boolean sInstalled = false;

    private VirtualKeyStoreHook() {
    }

    public static synchronized void install(Context context) {
        if (sInstalled) {
            return;
        }
        sInstalled = true;
        Slog.d(TAG, "VirtualKeyStoreHook installed in standard sandbox mode (context=" +
                (context != null ? context.getPackageName() : "null") + ")");
    }

    public static boolean isInstalled() {
        return sInstalled;
    }
}
