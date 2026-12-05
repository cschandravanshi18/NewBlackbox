package top.niunaijun.blackbox.fake.service;

import java.lang.reflect.Method;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.fake.hook.ClassInvocationStub;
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

    private static String getEffectiveAndroidId() {
        String activeSsaid = CustomUuidHook.getActiveSsaid(BlackBoxCore.getContext());
        if (activeSsaid != null && !activeSsaid.isEmpty()) {
            return activeSsaid;
        }
        return "0000000000000000";
    }

    private static boolean isIdKey(String key) {
        if (key == null) return false;
        String lower = key.toLowerCase();
        return lower.equals("android_id") || lower.equals("secure_id");
    }

    @ProxyMethod("getAndroidId")
    public static class GetAndroidId extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                Slog.d(TAG, "AndroidId: Returning unified SSAID");
                return getEffectiveAndroidId();
            } catch (Exception e) {
                Slog.w(TAG, "AndroidId: GetAndroidId error", e);
                return getEffectiveAndroidId();
            }
        }
    }

    @ProxyMethod("getString")
    public static class GetString extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                if (args != null && args.length > 0 && args[0] instanceof String) {
                    String key = (String) args[0];
                    if (isIdKey(key)) {
                        return getEffectiveAndroidId();
                    }
                }
                return (who != null) ? method.invoke(who, args) : null;
            } catch (Exception e) {
                Slog.w(TAG, "AndroidId: GetString error", e);
                return (who != null) ? method.invoke(who, args) : getEffectiveAndroidId();
            }
        }
    }

    @ProxyMethod("get")
    public static class Get extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                if (args != null && args.length > 0 && args[0] instanceof String) {
                    String key = (String) args[0];
                    if (isIdKey(key)) {
                        return getEffectiveAndroidId();
                    }
                }
                return (who != null) ? method.invoke(who, args) : null;
            } catch (Exception e) {
                Slog.w(TAG, "AndroidId: Get error", e);
                return (who != null) ? method.invoke(who, args) : getEffectiveAndroidId();
            }
        }
    }
}
