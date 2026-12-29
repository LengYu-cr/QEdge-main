package me.lengyu.qedge.utils.qq;

import android.app.Activity;
import android.content.Context;
import android.os.Environment;
import android.os.Looper;
import com.tencent.common.app.AppInterface;
import com.tencent.common.app.BaseApplicationImpl;
import com.tencent.qqnt.kernel.api.IKernelService;
import com.tencent.qqnt.kernel.api.impl.KernelServiceImpl;
import com.tencent.mobileqq.app.QQAppInterface;
import java.util.Map;
import java.io.File;
import java.lang.reflect.Method;
import me.lengyu.qedge.utils.HostInfo;
import me.lengyu.qedge.utils.ReflectUtils;
import me.lengyu.qedge.utils.LogUtils;
import mqq.app.MobileQQ;
import com.tencent.qqnt.kernel.api.impl.MsgService;
import com.tencent.qqnt.kernel.api.impl.KernelServiceImpl;

   
/**
 * @Author 冷雨
 * @Description QQ 当前环境工具类
 */
public class QQCurrentEnv {
    public static String currentDir;
    public static String currentUin;
    public static String currentUid;
    public static String currentNickname;

    public static MsgService kernelMsgService;
    public static Object richMediaService;
    public static QQAppInterface qqAppInterface;
    /** MobileQQ 静态初始化失败的进程里，经 ActivityThread 反射兜底拿到的运行时缓存 */
    public static Object appRuntimeFallback;

    public static QQAppInterface getQQAppInterface() {
        if (qqAppInterface != null) {
            return qqAppInterface;
        }
        try {
            BaseApplicationImpl application = BaseApplicationImpl.getApplication();
            if (application != null) {
                Object app = application.peekAppRuntime();
                if (app instanceof QQAppInterface) {
                    qqAppInterface = (QQAppInterface) app;
                    return qqAppInterface;
                }
            }
        } catch (Throwable e) {
            LogUtils.e("QEdge", "getQQAppInterface via BaseApplicationImpl: " + e.getMessage());
        }
        // getAppRuntime 内部按「无副作用路径优先」取运行时，
        // MobileQQ.getMobileQQ() 只在主进程兜底，子进程不会触碰
        try {
            Object app = getAppRuntime();
            if (app instanceof QQAppInterface) {
                qqAppInterface = (QQAppInterface) app;
                return qqAppInterface;
            }
        } catch (Throwable e) {
            LogUtils.e("QEdge", "getQQAppInterface via getAppRuntime: " + e.getMessage());
        }
        return null;
    }

    public static Object getAppRuntime() {
        if (appRuntimeFallback != null) {
            return appRuntimeFallback;
        }
        // 先走无副作用的路径：BaseApplicationImpl 只是取已创建的 Application，不触发类初始化
        try {
            BaseApplicationImpl application = BaseApplicationImpl.getApplication();
            if (application != null) {
                Object app = application.peekAppRuntime();
                if (app != null) {
                    return app;
                }
            }
        } catch (Throwable e) {
            LogUtils.e("QEdge", "getAppRuntime via BaseApplicationImpl: " + e.getMessage());
        }
        // 再走 Activity 枚举：同样无副作用
        try {
            Object activityThread = Class.forName("android.app.ActivityThread")
                .getMethod("currentActivityThread").invoke(null);
            Object activities = activityThread == null ? null : ReflectUtils.getFieldValue(activityThread, "mActivities");
            if (activities instanceof Map) {
                for (Object record : ((Map) activities).values()) {
                    if (record == null) continue;
                    Activity activity = (Activity) ReflectUtils.getFieldValue(record, "activity");
                    if (activity == null) continue;
                    if (!activity.getClass().getName().startsWith("com.tencent.mobileqq")) continue;
                    Object runtime = activity.getClass().getMethod("getAppRuntime").invoke(activity);
                    if (runtime != null) {
                        appRuntimeFallback = runtime;
                        return runtime;
                    }
                }
            }
        } catch (Throwable e) {
            LogUtils.e("QEdge", "getAppRuntime via activities: " + e.getMessage());
        }
        // 最后才允许 MobileQQ.getMobileQQ()：它有静态初始化副作用，会抢跑 QQ 自己的
        // 初始化序列，在 :privileged_process1 等子进程里曾把进程搞崩
        // (MonitorSocketStat NPE → FATAL)，因此只限 QQ 主进程使用；
        // 且只有主线程才允许 waitAppRuntime()——后台线程调用会在该线程同步执行
        // MobileQQ.doInit/createNewRuntime，把 AppRuntime 初始化抢跑到非主线程、打乱启动时序
        if (isQQMainProcess()) {
            try {
                MobileQQ mobileQQ = MobileQQ.getMobileQQ();
                if (mobileQQ != null) {
                    Object appRuntime = mobileQQ.peekAppRuntime();
                    if (appRuntime == null && Looper.myLooper() == Looper.getMainLooper()) {
                        appRuntime = mobileQQ.waitAppRuntime();
                    }
                    if (appRuntime != null) {
                        return appRuntime;
                    }
                }
            } catch (Throwable e) {
                LogUtils.e("QEdge", "getAppRuntime: " + e.getMessage());
            }
        }
        return null;
    }

    /** 是否 QQ 主进程：子进程(:xxx)禁止触碰 MobileQQ 的静态初始化 */
    private static boolean isQQMainProcess() {
        try {
            String processName = (String) Class.forName("android.app.ActivityThread")
                .getMethod("currentProcessName").invoke(null);
            if (processName == null) {
                processName = (String) Class.forName("android.app.Application")
                    .getMethod("getProcessName").invoke(null);
            }
            return processName == null || !processName.contains(":");
        } catch (Throwable e) {
            return false;
        }
    }

    public static Object getRichMediaService() {
        if (richMediaService != null) {
            return richMediaService;
        }
        try {
            QQAppInterface appInterface = getQQAppInterface();
            if (appInterface == null) {
                return null;
            }
            // 从运行时取 QQ 已创建的内核服务，不是 new
            Object kernelService = appInterface.getRuntimeService(IKernelService.class, "");
            if (kernelService == null) {
                return null;
            }
            // getRichMediaService 方法名各版本稳定(IKernelService 接口方法),但运行时真实返回
            // 类型是混淆类 com.tencent.qqnt.kernel.api.ai,stub 声明为 Object,直接调用会因返回
            // 类型签名不匹配报 No virtual method,故按稳定方法名反射调用以规避返回类型变动
            Method method = ReflectUtils.findMethod(kernelService.getClass(), "getRichMediaService");
            if (method == null) {
                LogUtils.e("QQCurrentEnv", "[getRichMediaService] method not found");
                return null;
            }
            richMediaService = method.invoke(kernelService);

            return richMediaService;
        } catch (Throwable e) {
            LogUtils.e("QQCurrentEnv", "[getRichMediaService] error: " + e.getMessage());
            return null;
        }
    }

    public static Object fileAssistantService;
    public static Object getFileAssistantService() {
        if (fileAssistantService != null) {
            return fileAssistantService;
        }
        try {
            QQAppInterface appInterface = getQQAppInterface();
            if (appInterface == null) {
                return null;
            }
            // 从运行时取 QQ 已创建的内核服务，不是 new
            Object kernelService = appInterface.getRuntimeService(IKernelService.class, "");
            if (kernelService == null) {
                return null;
            }
            // getFileAssistantService 方法名各版本稳定(IKernelService 接口方法)，但运行时真实返回
            // 类型是混淆类 com.tencent.qqnt.kernel.api.s，stub 声明为 Object，直接调用会因返回
            // 类型签名不匹配报 No virtual method，故按稳定方法名反射调用以规避返回类型变动。
            Method method = ReflectUtils.findMethod(kernelService.getClass(), "getFileAssistantService");
            if (method == null) {
                LogUtils.e("QQCurrentEnv", "[getFileAssistantService] method not found");
                return null;
            }
            fileAssistantService = method.invoke(kernelService);
            return fileAssistantService;
        } catch (Throwable e) {
            LogUtils.e("QQCurrentEnv", "[getFileAssistantService] error: " + e.getMessage());
            return null;
        }
    }

    public static MsgService getKernelMsgService() {
        if (kernelMsgService != null) {
            return kernelMsgService;
        }
        try {
            QQAppInterface appInterface = getQQAppInterface();
            if (appInterface == null) {
                return null;
            }
            // 从运行时取 QQ 已创建的内核服务，不是 new
            KernelServiceImpl kernelService = (KernelServiceImpl)
            appInterface.getRuntimeService(IKernelService.class, "");
            kernelMsgService = kernelService.getMsgService(); 

            return kernelMsgService;
        } catch (Throwable e) {
            LogUtils.e("QQCurrentEnv", "[getKernelMsgService] error: " + e.getMessage());
            return null;
        }
    }


    public static Activity getActivity() {
        try {
            Class<?> activityThreadClass = Class.forName("android.app.ActivityThread");
            Object activityThread = activityThreadClass.getMethod("currentActivityThread", new Class[0]).invoke(null, new Object[0]);
            Object activities = ReflectUtils.getFieldValue(activityThread, "mActivities");
            if (activities instanceof Map) {
                for (Object record : ((Map) activities).values()) {
                    if (record != null) {
                        Boolean paused = (Boolean) ReflectUtils.getFieldValue(record, "paused");
                        if (paused == null || !paused) {
                            Activity activity = (Activity) ReflectUtils.getFieldValue(record, "activity");
                            if (activity != null) {
                                return activity;
                            }
                        }
                    }
                }
            }
        } catch (Throwable e) {
            LogUtils.e("QEdge", "getActivity: " + e.getMessage());
        }
        return null;
    }

    

    public static String getCurrentUin() {
        if (currentUin != null) {
            return currentUin;
        }
        try {
            Object app = getAppRuntime();
            if (app != null) {
                Object uinObj = ReflectUtils.callMethod(app, "getCurrentAccountUin");
                if (uinObj != null) {
                    currentUin = uinObj.toString();
                }
                if (currentUin == null || currentUin.isEmpty()) {
                    uinObj = ReflectUtils.callMethod(app, "getAccount");
                    if (uinObj != null) {
                        currentUin = uinObj.toString();
                    }
                }
                if (currentUin == null || currentUin.isEmpty()) {
                    uinObj = ReflectUtils.callMethod(app, "getAccountUin");
                    if (uinObj != null) {
                        currentUin = uinObj.toString();
                    }
                }
                if (currentUin == null || currentUin.isEmpty()) {
                    uinObj = ReflectUtils.getFieldValue(app, "currentUin");
                    if (uinObj != null) {
                        currentUin = uinObj.toString();
                    }
                }
            }
            // 账号还没就绪时不缓存空值，否则这次取不到会一直返回空
            if (currentUin != null && currentUin.isEmpty()) {
                currentUin = null;
            }
            return currentUin == null ? "" : currentUin;
        } catch (Throwable e) {
            LogUtils.e("QEdge", "getCurrentUin: " + e.getMessage());
        }
        return "";
    }

    public static String getCookieUin() {
        String uin = getCurrentUin();
        if (uin == null || uin.isEmpty()) {
            return "o0000000000";
        }

        if (uin.length() >= 10) {
            return "o" + uin;
        }

        return "o" + String.format("%010d", Long.parseLong(uin));
    }

    public static String getCurrentUid() {
        if (currentUid != null) {
            return currentUid;
        }
        try {
            Object app = getAppRuntime();
            if (app != null) {
                Object uidObj = ReflectUtils.callMethod(app, "getCurrentUid");
                if (uidObj != null) {
                    currentUid = uidObj.toString();
                    return currentUid;
                }
                uidObj = ReflectUtils.getFieldValue(app, "currentUid");
                if (uidObj != null) {
                    currentUid = uidObj.toString();
                    return currentUid;
                }
            }
        } catch (Throwable e) {
            LogUtils.e("QEdge", "getCurrentUid: " + e.getMessage());
        }
        return currentUid;
    }

    public static String getCurrentName() {
        if (currentNickname != null) {
            return currentNickname;
        }
        try {
            Object app = getAppRuntime();
            if (app != null) {
                Object nameObj = ReflectUtils.callMethod(app, "getCurrentNickname");
                if (nameObj != null) {
                    currentNickname = nameObj.toString();
                    return currentNickname;
                }
            }
        } catch (Throwable e) {
            LogUtils.e("QEdge", "getCurrentName: " + e.getMessage());
        }
        return currentNickname;
    }

    public static void reset() {
        currentUin = null;
        currentUid = null;
        currentNickname = null;
        qqAppInterface = null;
        kernelMsgService = null;
    }

    public static String getCurrentDir() {
        if (currentDir != null) {
            return currentDir;
        }
        currentDir = HostInfo.getModuleDataPath();
        File dir = new File(currentDir);
        if (!dir.exists()) {
            dir.mkdirs();
        }
        return currentDir;
    }

    public static Object getGlobalPreference() {
        try {
            QQAppInterface appInterface = getQQAppInterface();
            if (appInterface != null) {
                return appInterface.getGlobalPreference();
            }
            return null;
        } catch (Throwable e) {
            LogUtils.e("QEdge", "getGlobalPreference: " + e.getMessage());
            return null;
        }
    }

    public static String getLocalPath() {
        return Environment.getExternalStorageDirectory().getPath()+"/";
    }

    public static String getHostPath() {
        Context context = HostInfo.getContext();
        if (context == null) {
            return getLocalPath() + "Android/data/com.tencent.mobileqq/";
        }
        return getLocalPath() + "Android/data/" + context.getPackageName() + "/";
    }
    

    public static String getMediaPath() {
        Context context = HostInfo.getContext();
        if (context == null) {
            return getLocalPath() + "Android/media/com.tencent.mobileqq/";
        }
        return getLocalPath() + "Android/media/" + context.getPackageName() + "/";
    }
    
}