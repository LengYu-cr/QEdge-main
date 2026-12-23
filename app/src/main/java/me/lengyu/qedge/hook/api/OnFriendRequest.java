package me.lengyu.qedge.hook.api;

import org.json.JSONObject;

import android.os.Looper;

import com.tencent.mobileqq.data.Card;

import me.lengyu.qedge.common.ModuleScope;
import me.lengyu.qedge.hook.annotation.HookItemAnnotation;
import me.lengyu.qedge.hook.base.BaseApiHookItem;
import me.lengyu.qedge.hook.base.Listener;
import me.lengyu.qedge.plugin.bean.FriendRequestData;
import me.lengyu.qedge.utils.HookUtils;
import me.lengyu.qedge.utils.LogUtils;
import me.lengyu.qedge.utils.ReflectUtils;
import me.lengyu.qedge.utils.proto.PacketHelper;
import me.lengyu.qedge.utils.qq.ExtraTool;
import me.lengyu.qedge.utils.qq.FriendTool;
import me.lengyu.qedge.utils.qq.QQCurrentEnv;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * @Author 冷雨
 * @Description 监听好友申请（收到申请时上报，供脚本使用）
 *
 * 走 QQ 自己的新朋友服务 NewFriendServiceImpl（公开 API，未混淆）的
 * getUnReadNewFriendSystemMsgFromDB：收到新的好友系统消息、启动、刷新时都会重建未读列表，
 * 收到申请的那一刻和离线期间的申请都能覆盖到。
 * 申请内容在 MessageForSystemMsg 里（structmsg proto 字段未混淆）；
 * 中间的包装类 newfriend.msg.c 已混淆，这里不认名字，按字段类型 MessageForSystemMsg 找。
 * 只上报好友申请（sub_type 为 1 或 9 且 group_id=0；实测搜索发出的申请为 9），
 * 同意 / 拒绝等结果通知不上报；加群申请 group_id 非零，由 OnTroopJoinRequest 负责。
 */
@HookItemAnnotation(value = "监听好友申请", category = "api")
public class OnFriendRequest extends BaseApiHookItem<OnFriendRequest.FriendRequestListener> {

    private static final String TAG = "OnFriendRequest";
    private static final String SERVICE_IMPL = "com.tencent.mobileqq.newfriend.api.impl.NewFriendServiceImpl";
    private static final String SYSTEM_MSG_CLASS = "com.tencent.mobileqq.systemmsg.MessageForSystemMsg";

    public static final OnFriendRequest INSTANCE = new OnFriendRequest();

    /** 已上报过的申请 key（uin#time），未读列表每次重建都会重复吐出同一条 */
    private static final Set<String> reported = new HashSet<>();

    /** 包装类 -> MessageForSystemMsg 字段，按类缓存 */
    private static final ConcurrentHashMap<Class<?>, Field> msgFieldCache = new ConcurrentHashMap<>();

    public OnFriendRequest() {}

    @Override
    public void loadHook() {
        try {
            ClassLoader classLoader = ReflectUtils.hostClassLoader != null
                    ? ReflectUtils.hostClassLoader : OnFriendRequest.class.getClassLoader();
            Class<?> systemMsgClass = Class.forName(SYSTEM_MSG_CLASS, false, classLoader);
            Class<?> implClass = Class.forName(SERVICE_IMPL, false, classLoader);

            int count = 0;
            for (Method method : implClass.getDeclaredMethods()) {
                if (!"getUnReadNewFriendSystemMsgFromDB".equals(method.getName()) || method.getParameterTypes().length != 0) {
                    continue;
                }
                HookUtils.hookAfter(method, param -> {
                    Object result = param.getResult();
                    if (!(result instanceof List)) return;
                    for (Object item : (List<?>) result) {
                        Object record = systemMsgOf(item, systemMsgClass);
                        if (record != null) handle(record);
                    }
                });
                count++;
            }
            if (count == 0) {
                LogUtils.e(TAG, "hook 0 friend system msg methods");
            }
        } catch (Throwable e) {
            LogUtils.e(TAG, "loadHook failed: " + e.getMessage());
        }
    }

    /** 从包装对象里取 MessageForSystemMsg：本身是就直接用，否则按字段类型找 */
    private static Object systemMsgOf(Object wrapper, Class<?> systemMsgClass) {
        if (wrapper == null) return null;
        if (systemMsgClass.isInstance(wrapper)) return wrapper;
        Field field = msgFieldCache.get(wrapper.getClass());
        if (field == null) {
            field = findFieldByType(wrapper.getClass(), systemMsgClass);
            if (field == null) return null;
            msgFieldCache.putIfAbsent(wrapper.getClass(), field);
        }
        try {
            return field.get(wrapper);
        } catch (Throwable e) {
            return null;
        }
    }

    private static Field findFieldByType(Class<?> clazz, Class<?> type) {
        Class<?> current = clazz;
        while (current != null) {
            for (Field field : current.getDeclaredFields()) {
                if (field.getType() == type) {
                    field.setAccessible(true);
                    return field;
                }
            }
            current = current.getSuperclass();
        }
        return null;
    }

    private static void handle(Object record) {
        try {
            Object structMsg = ReflectUtils.callMethod(record, "getSystemMsg");
            if (structMsg == null) structMsg = ReflectUtils.getFieldValue(record, "structMsg");
            if (structMsg == null) return;
            Object msg = ReflectUtils.getFieldValue(structMsg, "msg");
            if (msg == null) return;

            int subType = intValue(unwrap(ReflectUtils.getFieldValue(msg, "sub_type")));
            long groupId = longValue(unwrap(ReflectUtils.getFieldValue(msg, "group_id")));
            if ((subType != 1 && subType != 9) || groupId != 0) return;

            long time = longValue(ReflectUtils.getFieldValue(record, "time"));
            int uniseq = intValue(ReflectUtils.getFieldValue(record, "uniseq"));
            String senderUin = str(ReflectUtils.getFieldValue(record, "senderuin"));
            String uin = str(unwrap(ReflectUtils.getFieldValue(structMsg, "req_uin")));
            if (uin.isEmpty()) uin = senderUin;
            if (uin.isEmpty()) return;

            // 同一条申请在两次列表重建里 uniseq 可能不同，按申请人 + 时间去重
            String key = uin + "#" + time;
            synchronized (reported) {
                if (!reported.add(key)) return;
                if (reported.size() > 500) reported.clear();
            }

            final String fUin = uin;
            final String nick = str(unwrap(ReflectUtils.getFieldValue(msg, "req_uin_nick")));
            final String message = str(unwrap(ReflectUtils.getFieldValue(msg, "msg")));
            final String describe = str(unwrap(ReflectUtils.getFieldValue(msg, "msg_describe")));
            final String source = str(unwrap(ReflectUtils.getFieldValue(msg, "msg_source")));
            final int srcId = intValue(unwrap(ReflectUtils.getFieldValue(msg, "src_id")));
            final int msgType = intValue(unwrap(ReflectUtils.getFieldValue(structMsg, "msg_type")));
            final long doubtFlag = longValue(unwrap(ReflectUtils.getFieldValue(msg, "uint32_doubt_flag")));

            LogUtils.i(TAG, "friend request uin=" + fUin + " nick=" + nick + " subType=" + subType);
            lastRequestTime.put(fUin, time);
            ModuleScope.launchIOJava(TAG, () -> {
                String uid = FriendTool.isValidUin(fUin) ? FriendTool.getUidFromUin(fUin) : "";
                if (!FriendTool.isValidUid(uid)) uid = "";
                int level = 0;
                try {
                    Card card = ExtraTool.getCard(fUin);
                    level = card == null ? 0 : card.iQQLevel;
                } catch (Throwable e) {
                    LogUtils.e(TAG, "get card failed: " + e.getMessage());
                }
                FriendRequestData data = new FriendRequestData(fUin, uid, nick, message, describe, source, srcId, level,
                        doubtFlag > 0, msgType, subType, time, uniseq);
                INSTANCE.notifyListeners(data);
            });
        } catch (Throwable e) {
            LogUtils.e(TAG, "handle error: " + e.getMessage());
        }
    }

    // ---------------------------------------------------------------- 工具

    /** proto 字段的包装对象取值，其它类型原样返回 */
    private static Object unwrap(Object value) {
        if (value == null) return null;
        Object result = ReflectUtils.callMethod(value, "get");
        return result == null ? value : result;
    }

    private static int intValue(Object value) {
        return value instanceof Number ? ((Number) value).intValue() : 0;
    }

    private static long longValue(Object value) {
        return value instanceof Number ? ((Number) value).longValue() : 0L;
    }

    private static String str(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    // ---------------------------------------------------------------- 同意申请

    private static final String CMD_ACTION = "ProfileService.Pb.ReqSystemMsgAction.Friend";
    /** 申请人 uin -> 最近一次申请时间（秒），用于没传 msgTime 的同意调用 */
    private static final ConcurrentHashMap<String, Long> lastRequestTime = new ConcurrentHashMap<>();

    /**
     * 同意好友申请：发 ProfileService.Pb.ReqSystemMsgAction.Friend，
     * 包体按官方客户端点“同意”时抓到的格式：
     * 1=msg_type(1 好友) 2=msg_seq(申请时间*1000000) 3=申请人 4=sub_type(1 申请)
     * 5=src_id 6=2 7=0 8=known_info。QQ 自己的 addFriendToFriendList 只改本地状态，不发这个包。
     *
     * @param uin     申请人 QQ 号，取 friendRequest 事件的 applicantUin
     * @param srcId   申请来源编号，取事件的 srcId
     * @param msgTime 申请时间（秒），取事件的 applyTime；<=0 时用最近一次收到的时间
     * @return "ok" 或失败原因
     */
    public static String agree(String uin, int srcId, long msgTime) {
        if (uin == null || uin.isEmpty()) return "uin 为空";
        if (msgTime <= 0) {
            Long cached = lastRequestTime.get(uin);
            msgTime = cached == null ? System.currentTimeMillis() / 1000 : cached;
        }
        final long seq = msgTime * 1000000L;
        try {
            JSONObject knownInfo = new JSONObject();
            knownInfo.put("1", 2);
            knownInfo.put("51", 0);
            knownInfo.put("52", "");
            knownInfo.put("54", new JSONObject().put("1", 0).put("2", 0));

            JSONObject packet = new JSONObject();
            packet.put("1", 1);
            packet.put("2", seq);
            packet.put("3", Long.parseLong(uin));
            packet.put("4", 1);
            packet.put("5", srcId);
            packet.put("6", 2);
            packet.put("7", 0);
            packet.put("8", knownInfo);

            // 主线程不能等回包；其它线程等结果好把失败原因返回给脚本
            final CountDownLatch latch = new CountDownLatch(1);
            final String[] result = {"ok"};
            PacketHelper.sendPacket(CMD_ACTION, packet, (success, json) -> {
                result[0] = success ? "ok" : "服务器返回失败: " + json;
                latch.countDown();
            });
            if (Looper.myLooper() != Looper.getMainLooper() && !latch.await(8, java.util.concurrent.TimeUnit.SECONDS)) {
                return "等待服务器回包超时";
            }
            return result[0];
        } catch (Throwable e) {
            return "同意失败: " + e.getMessage();
        }
    }

    // ---------------------------------------------------------------- 监听器

    public interface FriendRequestListener extends Listener {
        void onFriendRequest(FriendRequestData data);
    }

    public static void registerListener(FriendRequestListener listener) {
        INSTANCE.addListener(listener);
    }

    public static void unregisterListener(FriendRequestListener listener) {
        INSTANCE.removeListener(listener);
    }

    private void notifyListeners(FriendRequestData data) {
        forEachChecked(listener -> listener.onFriendRequest(data));
    }
}
