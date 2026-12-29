package me.lengyu.qedge.hook.item.system;

import android.content.Context;
import android.text.TextUtils;
import android.view.View;
import android.widget.Toast;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

import me.lengyu.qedge.hook.annotation.HookItemAnnotation;
import me.lengyu.qedge.hook.base.BaseApiHookItem;
import me.lengyu.qedge.utils.HookUtils;
import me.lengyu.qedge.utils.HostInfo;
import me.lengyu.qedge.utils.LogUtils;
import me.lengyu.qedge.utils.ModuleConfig;
import me.lengyu.qedge.utils.ReflectUtils;
import me.lengyu.qedge.utils.Toasts;

@HookItemAnnotation(value = "强制模块Toast", category = "item")
public class ForceModuleToast extends BaseApiHookItem {
    public static final ForceModuleToast INSTANCE = new ForceModuleToast();
    private static final String TAG = "ForceModuleToast";

    private static final String TARGET_CLASS = "com.tencent.mobileqq.widget.QQToast";

    // show() 返回 Toast，调用方可能直接使用返回值，这里用占位 Toast 顶替，避免返回 null 引发 NPE
    private static Toast sPlaceholderToast;

    private static boolean isEnabled() {
        return ModuleConfig.INSTANCE.getBoolean("force_module_toast", false);
    }

    @Override
    public void loadHook() {
        try {
            Class<?> cls = ReflectUtils.hostClassLoader.loadClass(TARGET_CLASS);

            Field msgField = findMessageField(cls);
            if (msgField == null) {
                LogUtils.e(TAG, "找不到 message 字段");
                return;
            }
            msgField.setAccessible(true);
            final Field finalMsgField = msgField;

            int count = 0;
            for (Method m : cls.getDeclaredMethods()) {
                if (!"show".equals(m.getName())) continue;
                if (m.getParameterCount() > 1) continue;
                if (!Toast.class.isAssignableFrom(m.getReturnType())) continue;

                m.setAccessible(true);
                HookUtils.hookBefore(m, param -> {
                    if (!isEnabled()) return;

                    String msg = readMessage(param.thisObject, finalMsgField);
                    if (!TextUtils.isEmpty(msg)) {
                        Toasts.toast(msg);
                    }
                    param.setResult(placeholderToast());
                });
                count++;
            }
            if (count == 0) {
                LogUtils.e(TAG, "没有找到可 hook 的 show 方法");
            }
        } catch (Throwable t) {
            LogUtils.e(TAG, "loadHook: " + t);
        }
    }

    /**
     * QQToast 里有 public static final String TAG = "QQToast"，它同样是 CharSequence，
     * 且在 dex 中排在 message 之前，所以必须排除静态字段，并优先按字段名精确匹配
     */
    private static Field findMessageField(Class<?> cls) {
        Field fallback = null;
        for (Field f : cls.getDeclaredFields()) {
            if (Modifier.isStatic(f.getModifiers()) || f.isSynthetic()) continue;
            if (!CharSequence.class.isAssignableFrom(f.getType())) continue;
            if ("message".equals(f.getName())) return f;
            if (fallback == null) fallback = f;
        }
        return fallback;
    }

    private static String readMessage(Object self, Field field) {
        try {
            Object value = field.get(self);
            return value == null ? null : value.toString();
        } catch (Throwable t) {
            LogUtils.e(TAG, "读取 message 出错: " + t);
            return null;
        }
    }

    private static Toast placeholderToast() {
        if (sPlaceholderToast == null) {
            Context context = HostInfo.getHostContext();
            if (context == null) return null;
            Toast toast = new Toast(context);
            toast.setView(new View(context));
            toast.setDuration(Toast.LENGTH_SHORT);
            sPlaceholderToast = toast;
        }
        return sPlaceholderToast;
    }
}
