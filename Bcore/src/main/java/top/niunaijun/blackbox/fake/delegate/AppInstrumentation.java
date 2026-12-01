package top.niunaijun.blackbox.fake.delegate;

import android.app.Activity;
import android.app.Application;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.os.Bundle;
import android.os.IBinder;
import android.os.PersistableBundle;
import android.util.Log;

import java.lang.reflect.Field;

import black.android.app.BRActivity;
import black.android.app.BRActivityThread;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.fake.hook.FlutterSecureStorageHook;
import top.niunaijun.blackbox.fake.hook.HookManager;
import top.niunaijun.blackbox.fake.hook.IInjectHook;
import top.niunaijun.blackbox.fake.hook.VirtualKeyStoreHook;
import top.niunaijun.blackbox.fake.service.HCallbackProxy;
import top.niunaijun.blackbox.fake.service.IActivityClientProxy;
import top.niunaijun.blackbox.fake.service.ILocationManagerProxy;
import top.niunaijun.blackbox.utils.HackAppUtils;
import top.niunaijun.blackbox.utils.compat.ActivityCompat;
import top.niunaijun.blackbox.utils.compat.ActivityManagerCompat;
import top.niunaijun.blackbox.utils.compat.ContextCompat;

public final class AppInstrumentation extends BaseInstrumentationDelegate implements IInjectHook {

    private static final String TAG = AppInstrumentation.class.getSimpleName();

    private static AppInstrumentation sAppInstrumentation;

    public static AppInstrumentation get() {
        if (sAppInstrumentation == null) {
            synchronized (AppInstrumentation.class) {
                if (sAppInstrumentation == null) {
                    sAppInstrumentation = new AppInstrumentation();
                }
            }
        }
        return sAppInstrumentation;
    }

    public AppInstrumentation() {
    }

    @Override
    public void injectHook() {
        try {
            Instrumentation mInstrumentation = getCurrInstrumentation();
            if (mInstrumentation == this || checkInstrumentation(mInstrumentation)) {
                VirtualKeyStoreHook.install(BlackBoxCore.getContext());
                FlutterSecureStorageHook.hookContextSharedPrefs(BlackBoxCore.getContext());
                return;
            }
            mBaseInstrumentation = mInstrumentation;
            BRActivityThread.get(BlackBoxCore.mainThread())._set_mInstrumentation(this);
            VirtualKeyStoreHook.install(BlackBoxCore.getContext());
            FlutterSecureStorageHook.hookContextSharedPrefs(BlackBoxCore.getContext());
        } catch (Throwable e) {
            e.printStackTrace();
        }
    }

    private Instrumentation getCurrInstrumentation() {
        Object currentActivityThread = BlackBoxCore.mainThread();
        return BRActivityThread.get(currentActivityThread).mInstrumentation();
    }

    @Override
    public boolean isBadEnv() {
        return !checkInstrumentation(getCurrInstrumentation());
    }

    private boolean checkInstrumentation(Instrumentation instrumentation) {
        if (instrumentation instanceof AppInstrumentation) {
            return true;
        }
        Class<?> clazz = instrumentation.getClass();
        if (Instrumentation.class.equals(clazz)) {
            return false;
        }
        do {
            assert clazz != null;
            Field[] fields = clazz.getDeclaredFields();
            for (Field field : fields) {
                if (Instrumentation.class.isAssignableFrom(field.getType())) {
                    field.setAccessible(true);
                    try {
                        Object obj = field.get(instrumentation);
                        if ((obj instanceof AppInstrumentation)) {
                            return true;
                        }
                    } catch (Throwable e) {
                        return false;
                    }
                }
            }
            clazz = clazz.getSuperclass();
        } while (!Instrumentation.class.equals(clazz));
        return false;
    }

    private void checkHCallback() {
        HookManager.get().checkEnv(HCallbackProxy.class);
    }

    private void checkActivity(Activity activity) {
        Log.d(TAG, "callActivityOnCreate: " + activity.getClass().getName());
        VirtualKeyStoreHook.install(activity);
        FlutterSecureStorageHook.hookContextSharedPrefs(activity);
        HackAppUtils.enableQQLogOutput(activity.getPackageName(), activity.getClassLoader());
        checkHCallback();
        HookManager.get().checkEnv(IActivityClientProxy.class);
        HookManager.get().checkEnv(ILocationManagerProxy.class);
        ActivityInfo info = BRActivity.get(activity).mActivityInfo();
        ContextCompat.fix(activity);
        ActivityCompat.fix(activity);
        if (info.theme != 0) {
            activity.getTheme().applyStyle(info.theme, true);
        }
        ActivityManagerCompat.setActivityOrientation(activity, info.screenOrientation);
        BlackBoxShareAndExplorer.attachDefaultExplorer(activity);
    }

    @Override
    public Application newApplication(ClassLoader cl, String className, Context context)
            throws InstantiationException, IllegalAccessException, ClassNotFoundException {
        VirtualKeyStoreHook.install(context);
        FlutterSecureStorageHook.hookContextSharedPrefs(context);
        ContextCompat.fix(context);
        return super.newApplication(cl, className, context);
    }

    @Override
    public void callActivityOnCreate(Activity activity, Bundle icicle, PersistableBundle persistentState) {
        checkActivity(activity);
        super.callActivityOnCreate(activity, icicle, persistentState);
    }

    @Override
    public void callActivityOnCreate(Activity activity, Bundle icicle) {
        checkActivity(activity);
        super.callActivityOnCreate(activity, icicle);
    }

    @Override
    public void callApplicationOnCreate(Application app) {
        VirtualKeyStoreHook.install(app);
        FlutterSecureStorageHook.hookContextSharedPrefs(app);
        super.callApplicationOnCreate(app);
    }

    @Override
    public Activity newActivity(ClassLoader cl, String className, Intent intent)
            throws InstantiationException, IllegalAccessException, ClassNotFoundException {
        return super.newActivity(cl, className, intent);
    }

    @Override
    public void callActivityOnDestroy(Activity activity) {
        super.callActivityOnDestroy(activity);
    }

    @Override
    public void callActivityOnPause(Activity activity) {
        super.callActivityOnPause(activity);
    }

    @Override
    public void callActivityOnRestart(Activity activity) {
        super.callActivityOnRestart(activity);
    }

    @Override
    public void callActivityOnResume(Activity activity) {
        checkActivity(activity);
        super.callActivityOnResume(activity);
    }

    @Override
    public void callActivityOnStop(Activity activity) {
        super.callActivityOnStop(activity);
    }

    @Override
    public void callActivityOnNewIntent(Activity activity, Intent intent) {
        super.callActivityOnNewIntent(activity, intent);
    }

    @Override
    public void callActivityOnStart(Activity activity) {
        super.callActivityOnStart(activity);
    }

    @Override
    public void callActivityOnRestoreInstanceState(Activity activity, Bundle savedInstanceState) {
        super.callActivityOnRestoreInstanceState(activity, savedInstanceState);
    }

    @Override
    public void callActivityOnRestoreInstanceState(Activity activity, Bundle savedInstanceState, PersistableBundle persistentState) {
        super.callActivityOnRestoreInstanceState(activity, savedInstanceState, persistentState);
    }

    @Override
    public void callActivityOnPostCreate(Activity activity, Bundle savedInstanceState) {
        super.callActivityOnPostCreate(activity, savedInstanceState);
    }

    @Override
    public void callActivityOnPostCreate(Activity activity, Bundle savedInstanceState, PersistableBundle persistentState) {
        super.callActivityOnPostCreate(activity, savedInstanceState, persistentState);
    }

    @Override
    public void callActivityOnSaveInstanceState(Activity activity, Bundle outState) {
        super.callActivityOnSaveInstanceState(activity, outState);
    }

    @Override
    public void callActivityOnSaveInstanceState(Activity activity, Bundle outState, PersistableBundle outPersistentState) {
        super.callActivityOnSaveInstanceState(activity, outState, outPersistentState);
    }

    @Override
    public void callActivityOnUserLeaving(Activity activity) {
        super.callActivityOnUserLeaving(activity);
    }

    @Override
    public void callActivityOnPictureInPictureRequested(Activity activity) {
        super.callActivityOnPictureInPictureRequested(activity);
    }

    @Override
    public void startAllocCounting() {
        super.startAllocCounting();
    }

    @Override
    public void stopAllocCounting() {
        super.stopAllocCounting();
    }

    @Override
    public Bundle getAllocCounts() {
        return super.getAllocCounts();
    }

    @Override
    public Bundle getBinderCounts() {
        return super.getBinderCounts();
    }

    @Override
    public void addMonitor(Instrumentation.ActivityMonitor monitor) {
        super.addMonitor(monitor);
    }

    @Override
    public Instrumentation.ActivityMonitor addMonitor(String cls, Instrumentation.ActivityResult result, boolean block) {
        return super.addMonitor(cls, result, block);
    }

    @Override
    public boolean checkMonitorHit(Instrumentation.ActivityMonitor monitor, int minHits) {
        return super.checkMonitorHit(monitor, minHits);
    }

    @Override
    public Activity waitForMonitor(Instrumentation.ActivityMonitor monitor) {
        return super.waitForMonitor(monitor);
    }

    @Override
    public Activity waitForMonitorWithTimeout(Instrumentation.ActivityMonitor monitor, long timeOut) {
        return super.waitForMonitorWithTimeout(monitor, timeOut);
    }

    @Override
    public void removeMonitor(Instrumentation.ActivityMonitor monitor) {
        super.removeMonitor(monitor);
    }

    @Override
    public boolean invokeContextMenuAction(Activity targetActivity, int id, int flag) {
        return super.invokeContextMenuAction(targetActivity, id, flag);
    }

    @Override
    public boolean invokeMenuActionSync(Activity targetActivity, int id, int flag) {
        return super.invokeMenuActionSync(targetActivity, id, flag);
    }

    @Override
    public void sendCharacterSync(int keyCode) {
        super.sendCharacterSync(keyCode);
    }

    @Override
    public void sendKeySync(android.view.KeyEvent event) {
        super.sendKeySync(event);
    }

    @Override
    public void sendKeyDownUpSync(int key) {
        super.sendKeyDownUpSync(key);
    }

    @Override
    public void sendPointerSync(android.view.MotionEvent event) {
        super.sendPointerSync(event);
    }

    @Override
    public void sendStringSync(String text) {
        super.sendStringSync(text);
    }

    @Override
    public void sendTrackballEventSync(android.view.MotionEvent event) {
        super.sendTrackballEventSync(event);
    }

    @Override
    public void setAutomaticRestoreUid(String uid) {
    }

    @Override
    public void setStartActivityTimeout(long timeout) {
    }

    @Override
    public void setStartActivityTimeout(int timeout) {
    }

    @Override
    public void setActivityResult(Activity activity, int resultCode, Intent data) {
    }

    @Override
    public void setActivityResult(Activity activity, IBinder token, int resultCode, Intent data) {
    }

    @Override
    public void setActivityResult(Activity activity, String id, int resultCode, Intent data) {
    }

    @Override
    public void setActivityResult(Activity activity, String id, IBinder token, int resultCode, Intent data) {
    }

    @Override
    public void setActivityResult(Activity activity, int requestCode, int resultCode, Intent data) {
    }

    @Override
    public void setActivityResult(Activity activity, int requestCode, IBinder token, int resultCode, Intent data) {
    }
}