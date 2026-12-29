package me.lengyu.qedge.hook.item.system;

import java.lang.reflect.Method;

import me.lengyu.qedge.hook.annotation.HookItemAnnotation;
import me.lengyu.qedge.hook.base.BaseApiHookItem;
import me.lengyu.qedge.utils.HookItemHelper;

/**
 * @Author 冷雨
 * @Description 拦截 QQ 安全校验（SecUtil）：重打包检测、签名校验、APK 版本读取。
 */
@HookItemAnnotation(value = "拦截安全校验", category = "item")
public class DisableSecCheck extends BaseApiHookItem {
    public static final DisableSecCheck INSTANCE = new DisableSecCheck();
    private static final String KEY_ENABLE = "disable_sec_check";

    private static final String TARGET_CLASS = "com.tencent.mobileqq.utils.SecUtil";

    @Override
    public void loadHook() {
        Class<?> cls = HookItemHelper.loadHostClass(TARGET_CLASS);
        if (cls == null) return;

        // 1. 重打包检测 → 永远返回 false
        HookItemHelper.hookReturnConstant(this, KEY_ENABLE, findMethod(cls, "check0DayRepack", 1), false);

        // 2. 拿签名 → 返回空字节（让调用方拿不到真签名）
        HookItemHelper.hookReturnConstant(this, KEY_ENABLE, findMethod(cls, "getSign", 1), new byte[0]);

        // 3. 签名 MD5 → 返回空串
        HookItemHelper.hookReturnConstant(this, KEY_ENABLE, findMethod(cls, "getSignatureHash", 1), "");

        // 4. APK 版本读取 → 返回空串
        HookItemHelper.hookReturnConstant(this, KEY_ENABLE, findMethod(cls, "getPackageVersion", 1), "");
    }

    /**
     * 按名字 + 参数个数找方法
     */
    private Method findMethod(Class<?> clazz, String name, int paramCount) {
        for (Method m : clazz.getDeclaredMethods()) {
            if (m.getName().equals(name) && m.getParameterCount() == paramCount) {
                return m;
            }
        }
        return null;
    }
}