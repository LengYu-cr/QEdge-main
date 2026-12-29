package me.lengyu.qedge.hook.item.system;

import android.os.Message;

import me.lengyu.qedge.hook.annotation.HookItemAnnotation;
import me.lengyu.qedge.hook.base.BaseApiHookItem;
import me.lengyu.qedge.utils.HookItemHelper;
import me.lengyu.qedge.utils.HostInfo;

/**
 * @Author 冷雨
 * @Description 拦截 QQ WebView 的网页安全 OCR 检测（WebSecurityCheck），阻止其截图并上传识别。
 */
@HookItemAnnotation(value = "拦截网页安全检测", category = "item")
public class DisableWebSecurityCheck extends BaseApiHookItem {
    public static final DisableWebSecurityCheck INSTANCE = new DisableWebSecurityCheck();
    private static final String KEY_ENABLE = "disable_web_security_check";

    private static final String TARGET_CLASS = "com.tencent.mobileqq.webview.WebSecurityCheck";

    @Override
    public void loadHook() {
        if (!HostInfo.INSTANCE.isQQ()) return;
        // 主拦截：handleMessage 直接返回 true，跳过整个检测逻辑
        HookItemHelper.hookReturnConstant(
                this,
                KEY_ENABLE,
                TARGET_CLASS,
                "handleMessage",
                new Class[]{Message.class},
                true
        );
    }
}