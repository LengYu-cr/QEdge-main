package com.tencent.mobileqq.transfile;

public class FileMsg {
    public static final int STATUS_SEND_FINISHED = 1003;
    public static final int STATUS_SEND_FAILED = 1005;
    public static final int STATUS_SEND_AND_SAVE_FINISHED = 1008;

    public long uniseq;
    public int errorCode;
    public byte[] bdhExtendInfo;
}
