package me.lengyu.qedge.plugin.bean;

/**
 * @Author 冷雨
 * @Description 入群申请 / 邀请入群待审批事件数据
 */
public class JoinRequestData {

    public final String groupUin;
    public final String groupName;
    /** 审批用序列号，同意/拒绝时传给 handleTroopJoinRequest */
    public final long seq;
    /** REQUESTJOINNEEDADMINISTRATORPASS=主动申请加群, INVITEDNEEDADMINISTRATORPASS=邀请入群待审核 */
    public final String type;
    /** 申请人 uid（邀请入群时为被邀请人） */
    public final String applicantUid;
    /** 申请人 uin，解析失败时为空串 */
    public final String applicantUin;
    public final String applicantNick;
    /** 申请人 QQ 等级，资料卡没拉到时为 0 */
    public final int applicantLevel;
    /** 邀请人 uid，主动申请时为 null */
    public final String inviterUid;
    public final String inviterNick;
    /** 申请理由 / 验证答案 */
    public final String postScript;
    /** 申请时间（秒） */
    public final long applyTime;
    public final String desc;

    public JoinRequestData(String groupUin, String groupName, long seq, String type, String applicantUid, String applicantUin,
                           String applicantNick, int applicantLevel, String inviterUid, String inviterNick, String postScript, long applyTime) {
        this.groupUin = groupUin;
        this.groupName = groupName;
        this.seq = seq;
        this.type = type;
        this.applicantUid = applicantUid;
        this.applicantUin = applicantUin;
        this.applicantNick = applicantNick;
        this.applicantLevel = applicantLevel;
        this.inviterUid = inviterUid;
        this.inviterNick = inviterNick;
        this.postScript = postScript;
        this.applyTime = applyTime;
        this.desc = "INVITEDNEEDADMINISTRATORPASS".equals(type) ? "邀请入群待审核" : "申请加群";
    }

    public String getGroupUin() {
        return groupUin;
    }

    public String getGroupName() {
        return groupName;
    }

    public long getSeq() {
        return seq;
    }

    public String getType() {
        return type;
    }

    public String getApplicantUid() {
        return applicantUid;
    }

    public String getApplicantUin() {
        return applicantUin;
    }

    public String getApplicantNick() {
        return applicantNick;
    }

    public int getApplicantLevel() {
        return applicantLevel;
    }

    public String getInviterUid() {
        return inviterUid;
    }

    public String getInviterNick() {
        return inviterNick;
    }

    public String getPostScript() {
        return postScript;
    }

    public long getApplyTime() {
        return applyTime;
    }

    public String getDesc() {
        return desc;
    }

    @Override
    public String toString() {
        return "JoinRequestData{groupUin='" + groupUin + "', groupName='" + groupName + "', seq=" + seq
                + ", type=" + type + ", applicantUid='" + applicantUid + "', applicantUin='" + applicantUin
                + "', applicantNick='" + applicantNick + "', applicantLevel=" + applicantLevel + ", inviterUid='" + inviterUid + "', inviterNick='"
                + inviterNick + "', postScript='" + postScript + "', applyTime=" + applyTime + '}';
    }
}
