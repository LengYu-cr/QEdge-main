package me.lengyu.qedge.plugin.api;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import java.io.File;
import java.util.List;
import java.util.Map;
import java.util.ArrayList;
import org.json.JSONObject;
import org.json.JSONArray;
import org.json.JSONException;
import me.lengyu.qedge.lifecycle.DynamicActivityRegistry;
import me.lengyu.qedge.plugin.PluginCompiler;
import me.lengyu.qedge.plugin.bean.ForbidInfo;
import me.lengyu.qedge.plugin.bean.FriendInfo;
import me.lengyu.qedge.plugin.bean.GroupInfo;
import me.lengyu.qedge.plugin.bean.MemberInfo;
import me.lengyu.qedge.utils.HttpUtils;
import me.lengyu.qedge.utils.JsonConfigUtils;
import me.lengyu.qedge.utils.JarLoader;
import me.lengyu.qedge.utils.LogUtils;
import me.lengyu.qedge.utils.Toasts;
import me.lengyu.qedge.utils.HostInfo;
import me.lengyu.qedge.utils.qq.CookieTool;
import me.lengyu.qedge.utils.qq.FriendTool;
import me.lengyu.qedge.utils.qq.MsgTool;
import me.lengyu.qedge.utils.qq.QQCurrentEnv;
import me.lengyu.qedge.utils.qq.QQServiceHelper;
import me.lengyu.qedge.utils.qq.TroopTool;
import me.lengyu.qedge.utils.qq.ExtraTool;
import me.lengyu.qedge.utils.json.ProtoData;
import me.lengyu.qedge.plugin.bean.BlackUser;
import me.lengyu.qedge.plugin.bean.JointGroup;
import com.tencent.mobileqq.data.Card;

/**
 * @Author 冷雨
 * @Description Java插件方法类
 */
public class PluginMethod {
    private final PluginCompiler compiler;

    public PluginMethod(PluginCompiler compiler) {
        this.compiler = compiler;
    }

    private String getConfigPath() {
        return compiler.info.getDirPath() + "/config/";
    }

    /**
     * 组装接口失败结果 {"code":-1,"msg":...}。
     * 用 JSONObject 拼，msg 里带引号/反斜杠也不会破坏 JSON 结构。
     */
    private static String errorJson(String msg) {
        try {
            return new JSONObject().put("code", -1).put("msg", msg).toString();
        } catch (JSONException e) {
            // msg 一定是字符串，正常不会抛；兜底给一个合法 JSON
            return "{\"code\":-1,\"msg\":\"unknown error\"}";
        }
    }

    public void log(String fileName, String msg) {
        runWithErrorHandle(() -> {
            File dir = new File(compiler.info.getDirPath());
            if (!dir.exists()) dir.mkdirs();
            File logFile = new File(dir, fileName != null ? fileName : "log.txt");
            try {
                java.io.FileWriter writer = new java.io.FileWriter(logFile, true);
                writer.write(msg + "\n");
                writer.close();
            } catch (java.io.IOException e) {
                throw new RuntimeException(e);
            }
        });
    }

    public void log(String msg) {
        log("log.txt", msg);
    }

    public Activity getNowActivity() {
        return (Activity) runWithErrorHandle(() -> {
            return QQCurrentEnv.getActivity();
        });
    }

    public void toast(Object msg) {
        Toasts.toast(msg != null ? msg.toString() : "null");
    }

    public void toastLong(Object msg) {
        Toasts.toast(msg != null ? msg.toString() : "null");
    }

    public void qqToast(int icon, Object msg) {
        Toasts.qqToast(icon, msg != null ? msg.toString() : "null");
    }

    public void addItem(String name, String callback) {
        compiler.getMenuItems().put(name, callback);
    }

    public void addMenuItem(String name, String callback) {
        addMenuItem(name, callback, null);
    }

    public void addMenuItem(String name, String callback, int[] msgTypes) {
        String types = "";
        if (msgTypes != null) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < msgTypes.length; i++) {
                if (i > 0) sb.append(",");
                sb.append(msgTypes[i]);
            }
            types = sb.toString();
        }
        String item = "[QEdge]," + compiler.info.getId() + "," + name + "," + callback + "," + types;
        compiler.addMenuItem(item);
    }

    public void loadJava(String path) {
        runWithErrorHandle(() -> {
            try {
                me.lengyu.rbsh.engine.BshEngine engine = compiler.getEngine();
                if (engine == null) {
                    throw new IllegalStateException("Java 插件尚未启动: " + path);
                }
                File scriptFile = new File(path);
                if (engine.eval(PluginCompiler.readScriptText(scriptFile),
                        scriptFile.getAbsolutePath(), compiler.info.getDirPath()) != 0) {
                    String detail = compiler.takeLastError();
                    throw new RuntimeException("loadJava 执行失败: " + path
                            + (detail.isEmpty() ? "" : "\n" + detail));
                }
            } catch (Exception e) {
                String message = e.getMessage();
                throw new RuntimeException(message != null ? message : e.toString(), e);
            }
        });
    }

    public void loadJar(String path) {
        runWithErrorHandle(() -> {
            try {
                java.lang.ClassLoader loader = JarLoader.loadJar(path);
                compiler.getLoader().addClassLoader(loader);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }

    public void loadDex(String path) {
        loadJar(path);
    }

    public void registerActivity(Class<?> activityClass) {
        runWithErrorHandle(() -> {
            if (!Activity.class.isAssignableFrom(activityClass)) {
                throw new RuntimeException("注册类必须是Activity的实现类");
            }
            DynamicActivityRegistry.register(activityClass);
            compiler.registerActivity(activityClass.getName());
        });
    }

    public String getPluginPath() {
        return compiler.info.getDirPath();
    }

    public String getPluginId() {
        return compiler.info.getId();
    }

    public String getCurrentUin() {
        return runWithErrorHandle(QQCurrentEnv::getCurrentUin);
    }

    public String getCurrentName() {
        return runWithErrorHandle(QQCurrentEnv::getCurrentName);
    }

    public String getCurrentUid() {
        return runWithErrorHandle(QQCurrentEnv::getCurrentUid);
    }

    public List<FriendInfo> getAllFriend() {
        return runWithErrorHandle(FriendTool::getAllFriend);
    }

    public boolean isFriend(String uin) {
        return runWithErrorHandle(() -> FriendTool.isFriend(uin));
    }

    public void sendZan(String uin, int num) {
        runWithErrorHandle(() -> FriendTool.sendZan(uin, num));
    }

    public List<GroupInfo> getGroupList() {
        return runWithErrorHandle(() -> TroopTool.INSTANCE.getGroupList());
    }

    public Object getGroupInfo(String group) {
        return runWithErrorHandle(() -> TroopTool.INSTANCE.getGroupInfo(group));
    }

    public void shutUpAll(String group, boolean enable) {
        runWithErrorHandle(() -> TroopTool.INSTANCE.shutUpAll(group, enable));
    }

    public void shutUp(String group, String uin, long time) {
        runWithErrorHandle(() -> TroopTool.INSTANCE.shutUp(group, uin, time));
    }

    public void setGroupAdmin(String group, String uin, boolean enable) {
        runWithErrorHandle(() -> TroopTool.INSTANCE.setGroupAdmin(group, uin, enable));
    }

    public void setMemberTitle(String group, String uin, String title) {
        runWithErrorHandle(() -> ExtraTool.setMemberTitle(group, uin, title));
    }

    public void changeGroupName(String group, String name) {
        runWithErrorHandle(() -> ExtraTool.changeGroupName(group, name));
    }

    public void kickGroup(String group, String uin, boolean block) {
        runWithErrorHandle(() -> TroopTool.INSTANCE.kickGroup(group, uin, block));
    }

    public void clockIn(String group) {
        runWithErrorHandle(() -> ExtraTool.groupClockIn(group));
    }

    public List<MemberInfo> getGroupMemberList(String group) {
        return runWithErrorHandle(() -> TroopTool.INSTANCE.getGroupMemberList(group));
    }

    public List<ForbidInfo> getForbidInfo(String group) {
        return runWithErrorHandle(() -> TroopTool.INSTANCE.getForbidInfo(group));
    }

    public void sendMsg(String peerUin, String msg, int chatType) {
        runWithErrorHandle(() -> MsgTool.sendMsg(peerUin, msg, chatType));
    }

    public void sendPic(String peerUin, String path, int chatType) {
        runWithErrorHandle(() -> MsgTool.sendPic(peerUin, path, chatType));
    }

    public void sendEmotion(String peerUin, String path, int chatType) {
        runWithErrorHandle(() -> MsgTool.sendEmotion(peerUin, path, chatType));
    }

    public void sendPtt(String peerUin, String path, int chatType) {
        runWithErrorHandle(() -> MsgTool.sendPtt(peerUin, path, chatType));
    }

    public void sendCard(String peerUin, String data, int chatType) {
        runWithErrorHandle(() -> MsgTool.sendCard(peerUin, data, chatType));
    }

    public void sendVideo(String peerUin, String path, int chatType) {
        runWithErrorHandle(() -> MsgTool.sendVideo(peerUin, path, chatType));
    }

    public void sendFile(String peerUin, String path, int chatType) {
        runWithErrorHandle(() -> MsgTool.sendFile(peerUin, path, chatType));
    }

    public void sendPai(String toUin, String peerUin, int chatType) {
        runWithErrorHandle(() -> ExtraTool.sendPai(peerUin, toUin));
    }

    public void sendPai(String peerUin, String toUin) {
        runWithErrorHandle(() -> ExtraTool.sendPai(peerUin, toUin));
    }

    public void recallMsg(int chatType, String peerUin, long msgId) {
        runWithErrorHandle(() -> MsgTool.recallMsg(chatType, peerUin, msgId));
    }

    /**
     * 把本地图片添加为自定义表情（添加到表情包）。
     * 走 QQ 自带的 ShareHandlerApiImpl.addToEmo，表情会自动上传同步到漫游。
     *
     * @param path 本地图片路径
     * @return QQ 返回码：0 成功（或表情已存在/已同步），1 失败（文件不存在、QQ 未初始化），2 表情包已满
     */
    public int addToEmo(String path) {
        return runWithErrorHandle(() -> {
            if (path == null || path.trim().isEmpty()) {
                throw new IllegalArgumentException("图片路径不能为空");
            }
            String localPath = path.trim();
            if (!new File(localPath).exists()) {
                throw new IllegalArgumentException("图片不存在: " + localPath);
            }
            Object app = QQCurrentEnv.getQQAppInterface();
            if (app == null) {
                throw new IllegalStateException("QQ 尚未初始化");
            }
            ClassLoader cl = app.getClass().getClassLoader();
            try {
                Class<?> apiClass = cl.loadClass("com.tencent.mobileqq.sharepanel.api.IShareHandlerApi");
                Object handler = QQServiceHelper.getApi(apiClass);
                if (handler == null) {
                    throw new IllegalStateException("当前 QQ 版本不支持添加到表情");
                }
                java.lang.reflect.Method method = handler.getClass().getMethod("addToEmo", String.class);
                Object ret = method.invoke(handler, localPath);
                return ret instanceof Integer ? (Integer) ret : 0;
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("添加到表情失败: " + e.getMessage(), e);
            }
        });
    }

    /**
     * 从表情包里删除一个自定义表情。
     * 流程与 QQ 收藏表情面板一致：没同步过的直接删本地 DB；已同步过的（有 resid）标记
     * needDel 后走 FavEmoRoamingHandler.delUserEmoRoamingReq 通知服务端一起删。
     * 注意：带 resid 的表情是异步删除，返回 0 只代表请求已发出，服务端返回成功后才真正删库。
     *
     * @param path 表情的本地路径或图片 URL（文件不存在时也可按 emoPath 末尾文件名匹配）
     * @return 0 已处理，1 没找到对应表情
     */
    public int delEmo(String path) {
        return runWithErrorHandle(() -> {
            if (path == null || path.trim().isEmpty()) {
                throw new IllegalArgumentException("表情路径不能为空");
            }
            String target = path.trim();
            if (target.startsWith("http")) {
                String local = MsgTool.handlePicPath(target);
                if (local == null || local.trim().isEmpty()) {
                    throw new IllegalStateException("图片下载失败: " + target);
                }
                target = local.trim();
            }
            Object app = QQCurrentEnv.getQQAppInterface();
            Object runtime = QQServiceHelper.getRuntime();
            if (app == null || runtime == null) {
                throw new IllegalStateException("QQ 尚未初始化");
            }
            ClassLoader cl = app.getClass().getClassLoader();
            try {
                Class<?> dbApiClass = cl.loadClass("com.tencent.mobileqq.emosm.api.IFavroamingDBManagerService");
                Class<?> dataClass = cl.loadClass("com.tencent.mobileqq.data.CustomEmotionData");
                Object dbService = mqq.app.AppRuntime.class
                        .getMethod("getRuntimeService", Class.class, String.class)
                        .invoke(runtime, dbApiClass, "");
                if (dbService == null) {
                    throw new IllegalStateException("当前 QQ 版本不支持删除表情");
                }

                File file = new File(target);
                String md5 = null;
                if (file.exists()) {
                    try {
                        md5 = com.tencent.qqnt.kernel.nativeinterface.QQNTWrapperUtil.CppProxy.genFileMd5Hex(target);
                    } catch (Throwable ignored) {
                    }
                }

                Object matched = null;
                List<?> dataList = (List<?>) dbApiClass.getMethod("getEmoticonDataList").invoke(dbService);
                if (dataList != null) {
                    for (Object data : dataList) {
                        if (data == null) continue;
                        String emoPath = (String) readEmoField(data, "emoPath");
                        String dataMd5 = (String) readEmoField(data, "md5");
                        boolean hit = target.equals(emoPath)
                                || (emoPath != null && emoPath.endsWith("/" + file.getName()))
                                || (md5 != null && md5.equalsIgnoreCase(dataMd5));
                        if (hit) {
                            matched = data;
                            break;
                        }
                    }
                }
                if (matched == null) {
                    return 1;
                }

                String resid = (String) readEmoField(matched, "resid");
                if (resid == null || resid.isEmpty()) {
                    dbApiClass.getMethod("deleteCustomEmotion", dataClass).invoke(dbService, matched);
                } else {
                    java.lang.reflect.Field type = matched.getClass().getField("RomaingType");
                    type.set(matched, "needDel");
                    dbApiClass.getMethod("updateCustomEmotion", dataClass).invoke(dbService, matched);
                    Object handler = cl.loadClass("com.tencent.common.app.AppInterface")
                            .getMethod("getBusinessHandler", String.class)
                            .invoke(app, favEmoHandlerKey(cl));
                    if (handler != null) {
                        cl.loadClass("com.tencent.mobileqq.app.FavEmoRoamingHandler")
                                .getMethod("delUserEmoRoamingReq", List.class, boolean.class)
                                .invoke(handler, java.util.Collections.singletonList(resid), false);
                    }
                }
                return 0;
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("删除表情失败: " + e.getMessage(), e);
            }
        });
    }

    private static Object readEmoField(Object target, String name) {
        try {
            java.lang.reflect.Field field = target.getClass().getField(name);
            return field.get(target);
        } catch (Throwable e) {
            return null;
        }
    }

    /** FavEmoRoamingHandler 的 getBusinessHandler key */
    private static String favEmoHandlerKey(ClassLoader cl) {
        try {
            Object key = cl.loadClass("com.tencent.mobileqq.app.FavEmoRoamingHandler").getField("e").get(null);
            if (key instanceof String && !((String) key).isEmpty()) {
                return (String) key;
            }
        } catch (Throwable ignored) {
        }
        return "com.tencent.mobileqq.app.FavEmoRoamingHandler";
    }

    /**
     * 获取自定义表情包列表（QQ「我的表情」里的表情）。
     * 每项字段：emoPath 本地路径、md5、resid 漫游 id（空表示没同步过）、emoId、eId、url、romaingType 同步状态。
     */
    public List<JSONObject> getEmoList() {
        return runWithErrorHandle(() -> {
            Object app = QQCurrentEnv.getQQAppInterface();
            Object runtime = QQServiceHelper.getRuntime();
            if (app == null || runtime == null) {
                throw new IllegalStateException("QQ 尚未初始化");
            }
            ClassLoader cl = app.getClass().getClassLoader();
            try {
                Class<?> dbApiClass = cl.loadClass("com.tencent.mobileqq.emosm.api.IFavroamingDBManagerService");
                Object dbService = mqq.app.AppRuntime.class
                        .getMethod("getRuntimeService", Class.class, String.class)
                        .invoke(runtime, dbApiClass, "");
                if (dbService == null) {
                    throw new IllegalStateException("当前 QQ 版本不支持读取表情列表");
                }
                List<?> dataList = (List<?>) dbApiClass.getMethod("getEmoticonDataList").invoke(dbService);
                List<JSONObject> out = new ArrayList<>();
                if (dataList == null) {
                    return out;
                }
                for (Object data : dataList) {
                    if (data == null) continue;
                    JSONObject item = new JSONObject();
                    item.put("emoPath", str(readEmoField(data, "emoPath")));
                    item.put("md5", str(readEmoField(data, "md5")));
                    item.put("resid", str(readEmoField(data, "resid")));
                    item.put("emoId", readEmoField(data, "emoId"));
                    item.put("eId", str(readEmoField(data, "eId")));
                    item.put("url", str(readEmoField(data, "url")));
                    item.put("romaingType", str(readEmoField(data, "RomaingType")));
                    out.add(item);
                }
                return out;
            } catch (ReflectiveOperationException | JSONException e) {
                throw new IllegalStateException("读取表情列表失败: " + e.getMessage(), e);
            }
        });
    }

    private static String str(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    public String getSkey() {
        return runWithErrorHandle(CookieTool::getSkey);
    }

    public String getPskey(String url) {
        return runWithErrorHandle(() -> CookieTool.getPskey(url));
    }

    public String getRealSkey() {
        return runWithErrorHandle(CookieTool::getRealSkey);
    }

    public String getStweb() {
        return runWithErrorHandle(CookieTool::getStweb);
    }

    public String getPt4Token(String url) {
        return runWithErrorHandle(() -> CookieTool.getPt4Token(url));
    }

    public String getGTK(String url) {
        return runWithErrorHandle(() -> CookieTool.getGTK(url));
    }

    public long getBkn(String key) {
        return runWithErrorHandle(() -> CookieTool.getBkn(key));
    }

    public String getGroupRKey() {
        return runWithErrorHandle(CookieTool::getGroupRKey);
    }

    public String getFriendRKey() {
        return runWithErrorHandle(CookieTool::getFriendRKey);
    }

    public String getGtk(String skey) {
        return runWithErrorHandle(() -> String.valueOf(CookieTool.getGtk(skey)));
    }

    public void putString(String configName, String key, String value) {
        runWithErrorHandle(() -> JsonConfigUtils.putString(getConfigPath(), configName, key, value));
    }

    public String getString(String configName, String key, String defaultValue) {
        return runWithErrorHandle(() -> JsonConfigUtils.getString(getConfigPath(), configName, key, defaultValue));
    }

    public void putInt(String configName, String key, int value) {
        runWithErrorHandle(() -> JsonConfigUtils.putInt(getConfigPath(), configName, key, value));
    }

    public int getInt(String configName, String key, int defaultValue) {
        return runWithErrorHandle(() -> JsonConfigUtils.getInt(getConfigPath(), configName, key, defaultValue));
    }

    public void putBoolean(String configName, String key, boolean value) {
        runWithErrorHandle(() -> JsonConfigUtils.putBoolean(getConfigPath(), configName, key, value));
    }

    public boolean getBoolean(String configName, String key, boolean defaultValue) {
        return runWithErrorHandle(() -> JsonConfigUtils.getBoolean(getConfigPath(), configName, key, defaultValue));
    }

    public void putLong(String configName, String key, long value) {
        runWithErrorHandle(() -> JsonConfigUtils.putLong(getConfigPath(), configName, key, value));
    }

    public long getLong(String configName, String key, long defaultValue) {
        return runWithErrorHandle(() -> JsonConfigUtils.getLong(getConfigPath(), configName, key, defaultValue));
    }

    public void putDouble(String configName, String key, double value) {
        runWithErrorHandle(() -> JsonConfigUtils.putDouble(getConfigPath(), configName, key, value));
    }

    public double getDouble(String configName, String key, double defaultValue) {
        return runWithErrorHandle(() -> JsonConfigUtils.getDouble(getConfigPath(), configName, key, defaultValue));
    }

    public void remove(String configName, String key) {
        runWithErrorHandle(() -> JsonConfigUtils.remove(getConfigPath(), configName, key));
    }

    public boolean contains(String configName, String key) {
        return runWithErrorHandle(() -> JsonConfigUtils.contains(getConfigPath(), configName, key));
    }

    public void clear(String configName) {
        runWithErrorHandle(() -> JsonConfigUtils.clear(getConfigPath(), configName));
    }

    public Map<String, Object> getConfigMap(String configName) {
        return runWithErrorHandle(() -> JsonConfigUtils.getConfigMap(getConfigPath(), configName));
    }

    public String getConfigPath(String configName) {
        return runWithErrorHandle(() -> JsonConfigUtils.getConfigPath(getConfigPath(), configName));
    }

    public void startQQActivity(String activityClass) {
        runWithErrorHandle(() -> {
            try {
                Activity activity = getNowActivity();
                if (activity != null) {
                    Class<?> cls = Class.forName(activityClass);
                    Intent intent = new Intent(activity, cls);
                    activity.startActivity(intent);
                }
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }

    public void startQQActivity(String activityClass, Map<String, String> extras) {
        runWithErrorHandle(() -> {
            try {
                Activity activity = getNowActivity();
                if (activity != null) {
                    Class<?> cls = Class.forName(activityClass);
                    Intent intent = new Intent(activity, cls);
                    if (extras != null) {
                        for (Map.Entry<String, String> entry : extras.entrySet()) {
                            intent.putExtra(entry.getKey(), entry.getValue());
                        }
                    }
                    activity.startActivity(intent);
                }
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }

    public String httpGet(String url) {
        return runWithErrorHandle(() -> {
            java.util.concurrent.ExecutorService executor = java.util.concurrent.Executors.newSingleThreadExecutor();
            java.util.concurrent.Future<String> future = executor.submit(() -> HttpUtils.get(url));
            try {
                return future.get();
            } catch (java.util.concurrent.ExecutionException | InterruptedException e) {
                throw new RuntimeException(e);
            } finally {
                executor.shutdown();
            }
        });
    }

    public String httpGet(String url, int connectTimeout, int readTimeout) {
        return runWithErrorHandle(() -> {
            java.util.concurrent.ExecutorService executor = java.util.concurrent.Executors.newSingleThreadExecutor();
            java.util.concurrent.Future<String> future = executor.submit(() -> HttpUtils.get(url, connectTimeout, readTimeout));
            try {
                return future.get();
            } catch (java.util.concurrent.ExecutionException | InterruptedException e) {
                throw new RuntimeException(e);
            } finally {
                executor.shutdown();
            }
        });
    }

    public String httpPost(String url, String body) {
        return runWithErrorHandle(() -> {
            java.util.concurrent.ExecutorService executor = java.util.concurrent.Executors.newSingleThreadExecutor();
            java.util.concurrent.Future<String> future = executor.submit(() -> HttpUtils.post(url, body));
            try {
                return future.get();
            } catch (java.util.concurrent.ExecutionException | InterruptedException e) {
                throw new RuntimeException(e);
            } finally {
                executor.shutdown();
            }
        });
    }

    public String httpPost(String url, String body, String contentType) {
        return runWithErrorHandle(() -> {
            java.util.concurrent.ExecutorService executor = java.util.concurrent.Executors.newSingleThreadExecutor();
            java.util.concurrent.Future<String> future = executor.submit(() -> HttpUtils.post(url, body, contentType));
            try {
                return future.get();
            } catch (java.util.concurrent.ExecutionException | InterruptedException e) {
                throw new RuntimeException(e);
            } finally {
                executor.shutdown();
            }
        });
    }

    public boolean downloadFile(String url, String savePath) {
        return runWithErrorHandle(() -> {
            java.util.concurrent.ExecutorService executor = java.util.concurrent.Executors.newSingleThreadExecutor();
            java.util.concurrent.Future<Boolean> future = executor.submit(() -> HttpUtils.downloadSync(url, savePath));
            try {
                return future.get();
            } catch (java.util.concurrent.ExecutionException | InterruptedException e) {
                throw new RuntimeException(e);
            } finally {
                executor.shutdown();
            }
        });
    }

    /** MP3 转 Silk 接口：拼上 mp3 直链，返回 {"code":1,"message":"silk 文件地址"} */
    private static final String SILK_API = "https://oiapi.net/API/Mp32Silk?url=";

    /**
     * MP3 转 Silk 语音
     *
     * @param mp3Url mp3 直链
     * @return 本地 silk 文件绝对路径，失败返回 null
     */
    public String mp3ToSilk(String mp3Url) {
        return runWithErrorHandle(() -> {
            if (mp3Url == null || mp3Url.trim().isEmpty()) return null;
            String url;
            try {
                url = SILK_API + java.net.URLEncoder.encode(mp3Url.trim(), "UTF-8");
            } catch (Exception e) {
                log("silk转换: 参数编码失败 " + e.getMessage());
                return null;
            }
            String raw = HttpUtils.get(url, 15000, 120000);
            if (raw == null) {
                log("silk转换: 接口无响应");
                return null;
            }
            String silkUrl;
            try {
                JSONObject o = new JSONObject(raw);
                if (o.optInt("code", -1) != 1) {
                    log("silk转换失败: " + o.optString("message", raw));
                    return null;
                }
                silkUrl = o.optString("message", "").trim();
            } catch (Exception e) {
                log("silk转换: 响应不是 JSON " + raw);
                return null;
            }
            if (silkUrl.isEmpty()) {
                log("silk转换: 没有返回文件地址 " + raw);
                return null;
            }
            File dir = new File(getPluginPath(), "data/voice");
            if (!dir.exists() && !dir.mkdirs()) {
                log("silk转换: 创建目录失败 " + dir.getAbsolutePath());
                return null;
            }
            File target = new File(dir, silkFileName(silkUrl));
            if (target.exists() && target.length() == 0) {
                target.delete();
            }
            if (!target.exists() && !HttpUtils.downloadSync(silkUrl, target.getAbsolutePath())) {
                log("silk转换: 下载失败 " + silkUrl);
                return null;
            }
            if (!target.exists() || target.length() == 0) {
                log("silk转换: 下载结果为空 " + target.getPath());
                return null;
            }
            log("silk转换成功: " + target.getAbsolutePath() + " (" + target.length() + " 字节)");
            return target.getAbsolutePath();
        });
    }

    private static String silkFileName(String url) {
        String path = url;
        int q = path.indexOf('?');
        if (q >= 0) path = path.substring(0, q);
        int slash = path.lastIndexOf('/');
        String name = (slash >= 0 ? path.substring(slash + 1) : path)
                .replaceAll("[\\\\/:*?\"<>|]", "_").trim();
        if (name.isEmpty()) name = "voice_" + System.currentTimeMillis() + ".silk";
        else if (name.indexOf('.') < 0) name = name + ".silk";
        return name;
    }

    /** 语音合成接口：?action=list 取音色列表，?action=voice&voice_id=..&content=.. 合成语音 */
    private static final String TTS_API = "https://api-v2.yuafeng.cn/API/kktts.php";

    /** 默认音色（甜妹） */
    public static final String TTS_DEFAULT_VOICE = "cc073894e597a60a8a784ef4b4e9b473";

    /**
     * 获取音色列表，只保留 id/name/category，避免把近 200 条原始数据塞进上下文。
     *
     * @param keyword 名字或分类里包含的关键字，空则不过滤
     * @param limit   最多返回多少个，&lt;=0 按 30
     * @return {"code":0,"total":总数,"count":返回数,"list":[{"id","name","category"}]}，失败返回 null
     */
    public String ttsVoiceList(String keyword, int limit) {
        return runWithErrorHandle(() -> {
            String raw = HttpUtils.get(TTS_API + "?action=list", 15000, 60000);
            if (raw == null) {
                log("音色列表: 接口无响应");
                return null;
            }
            JSONArray src;
            try {
                src = new JSONObject(raw).optJSONArray("list");
            } catch (Exception e) {
                return errorJson("音色列表不是合法 JSON");
            }
            if (src == null) {
                return errorJson("音色列表为空");
            }
            String kw = keyword == null ? "" : keyword.trim();
            int max = limit <= 0 ? 30 : limit;
            try {
                // 音色会按「热门 / 女声」等分类重复出现，先按 id 去重
                java.util.LinkedHashSet<String> ids = new java.util.LinkedHashSet<>();
                for (int i = 0; i < src.length(); i++) {
                    JSONObject one = src.optJSONObject(i);
                    if (one == null) continue;
                    String id = one.optString("id", "");
                    if (!id.isEmpty()) ids.add(id);
                }
                java.util.HashSet<String> added = new java.util.HashSet<>();
                JSONArray out = new JSONArray();
                for (int i = 0; i < src.length() && out.length() < max; i++) {
                    JSONObject one = src.optJSONObject(i);
                    if (one == null) continue;
                    String id = one.optString("id", "");
                    if (id.isEmpty() || added.contains(id)) continue;
                    String name = one.optString("name", "");
                    String category = one.optString("category", "");
                    if (!kw.isEmpty() && name.indexOf(kw) < 0 && category.indexOf(kw) < 0) continue;
                    added.add(id);
                    JSONObject item = new JSONObject();
                    item.put("id", id);
                    item.put("name", name);
                    item.put("category", category);
                    out.put(item);
                }
                JSONObject result = new JSONObject();
                result.put("code", 0);
                result.put("total", ids.size());
                result.put("count", out.length());
                result.put("list", out);
                return result.toString();
            } catch (Exception e) {
                return errorJson("组装音色列表失败");
            }
        });
    }

    /**
     * 文本转语音（同步，几秒内返回 mp3 直链）。
     *
     * @param text    要合成的文本
     * @param voiceId 音色 id，空则用默认音色（甜妹）
     * @return 接口原始 JSON：成功 {"code":0,"data":{"url":"mp3 直链"}}，失败 {"code":-N,"msg":"原因"}；请求失败返回 null
     */
    public String ttsSynthesize(String text, String voiceId) {
        return runWithErrorHandle(() -> {
            if (text == null || text.trim().isEmpty()) {
                return errorJson("缺少 content 参数");
            }
            String vid = (voiceId == null || voiceId.trim().isEmpty()) ? TTS_DEFAULT_VOICE : voiceId.trim();
            String url;
            try {
                url = TTS_API + "?action=voice&voice_id=" + java.net.URLEncoder.encode(vid, "UTF-8")
                        + "&content=" + java.net.URLEncoder.encode(text.trim(), "UTF-8");
            } catch (Exception e) {
                return errorJson("参数编码失败: " + e.getMessage());
            }
            return HttpUtils.get(url, 15000, 120000);
        });
    }

    /** AI 生图接口：先创建任务拿 taskId，再轮询到出图（服务端自己最多轮 600 秒） */
    private static final String IMAGE_API = "https://v.yuafeng.cn/test/wst.php";

    /**
     * 创建生图任务（很快返回）。
     *
     * @param prompt 画面描述，如「一只橘猫坐在窗台上，水彩风」
     * @param ratio  比例，可选 1:1 / 3:4 / 4:3 / 9:16 / 16:9，其它值按 1:1
     * @return 接口原始 JSON：成功 {"code":0,"msg":"任务创建成功","data":{"taskId":"..."}}；
     *         失败 {"code":-N,"msg":"原因"}；请求本身失败返回 null
     */
    public String createImageTask(String prompt, String ratio) {
        return runWithErrorHandle(() -> {
            if (prompt == null || prompt.trim().isEmpty()) {
                return errorJson("缺少 text 参数");
            }
            String r = (ratio == null || ratio.trim().isEmpty()) ? "1:1" : ratio.trim();
            String createUrl;
            try {
                createUrl = IMAGE_API + "?text=" + java.net.URLEncoder.encode(prompt.trim(), "UTF-8")
                        + "&ratio=" + java.net.URLEncoder.encode(r, "UTF-8");
            } catch (Exception e) {
                return errorJson("参数编码失败: " + e.getMessage());
            }
            return HttpUtils.get(createUrl, 15000, 60000);
        });
    }

    /**
     * 等待生图任务出图（同步阻塞，出图前不返回）。
     * 服务端自己最多轮 600 秒，这里给足读超时，让它的超时逻辑先生效。
     *
     * @return 接口原始 JSON：成功 {"code":0,"msg":"ok","data":{"status":"completed","image":"图片直链","taskId":"..."}}，
     *         失败 {"code":-N,"msg":"原因"}；请求本身失败返回 null
     */
    public String waitImageTask(String taskId) {
        return runWithErrorHandle(() -> {
            if (taskId == null || taskId.trim().isEmpty()) {
                return errorJson("缺少 taskId");
            }
            String picUrl;
            try {
                picUrl = IMAGE_API + "?type=pic&id="
                        + java.net.URLEncoder.encode(taskId.trim(), "UTF-8");
            } catch (Exception e) {
                return errorJson("参数编码失败: " + e.getMessage());
            }
            return HttpUtils.get(picUrl, 15000, 660000);
        });
    }

    public String formatTime(long timestamp) {
        return runWithErrorHandle(() -> {
            java.text.SimpleDateFormat sdf = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
            return sdf.format(new java.util.Date(timestamp));
        });
    }

    public long getCurrentTimeMillis() {
        return System.currentTimeMillis();
    }

    public String getDeviceId() {
        return runWithErrorHandle(() -> {
            android.content.Context ctx = me.lengyu.qedge.utils.HostInfo.getContext();
            return android.provider.Settings.Secure.getString(ctx.getContentResolver(), android.provider.Settings.Secure.ANDROID_ID);
        });
    }

    public String getVersionName() {
        return runWithErrorHandle(() -> {
            try {
                android.content.Context ctx = me.lengyu.qedge.utils.HostInfo.getContext();
                return ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0).versionName;
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }

    public int getVersionCode() {
        return runWithErrorHandle(() -> {
            try {
                android.content.Context ctx = me.lengyu.qedge.utils.HostInfo.getContext();
                return ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0).versionCode;
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }

    public void runOnUiThread(Runnable runnable) {
        runWithErrorHandle(() -> {
            Activity activity = getNowActivity();
            if (activity != null) {
                activity.runOnUiThread(runnable);
            }
        });
    }

    /**
     * 脚本侧的 Outline 计算接口。
     *
     * 引擎的匿名类只能实现接口（底层是 Proxy），不能 `new ViewOutlineProvider(){}`
     * 这种继承抽象类的写法；宿主用真实子类转一层，脚本传 lambda 或脚本对象实现即可。
     */
    public interface OutlineFunction {
        void getOutline(android.view.View view, android.graphics.Outline outline);
    }

    /**
     * 给 View 装一个由脚本计算 Outline 的 provider。
     *
     * 脚本用法：
     * ```
     * setOutlineProvider(view, (v, outline) -> {
     *     outline.setRoundRect(0, 0, v.getWidth(), v.getHeight(), 24);
     * });
     * ```
     */
    public void setOutlineProvider(android.view.View view, OutlineFunction function) {
        runWithErrorHandle(() -> {
            if (view == null || function == null) return;
            view.setOutlineProvider(new android.view.ViewOutlineProvider() {
                @Override
                public void getOutline(android.view.View v, android.graphics.Outline outline) {
                    function.getOutline(v, outline);
                }
            });
            view.invalidateOutline();
        });
    }

    /** 页面加载完成回调（对应 WebViewClient.onPageFinished）。 */
    public interface PageFinishedFunction {
        void onPageFinished(android.webkit.WebView view, String url);
    }

    /** 链接拦截回调（对应 WebViewClient.shouldOverrideUrlLoading）：返回 true 表示本次导航被拦下。 */
    public interface UrlOverrideFunction {
        boolean shouldOverrideUrlLoading(android.webkit.WebView view, String url);
    }

    /**
     * 给 WebView 装一个由脚本回调驱动的 WebViewClient（替代脚本里不能写的匿名 WebViewClient）。
     *
     * 脚本用法：
     * ```
     * setWebViewClient(webView,
     *         (view, url) -> log("加载完成: " + url),
     *         (view, url) -> url.contains("play.google.com"));
     * ```
     * 两个回调都可以传 null；只有 onPageFinished 时把第二个参数写 null 即可。
     */
    public void setWebViewClient(android.webkit.WebView webView,
                                 PageFinishedFunction onPageFinished,
                                 UrlOverrideFunction urlFilter) {
        runWithErrorHandle(() -> {
            if (webView == null) return;
            webView.setWebViewClient(new android.webkit.WebViewClient() {
                @Override
                public void onPageFinished(android.webkit.WebView view, String url) {
                    if (onPageFinished != null) onPageFinished.onPageFinished(view, url);
                }

                @Override
                public boolean shouldOverrideUrlLoading(android.webkit.WebView view, String url) {
                    return urlFilter != null && urlFilter.shouldOverrideUrlLoading(view, url);
                }

                @Override
                public boolean shouldOverrideUrlLoading(android.webkit.WebView view,
                                                        android.webkit.WebResourceRequest request) {
                    if (urlFilter == null) return false;
                    return urlFilter.shouldOverrideUrlLoading(view, request.getUrl().toString());
                }
            });
        });
    }

    /** 脚本创建的 Drawable：自定义背景等，直接传给 view.setBackground(...)。 */
    public android.graphics.drawable.Drawable createDrawable(ScriptAdapters.DrawFunction function) {
        return runWithErrorHandle(() -> ScriptAdapters.createDrawable(function));
    }

    /**
     * 定时/周期任务（替代脚本里不能写的匿名 TimerTask）。
     *
     * 脚本用法：
     * ```
     * Object task = scheduleTimer(0, 1000, () -> log("tick"));
     * task.cancel(); // 停止
     * ```
     */
    public java.util.TimerTask scheduleTimer(long delayMillis, long periodMillis,
                                             ScriptAdapters.TimerFunction function) {
        return runWithErrorHandle(() -> {
            java.util.TimerTask task = ScriptAdapters.scheduleTimer(delayMillis, periodMillis, function);
            synchronized (timerTasks) {
                timerTasks.add(task);
            }
            return task;
        });
    }

    /**
     * 注册动态广播（替代脚本里不能写的匿名 BroadcastReceiver），插件停止时自动注销。
     *
     * 脚本用法：
     * ```
     * Object receiver = registerReceiver((ctx, intent) -> log(intent.getAction()),
     *         "android.intent.action.SCREEN_ON");
     * ```
     */
    public Object registerReceiver(ScriptAdapters.ReceiverFunction function, String... actions) {
        return runWithErrorHandle(() -> {
            Context context = ScriptAdapters.appContext();
            if (context == null) throw new IllegalStateException("拿不到宿主 Context，无法注册广播");
            BroadcastReceiver receiver = ScriptAdapters.registerReceiver(context, function, actions);
            synchronized (receivers) {
                receivers.add(receiver);
            }
            return receiver;
        });
    }

    /** 提前注销 [registerReceiver] 返回的广播。 */
    public void unregisterReceiver(Object receiver) {
        if (!(receiver instanceof BroadcastReceiver)) return;
        BroadcastReceiver broadcastReceiver = (BroadcastReceiver) receiver;
        synchronized (receivers) {
            receivers.remove(broadcastReceiver);
        }
        ScriptAdapters.unregisterReceiver(broadcastReceiver);
    }

    /**
     * 创建 RecyclerView 适配器（替代脚本里不能写的匿名 RecyclerView.Adapter）。
     *
     * 脚本用法：
     * ```
     * Object adapter = createRecyclerAdapter(
     *         () -> list.size(),
     *         parent -> newInstance("android.widget.TextView", getNowActivity()),
     *         (itemView, position) -> itemView.setText(list.get(position)));
     * recyclerView.setAdapter(adapter);
     * ```
     */
    public Object createRecyclerAdapter(java.util.function.IntSupplier itemCount,
                                        ScriptRecyclerAdapters.ItemViewFactory factory,
                                        ScriptRecyclerAdapters.ItemBinder binder) {
        return runWithErrorHandle(() -> {
            try {
                return ScriptRecyclerAdapters.createAdapter(itemCount, factory, binder);
            } catch (LinkageError e) {
                throw new IllegalStateException("宿主没有 androidx.recyclerview，无法创建 RecyclerView 适配器", e);
            }
        });
    }

    /** 创建 RecyclerView ItemDecoration（间距/装饰），[draw] 可传 null。 */
    public Object createRecyclerDecoration(ScriptRecyclerAdapters.ItemOffsetFunction offsets,
                                           ScriptRecyclerAdapters.ItemDrawFunction draw) {
        return runWithErrorHandle(() -> {
            try {
                return ScriptRecyclerAdapters.createDecoration(offsets, draw);
            } catch (LinkageError e) {
                throw new IllegalStateException("宿主没有 androidx.recyclerview，无法创建 ItemDecoration", e);
            }
        });
    }

    public void sleep(long millis) {
        runWithErrorHandle(() -> {
            try {
                Thread.sleep(millis);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
    }

    private void runWithErrorHandle(Runnable runnable) {
        try {
            runnable.run();
        } catch (Throwable e) {
            LogUtils.e("PluginMethod", e);
            throw e;
        }
    }

    private <T> T runWithErrorHandle(java.util.function.Supplier<T> supplier) {
        try {
            return supplier.get();
        } catch (Throwable e) {
            LogUtils.e("PluginMethod", e);
            throw e;
        }
    }

    public boolean uploadAvatar(String path) {
        return runWithErrorHandle(() -> ExtraTool.uploadAvatar(path));
    }

    public boolean uploadCover(String path) {
        return runWithErrorHandle(() -> ExtraTool.uploadCover(path));
    }

    public void changeMyName(String title) {
        runWithErrorHandle(() -> ExtraTool.changeMyName(title));
    }

    public boolean sendPacket(String cmd, String json) {
        return runWithErrorHandle(() -> ExtraTool.sendPacket(cmd, json));
    }

    public String fetchPacket(String cmd, String json) {
        return runWithErrorHandle(() -> ExtraTool.fetchPacket(cmd, json));
    }

    public boolean sendPacket(String cmd, JSONObject json) {
        return runWithErrorHandle(() -> ExtraTool.sendPacket(cmd, json));
    }

    public String fetchPacket(String cmd, JSONObject json) {
        return runWithErrorHandle(() -> ExtraTool.fetchPacket(cmd, json));
    }

    public void setGroupShortcutBar(String qun, String desc, String link, String name, String cover) {
        runWithErrorHandle(() -> ExtraTool.setGroupShortcutBar(name, desc, link, qun, cover));
    }

    public void setGroupLocation(String qun, String location) {
        runWithErrorHandle(() -> ExtraTool.setGroupLocation(qun, location));
    }

    public void sendMusic(String platform, String uin, String title, String desc, String detailUrl, String audio, String img, int mtype) {
        runWithErrorHandle(() -> ExtraTool.sendMusic(platform, uin, title, desc, detailUrl, audio, img, mtype));
    }

    public List<String> getAbnormalUserList(String qun) {
        return runWithErrorHandle(() -> ExtraTool.getAbnormalUserList(qun));
    }

    public String getUidFromUin(String uin) {
        return runWithErrorHandle(() -> FriendTool.getUidFromUin(uin));
    }

    public String getUinFromUid(String uid) {
        return runWithErrorHandle(() -> FriendTool.getUinFromUid(uid));
    }

    public boolean isValidUin(String uin) {
        return runWithErrorHandle(() -> FriendTool.isValidUin(uin));
    }

    public boolean isValidUid(String uid) {
        return runWithErrorHandle(() -> FriendTool.isValidUid(uid));
    }

    public boolean isValidQQ(String qq) {
        return runWithErrorHandle(() -> FriendTool.isValidUin(qq));
    }

    public Object callMethod(Object obj, String methodName, Object... args) {
        return runWithErrorHandle(() -> me.lengyu.qedge.utils.ReflectUtils.callMethod(obj, methodName, args));
    }

    public Object callStaticMethod(String className, String methodName, Object... args) {
        return runWithErrorHandle(() -> {
            try {
                Class<?> cls = Class.forName(className);
                return me.lengyu.qedge.utils.ReflectUtils.callStaticMethod(cls, methodName, args);
            } catch (ClassNotFoundException e) {
                throw new RuntimeException(e);
            }
        });
    }

    public Object getFieldValue(Object obj, String fieldName) {
        return runWithErrorHandle(() -> me.lengyu.qedge.utils.ReflectUtils.getFieldValue(obj, fieldName));
    }

    public void setFieldValue(Object obj, String fieldName, Object value) {
        runWithErrorHandle(() -> me.lengyu.qedge.utils.ReflectUtils.setFieldValue(obj, fieldName, value));
    }

    public Object newInstance(String className, Object... args) {
        return runWithErrorHandle(() -> {
            try {
                Class<?> cls = Class.forName(className);
                return me.lengyu.qedge.utils.ReflectUtils.newInstance(cls, args);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }

    public Object findClass(String className) {
        return runWithErrorHandle(() -> {
            try {
                return Class.forName(className);
            } catch (ClassNotFoundException e) {
                throw new RuntimeException(e);
            }
        });
    }

    public Object findMethod(Object obj, String methodName, int paramCount) {
        return runWithErrorHandle(() -> {
            Class<?> cls = obj instanceof Class ? (Class<?>) obj : obj.getClass();
            return me.lengyu.qedge.utils.ReflectUtils.findMethod(cls, methodName, paramCount);
        });
    }

    public Object findMethod(Object obj, String methodName, Class<?>... parameterTypes) {
        return runWithErrorHandle(() -> {
            Class<?> cls = obj instanceof Class ? (Class<?>) obj : obj.getClass();
            return me.lengyu.qedge.utils.ReflectUtils.findMethod(cls, methodName, parameterTypes);
        });
    }

    public Object findField(Object obj, String fieldName) {
        return runWithErrorHandle(() -> {
            Class<?> cls = obj instanceof Class ? (Class<?>) obj : obj.getClass();
            return me.lengyu.qedge.utils.ReflectUtils.findField(cls, fieldName);
        });
    }

    public void sendPrivateMsg(String uin, String msg) {
        runWithErrorHandle(() -> MsgTool.sendMsg(uin, msg, 1));
    }

    public void sendGroupMsg(String qun, String msg) {
        runWithErrorHandle(() -> MsgTool.sendMsg(qun, msg, 2));
    }

    public void sendPrivatePic(String uin, String path) {
        runWithErrorHandle(() -> MsgTool.sendPic(uin, path, 1));
    }

    public void sendGroupPic(String qun, String path) {
        runWithErrorHandle(() -> MsgTool.sendPic(qun, path, 2));
    }

    public void sendPrivatePtt(String uin, String path) {
        runWithErrorHandle(() -> MsgTool.sendPtt(uin, path, 1));
    }

    public void sendPrivateEmotion(String uin, String path) {
        runWithErrorHandle(() -> MsgTool.sendEmotion(uin, path, 1));
    }

    public void sendGroupEmotion(String qun, String path) {
        runWithErrorHandle(() -> MsgTool.sendEmotion(qun, path, 2));
    }

    public void sendGroupPtt(String qun, String path) {
        runWithErrorHandle(() -> MsgTool.sendPtt(qun, path, 2));
    }

    public void sendPrivateCard(String uin, String data) {
        runWithErrorHandle(() -> MsgTool.sendCard(uin, data, 1));
    }

    public void sendGroupCard(String qun, String data) {
        runWithErrorHandle(() -> MsgTool.sendCard(qun, data, 2));
    }

    public void sendPrivateVideo(String uin, String path) {
        runWithErrorHandle(() -> MsgTool.sendVideo(uin, path, 1));
    }

    public void sendGroupVideo(String qun, String path) {
        runWithErrorHandle(() -> MsgTool.sendVideo(qun, path, 2));
    }

    public void sendPrivateFile(String uin, String path) {
        runWithErrorHandle(() -> MsgTool.sendFile(uin, path, 1));
    }

    public void sendGroupFile(String qun, String path) {
        runWithErrorHandle(() -> MsgTool.sendFile(qun, path, 2));
    }

    public void recallPrivateMsg(String uin, long msgId) {
        runWithErrorHandle(() -> MsgTool.recallMsg(1, uin, msgId));
    }

    public void recallGroupMsg(String qun, long msgId) {
        runWithErrorHandle(() -> MsgTool.recallMsg(2, qun, msgId));
    }

    public void addLocalGrayTipMsg(String peerUin, String jsonStr, long busiId, int chatType) {
        runWithErrorHandle(() -> MsgTool.addLocalGrayTipMsg(MsgTool.makeContact(peerUin, chatType), jsonStr, busiId));
    }

    public void sendReplyMsg(String peerUin, long replyMsgId, String msg, int chatType) {
        runWithErrorHandle(() -> MsgTool.sendReplyMsg(peerUin, replyMsgId, msg, chatType));
    }

    public void sendPrivateReplyMsg(String uin, long replyMsgId, String msg) {
        runWithErrorHandle(() -> MsgTool.sendReplyMsg(uin, replyMsgId, msg, 1));
    }

    public void sendGroupReplyMsg(String qun, long replyMsgId, String msg) {
        runWithErrorHandle(() -> MsgTool.sendReplyMsg(qun, replyMsgId, msg, 2));
    }

    public boolean uploadTroopAvatar(String qun, String filepath) {
        return runWithErrorHandle(() -> ExtraTool.uploadTroopAvatar(qun, filepath));
    }

    public boolean uploadTroopCover(String qun, String filepath) {
        return runWithErrorHandle(() -> ExtraTool.uploadTroopCover(qun, filepath));
    }

    public void qqsendTroopMusic(String qun, String title, String desc, String detailUrl, String audio, String img) {
        runWithErrorHandle(() -> ExtraTool.qqsendTroopMusic(qun, title, desc, detailUrl, audio, img));
    }

    public void qqsendFriendMusic(String uin, String title, String desc, String detailUrl, String audio, String img) {
        runWithErrorHandle(() -> ExtraTool.qqsendFriendMusic(uin, title, desc, detailUrl, audio, img));
    }

    public void wysendTroopMusic(String qun, String title, String desc, String detailUrl, String audio, String img) {
        runWithErrorHandle(() -> ExtraTool.wysendTroopMusic(qun, title, desc, detailUrl, audio, img));
    }

    public void wysendFriendMusic(String uin, String title, String desc, String detailUrl, String audio, String img) {
        runWithErrorHandle(() -> ExtraTool.wysendFriendMusic(uin, title, desc, detailUrl, audio, img));
    }

    public void kgsendTroopMusic(String qun, String title, String desc, String detailUrl, String audio, String img) {
        runWithErrorHandle(() -> ExtraTool.kgsendTroopMusic(qun, title, desc, detailUrl, audio, img));
    }

    public void kgsendFriendMusic(String uin, String title, String desc, String detailUrl, String audio, String img) {
        runWithErrorHandle(() -> ExtraTool.kgsendFriendMusic(uin, title, desc, detailUrl, audio, img));
    }

    public void kwsendTroopMusic(String qun, String title, String desc, String detailUrl, String audio, String img) {
        runWithErrorHandle(() -> ExtraTool.kwsendTroopMusic(qun, title, desc, detailUrl, audio, img));
    }

    public void kwsendFriendMusic(String uin, String title, String desc, String detailUrl, String audio, String img) {
        runWithErrorHandle(() -> ExtraTool.kwsendFriendMusic(uin, title, desc, detailUrl, audio, img));
    }

    public void bdsendTroopMusic(String qun, String title, String desc, String detailUrl, String audio, String img) {
        runWithErrorHandle(() -> ExtraTool.bdsendTroopMusic(qun, title, desc, detailUrl, audio, img));
    }

    public void bdsendFriendMusic(String uin, String title, String desc, String detailUrl, String audio, String img) {
        runWithErrorHandle(() -> ExtraTool.bdsendFriendMusic(uin, title, desc, detailUrl, audio, img));
    }

    public void mgsendTroopMusic(String qun, String title, String desc, String detailUrl, String audio, String img) {
        runWithErrorHandle(() -> ExtraTool.mgsendTroopMusic(qun, title, desc, detailUrl, audio, img));
    }

    public void mgsendFriendMusic(String uin, String title, String desc, String detailUrl, String audio, String img) {
        runWithErrorHandle(() -> ExtraTool.mgsendFriendMusic(uin, title, desc, detailUrl, audio, img));
    }

    /**
     * 回调形参必须是 Kotlin Function1（接口类型），解释器才会把脚本 lambda 代理成 Function1；
     * 声明成 Object 时 LambdaHandle 不会被转换，运行时会 ClassCastException。
     */
    public Object hookAfter(Object member,
                            kotlin.jvm.functions.Function1<? super de.robv.android.xposed.XC_MethodHook.MethodHookParam, kotlin.Unit> callback) {
        return runWithErrorHandle(() -> {
            if (member instanceof java.lang.reflect.Member) {
                return trackHook(me.lengyu.qedge.utils.hook.HookExtensionsKt.hookAfter(
                        (java.lang.reflect.Member) member,
                        null,
                        callback
                ));
            }
            return null;
        });
    }

    public Object hookBefore(Object member,
                             kotlin.jvm.functions.Function1<? super de.robv.android.xposed.XC_MethodHook.MethodHookParam, kotlin.Unit> callback) {
        return runWithErrorHandle(() -> {
            if (member instanceof java.lang.reflect.Member) {
                return trackHook(me.lengyu.qedge.utils.hook.HookExtensionsKt.hookBefore(
                        (java.lang.reflect.Member) member,
                        null,
                        callback
                ));
            }
            return null;
        });
    }

    /** 脚本注册的 hook：脚本卸载后必须撤销，否则残留回调会打进已经销毁的解释器会话 */
    private final List<de.robv.android.xposed.XC_MethodHook.Unhook> hooks = new ArrayList<>();

    /** 脚本创建的定时任务：插件停止时统一取消，避免回调打进已销毁的会话 */
    private final List<java.util.TimerTask> timerTasks = new ArrayList<>();

    /** 脚本注册的动态广播：插件停止时统一注销 */
    private final List<BroadcastReceiver> receivers = new ArrayList<>();

    private Object trackHook(Object result) {
        if (result instanceof de.robv.android.xposed.XC_MethodHook.Unhook) {
            synchronized (hooks) {
                hooks.add((de.robv.android.xposed.XC_MethodHook.Unhook) result);
            }
        }
        return result;
    }

    /** 由 PluginCompiler 在停止插件时调用：撤销脚本注册的所有 hook、定时任务与广播 */
    public void releaseHooks() {
        List<de.robv.android.xposed.XC_MethodHook.Unhook> snapshot;
        synchronized (hooks) {
            snapshot = new ArrayList<>(hooks);
            hooks.clear();
        }
        for (de.robv.android.xposed.XC_MethodHook.Unhook unhook : snapshot) {
            try {
                unhook.unhook();
            } catch (Throwable e) {
                LogUtils.e("PluginMethod", e);
            }
        }
        List<java.util.TimerTask> tasks;
        synchronized (timerTasks) {
            tasks = new ArrayList<>(timerTasks);
            timerTasks.clear();
        }
        for (java.util.TimerTask task : tasks) {
            try {
                task.cancel();
            } catch (Throwable e) {
                LogUtils.e("PluginMethod", e);
            }
        }
        List<BroadcastReceiver> registered;
        synchronized (receivers) {
            registered = new ArrayList<>(receivers);
            receivers.clear();
        }
        for (BroadcastReceiver receiver : registered) {
            ScriptAdapters.unregisterReceiver(receiver);
        }
    }

    public boolean deleteFile(String path) {
        return runWithErrorHandle(() -> {
            File file = new File(path);
            return file.delete();
        });
    }

    public boolean existsFile(String path) {
        return runWithErrorHandle(() -> new File(path).exists());
    }

    public boolean mkdirs(String path) {
        return runWithErrorHandle(() -> new File(path).mkdirs());
    }

    public String getFileName(String path) {
        return runWithErrorHandle(() -> new File(path).getName());
    }

    public long getFileSize(String path) {
        return runWithErrorHandle(() -> new File(path).length());
    }

    public long getFileLastModified(String path) {
        return runWithErrorHandle(() -> new File(path).lastModified());
    }

    public String getParentPath(String path) {
        return runWithErrorHandle(() -> {
            File file = new File(path);
            File parent = file.getParentFile();
            return parent != null ? parent.getAbsolutePath() : null;
        });
    }

    public List<String> listFiles(String dirPath) {
        return runWithErrorHandle(() -> {
            File dir = new File(dirPath);
            String[] files = dir.list();
            return files != null ? java.util.Arrays.asList(files) : new ArrayList<>();
        });
    }

    public String readFile(String path) {
        return runWithErrorHandle(() -> {
            File file = new File(path);
            try {
                java.io.BufferedReader reader = new java.io.BufferedReader(new java.io.FileReader(file));
                try {
                    StringBuilder sb = new StringBuilder();
                    String line;
                    while ((line = reader.readLine()) != null) {
                        sb.append(line).append("\n");
                    }
                    return sb.toString();
                } finally {
                    reader.close();
                }
            } catch (java.io.IOException e) {
                throw new RuntimeException(e);
            }
        });
    }

    public void writeFile(String path, String content) {
        runWithErrorHandle(() -> {
            File file = new File(path);
            try {
                java.io.BufferedWriter writer = new java.io.BufferedWriter(new java.io.FileWriter(file));
                try {
                    writer.write(content);
                } finally {
                    writer.close();
                }
            } catch (java.io.IOException e) {
                throw new RuntimeException(e);
            }
        });
    }

    public void appendFile(String path, String content) {
        runWithErrorHandle(() -> {
            File file = new File(path);
            try {
                java.io.BufferedWriter writer = new java.io.BufferedWriter(new java.io.FileWriter(file, true));
                try {
                    writer.write(content);
                } finally {
                    writer.close();
                }
            } catch (java.io.IOException e) {
                throw new RuntimeException(e);
            }
        });
    }

    public String urlEncode(String str) {
        return runWithErrorHandle(() -> {
            try {
                return java.net.URLEncoder.encode(str, "UTF-8");
            } catch (java.io.UnsupportedEncodingException e) {
                throw new RuntimeException(e);
            }
        });
    }

    public String urlDecode(String str) {
        return runWithErrorHandle(() -> {
            try {
                return java.net.URLDecoder.decode(str, "UTF-8");
            } catch (java.io.UnsupportedEncodingException e) {
                throw new RuntimeException(e);
            }
        });
    }

    public String base64Encode(String str) {
        return runWithErrorHandle(() -> android.util.Base64.encodeToString(str.getBytes(), android.util.Base64.DEFAULT));
    }

    public String base64Decode(String str) {
        return runWithErrorHandle(() -> new String(android.util.Base64.decode(str, android.util.Base64.DEFAULT)));
    }

    public JSONObject pbDecode(byte[] data) {
        try {
            ProtoData protoData = new ProtoData();
            protoData.fromBytes(data);
            return protoData.toJSON();
        } catch (Exception e) {
            LogUtils.e("PluginMethod", e);
            throw new RuntimeException(e);
        }
    }

    public byte[] pbEncode(JSONObject json) {
        try {
            ProtoData protoData = new ProtoData();
            protoData.fromJSON(json);
            return protoData.toBytes();
        } catch (Exception e) {
            LogUtils.e("PluginMethod", e);
            throw new RuntimeException(e);
        }
    }

    public String pbToHex(byte[] data) {
        return runWithErrorHandle(() -> {
            StringBuilder sb = new StringBuilder();
            for (byte b : data) {
                sb.append(String.format("%02X", b & 0xFF));
            }
            return sb.toString();
        });
    }

    public byte[] pbFromHex(String hex) {
        return runWithErrorHandle(() -> {
            int len = hex.length();
            byte[] data = new byte[len / 2];
            for (int i = 0; i < len; i += 2) {
                data[i / 2] = (byte) ((Character.digit(hex.charAt(i), 16) << 4)
                        + Character.digit(hex.charAt(i + 1), 16));
            }
            return data;
        });
    }

    public String generateRandomString(int length) {
        return runWithErrorHandle(() -> {
            String chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";
            java.util.Random random = new java.util.Random();
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < length; i++) {
                sb.append(chars.charAt(random.nextInt(chars.length())));
            }
            return sb.toString();
        });
    }

    public int generateRandomInt(int min, int max) {
        return runWithErrorHandle(() -> {
            java.util.Random random = new java.util.Random();
            return random.nextInt(max - min + 1) + min;
        });
    }

    public String toJson(Object obj) {
        return runWithErrorHandle(() -> {
            if (obj instanceof JSONObject) {
                return obj.toString();
            }
            if (obj instanceof Map) {
                return new JSONObject((Map) obj).toString();
            }
            return obj != null ? obj.toString() : "null";
        });
    }

    public JSONObject parseJson(String jsonStr) {
        return runWithErrorHandle(() -> {
            try {
                return new JSONObject(jsonStr);
            } catch (JSONException e) {
                throw new RuntimeException(e);
            }
        });
    }

    public JSONArray parseJsonArray(String jsonStr) {
        return runWithErrorHandle(() -> {
            try {
                return new JSONArray(jsonStr);
            } catch (JSONException e) {
                throw new RuntimeException(e);
            }
        });
    }

    public boolean isMainThread() {
        return runWithErrorHandle(() -> android.os.Looper.getMainLooper() == android.os.Looper.myLooper());
    }

    public void runOnBackgroundThread(Runnable runnable) {
        runWithErrorHandle(() -> new Thread(runnable).start());
    }

    public String getPluginName() {
        return compiler.info.getName();
    }

    public boolean isPluginEnabled() {
        return runWithErrorHandle(() -> compiler.info.isRunning());
    }

    public void setPluginEnabled(boolean enabled) {
        runWithErrorHandle(() -> compiler.info.setRunning(enabled));
    }

    public long getCurrentTimeSeconds() {
        return System.currentTimeMillis() / 1000;
    }

    public String formatTime(long timestamp, String format) {
        return runWithErrorHandle(() -> {
            java.text.SimpleDateFormat sdf = new java.text.SimpleDateFormat(format);
            return sdf.format(new java.util.Date(timestamp));
        });
    }

    public String readprop(String file, String name) {
        return runWithErrorHandle(() -> {
            String text = readFile(file);
            java.util.Properties props = new java.util.Properties();
            try {
                props.load(new java.io.StringReader(text));
            } catch (java.io.IOException e) {
                throw new RuntimeException(e);
            }
            return props.getProperty(name);
        });
    }

    public void addFriend(String targetUin, String msg, String remark) {
        runWithErrorHandle(() -> ExtraTool.addFriend(targetUin, msg, remark));
    }

    /**
     * 获取「推荐好友 / 名片分享」卡片 JSON（OidbSvcTrpcTcp.0x11ca_0）。
     *
     * @param uin 目标 QQ
     * @return 卡片 JSON 字符串（如 {"app":"com.tencent.contact.lua",...}），失败返回 null
     */
    public String shareFriend(String uin) {
        return runWithErrorHandle(() -> ExtraTool.shareFriend(uin));
    }

    public void uploadAvatar(String url, boolean isStatic) {
        runWithErrorHandle(() -> ExtraTool.uploadAvatar(url, isStatic));
    }

    public List<BlackUser> getGroupBlackList(String qun) {
        return runWithErrorHandle(() -> ExtraTool.getGroupBlackList(qun));
    }

    public List<JointGroup> getJointGroupList(String uin) {
        return runWithErrorHandle(() -> ExtraTool.getJointGroupList(uin));
    }

    public void sendBubbleVideo(String targetUin, String videoPath, int chatType) {
        if(HostInfo.INSTANCE.isQQ()){
        runWithErrorHandle(() -> MsgTool.sendBubbleVideo(targetUin, videoPath, chatType));
        } else {
            Toasts.toast("不支持TIM，无法发送泡泡消息");
        }
    }

    public String uploadImage(String imagePath) {
        File file = new File(imagePath);
        if(!file.exists()){
            Toasts.toast("上传失败，图片不存在：" + imagePath);
            return "";
        }
        return runWithErrorHandle(() -> ExtraTool.uploadImage(imagePath));
    }

    public void sendMiniApp(String packageName, String appid, String token,
                                   String arkAppId, String miniAppPath,
                                   String uin, String appName, String desc,
                                   String detailUrl, String img, int mtype,
                                   JSONObject arkJson) {
        runWithErrorHandle(() -> ExtraTool.sendMiniApp(packageName, appid, token,
                arkAppId, miniAppPath,
                uin, appName, desc,
                detailUrl, img, mtype,
                arkJson));
    }

    public void extractAudio(String videoPath, String audioPath) {
        runWithErrorHandle(() -> ExtraTool.extractAudio(HostInfo.getHostContext(), videoPath, audioPath));
    }

    public String getPinyin(String text, int type) {
        return runWithErrorHandle(() -> ExtraTool.getPinyin(text, type));
    }

    public String getImageType(String filePath) {
        return runWithErrorHandle(() -> ExtraTool.getImageType(filePath));
    }

    public Card getCard(String qun, String uin) {
        return runWithErrorHandle(() -> ExtraTool.getCard(qun, uin));
    }

    public Card getCard(String uin) {
        return runWithErrorHandle(() -> ExtraTool.getCard(uin));
    }
}