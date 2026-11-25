package com.tencent.mobileqq.profilecard.api;

import com.tencent.mobileqq.data.Card;
import com.tencent.mobileqq.data.ContactCard;
import mqq.app.api.IRuntimeService;

public interface IProfileDataService extends IRuntimeService {
    ContactCard getContactCardByMobileNo(String str, boolean z);

    Card getProfileCard(String str, boolean z);

    Card getProfileCardFromCache(String str);

    boolean saveContactCard(ContactCard contactCard);

    boolean saveProfileCard(Card card);
}
