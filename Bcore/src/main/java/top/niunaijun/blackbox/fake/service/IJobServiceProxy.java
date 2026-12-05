package top.niunaijun.blackbox.fake.service;

import android.app.job.JobInfo;
import android.content.Context;
import android.os.IBinder;

import java.lang.reflect.Method;

import black.android.app.job.BRIJobSchedulerStub;
import black.android.os.BRServiceManager;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;
import top.niunaijun.blackbox.utils.Slog;

public class IJobServiceProxy extends BinderInvocationStub {
    public static final String TAG = "JobServiceStub";

    public IJobServiceProxy() {
        super(BRServiceManager.get().getService(Context.JOB_SCHEDULER_SERVICE));
    }

    @Override
    protected Object getWho() {
        IBinder jobScheduler = BRServiceManager.get().getService("jobscheduler");
        return BRIJobSchedulerStub.get().asInterface(jobScheduler);
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        replaceSystemService(Context.JOB_SCHEDULER_SERVICE);
    }

    @ProxyMethod("schedule")
    public static class Schedule extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                if (args == null || args.length == 0 || args[0] == null) {
                    return 0;
                }
                if (!(args[0] instanceof JobInfo)) {
                    for (int i = 0; i < args.length; i++) {
                        if (args[i] instanceof JobInfo) {
                            JobInfo proxyJobInfo = BlackBoxCore.getBJobManager().schedule((JobInfo) args[i]);
                            if (proxyJobInfo != null) {
                                args[i] = proxyJobInfo;
                            }
                            break;
                        }
                    }
                    return method.invoke(who, args);
                }

                JobInfo jobInfo = (JobInfo) args[0];
                JobInfo proxyJobInfo = BlackBoxCore.getBJobManager().schedule(jobInfo);
                if (proxyJobInfo != null) {
                    args[0] = proxyJobInfo;
                }
                return method.invoke(who, args);
            } catch (Throwable e) {
                Slog.w(TAG, "Schedule handled safely: " + e.getMessage());
                return 0;
            }
        }
    }

    @ProxyMethod("cancel")
    public static class Cancel extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                if (args != null && args.length > 0 && args[0] instanceof Integer) {
                    BlackBoxCore.getBJobManager().cancel(
                            BlackBoxCore.get().getCurrentAppPackage(),
                            (Integer) args[0]
                    );
                }
                return method.invoke(who, args);
            } catch (Throwable e) {
                Slog.w(TAG, "Cancel ignored error: " + e.getMessage());
                return null;
            }
        }
    }

    @ProxyMethod("cancelAll")
    public static class CancelAll extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                BlackBoxCore.getBJobManager().cancelAll(BlackBoxCore.get().getCurrentAppPackage());
                return method.invoke(who, args);
            } catch (Throwable e) {
                Slog.w(TAG, "CancelAll ignored error: " + e.getMessage());
                return null;
            }
        }
    }

    @ProxyMethod("enqueue")
    public static class Enqueue extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                if (args != null && args.length > 0 && args[0] instanceof JobInfo) {
                    JobInfo proxyJobInfo = BlackBoxCore.getBJobManager().schedule((JobInfo) args[0]);
                    if (proxyJobInfo != null) {
                        args[0] = proxyJobInfo;
                    }
                }
                return method.invoke(who, args);
            } catch (Throwable e) {
                Slog.w(TAG, "Enqueue handled safely: " + e.getMessage());
                return 0;
            }
        }
    }
}
