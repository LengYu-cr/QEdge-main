package me.lengyu.qedge.hook.item.purify;

import java.lang.reflect.Method;

import me.lengyu.qedge.hook.annotation.HookItemAnnotation;
import me.lengyu.qedge.hook.base.BaseApiHookItem;
import me.lengyu.qedge.utils.HookItemHelper;
import me.lengyu.qedge.utils.HostInfo;

/**
 * @Author 冷雨
 * @Description 屏蔽QQ秀/AI头像
 */
@HookItemAnnotation(value = "屏蔽QQ秀/AI头像", category = "item")
public class DisableAIAvatar extends BaseApiHookItem {
    public static final DisableAIAvatar INSTANCE = new DisableAIAvatar();
    private static final String KEY_ENABLE = "disable_ai_avatar";

    @Override
    public void loadHook() {
        if (!HostInfo.INSTANCE.isQQ()) return;
        Class<?> implClass = HookItemHelper.loadHostClass(
                "com.tencent.mobileqq.ai.avatar.api.impl.AIAvatarSwitchApiImpl"
        );
        if (implClass == null) return;

        // 拦截所有返回 boolean 的方法
        for (Method m : implClass.getDeclaredMethods()) {
            Class<?> returnType = m.getReturnType();
            if (returnType == boolean.class || returnType == Boolean.class) {
                HookItemHelper.hookReturnConstant(this, KEY_ENABLE, m, false);
            }
        }
    }
}