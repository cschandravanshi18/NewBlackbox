package top.niunaijun.blackbox.fake.hook;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.utils.Slog;

public class FlutterSecureStorageHook {
    public static final String TAG = "FlutterSecureHook";
    public static final String TARGET_PKG = "com.vsk_teacher_attendance";
    private static final Pattern UUID_V4_PATTERN = Pattern.compile(
            "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$"
    );
    private static final Pattern ANY_UUID_PATTERN = Pattern.compile(
            "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}"
    );

    private static volatile String cachedUuid = null;
    private static volatile long lastLoadTime = 0;

    public static boolean isTargetPackage() {
        String pkg = BActivityThread.getAppPackageName();
        return pkg != null && TARGET_PKG.equals(pkg);
    }

    public static String getCustomUuid() {
        if (!isTargetPackage()) {
            return null;
        }
        long now = System.currentTimeMillis();
        if (cachedUuid != null && (now - lastLoadTime) < 2000) {
            return cachedUuid;
        }
        lastLoadTime = now;

        File[] files = new File[]{
                new File("/data/user/0/top.niunaijun.blackbox/files/custom_device_uuid.txt"),
                new File("/data/data/top.niunaijun.blackbox/files/custom_device_uuid.txt"),
                new File("/storage/emulated/0/Download/BlackBoxShare/custom_device_uuid.txt")
        };
        for (File f : files) {
            if (f != null && f.exists() && f.isFile() && f.canRead()) {
                try (BufferedReader br = new BufferedReader(new FileReader(f))) {
                    String line = br.readLine();
                    if (line != null) {
                        line = line.trim();
                        if (line.length() == 36 && UUID_V4_PATTERN.matcher(line).matches()) {
                            cachedUuid = line;
                            byte[] rawUuid = line.getBytes(StandardCharsets.UTF_8);
                            VirtualKeyStoreHook.recordAndPersistValue(
                                    "custom_device_uuid",
                                    VirtualKeyStoreHook.toHex(rawUuid),
                                    Base64.encodeToString(rawUuid, Base64.NO_WRAP),
                                    "source=" + f.getAbsolutePath()
                            );
                            return cachedUuid;
                        }
                    }
                } catch (Throwable ignored) {
                }
            }
        }
        return null;
    }

    public static byte[] replaceUuidBytesIfNeeded(byte[] input) {
        if (!isTargetPackage() || input == null || input.length != 36) {
            return input;
        }
        String customUuid = getCustomUuid();
        if (customUuid == null) {
            return input;
        }
        try {
            String str = new String(input, StandardCharsets.UTF_8);
            if (UUID_V4_PATTERN.matcher(str).matches() && !str.equalsIgnoreCase(customUuid)) {
                return customUuid.getBytes(StandardCharsets.UTF_8);
            }
        } catch (Throwable ignored) {
        }
        return input;
    }

    public static byte[] replaceUuidInDecryptedBytes(byte[] decrypted) {
        if (!isTargetPackage() || decrypted == null || decrypted.length < 36) {
            return decrypted;
        }
        if (decrypted.length == 36) {
            return replaceUuidBytesIfNeeded(decrypted);
        }
        String customUuid = getCustomUuid();
        if (customUuid == null || customUuid.length() != 36) {
            return decrypted;
        }
        try {
            String text = new String(decrypted, StandardCharsets.UTF_8);
            Matcher matcher = ANY_UUID_PATTERN.matcher(text);
            if (matcher.find()) {
                String replaced = matcher.replaceAll(customUuid);
                byte[] out = replaced.getBytes(StandardCharsets.UTF_8);
                if (out.length == decrypted.length) {
                    return out;
                }
            }
        } catch (Throwable ignored) {
        }
        return decrypted;
    }

    public static UUID interceptRandomUuid(UUID original) {
        if (!isTargetPackage()) {
            return original;
        }
        String customUuid = getCustomUuid();
        if (customUuid != null) {
            try {
                return UUID.fromString(customUuid);
            } catch (Throwable ignored) {
            }
        }
        return original;
    }

    // अन्य ऐप्स को ClassCastException ($Proxy cannot be cast to SharedPreferencesImpl) से बचाने के लिए सीधा base लौटाएं
    public static SharedPreferences wrapSharedPreferences(final SharedPreferences base) {
        return base;
    }

    public static void hookContextSharedPrefs(Context context) {
        // Android 16 ContextImpl.SharedPrefsCache में Proxy इंजेक्शन बंद रखा गया है ताकि सभी ऐप्स स्थिर चलें
    }
}