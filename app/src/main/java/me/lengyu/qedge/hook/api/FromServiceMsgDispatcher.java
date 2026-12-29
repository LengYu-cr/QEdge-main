package me.lengyu.qedge.hook.api;

import com.tencent.qphone.base.remote.FromServiceMsg;

import me.lengyu.qedge.common.ModuleScope;
import me.lengyu.qedge.utils.HookUtils;
import me.lengyu.qedge.utils.LogUtils;
import me.lengyu.qedge.utils.ReflectUtils;
import me.lengyu.qedge.utils.qq.HostReady;
import me.lengyu.qedge.hook.annotation.HookItemAnnotation;
import me.lengyu.qedge.utils.json.ProtoData;

import org.json.JSONArray;
import org.json.JSONObject;

import java.lang.reflect.Method;
import java.util.Iterator;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Pattern;
/**
 * @Author 冷雨
 * @Description 监听接收protoBuffer包体
 */
@HookItemAnnotation(value = "监听接收包体", category = "api")
public class FromServiceMsgDispatcher {

    private static final String TAG = "FromServiceMsgDispatcher";
    private static final String SERVICE_CMD = "trpc.msg.olpush.OlPushService.MsgPush";

    private static boolean installScheduled = false;
    private static final CopyOnWriteArrayList<DispatcherListener> listeners = new CopyOnWriteArrayList<>();
    private static final CopyOnWriteArrayList<FeedsListener> feedsListeners = new CopyOnWriteArrayList<>();
    private static final CopyOnWriteArrayList<TroopJoinListener> joinListeners = new CopyOnWriteArrayList<>();

    public interface DispatcherListener {
        void onDispatch(String serviceCmd, JSONObject json, FromServiceMsg msg);
    }

    public interface FeedsListener {
        void onFeedsResponse(JSONObject json, FromServiceMsg msg);
    }

    /** 群成员加入监听(基于 MSFServlet 拦截，只上报进群) */
    public interface TroopJoinListener {
        void onTroopJoin(String troopUin, String memberUid, String adminUid, int joinType);
    }

    /** 入群信息解析结果 */
    private static final class JoinInfo {
        String troopUin;
        String memberUid;
        String adminUid;
        int type;
    }

    private static final Pattern UID_PATTERN = Pattern.compile("^u_[0-9A-Za-z_-]{6,}$");

    /**
     * 解析入群信息。字段布局在不同包体里不完全一样：
     * 1=群号, 3=成员uid(偶尔被嵌套), 4=进群方式(130 主动 / 131 邀请), 5=邀请人uid(可缺省)。
     */
    private static JoinInfo parseJoinInfo(JSONObject obj) {
        if (obj == null) return null;
        int type = optInt(obj, "4");
        if (type != 130 && type != 131) return null;
        long troopUin = optLong(obj, "1");
        if (troopUin <= 0) return null;

        String memberUid = asUid(obj.opt("3"));
        if (memberUid == null) {
            memberUid = findUid(obj, "5");
        }
        if (memberUid == null) return null;

        JoinInfo info = new JoinInfo();
        info.troopUin = String.valueOf(troopUin);
        info.memberUid = memberUid;
        info.adminUid = asUid(obj.opt("5"));
        info.type = type;
        return info;
    }

    private static String asUid(Object value) {
        if (value instanceof String) {
            String s = (String) value;
            return UID_PATTERN.matcher(s).matches() ? s : null;
        }
        return null;
    }

    /** 字段 3 不是纯 uid 时，到其它字段里递归找（跳过邀请人字段）。 */
    private static String findUid(JSONObject obj, String skipKey) {
        Iterator<String> keys = obj.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            if (key.equals(skipKey)) continue;
            String uid = extractUid(obj.opt(key));
            if (uid != null) return uid;
        }
        return null;
    }

    private static String extractUid(Object value) {
        if (value instanceof String) {
            return asUid(value);
        }
        if (value instanceof JSONObject) {
            JSONObject o = (JSONObject) value;
            Iterator<String> keys = o.keys();
            while (keys.hasNext()) {
                String uid = extractUid(o.opt(keys.next()));
                if (uid != null) return uid;
            }
        } else if (value instanceof JSONArray) {
            JSONArray arr = (JSONArray) value;
            for (int i = 0; i < arr.length(); i++) {
                String uid = extractUid(arr.opt(i));
                if (uid != null) return uid;
            }
        }
        return null;
    }

    /** 单值或 repeated 字段都取第一个整数值。 */
    private static int optInt(JSONObject obj, String key) {
        Object value = obj.opt(key);
        if (value instanceof Number) return ((Number) value).intValue();
        if (value instanceof JSONArray && ((JSONArray) value).length() > 0) {
            Object first = ((JSONArray) value).opt(0);
            if (first instanceof Number) return ((Number) first).intValue();
        }
        return 0;
    }

    private static long optLong(JSONObject obj, String key) {
        Object value = obj.opt(key);
        if (value instanceof Number) return ((Number) value).longValue();
        if (value instanceof JSONArray && ((JSONArray) value).length() > 0) {
            Object first = ((JSONArray) value).opt(0);
            if (first instanceof Number) return ((Number) first).longValue();
        }
        return 0;
    }

    public static void registerListener(DispatcherListener listener) {
        if (listener != null) {
            listeners.add(listener);
        }
    }

    public static void unregisterListener(DispatcherListener listener) {
        if (listener != null) {
            listeners.remove(listener);
        }
    }

    public static void registerFeedsListener(FeedsListener listener) {
        if (listener != null) {
            feedsListeners.add(listener);
        }
    }

    public static void unregisterFeedsListener(FeedsListener listener) {
        if (listener != null) {
            feedsListeners.remove(listener);
        }
    }

    public static void registerJoinListener(TroopJoinListener listener) {
        if (listener != null) {
            joinListeners.add(listener);
        }
    }

    public static void unregisterJoinListener(TroopJoinListener listener) {
        if (listener != null) {
            joinListeners.remove(listener);
        }
    }

    public static void loadHook() {
        synchronized (FromServiceMsgDispatcher.class) {
            if (installScheduled) return;
            installScheduled = true;
        }
        // MSFServlet.onReceive 会在 QQ 启动期被调用，等宿主运行时就绪后再挂 Hook，
        // 避免与 QQ 启动流程撞车（曾触发 Pine 分发空对象原生崩溃）
        ModuleScope.launchIOJava(TAG, () -> {
            if (!HostReady.awaitReadyRetry(TAG, HostReady.DEFAULT_TIMEOUT_MS)) {
                LogUtils.e(TAG, "interrupted, skip loadHook");
                synchronized (FromServiceMsgDispatcher.class) {
                    installScheduled = false;
                }
                return;
            }
            installHook();
        });
    }

    private static void installHook() {
        try {
            ClassLoader classLoader = ReflectUtils.hostClassLoader;
            if (classLoader == null) {
                classLoader = FromServiceMsgDispatcher.class.getClassLoader();
            }
            Class<?> msfServletClass = Class.forName("mqq.app.MSFServlet", false, classLoader);
            Method onReceiveMethod = msfServletClass.getDeclaredMethod("onReceive", FromServiceMsg.class);
            HookUtils.hookAfter(onReceiveMethod, param -> {
                try {
                    FromServiceMsg fromServiceMsg = (FromServiceMsg) param.args[0];
                    if (fromServiceMsg == null) return;

                    String cmd = fromServiceMsg.getServiceCmd();
                    if (cmd == null) return;

                    byte[] wupBuffer = fromServiceMsg.getWupBuffer();
                    if (wupBuffer == null || wupBuffer.length == 0) return;

                    JSONObject json = null;

                    // OlPush 消息（原有的 DispatcherListener + 群成员加入 TroopJoinListener）
                    if (SERVICE_CMD.equals(cmd)) {
                        if (json == null) {
                            ProtoData data = new ProtoData();
                            data.fromBytes(wupBuffer);
                            json = data.toJSON();
                        }
                        for (DispatcherListener listener : listeners) {
                            try {
                                listener.onDispatch(cmd, json, fromServiceMsg);
                            } catch (Throwable e) {
                                LogUtils.e(TAG, "dispatch error: " + e.getMessage());
                            }
                        }

                        // 群成员加入：ontype=33 且 type=130/131 才上报，退群(其它 type)忽略
                        try {
                            JSONObject top1 = json.optJSONObject("1");
                            if (top1 != null) {
                                JSONObject msgType = top1.optJSONObject("2");
                                int ontype = msgType != null ? optInt(msgType, "1") : 0;
                                if (ontype == 33) {
                                    JSONObject json3 = top1.optJSONObject("3");
                                    if (json3 != null) {
                                        // 主格式是 3.2；部分版本入群信息直接挂在 3 上
                                        JSONObject joinInfo = json3.optJSONObject("2");
                                        JoinInfo info = parseJoinInfo(joinInfo);
                                        if (info == null) {
                                            info = parseJoinInfo(json3);
                                        }
                                        if (info != null) {
                                            for (TroopJoinListener l : joinListeners) {
                                                try {
                                                    l.onTroopJoin(info.troopUin, info.memberUid, info.adminUid, info.type);
                                                } catch (Throwable e) {
                                                    LogUtils.e(TAG, "join dispatch error: " + e.getMessage());
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        } catch (Throwable e) {
                            LogUtils.e(TAG, "join parse error: " + e.getMessage());
                        }
                    }

                    // 好友说说列表响应（FeedsListener）
                    if ((cmd.contains("GetFriendFeeds") || cmd.contains("feeds_reader.FeedsReader"))
                        && !feedsListeners.isEmpty()) {
                        if (json == null) {
                            ProtoData data = new ProtoData();
                            data.fromBytes(wupBuffer);
                            json = data.toJSON();
                        }
                        for (FeedsListener listener : feedsListeners) {
                            try {
                                listener.onFeedsResponse(json, fromServiceMsg);
                            } catch (Throwable e) {
                                LogUtils.e(TAG, "feeds dispatch error: " + e.getMessage());
                            }
                        }
                    }
                } catch (Throwable e) {
                    LogUtils.e(TAG, "hook callback error: " + e.getMessage());
                }
            });
        } catch (Throwable e) {
            LogUtils.e(TAG, "loadHook error: " + e.getMessage());
        }
    }
}
