package com.tencent.mobileqq.data.troop;

public class TroopInfo {
    public String troopuin;
    public String troopNameFromNT;
    public String troopowneruin;
    public long dwGagTimeStamp;
    public long dwGagTimeStamp_me;

    public boolean isTroopOwner(String uin) {
        return true;
    }

    public boolean isTroopAdmin(String uin) {
        return true;
    }

    public long getBlockExpireTime() {
        return 0L;
    }

}
