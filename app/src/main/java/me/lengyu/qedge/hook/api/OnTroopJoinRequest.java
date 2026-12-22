package me.lengyu.qedge.hook.api;

import com.tencent.mobileqq.app.QQAppInterface;
import com.tencent.mobileqq.data.Card;
import com.tencent.qqnt.kernel.api.IKernelService;
import com.tencent.qqnt.kernel.nativeinterface.IKernelGroupListener;
import com.tencent.qqnt.kernel.nativeinterface.IKernelGroupService;
import com.tencent.qqnt.kernel.nativeinterface.IQQNTWrapperSession;

import me.lengyu.qedge.common.ModuleScope;
import me.lengyu.qedge.hook.annotation.HookItemAnnotation;
import me.lengyu.qedge.hook.base.BaseApiHookItem;
import me.lengyu.qedge.hook.base.Listener;
import me.lengyu.qedge.plugin.bean.JoinRequestData;
import me.lengyu.qedge.utils.LogUtils;
import me.lengyu.qedge.utils.ReflectUtils;
import me.lengyu.qedge.utils.qq.FriendTool;
import me.lengyu.qedge.utils.qq.ExtraTool;
import me.lengyu.qedge.utils.qq.QQCurrentEnv;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * @Author 冷雨
 * @Description 监听入群申请 / 邀请入群待审批（审批前，供管理员脚本使用）
 *
 * 走 NT 内核 IKernelGroupListener 的群通知回调，只上报未处理的
 *   REQUESTJOINNEEDADMINISTRATORPASS（主动申请加群）
 *   INVITEDNEEDADMINISTRATORPASS（邀请入群需管理员审核，含"对方已接受邀请，等待审核"）
 * 已同意 / 已拒绝 / 已忽略等状态更新不再上报。
 */
@HookItemAnnotation(value = "监听入群申请", category = "api")
public class OnTroopJoinRequest extends BaseApiHookItem<OnTroopJoinRequest.TroopJoinRequestListener> {

    private static final String TAG = "OnTroopJoinRequest";
    private static final String NATIVE_PKG = "com.tencent.qqnt.kernel.nativeinterface.";

    /** 需要管理员处理的申请类型 */
    private static final Set<String> PENDING_TYPES = new HashSet<>(Arrays.asList(
            "REQUESTJOINNEEDADMINISTRATORPASS", "INVITEDNEEDADMINISTRATORPASS"));
    /** 已处理的状态：同意 / 拒绝 / 忽略 / 已处理 */
    private static final Set<String> HANDLED_STATUS = new HashSet<>(Arrays.asList(
            "KAGREED", "KREFUSED", "KIGNORED", "KHANDLED"));

    public static final OnTroopJoinRequest INSTANCE = new OnTroopJoinRequest();

    /** 待审批通知缓存 seq -> GroupNotifyMsg，同意/拒绝时从这里取 operateTransInfo */
    private static final Map<Long, Object> pending = new LinkedHashMap<Long, Object>() {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, Object> eldest) {
            return size() > 200;
        }
    };
    /** 已上报过的 seq，内核会重复推送同一批通知，按 seq 去重 */
    private static final Set<Long> reported = new HashSet<>();

    /** 内核群服务（api 层包装，提供 operateSysNotifyV2），注册成功后缓存 */
    private static volatile Object apiGroupService;

    public OnTroopJoinRequest() {}

    @Override
    public void loadHook() {
        // 内核服务要等账号登录后才有，拿不到就隔几秒重试
        ModuleScope.launchIOJava(TAG, () -> {
            for (int i = 0; i < 100; i++) {
                try {
                    if (registerKernelListener()) return;
                } catch (Throwable e) {
                    LogUtils.e(TAG, "register error: " + e.getMessage());
                }
                try {
                    Thread.sleep(3000);
                } catch (InterruptedException e) {
                    return;
                }
            }
            LogUtils.e(TAG, "register kernel group listener failed: runtime service not ready");
        });
    }

    private boolean registerKernelListener() throws Exception {
        QQAppInterface appInterface = QQCurrentEnv.getQQAppInterface();
        if (appInterface == null) return false;
        IKernelService kernelService = appInterface.getRuntimeService(IKernelService.class, "");
        if (kernelService == null) return false;
        IQQNTWrapperSession session = kernelService.getWrapperSession();
        if (session == null) return false;
        IKernelGroupService groupService = session.getGroupService();
        if (groupService == null) return false;

        ClassLoader classLoader = IKernelGroupListener.class.getClassLoader();
        IKernelGroupListener listener = (IKernelGroupListener) Proxy.newProxyInstance(
                classLoader, new Class<?>[]{IKernelGroupListener.class}, NOTITY_HANDLER);
        long handle = groupService.addKernelGroupListener(listener);
        LogUtils.i(TAG, "kernel group listener registered, handle=" + handle);

        // api 层群服务（接口混淆名 z），operateSysNotifyV2 在它上面
        try {
            Method getGroupService = IKernelService.class.getMethod("getGroupService");
            apiGroupService = getGroupService.invoke(kernelService);
            LogUtils.i(TAG, "api group service: " + (apiGroupService == null ? "null" : apiGroupService.getClass().getName()));
        } catch (Throwable e) {
            LogUtils.e(TAG, "get api group service failed: " + e.getMessage());
        }
        return true;
    }

    // ---------------------------------------------------------------- 内核回调

    private static final InvocationHandler NOTITY_HANDLER = (proxy, method, args) -> {
        String name = method.getName();
        switch (name) {
            case "onGroupNotifiesUpdatedV2":
                handleNotifies("V2", args != null && args.length > 2 ? args[2] : null);
                break;
            case "onGroupNotifiesUpdated":
                handleNotifies("", args != null && args.length > 1 ? args[1] : null);
                break;
            case "onGroupSingleScreenNotifiesV2":
                handleNotifies("SingleV2", args != null && args.length > 3 ? args[3] : null);
                break;
            case "onGroupSingleScreenNotifies":
                handleNotifies("Single", args != null && args.length > 2 ? args[2] : null);
                break;
            case "toString":
                return "QEdgeGroupListener";
            case "hashCode":
                return System.identityHashCode(proxy);
            case "equals":
                return proxy == args[0];
            default:
                break;
        }
        return null;
    };

    private static void handleNotifies(String source, Object list) {
        if (!(list instanceof List)) return;
        for (Object item : (List<?>) list) {
            try {
                handleNotify(source, item);
            } catch (Throwable e) {
                LogUtils.e(TAG, "handle notify error: " + e.getMessage());
            }
        }
    }

    private static void handleNotify(String source, Object item) {
        if (item == null) return;
        long seq = longValue(ReflectUtils.getFieldValue(item, "seq"));
        String type = enumName(ReflectUtils.getFieldValue(item, "type"));
        String status = enumName(ReflectUtils.getFieldValue(item, "status"));
        if (!PENDING_TYPES.contains(type)) return;
        if (HANDLED_STATUS.contains(status)) return;

        synchronized (reported) {
            if (!reported.add(seq)) return;
            if (reported.size() > 500) reported.clear();
        }
        synchronized (pending) {
            pending.put(seq, item);
        }
        LogUtils.i(TAG, "join request [" + source + "] " + describe(item));

        Object actionUser = ReflectUtils.getFieldValue(item, "actionUser");
        Object user1 = ReflectUtils.getFieldValue(item, "user1");
        Object user2 = ReflectUtils.getFieldValue(item, "user2");
        String applicantUid, inviterUid, applicantNick, inviterNick;
        // 实测 actionUser 为空，申请人固定在 user1；邀请入群时 user2=邀请人
        applicantUid = uidOf(user1, actionUser);
        inviterUid = "INVITEDNEEDADMINISTRATORPASS".equals(type) ? uidOf(user2, null) : null;
        applicantNick = nickOf(user1, actionUser);
        inviterNick = "INVITEDNEEDADMINISTRATORPASS".equals(type) ? nickOf(user2, null) : null;
        String groupUin = String.valueOf(longValue(ReflectUtils.getFieldValue(ReflectUtils.getFieldValue(item, "group"), "groupCode")));
        String groupName = str(ReflectUtils.getFieldValue(ReflectUtils.getFieldValue(item, "group"), "groupName"));
        String postScript = str(ReflectUtils.getFieldValue(item, "postScript"));
        long applyTime = longValue(ReflectUtils.getFieldValue(item, "actionTime"));

        final String fApplicantUid = applicantUid;
        final String fApplicantUin = applicantUid == null ? "" : FriendTool.getUinFromUidWithCache(applicantUid);
        ModuleScope.launchIOJava(TAG, () -> {
            String applicantUin = fApplicantUin;
            // 关系链缓存可能比推送晚一步，多试几次
            for (int i = 0; i < 5 && applicantUin.isEmpty() && fApplicantUid != null; i++) {
                if (i > 0) {
                    try {
                        Thread.sleep(500);
                    } catch (InterruptedException e) {
                        break;
                    }
                }
                applicantUin = FriendTool.getUinFromUidWithCache(fApplicantUid);
            }
            // QQ 等级不在推送里，用资料卡补：首次请求只触发拉取，回包后才有等级
            int level = 0;
            for (int i = 0; i < 5 && !applicantUin.isEmpty() && level <= 0; i++) {
                if (i > 0) {
                    try {
                        Thread.sleep(600);
                    } catch (InterruptedException e) {
                        break;
                    }
                }
                try {
                    Card card = ExtraTool.getCard(groupUin, applicantUin);
                    level = card == null ? 0 : card.iQQLevel;
                } catch (Throwable e) {
                    LogUtils.e(TAG, "get card failed: " + e.getMessage());
                }
            }
            JoinRequestData data = new JoinRequestData(groupUin, groupName, seq, type, fApplicantUid, applicantUin,
                    applicantNick, level, inviterUid, inviterNick, postScript, applyTime);
            INSTANCE.notifyListeners(data);
        });
    }

    private static String describe(Object item) {
        StringBuilder sb = new StringBuilder("type=").append(enumName(ReflectUtils.getFieldValue(item, "type")))
                .append(" status=").append(enumName(ReflectUtils.getFieldValue(item, "status")))
                .append(" seq=").append(longValue(ReflectUtils.getFieldValue(item, "seq")))
                .append(" group=").append(longValue(ReflectUtils.getFieldValue(ReflectUtils.getFieldValue(item, "group"), "groupCode")))
                .append(" actionUser=").append(uidOf(ReflectUtils.getFieldValue(item, "actionUser"), null))
                .append('(').append(nickOf(ReflectUtils.getFieldValue(item, "actionUser"), null)).append(')')
                .append(" user1=").append(uidOf(ReflectUtils.getFieldValue(item, "user1"), null))
                .append('(').append(nickOf(ReflectUtils.getFieldValue(item, "user1"), null)).append(')')
                .append(" user2=").append(uidOf(ReflectUtils.getFieldValue(item, "user2"), null))
                .append('(').append(nickOf(ReflectUtils.getFieldValue(item, "user2"), null)).append(')')
                .append(" postScript=").append(str(ReflectUtils.getFieldValue(item, "postScript")));
        return sb.toString();
    }

    // ---------------------------------------------------------------- 同意 / 拒绝

    /**
     * 同意 / 拒绝入群申请。
     *
     * @param seq   事件里的 seq
     * @param agree  true 同意，false 拒绝
     * @param reason 拒绝理由，同意时忽略
     * @return 提交成功返回 "ok"，否则返回失败原因（内核异步回调结果见日志）
     */
    public static String operate(long seq, boolean agree, String reason) {
        Object item;
        synchronized (pending) {
            item = pending.get(seq);
        }
        if (item == null) {
            return "未找到 seq=" + seq + " 的待审批申请（已被处理或模块重启过）";
        }
        Object service = apiGroupService;
        if (service == null) {
            return "内核群服务未就绪";
        }
        try {
            ClassLoader classLoader = IKernelGroupListener.class.getClassLoader();
            Class<?> msgCls = Class.forName(NATIVE_PKG + "GroupNotifyOperateMsg", false, classLoader);
            Class<?> targetCls = Class.forName(NATIVE_PKG + "GroupNotifyTargetMsg", false, classLoader);
            Class<?> typeCls = Class.forName(NATIVE_PKG + "GroupNotifyOperateType", false, classLoader);
            Class<?> cbCls = Class.forName(NATIVE_PKG + "IGroupNotifyOperateCallback", false, classLoader);

            Object target = targetCls.newInstance();
            ReflectUtils.setFieldValue(target, "seq", seq);
            ReflectUtils.setFieldValue(target, "type", ReflectUtils.getFieldValue(item, "type"));
            ReflectUtils.setFieldValue(target, "groupCode", longValue(ReflectUtils.getFieldValue(ReflectUtils.getFieldValue(item, "group"), "groupCode")));
            // 宿主把拒绝理由放在 operateData（同意时传空串）
            ReflectUtils.setFieldValue(target, "operateData", agree ? "" : (reason == null ? "" : reason));
            ReflectUtils.setFieldValue(target, "operateTransInfo", ReflectUtils.getFieldValue(item, "operateTransInfo"));

            Object operateMsg = msgCls.newInstance();
            ReflectUtils.setFieldValue(operateMsg, "operateSource", 0);
            ReflectUtils.setFieldValue(operateMsg, "operateType", Enum.valueOf((Class<? extends Enum>) typeCls, agree ? "KAGREE" : "KREFUSE"));
            ReflectUtils.setFieldValue(operateMsg, "targetMsg", target);

            Object callback = Proxy.newProxyInstance(classLoader, new Class<?>[]{cbCls}, (proxy, method, args) -> {
                if ("onResult".equals(method.getName()) && args != null && args.length >= 2) {
                    int code = (int) args[0];
                    String msg = String.valueOf(args[1]);
                    LogUtils.i(TAG, "operate seq=" + seq + " " + (agree ? "agree" : "refuse") + " result: code=" + code + ", msg=" + msg);
                    if (code == 0) {
                        synchronized (pending) {
                            pending.remove(seq);
                        }
                    }
                }
                return null;
            });

            Method method = ReflectUtils.findMethod(service.getClass(), "operateSysNotifyV2", boolean.class, msgCls, cbCls);
            if (method == null) {
                method = ReflectUtils.findMethod(service.getClass(), "operateSysNotifyV2", 3);
            }
            if (method == null) {
                return "未找到 operateSysNotifyV2";
            }
            method.invoke(service, false, operateMsg, callback);
            return "ok";
        } catch (Throwable e) {
            LogUtils.e(TAG, "operate seq=" + seq + " failed: " + e);
            return e.getMessage() != null ? e.getMessage() : e.toString();
        }
    }

    // ---------------------------------------------------------------- 工具

    private static long longValue(Object value) {
        return value instanceof Number ? ((Number) value).longValue() : 0L;
    }

    private static String str(Object value) {
        return value instanceof String ? (String) value : "";
    }

    private static String enumName(Object value) {
        return value instanceof Enum ? ((Enum<?>) value).name() : "";
    }

    private static String uidOf(Object user, Object fallback) {
        Object uid = ReflectUtils.getFieldValue(user, "uid");
        if (uid == null && fallback != null) {
            uid = ReflectUtils.getFieldValue(fallback, "uid");
        }
        return uid instanceof String ? (String) uid : null;
    }

    private static String nickOf(Object user, Object fallback) {
        Object nick = ReflectUtils.getFieldValue(user, "nickName");
        if (nick == null && fallback != null) {
            nick = ReflectUtils.getFieldValue(fallback, "nickName");
        }
        return nick instanceof String ? (String) nick : null;
    }

    // ---------------------------------------------------------------- 监听器

    public interface TroopJoinRequestListener extends Listener {
        void onJoinRequest(JoinRequestData data);
    }

    public static void registerListener(TroopJoinRequestListener listener) {
        INSTANCE.addListener(listener);
    }

    public static void unregisterListener(TroopJoinRequestListener listener) {
        INSTANCE.removeListener(listener);
    }

    private void notifyListeners(JoinRequestData data) {
        forEachChecked(listener -> listener.onJoinRequest(data));
    }
}
