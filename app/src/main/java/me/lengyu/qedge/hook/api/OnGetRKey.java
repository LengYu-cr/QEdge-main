package me.lengyu.qedge.hook.api;

import me.lengyu.qedge.hook.annotation.HookItemAnnotation;
import me.lengyu.qedge.hook.base.BaseApiHookItem;
import me.lengyu.qedge.hook.base.Listener;
import me.lengyu.qedge.utils.HookUtils;
import me.lengyu.qedge.utils.LogUtils;
import me.lengyu.qedge.utils.ReflectUtils;
import me.lengyu.qedge.utils.json.ProtoData;
import me.lengyu.qedge.utils.proto.PacketHelper;
import com.tencent.qphone.base.remote.FromServiceMsg;
import org.json.JSONArray;
import org.json.JSONObject;
/**
 * @Author 冷雨
 * @Description 监听RKey
 */
@HookItemAnnotation(value = "监听RKey", category = "api")
public class OnGetRKey extends BaseApiHookItem<Listener> {

    public static final OnGetRKey INSTANCE = new OnGetRKey();
    private static final String SERVICE_CMD = "OidbSvcTrpcTcp.0x9067_202";

    public static String friendRkey = "";
    public static String groupRkey = "";

    /** rkey 类型：10=好友（私聊），20=群聊 */
    private static final int RKEY_TYPE_FRIEND = 10;
    private static final int RKEY_TYPE_GROUP = 20;
    /** 主动请求的最小间隔，避免拿不到 rkey 时每次取用都发包 */
    private static final long REQUEST_INTERVAL_MS = 30_000L;
    private static volatile long lastRequestTime = 0L;

    public OnGetRKey() {}

    @Override
    public void loadHook() {
        try {
            java.lang.reflect.Method getWupBufferMethod = FromServiceMsg.class.getDeclaredMethod(
                "getWupBuffer"
            );

            HookUtils.hookAfter(getWupBufferMethod, param -> {
                try {
                    
                    String cmd = null;
                    FromServiceMsg fromServiceMsg = (FromServiceMsg) param.thisObject;
                    if (fromServiceMsg != null) {
                        try {
                            cmd = (String) fromServiceMsg.getServiceCmd();
                        } catch (Throwable e) {
                            LogUtils.e("OnGetRKey", "getServiceCmd error: " + e.getMessage());
                            LogUtils.e(e);
                            return;
                        }
                    }

                    if (!SERVICE_CMD.equals(cmd)) return;

                    byte[] wupBuffer = (byte[]) param.getResult();
                    if (wupBuffer == null) {
                        LogUtils.e("OnGetRKey", "wupBuffer is null");
                        return;
                    }
                    ProtoData protoData = new ProtoData();
                    protoData.fromBytes(wupBuffer);
                    JSONObject json = protoData.toJSON();
                    if (json != null) {
                        parseRKey(json, "passive");
                    } else {
                        LogUtils.e("OnGetRKey", "被动监听解析响应失败：json 为空 | hex=" + ProtoData.bytesToHex(wupBuffer));
                    }
                } catch (Throwable e) {
                    LogUtils.e("OnGetRKey", "hook error: " + e.getMessage());
                    LogUtils.e(e);
                }
            });
        } catch (Throwable e) {
            LogUtils.e("OnGetRKey", "loadHook error: " + e.getMessage());
            LogUtils.e(e);
        }
    }

    /**
     * 被动监听没拿到 rkey 时，主动发 OidbSvcTrpcTcp.0x9067_202 请求。
     * 响应由 {@link #parseRKey(JSONObject)} 处理；同一时间窗内只发一次。
     */
    public static void requestRKey() {
        long now = System.currentTimeMillis();
        if (now - lastRequestTime < REQUEST_INTERVAL_MS) return;
        lastRequestTime = now;
        try {
            JSONObject packet = new JSONObject();
            packet.put("1", 36967);
            packet.put("2", 202);

            JSONObject body4 = new JSONObject();

            JSONObject meta = new JSONObject();
            JSONObject version = new JSONObject();
            version.put("1", 1);
            version.put("2", 202);
            meta.put("1", version);
            JSONObject param = new JSONObject();
            param.put("101", 2);
            param.put("102", 1);
            param.put("103", 0);
            param.put("200", 0);
            meta.put("2", param);
            JSONObject sub = new JSONObject();
            sub.put("1", 2);
            meta.put("3", sub);
            body4.put("1", meta);

            JSONObject filter = new JSONObject();
            JSONArray types = new JSONArray();
            types.put(10);
            types.put(20);
            types.put(34);
            types.put(122);
            filter.put("1", types);
            filter.put("2", 2);
            body4.put("4", filter);

            packet.put("4", body4);
            packet.put("12", 1);

            PacketHelper.sendPacket(SERVICE_CMD, packet, (success, json) -> {
                if (!success) {
                    LogUtils.e("OnGetRKey", "主动请求 rkey 失败 | resp=" + (json != null ? json.toString() : "null"));
                    return;
                }
                LogUtils.i("OnGetRKey", "主动请求 rkey 响应 | resp=" + (json != null ? json.toString() : "null"));
                if (json != null) {
                    parseRKey(json, "active");
                }
            });
        } catch (Throwable e) {
            LogUtils.e("OnGetRKey", "requestRKey error: " + e.getMessage());
            LogUtils.e(e);
        }
    }

    private static void parseRKey(JSONObject json, String source) {
        try {
            if (!json.has("4")) {
                LogUtils.e("OnGetRKey", "[" + source + "] 响应缺少字段 4，未取到 rkey | resp=" + json);
                return;
            }

            JSONObject obj4 = json.getJSONObject("4");
            if (!obj4.has("4")) {
                LogUtils.e("OnGetRKey", "[" + source + "] obj4 缺少字段 4，未取到 rkey | resp=" + json);
                return;
            }

            JSONObject obj4_4 = obj4.getJSONObject("4");
            if (!obj4_4.has("1")) {
                LogUtils.e("OnGetRKey", "[" + source + "] obj4.4 缺少字段 1，未取到 rkey | resp=" + json);
                return;
            }

            Object arrObj = obj4_4.get("1");
            if (!(arrObj instanceof JSONArray)) {
                LogUtils.e("OnGetRKey", "[" + source + "] obj4.4.1 不是数组，未取到 rkey | resp=" + json);
                return;
            }

            JSONArray rkeyArray = (JSONArray) arrObj;
            boolean matchedByType = false;
            for (int i = 0; i < rkeyArray.length(); i++) {
                JSONObject item = rkeyArray.optJSONObject(i);
                if (item == null) continue;
                int type = item.optInt("5", -1);
                String rkey = item.optString("1", "");
                if (rkey.isEmpty()) continue;
                if (type == RKEY_TYPE_FRIEND) {
                    friendRkey = rkey;
                    matchedByType = true;
                } else if (type == RKEY_TYPE_GROUP) {
                    groupRkey = rkey;
                    matchedByType = true;
                }
            }
            // 响应里没带类型字段时退回原来的按顺序取
            if (!matchedByType) {
                if (rkeyArray.length() > 0) {
                    JSONObject firstItem = rkeyArray.getJSONObject(0);
                    friendRkey = firstItem.optString("1", "");
                }
                if (rkeyArray.length() > 1) {
                    JSONObject secondItem = rkeyArray.getJSONObject(1);
                    groupRkey = secondItem.optString("1", "");
                }
            }
            if (friendRkey == null || friendRkey.isEmpty()
                    || groupRkey == null || groupRkey.isEmpty()) {
                LogUtils.e("OnGetRKey", "[" + source + "] rkey 未取全 friend=" + friendRkey
                        + " group=" + groupRkey + " | resp=" + json);
            }
        } catch (Throwable e) {
            LogUtils.e("OnGetRKey", "[" + source + "] parseRKey error: " + e.getMessage()
                    + " | resp=" + json);
            LogUtils.e(e);
        }
    }
}