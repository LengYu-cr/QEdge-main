package me.lengyu.qedge.hook.item.system;

import android.os.SystemClock;

import com.tencent.mobileqq.data.troop.TroopInfo;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

import me.lengyu.qedge.hook.annotation.HookItemAnnotation;
import me.lengyu.qedge.hook.base.BaseSwitchHookItem;
import me.lengyu.qedge.utils.HookItemHelper;
import me.lengyu.qedge.utils.HostInfo;
import me.lengyu.qedge.utils.ReflectUtils;
import me.lengyu.qedge.utils.Toasts;

/**
 * @Author 冷雨
 * @Description 查看被封禁群聊：解除被封禁群聊无法进入查看资料的限制（仅QQ）
 */
@HookItemAnnotation(value = "查看被封禁群聊", category = "item", tag = "查看被封禁群聊", desc = "解除被封禁群聊无法进入查看资料的限制（仅QQ）")
public class AllowViewBlockedTroop extends BaseSwitchHookItem {

    public static final AllowViewBlockedTroop INSTANCE = new AllowViewBlockedTroop();

    private static final String KEY_ENABLE = "allow_view_blocked_troop";
    private static final String TROOP_INFO_CLASS = "com.tencent.mobileqq.data.troop.TroopInfo";
    private static final long TOAST_INTERVAL_MS = 2000L;
    private static long lastToastTime;

    @Override
    protected boolean onInit() {
        return HostInfo.INSTANCE.isQQ();
    }

    @Override
    protected void onHook() {
        HookItemHelper.hookAfterIfEnabled(
                this,
                KEY_ENABLE,
                TROOP_INFO_CLASS,
                "isUnreadableBlock",
                param -> {
                    Object result = param.getResult();
                    if (!Boolean.TRUE.equals(result)) return;
                    param.setResult(false);
                    long expireTime = 0L;
                    if (param.thisObject instanceof TroopInfo) {
                        try {
                            // getBlockExpireTime() 返回秒级时间戳；编译期 QQ 接口未声明，运行时反射调用
                            Object value = ReflectUtils.callMethod(param.thisObject, "getBlockExpireTime");
                            if (value instanceof Number) {
                                expireTime = ((Number) value).longValue();
                            }
                        } catch (Throwable ignored) {
                        }
                    }
                    showBlockedToast(expireTime);
                }
        );
    }

    private static void showBlockedToast(long expireTime) {
        long now = SystemClock.uptimeMillis();
        if (now - lastToastTime < TOAST_INTERVAL_MS) return;
        lastToastTime = now;
        String message = "当前群已经封禁，仅支持查看消息";
        if (expireTime > 0) {
            String time = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
                    .format(new Date(expireTime * 1000L));
            message += "，解封时间：" + time;
        } else {
            // 0 表示永久封禁
            message += "（永久封禁）";
        }
        Toasts.toast(message);
    }
}
