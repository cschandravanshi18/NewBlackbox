package top.niunaijun.blackbox.utils;

import android.content.Context;
import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;

import top.niunaijun.blackbox.fake.hook.FlutterSecureStorageHook;
import top.niunaijun.blackbox.fake.hook.VirtualKeyStoreHook;

public class CustomUuidHook {
    private static final String TAG = "CustomUuidHook";
    private static final String UUID_FILE_NAME = "custom_device_uuid.txt";
    private static volatile boolean sInstalled = false;
    private static File sHostFilesDir = null;

    public static void install(Context context) {
        if (context != null) {
            sHostFilesDir = context.getFilesDir();
        }
        if (sInstalled) {
            return;
        }
        sInstalled = true;

        AesKeyCaptureHook.install();
        VirtualKeyStoreHook.install(context);

        String customUuid = getSavedCustomUuid();
        if (customUuid != null) {
            Log.d(TAG, "CustomUuidHook loaded custom UUID length=" + customUuid.length());
        } else {
            Log.d(TAG, "CustomUuidHook initialized (no custom UUID file found)");
        }
    }

    public static String getSavedCustomUuid() {
        try {
            File[] candidates = new File[]{
                    sHostFilesDir != null ? new File(sHostFilesDir, UUID_FILE_NAME) : null,
                    new File("/data/user/0/top.niunaijun.blackbox/files", UUID_FILE_NAME),
                    new File("/data/data/top.niunaijun.blackbox/files", UUID_FILE_NAME),
                    new File("/storage/emulated/0/Download/BlackBoxShare", UUID_FILE_NAME)
            };
            for (File file : candidates) {
                if (file != null && file.exists() && file.isFile() && file.canRead()) {
                    try (BufferedReader br = new BufferedReader(new FileReader(file))) {
                        String line = br.readLine();
                        if (line != null) {
                            String trimmed = line.trim();
                            if (trimmed.length() == 36) {
                                return trimmed;
                            }
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    public static byte[] filterCryptoBytes(byte[] data) {
        AesKeyCaptureHook.captureCandidateBytes("filterCryptoBytes", data);
        VirtualKeyStoreHook.onBytesProcessed("filterCryptoBytes", data);
        return FlutterSecureStorageHook.replaceUuidInDecryptedBytes(data);
    }
}