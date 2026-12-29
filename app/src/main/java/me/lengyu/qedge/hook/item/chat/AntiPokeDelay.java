package me.lengyu.qedge.hook.item.chat;

import java.lang.reflect.Method;

import com.tencent.mobileqq.paiyipai.PaiYiPaiHandler;
import me.lengyu.qedge.hook.annotation.HookItemAnnotation;
import me.lengyu.qedge.hook.base.BaseApiHookItem;
import me.lengyu.qedge.utils.HookItemHelper;
import me.lengyu.qedge.utils.LogUtils;

/**
 * @Author 冷雨
 * @Description 取消拍一拍时间限制
 */
@HookItemAnnotation(value = "取消拍一拍时间限制", category = "item")
public class AntiPokeDelay extends BaseApiHookItem {
    public static final AntiPokeDelay INSTANCE = new AntiPokeDelay();
    private static final String TAG = "AntiPokeDelay";
    private static final String KEY_ENABLE = "anti_poke_delay";

    @Override
    public void loadHook() {
        Method targetMethod = null;
        try {
            for (Method method : PaiYiPaiHandler.class.getDeclaredMethods()) {
                if (method.getReturnType().equals(boolean.class)) {
                    targetMethod = method;
                    break;
                }
            }
        } catch (Exception e) {
            LogUtils.e(TAG, "loadHook: findMethod failed " + e.getMessage());
            return;
        }
        HookItemHelper.hookReturnConstant(this, KEY_ENABLE, targetMethod, true);
    }
}
