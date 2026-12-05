package qedge.bridge;

/** 自检用抽象类：验证脚本匿名继承插件 dex 里的抽象类 */
public abstract class Base {

    public abstract void tick();

    public String name() {
        return "Base";
    }
}
