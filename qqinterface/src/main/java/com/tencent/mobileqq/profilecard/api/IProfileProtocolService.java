package com.tencent.mobileqq.profilecard.api;

import android.os.Bundle;
import java.util.List;
import mqq.app.api.IRuntimeService;
import mqq.app.api.Service;

@Service(process = {"all"})
public interface IProfileProtocolService extends IRuntimeService, IProfileProtocolConst {
  
    void getProfileDetail(String str, List<Short> list, int i, Bundle bundle);

    void getProfileDetailForEdit();

    void getProfileDetailForLogin();

    void requestProfileCard(Bundle bundle);

    void requestProfileCard(String str, String str2, int i, long j, byte b, long j2, long j3, byte[] bArr, String str3, long j4, int i2, byte[] bArr2, byte b2);

    void setProfileDetail(Bundle bundle);
}
