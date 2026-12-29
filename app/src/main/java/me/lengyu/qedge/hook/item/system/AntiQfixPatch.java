package me.lengyu.qedge.hook.item.system;

import java.lang.reflect.Method;

import me.lengyu.qedge.hook.annotation.HookItemAnnotation;
import me.lengyu.qedge.hook.base.BaseApiHookItem;
import me.lengyu.qedge.utils.HookItemHelper;
import me.lengyu.qedge.utils.LogUtils;

/**
 * @Author 冷雨
 * @Description 禁用QQ修复补丁
 */
@HookItemAnnotation(value = "禁用QQ修复补丁", category = "item")
public class AntiQfixPatch extends BaseApiHookItem {
    public static final AntiQfixPatch INSTANCE = new AntiQfixPatch();
    private static final String TAG = "AntiQfixPatch";
    private static final String KEY_ENABLE = "anti_qfix_patch";

    @Override
    public void loadHook() {
        // 收集所有 getRedirector 重载(1参数、2参数)，全部禁用
        Class<?> cls = HookItemHelper.loadHostClass("com.tencent.mobileqq.qfix.redirect.PatchRedirectCenter");
        if (cls == null) return;

        int count = 0;
        for (Method method : cls.getDeclaredMethods()) {
            if (method.getName().equals("getRedirector")) {
                HookItemHelper.hookReturnConstant(this, KEY_ENABLE, method, null);
                count++;
            }
        }
        if (count == 0) {
            LogUtils.e(TAG, "loadHook: 未找到 getRedirector 方法, hook failed");
        }
    }
}
