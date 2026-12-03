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

public class AndroidIdProxy extends ClassInvocationStub {
    public static final String TAG = "AndroidIdProxy";

    public AndroidIdProxy() {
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

    private static String generateMockAndroidId() {
        return Long.toHexString(UUID.randomUUID().getMostSignificantBits())
                + Long.toHexString(UUID.randomUUID().getLeastSignificantBits());
    }

    private static long generateMockAndroidIdLong() {
        return UUID.randomUUID().getMostSignificantBits();
    }

    private static String getEffectiveAndroidId() {
        if (isVskTarget()) {
            String customUuid = CustomUuidHook.getSavedCustomUuid();
            if (customUuid != null && !customUuid.isEmpty()) {
                String hexOnly = customUuid.replace("-", "").trim();
                if (hexOnly.length() >= 16) {
                    return hexOnly.substring(0, 16).toLowerCase();
                }
                return customUuid;
            }
        }
        return generateMockAndroidId();
    }

    private static boolean isIdKey(String key) {
        if (key == null) return false;
        String lower = key.toLowerCase();
        return lower.contains("android_id") ||
                lower.contains("secure_id") ||
                lower.contains("device_id") ||
                lower.contains("uuid");
    }

    @ProxyMethod("getAndroidId")
    public static class GetAndroidId extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                if (isVskTarget()) {
                    String customUuid = CustomUuidHook.getSavedCustomUuid();
                    if (customUuid != null && !customUuid.isEmpty()) {
                        return getEffectiveAndroidId();
                    }
                }
                Object result = (who != null) ? method.invoke(who, args) : null;
                if (result == null || "0".equals(result.toString()) || "".equals(result.toString())) {
                    return generateMockAndroidId();
                }
                return result;
            } catch (Exception e) {
                Slog.w(TAG, "AndroidId: GetAndroidId error, returning effective ID", e);
                return getEffectiveAndroidId();
            }
        }
    }

    @ProxyMethod("getString")
    public static class GetString extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                if (isVskTarget() && args != null && args.length > 0 && args[0] instanceof String) {
                    String key = (String) args[0];
                    if (isIdKey(key)) {
                        String customUuid = CustomUuidHook.getSavedCustomUuid();
                        if (customUuid != null && !customUuid.isEmpty()) {
                            return getEffectiveAndroidId();
                        }
                    }
                }
                Object result = (who != null) ? method.invoke(who, args) : null;
                if (args != null && args.length > 0 && args[0] instanceof String) {
                    String key = (String) args[0];
                    if (isIdKey(key) && (result == null || "0".equals(result.toString()) || "".equals(result.toString()))) {
                        return generateMockAndroidId();
                    }
                }
                return result;
            } catch (Exception e) {
                Slog.w(TAG, "AndroidId: GetString error", e);
                return (who != null) ? method.invoke(who, args) : getEffectiveAndroidId();
            }
        }
    }

    @ProxyMethod("getLong")
    public static class GetLong extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                Object result = (who != null) ? method.invoke(who, args) : null;
                if (args != null && args.length > 0 && args[0] instanceof String) {
                    String key = (String) args[0];
                    if (isIdKey(key) && (result == null || ((Number) result).longValue() == 0)) {
                        return generateMockAndroidIdLong();
                    }
                }
                return result;
            } catch (Exception e) {
                Slog.w(TAG, "AndroidId: GetLong error", e);
                return generateMockAndroidIdLong();
            }
        }
    }

    @ProxyMethod("get")
    public static class Get extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                if (isVskTarget() && args != null && args.length > 0 && args[0] instanceof String) {
                    String key = (String) args[0];
                    if (isIdKey(key)) {
                        String customUuid = CustomUuidHook.getSavedCustomUuid();
                        if (customUuid != null && !customUuid.isEmpty()) {
                            return getEffectiveAndroidId();
                        }
                    }
                }
                Object result = (who != null) ? method.invoke(who, args) : null;
                if (args != null && args.length > 0 && args[0] instanceof String) {
                    String key = (String) args[0];
                    if (isIdKey(key) && (result == null || "0".equals(result.toString()) || "".equals(result.toString()))) {
                        return generateMockAndroidId();
                    }
                }
                return result;
            } catch (Exception e) {
                Slog.w(TAG, "AndroidId: Get error", e);
                return (who != null) ? method.invoke(who, args) : getEffectiveAndroidId();
            }
        }
    }

    @ProxyMethod("read")
    public static class Read extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                if (isVskTarget() && args != null && args.length > 0 && args[0] instanceof String) {
                    String key = (String) args[0];
                    if (isIdKey(key)) {
                        String customUuid = CustomUuidHook.getSavedCustomUuid();
                        if (customUuid != null && !customUuid.isEmpty()) {
                            return getEffectiveAndroidId();
                        }
                    }
                }
                Object result = (who != null) ? method.invoke(who, args) : null;
                if (args != null && args.length > 0 && args[0] instanceof String) {
                    String key = (String) args[0];
                    if (isIdKey(key) && (result == null || "0".equals(result.toString()) || "".equals(result.toString()))) {
                        return generateMockAndroidId();
                    }
                }
                return result;
            } catch (Exception e) {
                Slog.w(TAG, "AndroidId: Read error", e);
                return (who != null) ? method.invoke(who, args) : getEffectiveAndroidId();
            }
        }
    }
}