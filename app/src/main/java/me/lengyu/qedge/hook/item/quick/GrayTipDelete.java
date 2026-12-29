package me.lengyu.qedge.hook.item.quick;

import android.app.Activity;
import android.content.Context;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewParent;

import com.tencent.qqnt.kernel.nativeinterface.MsgRecord;
import com.tencent.qqnt.kernelpublic.nativeinterface.Contact;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedHelpers;
import me.lengyu.qedge.R;
import me.lengyu.qedge.hook.annotation.HookItemAnnotation;
import me.lengyu.qedge.hook.base.BaseSwitchHookItem;
import me.lengyu.qedge.lifecycle.Parasitics;
import me.lengyu.qedge.ui.components.dialogs.RepeatMsgAction;
import me.lengyu.qedge.ui.components.dialogs.RepeatMsgActionDialog;
import me.lengyu.qedge.utils.HookUtils;
import me.lengyu.qedge.utils.LogUtils;
import me.lengyu.qedge.utils.ModuleConfig;
import me.lengyu.qedge.utils.ReflectUtils;
import me.lengyu.qedge.utils.Toasts;
import me.lengyu.qedge.utils.qq.MsgTool;
import me.lengyu.qedge.utils.qq.QQCurrentEnv;
import kotlin.Unit;

/**
 * @Author 冷雨
 * @Description 灰字消息删除：在灰字提示（加入群聊、撤回提示等）文字上挂长按，
 * 弹窗操作后调用内核 deleteMsg 删除该条本地消息。
 */
@HookItemAnnotation(
        value = "灰字消息删除",
        category = "item",
        tag = "聊天功能",
        desc = "长按灰字提示可删除该条消息"
)
public class GrayTipDelete extends BaseSwitchHookItem {

    public static final GrayTipDelete INSTANCE = new GrayTipDelete();

    private static final String TAG = "GrayTipDelete";
    private static final String KEY_ENABLE = "gray_tip_delete";

    /** 灰字提示的内容组件（普通灰字 / 撤回灰字），绑定方法签名一致 */
    private static final String[] COMPONENT_CLASSES = {
            "com.tencent.mobileqq.aio.msglist.holder.component.graptips.common.CommonGrayTipsComponent",
            "com.tencent.mobileqq.aio.msglist.holder.component.graptips.revoke.RevokeGrayTipsComponent",
            "com.tencent.mobileqq.aio.msglist.holder.component.graptips.extendcard.GrayTipsExtendCardComponent"
    };

    private static final String CLS_GRAY_TIPS_ITEM = "com.tencent.mobileqq.aio.msg.GrayTipsMsgItem";

    /** 灰字外层的气泡容器，它自己在 dispatchTouchEvent 里处理长按手势 */
    private static final String CLS_BUBBLE_PRESS =
            "com.tencent.qqnt.aio.holder.template.BubbleLayoutCompatPress";

    /** 每个宿主类的提示文字获取方法只解析一次 */
    private static final Map<Class<?>, List<Method>> grayViewMethodCache = new ConcurrentHashMap<>();
    /** 每个宿主类首次成功取到提示文字 View 的方法，之后只调它，不再逐个试 */
    private static final Map<Class<?>, Method> resolvedTipMethodCache = new ConcurrentHashMap<>();
    /** 每个宿主类的 GrayTipsMsgItem 获取方法只解析一次（负结果同样缓存） */
    private static final Map<Class<?>, Object> msgItemMethodCache = new ConcurrentHashMap<>();
    /** 每个宿主类存放 GrayTipsMsgItem 的字段只扫描一次（负结果同样缓存），避免绑定时反复 getDeclaredFields */
    private static final Map<Class<?>, Object> msgItemFieldCache = new ConcurrentHashMap<>();
    /** 已提示过缺信息的类，避免滚动时对同一类反复打日志 */
    private static final java.util.Set<Class<?>> warnedClasses = ConcurrentHashMap.newKeySet();
    private static final Object METHOD_NOT_FOUND = new Object();

    /** 长按判定状态（同屏只会有一根手指在按，单例状态即可） */
    private static View pressedView;
    private static Runnable pendingLongPress;
    private static boolean longPressFired;
    private static float downX;
    private static float downY;

    private static boolean isEnabled() {
        return ModuleConfig.INSTANCE.getBoolean(KEY_ENABLE, false);
    }

    @Override
    public void onHook() {
        try {
            ClassLoader classLoader = ReflectUtils.hostClassLoader != null
                    ? ReflectUtils.hostClassLoader
                    : GrayTipDelete.class.getClassLoader();

            for (String className : COMPONENT_CLASSES) {
                try {
                    Class<?> componentClass = XposedHelpers.findClass(className, classLoader);

                    Method bindMethod = findBindMethod(componentClass);
                    if (bindMethod != null) {
                        bindMethod.setAccessible(true);
                        HookUtils.hookAfter(bindMethod, this::onGrayTipBound);
                    } else {
                        LogUtils.e(TAG, className + " bind method not found");
                    }

                    // 状态更新回调也兜一层，避免某些消息 P1 不跑
                    Method uiStateMethod = findUiStateMethod(componentClass);
                    if (uiStateMethod != null) {
                        uiStateMethod.setAccessible(true);
                        HookUtils.hookAfter(uiStateMethod, this::onGrayTipBound);
                    }
                    // TIM 把 UI 状态方法改名了，但数据绑定方法仍以 GrayTipsMsgItem 为参数，
                    // 按参数类型挂一层，保证此时 msgItem 已写入组件。
                    for (Method dataMethod : findDataBindMethods(componentClass)) {
                        dataMethod.setAccessible(true);
                        HookUtils.hookAfter(dataMethod, this::onGrayTipBound);
                    }
                } catch (Throwable t) {
                    // TIM 等客户端可能没有某一种灰字组件，缺失时跳过，不影响其它组件
                    Throwable cause = t.getCause();
                    if (t instanceof ClassNotFoundException || cause instanceof ClassNotFoundException) {
                        continue;
                    }
                    LogUtils.e(TAG, "hook " + className + " failed: " + t);
                }
            }

            // 灰字气泡自己处理长按手势，直接 Hook 它的触摸分发来判定长按
            try {
                Class<?> bubbleClass = XposedHelpers.findClass(CLS_BUBBLE_PRESS, classLoader);
                Method dispatch = null;
                for (Method m : bubbleClass.getDeclaredMethods()) {
                    if ("dispatchTouchEvent".equals(m.getName()) && m.getParameterCount() == 1) {
                        dispatch = m;
                        break;
                    }
                }
                if (dispatch != null) {
                    dispatch.setAccessible(true);
                    HookUtils.hookBefore(dispatch, this::onBubbleTouch);
                } else {
                    LogUtils.e(TAG, "bubble dispatchTouchEvent not found");
                }
            } catch (Throwable t) {
                LogUtils.e(TAG, "hook bubble touch failed: " + t);
            }
        } catch (Throwable t) {
            LogUtils.e(TAG, "onHook error: " + t);
        }
    }

    /** P1(int, msgItem, payloads) 绑定方法 */
    private static Method findBindMethod(Class<?> componentClass) {
        for (Method method : componentClass.getDeclaredMethods()) {
            Class<?>[] params = method.getParameterTypes();
            if (params.length == 3
                    && method.getReturnType() == void.class
                    && params[0] == int.class
                    && List.class.isAssignableFrom(params[2])) {
                return method;
            }
        }
        return null;
    }

    /** handleUIState(MviUIState) 状态回调 */
    private static Method findUiStateMethod(Class<?> componentClass) {
        for (Method method : componentClass.getDeclaredMethods()) {
            if ("handleUIState".equals(method.getName()) && method.getParameterCount() == 1) {
                return method;
            }
        }
        return null;
    }

    /** 以 GrayTipsMsgItem 为唯一参数的数据绑定方法（不依赖混淆后的方法名） */
    private static List<Method> findDataBindMethods(Class<?> componentClass) {
        List<Method> result = new ArrayList<>();
        for (Method method : componentClass.getDeclaredMethods()) {
            Class<?>[] params = method.getParameterTypes();
            if (params.length == 1
                    && method.getReturnType() == void.class
                    && !java.lang.reflect.Modifier.isStatic(method.getModifiers())
                    && CLS_GRAY_TIPS_ITEM.equals(params[0].getName())) {
                result.add(method);
            }
        }
        return result;
    }

    private void onGrayTipBound(XC_MethodHook.MethodHookParam param) {
        if (!isEnabled()) return;
        try {
            Object component = param.thisObject;
            if (component == null) return;

            // 优先按返回类型找当前绑定的消息，兼容旧方法的短方法名；再退回 GrayTipsMsgItem 字段
            Object msgItem = null;
            Method msgItemMethod = getMsgItemMethod(component.getClass());
            if (msgItemMethod != null) {
                try {
                    // TIM 的撤回灰字通过静态方法把 component 传进去取 msgItem
                    if (java.lang.reflect.Modifier.isStatic(msgItemMethod.getModifiers())) {
                        msgItem = msgItemMethod.invoke(null, component);
                    } else {
                        msgItem = msgItemMethod.invoke(component);
                    }
                } catch (Throwable ignored) {
                }
            }
            if (msgItem == null) {
                msgItem = findFieldByType(component, CLS_GRAY_TIPS_ITEM);
            }
            if (msgItem == null) {
                warnOnce(component.getClass(), "msgItem is null");
                return;
            }

            Object recordObj = ReflectUtils.callMethod(msgItem, "getMsgRecord");
            if (!(recordObj instanceof MsgRecord)) {
                warnOnce(component.getClass(), "msgRecord invalid: " + recordObj);
                return;
            }
            MsgRecord record = (MsgRecord) recordObj;

            View tipView = resolveTipView(component);
            if (tipView == null) {
                warnOnce(component.getClass(), "tipView is null");
                return;
            }

            // 灰字外层是 BubbleLayoutCompatPress，把消息记录挂在气泡上，
            // 长按由 Hook 到的 dispatchTouchEvent 判定（文字自身的长按会被它吃掉）。
            ViewParent parent = tipView.getParent();
            View bubble = parent instanceof View ? (View) parent : tipView;
            Object tag = bubble.getTag(R.id.repeat_icon_tag);
            if (tag instanceof BoundRecord && ((BoundRecord) tag).record == record) return;

            bubble.setTag(R.id.repeat_icon_tag, new BoundRecord(record));
        } catch (Throwable t) {
            LogUtils.e(TAG, "onGrayTipBound failed: " + t);
        }
    }

    /** BubbleLayoutCompatPress.dispatchTouchEvent 前置：只有挂过灰字标记的气泡才处理 */
    private void onBubbleTouch(XC_MethodHook.MethodHookParam param) {
        try {
            if (!isEnabled()) return;
            Object obj = param.thisObject;
            if (!(obj instanceof View)) return;
            Object tag = ((View) obj).getTag(R.id.repeat_icon_tag);
            if (!(tag instanceof BoundRecord)) return;
            Object arg = param.args[0];
            if (!(arg instanceof MotionEvent)) return;

            MotionEvent event = (MotionEvent) arg;
            MsgRecord record = ((BoundRecord) tag).record;
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    pressedView = (View) obj;
                    downX = event.getX();
                    downY = event.getY();
                    longPressFired = false;
                    cancelPending();
                    pendingLongPress = () -> {
                        longPressFired = true;
                        showDeleteDialog(record, pressedView.getContext());
                    };
                    // QQ 的消息列表会在按住约 200ms 时拦截并把 CANCEL 发给气泡，
                    // 因此这里用更短的 150ms 判定，保证先于列表拦截触发。
                    pressedView.postDelayed(pendingLongPress, 150L);
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (!longPressFired && pressedView != null) {
                        int slop = ViewConfiguration.get(pressedView.getContext()).getScaledTouchSlop();
                        if (Math.abs(event.getX() - downX) > slop
                                || Math.abs(event.getY() - downY) > slop) {
                            cancelPending();
                        }
                    }
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    cancelPending();
                    longPressFired = false;
                    break;
                default:
                    break;
            }
        } catch (Throwable t) {
            LogUtils.e(TAG, "onBubbleTouch failed: " + t);
        }
    }

    private static void cancelPending() {
        if (pressedView != null && pendingLongPress != null) {
            pressedView.removeCallbacks(pendingLongPress);
        }
        pendingLongPress = null;
    }

    /** 取灰字提示里的文字 View（QQ Q1/z2，TIM F2/C2/V1/T1 等） */
    private static View resolveTipView(Object component) {
        Class<?> clazz = component.getClass();
        // 首次命中后固定只用那个方法，避免每次绑定把一堆取 View 的方法逐个 invoke
        Method resolved = resolvedTipMethodCache.get(clazz);
        if (resolved != null) {
            Object view = invokeQuietly(resolved, component);
            if (view instanceof View) return (View) view;
            resolvedTipMethodCache.remove(clazz);
        }
        List<Method> methods = grayViewMethodCache.get(clazz);
        if (methods == null) {
            methods = findTipViewMethods(clazz);
            for (Method method : methods) method.setAccessible(true);
            grayViewMethodCache.put(clazz, methods);
        }
        for (Method method : methods) {
            Object view = invokeQuietly(method, component);
            if (view instanceof View) {
                resolvedTipMethodCache.put(clazz, method);
                return (View) view;
            }
        }
        return null;
    }

    private static Object invokeQuietly(Method method, Object target) {
        try {
            return method.invoke(target);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void warnOnce(Class<?> clazz, String message) {
        if (warnedClasses.add(clazz)) LogUtils.w(TAG, clazz.getSimpleName() + ": " + message);
    }

    /** 当前绑定的 GrayTipsMsgItem：优先按返回类型匹配，避免依赖混淆后的短方法名 */
    private static Method getMsgItemMethod(Class<?> clazz) {
        Object cached = msgItemMethodCache.get(clazz);
        if (cached != null) return cached == METHOD_NOT_FOUND ? null : (Method) cached;

        Method found = null;
        // 1. 无参实例方法，返回 GrayTipsMsgItem
        for (Class<?> c = clazz; c != null && c != Object.class && found == null; c = c.getSuperclass()) {
            for (Method method : c.getDeclaredMethods()) {
                if (method.getParameterCount() == 0
                        && !java.lang.reflect.Modifier.isStatic(method.getModifiers())
                        && CLS_GRAY_TIPS_ITEM.equals(method.getReturnType().getName())) {
                    found = method;
                    break;
                }
            }
        }
        // 2. 静态单参方法，参数能接收 component，返回 GrayTipsMsgItem
        if (found == null) {
            for (Class<?> c = clazz; c != null && c != Object.class && found == null; c = c.getSuperclass()) {
                for (Method method : c.getDeclaredMethods()) {
                    if (java.lang.reflect.Modifier.isStatic(method.getModifiers())
                            && method.getParameterCount() == 1
                            && CLS_GRAY_TIPS_ITEM.equals(method.getReturnType().getName())
                            && method.getParameterTypes()[0].isAssignableFrom(clazz)) {
                        found = method;
                        break;
                    }
                }
            }
        }
        if (found != null) found.setAccessible(true);
        msgItemMethodCache.put(clazz, found != null ? found : METHOD_NOT_FOUND);
        return found;
    }

    private static List<Method> findTipViewMethods(Class<?> clazz) {
        // 不依赖混淆后的方法名：按返回类型找无参 View 方法，TextView/AIOMsgTextView 优先，
        // 其余 View（如根容器）作为兜底。QQ 的 Q1/z2、TIM 的 F2/C2/V1/T1 都会落到对应分组。
        List<Method> textViews = new ArrayList<>();
        List<Method> otherViews = new ArrayList<>();
        for (Class<?> c = clazz; c != null && c != Object.class; c = c.getSuperclass()) {
            for (Method method : c.getDeclaredMethods()) {
                if (method.getParameterCount() != 0
                        || java.lang.reflect.Modifier.isStatic(method.getModifiers())
                        || !View.class.isAssignableFrom(method.getReturnType())
                        || "getContext".equals(method.getName())) {
                    continue;
                }
                if (android.widget.TextView.class.isAssignableFrom(method.getReturnType())) {
                    if (!textViews.contains(method)) textViews.add(method);
                } else {
                    if (!otherViews.contains(method)) otherViews.add(method);
                }
            }
        }
        textViews.addAll(otherViews);
        return textViews;
    }

    private static Object findFieldByType(Object target, String typeName) {
        // getDeclaredFields 每次都会拷贝数组，按类缓存扫描结果，避免绑定时反复扫描
        Class<?> start = target.getClass();
        Object cached = msgItemFieldCache.get(start);
        java.lang.reflect.Field field;
        if (cached == null) {
            field = null;
            for (Class<?> c = start; c != null && c != Object.class && field == null; c = c.getSuperclass()) {
                for (java.lang.reflect.Field f : c.getDeclaredFields()) {
                    if (typeName.equals(f.getType().getName())) {
                        f.setAccessible(true);
                        field = f;
                        break;
                    }
                }
            }
            msgItemFieldCache.put(start, field != null ? field : METHOD_NOT_FOUND);
        } else {
            field = cached == METHOD_NOT_FOUND ? null : (java.lang.reflect.Field) cached;
        }
        if (field == null) return null;
        try {
            return field.get(target);
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** 长按弹窗：删除该条灰字消息 */
    private void showDeleteDialog(MsgRecord record, Context viewContext) {
        try {
            Activity hostActivity = QQCurrentEnv.getActivity();
            if (hostActivity == null && viewContext instanceof Activity) {
                hostActivity = (Activity) viewContext;
            }
            if (hostActivity == null || hostActivity.isFinishing() || hostActivity.isDestroyed()) {
                Toasts.showCustomToast("当前页面状态异常，无法打开菜单");
                return;
            }
            Parasitics.INSTANCE.ensureInitialized(hostActivity);
            try {
                Parasitics.INSTANCE.injectModuleResources(hostActivity.getResources());
            } catch (Throwable ignored) {
            }

            List<RepeatMsgAction> actions = new ArrayList<>();
            actions.add(new RepeatMsgAction("删除消息", "仅删除本地记录，不影响其他人", () -> {
                Contact contact = new Contact(
                        record.chatType,
                        record.peerUid == null ? "" : record.peerUid,
                        ""
                );
                boolean ok = MsgTool.deleteMsg(contact, Collections.singletonList(record.msgId));
                Toasts.showCustomToast(ok ? "已删除该消息" : "删除失败");
                return Unit.INSTANCE;
            }));

            new RepeatMsgActionDialog(hostActivity, "灰字消息", actions).show();
        } catch (Throwable t) {
            LogUtils.e(TAG, "showDeleteDialog failed: " + t.getMessage());
            Toasts.showCustomToast("打开菜单失败: " + t.getMessage());
        }
    }

    /** 已挂长按的消息记录，用于跳过重复绑定 */
    private static final class BoundRecord {
        final MsgRecord record;

        BoundRecord(MsgRecord record) {
            this.record = record;
        }
    }
}
