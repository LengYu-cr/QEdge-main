package com.tencent.mobileqq.highway.protocol;

import com.tencent.mobileqq.pb.ByteStringMicro;
import com.tencent.mobileqq.pb.MessageMicro;
import com.tencent.mobileqq.pb.PBBytesField;
import com.tencent.mobileqq.pb.PBField;
import com.tencent.mobileqq.pb.PBUInt32Field;

public final class Bdh_extinfo {

    public static final class CommFileExtReq extends MessageMicro<CommFileExtReq> {
        public PBUInt32Field uint32_action_type = PBField.initUInt32(0);
        public PBBytesField bytes_uuid = PBField.initBytes(ByteStringMicro.EMPTY);
    }

    public static final class CommFileExtRsp extends MessageMicro<CommFileExtRsp> {
        public PBUInt32Field uint32_action_type = PBField.initUInt32(0);
        public PBBytesField bytes_download_url = PBField.initBytes(ByteStringMicro.EMPTY);
    }

    public static final class UploadPicExtInfo extends MessageMicro<UploadPicExtInfo> {
        public PBBytesField bytes_uuid = PBField.initBytes(ByteStringMicro.EMPTY);
        public PBBytesField bytes_download_url = PBField.initBytes(ByteStringMicro.EMPTY);
    }
}
