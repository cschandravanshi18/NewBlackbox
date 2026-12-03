package top.niunaijun.blackbox.fake.service;

import java.lang.reflect.Method;
import java.util.UUID;

import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.fake.hook.ClassInvocationStub;
import top.niunaijun.blackbox.fake.hook.FlutterSecureStorageHook;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;
import top.niunaijun.blackbox.utils.CustomUuidHook;
import top.niunaijun.blackbox.utils.Slog;

public class DeviceIdProxy extends ClassInvocationStub {
    public static final String TAG = "DeviceIdProxy";
    private static final String DEFAULT_DEVICE_UUID = FlutterSecureStorageHook.DEFAULT_FALLBACK_UUID;

    public DeviceIdProxy() {
        super();
    }

    @Override
    protected Object getWho() {
        return null;
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
    }

    @Override
    public boolean isBadEnv() {
        return false;
    }

    private static boolean isVskTarget() {
        String pkg = BActivityThread.getAppPackageName();
        return pkg != null && FlutterSecureStorageHook.TARGET_PKG.equals(pkg);
    }

    private static String getEffectiveDeviceId() {
        if (isVskTarget()) {
            String customUuid = CustomUuidHook.getSavedCustomUuid();
            if (customUuid != null && !customUuid.trim().isEmpty()) {
                return customUuid.trim();
            }
            String hookUuid = FlutterSecureStorageHook.getCustomUuid();
            if (hookUuid != null && !hookUuid.trim().isEmpty()) {
                return hookUuid.trim();
            }
            return DEFAULT_DEVICE_UUID;
        }
        return UUID.randomUUID().toString();
    }

    @ProxyMethod("getDeviceId")
    public static class GetDeviceId extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                if (isVskTarget()) {
                    return getEffectiveDeviceId();
                }
                if (who == null) {
                    return "default_device_id";
                }
                Object res = method.invoke(who, args);
                return res != null ? res : "default_device_id";
            } catch (Exception e) {
                Slog.w(TAG, "GetDeviceId error, returning fallback ID: " + e.getMessage());
                return isVskTarget() ? getEffectiveDeviceId() : "default_device_id";
            }
        }
    }

    @ProxyMethod("setDeviceId")
    public static class SetDeviceId extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                if (who == null) {
                    return null;
                }
                return method.invoke(who, args);
            } catch (Exception e) {
                Slog.w(TAG, "SetDeviceId error, ignoring: " + e.getMessage());
                return null;
            }
        }
    }

    @ProxyMethod("isValidDeviceId")
    public static class IsValidDeviceId extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                if (who == null) {
                    return true;
                }
                Object res = method.invoke(who, args);
                return res != null ? res : true;
            } catch (Exception e) {
                Slog.w(TAG, "IsValidDeviceId error, returning true: " + e.getMessage());
                return true;
            }
        }
    }

    @ProxyMethod("generateDeviceId")
    public static class GenerateDeviceId extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                if (isVskTarget()) {
                    return getEffectiveDeviceId();
                }
                if (who == null) {
                    return "generated_device_id_" + System.currentTimeMillis();
                }
                Object res = method.invoke(who, args);
                return res != null ? res : ("generated_device_id_" + System.currentTimeMillis());
            } catch (Exception e) {
                Slog.w(TAG, "GenerateDeviceId error, returning fallback ID: " + e.getMessage());
                return "generated_device_id_" + System.currentTimeMillis();
            }
        }
    }

    @ProxyMethod("storeDeviceId")
    public static class StoreDeviceId extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                if (who == null) {
                    return null;
                }
                return method.invoke(who, args);
            } catch (Exception e) {
                Slog.w(TAG, "StoreDeviceId error, ignoring: " + e.getMessage());
                return null;
            }
        }
    }

    @ProxyMethod("retrieveDeviceId")
    public static class RetrieveDeviceId extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                if (isVskTarget()) {
                    return getEffectiveDeviceId();
                }
                if (who == null) {
                    return "retrieved_device_id";
                }
                Object res = method.invoke(who, args);
                return res != null ? res : "retrieved_device_id";
            } catch (Exception e) {
                Slog.w(TAG, "RetrieveDeviceId error, returning fallback ID: " + e.getMessage());
                return isVskTarget() ? getEffectiveDeviceId() : "retrieved_device_id";
            }
        }
    }
}