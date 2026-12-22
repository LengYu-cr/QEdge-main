package com.tencent.mobileqq.transfile;

import android.os.Handler;
import android.os.Looper;

public class TransProcessorHandler extends Handler {
    public TransProcessorHandler() {
    }

    public TransProcessorHandler(Looper looper) {
        super(looper);
    }

    public void addFilter(Class<?>... clsArr) {
    }

    public void addFilterDistinct(Class<?>... clsArr) {
    }
}
