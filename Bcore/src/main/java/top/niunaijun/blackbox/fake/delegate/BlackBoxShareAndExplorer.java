package top.niunaijun.blackbox.fake.delegate;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaScannerConnection;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.system.Os;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.WeakHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;

public final class BlackBoxShareAndExplorer {

    public static final String SHARE_FOLDER_NAME = "BlackBoxShare";
    public static final String DIAGNOSTICS_SUBFOLDER = "Diagnostics";
    private static final WeakHashMap<Activity, Boolean> ATTACHED = new WeakHashMap<>();

    private BlackBoxShareAndExplorer() {
    }

    public static File getMainDeviceShareDir() {
        File downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        return new File(downloads, SHARE_FOLDER_NAME);
    }

    public static File getDiagnosticsShareDir() {
        return new File(getMainDeviceShareDir(), DIAGNOSTICS_SUBFOLDER);
    }

    public static String getHostPackageName(Context context) {
        try {
            String hp = BlackBoxCore.getHostPkg();
            if (hp != null && !hp.trim().isEmpty()) {
                return hp.trim();
            }
        } catch (Throwable ignored) {
        }
        if (context != null && context.getPackageName() != null && !context.getPackageName().isEmpty()) {
            return context.getPackageName();
        }
        return "com.magicbox.app";
    }

    public static File getBlackBoxRootDir(Context context) {
        String hostPkg = getHostPackageName(context);
        File f = new File("/data/user/0/" + hostPkg + "/blackbox");
        if (f.exists() || f.canRead()) {
            return f;
        }
        File alt = new File("/data/data/" + hostPkg + "/blackbox");
        return alt.exists() ? alt : f;
    }

    public static File getClonedUsersRootDir(Context context) {
        return new File(getBlackBoxRootDir(context), "data/user");
    }

    public static File getClonedAppDataDir(Context context, String packageName, int userId) {
        if (packageName == null || packageName.trim().isEmpty()) {
            return null;
        }
        int uid = Math.max(0, userId);
        return new File(getClonedUsersRootDir(context), uid + "/" + packageName.trim());
    }

    public static String copyFileToMainShare(Context context, File srcFile, String customName) {
        try {
            if (srcFile == null || !srcFile.exists() || !srcFile.canRead()) {
                return "ERR: File not readable";
            }
            File shareDir = getMainDeviceShareDir();
            if (!shareDir.exists() && !shareDir.mkdirs()) {
                return "ERR: Cannot create Download/" + SHARE_FOLDER_NAME;
            }
            String outName = (customName != null && !customName.trim().isEmpty())
                    ? customName.trim()
                    : srcFile.getName();
            File dstFile = new File(shareDir, outName);

            try (InputStream in = new FileInputStream(srcFile);
                 OutputStream out = new FileOutputStream(dstFile, false)) {
                byte[] buf = new byte[8192];
                int len;
                while ((len = in.read(buf)) != -1) {
                    out.write(buf, 0, len);
                }
                out.flush();
            }

            if (context != null) {
                MediaScannerConnection.scanFile(
                        context.getApplicationContext(),
                        new String[]{dstFile.getAbsolutePath()},
                        null,
                        null
                );
            }
            return "SHARED_OK: " + dstFile.getAbsolutePath() + " (" + dstFile.length() + "B)";
        } catch (Exception e) {
            return "ERR: " + e.getClass().getSimpleName() + ": " + e.getMessage();
        }
    }

    public static File saveDiagnosticFileToDiagnosticsDir(Context context, File srcFile, String teacherIdHint) {
        if (srcFile == null || !srcFile.exists() || !srcFile.canRead()) {
            return null;
        }
        try {
            File diagDir = getDiagnosticsShareDir();
            if (!diagDir.exists() && !diagDir.mkdirs()) {
                return null;
            }

            String origName = srcFile.getName();
            String ext = "txt";
            int dotIdx = origName.lastIndexOf('.');
            if (dotIdx > 0 && dotIdx < origName.length() - 1) {
                ext = origName.substring(dotIdx + 1).replaceAll("[^a-zA-Z0-9]", "");
                if (ext.isEmpty()) ext = "txt";
            }

            String teacherId = extractTeacherId(teacherIdHint, origName, srcFile);
            String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
            String baseName = "vsk_diagnostic_" + teacherId + "_" + stamp;
            File dstFile = new File(diagDir, baseName + "." + ext);
            int counter = 1;
            while (dstFile.exists()) {
                dstFile = new File(diagDir, baseName + "_" + counter + "." + ext);
                counter++;
            }

            try (InputStream in = new FileInputStream(srcFile);
                 OutputStream out = new FileOutputStream(dstFile, false)) {
                byte[] buf = new byte[8192];
                int len;
                while ((len = in.read(buf)) != -1) {
                    out.write(buf, 0, len);
                }
                out.flush();
            }

            if (context != null) {
                MediaScannerConnection.scanFile(
                        context.getApplicationContext(),
                        new String[]{dstFile.getAbsolutePath()},
                        null,
                        null
                );
            }
            return dstFile.exists() ? dstFile : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static String extractTeacherId(String hint, String fileName, File srcFile) {
        if (hint != null) {
            String clean = hint.replaceAll("[^0-9]", "");
            if (clean.length() >= 6) {
                return clean;
            }
        }
        Pattern p = Pattern.compile("(\\d{8,14})");
        if (fileName != null) {
            Matcher m = p.matcher(fileName);
            if (m.find()) {
                return m.group(1);
            }
        }
        try (InputStream in = new FileInputStream(srcFile)) {
            byte[] buf = new byte[4096];
            int r = in.read(buf);
            if (r > 0) {
                String head = new String(buf, 0, r, StandardCharsets.UTF_8);
                Matcher m2 = Pattern.compile("(?:teacher[_a-zA-Z]*|082\\d{7,9})[^0-9]*(\\d{8,14})").matcher(head);
                if (m2.find()) {
                    return m2.group(1);
                }
                Matcher m3 = Pattern.compile("\\b(082\\d{7,9})\\b").matcher(head);
                if (m3.find()) {
                    return m3.group(1);
                }
            }
        } catch (Throwable ignored) {
        }
        return "unknown";
    }

    private static void ensureWritable(File f) {
        if (f == null) return;
        try {
            f.setReadable(true, false);
            f.setWritable(true, true);
        } catch (Throwable ignored) {
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP && f.exists()) {
            try {
                Os.chmod(f.getAbsolutePath(), 0666);
            } catch (Throwable ignored) {
            }
        }
    }

    public static String writeBytesToFile(Context context, File targetFile, byte[] bytes) {
        try {
            if (targetFile == null) {
                return "ERR: Target file is null";
            }
            File parent = targetFile.getParentFile();
            if (parent != null && !parent.exists() && !parent.mkdirs()) {
                return "ERR: Cannot create parent dir";
            }
            ensureWritable(parent);
            ensureWritable(targetFile);

            try (OutputStream out = new FileOutputStream(targetFile, false)) {
                out.write(bytes);
                out.flush();
            }
            ensureWritable(targetFile);

            if (context != null) {
                MediaScannerConnection.scanFile(
                        context.getApplicationContext(),
                        new String[]{targetFile.getAbsolutePath()},
                        null,
                        null
                );
            }
            return "SAVED_OK: " + targetFile.getAbsolutePath() + " (" + targetFile.length() + "B)";
        } catch (Exception e) {
            return "ERR: " + e.getClass().getSimpleName() + ": " + e.getMessage();
        }
    }

    public static String replaceFileFromMainShare(Context context, File targetFile, File replacementFile) {
        try {
            if (targetFile == null) {
                return "ERR: Target file is null";
            }
            if (replacementFile == null || !replacementFile.exists() || !replacementFile.isFile() || !replacementFile.canRead()) {
                return "ERR: Replacement file not readable in BBShare";
            }
            byte[] data;
            try (InputStream in = new FileInputStream(replacementFile)) {
                data = readAllBytes(in, 16 * 1024 * 1024);
            }
            String res = writeBytesToFile(context, targetFile, data);
            if (res.startsWith("SAVED_OK:")) {
                return "REPLACED_OK: " + targetFile.getName() + " <- " + replacementFile.getName() + " (" + targetFile.length() + "B)";
            }
            return res;
        } catch (Exception e) {
            return "ERR: " + e.getClass().getSimpleName() + ": " + e.getMessage();
        }
    }

    public static String saveJsonDiagnosticToMainShare(Context context, String rawData, String prefix) {
        try {
            String trimmed = rawData == null ? "" : rawData.trim();
            String formattedJson;
            try {
                if (trimmed.startsWith("{") && trimmed.endsWith("}")) {
                    formattedJson = new JSONObject(trimmed).toString(2);
                } else if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
                    formattedJson = new JSONArray(trimmed).toString(2);
                } else {
                    JSONObject obj = new JSONObject();
                    obj.put("timestamp", new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSZ", Locale.US).format(new Date()));
                    obj.put("raw", rawData == null ? "" : rawData);
                    formattedJson = obj.toString(2);
                }
            } catch (Exception ignored) {
                JSONObject obj = new JSONObject();
                obj.put("timestamp", new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSZ", Locale.US).format(new Date()));
                obj.put("raw", rawData == null ? "" : rawData);
                formattedJson = obj.toString(2);
            }

            File diagDir = getDiagnosticsShareDir();
            if (!diagDir.exists() && !diagDir.mkdirs()) {
                return "ERR: Cannot create Download/" + SHARE_FOLDER_NAME + "/" + DIAGNOSTICS_SUBFOLDER;
            }
            String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
            String safePrefix = (prefix == null || prefix.trim().isEmpty()) ? "vsk_diagnostic" : prefix.trim();
            File dstFile = new File(diagDir, safePrefix + "_" + stamp + ".json");

            try (OutputStream out = new FileOutputStream(dstFile, false)) {
                out.write(formattedJson.getBytes(StandardCharsets.UTF_8));
                out.flush();
            }

            if (context != null) {
                MediaScannerConnection.scanFile(
                        context.getApplicationContext(),
                        new String[]{dstFile.getAbsolutePath()},
                        new String[]{"application/json"},
                        null
                );
            }
            return "JSON_SAVED: " + dstFile.getAbsolutePath() + " (" + dstFile.length() + "B)";
        } catch (Exception e) {
            return "ERR: " + e.getClass().getSimpleName() + ": " + e.getMessage();
        }
    }

    public static void attachDefaultExplorer(final Activity activity) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
            return;
        }
        synchronized (ATTACHED) {
            if (Boolean.TRUE.equals(ATTACHED.get(activity))) {
                return;
            }
            ATTACHED.put(activity, true);
        }

        new Handler(Looper.getMainLooper()).post(() -> {
            if (activity.isFinishing() || activity.isDestroyed()) {
                return;
            }
            ViewGroup root = activity.findViewById(android.R.id.content);
            if (!(root instanceof FrameLayout)) {
                return;
            }

            Button btn = new Button(activity);
            btn.setText("BB Share");
            btn.setTextSize(11f);
            btn.setTextColor(Color.WHITE);
            btn.setAllCaps(false);
            btn.setPadding(24, 8, 24, 8);

            GradientDrawable bg = new GradientDrawable();
            bg.setColor(0xCC1E293B);
            bg.setCornerRadius(24f);
            bg.setStroke(2, 0xFF38BDF8);
            btn.setBackground(bg);

            FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
            );
            params.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
            params.setMargins(16, 48, 16, 16);

            btn.setOnClickListener(v -> showRootChooser(activity));
            ((FrameLayout) root).addView(btn, params);
        });
    }

    private static void showRootChooser(final Activity activity) {
        int activeUserId = 0;
        try {
            int u = BActivityThread.getUserId();
            if (u >= 0) activeUserId = u;
        } catch (Throwable ignored) {
        }

        String activePkg = null;
        try {
            activePkg = BActivityThread.getAppPackageName();
        } catch (Throwable ignored) {
        }
        if (activePkg == null || activePkg.isEmpty()) {
            activePkg = activity.getPackageName();
        }

        File currentClonedAppDir = getClonedAppDataDir(activity, activePkg, activeUserId);
        File dataDir = activity.getApplicationInfo().dataDir != null
                ? new File(activity.getApplicationInfo().dataDir)
                : activity.getFilesDir().getParentFile();
        File filesDir = activity.getFilesDir();
        File cacheDir = activity.getCacheDir();
        File sharedPrefsDir = dataDir != null ? new File(dataDir, "shared_prefs") : null;
        File databasesDir = dataDir != null ? new File(dataDir, "databases") : null;
        File clonedUsersRoot = getClonedUsersRootDir(activity);
        File shareDir = getMainDeviceShareDir();
        File diagDir = getDiagnosticsShareDir();

        final List<File> targets = new ArrayList<>();
        final List<String> labels = new ArrayList<>();

        if (currentClonedAppDir != null) {
            addTargetIfPresent(targets, labels, "Cloned App Data (" + activePkg + " u" + activeUserId + ")", currentClonedAppDir);
        }
        addTargetIfPresent(targets, labels, "All Cloned Apps (Users)", clonedUsersRoot);
        addTargetIfPresent(targets, labels, "App Data Root", dataDir);
        addTargetIfPresent(targets, labels, "shared_prefs", sharedPrefsDir);
        addTargetIfPresent(targets, labels, "databases", databasesDir);
        addTargetIfPresent(targets, labels, "files", filesDir);
        addTargetIfPresent(targets, labels, "cache", cacheDir);
        addTargetIfPresent(targets, labels, "Download/" + SHARE_FOLDER_NAME, shareDir);
        addTargetIfPresent(targets, labels, "Download/" + SHARE_FOLDER_NAME + "/" + DIAGNOSTICS_SUBFOLDER, diagDir);

        new AlertDialog.Builder(activity)
                .setTitle("BlackBox Explorer")
                .setItems(labels.toArray(new String[0]), (dialog, which) -> showDirDialog(activity, targets.get(which)))
                .setNegativeButton("Close", null)
                .show();
    }

    private static void addTargetIfPresent(List<File> targets, List<String> labels, String title, File dir) {
        if (dir != null) {
            targets.add(dir);
            String perms = (dir.canRead() ? "r" : "-") + (dir.canWrite() ? "w" : "-");
            labels.add(title + " [" + perms + "] -> " + dir.getAbsolutePath());
        }
    }

    private static void showDirDialog(final Activity activity, final File dir) {
        if (dir == null || !dir.exists()) {
            Toast.makeText(activity, "Dir not found: " + (dir != null ? dir.getAbsolutePath() : "null"), Toast.LENGTH_SHORT).show();
            return;
        }
        File[] rawList = dir.listFiles();
        if (rawList == null) {
            String detail = "Cannot open/list dir (r=" + dir.canRead() + ", w=" + dir.canWrite() + "): " + dir.getAbsolutePath();
            Toast.makeText(activity, detail, Toast.LENGTH_LONG).show();
            return;
        }

        final List<File> entries = new ArrayList<>();
        Collections.addAll(entries, rawList);
        Collections.sort(entries, (a, b) -> {
            if (a.isDirectory() != b.isDirectory()) {
                return a.isDirectory() ? -1 : 1;
            }
            return a.getName().compareToIgnoreCase(b.getName());
        });

        final List<String> names = new ArrayList<>();
        File parent = dir.getParentFile();
        if (parent != null) {
            names.add(".. [Parent]");
        }
        for (File f : entries) {
            String flag = f.isDirectory()
                    ? "[DIR " + (f.canRead() ? "r" : "-") + (f.canWrite() ? "w" : "-") + "]"
                    : "[" + f.length() + "B " + (f.canWrite() ? "w" : "ro") + "]";
            names.add(f.getName() + " " + flag);
        }

        new AlertDialog.Builder(activity)
                .setTitle(dir.getName() + " (" + entries.size() + ")")
                .setItems(names.toArray(new String[0]), (dialog, which) -> {
                    int offset = (parent != null) ? 1 : 0;
                    if (parent != null && which == 0) {
                        showDirDialog(activity, parent);
                        return;
                    }
                    File picked = entries.get(which - offset);
                    if (picked.isDirectory()) {
                        showDirDialog(activity, picked);
                    } else {
                        showFileDialog(activity, picked);
                    }
                })
                .setPositiveButton("New File", (dialog, which) -> showNewFileDialog(activity, dir))
                .setNegativeButton("Back", null)
                .show();
    }

    private static void showNewFileDialog(final Activity activity, final File parentDir) {
        final EditText input = new EditText(activity);
        input.setHint("e.g. notes.txt or config.json");
        input.setPadding(24, 16, 24, 16);

        new AlertDialog.Builder(activity)
                .setTitle("Create File in " + parentDir.getName())
                .setView(input)
                .setPositiveButton("Create & Edit", (d, w) -> {
                    String name = input.getText() != null ? input.getText().toString().trim() : "";
                    if (name.isEmpty()) {
                        Toast.makeText(activity, "File name cannot be empty", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    File created = new File(parentDir, name);
                    if (!created.exists()) {
                        String res = writeBytesToFile(activity, created, new byte[0]);
                        if (!res.startsWith("SAVED_OK:")) {
                            Toast.makeText(activity, res, Toast.LENGTH_LONG).show();
                            return;
                        }
                    }
                    showEditFileDialog(activity, created);
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private static void showFileDialog(final Activity activity, final File file) {
        final String preview = readPreview(file, 8192);

        TextView tv = new TextView(activity);
        tv.setText(preview);
        tv.setTextSize(11f);
        tv.setTypeface(Typeface.MONOSPACE);
        tv.setPadding(24, 16, 24, 16);

        ScrollView scroll = new ScrollView(activity);
        scroll.addView(tv);

        new AlertDialog.Builder(activity)
                .setTitle(file.getName() + " (" + file.length() + "B, w=" + file.canWrite() + ")")
                .setView(scroll)
                .setPositiveButton("Edit", (d, w) -> showEditFileDialog(activity, file))
                .setNeutralButton("Replace", (d, w) -> showReplaceFromBbShareDialog(activity, file))
                .setNegativeButton("Share", (d, w) -> {
                    String res = copyFileToMainShare(activity, file, null);
                    Toast.makeText(activity, res, Toast.LENGTH_LONG).show();
                })
                .show();
    }

    private static void showEditFileDialog(final Activity activity, final File file) {
        String currentContent = readEditableText(file, 262144);

        final EditText editor = new EditText(activity);
        editor.setText(currentContent);
        editor.setTextSize(11f);
        editor.setTypeface(Typeface.MONOSPACE);
        editor.setGravity(Gravity.TOP | Gravity.START);
        editor.setPadding(20, 16, 20, 16);

        ScrollView scroll = new ScrollView(activity);
        scroll.addView(editor);

        new AlertDialog.Builder(activity)
                .setTitle("Edit: " + file.getName() + " (w=" + file.canWrite() + ")")
                .setView(scroll)
                .setPositiveButton("Save", (d, w) -> {
                    String updated = editor.getText().toString();
                    String res = writeBytesToFile(activity, file, updated.getBytes(StandardCharsets.UTF_8));
                    if (res.startsWith("SAVED_OK:")) {
                        Toast.makeText(activity, "SAVED: " + file.length() + "B -> " + file.getName(), Toast.LENGTH_SHORT).show();
                    } else {
                        Toast.makeText(activity, res, Toast.LENGTH_LONG).show();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private static void showReplaceFromBbShareDialog(final Activity activity, final File targetFile) {
        File shareDir = getMainDeviceShareDir();
        File[] files = shareDir.exists() ? shareDir.listFiles() : null;
        final List<File> candidates = new ArrayList<>();
        final List<String> labels = new ArrayList<>();

        if (files != null) {
            for (File f : files) {
                if (f != null && f.isFile()) {
                    candidates.add(f);
                    labels.add(f.getName() + " (" + f.length() + "B)");
                }
            }
        }

        if (candidates.isEmpty()) {
            Toast.makeText(activity, "No files in Download/" + SHARE_FOLDER_NAME, Toast.LENGTH_LONG).show();
            return;
        }

        new AlertDialog.Builder(activity)
                .setTitle("Replace " + targetFile.getName() + " with:")
                .setItems(labels.toArray(new String[0]), (d, which) -> {
                    File chosen = candidates.get(which);
                    String res = replaceFileFromMainShare(activity, targetFile, chosen);
                    Toast.makeText(activity, res, Toast.LENGTH_LONG).show();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private static byte[] readAllBytes(InputStream in, int maxBytes) throws Exception {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int total = 0;
        int len;
        while ((len = in.read(buf)) != -1) {
            int allowed = Math.min(len, Math.max(0, maxBytes - total));
            if (allowed > 0) {
                baos.write(buf, 0, allowed);
                total += allowed;
            }
            if (total >= maxBytes) {
                break;
            }
        }
        return baos.toByteArray();
    }

    private static String readEditableText(File file, int maxBytes) {
        try (InputStream in = new FileInputStream(file)) {
            byte[] raw = readAllBytes(in, maxBytes);
            if (raw.length == 0) {
                return "";
            }
            return new String(raw, StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }

    private static String readPreview(File file, int maxBytes) {
        try (InputStream in = new FileInputStream(file)) {
            byte[] raw = readAllBytes(in, maxBytes);
            if (raw.length == 0) {
                return "<empty>";
            }
            String text = new String(raw, StandardCharsets.UTF_8);
            if (file.length() > raw.length) {
                text += "\n\n... [truncated, total=" + file.length() + "B]";
            }
            return text;
        } catch (Exception e) {
            return "ERR reading file: " + e.getMessage();
        }
    }
}