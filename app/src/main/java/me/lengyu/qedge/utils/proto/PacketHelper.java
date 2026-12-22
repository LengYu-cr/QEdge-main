package me.lengyu.qedge.utils.proto;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.util.Random;
import java.util.zip.GZIPOutputStream;
import android.os.Bundle;
import com.tencent.qphone.base.remote.ToServiceMsg;
import com.tencent.qphone.base.remote.FromServiceMsg;
import mqq.app.NewIntent;
import mqq.app.api.impl.SSOEasyServlet;
import mqq.observer.BusinessObserver;
import com.tencent.common.app.BaseApplicationImpl;
import org.json.JSONObject;
import org.json.JSONArray;
import org.json.JSONException;
import me.lengyu.qedge.utils.json.ProtoData;
import me.lengyu.qedge.utils.LogUtils;
import me.lengyu.qedge.utils.proto.packetListener;
import me.lengyu.qedge.utils.proto.protoListener;

/**
 * @Author 冷雨
 * @Description ProtoBuffer包助手类
 */

public class PacketHelper {

    public static int rand(int min, int max) {
        Random random = new Random();
        return random.nextInt((max - min) + 1) + min;
    }

    /** 生成和 QQ 官方同格式的链路追踪 id：00-<32hex>-<16hex>-00 */
    private static String randomTraceId() {
        Random random = new Random();
        StringBuilder sb = new StringBuilder("00-");
        for (int i = 0; i < 16; i++) {
            String hex = Integer.toHexString(random.nextInt(256));
            if (hex.length() == 1) sb.append('0');
            sb.append(hex);
        }
        sb.append('-');
        for (int i = 0; i < 8; i++) {
            String hex = Integer.toHexString(random.nextInt(256));
            if (hex.length() == 1) sb.append('0');
            sb.append(hex);
        }
        sb.append("-00");
        return sb.toString();
    }

    /**
     * 写入 MSF 发送属性（key 形如 attr_key_*）。
     * 必须写 ToServiceMsg.attributes：写 extraData 不会出现在 MSF 的属性里，
     * 服务端 trpc 后端就按普通 oidb 处理，直接回 [oidb] time out。
     */
    private static void putAttribute(ToServiceMsg msg, String key, Object value) {
        try {
            java.lang.reflect.Field f;
            try {
                f = msg.getClass().getField("attributes");
            } catch (NoSuchFieldException e) {
                f = msg.getClass().getDeclaredField("attributes");
                f.setAccessible(true);
            }
            Object cur = f.get(msg);
            if (cur instanceof java.util.Map) {
                // ToServiceMsg.attributes 的实际类型是 HashMap<String, Object>
                ((java.util.Map) cur).put(key, value);
            } else if (cur instanceof Bundle) {
                Bundle attrs = (Bundle) cur;
                if (value instanceof Integer) attrs.putInt(key, (Integer) value);
                else attrs.putString(key, String.valueOf(value));
            } else {
                java.util.HashMap<String, Object> attrs = new java.util.HashMap<>();
                attrs.put(key, value);
                f.set(msg, attrs);
            }
        } catch (Throwable t) {
            LogUtils.e("PacketHelper", "属性写入失败: " + key + " -> " + t);
            if (value instanceof Integer) msg.extraData.putInt(key, (Integer) value);
            else msg.extraData.putString(key, String.valueOf(value));
        }
    }

    public static byte[] compressGzip(byte[] data) {
        try {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            GZIPOutputStream gos = new GZIPOutputStream(bos);
            gos.write(data);
            gos.close();
            return bos.toByteArray();
        } catch (Exception e) {
            return data;
        }
    }

    public static String bytesToHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder();
        for (byte b : bytes) {
            String hex = Integer.toHexString(0xFF & b);
            if (hex.length() == 1) sb.append('0');
            sb.append(hex);
        }
        return sb.toString();
    }

    public static byte[] hexToBytes(String hex) {
        int len = hex.length();
        byte[] data = new byte[len / 2];
        for (int i = 0; i < len; i += 2) {
            data[i / 2] = (byte) ((Character.digit(hex.charAt(i), 16) << 4)
                    + Character.digit(hex.charAt(i + 1), 16));
        }
        return data;
    }

    public static byte[] packet(byte[] data) {
        try {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            DataOutputStream dos = new DataOutputStream(bos);
            dos.writeInt(data.length + 4);
            dos.write(data);
            dos.close();
            return bos.toByteArray();
        } catch (Exception e) {
            return data;
        }
    }

    public static void sendRequest(String serviceCmd, byte[] rawData, protoListener listener) {
        try {
            byte[] reqBytes = packet(rawData);
            NewIntent intent = new NewIntent(BaseApplicationImpl.getApplication(), SSOEasyServlet.class);
            // uin 传真实账号（QQ 自己发 ToServiceMsg 时也是带 uin 的，"0" 会让 MSF 走默认账号兜底）
            String uin = "0";
            try {
                String curUin = me.lengyu.qedge.utils.qq.QQCurrentEnv.getCurrentUin();
                if (curUin != null && !curUin.isEmpty()) uin = curUin;
            } catch (Throwable ignored) {
            }
            ToServiceMsg toServiceMsg = new ToServiceMsg("mobileqq.service", uin, serviceCmd);
            // OidbSvcTrpcTcp.* 在 QQ 里是 NT 内核发出的，包体一致但必须带 NT 内核标记，
            // 否则 MSF 按普通 oidb 通道转发，服务端 trpc 后端路由不到会直接回 [oidb] time out
            if (serviceCmd != null && serviceCmd.startsWith("OidbSvcTrpcTcp.")) {
                // 注意：必须写进 ToServiceMsg.attributes（MSF 只认这个 Bundle），
                // 写 extraData 不会出现在发送属性里，服务端仍然 [oidb] time out
                putAttribute(toServiceMsg, "attr_key_nt_kernel_flag", 32);
                putAttribute(toServiceMsg, "tps_telemetry_tracing_info", randomTraceId());
            }
            toServiceMsg.putWupBuffer(reqBytes);

            intent.setObserver(new BusinessObserver() {
                public void onReceive(int type, boolean isSuccess, Bundle bundle) {
                    if (isSuccess && bundle != null) {
                        FromServiceMsg fromMsg = (FromServiceMsg) bundle.getParcelable("FromServiceMsg");
                        if (fromMsg != null) {
                            try {
                                ProtoData protoData = new ProtoData();
                                protoData.fromBytes(fromMsg.getWupBuffer());
                                JSONObject json = protoData.toJSON();
                                listener.onSuccess(serviceCmd, json);
                            } catch (Exception e) {
                            }
                        } else {
                        
                                listener.onFailure(serviceCmd, "响应数据为空");
                        }
                    }
                }
            });

            intent.putExtra("ToServiceMsg", toServiceMsg);
            BaseApplicationImpl.getApplication().getRuntime().startServlet(intent);
        } catch (Exception e) {
        }
    }

    public static void sendPacket(String serviceCmd, JSONObject pbData, packetListener listener) {
        try {
            ProtoData protoData = new ProtoData();
            protoData.fromJSON(pbData);
            byte[] sendData = protoData.toBytes();

            sendRequest(serviceCmd, sendData, new protoListener() {
                @Override
                public void onSuccess(String serviceCmd, JSONObject json) {
                    try {
                        listener.onResult(true, json);
                    } catch (Exception ex) {
                        LogUtils.e("PacketHelper", "Failed to send packet: " + ex.getMessage());
                    }
                }

                @Override
                public void onFailure(String serviceCmd, String errorMsg) {
                    try {
                        JSONObject json = new JSONObject();
                        json.put("1", serviceCmd);
                        json.put("2", errorMsg);
                        json.put("12", 0);
                        listener.onResult(false, json);
                    } catch (Exception ex) {
                        LogUtils.e("PacketHelper", "Failed to send packet: " + ex.getMessage());
                    }
                }
            });
        } catch (Exception e) {
            if (listener != null) {
                try {
                    JSONObject json = new JSONObject();
                    json.put("1", serviceCmd);
                    json.put("2", e.getMessage());
                    json.put("12", 0);
                    listener.onResult(false, json);
                } catch (Exception ex) {
                    LogUtils.e("PacketHelper", "Failed to send packet: " + ex.getMessage());
                }
            }
        }
    }
}