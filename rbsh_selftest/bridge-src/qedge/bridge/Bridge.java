package qedge.bridge;

/** 自检用桥接类：验证 loadDex / findClass / newInstance / callStaticMethod */
public class Bridge {

    public static String hello() {
        return "hello-from-bridge-dex";
    }

    public int add(int a, int b) {
        return a + b;
    }
}
