package me.lengyu.qedge.hook.item.system;

import java.lang.reflect.Method;

import me.lengyu.qedge.hook.annotation.HookItemAnnotation;
import me.lengyu.qedge.hook.base.BaseApiHookItem;
import me.lengyu.qedge.utils.HookItemHelper;
import me.lengyu.qedge.utils.HostInfo;

/**
 * @Author 冷雨
 * @Description 解锁本地QQ超级会员/VIP/SVIP，目前可用于开启QQ自带的自动语音转文字、解除表情包收藏500的限制、解除语音发送时长限制，其他的自己去测试。会员不会在主页显示。    
 */
@HookItemAnnotation(value = "解锁本地QQ超级会员", category = "item")
public class ForceVip extends BaseApiHookItem {
    public static final ForceVip INSTANCE = new ForceVip();
    private static final String KEY_ENABLE = "force_vip";

    @Override
    public void loadHook() {
        if (!HostInfo.INSTANCE.isQQ()) return;
        Class<?> vipManagerClass = HookItemHelper.loadHostClass(
                "com.tencent.mobileqq.vip.VipStatusManagerImpl"
        );
        if (vipManagerClass == null) return;

        // 所有判断方法都返回 true
        String[] methods = {"isVip", "isSVip", "isSuperQQ", "isBigClub", "isStar"};
        for (String methodName : methods) {
            HookItemHelper.hookReturnConstant(this, KEY_ENABLE, findMethod(vipManagerClass, methodName), true);
        }

        // 拦截 getPrivilegeFlags，返回所有权限: VIP(2) + SVIP(4) + SuperQQ(1) + BigClub(8) + Star(16) = 31
        HookItemHelper.hookReturnConstant(this, KEY_ENABLE, findMethod(vipManagerClass, "getPrivilegeFlags"), 31);
    }

    private Method findMethod(Class<?> clazz, String name) {
        for (Method m : clazz.getDeclaredMethods()) {
            if (m.getName().equals(name)) {
                return m;
            }
        }
        return null;
    }
}