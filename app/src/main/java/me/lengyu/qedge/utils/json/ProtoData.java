package me.lengyu.qedge.utils.json;

import com.google.protobuf.CodedInputStream;
import com.google.protobuf.CodedOutputStream;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;

public class ProtoData {
    private static final String HEX_PREFIX = "hex->";
    private static final int MAX_DEPTH = 32;
    private final LinkedHashMap<Integer, List<Object>> values = new LinkedHashMap<>();

    public static String bytesToHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder();
        for (byte b : bytes) {
            sb.append(String.format("%02X", b & 0xFF));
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

    public byte[] getUnpPackage(byte[] b) {
        if (b == null) return null;
        if (b.length < 4) return b;
        if ((b[0] & 0xFF) == 0) {
            return Arrays.copyOfRange(b, 4, b.length);
        } else {
            return b;
        }
    }

    public void fromJSON(JSONObject json) {
        try {
            Iterator<String> key_it = json.keys();
            while (key_it.hasNext()) {
                String key = key_it.next();
                int k = Integer.parseInt(key);
                Object value = json.get(key);
                if (value instanceof JSONObject) {
                    ProtoData newProto = new ProtoData();
                    newProto.fromJSON((JSONObject) value);
                    putValue(k, newProto);
                } else if (value instanceof JSONArray arr) {
                    for (int i = 0; i < arr.length(); i++) {
                        Object arr_obj = arr.get(i);
                        if (arr_obj instanceof JSONObject) {
                            ProtoData newProto = new ProtoData();
                            newProto.fromJSON((JSONObject) arr_obj);
                            putValue(k, newProto);
                        } else {
                            putValue(k, arr_obj);
                        }
                    }
                } else {
                    putValue(k, value);
                }
            }
        } catch (Exception ignored) {
        }
    }

    private void putValue(int key, Object value) {
        List<Object> list = values.computeIfAbsent(key, k -> new ArrayList<>());
        list.add(value);
    }

    public void fromBytes(byte[] b) {
        byte[] raw = getUnpPackage(b);
        if (raw == null || raw.length == 0) {
            return;
        }
        // 顶层保持宽容：WUP/OIDB 包常带 4 字节头或尾部填充，能解析多少算多少
        ProtoData top = parseMessage(raw, 0, true);
        if (top != null) {
            values.putAll(top.values);
        }
    }

    /**
     * 解析一条 protobuf 消息。
     *
     * @param lenient true=宽容模式，遇到坏字节就停，保留已解析字段；
     *                false=严格模式，必须完整消费全部字节且无异常，否则整条丢弃并返回 null
     * @param depth   嵌套层级，防止二进制被误判后无限递归
     * @return 解析结果，失败返回 null
     */
    private ProtoData parseMessage(byte[] raw, int depth, boolean lenient) {
        if (depth > MAX_DEPTH) {
            return null;
        }
        ProtoData out = new ProtoData();
        CodedInputStream in = CodedInputStream.newInstance(raw);
        int count = 0;
        try {
            while (!in.isAtEnd()) {
                int tag = in.readTag();
                int fieldNumber = tag >>> 3;
                int wireType = tag & 7;
                if (fieldNumber == 0) {
                    return (lenient && count > 0) ? out : null;
                }
                switch (wireType) {
                    case 0:
                        out.putValue(fieldNumber, in.readInt64());
                        break;
                    case 1:
                        // fixed64。原实现用 readRawVarint64 会读少/读多字节，导致后面全部错位
                        out.putValue(fieldNumber, in.readFixed64());
                        break;
                    case 2:
                        out.putLengthDelimited(fieldNumber, in.readByteArray(), depth + 1);
                        break;
                    case 5:
                        out.putValue(fieldNumber, in.readFixed32());
                        break;
                    default:
                        // 3/4 是 group，6/7 非法：不是普通字段，停
                        return (lenient && count > 0) ? out : null;
                }
                count++;
            }
        } catch (Exception e) {
            if (!lenient) {
                return null;
            }
        }
        return count > 0 ? out : null;
    }

    /**
     * LEN 字段（wireType=2）的归属判断，三条路都无损：
     * 文本 -> String；完整合法 -> 子消息；其余 -> 原始字节（hex-> 前缀）。
     */
    private void putLengthDelimited(int fieldNumber, byte[] raw, int depth) {
        if (raw.length == 0) {
            // 空 LEN 字段就是空串，别写成 "hex->"
            putValue(fieldNumber, "");
            return;
        }
        if (isTextual(raw)) {
            putValue(fieldNumber, new String(raw, StandardCharsets.UTF_8));
            return;
        }
        ProtoData sub = parseMessage(raw, depth, false);
        if (sub != null) {
            putValue(fieldNumber, sub);
            return;
        }
        // 既不是文本、也解析不成完整消息 —— 这是二进制字段（下载 token、sha、cookie 等）。
        // 必须原样保留，绝不能硬塞进子消息解析：64 字节 token 会被解成 {"14":..,"23052":..}
        putValue(fieldNumber, HEX_PREFIX + bytesToHex(raw));
    }

    /**
     * UTF-8 可逆且不含控制字符才认为是文本。
     * 控制字符（tag/长度字节）出现说明这是消息而不是字符串；U+FFFD 说明 UTF-8 非法。
     */
    private static boolean isTextual(byte[] bytes) {
        if (bytes.length == 0) {
            return false;
        }
        String text = new String(bytes, StandardCharsets.UTF_8);
        if (!Arrays.equals(bytes, text.getBytes(StandardCharsets.UTF_8))) {
            return false;
        }
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c < 0x20 && c != '\n' && c != '\r' && c != '\t') {
                return false;
            }
            if (c == '\uFFFD') {
                return false;
            }
        }
        return true;
    }

    public JSONObject toJSON() {
        try {
            JSONObject obj = new JSONObject();
            for (Integer k_index : values.keySet()) {
                List<?> list = values.get(k_index);
                if (list.size() > 1) {
                    JSONArray arr = new JSONArray();
                    for (Object o : list) {
                        arr.put(valueToText(o));
                    }
                    obj.put(String.valueOf(k_index), arr);
                } else {
                    for (Object o : list) {
                        obj.put(String.valueOf(k_index), valueToText(o));
                    }
                }
            }
            return obj;
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    private Object valueToText(Object value) throws Exception {
        if (value instanceof ProtoData data) {
            return data.toJSON();
        } else {
            return value;
        }
    }

    public byte[] toBytes() {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        CodedOutputStream out = CodedOutputStream.newInstance(bos);
        try {
            for (Integer k_index : values.keySet()) {
                List<?> list = values.get(k_index);
                for (Object o : list) {
                    writeField(out, k_index, o);
                }
            }
            out.flush();
            return bos.toByteArray();
        } catch (Exception e) {
            return new byte[0];
        }
    }

    private void writeField(CodedOutputStream out, int fieldNumber, Object value) throws Exception {
        if (value instanceof Long) {
            out.writeInt64(fieldNumber, (Long) value);
        } else if (value instanceof Integer) {
            out.writeInt32(fieldNumber, (Integer) value);
        } else if (value instanceof Boolean) {
            out.writeBool(fieldNumber, (Boolean) value);
        } else if (value instanceof Double) {
            out.writeDouble(fieldNumber, (Double) value);
        } else if (value instanceof Float) {
            out.writeFloat(fieldNumber, (Float) value);
        } else if (value instanceof String s) {
            if (s.startsWith(HEX_PREFIX)) {
                String hexStr = s.substring(HEX_PREFIX.length());
                out.writeByteArray(fieldNumber, hexToBytes(hexStr));
            } else {
                out.writeByteArray(fieldNumber, s.getBytes(StandardCharsets.UTF_8));
            }
        } else if (value instanceof ProtoData data) {
            byte[] subBytes = data.toBytes();
            out.writeByteArray(fieldNumber, subBytes);
        } else if (value instanceof byte[] bytes) {
            out.writeByteArray(fieldNumber, bytes);
        }
    }

    public boolean hasField(int fieldNumber) {
        return values.containsKey(fieldNumber);
    }

    public int getFieldCount(int fieldNumber) {
        List<Object> list = values.get(fieldNumber);
        return list != null ? list.size() : 0;
    }

    public Object get(int fieldNumber) {
        List<Object> list = values.get(fieldNumber);
        return (list != null && !list.isEmpty()) ? list.get(0) : null;
    }

    public List<Object> getAll(int fieldNumber) {
        List<Object> list = values.get(fieldNumber);
        return list != null ? list : new ArrayList<>();
    }

    public int getInt(int fieldNumber) {
        return getInt(fieldNumber, 0);
    }

    public int getInt(int fieldNumber, int defaultValue) {
        Object val = get(fieldNumber);
        if (val instanceof Number) {
            return ((Number) val).intValue();
        }
        return defaultValue;
    }

    public long getLong(int fieldNumber) {
        return getLong(fieldNumber, 0L);
    }

    public long getLong(int fieldNumber, long defaultValue) {
        Object val = get(fieldNumber);
        if (val instanceof Number) {
            return ((Number) val).longValue();
        }
        return defaultValue;
    }

    public boolean getBool(int fieldNumber) {
        return getBool(fieldNumber, false);
    }

    public boolean getBool(int fieldNumber, boolean defaultValue) {
        Object val = get(fieldNumber);
        if (val instanceof Boolean) {
            return (Boolean) val;
        }
        if (val instanceof Number) {
            return ((Number) val).intValue() != 0;
        }
        return defaultValue;
    }

    public float getFloat(int fieldNumber) {
        return getFloat(fieldNumber, 0f);
    }

    public float getFloat(int fieldNumber, float defaultValue) {
        Object val = get(fieldNumber);
        if (val instanceof Number) {
            if (val instanceof Float) {
                return (Float) val;
            }
            return Float.intBitsToFloat(((Number) val).intValue());
        }
        return defaultValue;
    }

    public double getDouble(int fieldNumber) {
        return getDouble(fieldNumber, 0.0);
    }

    public double getDouble(int fieldNumber, double defaultValue) {
        Object val = get(fieldNumber);
        if (val instanceof Number) {
            if (val instanceof Double) {
                return (Double) val;
            }
            return Double.longBitsToDouble(((Number) val).longValue());
        }
        return defaultValue;
    }

    public String getString(int fieldNumber) {
        return getString(fieldNumber, "");
    }

    public String getString(int fieldNumber, String defaultValue) {
        Object val = get(fieldNumber);
        if (val instanceof String) {
            return (String) val;
        }
        if (val instanceof byte[]) {
            return new String((byte[]) val, StandardCharsets.UTF_8);
        }
        return defaultValue;
    }

    /** 取字段原始字节：String（含 hex-> 前缀）/ byte[] 都能还原；子消息返回 null。 */
    public byte[] getBytes(int fieldNumber) {
        Object val = get(fieldNumber);
        if (val instanceof byte[]) {
            return (byte[]) val;
        }
        if (val instanceof String s) {
            if (s.startsWith(HEX_PREFIX)) {
                return hexToBytes(s.substring(HEX_PREFIX.length()));
            }
            return s.getBytes(StandardCharsets.UTF_8);
        }
        return null;
    }

    /** 取字段 hex（小写、无前缀）。下载 token / sha / cookie 这类二进制字段用这个。 */
    public String getHex(int fieldNumber) {
        return getHex(fieldNumber, "");
    }

    public String getHex(int fieldNumber, String defaultValue) {
        byte[] bytes = getBytes(fieldNumber);
        return bytes == null ? defaultValue : bytesToHex(bytes).toLowerCase(Locale.ROOT);
    }

    public ProtoData getMessage(int fieldNumber) {
        Object val = get(fieldNumber);
        if (val instanceof ProtoData) {
            return (ProtoData) val;
        }
        return null;
    }

    public List<ProtoData> getMessages(int fieldNumber) {
        List<ProtoData> result = new ArrayList<>();
        List<Object> list = values.get(fieldNumber);
        if (list != null) {
            for (Object o : list) {
                if (o instanceof ProtoData) {
                    result.add((ProtoData) o);
                }
            }
        }
        return result;
    }

    public List<Integer> getInts(int fieldNumber) {
        List<Integer> result = new ArrayList<>();
        List<Object> list = values.get(fieldNumber);
        if (list != null) {
            for (Object o : list) {
                if (o instanceof Number) {
                    result.add(((Number) o).intValue());
                }
            }
        }
        return result;
    }

    public List<Long> getLongs(int fieldNumber) {
        List<Long> result = new ArrayList<>();
        List<Object> list = values.get(fieldNumber);
        if (list != null) {
            for (Object o : list) {
                if (o instanceof Number) {
                    result.add(((Number) o).longValue());
                }
            }
        }
        return result;
    }

    public List<String> getStrings(int fieldNumber) {
        List<String> result = new ArrayList<>();
        List<Object> list = values.get(fieldNumber);
        if (list != null) {
            for (Object o : list) {
                if (o instanceof String) {
                    result.add((String) o);
                } else if (o instanceof byte[]) {
                    result.add(new String((byte[]) o, StandardCharsets.UTF_8));
                }
            }
        }
        return result;
    }

    // ==================== 字段修改方法（防撤回篡改用） ====================

    public void removeField(int fieldNumber) {
        values.remove(fieldNumber);
    }

    public void clearAll() {
        values.clear();
    }

    public void setInt(int fieldNumber, int value) {
        List<Object> list = new ArrayList<>();
        list.add((long) value);
        values.put(fieldNumber, list);
    }

    public void setLong(int fieldNumber, long value) {
        List<Object> list = new ArrayList<>();
        list.add(value);
        values.put(fieldNumber, list);
    }

    public void setString(int fieldNumber, String value) {
        List<Object> list = new ArrayList<>();
        list.add(value);
        values.put(fieldNumber, list);
    }

    public void setMessage(int fieldNumber, ProtoData value) {
        List<Object> list = new ArrayList<>();
        list.add(value);
        values.put(fieldNumber, list);
    }

    public void set(int fieldNumber, Object value) {
        List<Object> list = new ArrayList<>();
        list.add(value);
        values.put(fieldNumber, list);
    }

    public void setAll(int fieldNumber, List<Object> newList) {
        values.put(fieldNumber, newList);
    }
}