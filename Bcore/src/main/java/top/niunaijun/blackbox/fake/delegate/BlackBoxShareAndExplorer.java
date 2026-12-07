package top.niunaijun.blackbox.fake.delegate;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaScannerConnection;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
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
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.WeakHashMap;

public final class BlackBoxShareAndExplorer {

    public static final String SHARE_FOLDER_NAME = "BlackBoxShare";
    private static final String PREFS_NAME = "bb_share_explorer_prefs";
    private static final WeakHashMap<Activity, Boolean> ATTACHED = new WeakHashMap<>();

    private BlackBoxShareAndExplorer() {
    }

    public static File getMainDeviceShareDir() {
        File downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        return new File(downloads, SHARE_FOLDER_NAME);
    }

    private static void ensureWritablePermissions(File dir, File file) {
        try {
            if (dir != null && dir.exists()) {
                dir.setReadable(true, false);
                dir.setWritable(true, false);
                dir.setExecutable(true, false);
                try {
                    Runtime.getRuntime().exec(new String[]{"chmod", "0777", dir.getAbsolutePath()}).waitFor();
                } catch (Throwable ignored) {
                }
            }
            if (file != null && file.exists()) {
                file.setReadable(true, false);
                file.setWritable(true, false);
                try {
                    Runtime.getRuntime().exec(new String[]{"chmod", "0666", file.getAbsolutePath()}).waitFor();
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static boolean atomicWriteBytes(File targetFile, byte[] data) throws Exception {
        File parent = targetFile.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new IllegalStateException("Cannot create parent dir: " + parent.getAbsolutePath());
        }
        ensureWritablePermissions(parent, targetFile);

        File tmpFile = new File(parent, "." + targetFile.getName() + "." + System.nanoTime() + ".tmp");
        try {
            try (FileOutputStream out = new FileOutputStream(tmpFile, false)) {
                out.write(data);
                out.flush();
                try {
                    out.getFD().sync();
                } catch (Throwable ignored) {
                }
            }

            if (!tmpFile.exists() || (tmpFile.length() == 0 && data.length > 0)) {
                throw new IllegalStateException("Temp file write incomplete");
            }

            if (targetFile.exists()) {
                if (!tmpFile.renameTo(targetFile)) {
                    if (!targetFile.canWrite()) {
                        ensureWritablePermissions(parent, targetFile);
                    }
                    try (InputStream in = new FileInputStream(tmpFile);
                         FileOutputStream out = new FileOutputStream(targetFile, false)) {
                        byte[] buf = new byte[8192];
                        int len;
                        while ((len = in.read(buf)) != -1) {
                            out.write(buf, 0, len);
                        }
                        out.flush();
                        try {
                            out.getFD().sync();
                        } catch (Throwable ignored) {
                        }
                    }
                }
            } else {
                if (!tmpFile.renameTo(targetFile)) {
                    try (InputStream in = new FileInputStream(tmpFile);
                         FileOutputStream out = new FileOutputStream(targetFile, false)) {
                        byte[] buf = new byte[8192];
                        int len;
                        while ((len = in.read(buf)) != -1) {
                            out.write(buf, 0, len);
                        }
                        out.flush();
                    }
                }
            }

            ensureWritablePermissions(parent, targetFile);
            return targetFile.exists();
        } finally {
            if (tmpFile.exists()) {
                //noinspection ResultOfMethodCallIgnored
                tmpFile.delete();
            }
        }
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

            byte[] allBytes;
            try (InputStream in = new FileInputStream(srcFile)) {
                allBytes = readAllBytes(in);
            }
            atomicWriteBytes(dstFile, allBytes);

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

    public static String replaceFileFromMainShare(Context context, File targetFile, File replacementFile) {
        try {
            if (targetFile == null) {
                return "ERR: Target file is null";
            }
            if (replacementFile == null || !replacementFile.exists() || !replacementFile.isFile() || !replacementFile.canRead()) {
                return "ERR: Replacement file not readable in BBShare";
            }
            byte[] bytes;
            try (InputStream in = new FileInputStream(replacementFile)) {
                bytes = readAllBytes(in);
            }
            atomicWriteBytes(targetFile, bytes);

            if (context != null) {
                MediaScannerConnection.scanFile(
                        context.getApplicationContext(),
                        new String[]{targetFile.getAbsolutePath()},
                        null,
                        null
                );
            }
            return "REPLACED_OK: " + targetFile.getName() + " <- " + replacementFile.getName() + " (" + targetFile.length() + "B)";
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

            File shareDir = getMainDeviceShareDir();
            if (!shareDir.exists() && !shareDir.mkdirs()) {
                return "ERR: Cannot create Download/" + SHARE_FOLDER_NAME;
            }
            String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
            String safePrefix = (prefix == null || prefix.trim().isEmpty()) ? "diag" : prefix.trim();
            File dstFile = new File(shareDir, safePrefix + "_" + stamp + ".json");

            atomicWriteBytes(dstFile, formattedJson.getBytes(StandardCharsets.UTF_8));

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

    private static String getAppScopeKey(Activity activity) {
        try {
            Class<?> bThread = Class.forName("top.niunaijun.blackbox.app.BActivityThread");
            Object pkg = bThread.getMethod("getAppPackageName").invoke(null);
            if (pkg != null && !String.valueOf(pkg).trim().isEmpty()) {
                return String.valueOf(pkg).trim();
            }
        } catch (Throwable ignored) {
        }
        return activity.getPackageName();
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

            final FrameLayout container = (FrameLayout) root;
            final String scopeKey = getAppScopeKey(activity);
            final SharedPreferences prefs = activity.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);

            final Button btn = new Button(activity);
            btn.setText("BB Share");
            btn.setTextSize(11f);
            btn.setTextColor(Color.WHITE);
            btn.setAllCaps(false);
            btn.setPadding(20, 10, 20, 10);

            GradientDrawable bg = new GradientDrawable();
            bg.setColor(0xCC1E293B);
            bg.setCornerRadius(24f);
            bg.setStroke(2, 0xFF38BDF8);
            btn.setBackground(bg);

            float density = activity.getResources().getDisplayMetrics().density;
            final int defaultMarginSide = Math.round(16 * density);
            final int defaultMarginBottom = Math.round(76 * density);

            final FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
            );

            boolean hasSavedPos = prefs.contains("pos_x_" + scopeKey) && prefs.contains("pos_y_" + scopeKey);
            if (hasSavedPos) {
                params.gravity = Gravity.TOP | Gravity.START;
                params.leftMargin = Math.max(0, prefs.getInt("pos_x_" + scopeKey, defaultMarginSide));
                params.topMargin = Math.max(0, prefs.getInt("pos_y_" + scopeKey, 200));
            } else {
                params.gravity = Gravity.BOTTOM | Gravity.END;
                params.setMargins(defaultMarginSide, defaultMarginSide, defaultMarginSide, defaultMarginBottom);
            }

            btn.setOnTouchListener(new View.OnTouchListener() {
                private float downRawX;
                private float downRawY;
                private int initialLeft;
                private int initialTop;
                private boolean isDragging;

                @Override
                public boolean onTouch(View v, MotionEvent event) {
                    FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) v.getLayoutParams();
                    switch (event.getActionMasked()) {
                        case MotionEvent.ACTION_DOWN:
                            downRawX = event.getRawX();
                            downRawY = event.getRawY();
                            isDragging = false;

                            int currentLeft = ((lp.gravity & Gravity.HORIZONTAL_GRAVITY_MASK) == Gravity.START)
                                    ? lp.leftMargin
                                    : Math.max(0, container.getWidth() - v.getWidth() - lp.rightMargin);
                            int currentTop = ((lp.gravity & Gravity.VERTICAL_GRAVITY_MASK) == Gravity.TOP)
                                    ? lp.topMargin
                                    : Math.max(0, container.getHeight() - v.getHeight() - lp.bottomMargin);

                            lp.gravity = Gravity.TOP | Gravity.START;
                            lp.leftMargin = currentLeft;
                            lp.topMargin = currentTop;
                            lp.rightMargin = 0;
                            lp.bottomMargin = 0;
                            v.setLayoutParams(lp);

                            initialLeft = currentLeft;
                            initialTop = currentTop;
                            return true;

                        case MotionEvent.ACTION_MOVE:
                            float dx = event.getRawX() - downRawX;
                            float dy = event.getRawY() - downRawY;
                            if (!isDragging && Math.hypot(dx, dy) > 12f) {
                                isDragging = true;
                            }
                            if (isDragging) {
                                int maxX = Math.max(0, container.getWidth() - v.getWidth());
                                int maxY = Math.max(0, container.getHeight() - v.getHeight());
                                lp.leftMargin = Math.max(0, Math.min(maxX, initialLeft + Math.round(dx)));
                                lp.topMargin = Math.max(0, Math.min(maxY, initialTop + Math.round(dy)));
                                v.setLayoutParams(lp);
                            }
                            return true;

                        case MotionEvent.ACTION_UP:
                            if (isDragging) {
                                prefs.edit()
                                        .putInt("pos_x_" + scopeKey, lp.leftMargin)
                                        .putInt("pos_y_" + scopeKey, lp.topMargin)
                                        .apply();
                            } else {
                                v.performClick();
                                showRootChooser(activity);
                            }
                            return true;

                        case MotionEvent.ACTION_CANCEL:
                            return true;
                    }
                    return false;
                }
            });

            btn.setOnClickListener(v -> showRootChooser(activity));
            container.addView(btn, params);
        });
    }

    private static void showRootChooser(final Activity activity) {
        File dataDir = activity.getApplicationInfo().dataDir != null
                ? new File(activity.getApplicationInfo().dataDir)
                : activity.getFilesDir().getParentFile();
        File filesDir = activity.getFilesDir();
        File cacheDir = activity.getCacheDir();
        File sharedPrefsDir = dataDir != null ? new File(dataDir, "shared_prefs") : null;
        File databasesDir = dataDir != null ? new File(dataDir, "databases") : null;
        File shareDir = getMainDeviceShareDir();

        final List<File> targets = new ArrayList<>();
        final List<String> labels = new ArrayList<>();

        addTargetIfPresent(targets, labels, "App Data Root", dataDir);
        addTargetIfPresent(targets, labels, "shared_prefs", sharedPrefsDir);
        addTargetIfPresent(targets, labels, "databases", databasesDir);
        addTargetIfPresent(targets, labels, "files", filesDir);
        addTargetIfPresent(targets, labels, "cache", cacheDir);
        addTargetIfPresent(targets, labels, "Download/" + SHARE_FOLDER_NAME, shareDir);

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
                .setNegativeButton("Back", null)
                .show();
    }

    private static void showFileDialog(final Activity activity, final File file) {
        ensureWritablePermissions(file.getParentFile(), file);
        final String preview = readPreview(file, 4096);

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
        ensureWritablePermissions(file.getParentFile(), file);
        String currentContent = readPreview(file, 32768);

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
                    try {
                        byte[] payload = editor.getText().toString().getBytes(StandardCharsets.UTF_8);
                        boolean ok = atomicWriteBytes(file, payload);
                        if (!ok) {
                            Toast.makeText(activity, "ERR: Save failed", Toast.LENGTH_LONG).show();
                            return;
                        }
                        Toast.makeText(activity, "SAVED: " + file.length() + "B", Toast.LENGTH_SHORT).show();
                        File parentDir = file.getParentFile();
                        if (parentDir != null && parentDir.exists()) {
                            showDirDialog(activity, parentDir);
                        }
                    } catch (Exception e) {
                        Toast.makeText(activity, "ERR: " + e.getClass().getSimpleName() + ": " + e.getMessage(), Toast.LENGTH_LONG).show();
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

    private static byte[] readAllBytes(InputStream in) throws Exception {
        byte[] buf = new byte[8192];
        int n;
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        while ((n = in.read(buf)) != -1) {
            baos.write(buf, 0, n);
        }
        return baos.toByteArray();
    }

    private static String readPreview(File file, int maxBytes) {
        try (InputStream in = new FileInputStream(file)) {
            byte[] buf = new byte[Math.min(maxBytes, (int) Math.max(1, Math.min(file.length(), maxBytes)))];
            int read = in.read(buf);
            if (read <= 0) {
                return "<empty>";
            }
            String text = new String(buf, 0, read, StandardCharsets.UTF_8);
            if (file.length() > read) {
                text += "\n\n... [truncated, total=" + file.length() + "B]";
            }
            return text;
        } catch (Exception e) {
            return "ERR reading file: " + e.getMessage();
        }
    }
}