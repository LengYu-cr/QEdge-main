package me.lengyu.qedge.hook.item.quick;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

import me.lengyu.qedge.hook.annotation.HookItemAnnotation;
import me.lengyu.qedge.hook.base.BaseSwitchHookItem;
import me.lengyu.qedge.utils.HookUtils;
import me.lengyu.qedge.utils.LogUtils;
import me.lengyu.qedge.utils.ModuleConfig;
import me.lengyu.qedge.utils.ReflectUtils;

/**
 * @Author 冷雨
 * @Description 自定义群地点：把修改群地点页面右侧的"清除地点"按钮改为"自定义"，
 * 点击不再弹原生清除确认框，改为弹 GroupLocationDialog 输入弹窗，
 * 输入内容直接保存，留空保存则清除群地点。
 */
@HookItemAnnotation(
        value = "自定义群地点",
        category = "item",
        tag = "群功能",
        desc = "群地点页面右侧按钮改为自定义输入，留空保存可清除"
)
public class GroupLocationEdit extends BaseSwitchHookItem {

    public static final GroupLocationEdit INSTANCE = new GroupLocationEdit();

    private static final String TAG = "GroupLocationEdit";
    private static final String KEY_ENABLE = "group_location_edit";
    private static final String ACTIVITY_CLASS = "com.tencent.mobileqq.troop.activity.TroopLocationModifyActivity";
    private static final String NAV_BAR_CLASS = "com.tencent.mobileqq.widget.navbar.NavBarCommon";
    /** onItemSelect 的 index：1=返回键，2=右侧"清除地点"按钮（见 smali 分支） */
    private static final int RIGHT_BUTTON_INDEX = 2;

    private static boolean isEnabled() {
        return ModuleConfig.INSTANCE.getBoolean(KEY_ENABLE, false);
    }

    @Override
    public void onHook() {
        try {
            ClassLoader classLoader = ReflectUtils.hostClassLoader != null
                    ? ReflectUtils.hostClassLoader
                    : GroupLocationEdit.class.getClassLoader();

            hookLifecycle(classLoader);
            hookRightButton(classLoader);
        } catch (Throwable t) {
            LogUtils.e(TAG, "onHook error: " + t);
        }
    }

    /** doOnCreate after：把右侧按钮文字从"清除地点"改成"自定义" */
    private void hookLifecycle(ClassLoader classLoader) throws Exception {
        Class<?> cls = Class.forName(ACTIVITY_CLASS, false, classLoader);
        Method lifecycle = findLifecycleMethod(cls);
        if (lifecycle == null) {
            LogUtils.e(TAG, "onCreate/doOnCreate not found");
            return;
        }
        lifecycle.setAccessible(true);
        HookUtils.hookAfter(lifecycle, param -> {
            if (!isEnabled()) return;
            if (param.thisObject == null || !ACTIVITY_CLASS.equals(param.thisObject.getClass().getName())) return;
            try {
                renameRightButton((Activity) param.thisObject);
            } catch (Throwable t) {
                LogUtils.e(TAG, "renameRightButton failed: " + t);
            }
        });
    }

    /** 拦截右侧按钮回调：跳过原清除 ActionSheet，改弹自定义输入弹窗 */
    private void hookRightButton(ClassLoader classLoader) throws Exception {
        Class<?> callbackCls = Class.forName(ACTIVITY_CLASS + "$a", false, classLoader);
        Method select = callbackCls.getDeclaredMethod("onItemSelect", View.class, int.class);
        select.setAccessible(true);
        Field activityField = callbackCls.getDeclaredField("d");
        activityField.setAccessible(true);

        HookUtils.hookBefore(select, param -> {
            if (!isEnabled()) return;
            if (param.args == null || param.args.length < 2) return;
            if (!(param.args[1] instanceof Integer) || (Integer) param.args[1] != RIGHT_BUTTON_INDEX) return;
            // 跳过原"清除地点"ActionSheet
            param.setResult(null);
            try {
                Activity activity = (Activity) activityField.get(param.thisObject);
                if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
                String troopUin = activity.getIntent() != null
                        ? activity.getIntent().getStringExtra("troopUin") : null;
                if (troopUin == null || troopUin.isEmpty()) return;
                String current = activity.getIntent().getStringExtra("troopLocation");
                GroupLocationDialog.show(activity, troopUin, current);
            } catch (Throwable t) {
                LogUtils.e(TAG, "show dialog failed: " + t);
            }
        });
    }

    /** 遍历视图树找 NavBarCommon，重设右侧按钮文字 */
    private static void renameRightButton(Activity activity) throws Exception {
        View decor = activity.getWindow().getDecorView();
        Class<?> navBarCls = Class.forName(NAV_BAR_CLASS, false, activity.getClassLoader());
        View navBar = findViewOfType(decor, navBarCls);
        if (navBar == null) {
            LogUtils.w(TAG, "NavBarCommon not found");
            return;
        }
        navBarCls.getMethod("setRightButton", String.class).invoke(navBar, "自定义");
    }

    private static View findViewOfType(View view, Class<?> type) {
        if (type.isInstance(view)) return view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = findViewOfType(group.getChildAt(i), type);
                if (found != null) return found;
            }
        }
        return null;
    }

    /** 优先 doOnCreate(Bundle)，否则取类层级里最靠下的 onCreate(Bundle) */
    private static Method findLifecycleMethod(Class<?> cls) {
        Method onCreate = null;
        for (Class<?> c = cls; c != null && c != Object.class; c = c.getSuperclass()) {
            for (Method m : c.getDeclaredMethods()) {
                if (m.getParameterCount() != 1 || m.getParameterTypes()[0] != Bundle.class) continue;
                if ("doOnCreate".equals(m.getName())) return m;
                if ("onCreate".equals(m.getName()) && onCreate == null) onCreate = m;
            }
        }
        return onCreate;
    }
}
