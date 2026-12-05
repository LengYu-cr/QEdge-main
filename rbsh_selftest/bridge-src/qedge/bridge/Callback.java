package qedge.bridge;

/** 自检用接口：验证 getInterface(插件 dex 里的接口) */
public interface Callback {

    void onDone(String who);
}
