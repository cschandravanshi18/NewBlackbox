package top.niunaijun.blackbox.utils;

import android.annotation.SuppressLint;
import android.content.Context;
import android.os.Process;
import android.provider.Settings;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.nio.charset.StandardCharsets;

import top.niunaijun.blackbox.BlackBoxCore;

/**
 * Complete Host UID & SSAID (ANDROID_ID) provider for BlackBox Settings and all cloned apps.
 * Reads the host device's SSAID and UID, stores the active SSAID persistently,
 * and allows updating or resetting it for all cloned apps.
 */
public final class CustomUuidHook {
    private static final String TAG = "HostSsaidManager";
    private static final String SSAID_FILE_NAME = "active_host_ssaid.txt";
    private static final String HOST_ORIG_SSAID_FILE = "host_original_ssaid.txt";

    private static volatile File sHostFilesDir = null;
    private static volatile String sCachedActiveSsaid = null;
    private static volatile String sCachedHostOrigSsaid = null;

    private CustomUuidHook() {
    }

    @SuppressLint("HardwareIds")
    public static void install(Context context) {
        if (context == null) {
            context = BlackBoxCore.getContext();
        }
        if (context != null) {
            sHostFilesDir = context.getFilesDir();
            try {
                String realHostSsaid = Settings.Secure.getString(
                        context.getContentResolver(),
                        Settings.Secure.ANDROID_ID
                );
                if (isValidSsaid(realHostSsaid)) {
                    String normalized = realHostSsaid.trim().toLowerCase();
                    sCachedHostOrigSsaid = normalized;
                    writeToAllLocations(HOST_ORIG_SSAID_FILE, normalized);
                    if (getActiveSsaid(context) == null) {
                        setActiveSsaid(context, normalized);
                    }
                }
            } catch (Throwable t) {
                Slog.w(TAG, "Unable to read host SSAID during install: " + t.getMessage());
            }
        }
    }

    public static int getHostUid() {
        try {
            int uid = BlackBoxCore.getHostUid();
            return uid > 0 ? uid : Process.myUid();
        } catch (Throwable ignored) {
            return Process.myUid();
        }
    }

    public static boolean isValidSsaid(String value) {
        if (value == null) {
            return false;
        }
        String trimmed = value.trim();
        return trimmed.matches("^[0-9a-fA-F]{16}$");
    }

    @SuppressLint("HardwareIds")
    public static String getHostOriginalSsaid(Context context) {
        if (isValidSsaid(sCachedHostOrigSsaid)) {
            return sCachedHostOrigSsaid;
        }
        String fromFile = readFromLocations(HOST_ORIG_SSAID_FILE, context);
        if (isValidSsaid(fromFile)) {
            sCachedHostOrigSsaid = fromFile.trim().toLowerCase();
            return sCachedHostOrigSsaid;
        }
        Context ctx = (context != null) ? context : BlackBoxCore.getContext();
        if (ctx != null) {
            try {
                String real = Settings.Secure.getString(ctx.getContentResolver(), Settings.Secure.ANDROID_ID);
                if (isValidSsaid(real)) {
                    sCachedHostOrigSsaid = real.trim().toLowerCase();
                    writeToAllLocations(HOST_ORIG_SSAID_FILE, sCachedHostOrigSsaid);
                    return sCachedHostOrigSsaid;
                }
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    public static String getActiveSsaid(Context context) {
        String fromFile = readFromLocations(SSAID_FILE_NAME, context);
        if (isValidSsaid(fromFile)) {
            sCachedActiveSsaid = fromFile.trim().toLowerCase();
            return sCachedActiveSsaid;
        }
        if (isValidSsaid(sCachedActiveSsaid)) {
            return sCachedActiveSsaid;
        }
        return getHostOriginalSsaid(context);
    }

    public static String getSavedCustomUuid() {
        return getActiveSsaid(BlackBoxCore.getContext());
    }

    public static boolean setActiveSsaid(Context context, String newSsaid) {
        if (!isValidSsaid(newSsaid)) {
            return false;
        }
        String normalized = newSsaid.trim().toLowerCase();
        sCachedActiveSsaid = normalized;
        if (context != null && sHostFilesDir == null) {
            sHostFilesDir = context.getFilesDir();
        }
        return writeToAllLocations(SSAID_FILE_NAME, normalized);
    }

    public static String resetToHostSsaid(Context context) {
        String orig = getHostOriginalSsaid(context);
        if (isValidSsaid(orig)) {
            setActiveSsaid(context, orig);
            return orig;
        }
        return null;
    }

    public static byte[] filterCryptoBytes(byte[] data) {
        return data;
    }

    private static File[] getCandidateFiles(String fileName, Context context) {
        File ctxDir = (context != null) ? context.getFilesDir() : sHostFilesDir;
        String hostPkg = "top.niunaijun.blackbox";
        try {
            if (BlackBoxCore.getHostPkg() != null && !BlackBoxCore.getHostPkg().isEmpty()) {
                hostPkg = BlackBoxCore.getHostPkg();
            }
        } catch (Throwable ignored) {
        }
        return new File[]{
                ctxDir != null ? new File(ctxDir, fileName) : null,
                new File("/data/user/0/" + hostPkg + "/files", fileName),
                new File("/data/data/" + hostPkg + "/files", fileName),
                new File("/storage/emulated/0/Download/BlackBoxShare", fileName)
        };
    }

    private static String readFromLocations(String fileName, Context context) {
        for (File f : getCandidateFiles(fileName, context)) {
            if (f != null && f.exists() && f.isFile() && f.canRead()) {
                try (BufferedReader br = new BufferedReader(new FileReader(f))) {
                    String line = br.readLine();
                    if (line != null && isValidSsaid(line.trim())) {
                        return line.trim().toLowerCase();
                    }
                } catch (Throwable ignored) {
                }
            }
        }
        return null;
    }

    private static boolean writeToAllLocations(String fileName, String value) {
        boolean anyWritten = false;
        Context ctx = BlackBoxCore.getContext();
        for (File f : getCandidateFiles(fileName, ctx)) {
            if (f == null) {
                continue;
            }
            try {
                File parent = f.getParentFile();
                if (parent != null && !parent.exists()) {
                    parent.mkdirs();
                }
                try (FileOutputStream fos = new FileOutputStream(f, false)) {
                    fos.write(value.getBytes(StandardCharsets.UTF_8));
                    fos.flush();
                    anyWritten = true;
                }
            } catch (Throwable ignored) {
            }
        }
        return anyWritten;
    }
}
