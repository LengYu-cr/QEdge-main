package me.lengyu.qedge.hook.item;

import java.lang.reflect.Method;

import me.lengyu.qedge.hook.annotation.HookItemAnnotation;
import me.lengyu.qedge.hook.base.BaseSwitchHookItem;
import me.lengyu.qedge.utils.HostInfo;
import me.lengyu.qedge.utils.HookUtils;
import me.lengyu.qedge.utils.LogUtils;
import me.lengyu.qedge.utils.ModuleConfig;
import me.lengyu.qedge.utils.ReflectUtils;

/**
 * @Author 冷雨
 * @Description 查看被封禁群聊：解除被封禁群聊无法进入查看资料的限制（仅QQ）
 */
@HookItemAnnotation(value = "查看被封禁群聊", category = "item", tag = "查看被封禁群聊", desc = "解除被封禁群聊无法进入查看资料的限制（仅QQ）")
public class AllowViewBlockedTroop extends BaseSwitchHookItem {

    public static final AllowViewBlockedTroop INSTANCE = new AllowViewBlockedTroop();

    private static final String TAG = "AllowViewBlockedTroop";
    private static final String KEY_ENABLE = "allow_view_blocked_troop";
    private static final String TROOP_INFO_CLASS = "com.tencent.mobileqq.data.troop.TroopInfo";

    private static boolean isEnabled() {
        return ModuleConfig.INSTANCE.getBoolean(KEY_ENABLE, false);
    }

    @Override
    protected boolean onInit() {
        return HostInfo.INSTANCE.isQQ();
    }

    @Override
    protected void onHook() {
        try {
            ClassLoader classLoader = ReflectUtils.hostClassLoader != null
                    ? ReflectUtils.hostClassLoader
                    : AllowViewBlockedTroop.class.getClassLoader();
            Class<?> troopInfoClass = Class.forName(TROOP_INFO_CLASS, false, classLoader);
            Method method = troopInfoClass.getDeclaredMethod("isUnreadableBlock");
            method.setAccessible(true);
            HookUtils.hookBefore(method, param -> {
                if (!isEnabled()) return;
                param.setResult(false);
            });
        } catch (Throwable e) {
            LogUtils.e(TAG, "onHook error: " + e.getMessage());
        }
    }
}
