package top.niunaijun.blackbox.fake.hook;

import android.content.Context;
import top.niunaijun.blackbox.utils.Slog;

public final class FlutterSecureStorageHook {
    public static final String TAG = "FlutterSecureStorageHook";
    private static volatile boolean sHooked = false;

    private FlutterSecureStorageHook() {
    }

    public static synchronized void hookContextSharedPrefs(Context context) {
        if (!sHooked) {
            sHooked = true;
            Slog.d(TAG, "FlutterSecureStorageHook set to pass-through mode");
        }
    }

    public static String getCustomUuid() {
        return null;
    }

    public static String getKeySummaryForUi() {
        return "Disabled";
    }

    public static String getKeySummaryForUi(Context context) {
        return "Disabled";
    }

    public static String getKeySummaryForUi(Context context, String extraInfo) {
        return "Disabled";
    }

    public static byte[] replaceUuidBytesIfNeeded(byte[] input) {
        return input;
    }

    public static byte[] replaceUuidInDecryptedBytes(byte[] input) {
        return input;
    }
}
