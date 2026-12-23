package me.lengyu.qedge.plugin.bean;

/**
 * @Author 冷雨
 * @Description 好友申请事件数据
 */
public class FriendRequestData {

    /** 申请人 QQ 号 */
    public final String applicantUin;
    /** 申请人 uid，关系链没解析到时为空串 */
    public final String applicantUid;
    /** 申请人昵称 */
    public final String applicantNick;
    /** 验证消息 */
    public final String message;
    /** 系统消息自带的描述文字，如"xxx请求添加你为好友" */
    public final String describe;
    /** 来源描述（QQ 侧 msg_source），可能为空 */
    public final String source;
    /** 申请来源编号（QQ 侧 src_id），例如 3177/3178 为 ZPlan 来源 */
    public final int srcId;
    /** QQ 等级，资料卡没拉到时为 0 */
    public final int applicantLevel;
    /** QQ 标记为可疑账号 */
    public final boolean suspicious;
    /** 系统消息 msg_type / sub_type，好友申请的 sub_type 实测为 1 或 9 */
    public final int msgType;
    public final int subType;
    /** 申请时间（秒） */
    public final long applyTime;
    /** 该条系统消息的 uniseq */
    public final int uniseq;

    public FriendRequestData(String applicantUin, String applicantUid, String applicantNick, String message, String describe,
                             String source, int srcId, int applicantLevel, boolean suspicious, int msgType, int subType,
                             long applyTime, int uniseq) {
        this.applicantUin = applicantUin;
        this.applicantUid = applicantUid;
        this.applicantNick = applicantNick;
        this.message = message;
        this.describe = describe;
        this.source = source;
        this.srcId = srcId;
        this.applicantLevel = applicantLevel;
        this.suspicious = suspicious;
        this.msgType = msgType;
        this.subType = subType;
        this.applyTime = applyTime;
        this.uniseq = uniseq;
    }

    public String getApplicantUin() {
        return applicantUin;
    }

    public String getApplicantUid() {
        return applicantUid;
    }

    public String getApplicantNick() {
        return applicantNick;
    }

    public String getMessage() {
        return message;
    }

    public String getDescribe() {
        return describe;
    }

    public String getSource() {
        return source;
    }

    public int getSrcId() {
        return srcId;
    }

    public int getApplicantLevel() {
        return applicantLevel;
    }

    public boolean isSuspicious() {
        return suspicious;
    }

    public int getMsgType() {
        return msgType;
    }

    public int getSubType() {
        return subType;
    }

    public long getApplyTime() {
        return applyTime;
    }

    public int getUniseq() {
        return uniseq;
    }

    @Override
    public String toString() {
        return "FriendRequestData{applicantUin='" + applicantUin + "', applicantUid='" + applicantUid + "', applicantNick='"
                + applicantNick + "', message='" + message + "', describe='" + describe + "', source='" + source
                + "', srcId=" + srcId + ", applicantLevel=" + applicantLevel + ", suspicious=" + suspicious
                + ", msgType=" + msgType + ", subType=" + subType + ", applyTime=" + applyTime + ", uniseq=" + uniseq + '}';
    }
}
