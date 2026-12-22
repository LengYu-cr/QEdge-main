package me.lengyu.qedge.plugin.api;

import com.tencent.mobileqq.data.troop.TroopInfo;

import me.lengyu.qedge.plugin.bean.BlackUser;
import me.lengyu.qedge.plugin.bean.ForbidInfo;
import me.lengyu.qedge.plugin.bean.FriendInfo;
import me.lengyu.qedge.plugin.bean.GroupInfo;
import me.lengyu.qedge.plugin.bean.JointGroup;
import me.lengyu.qedge.plugin.bean.MemberInfo;
import me.lengyu.qedge.plugin.bean.MsgData;
import me.lengyu.qedge.utils.HostInfo;
import me.lengyu.qedge.utils.HttpUtils;
import me.lengyu.qedge.utils.LogUtils;
import me.lengyu.qedge.utils.qq.MsgTool;
import me.lengyu.qedge.utils.qq.QQCurrentEnv;
import me.lengyu.qedge.utils.qq.TroopTool;
import me.lengyu.qedge.utils.ZipUtil;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.lang.reflect.Method;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * @Author 冷雨
 * @Description Function Calling 工具层（属于冷雨AI，PluginMethod 才是插件侧）：
 *   把 PluginMethod 的能力 + AI 自带的联网搜索 / QEdge 文件工具包装成 OpenAI function schema，
 *   提供统一调用入口。
 *
 * 使用方式：
 *   FunctionCalling fc = new FunctionCalling(pluginCompiler.getApi());
 *   fc.setCurrentMessage(msgData);        // 收到消息时登记上下文（工具执行线程内需要）
 *   String json = fc.toolsJson();          // 丢给 AI 的 tools 字段
 *   String result = fc.call(name, args);   // AI 返回的 tool_call 交给它执行
 */
public class FunctionCalling {

    public static final String VERSION = "1.0";

    /** 记忆类工具使用的配置文件名 */
    public static final String MEMORY_CONFIG = "ai_memory";

    /** 允许外部（宿主）接管"是否管理员"的判定，比如接入全局代管列表 */
    public interface AdminChecker {
        boolean isAdmin(MsgData msg);
    }

    /** 生图提交器：由冷雨AI 注入，负责异步生成并在出图后回调审核，不阻塞对话线程 */
    public interface ImageSubmitter {
        Object submit(String prompt, String ratio);
    }

    private static final ThreadLocal<MsgData> CURRENT_MESSAGE = new ThreadLocal<>();

    /** 正向 MCP：外部应用直连模块时按主人身份执行，不依赖 QQ 消息上下文 */
    private static final ThreadLocal<Boolean> EXTERNAL_MASTER = new ThreadLocal<>();

    private static final Map<String, JSONObject> DEFINITIONS = new LinkedHashMap<>();

    /** 不依赖当前消息上下文的工具 */
    private static final Set<String> NO_CONTEXT = new LinkedHashSet<>();

    /** 仅限主人/群主/管理员调用的工具 */
    private static final Set<String> ADMIN_ONLY = new LinkedHashSet<>();

    private final PluginMethod api;
    private volatile AdminChecker adminChecker;
    private volatile java.util.function.Supplier<String> defaultTtsVoice;
    private volatile ImageSubmitter imageSubmitter;

    public FunctionCalling(PluginMethod api) {
        this.api = api;
    }

    public PluginMethod getApi() {
        return api;
    }

    public void setAdminChecker(AdminChecker checker) {
        this.adminChecker = checker;
    }

    public void setImageSubmitter(ImageSubmitter submitter) {
        this.imageSubmitter = submitter;
    }

    /** 面板里选中的音色，text_to_speech 不传 voice 时用它 */
    public void setDefaultTtsVoice(java.util.function.Supplier<String> supplier) {
        this.defaultTtsVoice = supplier;
    }

    // ---------------------------------------------------------------- 上下文

    public static void setCurrentMessage(MsgData msg) {
        if (msg == null) {
            CURRENT_MESSAGE.remove();
        } else {
            CURRENT_MESSAGE.set(msg);
        }
    }

    public static MsgData getCurrentMessage() {
        return CURRENT_MESSAGE.get();
    }

    public static void clearCurrentMessage() {
        CURRENT_MESSAGE.remove();
    }

    /** 标记当前线程是外部 MCP 调用：按主人身份放行，缺省消息上下文也不拦 */
    public static void setExternalMaster(boolean external) {
        if (external) {
            EXTERNAL_MASTER.set(Boolean.TRUE);
        } else {
            EXTERNAL_MASTER.remove();
        }
    }

    public static boolean isExternalMaster() {
        return Boolean.TRUE.equals(EXTERNAL_MASTER.get());
    }

    // ---------------------------------------------------------------- 工具表

    public List<JSONObject> tools() {
        return new ArrayList<>(DEFINITIONS.values());
    }

    public String toolsJson() {
        JSONArray array = new JSONArray();
        for (JSONObject object : DEFINITIONS.values()) {
            array.put(object);
        }
        return array.toString();
    }

    public List<String> toolNames() {
        return new ArrayList<>(DEFINITIONS.keySet());
    }

    public boolean hasTool(String name) {
        return name != null && DEFINITIONS.containsKey(name);
    }

    // ---------------------------------------------------------------- 调用入口

    public String call(String name) {
        return call(name, new JSONObject());
    }

    public String call(String name, String jsonArgs) {
        JSONObject args = new JSONObject();
        if (jsonArgs != null && !jsonArgs.trim().isEmpty()) {
            try {
                args = new JSONObject(jsonArgs);
            } catch (JSONException e) {
                return error("参数不是合法 JSON: " + e.getMessage());
            }
        }
        return call(name, args);
    }

    public String call(String name, JSONObject args) {
        JSONObject out = new JSONObject();
        try {
            if (!hasTool(name)) {
                return error("未知工具: " + name);
            }
            JSONObject safeArgs = args != null ? args : new JSONObject();
            checkPermission(name, safeArgs);
            Object result = dispatch(name, safeArgs);
            put(out, "ok", true);
            put(out, "tool", name);
            put(out, "result", result == null ? JSONObject.NULL : result);
        } catch (Throwable e) {
            LogUtils.e("FunctionCalling", "call " + name + " failed: " + e);
            return error(e.getMessage() != null ? e.getMessage() : e.toString());
        }
        return out.toString();
    }

    private static String error(String message) {
        return fail(message).toString();
    }

    private void checkPermission(String name, JSONObject args) {
        // 外部 MCP 直连模块属于主人授权，跳过消息上下文与管理员校验
        if (isExternalMaster()) {
            return;
        }
        MsgData msg = CURRENT_MESSAGE.get();
        if (!NO_CONTEXT.contains(name) && msg == null) {
            throw new IllegalStateException("缺少消息上下文：请先通过 FunctionCalling.setCurrentMessage(MsgData) 登记当前消息");
        }
        if (!ADMIN_ONLY.contains(name)) {
            return;
        }
        if (msg == null) {
            throw new IllegalStateException("缺少消息上下文，无法校验管理权限");
        }
        if (isSelf(msg)) {
            return;
        }
        AdminChecker checker = adminChecker;
        if (checker != null && checker.isAdmin(msg)) {
            return;
        }
        String group = groupArg(args);
        if (group.isEmpty() && msg.type == 2) {
            group = msg.peerUin;
        }
        if (!group.isEmpty() && isGroupAdminOrOwner(group, msg.userUin)) {
            return;
        }
        throw new SecurityException("权限不足：该操作仅限主人 / 群主 / 群管理员");
    }

    private boolean isSelf(MsgData msg) {
        if (msg == null) {
            return false;
        }
        if (msg.sendType == 1) {
            return true;
        }
        String myUin = safeCurrentUin();
        return !myUin.isEmpty() && myUin.equals(msg.userUin);
    }

    private String safeCurrentUin() {
        try {
            String uin = api.getCurrentUin();
            return uin != null ? uin : "";
        } catch (Throwable e) {
            return "";
        }
    }

    private boolean isGroupAdminOrOwner(String group, String uin) {
        if (group == null || group.isEmpty() || uin == null || uin.isEmpty()) {
            return false;
        }
        try {
            TroopInfo info = TroopTool.INSTANCE.getGroupInfo(group);
            if (info == null) {
                return false;
            }
            return info.isTroopOwner(uin) || info.isTroopAdmin(uin);
        } catch (Throwable e) {
            LogUtils.e("FunctionCalling", "isGroupAdminOrOwner failed: " + e.getMessage());
            return false;
        }
    }

    private static String groupArg(JSONObject args) {
        String group = str(args, "group", "");
        if (group.isEmpty()) {
            group = str(args, "qun", "");
        }
        return group;
    }

    /** 发送目标：显式传了就用；没传且当前会话类型匹配时回落到当前会话 */
    private String targetOrCurrent(JSONObject args, String key, int chatType) {
        String target = str(args, key, "").trim();
        if (!target.isEmpty()) {
            return target;
        }
        MsgData msg = CURRENT_MESSAGE.get();
        if (msg == null) {
            throw new IllegalArgumentException("缺少参数 " + key + "，且当前没有会话可回落");
        }
        if (msg.type != chatType) {
            throw new IllegalArgumentException("当前不是" + (chatType == 2 ? "群聊" : "私聊")
                    + "，请显式传 " + key);
        }
        return msg.peerUin;
    }

    // ---------------------------------------------------------------- 分发

    private Object dispatch(String name, JSONObject a) throws Exception {
        switch (name) {
            // ------------------------------ 发送消息（省略 uin/group 时发到当前会话）
            case "send_private_msg": {
                String uin = targetOrCurrent(a, "uin", 1);
                api.sendPrivateMsg(uin, str(a, "text"));
                return sent(uin, 1);
            }
            case "send_group_msg": {
                String group = targetOrCurrent(a, "group", 2);
                api.sendGroupMsg(group, str(a, "text"));
                return sent(group, 2);
            }
            case "send_group_at": {
                String group = targetOrCurrent(a, "group", 2);
                api.sendMsg(group, "[atUin=" + str(a, "uin") + "]" + str(a, "text"), 2);
                return sent(group, 2);
            }
            case "send_private_image": {
                String uin = targetOrCurrent(a, "uin", 1);
                api.sendPrivatePic(uin, str(a, "path"));
                return sent(uin, 1);
            }
            case "send_group_image": {
                String group = targetOrCurrent(a, "group", 2);
                api.sendGroupPic(group, str(a, "path"));
                return sent(group, 2);
            }
            case "send_private_voice": {
                String uin = targetOrCurrent(a, "uin", 1);
                api.sendPrivatePtt(uin, str(a, "path"));
                return sent(uin, 1);
            }
            case "send_group_voice": {
                String group = targetOrCurrent(a, "group", 2);
                api.sendGroupPtt(group, str(a, "path"));
                return sent(group, 2);
            }
            case "send_private_video": {
                String uin = targetOrCurrent(a, "uin", 1);
                api.sendPrivateVideo(uin, str(a, "path"));
                return sent(uin, 1);
            }
            case "send_group_video": {
                String group = targetOrCurrent(a, "group", 2);
                api.sendGroupVideo(group, str(a, "path"));
                return sent(group, 2);
            }
            case "send_private_file": {
                String uin = targetOrCurrent(a, "uin", 1);
                api.sendPrivateFile(uin, str(a, "path"));
                return sent(uin, 1);
            }
            case "send_group_file": {
                String group = targetOrCurrent(a, "group", 2);
                api.sendGroupFile(group, str(a, "path"));
                return sent(group, 2);
            }
            case "send_private_card": {
                String uin = targetOrCurrent(a, "uin", 1);
                api.sendPrivateCard(uin, str(a, "card"));
                return sent(uin, 1);
            }
            case "send_group_card": {
                String group = targetOrCurrent(a, "group", 2);
                api.sendGroupCard(group, str(a, "card"));
                return sent(group, 2);
            }
            case "send_private_reply": {
                String uin = targetOrCurrent(a, "uin", 1);
                api.sendPrivateReplyMsg(uin, longArg(a, "msg_id", 0L), str(a, "text"));
                return sent(uin, 1);
            }
            case "send_group_reply": {
                String group = targetOrCurrent(a, "group", 2);
                api.sendGroupReplyMsg(group, longArg(a, "msg_id", 0L), str(a, "text"));
                return sent(group, 2);
            }
            case "recall_private_msg":
                api.recallPrivateMsg(str(a, "uin"), longArg(a, "msg_id", 0L));
                return sent(str(a, "uin"), 1);
            case "recall_group_msg":
                api.recallGroupMsg(str(a, "group"), longArg(a, "msg_id", 0L));
                return sent(str(a, "group"), 2);
            case "poke": {
                int chatType = intArg(a, "chat_type", 2);
                String target = targetOrCurrent(a, "target", chatType);
                // 戳一戳统一走 ExtraTool 的 Oidb 包，PaiYiPaiHandler 那条路已经失效
                api.sendPai(str(a, "uin"), target, chatType);
                return sent(target, chatType);
            }
            case "send_music": {
                int chatType = intArg(a, "chat_type", 2);
                String target = targetOrCurrent(a, "target", chatType);
                api.sendMusic(str(a, "platform", "qq"), target, str(a, "title"), str(a, "desc", ""),
                        str(a, "detail_url", ""), str(a, "audio", ""), str(a, "img", ""), chatType);
                return sent(target, chatType);
            }
            case "send_bubble_video": {
                int chatType = intArg(a, "chat_type", 1);
                String target = targetOrCurrent(a, "target", chatType);
                api.sendBubbleVideo(target, str(a, "path"), chatType);
                return sent(target, chatType);
            }
            case "send_share_card": {
                String group = targetOrCurrent(a, "group", 2);
                api.sendShareCard(group, str(a, "title"), str(a, "desc", ""), str(a, "prompt", ""),
                        str(a, "link", ""), str(a, "cover", ""));
                return done("group", group);
            }

            // ------------------------------ 表情包
            case "save_emo":
                return saveEmo(a);
            case "del_emo":
                return deleteEmo(a);
            case "list_emo":
                return listEmo(a);
            case "send_emo":
                return sendEmo(a);

            // ------------------------------ 群管理
            case "shut_up_all":
                api.shutUpAll(str(a, "group"), boolArg(a, "enable", true));
                return done("group", str(a, "group"));
            case "shut_up_member":
                api.shutUp(str(a, "group"), str(a, "uin"), longArg(a, "seconds", 60L));
                return done("group", str(a, "group"));
            case "set_group_admin":
                api.setGroupAdmin(str(a, "group"), str(a, "uin"), boolArg(a, "enable", true));
                return done("group", str(a, "group"));
            case "kick_member":
                api.kickGroup(str(a, "group"), str(a, "uin"), boolArg(a, "block", false));
                return done("group", str(a, "group"));
            case "set_member_title":
                api.setMemberTitle(str(a, "group"), str(a, "uin"), str(a, "title"));
                return done("group", str(a, "group"));
            case "change_group_name":
                api.changeGroupName(str(a, "group"), str(a, "name"));
                return done("group", str(a, "group"));
            case "clock_in":
                api.clockIn(str(a, "group"));
                return done("group", str(a, "group"));
            case "set_group_shortcut_bar":
                api.setGroupShortcutBar(str(a, "group"), str(a, "desc", ""), str(a, "link", ""),
                        str(a, "name"), str(a, "cover", ""));
                return done("group", str(a, "group"));
            case "set_group_location":
                api.setGroupLocation(str(a, "group"), str(a, "location"));
                return done("group", str(a, "group"));

            // ------------------------------ 资料 / 账号
            case "change_my_name":
                api.changeMyName(str(a, "name"));
                return done("name", str(a, "name"));
            case "upload_avatar": {
                boolean success = api.uploadAvatar(requirePath(a, "path"));
                return done("success", success);
            }
            case "upload_avatar_url":
                api.uploadAvatar(str(a, "url"), boolArg(a, "is_static", false));
                return done("url", str(a, "url"));
            case "upload_cover": {
                boolean success = api.uploadCover(requirePath(a, "path"));
                return done("success", success);
            }
            case "upload_troop_avatar": {
                boolean success = api.uploadTroopAvatar(str(a, "group"), requirePath(a, "path"));
                return done("success", success);
            }
            case "upload_troop_cover": {
                boolean success = api.uploadTroopCover(str(a, "group"), requirePath(a, "path"));
                return done("success", success);
            }
            case "upload_image": {
                String url = api.uploadImage(requirePath(a, "path"));
                return done("url", url != null ? url : "");
            }
            case "add_friend":
                api.addFriend(str(a, "uin"), str(a, "msg", ""), str(a, "remark", ""));
                return done("uin", str(a, "uin"));
            case "send_zan":
                api.sendZan(str(a, "uin"), intArg(a, "num", 1));
                return done("uin", str(a, "uin"));

            // ------------------------------ 查询
            case "get_bot_info": {
                JSONObject out = new JSONObject();
                put(out, "uin", safeCurrentUin());
                put(out, "name", safeString(api::getCurrentName));
                put(out, "uid", safeString(api::getCurrentUid));
                put(out, "pluginId", safeString(api::getPluginId));
                put(out, "pluginName", safeString(api::getPluginName));
                put(out, "pluginPath", safeString(api::getPluginPath));
                put(out, "version", VERSION);
                return out;
            }
            case "get_current_message": {
                MsgData msg = CURRENT_MESSAGE.get();
                JSONObject out = new JSONObject();
                put(out, "present", msg != null);
                if (msg != null) {
                    put(out, "message", messageJson(msg));
                }
                return out;
            }
            case "get_friend_list": {
                List<FriendInfo> list = api.getAllFriend();
                JSONArray array = new JSONArray();
                if (list != null) {
                    for (FriendInfo friend : list) {
                        array.put(friendJson(friend));
                    }
                }
                return done("friends", array);
            }
            case "is_friend":
                return done("uin", str(a, "uin"), "isFriend", api.isFriend(str(a, "uin")));
            case "get_group_list": {
                List<GroupInfo> list = api.getGroupList();
                JSONArray array = new JSONArray();
                if (list != null) {
                    for (GroupInfo group : list) {
                        array.put(groupJson(group));
                    }
                }
                return done("groups", array);
            }
            case "get_group_info":
                return groupInfoJson(str(a, "group"));
            case "get_group_member_list": {
                List<MemberInfo> list = api.getGroupMemberList(str(a, "group"));
                JSONArray array = new JSONArray();
                if (list != null) {
                    for (MemberInfo member : list) {
                        array.put(memberJson(member));
                    }
                }
                return done("group", str(a, "group"), "members", array);
            }
            case "get_group_member_info": {
                String group = str(a, "group");
                String uin = str(a, "uin");
                MemberInfo member = TroopTool.INSTANCE.getMemberInfo(group, uin);
                return done("group", group, "member", member != null ? memberJson(member) : JSONObject.NULL);
            }
            case "search_group_member":
                return searchGroupMember(a);
            case "get_group_admin_list": {
                String group = str(a, "group");
                JSONArray array = new JSONArray();
                List<MemberInfo> list = api.getGroupMemberList(group);
                if (list != null) {
                    for (MemberInfo member : list) {
                        if (troopFlag(group, "isTroopOwner", member.uin)
                                || troopFlag(group, "isTroopAdmin", member.uin)) {
                            array.put(memberJson(member));
                        }
                    }
                }
                return done("group", group, "admins", array);
            }
            case "is_group_admin": {
                String group = str(a, "group");
                String uin = str(a, "uin", "");
                if (uin.isEmpty()) {
                    MsgData msg = CURRENT_MESSAGE.get();
                    uin = msg != null ? msg.userUin : "";
                }
                JSONObject out = done("group", group);
                put(out, "uin", uin);
                put(out, "isOwner", troopFlag(group, "isTroopOwner", uin));
                put(out, "isAdmin", troopFlag(group, "isTroopAdmin", uin));
                return out;
            }
            case "get_forbid_list": {
                List<ForbidInfo> list = api.getForbidInfo(str(a, "group"));
                JSONArray array = new JSONArray();
                if (list != null) {
                    for (ForbidInfo info : list) {
                        array.put(forbidJson(info));
                    }
                }
                return done("group", str(a, "group"), "forbidden", array);
            }
            case "get_group_blacklist": {
                List<BlackUser> list = api.getGroupBlackList(str(a, "group"));
                JSONArray array = new JSONArray();
                if (list != null) {
                    for (BlackUser user : list) {
                        array.put(blackJson(user));
                    }
                }
                return done("group", str(a, "group"), "blacklist", array);
            }
            case "get_joint_group_list": {
                List<JointGroup> list = api.getJointGroupList(str(a, "uin"));
                JSONArray array = new JSONArray();
                if (list != null) {
                    for (JointGroup group : list) {
                        array.put(jointJson(group));
                    }
                }
                return done("uin", str(a, "uin"), "groups", array);
            }
            case "get_abnormal_user_list": {
                List<String> list = api.getAbnormalUserList(str(a, "group"));
                JSONArray array = new JSONArray();
                if (list != null) {
                    for (String uin : list) {
                        array.put(uin);
                    }
                }
                return done("group", str(a, "group"), "uins", array);
            }
            case "get_uid_from_uin":
                return done("uin", str(a, "uin"), "uid", safeStr(api.getUidFromUin(str(a, "uin"))));
            case "get_uin_from_uid":
                return done("uid", str(a, "uid"), "uin", safeStr(api.getUinFromUid(str(a, "uid"))));
            case "is_valid_uin":
                return done("uin", str(a, "uin"), "valid", api.isValidUin(str(a, "uin")));
            case "is_valid_uid":
                return done("uid", str(a, "uid"), "valid", api.isValidUid(str(a, "uid")));

            // ------------------------------ 记忆 / 配置
            case "memory_set":
                api.putString(MEMORY_CONFIG, str(a, "key"), str(a, "value"));
                return done("key", str(a, "key"));
            case "memory_get": {
                String key = str(a, "key");
                JSONObject out = done("key", key);
                put(out, "exists", api.contains(MEMORY_CONFIG, key));
                put(out, "value", safeStr(api.getString(MEMORY_CONFIG, key, "")));
                return out;
            }
            case "memory_list":
                return done("memory", new JSONObject(safeConfigMap(MEMORY_CONFIG)));
            case "memory_delete":
                api.remove(MEMORY_CONFIG, str(a, "key"));
                return done("key", str(a, "key"));
            case "config_get": {
                String config = str(a, "config");
                String key = str(a, "key");
                JSONObject out = done("config", config);
                put(out, "key", key);
                put(out, "exists", api.contains(config, key));
                put(out, "value", safeStr(api.getString(config, key, str(a, "default", ""))));
                return out;
            }
            case "config_set":
                api.putString(str(a, "config"), str(a, "key"), str(a, "value"));
                return done("config", str(a, "config"));
            case "config_remove":
                api.remove(str(a, "config"), str(a, "key"));
                return done("config", str(a, "config"));
            case "config_list":
                return done("config", str(a, "config"),
                        "data", new JSONObject(safeConfigMap(str(a, "config"))));

            // ------------------------------ AI 内置：联网搜索 / QEdge 文件
            case "web_search":
                return webSearch(a);
            case "web_fetch":
                return webFetch(a);
            case "fs_list":
                return fsList(a);
            case "fs_info":
                return fsInfo(a);
            case "fs_read":
                return fsRead(a);
            case "fs_write":
                return fsWrite(a);
            case "fs_edit":
                return fsEdit(a);
            case "fs_search":
                return fsSearch(a);
            case "fs_mkdir":
                return fsMkdir(a);
            case "fs_delete":
                return fsDelete(a);
            case "fs_rename":
                return fsRename(a);
            case "fs_copy":
                return fsCopy(a);
            case "fs_download":
                return fsDownload(a);
            case "fs_unzip":
                return fsUnzip(a);
            case "fs_zip":
                return fsZip(a);
            case "remind":
                return remind(a);

            // ------------------------------ 网络 / 工具
            case "http_get":
                return done("body", safeStr(api.httpGet(str(a, "url"))));
            case "http_post": {
                String contentType = str(a, "content_type", "");
                String body = contentType.isEmpty()
                        ? api.httpPost(str(a, "url"), str(a, "body", ""))
                        : api.httpPost(str(a, "url"), str(a, "body", ""), contentType);
                return done("body", safeStr(body));
            }
            case "download_file": {
                File file = resolveWrite(str(a, "save_path"));
                ensureParent(file);
                boolean success = api.downloadFile(str(a, "url"), file.getAbsolutePath());
                return done("path", file.getAbsolutePath(), "success", success);
            }
            case "random_int":
                return done("value", api.generateRandomInt(intArg(a, "min", 0), intArg(a, "max", 100)));
            case "random_string":
                return done("value", api.generateRandomString(intArg(a, "length", 8)));
            case "format_time": {
                long time = longArg(a, "timestamp", System.currentTimeMillis());
                return done("timestamp", time, "formatted", api.formatTime(time, str(a, "format", "yyyy-MM-dd HH:mm:ss")));
            }
            case "now": {
                long millis = System.currentTimeMillis();
                JSONObject out = done("millis", millis);
                put(out, "seconds", millis / 1000);
                put(out, "formatted", api.formatTime(millis, "yyyy-MM-dd HH:mm:ss"));
                return out;
            }
            case "base64_encode":
                return done("value", api.base64Encode(str(a, "text")));
            case "base64_decode":
                return done("value", api.base64Decode(str(a, "text")));
            case "url_encode":
                return done("value", api.urlEncode(str(a, "text")));
            case "url_decode":
                return done("value", api.urlDecode(str(a, "text")));
            case "get_image_type": {
                File file = resolveRead(str(a, "path"));
                return done("type", safeStr(api.getImageType(file.getAbsolutePath())));
            }
            case "extract_audio": {
                File audioFile = resolveWrite(str(a, "audio_path"));
                ensureParent(audioFile);
                api.extractAudio(str(a, "video_path"), audioFile.getAbsolutePath());
                return done("audio_path", audioFile.getAbsolutePath(), "success", audioFile.exists());
            }
            case "mp3_to_silk": {
                String audio = str(a, "audio_url");
                String silk = api.mp3ToSilk(audio);
                if (silk == null || silk.isEmpty()) {
                    throw new IllegalStateException("silk 转换失败，不要重试，直接用原 mp3 链接发语音：path 填 "
                            + audio + "（这样只有安卓能播，QQ 上识别不出文字）");
                }
                JSONObject out = new JSONObject();
                put(out, "silk_path", silk);
                put(out, "source", audio);
                put(out, "size", new File(silk).length());
                put(out, "next", "send_group_voice / send_private_voice 的 path 填 silk_path");
                return out;
            }
            case "list_tts_voices":
                return listTtsVoices(a);
            case "text_to_speech":
                return textToSpeech(a);
            case "generate_image":
                return generateImage(a);
            default:
                throw new IllegalArgumentException("未实现的工具: " + name);
        }
    }

    // ---------------------------------------------------------------- 结果转换

    private static JSONObject sent(String target, int chatType) {
        JSONObject out = new JSONObject();
        put(out, "sent", true);
        put(out, "target", target);
        put(out, "chatType", chatType);
        return out;
    }

    private static JSONObject done(String key, Object value) {
        JSONObject out = new JSONObject();
        put(out, key, value == null ? JSONObject.NULL : value);
        return out;
    }

    private static JSONObject done(String k1, Object v1, String k2, Object v2) {
        JSONObject out = done(k1, v1);
        put(out, k2, v2 == null ? JSONObject.NULL : v2);
        return out;
    }

    private static JSONObject done(String k1, Object v1, String k2, Object v2, String k3, Object v3) {
        JSONObject out = done(k1, v1, k2, v2);
        put(out, k3, v3 == null ? JSONObject.NULL : v3);
        return out;
    }

    private static JSONObject friendJson(FriendInfo friend) {
        JSONObject out = new JSONObject();
        put(out, "uin", friend.uin);
        put(out, "uid", friend.uid);
        put(out, "name", friend.name);
        put(out, "remark", friend.remark);
        return out;
    }

    private static JSONObject groupJson(GroupInfo group) {
        JSONObject out = new JSONObject();
        put(out, "group", group.group);
        put(out, "name", group.groupName);
        put(out, "owner", group.groupOwner);
        return out;
    }

    private static JSONObject memberJson(MemberInfo member) {
        JSONObject out = new JSONObject();
        put(out, "uin", member.uin);
        put(out, "name", member.uinName);
        put(out, "role", member.role);
        put(out, "level", member.uinLevel);
        put(out, "joinTime", member.joinGroupTime);
        put(out, "lastActiveTime", member.lastActiveTime);
        return out;
    }

    private static JSONObject forbidJson(ForbidInfo info) {
        JSONObject out = new JSONObject();
        put(out, "uin", info.uin);
        put(out, "name", info.name);
        put(out, "seconds", info.duration);
        return out;
    }

    private static JSONObject blackJson(BlackUser user) {
        JSONObject out = new JSONObject();
        put(out, "uin", user.uin);
        put(out, "name", user.name);
        put(out, "time", user.time);
        put(out, "operator", user.op_uin);
        return out;
    }

    private static JSONObject jointJson(JointGroup group) {
        JSONObject out = new JSONObject();
        put(out, "group", group.qun);
        put(out, "joinTime", group.joinTime);
        return out;
    }

    private static JSONObject messageJson(MsgData msg) {
        JSONObject out = new JSONObject();
        put(out, "chatType", msg.type);
        put(out, "msgType", msg.msgType);
        put(out, "sendType", msg.sendType);
        put(out, "group", msg.type == 2 ? msg.peerUin : "");
        put(out, "peer", msg.peerUin);
        put(out, "peerName", msg.peerName);
        put(out, "uin", msg.userUin);
        put(out, "uid", msg.userUid);
        put(out, "nick", msg.userName);
        put(out, "msgId", msg.msgId);
        put(out, "time", msg.time);
        put(out, "text", msg.msg);
        put(out, "atList", new JSONArray(msg.atList));
        put(out, "picList", new JSONArray(msg.picList));
        put(out, "videoList", new JSONArray(msg.videoList));
        put(out, "pttList", new JSONArray(msg.pttList));
        put(out, "path", msg.path);
        put(out, "replyMsgId", msg.replyMsgId);
        put(out, "replySenderUin", msg.replySenderUin);
        return out;
    }

    private JSONObject groupInfoJson(String group) {
        JSONObject out = new JSONObject();
        put(out, "group", group);
        String name = "";
        String owner = "";
        List<GroupInfo> list = null;
        try {
            list = api.getGroupList();
        } catch (Throwable ignored) {
        }
        if (list != null) {
            for (GroupInfo info : list) {
                if (group.equals(info.group)) {
                    name = info.groupName != null ? info.groupName : "";
                    owner = info.groupOwner != null ? info.groupOwner : "";
                    break;
                }
            }
        }
        TroopInfo info = null;
        try {
            info = TroopTool.INSTANCE.getGroupInfo(group);
        } catch (Throwable ignored) {
        }
        if (name.isEmpty()) {
            name = asString(tryInvoke(info, "getTroopNameFromNT", "getTroopName", "getTroopDisplayName"));
        }
        if (owner.isEmpty()) {
            owner = asString(tryInvoke(info, "getTroopowneruin", "getTroopOwnerUin"));
        }
        put(out, "name", name);
        put(out, "owner", owner);
        Object memberCount = tryInvoke(info, "getMemberNum", "getWMemberNum", "getTroopMemberNum");
        if (memberCount != null) {
            put(out, "memberCount", memberCount);
        }
        put(out, "botIsOwner", troopFlag(group, "isTroopOwner", safeCurrentUin()));
        put(out, "botIsAdmin", troopFlag(group, "isTroopAdmin", safeCurrentUin()));
        return out;
    }

    private boolean troopFlag(String group, String method, String uin) {
        if (group == null || group.isEmpty() || uin == null || uin.isEmpty()) {
            return false;
        }
        try {
            TroopInfo info = TroopTool.INSTANCE.getGroupInfo(group);
            if (info == null) {
                return false;
            }
            Method target = info.getClass().getMethod(method, String.class);
            target.setAccessible(true);
            Object result = target.invoke(info, uin);
            return result instanceof Boolean && (Boolean) result;
        } catch (Throwable e) {
            return false;
        }
    }

    private static Object tryInvoke(Object obj, String... names) {
        if (obj == null) {
            return null;
        }
        for (String name : names) {
            try {
                Method method = obj.getClass().getMethod(name);
                method.setAccessible(true);
                return method.invoke(obj);
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    // ---------------------------------------------------------------- 群成员搜索

    /** 按 QQ 号 / 昵称 / 群名片模糊搜索群成员，省得把整个成员列表塞给模型 */
    private JSONObject searchGroupMember(JSONObject a) throws Exception {
        String keyword = str(a, "keyword").trim();
        if (keyword.isEmpty()) return fail("keyword 不能为空");
        String group = groupArg(a);
        if (group.isEmpty()) {
            MsgData msg = CURRENT_MESSAGE.get();
            if (msg != null && msg.type == 2) group = msg.peerUin;
        }
        if (group.isEmpty()) return fail("group 不能为空，且当前不是群聊");
        List<MemberInfo> list = api.getGroupMemberList(group);
        int max = Math.max(1, Math.min(50, intArg(a, "max_results", 20)));
        String key = keyword.toLowerCase(Locale.ROOT);
        JSONArray arr = new JSONArray();
        int total = list == null ? 0 : list.size();
        if (list != null) {
            // 完全等于 QQ 号的排最前
            for (MemberInfo m : list) {
                if (arr.length() >= max) break;
                if (keyword.equals(m.uin)) arr.put(memberJson(m));
            }
            for (MemberInfo m : list) {
                if (arr.length() >= max) break;
                if (keyword.equals(m.uin)) continue;
                String name = m.uinName != null ? m.uinName : "";
                boolean hit = (m.uin != null && m.uin.contains(keyword))
                        || name.toLowerCase(Locale.ROOT).contains(key);
                if (hit) arr.put(memberJson(m));
            }
        }
        JSONObject out = done("group", group, "keyword", keyword);
        put(out, "total", total);
        put(out, "count", arr.length());
        put(out, "members", arr);
        if (arr.length() >= max) put(out, "truncated", true);
        return out;
    }

    // ---------------------------------------------------------------- 语音合成

    private Object listTtsVoices(JSONObject a) {
        String keyword = str(a, "keyword", "").trim();
        int limit = (int) longArg(a, "limit", 30);
        if (limit > 100) {
            limit = 100;
        }
        String raw = api.ttsVoiceList(keyword, limit);
        if (raw == null) {
            throw new IllegalStateException("音色列表接口无响应");
        }
        JSONObject resp;
        try {
            resp = new JSONObject(raw);
        } catch (JSONException e) {
            throw new IllegalStateException("音色列表返回不是 JSON: " + raw);
        }
        if (resp.optInt("code", -1) != 0) {
            throw new IllegalStateException("获取音色列表失败: " + resp.optString("msg", raw));
        }
        JSONObject out = new JSONObject();
        put(out, "total", resp.optInt("total", 0));
        put(out, "count", resp.optInt("count", 0));
        put(out, "list", resp.optJSONArray("list") != null ? resp.optJSONArray("list") : new JSONArray());
        put(out, "tip", "把名字列给用户挑；合成时 text_to_speech 的 voice 填音色名或 id 都行");
        return out;
    }

    private Object textToSpeech(JSONObject a) {
        String text = str(a, "text");
        if (text.trim().isEmpty()) {
            throw new IllegalStateException("text 不能为空");
        }
        String voice = str(a, "voice", "").trim();
        if (voice.isEmpty() && defaultTtsVoice != null) {
            String def = defaultTtsVoice.get();
            if (def != null) voice = def.trim();
        }
        String voiceId = voice.isEmpty() ? "" : resolveVoiceId(voice);
        String raw = api.ttsSynthesize(text, voiceId);
        if (raw == null) {
            throw new IllegalStateException("语音合成接口无响应");
        }
        JSONObject resp;
        try {
            resp = new JSONObject(raw);
        } catch (JSONException e) {
            throw new IllegalStateException("语音合成返回不是 JSON: " + raw);
        }
        int code = resp.optInt("code", -99);
        if (code != 0) {
            throw new IllegalStateException("语音合成失败（code=" + code + "）: " + resp.optString("msg", raw));
        }
        JSONObject data = resp.optJSONObject("data");
        String audio = data == null ? "" : data.optString("url", "");
        if (audio.isEmpty()) {
            throw new IllegalStateException("语音合成没有返回音频地址: " + raw);
        }
        String silk = api.mp3ToSilk(audio);
        JSONObject out = new JSONObject();
        put(out, "text", text);
        put(out, "voice", voice.isEmpty() ? "默认（甜妹）" : voice);
        put(out, "voice_id", voiceId.isEmpty() ? PluginMethod.TTS_DEFAULT_VOICE : voiceId);
        put(out, "audio_url", audio);
        if (silk != null && !silk.isEmpty()) {
            put(out, "silk_path", silk);
            put(out, "next", "send_group_voice / send_private_voice 的 path 填 silk_path 即可");
        } else {
            put(out, "silk_path", JSONObject.NULL);
            put(out, "tip", "silk 转换失败，直接用 audio_url 当 path 发语音（只有安卓能播，识别不出文字）");
        }
        return out;
    }

    private String resolveVoiceId(String voice) {
        if (voice.matches("[0-9a-fA-F]{32}")) {
            return voice;
        }
        String raw = api.ttsVoiceList(voice, 100);
        if (raw == null) {
            throw new IllegalStateException("查音色失败，接口无响应");
        }
        JSONArray list;
        try {
            list = new JSONObject(raw).optJSONArray("list");
        } catch (JSONException e) {
            throw new IllegalStateException("音色列表返回不是 JSON");
        }
        String fuzzy = "";
        if (list != null) {
            for (int i = 0; i < list.length(); i++) {
                JSONObject one = list.optJSONObject(i);
                if (one == null) {
                    continue;
                }
                String name = one.optString("name", "");
                if (name.equals(voice)) {
                    return one.optString("id", "");
                }
                if (fuzzy.isEmpty() && !name.isEmpty()
                        && (name.contains(voice) || voice.contains(name))) {
                    fuzzy = one.optString("id", "");
                }
            }
        }
        if (!fuzzy.isEmpty()) {
            return fuzzy;
        }
        throw new IllegalStateException("没找到音色「" + voice + "」，先调 list_tts_voices 看看有哪些");
    }

    // ---------------------------------------------------------------- 生图

    /**
     * 提交生图任务：只做参数校验和提交，立即返回 task_id，实际出图在独立线程里跑，
     * 出图后再由冷雨AI 发起一次审核。图片不会自动发出去。
     */
    private Object generateImage(JSONObject a) {
        String prompt = str(a, "prompt").trim();
        if (prompt.isEmpty()) {
            throw new IllegalStateException("prompt 不能为空");
        }
        String ratio = str(a, "ratio", "1:1").trim();
        if (!ratio.matches("1:1|3:4|4:3|9:16|16:9")) {
            ratio = "1:1";
        }
        ImageSubmitter submitter = imageSubmitter;
        if (submitter == null) {
            throw new IllegalStateException("当前环境没有接入生图能力");
        }
        return submitter.submit(prompt, ratio);
    }

    // ---------------------------------------------------------------- 表情包

    /**
     * 收藏一个表情：先把图片加进 QQ 表情包，再把「路径 + 描述 + 类型」写进 EmoStore。
     * 描述是 AI 以后唯一的检索依据，所以必填。
     */
    private Object saveEmo(JSONObject a) {
        String input = requirePath(a, "path").trim();
        String desc = str(a, "desc").trim();
        if (desc.isEmpty()) {
            throw new IllegalArgumentException("desc 不能为空：描述是以后查找这个表情的唯一依据，写清画面内容 + 情绪");
        }
        String type = str(a, "type", "其他").trim();
        if (type.isEmpty()) {
            type = "其他";
        }
        String local = MsgTool.handlePicPath(input);
        if (local == null || local.trim().isEmpty()) {
            throw new IllegalStateException("图片不存在或下载失败: " + input);
        }
        int code = api.addToEmo(local);
        if (code == 2) {
            throw new IllegalStateException("表情包已满，先用 del_emo 删掉一些");
        }
        if (code != 0) {
            throw new IllegalStateException("添加到表情包失败，返回码=" + code);
        }
        String md5 = emoMd5(local);
        JSONObject matched = findEmo(md5, local);
        JSONObject item = new JSONObject();
        String emoPath = matched != null ? matched.optString("emoPath", "") : "";
        String emoLink = matched != null ? matched.optString("url", "") : "";
        String emoMd5 = matched != null ? matched.optString("md5", "") : "";
        put(item, "path", emoPath.isEmpty() ? local : emoPath);
        put(item, "md5", emoMd5.isEmpty() ? md5 : emoMd5);
        put(item, "url", emoLink);
        put(item, "desc", desc);
        put(item, "type", type);
        put(item, "createTime", System.currentTimeMillis());
        EmoStore.save(item);
        JSONObject out = done("desc", desc, "type", type);
        put(out, "path", item.optString("path"));
        put(out, "total", EmoStore.listed().size());
        return out;
    }

    /** 删除表情：先按描述在表情库里定位（或直接用 path），删掉 QQ 表情后同步删元数据 */
    private Object deleteEmo(JSONObject a) {
        String path = str(a, "path").trim();
        String desc = str(a, "desc").trim();
        JSONObject item = null;
        if (path.isEmpty()) {
            if (desc.isEmpty()) {
                throw new IllegalArgumentException("path 和 desc 至少给一个");
            }
            item = EmoStore.match(desc, str(a, "type"));
            if (item == null) {
                throw new IllegalStateException("表情库里没有描述包含「" + desc + "」的表情，先 list_emo 看看");
            }
            path = item.optString("path", "");
            if (path.isEmpty()) {
                path = item.optString("url", "");
            }
        }
        if (path.isEmpty()) {
            throw new IllegalArgumentException("没找到要删除的表情路径");
        }
        if (api.delEmo(path) != 0) {
            throw new IllegalStateException("QQ 表情包里没找到这个表情（可能已经删过了）");
        }
        JSONObject key = item;
        if (key == null) {
            key = new JSONObject();
            put(key, "path", path);
        }
        JSONObject removed = EmoStore.remove(key);
        JSONObject out = done("deleted", true, "path", path);
        put(out, "desc", removed != null ? removed.optString("desc") : desc);
        put(out, "total", EmoStore.listed().size());
        return out;
    }

    /** AI 表情库：只列有描述的（即 AI 自己存过的）表情 */
    private Object listEmo(JSONObject a) {
        String keyword = str(a, "keyword").trim();
        String type = str(a, "type").trim();
        JSONArray array = new JSONArray();
        for (JSONObject item : EmoStore.listed()) {
            String desc = item.optString("desc", "");
            String itemType = item.optString("type", "");
            if (!type.isEmpty() && !itemType.contains(type)) {
                continue;
            }
            if (!keyword.isEmpty() && !desc.contains(keyword) && !itemType.contains(keyword)) {
                continue;
            }
            JSONObject one = new JSONObject();
            put(one, "desc", desc);
            put(one, "type", itemType);
            put(one, "createTime", item.optLong("createTime", 0L));
            array.put(one);
        }
        JSONObject out = done("count", array.length());
        put(out, "emojis", array);
        put(out, "tip", array.length() == 0
                ? "表情库还是空的，先用文字回复；以后可以用 save_emo 收藏表情"
                : "挑描述最贴切的，用 send_emo 把 desc 里的关键词填进去发出去");
        return out;
    }

    /** 用表情回应：按描述 / 类型在表情库里挑一张发到当前会话（也可显式传 target） */
    private Object sendEmo(JSONObject a) {
        String desc = str(a, "desc").trim();
        String type = str(a, "type").trim();
        if (desc.isEmpty() && type.isEmpty()) {
            throw new IllegalArgumentException("至少给 desc 或 type，先用 list_emo 看看有哪些表情");
        }
        JSONObject item = EmoStore.match(desc, type);
        if (item == null) {
            throw new IllegalStateException("表情库里没有合适的表情，直接用文字回复，不要反复尝试");
        }
        String target = str(a, "target").trim();
        int chatType = intArg(a, "chat_type", 0);
        MsgData msg = null;
        if (target.isEmpty()) {
            msg = CURRENT_MESSAGE.get();
            if (msg == null) {
                throw new IllegalStateException("缺少消息上下文，请传 target");
            }
            target = msg.peerUin;
            chatType = msg.type;
        }
        if (chatType != 1 && chatType != 2) {
            chatType = 2;
        }
        String path = item.optString("path", "");
        if (path.isEmpty() || !new File(path).exists()) {
            path = item.optString("url", "");
        }
        if (path.isEmpty()) {
            throw new IllegalStateException("这个表情的本地文件已丢失也没有链接，先 del_emo 再重新 save_emo");
        }
        // 有当前消息时直接用它自带的会话发送：私聊的 peerUin 可能是 0，靠 contact 里的 peerUid 才发得对
        if (msg != null && msg.contact != null) {
            MsgTool.sendEmotion(msg.contact, path);
        } else if (chatType == 1) {
            api.sendPrivateEmotion(target, path);
        } else {
            api.sendGroupEmotion(target, path);
        }
        JSONObject out = sent(target, chatType);
        put(out, "desc", item.optString("desc"));
        put(out, "type", item.optString("type"));
        return out;
    }

    /** 计算本地图片 md5，取不到返回空串 */
    private static String emoMd5(String path) {
        try {
            String md5 = com.tencent.qqnt.kernel.nativeinterface.QQNTWrapperUtil.CppProxy.genFileMd5Hex(path);
            return md5 != null ? md5 : "";
        } catch (Throwable e) {
            return "";
        }
    }

    /** 在 QQ 表情数据里找刚加进去的那条（优先 md5，其次文件名） */
    private JSONObject findEmo(String md5, String localPath) {
        List<JSONObject> list;
        try {
            list = api.getEmoList();
        } catch (Throwable e) {
            return null;
        }
        if (list == null) {
            return null;
        }
        if (md5 != null && !md5.isEmpty()) {
            for (JSONObject one : list) {
                if (md5.equalsIgnoreCase(one.optString("md5", ""))) {
                    return one;
                }
            }
        }
        String name = new File(localPath).getName();
        for (JSONObject one : list) {
            if (one.optString("emoPath", "").endsWith("/" + name)) {
                return one;
            }
        }
        return null;
    }

    // ---------------------------------------------------------------- 文件沙箱

    private File resolveRead(String path) throws Exception {
        File base = new File(api.getPluginPath()).getCanonicalFile();
        File file = new File(path != null ? path : "");
        if (!file.isAbsolute()) {
            file = new File(base, path != null ? path : "");
        }
        file = file.getCanonicalFile();
        if (!isUnder(base, file)) {
            throw new SecurityException("路径越界，只允许访问插件目录: " + path);
        }
        return file;
    }

    private File resolveWrite(String path) throws Exception {
        File base = new File(api.getPluginPath()).getCanonicalFile();
        File dataDir = new File(base, "data").getCanonicalFile();
        if (!dataDir.exists() && !dataDir.mkdirs()) {
            throw new IllegalStateException("无法创建插件数据目录: " + dataDir);
        }
        File file = new File(path != null ? path : "");
        if (!file.isAbsolute()) {
            file = new File(dataDir, path != null ? path : "");
        }
        file = file.getCanonicalFile();
        if (!isUnder(dataDir, file)) {
            throw new SecurityException("路径越界，写入只允许插件 data 目录: " + path);
        }
        return file;
    }

    private static boolean isUnder(File dir, File file) {
        String base = dir.getPath();
        String target = file.getPath();
        return target.equals(base) || target.startsWith(base + File.separator);
    }

    private static void ensureParent(File file) {
        File parent = file.getParentFile();
        if (parent != null && !parent.exists()) {
            parent.mkdirs();
        }
    }

    // ---------------------------------------------------------------- AI 内置：联网搜索

    private static final Pattern BING_BLOCK = Pattern.compile("<li class=\"b_algo.*?</li>", Pattern.DOTALL);
    private static final Pattern BING_TITLE = Pattern.compile(
            "<h2[^>]*>\\s*<a[^>]+href=\"([^\"]+)\"[^>]*>(.*?)</a>", Pattern.DOTALL);
    private static final Pattern P_TAG = Pattern.compile("<p[^>]*>(.*?)</p>", Pattern.DOTALL);
    private static final Pattern DDG_TITLE_1 = Pattern.compile(
            "<a[^>]*class=\"result__a\"[^>]*href=\"([^\"]+)\"[^>]*>(.*?)</a>", Pattern.DOTALL);
    private static final Pattern DDG_TITLE_2 = Pattern.compile(
            "<a[^>]+href=\"([^\"]+)\"[^>]*class=\"result__a\"[^>]*>(.*?)</a>", Pattern.DOTALL);
    private static final Pattern DDG_SNIPPET = Pattern.compile(
            "<a[^>]*class=\"result__snippet\"[^>]*>(.*?)</a>", Pattern.DOTALL);
    private static final Pattern DDG_UDDG = Pattern.compile("[?&]uddg=([^&]+)");
    private static final Pattern SCRIPT = Pattern.compile("<(script|style)[^>]*>.*?</\\1>",
            Pattern.DOTALL | Pattern.CASE_INSENSITIVE);
    private static final Pattern HTML_TAG = Pattern.compile("<[^>]+>");

    private JSONObject webSearch(JSONObject a) {
        String query = str(a, "query").trim();
        if (query.isEmpty()) return fail("query 不能为空");
        int count = Math.max(1, Math.min(10, intArg(a, "count", 5)));

        JSONArray results = searchBing(query, count);
        String engine = "bing";
        if (results.length() == 0) {
            results = searchDuckDuckGo(query, count);
            engine = "duckduckgo";
        }
        if (results.length() == 0) {
            return fail("没搜到结果，换个更具体的关键词再试一次");
        }
        JSONObject out = done("query", query, "engine", engine);
        put(out, "results", results);
        return out;
    }

    private JSONArray searchBing(String query, int count) {
        JSONArray out = new JSONArray();
        try {
            String url = "https://cn.bing.com/search?q=" + qedgeEnc(query)
                    + "&count=" + count + "&setlang=zh-Hans&cc=cn";
            String html = HttpUtils.get(url, searchHeaders(), 8000, 12000);
            if (html == null || html.isEmpty()) return out;
            Matcher block = BING_BLOCK.matcher(html);
            while (block.find() && out.length() < count) {
                String part = block.group();
                Matcher title = BING_TITLE.matcher(part);
                if (!title.find()) continue;
                String link = title.group(1);
                String name = htmlToText(title.group(2));
                if (name.isEmpty() || link.isEmpty()) continue;
                String snippet = "";
                Matcher pm = P_TAG.matcher(part);
                if (pm.find()) snippet = htmlToText(pm.group(1));
                out.put(searchItem(name, link, snippet));
            }
        } catch (Throwable e) {
            LogUtils.e("FunctionCalling", "bing 搜索失败: " + e.getMessage());
        }
        return out;
    }

    private JSONArray searchDuckDuckGo(String query, int count) {
        JSONArray out = new JSONArray();
        try {
            String url = "https://html.duckduckgo.com/html/?q=" + qedgeEnc(query);
            String html = HttpUtils.get(url, searchHeaders(), 8000, 12000);
            if (html == null || html.isEmpty()) return out;
            List<String[]> titles = new ArrayList<>();
            Matcher m = DDG_TITLE_1.matcher(html);
            while (m.find()) titles.add(new String[]{m.group(1), htmlToText(m.group(2))});
            if (titles.isEmpty()) {
                m = DDG_TITLE_2.matcher(html);
                while (m.find()) titles.add(new String[]{m.group(1), htmlToText(m.group(2))});
            }
            List<String> snippets = new ArrayList<>();
            Matcher sm = DDG_SNIPPET.matcher(html);
            while (sm.find()) snippets.add(htmlToText(sm.group(1)));
            for (int i = 0; i < titles.size() && out.length() < count; i++) {
                String link = decodeDdg(titles.get(i)[0]);
                String name = titles.get(i)[1];
                if (name.isEmpty() || link.isEmpty()) continue;
                String snippet = i < snippets.size() ? snippets.get(i) : "";
                out.put(searchItem(name, link, snippet));
            }
        } catch (Throwable e) {
            LogUtils.e("FunctionCalling", "ddg 搜索失败: " + e.getMessage());
        }
        return out;
    }

    private static HashMap<String, String> searchHeaders() {
        HashMap<String, String> headers = new HashMap<>();
        headers.put("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) "
                + "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36");
        headers.put("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.6");
        headers.put("Accept", "text/html,application/xhtml+xml");
        return headers;
    }

    private static JSONObject searchItem(String title, String url, String snippet) {
        JSONObject o = new JSONObject();
        put(o, "title", title);
        put(o, "url", url);
        if (snippet != null && !snippet.isEmpty()) {
            put(o, "snippet", snippet.length() > 300 ? snippet.substring(0, 300) : snippet);
        }
        return o;
    }

    private static String decodeDdg(String href) {
        try {
            Matcher m = DDG_UDDG.matcher(href);
            if (m.find()) return URLDecoder.decode(m.group(1), "UTF-8");
        } catch (Throwable ignored) {
        }
        return href.startsWith("//") ? "https:" + href : href;
    }

    /** 去脚本/标签/实体，压缩空白 */
    private static String htmlToText(String html) {
        if (html == null) return "";
        String text = SCRIPT.matcher(html).replaceAll(" ");
        text = HTML_TAG.matcher(text).replaceAll(" ");
        text = text.replace("&nbsp;", " ")
                .replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&#x27;", "'")
                .replace("&mdash;", "—")
                .replace("&ndash;", "–");
        return text.replaceAll("\\s+", " ").trim();
    }

    private static String qedgeEnc(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8");
        } catch (Throwable e) {
            return s;
        }
    }

    private static final Pattern PAGE_TITLE = Pattern.compile("<title[^>]*>(.*?)</title>",
            Pattern.DOTALL | Pattern.CASE_INSENSITIVE);

    /** 抓取网页正文：去掉脚本/样式/标签，返回纯文本 */
    private JSONObject webFetch(JSONObject a) {
        String url = str(a, "url").trim();
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            return fail("只支持 http/https 链接");
        }
        String html;
        try {
            // 自动判定编码：响应头 charset → meta charset → UTF-8 校验 → GB18030
            html = HttpUtils.getDecoded(url, searchHeaders(), 10000, 15000);
        } catch (Throwable e) {
            return fail("抓取失败: " + e.getMessage());
        }
        if (html == null || html.isEmpty()) {
            return fail("抓取失败（可能被拦截、需要登录或页面打不开）");
        }
        String title = "";
        Matcher tm = PAGE_TITLE.matcher(html);
        if (tm.find()) title = htmlToText(tm.group(1));
        String text = htmlToText(html);
        int max = Math.max(100, Math.min(100000, intArg(a, "max_chars", READ_DEFAULT)));
        boolean truncated = text.length() > max;
        JSONObject out = done("url", url, "title", title.isEmpty() ? JSONObject.NULL : title);
        put(out, "truncated", truncated);
        put(out, "content", truncated ? text.substring(0, max) : text);
        return out;
    }

    // ---------------------------------------------------------------- AI 内置：QEdge 文件

    /** 单次读取上限（字符） */
    private static final int READ_DEFAULT = 20000;
    private static final int READ_MAX = 200000;
    /** 单次写入上限（字符） */
    private static final int WRITE_MAX = 2000000;
    /** 单次列目录上限 */
    private static final int LIST_MAX = 500;

    private JSONObject fsList(JSONObject a) throws Exception {
        String path = str(a, "path");
        File dir = qedgeResolve(path);
        if (!dir.exists()) return fail("目录不存在: " + qedgeShow(path));
        if (!dir.isDirectory()) return fail("不是目录: " + qedgeShow(path));
        File[] children = dir.listFiles();
        if (children == null) return fail("无法读取目录: " + qedgeShow(path));
        Arrays.sort(children, new Comparator<File>() {
            @Override
            public int compare(File x, File y) {
                if (x.isDirectory() != y.isDirectory()) return x.isDirectory() ? -1 : 1;
                return x.getName().compareToIgnoreCase(y.getName());
            }
        });
        JSONArray arr = new JSONArray();
        int limit = Math.min(children.length, LIST_MAX);
        for (int i = 0; i < limit; i++) {
            File f = children[i];
            JSONObject o = new JSONObject();
            put(o, "name", f.getName());
            put(o, "type", f.isDirectory() ? "dir" : "file");
            if (f.isFile()) put(o, "size", f.length());
            put(o, "modified", fsTime(f.lastModified()));
            arr.put(o);
        }
        JSONObject out = done("path", qedgeShow(path), "count", children.length);
        put(out, "truncated", children.length > limit);
        put(out, "entries", arr);
        return out;
    }

    private JSONObject fsInfo(JSONObject a) throws Exception {
        String path = str(a, "path");
        File f = qedgeResolve(path);
        if (!f.exists()) return fail("不存在: " + qedgeShow(path));
        JSONObject out = done("path", qedgeShow(path), "type", f.isDirectory() ? "dir" : "file");
        put(out, "size", f.isDirectory() ? 0 : f.length());
        put(out, "modified", fsTime(f.lastModified()));
        if (f.isDirectory()) {
            String[] children = f.list();
            put(out, "children", children == null ? 0 : children.length);
        }
        return out;
    }

    private JSONObject fsRead(JSONObject a) throws Exception {
        String path = str(a, "path");
        File f = qedgeResolve(path);
        if (!f.exists()) return fail("文件不存在: " + qedgeShow(path));
        if (!f.isFile()) return fail("不是文件: " + qedgeShow(path));
        if (f.length() > 8L * 1024 * 1024) {
            return fail("文件超过 8MB，不能整篇读取，先用 fs_info 确认或改读其他文件");
        }
        byte[] bytes = qedgeReadAll(f);
        if (qedgeLooksBinary(bytes)) return fail("这是二进制文件，不能按文本读取: " + qedgeShow(path));
        String text = new String(bytes, "UTF-8");
        int max = Math.max(100, Math.min(READ_MAX, intArg(a, "max_chars", READ_DEFAULT)));
        int tailLines = Math.max(0, intArg(a, "tail_lines", 0));
        int from = Math.max(0, intArg(a, "offset", 0));
        if (tailLines > 0) {
            // 从文件末尾往前数 tailLines 行（跳过结尾的换行）
            int i = text.length();
            if (i > 0 && text.charAt(i - 1) == '\n') i--;
            int newlines = 0;
            while (i > 0 && newlines < tailLines) {
                i--;
                if (text.charAt(i) == '\n') newlines++;
            }
            from = i == 0 ? 0 : i + 1;
        }
        if (from > text.length()) from = text.length();
        int to = Math.min(text.length(), from + max);
        boolean truncated = to < text.length();
        JSONObject out = done("path", qedgeShow(path), "size", bytes.length);
        put(out, "offset", from);
        put(out, "truncated", truncated);
        put(out, "content", text.substring(from, to));
        if (truncated) put(out, "next_offset", to);
        return out;
    }

    private JSONObject fsWrite(JSONObject a) throws Exception {
        String path = str(a, "path");
        String content = str(a, "content");
        if (content.length() > WRITE_MAX) return fail("内容太长（超过 200 万字），分段写入");
        boolean append = boolArg(a, "append", false);
        File f = qedgeResolve(path);
        if (f.isDirectory()) return fail("目标是目录，不能写入: " + qedgeShow(path));
        ensureParent(f);
        byte[] data = content.getBytes("UTF-8");
        FileOutputStream os = new FileOutputStream(f, append);
        try {
            os.write(data);
            os.flush();
        } finally {
            os.close();
        }
        JSONObject out = done("path", qedgeShow(path), "bytes", data.length);
        put(out, "append", append);
        return out;
    }

    private JSONObject fsEdit(JSONObject a) throws Exception {
        String path = str(a, "path");
        String oldText = str(a, "old_text");
        String newText = str(a, "new_text");
        if (oldText.isEmpty()) return fail("old_text 不能为空");
        File f = qedgeResolve(path);
        if (!f.exists()) return fail("文件不存在: " + qedgeShow(path));
        if (!f.isFile()) return fail("不是文件: " + qedgeShow(path));
        if (f.length() > 8L * 1024 * 1024) return fail("文件超过 8MB，不能整体编辑");
        byte[] bytes = qedgeReadAll(f);
        if (qedgeLooksBinary(bytes)) return fail("这是二进制文件，不能按文本编辑: " + qedgeShow(path));
        String text = new String(bytes, "UTF-8");

        int count = 0;
        int from = 0;
        while (true) {
            int hit = text.indexOf(oldText, from);
            if (hit < 0) break;
            count++;
            from = hit + oldText.length();
        }
        if (count == 0) return fail("没找到要替换的内容，old_text 需要和文件里的原文完全一致");
        boolean all = boolArg(a, "replace_all", false);
        if (count > 1 && !all) {
            return fail("文件里有 " + count + " 处匹配，请补充更长的上下文，或传 replace_all=true 全部替换");
        }

        String updated;
        if (all) {
            updated = text.replace(oldText, newText);
        } else {
            int hit = text.indexOf(oldText);
            updated = text.substring(0, hit) + newText + text.substring(hit + oldText.length());
        }
        if (updated.length() > WRITE_MAX) return fail("替换后内容超过 200 万字，拒绝写入");

        FileOutputStream os = new FileOutputStream(f, false);
        try {
            os.write(updated.getBytes("UTF-8"));
            os.flush();
        } finally {
            os.close();
        }
        JSONObject out = done("path", qedgeShow(path), "replaced", count);
        put(out, "size", f.length());
        return out;
    }

    private JSONObject fsMkdir(JSONObject a) throws Exception {
        String path = str(a, "path");
        File f = qedgeResolve(path);
        if (f.exists()) {
            if (!f.isDirectory()) return fail("同名文件已存在: " + qedgeShow(path));
            return done("path", qedgeShow(path), "existed", true);
        }
        if (!f.mkdirs()) return fail("创建目录失败: " + qedgeShow(path));
        return done("path", qedgeShow(path), "created", true);
    }

    private JSONObject fsDelete(JSONObject a) throws Exception {
        String path = str(a, "path");
        File f = qedgeResolve(path);
        if (qedgeIsRoot(f)) return fail("不能删除 QEdge 根目录");
        if (!f.exists()) return fail("不存在: " + qedgeShow(path));
        if (f.isDirectory() && !boolArg(a, "recursive", false)) {
            String[] children = f.list();
            if (children != null && children.length > 0) {
                return fail("目录非空，确认要整目录删除请传 recursive=true");
            }
        }
        int removed = qedgeDeleteRecursive(f);
        return done("path", qedgeShow(path), "removed", removed);
    }

    private JSONObject fsRename(JSONObject a) throws Exception {
        String path = str(a, "path");
        String newPath = str(a, "new_path");
        File src = qedgeResolve(path);
        File dst = qedgeResolve(newPath);
        if (qedgeIsRoot(src)) return fail("不能重命名 QEdge 根目录");
        if (qedgeIsRoot(dst)) return fail("目标不能是 QEdge 根目录");
        if (!src.exists()) return fail("不存在: " + qedgeShow(path));
        if (dst.exists()) return fail("目标已存在: " + qedgeShow(newPath));
        ensureParent(dst);
        if (!src.renameTo(dst)) {
            return fail("重命名失败: " + qedgeShow(path) + " -> " + qedgeShow(newPath));
        }
        return done("from", qedgeShow(path), "to", qedgeShow(newPath));
    }

    private JSONObject fsCopy(JSONObject a) throws Exception {
        String path = str(a, "path");
        String newPath = str(a, "new_path");
        File src = qedgeResolve(path);
        File dst = qedgeResolve(newPath);
        if (qedgeIsRoot(src)) return fail("不能复制 QEdge 根目录");
        if (qedgeIsRoot(dst)) return fail("目标不能是 QEdge 根目录");
        if (!src.exists()) return fail("不存在: " + qedgeShow(path));
        if (dst.exists()) return fail("目标已存在: " + qedgeShow(newPath));
        ensureParent(dst);
        int copied = qedgeCopyRecursive(src, dst);
        JSONObject out = done("from", qedgeShow(path), "to", qedgeShow(newPath));
        put(out, "copied", copied);
        return out;
    }

    private JSONObject fsSearch(JSONObject a) throws Exception {
        String keyword = str(a, "keyword").trim();
        if (keyword.isEmpty()) return fail("keyword 不能为空");
        String base = str(a, "path", "");
        File start = qedgeResolve(base);
        if (!start.exists()) return fail("路径不存在: " + qedgeShow(base));
        boolean inContent = boolArg(a, "in_content", false);
        int max = Math.max(1, Math.min(200, intArg(a, "max_results", 50)));
        JSONArray hits = new JSONArray();
        int[] scanned = {0};
        fsSearchWalk(start, keyword.toLowerCase(Locale.ROOT), inContent, max, hits, scanned, 0);
        JSONObject out = done("keyword", keyword, "scanned", scanned[0]);
        put(out, "count", hits.length());
        put(out, "results", hits);
        return out;
    }

    private void fsSearchWalk(File dir, String key, boolean inContent, int max,
                              JSONArray hits, int[] scanned, int depth) {
        if (depth > 24 || scanned[0] > 5000 || hits.length() >= max) return;
        File[] children = dir.listFiles();
        if (children == null) return;
        for (File f : children) {
            if (scanned[0] > 5000 || hits.length() >= max) return;
            scanned[0]++;
            String rel;
            try {
                rel = qedgeShow(f.getAbsolutePath());
            } catch (Throwable e) {
                continue;
            }
            boolean nameHit = f.getName().toLowerCase(Locale.ROOT).contains(key);
            if (nameHit) {
                JSONObject hit = new JSONObject();
                put(hit, "path", rel);
                put(hit, "type", f.isDirectory() ? "dir" : "file");
                if (f.isFile()) put(hit, "size", f.length());
                hits.put(hit);
            }
            if (f.isDirectory()) {
                fsSearchWalk(f, key, inContent, max, hits, scanned, depth + 1);
                continue;
            }
            if (!inContent || nameHit || hits.length() >= max) continue;
            if (f.length() > 1024 * 1024) continue;
            try {
                byte[] bytes = qedgeReadAll(f);
                if (qedgeLooksBinary(bytes)) continue;
                String text = new String(bytes, "UTF-8");
                int pos = text.toLowerCase(Locale.ROOT).indexOf(key);
                if (pos < 0) continue;
                int line = 1;
                for (int i = 0; i < pos; i++) {
                    if (text.charAt(i) == '\n') line++;
                }
                int lineStart = text.lastIndexOf('\n', pos) + 1;
                int lineEnd = text.indexOf('\n', pos);
                if (lineEnd < 0) lineEnd = text.length();
                String preview = text.substring(lineStart, lineEnd).trim();
                if (preview.length() > 120) preview = preview.substring(0, 120);
                JSONObject hit = new JSONObject();
                put(hit, "path", rel);
                put(hit, "type", "file");
                put(hit, "line", line);
                put(hit, "preview", preview);
                hits.put(hit);
            } catch (Throwable ignored) {
            }
        }
    }

    private JSONObject fsDownload(JSONObject a) throws Exception {
        String url = str(a, "url").trim();
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            return fail("只支持 http/https 链接");
        }
        String path = str(a, "path");
        File f = qedgeResolve(path);
        if (f.isDirectory()) return fail("目标是目录: " + qedgeShow(path));
        if (f.exists() && !boolArg(a, "overwrite", false)) {
            return fail("目标已存在: " + qedgeShow(path) + "，要覆盖请传 overwrite=true");
        }
        ensureParent(f);
        if (!HttpUtils.downloadSync(url, f.getAbsolutePath())) {
            return fail("下载失败，检查链接是否可访问");
        }
        return done("path", qedgeShow(path), "size", f.length());
    }

    private JSONObject fsUnzip(JSONObject a) throws Exception {
        String zipPath = str(a, "zip_path");
        File zip = qedgeResolve(zipPath);
        if (!zip.exists() || !zip.isFile()) return fail("压缩包不存在: " + qedgeShow(zipPath));
        String destRel = str(a, "dest", "").trim();
        if (destRel.isEmpty()) {
            destRel = qedgeShow(zipPath);
            if (destRel.toLowerCase(Locale.ROOT).endsWith(".zip")) {
                destRel = destRel.substring(0, destRel.length() - 4);
            }
        }
        File dest = qedgeResolve(destRel);
        if (dest.exists()) {
            String[] children = dest.list();
            if (children != null && children.length > 0 && !boolArg(a, "overwrite", false)) {
                return fail("目标目录非空: " + qedgeShow(destRel) + "，要覆盖请传 overwrite=true");
            }
        }
        ZipUtil.unzip(zip.getAbsolutePath(), dest.getAbsolutePath());
        return done("zip", qedgeShow(zipPath), "dest", qedgeShow(destRel));
    }

    private JSONObject fsZip(JSONObject a) throws Exception {
        String path = str(a, "path");
        File src = qedgeResolve(path);
        if (!src.exists()) return fail("不存在: " + qedgeShow(path));
        if (qedgeIsRoot(src)) return fail("不能打包 QEdge 根目录");
        String zipRel = str(a, "zip_path", "").trim();
        if (zipRel.isEmpty()) zipRel = qedgeShow(path) + ".zip";
        File zip = qedgeResolve(zipRel);
        String srcPath = src.getCanonicalPath();
        String zipPath = zip.getCanonicalPath();
        if (src.isDirectory() && zipPath.startsWith(srcPath + File.separator)) {
            return fail("压缩包不能放在要打包的目录里，请换一个 zip_path");
        }
        if (zip.exists() && !boolArg(a, "overwrite", false)) {
            return fail("压缩包已存在: " + qedgeShow(zipRel) + "，要覆盖请传 overwrite=true");
        }
        if (zip.isDirectory()) return fail("目标是目录，zip_path 需要是文件路径: " + qedgeShow(zipRel));
        ensureParent(zip);
        FileOutputStream os = new FileOutputStream(zip);
        try {
            ZipUtil.toZip(srcPath, os, true);
        } finally {
            try {
                os.close();
            } catch (IOException ignored) {
            }
        }
        JSONObject out = done("source", qedgeShow(path), "zip", qedgeShow(zipRel));
        put(out, "size", zip.length());
        return out;
    }

    /** 提醒持久化配置：键是提醒 id，值是 {at, peer, type, text} */
    private static final String REMIND_CONFIG = "ai_remind";

    /** 定时提醒：到点在当前会话发一条消息，并持久化，进程重启后仍会补排 */
    private JSONObject remind(JSONObject a) throws Exception {
        MsgData msg = CURRENT_MESSAGE.get();
        if (msg == null) return fail("缺少消息上下文，无法确定提醒发到哪里");
        int seconds = intArg(a, "seconds", 60);
        if (seconds < 10 || seconds > 86400) return fail("提醒秒数范围 10-86400");
        String text = str(a, "text", "").trim();
        if (text.isEmpty()) return fail("text 不能为空");
        if (text.length() > 500) text = text.substring(0, 500);
        long at = System.currentTimeMillis() + seconds * 1000L;
        String key = "r" + at + "_" + Integer.toHexString(text.hashCode());
        saveReminder(key, at, msg.peerUin, msg.type, text);
        scheduleReminder(key, at, msg.peerUin, msg.type, text);
        return done("seconds", seconds, "text", text, "at", fsTime(at));
    }

    private void saveReminder(String key, long at, String peer, int chatType, String text) {
        JSONObject record = new JSONObject();
        put(record, "at", at);
        put(record, "peer", peer);
        put(record, "type", chatType);
        put(record, "text", text);
        try {
            api.putString(REMIND_CONFIG, key, record.toString());
        } catch (Throwable e) {
            LogUtils.e("FunctionCalling", "保存提醒失败: " + e.getMessage());
        }
    }

    private void scheduleReminder(final String key, long at, final String peer,
                                  final int chatType, final String text) {
        long delay = Math.max(0L, at - System.currentTimeMillis());
        api.scheduleTimer(delay, 0, () -> {
            try {
                api.sendMsg(peer, text, chatType);
            } catch (Throwable e) {
                LogUtils.e("FunctionCalling", "remind 发送失败: " + e.getMessage());
            } finally {
                try {
                    api.remove(REMIND_CONFIG, key);
                } catch (Throwable ignored) {
                }
            }
        });
    }

    /** 进程重启后把还没到期的提醒重新排进定时器（已过期的直接丢弃） */
    public void restoreReminders() {
        try {
            Map<String, Object> saved = api.getConfigMap(REMIND_CONFIG);
            if (saved == null || saved.isEmpty()) return;
            long now = System.currentTimeMillis();
            for (Map.Entry<String, Object> entry : saved.entrySet()) {
                String key = entry.getKey();
                JSONObject record;
                try {
                    record = new JSONObject(String.valueOf(entry.getValue()));
                } catch (Throwable e) {
                    api.remove(REMIND_CONFIG, key);
                    continue;
                }
                long at = record.optLong("at", 0L);
                String peer = record.optString("peer", "");
                int type = record.optInt("type", 1);
                String text = record.optString("text", "");
                if (at <= now || peer.isEmpty() || text.isEmpty()) {
                    api.remove(REMIND_CONFIG, key);
                    continue;
                }
                scheduleReminder(key, at, peer, type, text);
            }
        } catch (Throwable e) {
            LogUtils.e("FunctionCalling", "恢复提醒失败: " + e.getMessage());
        }
    }

    private static File qedgeRoot() throws IOException {
        String base = HostInfo.getModuleDataPath();
        if (base == null || base.trim().isEmpty()) {
            base = QQCurrentEnv.getHostPath() + "QEdge/";
        }
        File dir = new File(base);
        if (!dir.exists()) dir.mkdirs();
        return dir.getCanonicalFile();
    }

    /** 把相对路径解析到 QEdge 根目录内，越界直接抛异常 */
    private static File qedgeResolve(String path) throws IOException {
        File root = qedgeRoot();
        String rel = path == null ? "" : path.trim().replace('\\', '/');
        while (rel.startsWith("/")) rel = rel.substring(1);
        if (rel.startsWith("QEdge/")) rel = rel.substring("QEdge/".length());
        File f = rel.isEmpty() ? root : new File(root, rel);
        f = f.getCanonicalFile();
        if (!isUnder(root, f)) {
            throw new SecurityException("路径越界，只能操作 QEdge 目录（含子目录）: " + path);
        }
        return f;
    }

    private static boolean qedgeIsRoot(File f) throws IOException {
        return f.getCanonicalPath().equals(qedgeRoot().getCanonicalPath());
    }

    private static String qedgeShow(String path) throws IOException {
        File f = qedgeResolve(path);
        String rootPath = qedgeRoot().getPath();
        String p = f.getPath();
        if (p.equals(rootPath)) return "/";
        String rel = p.substring(rootPath.length());
        return rel.startsWith(File.separator) ? rel.substring(1) : rel;
    }

    private static byte[] qedgeReadAll(File f) throws IOException {
        FileInputStream is = new FileInputStream(f);
        try {
            long len = f.length();
            byte[] buf = new byte[(int) len];
            int off = 0;
            while (off < buf.length) {
                int n = is.read(buf, off, buf.length - off);
                if (n < 0) break;
                off += n;
            }
            return off == buf.length ? buf : Arrays.copyOf(buf, off);
        } finally {
            is.close();
        }
    }

    private static boolean qedgeLooksBinary(byte[] bytes) {
        int n = Math.min(bytes.length, 4096);
        for (int i = 0; i < n; i++) {
            if (bytes[i] == 0) return true;
        }
        return false;
    }

    private static int qedgeDeleteRecursive(File f) {
        if (f == null || !f.exists()) return 0;
        if (f.isDirectory()) {
            File[] children = f.listFiles();
            int count = 0;
            if (children != null) {
                for (File child : children) count += qedgeDeleteRecursive(child);
            }
            return count + (f.delete() ? 1 : 0);
        }
        return f.delete() ? 1 : 0;
    }

    private static int qedgeCopyRecursive(File src, File dst) throws IOException {
        if (src.isDirectory()) {
            if (!dst.exists() && !dst.mkdirs()) throw new IOException("创建目录失败: " + dst.getName());
            File[] children = src.listFiles();
            int count = 0;
            if (children != null) {
                for (File child : children) {
                    count += qedgeCopyRecursive(child, new File(dst, child.getName()));
                }
            }
            return count;
        }
        ensureParent(dst);
        FileInputStream is = new FileInputStream(src);
        try {
            FileOutputStream os = new FileOutputStream(dst);
            try {
                byte[] buf = new byte[8192];
                int n;
                while ((n = is.read(buf)) > 0) os.write(buf, 0, n);
                os.flush();
            } finally {
                os.close();
            }
        } finally {
            is.close();
        }
        return 1;
    }

    private static String fsTime(long millis) {
        return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).format(new Date(millis));
    }

    private static JSONObject fail(String message) {
        JSONObject out = new JSONObject();
        put(out, "ok", false);
        put(out, "error", message == null ? "未知错误" : message);
        return out;
    }

    // ---------------------------------------------------------------- 参数读取

    private static String str(JSONObject args, String key) {
        return str(args, key, "");
    }

    private static String str(JSONObject args, String key, String def) {
        if (args == null) {
            return def;
        }
        String value = args.optString(key, def);
        return value != null ? value : def;
    }

    private static long longArg(JSONObject args, String key, long def) {
        return args != null ? args.optLong(key, def) : def;
    }

    private static int intArg(JSONObject args, String key, int def) {
        return args != null ? args.optInt(key, def) : def;
    }

    private static boolean boolArg(JSONObject args, String key, boolean def) {
        return args != null ? args.optBoolean(key, def) : def;
    }

    private static String requirePath(JSONObject args, String key) {
        String path = str(args, key);
        if (path.isEmpty()) {
            throw new IllegalArgumentException("缺少参数: " + key);
        }
        return path;
    }

    private static String safeStr(String value) {
        return value != null ? value : "";
    }

    private static String asString(Object value) {
        return value != null ? String.valueOf(value) : "";
    }

    private static String safeString(ValueSupplier supplier) {
        try {
            return safeStr(supplier.get());
        } catch (Throwable e) {
            return "";
        }
    }

    private Map<String, Object> safeConfigMap(String config) {
        try {
            Map<String, Object> map = api.getConfigMap(config);
            return map != null ? map : new LinkedHashMap<>();
        } catch (Throwable e) {
            return new LinkedHashMap<>();
        }
    }

    private interface ValueSupplier {
        String get() throws Throwable;
    }

    // ---------------------------------------------------------------- JSON 辅助

    private static JSONObject put(JSONObject object, String key, Object value) {
        try {
            object.put(key, value == null ? JSONObject.NULL : value);
        } catch (JSONException e) {
            throw new RuntimeException(e);
        }
        return object;
    }

    private static JSONArray put(JSONArray array, Object value) {
        array.put(value == null ? JSONObject.NULL : value);
        return array;
    }

    // ---------------------------------------------------------------- 工具定义

    private static final class Tool {
        private final String name;
        private final String desc;
        private final JSONObject props = new JSONObject();
        private final JSONArray required = new JSONArray();

        Tool(String name, String desc) {
            this.name = name;
            this.desc = desc;
        }

        Tool arg(String name, String type, String desc) {
            put(props, name, property(type, desc));
            put(required, name);
            return this;
        }

        Tool optional(String name, String type, String desc) {
            put(props, name, property(type, desc));
            return this;
        }

        private static JSONObject property(String type, String desc) {
            JSONObject prop = new JSONObject();
            put(prop, "type", type);
            put(prop, "description", desc);
            return prop;
        }

        JSONObject build() {
            JSONObject parameters = new JSONObject();
            put(parameters, "type", "object");
            put(parameters, "properties", props);
            put(parameters, "required", required);

            JSONObject function = new JSONObject();
            put(function, "name", name);
            put(function, "description", desc);
            put(function, "parameters", parameters);

            JSONObject tool = new JSONObject();
            put(tool, "type", "function");
            put(tool, "function", function);
            return tool;
        }
    }

    private static void def(Tool tool) {
        DEFINITIONS.put(tool.name, tool.build());
    }

    static {
        // ---------------- 发送消息
        def(new Tool("send_private_msg", "给好友发送文本消息；uin 省略时发到当前私聊")
                .optional("uin", "string", "好友QQ号，省略则用当前会话")
                .arg("text", "string", "消息内容，支持 [atUin=QQ号] 语法"));
        def(new Tool("send_group_msg", "给群聊发送文本消息；group 省略时发到当前群")
                .optional("group", "string", "群号，省略则用当前会话")
                .arg("text", "string", "消息内容，支持 [atUin=QQ号] 语法"));
        def(new Tool("send_group_at", "在群里发送一条艾特某人的文本消息；group 省略时发到当前群")
                .optional("group", "string", "群号，省略则用当前会话")
                .arg("uin", "string", "被艾特的QQ号")
                .arg("text", "string", "消息内容"));
        def(new Tool("send_private_image", "给好友发送图片；uin 省略时发到当前私聊")
                .optional("uin", "string", "好友QQ号，省略则用当前会话")
                .arg("path", "string", "本地图片路径或 http 图片链接"));
        def(new Tool("send_group_image", "给群聊发送图片；group 省略时发到当前群")
                .optional("group", "string", "群号，省略则用当前会话")
                .arg("path", "string", "本地图片路径或 http 图片链接"));
        def(new Tool("send_private_voice", "给好友发送语音；uin 省略时发到当前私聊")
                .optional("uin", "string", "好友QQ号，省略则用当前会话")
                .arg("path", "string", "本地语音文件路径或 http 链接"));
        def(new Tool("send_group_voice", "给群聊发送语音；group 省略时发到当前群")
                .optional("group", "string", "群号，省略则用当前会话")
                .arg("path", "string", "本地语音文件路径或 http 链接"));
        def(new Tool("send_private_video", "给好友发送视频；uin 省略时发到当前私聊")
                .optional("uin", "string", "好友QQ号，省略则用当前会话")
                .arg("path", "string", "本地视频路径或 http 链接"));
        def(new Tool("send_group_video", "给群聊发送视频；group 省略时发到当前群")
                .optional("group", "string", "群号，省略则用当前会话")
                .arg("path", "string", "本地视频路径或 http 链接"));
        def(new Tool("send_private_file", "给好友发送文件；uin 省略时发到当前私聊")
                .optional("uin", "string", "好友QQ号，省略则用当前会话")
                .arg("path", "string", "本地文件路径或 http 链接"));
        def(new Tool("send_group_file", "给群聊发送文件；group 省略时发到当前群")
                .optional("group", "string", "群号，省略则用当前会话")
                .arg("path", "string", "本地文件路径或 http 链接"));
        def(new Tool("send_private_card", "给好友发送卡片（Ark 卡片 JSON 字符串）；uin 省略时发到当前私聊")
                .optional("uin", "string", "好友QQ号，省略则用当前会话")
                .arg("card", "string", "Ark 卡片 JSON 字符串"));
        def(new Tool("send_group_card", "给群聊发送卡片（Ark 卡片 JSON 字符串）；group 省略时发到当前群")
                .optional("group", "string", "群号，省略则用当前会话")
                .arg("card", "string", "Ark 卡片 JSON 字符串"));
        def(new Tool("send_private_reply", "给好友发送引用回复；uin 省略时发到当前私聊")
                .optional("uin", "string", "好友QQ号，省略则用当前会话")
                .arg("msg_id", "number", "被引用消息的 msgId")
                .arg("text", "string", "回复内容"));
        def(new Tool("send_group_reply", "在群里发送引用回复；group 省略时发到当前群")
                .optional("group", "string", "群号，省略则用当前会话")
                .arg("msg_id", "number", "被引用消息的 msgId")
                .arg("text", "string", "回复内容"));
        def(new Tool("recall_private_msg", "撤回好友消息")
                .arg("uin", "string", "好友QQ号")
                .arg("msg_id", "number", "消息 msgId"));
        def(new Tool("recall_group_msg", "撤回群消息")
                .arg("group", "string", "群号")
                .arg("msg_id", "number", "消息 msgId"));
        def(new Tool("poke", "戳一戳；target 省略时发到当前会话")
                .optional("target", "string", "群号或好友QQ号，省略则用当前会话")
                .arg("uin", "string", "被戳的QQ号")
                .optional("chat_type", "number", "1=私聊，2=群聊，默认 2"));
        def(new Tool("send_music", "发送音乐卡片；target 省略时发到当前会话")
                .arg("platform", "string", "平台：qq / wy / kg / kw / bd / mg")
                .optional("target", "string", "群号或好友QQ号，省略则用当前会话")
                .arg("title", "string", "歌曲名")
                .optional("desc", "string", "描述")
                .optional("detail_url", "string", "详情页链接")
                .optional("audio", "string", "音频直链")
                .optional("img", "string", "封面图链接")
                .optional("chat_type", "number", "1=私聊，2=群聊，默认 2"));
        def(new Tool("send_bubble_video", "发送泡泡视频；target 省略时发到当前会话")
                .optional("target", "string", "群号或好友QQ号，省略则用当前会话")
                .arg("path", "string", "视频本地路径")
                .optional("chat_type", "number", "1=私聊，2=群聊，默认 1"));
        def(new Tool("send_share_card", "发送 QQ 分享卡（结构化卡片）；group 省略时发到当前群")
                .optional("group", "string", "群号，省略则用当前会话")
                .arg("title", "string", "卡片标题")
                .optional("desc", "string", "卡片描述，空则用标题")
                .optional("prompt", "string", "卡片下方提示文案，空则自动生成「[分享] 标题」")
                .arg("link", "string", "点击跳转链接")
                .arg("cover", "string", "封面图链接"));

        // ---------------- 群管理
        def(new Tool("shut_up_all", "开启或关闭全员禁言")
                .arg("group", "string", "群号")
                .arg("enable", "boolean", "true=开启全员禁言，false=关闭"));
        def(new Tool("shut_up_member", "禁言单个群成员")
                .arg("group", "string", "群号")
                .arg("uin", "string", "成员QQ号")
                .arg("seconds", "number", "禁言秒数"));
        def(new Tool("set_group_admin", "设置或取消群管理员")
                .arg("group", "string", "群号")
                .arg("uin", "string", "成员QQ号")
                .arg("enable", "boolean", "true=设为管理员，false=取消"));
        def(new Tool("kick_member", "踢出群成员")
                .arg("group", "string", "群号")
                .arg("uin", "string", "成员QQ号")
                .optional("block", "boolean", "是否同时拉黑，默认 false"));
        def(new Tool("set_member_title", "设置群成员专属头衔")
                .arg("group", "string", "群号")
                .arg("uin", "string", "成员QQ号")
                .arg("title", "string", "头衔内容，空字符串表示清除"));
        def(new Tool("change_group_name", "修改群名称")
                .arg("group", "string", "群号")
                .arg("name", "string", "新群名"));
        def(new Tool("clock_in", "群打卡")
                .arg("group", "string", "群号"));
        def(new Tool("set_group_shortcut_bar", "设置群快捷栏")
                .arg("group", "string", "群号")
                .arg("name", "string", "快捷栏名称")
                .arg("desc", "string", "描述")
                .arg("link", "string", "跳转链接")
                .arg("cover", "string", "封面图链接"));
        def(new Tool("set_group_location", "设置群地点")
                .arg("group", "string", "群号")
                .arg("location", "string", "地点文本"));

        // ---------------- 资料 / 账号
        def(new Tool("change_my_name", "修改机器人昵称")
                .arg("name", "string", "新昵称"));
        def(new Tool("upload_avatar", "上传并更换机器人头像（本地图片）")
                .arg("path", "string", "本地图片路径"));
        def(new Tool("upload_avatar_url", "通过链接更换机器人头像")
                .arg("url", "string", "图片链接")
                .optional("is_static", "boolean", "是否静态头像，默认 false"));
        def(new Tool("upload_cover", "上传并更换机器人封面（本地图片）")
                .arg("path", "string", "本地图片路径"));
        def(new Tool("upload_troop_avatar", "上传并更换群头像")
                .arg("group", "string", "群号")
                .arg("path", "string", "本地图片路径"));
        def(new Tool("upload_troop_cover", "上传并更换群封面")
                .arg("group", "string", "群号")
                .arg("path", "string", "本地图片路径"));
        def(new Tool("upload_image", "把本地图片上传到QQ图床并返回图片链接")
                .arg("path", "string", "本地图片路径"));
        def(new Tool("add_friend", "添加好友")
                .arg("uin", "string", "目标QQ号")
                .optional("msg", "string", "验证消息")
                .optional("remark", "string", "好友备注"));
        def(new Tool("send_zan", "给好友名片点赞")
                .arg("uin", "string", "好友QQ号")
                .optional("num", "number", "点赞次数，默认 1"));

        // ---------------- 查询
        def(new Tool("get_bot_info", "获取机器人自身信息（QQ号、昵称、UID、插件信息）"));
        def(new Tool("get_current_message", "获取当前触发消息的完整信息"));
        def(new Tool("get_friend_list", "获取好友列表"));
        def(new Tool("is_friend", "判断某个QQ号是否为好友")
                .arg("uin", "string", "QQ号"));
        def(new Tool("get_group_list", "获取机器人已加入的群列表"));
        def(new Tool("get_group_info", "获取群基本信息（群名、群主、机器人的管理权限）")
                .arg("group", "string", "群号"));
        def(new Tool("get_group_member_list", "获取群成员列表")
                .arg("group", "string", "群号"));
        def(new Tool("get_group_member_info", "获取单个群成员信息")
                .arg("group", "string", "群号")
                .arg("uin", "string", "成员QQ号"));
        def(new Tool("search_group_member", "按 QQ号 / 昵称 / 群名片模糊搜索群成员，大群查人优先用它而不是拉全量列表")
                .arg("keyword", "string", "关键词，QQ号可只写一部分")
                .optional("group", "string", "群号，省略则用当前群")
                .optional("max_results", "integer", "最多返回几人，默认 20，上限 50"));
        def(new Tool("get_group_admin_list", "获取群主和管理员列表")
                .arg("group", "string", "群号"));
        def(new Tool("is_group_admin", "判断某个成员是否群主或群管理员")
                .arg("group", "string", "群号")
                .optional("uin", "string", "成员QQ号，缺省为当前消息发送者"));
        def(new Tool("get_forbid_list", "获取群内被禁言的成员列表")
                .arg("group", "string", "群号"));
        def(new Tool("get_group_blacklist", "获取群黑名单")
                .arg("group", "string", "群号"));
        def(new Tool("get_joint_group_list", "获取与某人的共同群列表")
                .arg("uin", "string", "QQ号"));
        def(new Tool("get_abnormal_user_list", "获取群异常成员列表")
                .arg("group", "string", "群号"));
        def(new Tool("get_uid_from_uin", "QQ号转 UID")
                .arg("uin", "string", "QQ号"));
        def(new Tool("get_uin_from_uid", "UID 转 QQ号")
                .arg("uid", "string", "UID"));
        def(new Tool("is_valid_uin", "判断 QQ号 是否有效")
                .arg("uin", "string", "QQ号"));
        def(new Tool("is_valid_uid", "判断 UID 是否有效")
                .arg("uid", "string", "UID"));

        // ---------------- 记忆 / 配置
        def(new Tool("memory_set", "写入一条长期记忆（键值对）")
                .arg("key", "string", "记忆键")
                .arg("value", "string", "记忆内容"));
        def(new Tool("memory_get", "读取一条长期记忆")
                .arg("key", "string", "记忆键"));
        def(new Tool("memory_list", "列出全部长期记忆"));
        def(new Tool("memory_delete", "删除一条长期记忆")
                .arg("key", "string", "记忆键"));
        def(new Tool("config_get", "读取插件配置项")
                .arg("config", "string", "配置文件/命名空间")
                .arg("key", "string", "配置键")
                .optional("default", "string", "缺省值"));
        def(new Tool("config_set", "写入插件配置项")
                .arg("config", "string", "配置文件/命名空间")
                .arg("key", "string", "配置键")
                .arg("value", "string", "配置值"));
        def(new Tool("config_remove", "删除插件配置项")
                .arg("config", "string", "配置文件/命名空间")
                .arg("key", "string", "配置键"));
        def(new Tool("config_list", "列出某个配置文件的全部内容")
                .arg("config", "string", "配置文件/命名空间"));

        // ---------------- AI 内置：联网搜索 / QEdge 文件（与插件的文件工具分开）
        def(new Tool("web_search", "联网搜索实时信息。遇到新闻、价格、版本号、不确定的事实，先搜索再回答，不要凭记忆编造")
                .arg("query", "string", "搜索关键词，尽量具体")
                .optional("count", "integer", "返回条数，1-10，默认 5"));
        def(new Tool("web_fetch", "抓取网页正文并转成纯文本。搜索结果只有摘要，需要读原文时用它")
                .arg("url", "string", "http/https 链接")
                .optional("max_chars", "integer", "最多返回多少字符，默认 20000，上限 100000"));
        def(new Tool("fs_list", "列出 QEdge 目录下的文件/文件夹。path 省略时列根目录")
                .optional("path", "string", "相对 QEdge 目录的路径，例如 data 或 log/ProtoBuffer"));
        def(new Tool("fs_info", "查看 QEdge 目录内文件或目录的类型、大小、修改时间；操作前先用它确认路径")
                .arg("path", "string", "相对 QEdge 目录的路径"));
        def(new Tool("fs_read", "读取 QEdge 目录下的文本文件，默认最多 2 万字，超出会截断；可用 offset 或 tail_lines 分段读大文件")
                .arg("path", "string", "相对 QEdge 目录的文件路径")
                .optional("offset", "integer", "从第几个字符开始读，默认 0（配合返回的 next_offset 续读）")
                .optional("tail_lines", "integer", "只读文件最后 N 行，传了就忽略 offset")
                .optional("max_chars", "integer", "本次最多读取多少字符，默认 20000，上限 200000"));
        def(new Tool("fs_search", "在 QEdge 目录内按文件名搜索，in_content=true 时同时搜文本内容")
                .arg("keyword", "string", "关键词，不区分大小写")
                .optional("path", "string", "搜索起点，相对 QEdge 目录，默认根目录")
                .optional("in_content", "boolean", "是否搜索文件内容，默认 false；只搜 1MB 以下文本")
                .optional("max_results", "integer", "最多返回条数，默认 50，上限 200"));
        def(new Tool("fs_write", "在 QEdge 目录新建或覆盖写入文本文件，父目录不存在会自动创建；append=true 时追加")
                .arg("path", "string", "相对 QEdge 目录的文件路径")
                .arg("content", "string", "要写入的文本内容")
                .optional("append", "boolean", "是否追加，默认 false（覆盖）"));
        def(new Tool("fs_edit", "在 QEdge 文本文件里按原文精准替换，适合改大文件，不必整篇重写")
                .arg("path", "string", "相对 QEdge 目录的文件路径")
                .arg("old_text", "string", "要替换的原文，必须和文件内容完全一致")
                .arg("new_text", "string", "替换成的新内容，空字符串表示删除")
                .optional("replace_all", "boolean", "是否替换全部匹配，默认 false；有多处匹配时必须显式传 true"));
        def(new Tool("fs_mkdir", "在 QEdge 目录创建目录（含多级父目录），已存在则直接返回成功")
                .arg("path", "string", "相对 QEdge 目录的目录路径"));
        def(new Tool("fs_delete", "删除 QEdge 目录内的文件或目录；删除非空目录必须 recursive=true")
                .arg("path", "string", "相对 QEdge 目录的路径")
                .optional("recursive", "boolean", "是否递归删除非空目录，默认 false"));
        def(new Tool("fs_rename", "重命名或移动 QEdge 目录内的文件/目录，目标已存在时会拒绝")
                .arg("path", "string", "原路径，相对 QEdge 目录")
                .arg("new_path", "string", "新路径，同样相对 QEdge 目录"));
        def(new Tool("fs_copy", "复制 QEdge 目录内的文件或整个目录到新位置，目标已存在时会拒绝")
                .arg("path", "string", "原路径，相对 QEdge 目录")
                .arg("new_path", "string", "新路径，同样相对 QEdge 目录"));
        def(new Tool("fs_download", "把网络文件下载到 QEdge 目录，例如下载图片后再发送")
                .arg("url", "string", "http/https 直链")
                .arg("path", "string", "保存路径，相对 QEdge 目录，需含文件名")
                .optional("overwrite", "boolean", "目标已存在时是否覆盖，默认 false"));
        def(new Tool("fs_unzip", "解压 zip 到 QEdge 目录内的子目录")
                .arg("zip_path", "string", "压缩包路径，相对 QEdge 目录")
                .optional("dest", "string", "解压目标目录，默认与压缩包同名（去掉 .zip）")
                .optional("overwrite", "boolean", "目标目录非空时是否继续，默认 false"));
        def(new Tool("fs_zip", "把 QEdge 目录内的文件或整个目录打包成 zip")
                .arg("path", "string", "要打包的文件或目录，相对 QEdge 目录")
                .optional("zip_path", "string", "输出压缩包路径，相对 QEdge 目录；默认在原路径后加 .zip")
                .optional("overwrite", "boolean", "压缩包已存在时是否覆盖，默认 false"));
        def(new Tool("remind", "定时提醒：到指定秒数后在当前会话发一条消息。提醒会持久化，QQ 重启后未到期的仍会补发")
                .arg("seconds", "integer", "多少秒后提醒，范围 10-86400")
                .arg("text", "string", "提醒内容"));

        // ---------------- 网络 / 工具
        def(new Tool("http_get", "发起 HTTP GET 请求并返回响应文本")
                .arg("url", "string", "请求地址"));
        def(new Tool("http_post", "发起 HTTP POST 请求并返回响应文本")
                .arg("url", "string", "请求地址")
                .arg("body", "string", "请求体")
                .optional("content_type", "string", "Content-Type，缺省为表单"));
        def(new Tool("download_file", "下载文件到插件 data 目录")
                .arg("url", "string", "文件地址")
                .arg("save_path", "string", "相对插件 data 目录的保存路径"));
        def(new Tool("random_int", "生成随机整数（含边界）")
                .arg("min", "number", "最小值")
                .arg("max", "number", "最大值"));
        def(new Tool("random_string", "生成随机字符串")
                .arg("length", "number", "长度"));
        def(new Tool("format_time", "格式化时间戳")
                .optional("timestamp", "number", "毫秒时间戳，缺省为当前时间")
                .optional("format", "string", "格式，默认 yyyy-MM-dd HH:mm:ss"));
        def(new Tool("now", "获取当前时间（毫秒、秒、格式化文本）"));
        def(new Tool("base64_encode", "Base64 编码")
                .arg("text", "string", "原文"));
        def(new Tool("base64_decode", "Base64 解码")
                .arg("text", "string", "Base64 文本"));
        def(new Tool("url_encode", "URL 编码")
                .arg("text", "string", "原文"));
        def(new Tool("url_decode", "URL 解码")
                .arg("text", "string", "编码后的文本"));
        def(new Tool("get_image_type", "识别图片文件的真实格式")
                .arg("path", "string", "相对插件目录的图片路径"));
        def(new Tool("extract_audio", "从视频中提取音频到插件 data 目录")
                .arg("video_path", "string", "视频文件路径")
                .arg("audio_path", "string", "相对插件 data 目录的音频保存路径"));
        def(new Tool("mp3_to_silk", "把 mp3 直链转成 QQ 语音用的 silk 文件并下载到本地，返回 silk_path。"
                + "silk 安卓/iOS/PC 都能播放，QQ 上还能识别出文字；直接用 mp3 只有安卓能播、识别不出文字。"
                + "转换失败返回 ok:false，此时不要重试，直接用原 mp3 链接发语音")
                .arg("audio_url", "string", "mp3 直链"));
        def(new Tool("list_tts_voices", "查可用音色（共近 200 个），只返回 id/name/category。"
                + "用户想指定音色、或换一种声音时先调它，把音色名列给用户挑")
                .optional("keyword", "string", "按音色名或分类过滤，例如「女」「讲故事」「萝莉」，不传返回前 30 个")
                .optional("limit", "integer", "最多返回多少个，默认 30，上限 100"));
        def(new Tool("text_to_speech", "把一段文字合成为语音，并自动转成 QQ 语音用的 silk 文件，返回 silk_path（不会自动发送）。"
                + "要发到群里/私聊就调 send_group_voice / send_private_voice，path 直接填 silk_path")
                .arg("text", "string", "要念的文本，越短越自然（20 字以内最佳）")
                .optional("voice", "string", "音色名或音色 id，例如「熊猫人」，不传用默认甜妹音色"));
        def(new Tool("generate_image", "按文字描述生成一张图片（AI 绘画）。提交后立即返回 task_id，不会阻塞对话；"
                + "系统会先替你在当前会话发一句「我开始画图啦」，出图后系统会再叫你一次，让你审核图片并决定是否发送。"
                + "提交成功后这段对话里不要再重复调用本工具，也不要说图已经画好了")
                .arg("prompt", "string", "画面描述，写清楚主体、风格、构图，例如「一只橘猫坐在窗台上，水彩风」")
                .optional("ratio", "string", "图片比例：1:1 / 3:4 / 4:3 / 9:16 / 16:9，默认 1:1"));

        // ---------------- 表情包
        def(new Tool("save_emo", "把一张表情收藏进表情包，并记录描述和类型（描述必填，以后就靠它检索）。"
                + "用户发了有意思的图、或想以后常用某个表情时调用")
                .arg("path", "string", "本地图片路径或图片链接")
                .arg("desc", "string", "表情描述：画面内容 + 情绪，例如「猫猫大笑 哈哈哈」「狗头无语 就这」")
                .optional("type", "string", "类型：开心 / 无语 / 生气 / 卖萌 / 惊讶 / 嘲讽 等，默认 其他"));
        def(new Tool("del_emo", "从表情包里删除一个表情，同时删掉它的描述数据。desc 和 path 至少给一个")
                .optional("desc", "string", "按描述定位要删的表情")
                .optional("path", "string", "按路径定位（本地路径或图片链接）")
                .optional("type", "string", "配合 desc 限定类型"));
        def(new Tool("list_emo", "查看表情库（只列出存过描述的表情），返回描述和类型，不会返回图片")
                .optional("keyword", "string", "按描述 / 类型关键词过滤")
                .optional("type", "string", "按类型过滤"));
        def(new Tool("send_emo", "用表情包回应：按描述或类型在表情库里挑一张，以表情形式（小图）发到当前会话")
                .optional("desc", "string", "描述关键词，例如「猫猫大笑」")
                .optional("type", "string", "类型，例如 开心 / 无语")
                .optional("target", "string", "群号或好友QQ号，缺省为当前会话")
                .optional("chat_type", "number", "1=私聊，2=群聊，缺省跟当前会话"));

        // ---------------- 上下文豁免
        NO_CONTEXT.addAll(definitionsOf(
                "get_bot_info", "get_current_message", "get_friend_list", "is_friend",
                "get_group_list", "get_group_info", "get_group_member_list", "get_group_member_info",
                "search_group_member",
                "get_group_admin_list", "is_group_admin", "get_forbid_list", "get_group_blacklist",
                "get_joint_group_list", "get_abnormal_user_list", "get_uid_from_uin", "get_uin_from_uid",
                "is_valid_uin", "is_valid_uid",
                "memory_set", "memory_get", "memory_list", "memory_delete",
                "config_get", "config_set", "config_remove", "config_list",
                "web_search", "web_fetch",
                "fs_list", "fs_info", "fs_read", "fs_write", "fs_edit", "fs_search",
                "fs_mkdir", "fs_delete", "fs_rename", "fs_copy", "fs_download", "fs_unzip", "fs_zip",
                "http_get", "http_post", "download_file",
                "random_int", "random_string", "format_time", "now",
                "base64_encode", "base64_decode", "url_encode", "url_decode",
                "get_image_type", "extract_audio", "mp3_to_silk",
                "list_tts_voices", "text_to_speech",
                "save_emo", "del_emo", "list_emo", "send_emo"
        ));

        // ---------------- 管理权限
        ADMIN_ONLY.addAll(definitionsOf(
                "shut_up_all", "shut_up_member", "set_group_admin", "kick_member",
                "set_member_title", "change_group_name", "clock_in",
                "set_group_shortcut_bar", "set_group_location",
                "change_my_name", "upload_avatar", "upload_avatar_url", "upload_cover",
                "upload_troop_avatar", "upload_troop_cover", "add_friend",
                "fs_list", "fs_info", "fs_read", "fs_write", "fs_edit", "fs_search",
                "fs_mkdir", "fs_delete", "fs_rename", "fs_copy", "fs_download", "fs_unzip", "fs_zip"
        ));
    }

    private static List<String> definitionsOf(String... names) {
        return new ArrayList<>(java.util.Arrays.asList(names));
    }
}
