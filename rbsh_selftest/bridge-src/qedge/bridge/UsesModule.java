package qedge.bridge;

import me.lengyu.qedge.utils.LogUtils;

/** 自检用：验证插件 dex 能引用模块自身的类（parent 链里必须有模块 loader） */
public class UsesModule {

    public String touch() {
        LogUtils.i("PluginBridge", "UsesModule.touch() 从插件 dex 调到了模块类 LogUtils");
        return "module-class-ok";
    }
}
