package top.niunaijun.blackbox.fake.service;

import android.app.Activity;
import android.content.ClipData;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.FileObserver;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.MediaStore;
import android.widget.Toast;

import androidx.core.content.FileProvider;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Array;
import java.lang.reflect.Method;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;
import top.niunaijun.blackbox.fake.provider.FileProviderHandler;
import top.niunaijun.blackbox.utils.ComponentUtils;
import top.niunaijun.blackbox.utils.MethodParameterUtils;
import top.niunaijun.blackbox.utils.Slog;
import top.niunaijun.blackbox.utils.compat.BuildCompat;
import top.niunaijun.blackbox.utils.compat.StartActivityCompat;

import static android.content.pm.PackageManager.GET_META_DATA;

public class ActivityManagerCommonProxy {
    public static final String TAG = "CommonStub";

    private static String getEffectiveHostPkg() {
        try {
            String hostPkg = BlackBoxCore.getHostPkg();
            if (hostPkg != null && !hostPkg.trim().isEmpty()) {
                return hostPkg.trim();
            }
        } catch (Throwable ignored) {
        }
        Context ctx = BActivityThread.getApplication();
        return (ctx != null) ? ctx.getPackageName() : "com.magicbox.app";
    }

    private static String getEffectiveAppPkg() {
        try {
            String appPkg = BActivityThread.getAppPackageName();
            if (appPkg != null && !appPkg.trim().isEmpty()) {
                return appPkg.trim();
            }
        } catch (Throwable ignored) {
        }
        return "com.vsk_teacher_attendance";
    }

    private static File findFileRecursive(File dir, String targetName, int depth) {
        if (dir == null || !dir.exists() || !dir.isDirectory() || depth > 5) {
            return null;
        }
        File[] children = dir.listFiles();
        if (children == null) {
            return null;
        }
        for (File child : children) {
            if (child == null) continue;
            if (child.isFile() && child.getName().equals(targetName) && child.canRead()) {
                return child;
            }
        }
        for (File child : children) {
            if (child != null && child.isDirectory()) {
                File found = findFileRecursive(child, targetName, depth + 1);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static File resolveVirtualShareFile(Uri uri) {
        if (uri == null || !"content".equalsIgnoreCase(uri.getScheme())) {
            return null;
        }
        String encodedPath = uri.getEncodedPath();
        if (encodedPath == null) {
            return null;
        }
        String cleanRel = encodedPath.startsWith("/") ? encodedPath.substring(1) : encodedPath;
        int slashIdx = cleanRel.indexOf('/');
        String subPath = (slashIdx >= 0) ? Uri.decode(cleanRel.substring(slashIdx + 1)) : Uri.decode(cleanRel);
        String fileName = uri.getLastPathSegment();
        if (fileName != null) {
            fileName = Uri.decode(fileName);
        }

        int userId = BActivityThread.getUserId();
        if (userId < 0) {
            userId = 0;
        }
        String hostPkg = getEffectiveHostPkg();
        String appPkg = getEffectiveAppPkg();

        File[] roots = new File[] {
                new File("/data/user/0/" + hostPkg + "/blackbox/data/user/" + userId + "/" + appPkg),
                new File("/data/user/0/" + hostPkg + "/blackbox/data/user/0/" + appPkg),
                new File("/data/data/" + appPkg)
        };

        for (File root : roots) {
            if (subPath != null && !subPath.isEmpty()) {
                File direct = new File(root, subPath);
                if (direct.exists() && direct.isFile() && direct.canRead()) {
                    return direct;
                }
                File inCache = new File(new File(root, "cache"), subPath);
                if (inCache.exists() && inCache.isFile() && inCache.canRead()) {
                    return inCache;
                }
                File inFiles = new File(new File(root, "files"), subPath);
                if (inFiles.exists() && inFiles.isFile() && inFiles.canRead()) {
                    return inFiles;
                }
            }
            if (fileName != null && !fileName.isEmpty()) {
                File found = findFileRecursive(root, fileName, 0);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static File resolveVirtualCaptureDest(Uri uri) {
        if (uri == null) {
            return null;
        }
        if ("file".equalsIgnoreCase(uri.getScheme()) && uri.getPath() != null) {
            return new File(uri.getPath());
        }
        if (!"content".equalsIgnoreCase(uri.getScheme())) {
            return null;
        }
        String encodedPath = uri.getEncodedPath();
        if (encodedPath == null) {
            return null;
        }
        String cleanRel = encodedPath.startsWith("/") ? encodedPath.substring(1) : encodedPath;
        int slashIdx = cleanRel.indexOf('/');
        String subPath = (slashIdx >= 0) ? Uri.decode(cleanRel.substring(slashIdx + 1)) : Uri.decode(cleanRel);

        int userId = BActivityThread.getUserId();
        if (userId < 0) {
            userId = 0;
        }
        String hostPkg = getEffectiveHostPkg();
        String appPkg = getEffectiveAppPkg();
        File baseUserDir = new File("/data/user/0/" + hostPkg + "/blackbox/data/user/" + userId + "/" + appPkg);

        if (subPath != null && (subPath.startsWith("cache/") || subPath.startsWith("files/"))) {
            return new File(baseUserDir, subPath);
        }
        return new File(baseUserDir, "cache/" + (subPath != null ? subPath : ("cam_" + System.currentTimeMillis() + ".jpg")));
    }

    private static void copyFileRaw(File src, File dst) {
        if (src == null || dst == null || !src.exists() || src.length() == 0) {
            return;
        }
        try {
            File parent = dst.getParentFile();
            if (parent != null && !parent.exists()) {
                //noinspection ResultOfMethodCallIgnored
                parent.mkdirs();
            }
            try (InputStream in = new FileInputStream(src);
                 OutputStream out = new FileOutputStream(dst, false)) {
                byte[] buf = new byte[8192];
                int len;
                while ((len = in.read(buf)) > 0) {
                    out.write(buf, 0, len);
                }
                out.flush();
            }
            //noinspection ResultOfMethodCallIgnored
            dst.setReadable(true, false);
            //noinspection ResultOfMethodCallIgnored
            dst.setWritable(true, false);
        } catch (Throwable t) {
            Slog.w(TAG, "copyFileRaw failed: " + t.getMessage());
        }
    }

    private static Uri createHostCameraUri(Context ctx, File hostTempFile) {
        if (ctx == null || hostTempFile == null) {
            return null;
        }
        String pkg = getEffectiveHostPkg();
        String[] authorities = new String[]{
                pkg + ".fileprovider",
                ctx.getPackageName() + ".fileprovider",
                "com.magicbox.app.fileprovider",
                "top.niunaijun.blackbox.fileprovider"
        };
        for (String auth : authorities) {
            try {
                Uri u = FileProvider.getUriForFile(ctx, auth, hostTempFile);
                if (u != null) {
                    return u;
                }
            } catch (Throwable ignored) {
            }
        }
        try {
            return FileProviderHandler.convertFileUri(ctx, Uri.fromFile(hostTempFile));
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void prepareImageCaptureIntent(Intent intent) {
        if (intent == null || !MediaStore.ACTION_IMAGE_CAPTURE.equals(intent.getAction())) {
            return;
        }
        try {
            Context ctx = BActivityThread.getApplication();
            if (ctx == null) {
                ctx = BlackBoxCore.getContext();
            }
            if (ctx == null) {
                return;
            }

            Uri origOutput = intent.getParcelableExtra(MediaStore.EXTRA_OUTPUT);
            if (origOutput == null && intent.getClipData() != null && intent.getClipData().getItemCount() > 0) {
                origOutput = intent.getClipData().getItemAt(0).getUri();
            }

            final File virtualDest = resolveVirtualCaptureDest(origOutput);
            String fileName = (virtualDest != null && virtualDest.getName() != null && !virtualDest.getName().isEmpty())
                    ? virtualDest.getName()
                    : ("bb_cam_" + System.currentTimeMillis() + ".jpg");

            File hostCamDir = ctx.getExternalCacheDir();
            if (hostCamDir == null) {
                hostCamDir = ctx.getCacheDir();
            }
            if (hostCamDir != null && (hostCamDir.exists() || hostCamDir.mkdirs())) {
                final File hostTempFile = new File(hostCamDir, fileName);
                if (hostTempFile.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    hostTempFile.delete();
                }
                //noinspection ResultOfMethodCallIgnored
                hostTempFile.createNewFile();

                Uri hostUri = createHostCameraUri(ctx, hostTempFile);
                if (hostUri != null) {
                    intent.putExtra(MediaStore.EXTRA_OUTPUT, hostUri);
                    intent.setClipData(ClipData.newUri(ctx.getContentResolver(), "camera_output", hostUri));
                    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                    Slog.d(TAG, "IMAGE_CAPTURE hostUri=" + hostUri + " -> virtualDest=" + virtualDest);

                    if (virtualDest != null) {
                        final FileObserver observer = new FileObserver(
                                hostCamDir.getAbsolutePath(),
                                FileObserver.CLOSE_WRITE | FileObserver.MOVED_TO
                        ) {
                            @Override
                            public void onEvent(int event, String path) {
                                if (path != null && path.equals(hostTempFile.getName()) && hostTempFile.length() > 0) {
                                    copyFileRaw(hostTempFile, virtualDest);
                                }
                            }
                        };
                        observer.startWatching();
                        new Handler(Looper.getMainLooper()).postDelayed(observer::stopWatching, 120_000L);
                    }
                } else {
                    intent.removeExtra(MediaStore.EXTRA_OUTPUT);
                    Slog.w(TAG, "Removed inaccessible EXTRA_OUTPUT for IMAGE_CAPTURE");
                }
            }
        } catch (Throwable t) {
            Slog.w(TAG, "prepareImageCaptureIntent failed: " + t.getMessage());
        }
    }

    private static File copyToSharedTemp(File srcFile) {
        if (srcFile == null || !srcFile.exists()) {
            return null;
        }
        try {
            File outDir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "BlackBoxShare");
            if (!outDir.exists() && !outDir.mkdirs()) {
                Context ctx = BActivityThread.getApplication();
                outDir = (ctx != null) ? ctx.getExternalCacheDir() : null;
            }
            if (outDir == null) {
                return null;
            }
            File dstFile = new File(outDir, srcFile.getName());
            try (InputStream in = new FileInputStream(srcFile);
                 OutputStream out = new FileOutputStream(dstFile, false)) {
                byte[] buf = new byte[4096];
                int len;
                while ((len = in.read(buf)) > 0) {
                    out.write(buf, 0, len);
                }
                out.flush();
            }
            return dstFile.exists() ? dstFile : null;
        } catch (Throwable t) {
            Slog.w(TAG, "copyToSharedTemp failed: " + t.getMessage());
            return null;
        }
    }

    private static List<Uri> extractStreamUris(Intent intent) {
        List<Uri> result = new ArrayList<>();
        if (intent == null) {
            return result;
        }
        Object single = intent.getParcelableExtra(Intent.EXTRA_STREAM);
        if (single instanceof Uri) {
            result.add((Uri) single);
        } else if (single instanceof List<?>) {
            for (Object item : (List<?>) single) {
                if (item instanceof Uri) {
                    result.add((Uri) item);
                }
            }
        } else if (single != null) {
            try {
                Uri parsed = Uri.parse(String.valueOf(single));
                if (parsed.getScheme() != null) {
                    result.add(parsed);
                }
            } catch (Throwable ignored) {
            }
        }
        return result;
    }

    private static boolean isDiagnosticOrVskShare(Intent intent) {
        if (intent == null) {
            return false;
        }
        String pkg = intent.getPackage();
        if (pkg != null && pkg.contains("vsk_teacher_attendance")) {
            return true;
        }
        Intent target = Intent.ACTION_CHOOSER.equals(intent.getAction())
                ? intent.getParcelableExtra(Intent.EXTRA_INTENT)
                : intent;
        if (target == null) {
            return false;
        }
        for (Uri u : extractStreamUris(target)) {
            String s = u.toString();
            if (s.contains("vsk_teacher_attendance") || s.toLowerCase(Locale.US).contains("diag")) {
                return true;
            }
        }
        String subject = target.getStringExtra(Intent.EXTRA_SUBJECT);
        String text = target.getStringExtra(Intent.EXTRA_TEXT);
        String combined = ((subject != null ? subject : "") + " " + (text != null ? text : "")).toLowerCase(Locale.US);
        return combined.contains("diagnostic") || combined.contains("vsk");
    }

    private static boolean handleDirectDiagnosticSave(Intent intent) {
        if (!isDiagnosticOrVskShare(intent)) {
            return false;
        }
        Intent sendIntent = Intent.ACTION_CHOOSER.equals(intent.getAction())
                ? intent.getParcelableExtra(Intent.EXTRA_INTENT)
                : intent;
        if (sendIntent == null) {
            return false;
        }

        List<Uri> uris = extractStreamUris(sendIntent);
        if (uris.isEmpty()) {
            return false;
        }

        File diagDir = new File(
                new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "BlackBoxShare"),
                "Diagnostics"
        );
        if (!diagDir.exists() && !diagDir.mkdirs()) {
            return false;
        }

        String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
        int savedCount = 0;
        StringBuilder savedNames = new StringBuilder();

        for (int i = 0; i < uris.size(); i++) {
            Uri uri = uris.get(i);
            File src = resolveVirtualShareFile(uri);
            if (src == null || !src.exists() || !src.canRead()) {
                continue;
            }
            String baseName = src.getName();
            String outName = "vsk_" + stamp + (uris.size() > 1 ? ("_" + (i + 1)) : "") + "_" + baseName;
            File outFile = new File(diagDir, outName);
            try (InputStream in = new FileInputStream(src);
                 OutputStream out = new FileOutputStream(outFile, false)) {
                byte[] buf = new byte[8192];
                int len;
                while ((len = in.read(buf)) != -1) {
                    out.write(buf, 0, len);
                }
                out.flush();
                savedCount++;
                if (savedNames.length() > 0) {
                    savedNames.append(", ");
                }
                savedNames.append(outFile.getName());
            } catch (Throwable t) {
                Slog.w(TAG, "handleDirectDiagnosticSave failed for " + src.getAbsolutePath(), t);
            }
        }

        final Context ctx = BActivityThread.getApplication();
        final int finalSaved = savedCount;
        final String finalNames = savedNames.toString();
        new Handler(Looper.getMainLooper()).post(() -> {
            if (ctx != null) {
                if (finalSaved > 0) {
                    Toast.makeText(ctx, "Saved diagnostic: Download/BlackBoxShare/Diagnostics/" + finalNames, Toast.LENGTH_LONG).show();
                } else {
                    Toast.makeText(ctx, "Diagnostic file not accessible in sandbox", Toast.LENGTH_LONG).show();
                }
            }
        });
        return true;
    }

    private static Uri convertShareUri(Uri uri) {
        if (uri == null) {
            return null;
        }
        try {
            File virtualFile = resolveVirtualShareFile(uri);
            File copied = copyToSharedTemp(virtualFile);
            if (copied != null) {
                try {
                    Uri converted = FileProviderHandler.convertFileUri(BActivityThread.getApplication(), Uri.fromFile(copied));
                    if (converted != null) {
                        return converted;
                    }
                } catch (Throwable ignored) {
                }
                return Uri.fromFile(copied);
            }
        } catch (Throwable ignored) {
        }
        try {
            Uri converted = FileProviderHandler.convertFileUri(BActivityThread.getApplication(), uri);
            if (converted != null) {
                return converted;
            }
        } catch (Throwable ignored) {
        }
        return uri;
    }

    private static void prepareSingleSendIntent(Intent sendIntent) {
        if (sendIntent == null) {
            return;
        }
        sendIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);

        Object streamExtra = sendIntent.getParcelableExtra(Intent.EXTRA_STREAM);
        if (streamExtra instanceof Uri) {
            Uri newUri = convertShareUri((Uri) streamExtra);
            if (newUri != null) {
                sendIntent.putExtra(Intent.EXTRA_STREAM, newUri);
                Context ctx = BActivityThread.getApplication();
                if (ctx != null) {
                    sendIntent.setClipData(ClipData.newUri(ctx.getContentResolver(), "share", newUri));
                }
            }
        } else if (streamExtra instanceof ArrayList<?>) {
            @SuppressWarnings("unchecked")
            ArrayList<Uri> uriList = (ArrayList<Uri>) streamExtra;
            ArrayList<Uri> convertedList = new ArrayList<>();
            for (Uri u : uriList) {
                Uri cu = convertShareUri(u);
                if (cu != null) {
                    convertedList.add(cu);
                }
            }
            if (!convertedList.isEmpty()) {
                sendIntent.putParcelableArrayListExtra(Intent.EXTRA_STREAM, convertedList);
            }
        }
    }

    private static void prepareShareIntent(Intent intent) {
        if (intent == null) {
            return;
        }
        try {
            if (Intent.ACTION_CHOOSER.equals(intent.getAction())) {
                intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                Intent target = intent.getParcelableExtra(Intent.EXTRA_INTENT);
                if (target != null) {
                    prepareSingleSendIntent(target);
                    if (target.getClipData() != null) {
                        intent.setClipData(target.getClipData());
                    }
                }
                return;
            }
            String action = intent.getAction();
            if (Intent.ACTION_SEND.equals(action) || Intent.ACTION_SEND_MULTIPLE.equals(action)) {
                prepareSingleSendIntent(intent);
            }
        } catch (Throwable t) {
            Slog.w(TAG, "prepareShareIntent ignored error: " + t.getMessage());
        }
    }

    @ProxyMethod("startActivity")
    public static class StartActivity extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object... args) throws Throwable {
            MethodParameterUtils.replaceFirstAppPkg(args);
            Intent intent = getIntent(args);
            Slog.d(TAG, "Hook in : " + intent);
            if (intent == null) {
                return method.invoke(who, args);
            }

            if (handleDirectDiagnosticSave(intent)) {
                return 0;
            }

            prepareImageCaptureIntent(intent);
            prepareShareIntent(intent);

            if ("android.content.pm.action.REQUEST_PERMISSIONS".equals(intent.getAction())) {
                final String[] permissions = intent.getStringArrayExtra("android.content.pm.extra.REQUEST_PERMISSIONS_NAMES");
                final int requestCode = StartActivityCompat.getRequestCode(args);
                final IBinder resultTo = StartActivityCompat.getResultTo(args);
                if (permissions != null) {
                    final int[] grantResults = new int[permissions.length];
                    for (int i = 0; i < permissions.length; i++) {
                        Array.setInt(grantResults, i, PackageManager.PERMISSION_GRANTED);
                    }
                    new Handler(Looper.getMainLooper()).post(() -> {
                        try {
                            Object mainThread = BlackBoxCore.mainThread();
                            Activity activity = null;
                            if (mainThread != null && resultTo != null) {
                                Method getAct = mainThread.getClass().getMethod("getActivity", IBinder.class);
                                activity = (Activity) getAct.invoke(mainThread, resultTo);
                            }
                            if (activity != null) {
                                try {
                                    java.lang.reflect.Field f = Activity.class.getDeclaredField("mHasCurrentPermissionsRequest");
                                    f.setAccessible(true);
                                    f.setBoolean(activity, false);
                                } catch (Throwable ignored) {
                                }

                                Intent resultIntent = new Intent("android.content.pm.action.REQUEST_PERMISSIONS");
                                resultIntent.putExtra("android.content.pm.extra.REQUEST_PERMISSIONS_NAMES", permissions);
                                resultIntent.putExtra("android.content.pm.extra.REQUEST_PERMISSIONS_RESULTS", grantResults);

                                boolean handledByActivityResult = false;
                                try {
                                    Method onActResult = findMethod(activity.getClass(), "onActivityResult", int.class, int.class, Intent.class);
                                    if (onActResult != null) {
                                        onActResult.setAccessible(true);
                                        onActResult.invoke(activity, requestCode, Activity.RESULT_OK, resultIntent);
                                        handledByActivityResult = true;
                                        Slog.d(TAG, "Dispatched GRANTED permissions via onActivityResult (requestCode=" + requestCode + ")");
                                    }
                                } catch (Throwable t) {
                                    Slog.w(TAG, "onActivityResult dispatch failed", t);
                                }

                                try {
                                    Method onReqPerm = findMethod(activity.getClass(), "onRequestPermissionsResult", int.class, String[].class, int[].class);
                                    if (onReqPerm != null) {
                                        onReqPerm.setAccessible(true);
                                        onReqPerm.invoke(activity, requestCode, permissions, grantResults);
                                        Slog.d(TAG, "Dispatched GRANTED permissions via onRequestPermissionsResult (requestCode=" + requestCode + ")");
                                    }
                                } catch (Throwable t) {
                                    if (!handledByActivityResult) {
                                        Slog.e(TAG, "onRequestPermissionsResult dispatch failed", t);
                                    }
                                }
                            }
                        } catch (Throwable t) {
                            Slog.e(TAG, "Auto-grant permission callback failed", t);
                        }
                    });
                    return 0;
                }
            }

            if (intent.getParcelableExtra("_B_|_target_") != null) {
                return method.invoke(who, args);
            }
            if (ComponentUtils.isRequestInstall(intent)) {
                File file = FileProviderHandler.convertFile(BActivityThread.getApplication(), intent.getData());

                if (file != null && file.exists()) {
                    try {
                        PackageInfo packageInfo = BlackBoxCore.getPackageManager().getPackageArchiveInfo(file.getAbsolutePath(), 0);
                        if (packageInfo != null) {
                            String packageName = packageInfo.packageName;
                            String hostPackageName = BlackBoxCore.getHostPkg();
                            if (packageName.equals(hostPackageName)) {
                                Slog.w(TAG, "Blocked attempt to install BlackBox app from within BlackBox: " + packageName);
                                return 0;
                            }
                        }
                    } catch (Exception e) {
                        Slog.w(TAG, "Could not verify if this is BlackBox app: " + e.getMessage());
                    }
                }

                if (BlackBoxCore.get().requestInstallPackage(file, BActivityThread.getUserId())) {
                    return 0;
                }
                intent.setData(FileProviderHandler.convertFileUri(BActivityThread.getApplication(), intent.getData()));
                return method.invoke(who, args);
            }
            String dataString = intent.getDataString();
            if (dataString != null && dataString.equals("package:" + BActivityThread.getAppPackageName())) {
                intent.setData(Uri.parse("package:" + BlackBoxCore.getHostPkg()));
            }

            ResolveInfo resolveInfo = BlackBoxCore.getBPackageManager().resolveActivity(
                    intent,
                    GET_META_DATA,
                    StartActivityCompat.getResolvedType(args),
                    BActivityThread.getUserId());
            if (resolveInfo == null) {
                String origPackage = intent.getPackage();
                if (intent.getPackage() == null && intent.getComponent() == null) {
                    intent.setPackage(BActivityThread.getAppPackageName());
                } else {
                    origPackage = intent.getPackage();
                }
                resolveInfo = BlackBoxCore.getBPackageManager().resolveActivity(
                        intent,
                        GET_META_DATA,
                        StartActivityCompat.getResolvedType(args),
                        BActivityThread.getUserId());
                if (resolveInfo == null) {
                    intent.setPackage(origPackage);
                    return method.invoke(who, args);
                }
            }

            intent.setExtrasClassLoader(who.getClass().getClassLoader());
            intent.setComponent(new ComponentName(resolveInfo.activityInfo.packageName, resolveInfo.activityInfo.name));
            BlackBoxCore.getBActivityManager().startActivityAms(BActivityThread.getUserId(),
                    StartActivityCompat.getIntent(args),
                    StartActivityCompat.getResolvedType(args),
                    StartActivityCompat.getResultTo(args),
                    StartActivityCompat.getResultWho(args),
                    StartActivityCompat.getRequestCode(args),
                    StartActivityCompat.getFlags(args),
                    StartActivityCompat.getOptions(args));
            return 0;
        }

        private static Method findMethod(Class<?> clazz, String name, Class<?>... paramTypes) {
            Class<?> current = clazz;
            while (current != null) {
                try {
                    return current.getDeclaredMethod(name, paramTypes);
                } catch (NoSuchMethodException ignored) {
                    current = current.getSuperclass();
                }
            }
            return null;
        }

        private Intent getIntent(Object[] args) {
            int index;
            if (BuildCompat.isR()) {
                index = 3;
            } else {
                index = 2;
            }
            if (args != null && index < args.length && Array.get(args, index) instanceof Intent) {
                return (Intent) Array.get(args, index);
            }
            if (args != null) {
                for (Object arg : args) {
                    if (arg instanceof Intent) {
                        return (Intent) arg;
                    }
                }
            }
            return null;
        }
    }

    @ProxyMethod("startActivities")
    public static class StartActivities extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object... args) throws Throwable {
            int index = getIntents();
            Intent[] intents = (Intent[]) Array.get(args, index++);
            String[] resolvedTypes = (String[]) Array.get(args, index++);
            IBinder resultTo = (IBinder) Array.get(args, index++);
            Bundle options = (Bundle) Array.get(args, index);

            if (!ComponentUtils.isSelf(intents)) {
                return method.invoke(who, args);
            }

            for (Intent intent : intents) {
                intent.setExtrasClassLoader(who.getClass().getClassLoader());
            }
            return BlackBoxCore.getBActivityManager().startActivities(BActivityThread.getUserId(),
                    intents, resolvedTypes, resultTo, options);
        }

        public int getIntents() {
            if (BuildCompat.isR()) {
                return 3;
            }
            return 2;
        }
    }

    @ProxyMethod("startIntentSenderForResult")
    public static class StartIntentSenderForResult extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object... args) throws Throwable {
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("activityResumed")
    public static class ActivityResumed extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object... args) throws Throwable {
            BlackBoxCore.getBActivityManager().onActivityResumed((IBinder) Array.get(args, 0));
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("activityDestroyed")
    public static class ActivityDestroyed extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object... args) throws Throwable {
            BlackBoxCore.getBActivityManager().onActivityDestroyed((IBinder) Array.get(args, 0));
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("finishActivity")
    public static class FinishActivity extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object... args) throws Throwable {
            BlackBoxCore.getBActivityManager().onFinishActivity((IBinder) Array.get(args, 0));
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("getAppTasks")
    public static class GetAppTasks extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object... args) throws Throwable {
            MethodParameterUtils.replaceFirstAppPkg(args);
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("getCallingPackage")
    public static class getCallingPackage extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object... args) throws Throwable {
            return BlackBoxCore.getBActivityManager().getCallingPackage((IBinder) Array.get(args, 0), BActivityThread.getUserId());
        }
    }

    @ProxyMethod("getCallingActivity")
    public static class getCallingActivity extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object... args) throws Throwable {
            return BlackBoxCore.getBActivityManager().getCallingActivity((IBinder) Array.get(args, 0), BActivityThread.getUserId());
        }
    }
}
```[cite: 34]

### सत्यापन
* प्रोजेक्ट बिल्ड करके इंस्टॉल करें और VSK ऐप में फोटो बटन पर टैप करें; Logcat में `IMAGE_CAPTURE hostUri=content://...` दिखना चाहिए और फ़ोन का कैमरा ऐप खुलना चाहिए[cite: 35, 36]।
* यदि `IMAGE_CAPTURE hostUri=...` लॉग में न दिखे या `Removed inaccessible EXTRA_OUTPUT` दिखे, तो `AndroidManifest.xml` में घोषित `FileProvider` की `android:authorities` साझा करें ताकि हम उसका सटीक नाम जोड़ सकें[cite: 34]।