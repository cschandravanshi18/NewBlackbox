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
import android.os.FileObserver;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.MediaStore;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Array;
import java.lang.reflect.Method;
import java.util.ArrayList;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.fake.delegate.BlackBoxShareAndExplorer;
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

    private static File resolveVirtualTargetFile(Uri uri) {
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
        String appPkg = BActivityThread.getAppPackageName();
        if (appPkg == null || appPkg.isEmpty()) {
            appPkg = "com.vsk_teacher_attendance";
        }
        String hostPkg = BlackBoxCore.getHostPkg();
        if (hostPkg == null || hostPkg.isEmpty()) {
            hostPkg = "com.magicbox.app";
        }

        File baseUserDir = new File("/data/user/0/" + hostPkg + "/blackbox/data/user/" + userId + "/" + appPkg);
        File[] candidates = new File[]{
                new File(baseUserDir, subPath),
                new File(baseUserDir, "cache/" + subPath),
                new File(baseUserDir, "files/" + subPath),
                new File("/data/data/" + appPkg + "/" + subPath),
                new File("/data/data/" + appPkg + "/cache/" + subPath)
        };
        for (File f : candidates) {
            if (f != null && f.exists()) {
                return f;
            }
        }
        // यदि फ़ाइल अभी बनी नहीं है (जैसे कैमरा कैप्चर आउटपुट), तो डिफ़ॉल्ट संभावित पाथ लौटाएं
        if (subPath.startsWith("cache/") || subPath.startsWith("files/")) {
            return new File(baseUserDir, subPath);
        }
        return new File(baseUserDir, "cache/" + subPath);
    }

    private static File resolveVirtualShareFile(Uri uri) {
        File resolved = resolveVirtualTargetFile(uri);
        if (resolved != null && resolved.exists() && resolved.isFile() && resolved.canRead()) {
            return resolved;
        }
        if (uri != null && "content".equalsIgnoreCase(uri.getScheme())) {
            try {
                Context ctx = BActivityThread.getApplication();
                if (ctx != null) {
                    try (InputStream in = ctx.getContentResolver().openInputStream(uri)) {
                        if (in != null) {
                            String fallbackName = uri.getLastPathSegment();
                            if (fallbackName == null || fallbackName.trim().isEmpty()) {
                                fallbackName = "vsk_diag_export.txt";
                            } else {
                                fallbackName = new File(fallbackName).getName();
                            }
                            File tmp = new File(ctx.getCacheDir(), fallbackName);
                            try (OutputStream out = new FileOutputStream(tmp, false)) {
                                byte[] buf = new byte[4096];
                                int len;
                                while ((len = in.read(buf)) > 0) {
                                    out.write(buf, 0, len);
                                }
                                out.flush();
                            }
                            if (tmp.exists() && tmp.length() > 0) {
                                return tmp;
                            }
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    private static void copyFileRaw(File src, File dst) {
        if (src == null || dst == null || !src.exists() || src.length() == 0) {
            return;
        }
        try {
            File parent = dst.getParentFile();
            if (parent != null && !parent.exists()) {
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
            dst.setReadable(true, false);
            dst.setWritable(true, false);
            Slog.d(TAG, "Synced captured image to sandbox: " + dst.getAbsolutePath() + " (" + dst.length() + "B)");
        } catch (Throwable t) {
            Slog.w(TAG, "copyFileRaw failed: " + t.getMessage());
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

            final File virtualDest = resolveVirtualTargetFile(origOutput);
            String fileName = (virtualDest != null)
                    ? virtualDest.getName()
                    : ("bb_cam_" + System.currentTimeMillis() + ".jpg");

            File hostCamDir = ctx.getExternalCacheDir();
            if (hostCamDir == null) {
                hostCamDir = ctx.getCacheDir();
            }
            final File hostTempFile = new File(hostCamDir, fileName);
            if (hostTempFile.exists()) {
                hostTempFile.delete();
            }
            hostTempFile.createNewFile();

            Uri hostUri = FileProviderHandler.convertFileUri(ctx, Uri.fromFile(hostTempFile));
            if (hostUri != null) {
                intent.putExtra(MediaStore.EXTRA_OUTPUT, hostUri);
                intent.setClipData(ClipData.newUri(ctx.getContentResolver(), "camera_output", hostUri));
                intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                Slog.d(TAG, "Mapped IMAGE_CAPTURE output URI -> " + hostUri);

                if (virtualDest != null) {
                    // कैमरा द्वारा होस्ट फ़ाइल में फोटो लिखते ही उसे वर्चुअल ऐप की सैंडबॉक्स फ़ाइल में सिंक करें
                    final FileObserver observer = new FileObserver(hostCamDir.getAbsolutePath(),
                            FileObserver.CLOSE_WRITE | FileObserver.MOVED_TO) {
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
            }
        } catch (Throwable t) {
            Slog.w(TAG, "prepareImageCaptureIntent failed: " + t.getMessage());
        }
    }

    private static boolean isDiagnosticOrVskShare(Intent intent, Uri uri) {
        String pkg = BActivityThread.getAppPackageName();
        if ("com.vsk_teacher_attendance".equals(pkg)) {
            return true;
        }
        String subject = intent.getStringExtra(Intent.EXTRA_SUBJECT);
        String text = intent.getStringExtra(Intent.EXTRA_TEXT);
        String path = (uri != null) ? uri.toString().toLowerCase() : "";
        return (subject != null && subject.toLowerCase().contains("diagnostic")) ||
                (text != null && text.toLowerCase().contains("diagnostic")) ||
                path.contains("diagnostic") ||
                path.contains("vsk");
    }

    private static boolean handleDirectDiagnosticSave(Intent intent) {
        if (intent == null) {
            return false;
        }
        try {
            Intent target = Intent.ACTION_CHOOSER.equals(intent.getAction())
                    ? intent.getParcelableExtra(Intent.EXTRA_INTENT)
                    : intent;
            if (target == null) {
                return false;
            }
            String action = target.getAction();
            if (!Intent.ACTION_SEND.equals(action) && !Intent.ACTION_SEND_MULTIPLE.equals(action)) {
                return false;
            }

            ArrayList<Uri> uris = new ArrayList<>();
            Uri single = target.getParcelableExtra(Intent.EXTRA_STREAM);
            if (single != null) {
                uris.add(single);
            }
            ArrayList<Uri> multi = target.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
            if (multi != null) {
                uris.addAll(multi);
            }
            if (uris.isEmpty() && target.getClipData() != null) {
                ClipData cd = target.getClipData();
                for (int i = 0; i < cd.getItemCount(); i++) {
                    Uri u = cd.getItemAt(i).getUri();
                    if (u != null) uris.add(u);
                }
            }

            if (uris.isEmpty()) {
                return false;
            }

            Uri firstUri = uris.get(0);
            if (!isDiagnosticOrVskShare(target, firstUri)) {
                return false;
            }

            Context ctx = BActivityThread.getApplication();
            if (ctx == null) {
                ctx = BlackBoxCore.getContext();
            }
            String hint = target.getStringExtra(Intent.EXTRA_TEXT);
            if (hint == null) {
                hint = target.getStringExtra(Intent.EXTRA_SUBJECT);
            }

            File savedFile = null;
            for (Uri u : uris) {
                File src = resolveVirtualShareFile(u);
                if (src != null) {
                    File saved = BlackBoxShareAndExplorer.saveDiagnosticFileToDiagnosticsDir(ctx, src, hint);
                    if (saved != null) {
                        savedFile = saved;
                    }
                }
            }

            if (savedFile != null) {
                final String msg = "Saved diagnostic: Download/BlackBoxShare/Diagnostics/" + savedFile.getName();
                final Context toastCtx = ctx;
                Slog.i(TAG, msg);
                if (toastCtx != null) {
                    new Handler(Looper.getMainLooper()).post(() ->
                            Toast.makeText(toastCtx, msg, Toast.LENGTH_LONG).show()
                    );
                }
                return true;
            }
        } catch (Throwable t) {
            Slog.w(TAG, "handleDirectDiagnosticSave error: " + t.getMessage());
        }
        return false;
    }

    private static Uri convertShareUri(Uri uri) {
        if (uri == null) {
            return null;
        }
        try {
            File virtualFile = resolveVirtualShareFile(uri);
            if (virtualFile != null) {
                String res = BlackBoxShareAndExplorer.copyFileToMainShare(
                        BActivityThread.getApplication(),
                        virtualFile,
                        virtualFile.getName()
                );
                if (res != null && res.startsWith("SHARED_OK:")) {
                    File copied = new File(BlackBoxShareAndExplorer.getMainDeviceShareDir(), virtualFile.getName());
                    if (copied.exists()) {
                        try {
                            Uri converted = FileProviderHandler.convertFileUri(BActivityThread.getApplication(), Uri.fromFile(copied));
                            if (converted != null) {
                                return converted;
                            }
                        } catch (Throwable ignored) {
                        }
                        return Uri.fromFile(copied);
                    }
                }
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

        Uri streamUri = sendIntent.getParcelableExtra(Intent.EXTRA_STREAM);
        if (streamUri != null) {
            Uri newUri = convertShareUri(streamUri);
            if (newUri != null) {
                sendIntent.putExtra(Intent.EXTRA_STREAM, newUri);
                Context ctx = BActivityThread.getApplication();
                if (ctx != null) {
                    sendIntent.setClipData(ClipData.newUri(ctx.getContentResolver(), "share", newUri));
                }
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
                                    }
                                } catch (Throwable t) {
                                    Slog.w(TAG, "onActivityResult dispatch failed", t);
                                }

                                try {
                                    Method onReqPerm = findMethod(activity.getClass(), "onRequestPermissionsResult", int.class, String[].class, int[].class);
                                    if (onReqPerm != null) {
                                        onReqPerm.setAccessible(true);
                                        onReqPerm.invoke(activity, requestCode, permissions, grantResults);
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
            int index = BuildCompat.isR() ? 3 : 2;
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
            return BuildCompat.isR() ? 3 : 2;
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