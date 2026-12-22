package me.lengyu.qedge.coldrain.features;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import me.lengyu.qedge.coldrain.ColdRainCore;
import me.lengyu.qedge.coldrain.ColdRainFeature;
import me.lengyu.qedge.common.ModuleScope;
import me.lengyu.qedge.plugin.bean.MsgData;
import me.lengyu.qedge.utils.qq.FriendTool;

/**
 * @Author 冷雨
 * @Description 代管功能：增删本群/全局代管、查看代管列表
 *
 * 数据与 ColdRainScreen 完全一致：
 *   全局代管 -> global_admins（逗号分隔）
 *   本群代管 -> group_admins_<群号>（逗号分隔）
 * 权限：
 *   全局代管只能机器人自己增删；
 *   本群代管由主人/全局代管增删（本群代管自己不能增删）。
 */
public class AdminManageFeature implements ColdRainFeature {

    private static final String CMD_MENU = "代管菜单";
    private static final String CMD_MENU_ALT = "代管功能";
    private static final String CMD_ADD_GROUP = "添加本群代管";
    private static final String CMD_DEL_GROUP = "删除本群代管";
    private static final String CMD_ADD_GLOBAL = "添加全局代管";
    private static final String CMD_DEL_GLOBAL = "删除全局代管";
    private static final String CMD_LIST_GROUP = "本群代管列表";
    private static final String CMD_LIST_GLOBAL = "全局代管列表";

    /** 指令后面直接写的 QQ 号；@ 成员走 msgData.atList */
    private static final Pattern P_QQ = Pattern.compile("\\d{5,12}");

    @Override
    public boolean shouldHandle(MsgData msgData) {
        String text = normalize(msgData.msg);
        return text.equals(CMD_MENU) || text.equals(CMD_MENU_ALT)
                || text.startsWith(CMD_ADD_GROUP)
                || text.startsWith(CMD_DEL_GROUP)
                || text.startsWith(CMD_ADD_GLOBAL)
                || text.startsWith(CMD_DEL_GLOBAL)
                || text.equals(CMD_LIST_GROUP)
                || text.equals(CMD_LIST_GLOBAL);
    }

    @Override
    public void handle(MsgData msgData, ColdRainCore core) {
        ModuleScope.launchIOJava("AdminManage", () -> {
            try {
                dispatch(msgData, core);
            } catch (Throwable e) {
                core.reply(msgData, "代管操作失败：" + e);
            }
        });
    }

    private void dispatch(MsgData msgData, ColdRainCore core) {
        String text = normalize(msgData.msg);
        boolean inGroup = msgData.type == 2 && msgData.peerUin != null && !msgData.peerUin.isEmpty();
        String myUin = core.getMyUin();
        boolean self = isSelf(msgData, myUin);
        int level = core.aiPermissionLevel(msgData);

        if (text.equals(CMD_MENU) || text.equals(CMD_MENU_ALT)) {
            core.reply(msgData, menuText());
            return;
        }

        // ---------- 列表 ----------
        if (text.equals(CMD_LIST_GLOBAL)) {
            if (!self && level < 2) return;
            List<String> admins = readList(core.getGlobalAdmins());
            core.reply(msgData, admins.isEmpty()
                    ? "全局代管：未设置"
                    : "全局代管（" + admins.size() + "）：\n" + String.join("，", admins));
            return;
        }

        if (text.equals(CMD_LIST_GROUP)) {
            if (!inGroup) {
                core.reply(msgData, "本群代管列表只能在群聊里查看");
                return;
            }
            if (!self && level < 1) return;
            List<String> admins = readList(core.getGroupAdmins(msgData.peerUin));
            core.reply(msgData, admins.isEmpty()
                    ? "本群代管：未设置"
                    : "本群代管（" + admins.size() + "）：\n" + String.join("，", admins));
            return;
        }

        // ---------- 增删 ----------
        boolean add;
        boolean global;
        if (text.startsWith(CMD_ADD_GLOBAL)) {
            add = true;
            global = true;
        } else if (text.startsWith(CMD_DEL_GLOBAL)) {
            add = false;
            global = true;
        } else if (text.startsWith(CMD_ADD_GROUP)) {
            add = true;
            global = false;
        } else if (text.startsWith(CMD_DEL_GROUP)) {
            add = false;
            global = false;
        } else {
            return;
        }

        if (global) {
            // 全局代管只能机器人自己操作，其它人发的指令直接忽略
            if (!self) return;
        } else {
            if (!inGroup) {
                core.reply(msgData, "本群代管只能在群聊里操作");
                return;
            }
            // 本群代管只能由主人/全局代管操作，其它人直接忽略
            if (!self && level < 2) return;
        }

        List<String> selfTargets = new ArrayList<>();
        List<String> targets = parseUins(msgData, myUin, core.resolveSenderUin(msgData), selfTargets);
        if (targets.isEmpty()) {
            if (!selfTargets.isEmpty()) {
                core.reply(msgData, "不能对自己操作：被添加或被删除的代管只能是别人");
            } else {
                core.reply(msgData, "没识别到 QQ 号，请 @ 成员，或在指令后直接写 QQ 号\n例如：" + (add ? "添加" : "删除")
                        + (global ? "全局代管" : "本群代管") + " 123456");
            }
            return;
        }

        String listKey = global ? "global_admins" : "group_admins_" + msgData.peerUin;
        List<String> admins = readList(core.getConfigString(listKey, ""));

        List<String> changed = new ArrayList<>();
        List<String> skipped = new ArrayList<>();
        for (String uin : targets) {
            if (add) {
                if (admins.contains(uin)) {
                    skipped.add(uin);
                } else {
                    admins.add(uin);
                    changed.add(uin);
                }
            } else {
                if (admins.remove(uin)) {
                    changed.add(uin);
                } else {
                    skipped.add(uin);
                }
            }
        }

        // 删空后清掉配置项，页面上的「本群代管」条目也会一起消失
        if (admins.isEmpty()) {
            core.removeConfig(listKey);
        } else {
            core.setConfigString(listKey, String.join(",", admins));
        }

        String scope = global ? "全局代管" : "本群代管";
        StringBuilder sb = new StringBuilder();
        if (!changed.isEmpty()) {
            sb.append(add ? "已添加" : "已删除").append(scope).append("：")
                    .append(String.join("，", changed));
        }
        if (!skipped.isEmpty()) {
            if (sb.length() > 0) sb.append("\n");
            sb.append(add ? "已在列表中，跳过：" : "不在列表中，跳过：")
                    .append(String.join("，", skipped));
        }
        if (sb.length() == 0) {
            sb.append("没有改动");
        }
        sb.append("\n当前").append(scope).append("：")
                .append(admins.isEmpty() ? "未设置" : String.join("，", admins));
        core.reply(msgData, sb.toString());
    }

    /** 去掉开头 @机器人 的部分，允许「@机器人 添加本群代管 @成员」这种写法 */
    private static String normalize(String raw) {
        String text = raw == null ? "" : raw.trim();
        while (text.startsWith("@")) {
            int space = text.indexOf(' ');
            if (space < 0) break;
            text = text.substring(space + 1).trim();
        }
        return text;
    }

    /** 机器人自己：自己发出的消息（sendType==1）或发送者就是本机号 */
    private static boolean isSelf(MsgData msgData, String myUin) {
        if (msgData.sendType == 1) return true;
        return myUin != null && !myUin.isEmpty() && myUin.equals(msgData.userUin);
    }

    /**
     * 取指令里的目标 QQ：优先 @ 的成员，再补指令里直接写的数字。
     * 过滤机器人自己、操作者自己、非法号、重复项，保持出现顺序。
     * 被过滤掉的「自己」记进 selfTargets，用来回「不能对自己操作」。
     */
    private static List<String> parseUins(MsgData msgData, String myUin, String operatorUin, List<String> selfTargets) {
        List<String> out = new ArrayList<>();
        if (msgData.atList != null) {
            for (String uin : msgData.atList) {
                addUin(out, uin, myUin, operatorUin, selfTargets);
            }
        }
        Matcher m = P_QQ.matcher(msgData.msg);
        while (m.find()) {
            addUin(out, m.group(), myUin, operatorUin, selfTargets);
        }
        return out;
    }

    private static void addUin(List<String> out, String uin, String myUin, String operatorUin, List<String> selfTargets) {
        if (!FriendTool.isValidUin(uin)) return;
        if ((myUin != null && !myUin.isEmpty() && myUin.equals(uin))
                || (operatorUin != null && !operatorUin.isEmpty() && operatorUin.equals(uin))) {
            if (!selfTargets.contains(uin)) selfTargets.add(uin);
            return;
        }
        if (!out.contains(uin)) out.add(uin);
    }

    /** 与 ColdRainCore.matchesAdminList 相同的分隔符规则 */
    private static List<String> readList(String raw) {
        List<String> out = new ArrayList<>();
        if (raw == null || raw.isEmpty()) return out;
        for (String s : raw.split("[,，、;；\\s]+")) {
            if (FriendTool.isValidUin(s) && !out.contains(s)) out.add(s);
        }
        return out;
    }

    private static String menuText() {
        return "代管功能：\n"
                + CMD_ADD_GROUP + " @成员 / QQ号\n"
                + CMD_DEL_GROUP + " @成员 / QQ号\n"
                + CMD_ADD_GLOBAL + " @成员 / QQ号\n"
                + CMD_DEL_GLOBAL + " @成员 / QQ号\n"
                + CMD_LIST_GROUP + "\n"
                + CMD_LIST_GLOBAL + "\n\n"
                + "本群代管：主人、全局代管可操作\n"
                + "全局代管：仅机器人自己可操作\n"
                + "不能添加或删除自己，被操作者只能是别人";
    }
}