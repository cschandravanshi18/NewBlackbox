package top.niunaijun.blackbox.utils;

import android.os.Build;
import android.util.Log;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

public class NativeUtils {
    public static final String TAG = "VirtualM";

    public static void copyNativeLib(File apk, File nativeLibDir) throws Exception {
        long startTime = System.currentTimeMillis();
        if (apk == null || !apk.exists() || nativeLibDir == null) {
            return;
        }
        if (!nativeLibDir.exists()) {
            nativeLibDir.mkdirs();
        }

        List<String> candidateAbis = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP && Build.SUPPORTED_ABIS != null) {
            candidateAbis.addAll(Arrays.asList(Build.SUPPORTED_ABIS));
        }
        if (Build.CPU_ABI != null && !candidateAbis.contains(Build.CPU_ABI)) {
            candidateAbis.add(0, Build.CPU_ABI);
        }
        if (!candidateAbis.contains("armeabi-v7a")) {
            candidateAbis.add("armeabi-v7a");
        }
        if (!candidateAbis.contains("armeabi")) {
            candidateAbis.add("armeabi");
        }

        List<File> apkFiles = new ArrayList<>();
        apkFiles.add(apk);
        File parentDir = apk.getParentFile();
        if (parentDir != null && parentDir.isDirectory()) {
            File[] siblings = parentDir.listFiles();
            if (siblings != null) {
                for (File f : siblings) {
                    if (f != null && f.isFile() && !f.getAbsolutePath().equals(apk.getAbsolutePath())) {
                        String name = f.getName().toLowerCase();
                        if (name.endsWith(".apk") && (name.contains("arm64") || name.contains("armeabi") || name.startsWith("split_"))) {
                            apkFiles.add(f);
                        }
                    }
                }
            }
        }

        Set<String> copiedLibs = new LinkedHashSet<>();
        try {
            for (String abi : candidateAbis) {
                boolean foundInAnyApk = false;
                for (File archive : apkFiles) {
                    if (archive == null || !archive.exists() || archive.length() == 0) {
                        continue;
                    }
                    try (ZipFile zipfile = new ZipFile(archive.getAbsolutePath())) {
                        if (findAndCopyNativeLib(zipfile, abi, nativeLibDir, copiedLibs)) {
                            foundInAnyApk = true;
                        }
                    } catch (Throwable t) {
                        Log.w(TAG, "Failed reading APK " + archive.getName() + " for ABI " + abi + ": " + t.getMessage());
                    }
                }
                if (foundInAnyApk) {
                    break;
                }
            }
        } finally {
            Log.d(TAG, "Done! +" + (System.currentTimeMillis() - startTime) + "ms, copied=" + copiedLibs.size());
        }
    }

    private static boolean findAndCopyNativeLib(ZipFile zipfile, String cpuArch, File nativeLibDir, Set<String> copiedLibs) throws Exception {
        Log.d(TAG, "Try to copy plugin's cup arch: " + cpuArch);
        boolean findSo = false;
        byte[] buffer = null;
        String libPrefix = "lib/" + cpuArch + "/";
        File abiSubDir = new File(nativeLibDir, cpuArch);

        Enumeration<? extends ZipEntry> entries = zipfile.entries();
        while (entries.hasMoreElements()) {
            ZipEntry entry = entries.nextElement();
            if (entry == null || entry.isDirectory()) {
                continue;
            }
            String entryName = entry.getName();
            if (!entryName.startsWith(libPrefix) || !entryName.endsWith(".so")) {
                continue;
            }

            if (buffer == null) {
                findSo = true;
                Log.d(TAG, "Found plugin's cup arch dir: " + cpuArch);
                if (!abiSubDir.exists()) {
                    abiSubDir.mkdirs();
                }
                buffer = new byte[8192];
            }

            String libName = entryName.substring(entryName.lastIndexOf('/') + 1);
            if (libName.isEmpty()) {
                continue;
            }
            Log.d(TAG, "verify so " + libName);

            File rootLibFile = new File(nativeLibDir, libName);
            File archLibFile = new File(abiSubDir, libName);

            copySingleEntryIfNeeded(zipfile, entry, rootLibFile, buffer);
            copySingleEntryIfNeeded(zipfile, entry, archLibFile, buffer);
            copiedLibs.add(libName);
        }

        if (!findSo) {
            Log.d(TAG, "Fast skip all! (" + cpuArch + ")");
            return false;
        }
        return true;
    }

    private static void copySingleEntryIfNeeded(ZipFile zipfile, ZipEntry entry, File targetFile, byte[] buffer) throws IOException {
        if (targetFile.exists() && targetFile.length() == entry.getSize() && entry.getSize() > 0) {
            targetFile.setReadable(true, false);
            targetFile.setExecutable(true, false);
            Log.d(TAG, targetFile.getName() + " skip copy");
            return;
        }
        Log.d(TAG, "copy so " + entry.getName() + " -> " + targetFile.getAbsolutePath());
        try (InputStream in = zipfile.getInputStream(entry);
             OutputStream out = new FileOutputStream(targetFile, false)) {
            copySo(buffer, in, out);
        }
        targetFile.setReadable(true, false);
        targetFile.setExecutable(true, false);
    }

    private static void copySo(byte[] buffer, InputStream input, OutputStream output) throws IOException {
        BufferedInputStream bufferedInput = new BufferedInputStream(input);
        BufferedOutputStream bufferedOutput = new BufferedOutputStream(output);
        int count;
        while ((count = bufferedInput.read(buffer)) > 0) {
            bufferedOutput.write(buffer, 0, count);
        }
        bufferedOutput.flush();
        bufferedOutput.close();
        output.close();
        bufferedInput.close();
        input.close();
    }
}
