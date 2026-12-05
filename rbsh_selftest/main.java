// ========================================================
// RBSH 0.2.4 自检插件（QEdge）
// 覆盖交接文档 §4.3 的真机验证清单：
//   T1 匿名继承类，父类方法回调进脚本
//   T2 class X extends Java 类，方法回调进脚本
//   T3 this.getInterface(接口) 代理回调
//   T4 loadDex + findClass + newInstance（bridge.dex）
//   T5 匿名继承插件 dex 里的抽象类
//   T6 this.getInterface(插件 dex 里的接口)
//   T7 匿名实现接口，非 void 返回值 / 装箱
//   T8 loadDex 之后 import 全限定名，直接 new 对象（不用反射）
//   T9 loadDex 之后 import 通配符，直接用简单类名
//   T10 插件 dex 引用模块自身的类（parent 链里有模块 loader）
//   T11 匿名继承 QQ 宿主抽象类，onUpdate 回调进脚本
//   T12 getInterface(QQ 宿主接口 mqq.observer.BusinessObserver)
//   T13 class X extends QQ 宿主抽象类，命名类同样能回调
//
// ── 0.2.2 缺陷修复回归（T14~T23，与 rust 探针 fix-* 用例同源）──
//   T14 B-1 跨 eval：lambda 直调 + Java 代理回调都还活着
//   T15 B-2 赋值左值先于右值求值（a[i++] = i）
//   T16 B-2 复合赋值的下标只求值一次（a[idx()] += v）
//   T17 B-3 varargs 传预构造数组整传，不再包一层
//   T18 B-4 闭包对捕获变量的修改写回（两次回调 c=1、c=2）
//   T19 A-1 自引用数组打印不栈溢出，超限显示 [...]
//   T20 A-2 600 元素 ArrayList 遍历不耗尽 JNI 局部引用表
//   T21 D-2 字符串负索引抛 StringIndexOutOfBoundsException
//   T22 C-1 this 隐式收口成接口（Thread(Runnable)）的收口通路不回归
//   T23 C-2 clearClassCache() 前后子类生成与回调均正常
//
// ── 0.2.3 缺陷修复回归（T24~T27）──
//   T24 B-5 基本类型重载按拓宽打分（abs(1)→Integer、abs(1.5)→Double、abs(3L)→Long）
//   T25 C-3 代理走接口 default 方法（Predicate.and），equals/toString 也不再回落脚本报错
//   T26 C-4 主线程上的 non-void 回调（Comparator.compare）返回值不丢
//   T27 D-1 ui() 在 synchronized 块内调用不互等（真机探针 fix-d1 同源）
//
// ── 0.2.4 匿名类修复回归（T28~T29）──
//   T28 P1-1 同名重载按参数个数分别命中（add(Object) / add(int,Object)）
//   T29 P1-2 重写 Object 的 toString/equals/hashCode 生效（继承链走到 java.lang.Object）
//
// 加载时自动跑一遍；结果在模块日志里搜 [SELFTEST]，同时弹 toast 汇总。
// 聊天设置 → 插件菜单 →「RBSH自检 重跑」可以再跑一遍。
// ========================================================

// 加载耗时探针：脚本开始执行的时间点。解析发生在宿主侧 eval 里，脚本内看不到，
// 所以解析耗时 = 宿主 [TIMING] eval - 这里的 script-load。
long __T_SCRIPT_BEGIN = System.currentTimeMillis();
log("[TIMING] script-exec-begin");

int[] R = new int[34];
String[] MSG = new String[34];

// ---------- T30 用：脚本层 interface（没有对应的 Java Class） ----------
interface SF { void call(int a, String b, String c); }

boolean T1FLAG = false;
boolean T2FLAG = false;
boolean T3FLAG = false;
boolean T5FLAG = false;
boolean T6FLAG = false;
boolean T9FLAG = false;

void mark(int n, boolean ok, String msg) {
    R[n] = ok ? 1 : 2;
    MSG[n] = msg;
    log("[SELFTEST] " + (ok ? "PASS" : "FAIL") + " T" + n + "  " + msg);
}

// 失败时把堆栈也打出来，方便定位是引擎、宿主 API 还是脚本自己抛的
void markErr(int n, Throwable e) {
    String s = "异常: " + e;
    try {
        StackTraceElement[] st = e.getStackTrace();
        int max = st.length > 10 ? 10 : st.length;
        for (int i = 0; i < max; i++) {
            s = s + "\n    at " + st[i];
        }
    } catch (Throwable ignored) {
    }
    mark(n, false, s);
}

// ---------- T1：匿名继承 Thread，run() 回调进脚本（直接调用，不跨线程） ----------
void test1() {
    try {
        Thread t = new Thread() {
            public void run() {
                T1FLAG = true;
                log("[SELFTEST] T1 匿名 Thread.run() 已在脚本里执行");
            }
        };
        t.run();
        mark(1, T1FLAG, "匿名继承 Thread，run() 回调进脚本");
    } catch (Throwable e) {
        markErr(1, e);
    }
}

// ---------- T2：命名类 extends Java 类 ----------
class MyTask extends java.util.TimerTask {
    public void run() {
        onT2();
    }
}

void onT2() {
    T2FLAG = true;
    log("[SELFTEST] T2 MyTask.run() -> onT2()");
}

void test2() {
    try {
        MyTask task = new MyTask();
        task.run();
        mark(2, T2FLAG, "class MyTask extends TimerTask，run() 回调进脚本");
    } catch (Throwable e) {
        markErr(2, e);
    }
}

// ---------- T3：getInterface(接口) 代理回调 ----------
void run() {
    T3FLAG = true;
    log("[SELFTEST] T3 代理 run() 执行");
}

void test3() {
    try {
        Runnable r = (Runnable) this.getInterface(java.lang.Runnable.class);
        r.run();
        mark(3, T3FLAG, "this.getInterface(Runnable) 回调进脚本");
    } catch (Throwable e) {
        markErr(3, e);
    }
}

// ---------- T4：loadDex + findClass + newInstance ----------
void test4() {
    try {
        String dexPath = getPluginPath() + "/bridge.dex";
        loadDex(dexPath);
        // 再 load 一次：同一路径应复用 loader，不重复建 DexClassLoader
        loadDex(dexPath);

        Class c = findClass("qedge.bridge.Bridge");
        // 文档示例里的另一条路：Class.forName 走 JavaBridge 的 resolveClass
        Class c2 = Class.forName("qedge.bridge.Bridge");
        Object bridge = newInstance("qedge.bridge.Bridge");

        // 诊断：三条路径拿到的 Class / 实例是不是同一份（不同 ClassLoader 会得到同名不同 Class）
        log("[SELFTEST] T4 diag: c==c2? " + (c == c2)
                + " c.isInstance(newInstance)? " + c.isInstance(bridge)
                + " instClassLoader=" + bridge.getClass().getClassLoader()
                + " findClassLoader=" + c.getClassLoader());

        java.lang.reflect.Method helloM = c.getMethod("hello", new Class[]{});
        // 注意：Method.invoke 在脚本里按 (receiver, 实参...) 逐个传，不要自己包 Object[]
        Object hello = helloM.invoke(null);

        // 用实例自己的 Class 取方法，排除「同名不同 Class」导致的接收者类型不符
        java.lang.reflect.Method addM = bridge.getClass().getMethod("add", new Class[]{Integer.TYPE, Integer.TYPE});
        Object sum = addM.invoke(bridge, new Integer(2), new Integer(3));

        boolean ok = "hello-from-bridge-dex".equals(hello)
                && ((Integer) sum).intValue() == 5
                && c2 != null;
        mark(4, ok, "loadDex+findClass+Class.forName+newInstance，hello=" + hello + " add(2,3)=" + sum);
    } catch (Throwable e) {
        markErr(4, e);
    }
}

// ---------- T5：匿名继承插件 dex 里的抽象类 ----------
void test5() {
    try {
        Object o = new qedge.bridge.Base() {
            public void tick() {
                T5FLAG = true;
                log("[SELFTEST] T5 Base.tick() 已在脚本里执行");
            }
        };
        java.lang.reflect.Method tickM = o.getClass().getMethod("tick", new Class[]{});
        tickM.invoke(o);
        mark(5, T5FLAG, "匿名继承 qedge.bridge.Base，tick() 回调进脚本");
    } catch (Throwable e) {
        markErr(5, e);
    }
}

// ---------- T6：getInterface(插件 dex 里的接口) ----------
// 代理按「接口方法名 → 同名脚本函数」回调，所以这里必须叫 onDone
void onDone(String who) {
    T6FLAG = true;
    T9FLAG = true;
    log("[SELFTEST] T6 Callback.onDone(" + who + ") 执行");
}

void test6() {
    try {
        Class cbCls = findClass("qedge.bridge.Callback");
        Object proxy = this.getInterface(cbCls);
        java.lang.reflect.Method m = cbCls.getMethod("onDone", new Class[]{String.class});
        m.invoke(proxy, "selftest");
        mark(6, T6FLAG, "this.getInterface(插件 dex 接口 Callback) 回调进脚本");
    } catch (Throwable e) {
        markErr(6, e);
    }
}

// ---------- T7：匿名实现接口，非 void 返回值 + 装箱 ----------
void test7() {
    try {
        Object obj = new java.util.concurrent.Callable() {
            public Object call() {
                return "callable-ok";
            }
        };
        java.util.concurrent.Callable cb = (java.util.concurrent.Callable) obj;
        Object v = cb.call();
        mark(7, "callable-ok".equals(v), "匿名实现 Callable，call() 返回值=" + v);
    } catch (Throwable e) {
        markErr(7, e);
    }
}

// ---------- T8：dex 加载后 import 全限定名，直接 new ----------
// 顺序就是 loadDex → import → 用简单类名，全程不用反射
void test8() {
    try {
        loadDex(getPluginPath() + "/bridge.dex");
        import qedge.bridge.Bridge;
        Bridge b = new Bridge();
        String h = b.hello();
        int s = b.add(2, 3);
        String h2 = Bridge.hello();
        mark(8, "hello-from-bridge-dex".equals(h) && s == 5 && "hello-from-bridge-dex".equals(h2),
                "dex 后 import 直接 new Bridge()：实例 hello=" + h + " add(2,3)=" + s + " 静态 hello=" + h2);
    } catch (Throwable e) {
        markErr(8, e);
    }
}

// ---------- T9：dex 加载后 import 通配符，直接用简单类名 ----------
void test9() {
    try {
        loadDex(getPluginPath() + "/bridge.dex");
        import qedge.bridge.*;
        Callback cb = (Callback) this.getInterface(Callback.class);
        cb.onDone("wildcard");
        mark(9, T9FLAG, "dex 后 import qedge.bridge.*，通配符导入后直接写 Callback.class");
    } catch (Throwable e) {
        markErr(9, e);
    }
}

// ---------- T10：插件 dex 引用模块自身的类 ----------
// JarLoader 的 parent 链里必须有模块 loader，否则这一条会 NoClassDefFoundError
void test10() {
    try {
        loadDex(getPluginPath() + "/bridge.dex");
        import qedge.bridge.UsesModule;
        UsesModule u = new UsesModule();
        String r = u.touch();
        mark(10, "module-class-ok".equals(r), "插件 dex 里直接调模块类 LogUtils：" + r);
    } catch (Throwable e) {
        markErr(10, e);
    }
}

// ---------- T11：匿名继承 QQ 宿主抽象类 ----------
// com.tencent.mobileqq.app.BaseMessageObserver：9.3.90 里是 public abstract class，
// 无参构造，只带一个抽象方法 onUpdate(int, boolean, Object)（继承自 BusinessObserver）。
// 该类的名字和方法名都没被混淆，9.3.x 各版本都能找到；万一某个版本删了它，
// 自动退到直接继承 BusinessObserver（它是类就当抽象类继承，是接口就当接口实现）。
boolean T11FLAG = false;

void invokeOnUpdate(Object o) {
    java.lang.reflect.Method m = o.getClass().getMethod("onUpdate",
            new Class[]{Integer.TYPE, Boolean.TYPE, Object.class});
    m.invoke(o, new Integer(7), new Boolean(true), null);
}

void tryBaseMessageObserver() {
    try {
        Object o = new com.tencent.mobileqq.app.BaseMessageObserver() {
            public void onUpdate(int type, boolean ok, Object data) {
                T11FLAG = true;
                log("[SELFTEST] T11 BaseMessageObserver.onUpdate(" + type + "," + ok + ") 进脚本");
            }
        };
        log("[SELFTEST] T11 diag: super=" + o.getClass().getSuperclass().getName()
                + " loader=" + o.getClass().getSuperclass().getClassLoader());
        invokeOnUpdate(o);
    } catch (Throwable e) {
        log("[SELFTEST] T11 BaseMessageObserver 不可用，换 BusinessObserver：" + e);
    }
}

void tryBusinessObserver() {
    try {
        Object o = new com.tencent.mobileqq.app.BusinessObserver() {
            public void onUpdate(int type, boolean ok, Object data) {
                T11FLAG = true;
                log("[SELFTEST] T11 BusinessObserver.onUpdate(" + type + "," + ok + ") 进脚本");
            }
        };
        log("[SELFTEST] T11 diag: super=" + o.getClass().getSuperclass().getName());
        invokeOnUpdate(o);
    } catch (Throwable e) {
        log("[SELFTEST] T11 BusinessObserver 也不可用：" + e);
    }
}

void test11() {
    String used = "com.tencent.mobileqq.app.BaseMessageObserver";
    tryBaseMessageObserver();
    if (!T11FLAG) {
        used = "com.tencent.mobileqq.app.BusinessObserver";
        tryBusinessObserver();
    }
    if (T11FLAG) {
        mark(11, true, "匿名继承 QQ 宿主抽象类 " + used + "，onUpdate 回调进脚本");
    } else {
        mark(11, false, "QQ 宿主抽象类继承失败，看上面的 diag 日志");
    }
}

// ---------- T12：getInterface(QQ 宿主接口) ----------
// mqq.observer.BusinessObserver 是 QQ 自己的 MSF 回调接口，模块里 PacketHelper 一直在用，
// 9.3.x 全版本都有，签名固定 onReceive(int, boolean, Bundle)。
boolean T12FLAG = false;

void onReceive(int type, boolean isSuccess, android.os.Bundle data) {
    T12FLAG = true;
    log("[SELFTEST] T12 mqq.observer.BusinessObserver.onReceive(" + type + "," + isSuccess + ") 进脚本");
}

void test12() {
    try {
        Class c = findClass("mqq.observer.BusinessObserver");
        Object proxy = this.getInterface(c);
        java.lang.reflect.Method m = c.getMethod("onReceive",
                new Class[]{Integer.TYPE, Boolean.TYPE, android.os.Bundle.class});
        m.invoke(proxy, new Integer(3), new Boolean(true), new android.os.Bundle());
        mark(12, T12FLAG, "getInterface(宿主接口 mqq.observer.BusinessObserver) 回调进脚本");
    } catch (Throwable e) {
        markErr(12, e);
    }
}

// ---------- T13：命名类 extends QQ 宿主抽象类 ----------
// 与 T11 同样的父类，但用 `class X extends ...` 声明，再按父类类型直接调用 onUpdate，
// 验证命名类生成的子类 + 虚方法派发（不再是匿名类 / Proxy）。
boolean T13FLAG = false;

class QqObserver extends com.tencent.mobileqq.app.BaseMessageObserver {
    public void onUpdate(int type, boolean ok, Object data) {
        T13FLAG = true;
        log("[SELFTEST] T13 QqObserver.onUpdate(" + type + "," + ok + ") 进脚本");
    }
}

void test13() {
    try {
        com.tencent.mobileqq.app.BaseMessageObserver o = new QqObserver();
        o.onUpdate(9, true, null);
        mark(13, T13FLAG, "class QqObserver extends QQ 宿主抽象类 BaseMessageObserver，onUpdate 回调进脚本");
    } catch (Throwable e) {
        markErr(13, e);
    }
}

// ================= 0.2.2 缺陷修复回归（T14~T23）=================

// ---------- T14 / B-1：跨 eval 注册的回调仍可用 ----------
boolean V14FLAG = false;

void v14cb() {
    V14FLAG = true;
}

void test14() {
    try {
        V14FLAG = false;
        T3FLAG = false;
        // eval#1：注册一个 lambda 和一个给 Java 侧的 Runnable 代理
        eval("java.lang.Runnable v14l = () -> { v14cb(); };"
                + "java.lang.Runnable v14p = (java.lang.Runnable) this.getInterface(java.lang.Runnable.class);");
        // eval#2：两者都必须仍然可用（旧实现第二次 eval 会清掉会话级注册表）
        eval("v14l.run(); v14p.run();");
        mark(14, V14FLAG && T3FLAG,
                "B-1 跨 eval：lambda 直调=" + V14FLAG + "，Java 代理回调=" + T3FLAG);
    } catch (Throwable e) {
        markErr(14, e);
    }
}

// ---------- T15 / B-2：赋值左值先于右值求值 ----------
void test15() {
    try {
        int[] a = new int[3];
        int i = 0;
        a[i++] = i;
        mark(15, a[0] == 1 && a[1] == 0 && i == 1,
                "B-2 赋值顺序：a[0]=" + a[0] + " a[1]=" + a[1] + " i=" + i);
    } catch (Throwable e) {
        markErr(15, e);
    }
}

// ---------- T16 / B-2：复合赋值下标只求值一次 ----------
int V16CALLS = 0;

int v16idx() {
    V16CALLS++;
    return 1;
}

void test16() {
    try {
        V16CALLS = 0;
        int[] a = new int[2];
        a[v16idx()] += 5;
        mark(16, V16CALLS == 1 && a[1] == 5,
                "B-2 复合赋值下标只求值一次：calls=" + V16CALLS + " a[1]=" + a[1]);
    } catch (Throwable e) {
        markErr(16, e);
    }
}

// ---------- T17 / B-3：varargs 传数组整传 ----------
int v17sum(int... xs) {
    int s = 0;
    for (x : xs) s += x;
    return s;
}

void test17() {
    try {
        int[] a = {1, 2, 3};
        int r = v17sum(a);
        mark(17, r == 6, "B-3 varargs 数组整传：sum(new int[]{1,2,3})=" + r);
    } catch (Throwable e) {
        markErr(17, e);
    }
}

// ---------- T18 / B-4：闭包写回捕获变量 ----------
String V18OUT = "";

void v18report(int v) {
    V18OUT = V18OUT + v;
}

java.lang.Runnable v18make() {
    int c = 0;
    java.lang.Runnable r = () -> { c++; v18report(c); };
    return r;
}

void test18() {
    try {
        V18OUT = "";
        java.lang.Runnable r = v18make();
        r.run();
        r.run();
        mark(18, "12".equals(V18OUT), "B-4 闭包写回捕获变量：" + V18OUT);
    } catch (Throwable e) {
        markErr(18, e);
    }
}

// ---------- T19 / A-1：自引用数组显示 ----------
void test19() {
    try {
        Object[] cyc = new Object[1];
        cyc[0] = cyc;
        String s = cyc + "";
        log("[SELFTEST] T19 display=" + s);
        mark(19, s.indexOf("[...]") >= 0, "A-1 自引用数组显示：" + s);
    } catch (Throwable e) {
        markErr(19, e);
    }
}

// ---------- T20 / A-2：大集合遍历不耗尽局部引用表 ----------
void test20() {
    try {
        java.util.ArrayList big = new java.util.ArrayList();
        for (int k = 0; k < 600; k++) big.add(k);
        int n = 0;
        for (x : big) n++;
        mark(20, n == 600, "A-2 600 元素 ArrayList 遍历：n=" + n);
    } catch (Throwable e) {
        markErr(20, e);
    }
}

// ---------- T21 / D-2：字符串负索引 ----------
void test21() {
    try {
        String s = "abc";
        char ch = s[-1];
        mark(21, false, "D-2 负索引未抛异常，得到 " + ch);
    } catch (Throwable e) {
        String m = "" + e;
        mark(21, m.indexOf("StringIndexOutOfBoundsException") >= 0, "D-2 负索引异常：" + m);
    }
}

// ---------- T22 / C-1：this 隐式收口成接口后传给 Java ----------
// 走 JavaBridge.coerce 的 ScriptHandle 分支（C-1 改的就是这里）。
// 说明：真正「接口只存在于插件 dex」的场景需要宿主提供参数为该接口的方法，
// 这里用 Thread(Runnable) 保证收口通路本身不回归。
void test22() {
    try {
        T3FLAG = false;
        java.lang.Thread t = new java.lang.Thread(this);
        t.run();
        mark(22, T3FLAG, "C-1 this 收口成 Runnable 传给 Thread 后回调成功");
    } catch (Throwable e) {
        markErr(22, e);
    }
}

// ---------- T23 / C-2：clearClassCache() 前后子类均可用 ----------
int V23COUNT = 0;

void test23() {
    try {
        loadDex(getPluginPath() + "/bridge.dex");
        import qedge.bridge.Base;
        import me.lengyu.rbsh.engine.JavaBridge;
        V23COUNT = 0;
        Object o1 = new Base() {
            public void tick() { V23COUNT = V23COUNT + 1; }
        };
        Object o2 = new Base() {
            public void tick() { V23COUNT = V23COUNT + 1; }
        };
        JavaBridge.clearClassCache();
        Object o3 = new Base() {
            public void tick() { V23COUNT = V23COUNT + 1; }
        };
        o1.getClass().getMethod("tick", new Class[]{}).invoke(o1);
        o2.getClass().getMethod("tick", new Class[]{}).invoke(o2);
        o3.getClass().getMethod("tick", new Class[]{}).invoke(o3);
        mark(23, V23COUNT == 3, "C-2 clearClassCache 前后子类均回调：count=" + V23COUNT);
    } catch (Throwable e) {
        markErr(23, e);
    }
}

// ================= 0.2.3 缺陷修复回归（T24~T27）=================

// ---------- T24 / B-5：基本类型重载按拓宽打分，double 不窄化成 float ----------
void test24() {
    try {
        Object a = java.lang.Math.abs(1);
        Object b = java.lang.Math.abs(1.5);
        Object c = java.lang.Math.abs(3L);
        String ta = a.getClass().getSimpleName();
        String tb = b.getClass().getSimpleName();
        String tc = c.getClass().getSimpleName();
        mark(24, "Integer".equals(ta) && "Double".equals(tb) && "Long".equals(tc),
                "B-5 拓宽打分：abs(1)→" + ta + " abs(1.5)→" + tb + " abs(3L)→" + tc);
    } catch (Throwable e) {
        markErr(24, e);
    }
}

// ---------- T25 / C-3：接口 default 方法 + 代理 equals/toString ----------
// Predicate.and 是 default 方法：代理 handler 要能用 MethodHandle 调接口默认实现，
// and 内部再回调脚本的 test() 才成立。
boolean test(Object o) {
    return true;
}

void test25() {
    try {
        java.util.function.Predicate p =
                (java.util.function.Predicate) this.getInterface(java.util.function.Predicate.class);
        java.util.function.Predicate q = p.and(o -> true);
        Object r = q.test("b");
        boolean eq = p.equals(p);
        String ts = String.valueOf(p);
        mark(25, Boolean.TRUE.equals(r) && eq,
                "C-3 default 方法 and().test=" + r + " equals=" + eq + " toString=" + ts);
    } catch (Throwable e) {
        markErr(25, e);
    }
}

// ---------- T26 / C-4：主线程上的 non-void 回调 ----------
// ui() 内联执行（inlineCallback）时 Comparator.compare 必须给出返回值，不能被预算成 0/null。
void test26() {
    try {
        java.util.ArrayList list = new java.util.ArrayList();
        list.add("b");
        list.add("c");
        list.add("a");
        java.util.Comparator cmp = (x, y) -> { return ((String) x).compareTo((String) y); };
        me.lengyu.rbsh.engine.JavaBridge.ui(() -> {
            java.util.Collections.sort(list, cmp);
        });
        mark(26, "a".equals(list.get(0)) && "b".equals(list.get(1)) && "c".equals(list.get(2)),
                "C-4 主线程 non-void 回调排序结果：" + list);
    } catch (Throwable e) {
        markErr(26, e);
    }
}

// ---------- T27 / D-1：synchronized 块内调 ui() 不互等 ----------
// ui() 等待主线程时必须让出解释器闸门，否则主线程执行 action 里的脚本会一直等闸门，
// 10 秒超时后抛 IllegalStateException。
boolean V27FLAG = false;

void test27() {
    try {
        V27FLAG = false;
        Object lock = new Object();
        synchronized (lock) {
            me.lengyu.rbsh.engine.JavaBridge.ui(() -> {
                V27FLAG = true;
            });
        }
        mark(27, V27FLAG, "D-1 synchronized 内 ui() 不互等：" + V27FLAG
                + " thread=" + Thread.currentThread().getName());
    } catch (Throwable e) {
        markErr(27, e);
    }
}

// ---------- T28 / P1-1：同名重载按参数个数分别命中 ----------
// add(Object) 一参返回 boolean，add(int,Object) 两参返回 void。
// 旧实现方法表只按裸名字建键，后注册的闭包会覆盖前一个。
boolean V28A = false;
boolean V28B = false;

void test28() {
    try {
        V28A = false;
        V28B = false;
        java.util.ArrayList list = new java.util.ArrayList() {
            public boolean add(Object o) {
                V28A = true;
                return true;
            }
            public void add(int i, Object o) {
                V28B = true;
            }
        };
        list.add("x");
        list.add(0, "y");
        mark(28, V28A && V28B, "P1-1 重载 arity 命中：add(Object)=" + V28A
                + " add(int,Object)=" + V28B);
    } catch (Throwable e) {
        markErr(28, e);
    }
}

// ---------- T29 / P1-2：重写 Object 的 toString/equals/hashCode 生效 ----------
// collectOverrides 的继承链原来止步于 java.lang.Object，这三方法收不到声明，
// 脚本重写后既不生效也不报错。
void test29() {
    try {
        java.lang.Thread t = new java.lang.Thread() {
            public String toString() {
                return "anon-ok";
            }
            public boolean equals(Object o) {
                return true;
            }
            public int hashCode() {
                return 42;
            }
        };
        String s = String.valueOf(t);
        boolean eq = t.equals(t);
        int h = t.hashCode();
        mark(29, "anon-ok".equals(s) && eq && h == 42,
                "P1-2 Object 方法：toString=" + s + " equals=" + eq + " hashCode=" + h);
    } catch (Throwable e) {
        markErr(29, e);
    }
}

// ---------- T30：lambda 绑定脚本层 interface ----------
// 脚本 interface 没有 java.lang.Class，走不了 LambdaMetafactory；引擎应把它降级成
// 等价于 `new SF(){...}` 的脚本对象。
void test30() {
    try {
        final int[] got = new int[1];
        SF f = (int a, String b, String c) -> { got[0] = a; };
        boolean inst = f instanceof SF;
        f.call(7, "x", "y");
        // Object -> 脚本接口 强转
        Object o = (SF) (int a, String b, String c) -> { };
        SF sf = (SF) o;
        sf.call(1, "x", "y");
        // 存进 Map 再取回（菜单注册的真实路径）
        java.util.Map m = new java.util.LinkedHashMap();
        SF mf = (int a, String b, String c) -> { };
        m.put("k", mf);
        Object back = m.get("k");
        boolean backInst = back instanceof SF;
        mark(30, inst && got[0] == 7 && backInst,
                "lambda→脚本接口：instanceof=" + inst + " call=" + got[0] + " map=" + backInst);
    } catch (Throwable e) {
        markErr(30, e);
    }
}

// ---------- T31：子线程调度到主线程的三条路径 ----------
// 对照 `Activity.runOnUiThread`（final 方法，内部 mHandler.post）与
// Handler.post / View.post：验证子线程 → 主线程回调是否会静默丢失。
boolean V31A = false;
boolean V31B = false;
boolean V31C = false;
boolean V31D = false;

void test31() {
    try {
        final android.app.Activity act = getNowActivity();
        if (act == null) { mark(31, false, "T31 需要前台 Activity"); return; }
        V31A = false;
        V31B = false;
        V31C = false;
        V31D = false;
        final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
        final android.view.View decor = act.getWindow().getDecorView();

        // A：基线，eval 线程直接 runOnUiThread
        act.runOnUiThread(new Runnable() {
            public void run() { V31A = true; }
        });
        // B：子线程 runOnUiThread
        new Thread(new Runnable() {
            public void run() {
                act.runOnUiThread(new Runnable() {
                    public void run() { V31B = true; }
                });
            }
        }).start();
        // C：子线程 Handler.post
        new Thread(new Runnable() {
            public void run() {
                h.post(new Runnable() {
                    public void run() { V31C = true; }
                });
            }
        }).start();
        // D：子线程 View.post
        new Thread(new Runnable() {
            public void run() {
                decor.post(new Runnable() {
                    public void run() { V31D = true; }
                });
            }
        }).start();

        // Thread.sleep 会让出会话闸门，子线程与主线程回调才能进解释器
        Thread.sleep(900);
        mark(31, V31A && V31B && V31C && V31D,
                "runOnUiThread main=" + V31A + " child=" + V31B
                        + " Handler=" + V31C + " View=" + V31D);
    } catch (Throwable e) {
        markErr(31, e);
    }
}

// ---------- T32：兼容性清单 #1/#5/#6/#7 复核 ----------
boolean V32A = false;
boolean V32B = false;
boolean V32C = false;
boolean V32D = false;
boolean V32E = false;
boolean V32F = false;

class MyRunnable implements Runnable {
    public void run() { V32B = true; }
}

void test32() {
    try {
        android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
        // #1 eval 线程 Handler.post
        boolean posted = h.post(new Runnable() {
            public void run() { V32A = true; }
        });
        // #1 脚本内定义的「真类」实现 Runnable
        h.post(new MyRunnable());
        // #6 0xFF0B57D0 应等于 int 的 -16033840
        int color = 0xFF0B57D0;
        V32D = color == -16033840;
        // #4 文件加载（非动态 eval）里的 JDK 接口 lambda
        java.util.function.Consumer<String> consumer = (s) -> { V32F = "ok".equals(s); };
        consumer.accept("ok");
        android.app.Activity act = getNowActivity();
        if (act != null) {
            // #5 ViewParent → View 强转（Java 允许接口 ↔ 非 final 类互转，运行时再判）
            android.view.ViewParent vp = act.getWindow().getDecorView();
            android.view.View v = (android.view.View) vp;
            V32C = v != null;
            // #7 匿名类内定义的私有方法（setOnClickListener 只能在 UI 线程调用）
            me.lengyu.rbsh.engine.JavaBridge.ui(() -> {
                v.setOnClickListener(new android.view.View.OnClickListener() {
                    public void onClick(android.view.View view) { helper32(); }
                    void helper32() { V32E = true; }
                });
                v.performClick();
            });
        }
        // 让出闸门：主线程才能执行上面投递的两条消息
        Thread.sleep(600);
        mark(32, posted && V32A && V32B && V32C && V32D && V32E && V32F,
                "清单复核 posted=" + posted + " handler=" + V32A + " scriptRunnable=" + V32B
                        + " cast=" + V32C + " int=" + color + " anonHelper=" + V32E
                        + " consumer=" + V32F);
    } catch (Throwable e) {
        markErr(32, e);
    }
}

// ---------- T33：bsh 兼容的 this.interpreter ----------
int v33sum = 0;

void test33() {
    try {
        this.interpreter.set("v33x", 7);
        Object got = this.interpreter.get("v33x");
        this.interpreter.eval("v33sum = 40 + 2;");
        mark(33, "7".equals(String.valueOf(got)) && v33sum == 42,
                "this.interpreter set/get=" + got + " eval=" + v33sum);
    } catch (Throwable e) {
        markErr(33, e);
    }
}

// ---------- 汇总 ----------
void runAll() {
    R = new int[34];
    MSG = new String[34];
    T1FLAG = false;
    T2FLAG = false;
    T3FLAG = false;
    T5FLAG = false;
    T6FLAG = false;
    T9FLAG = false;
    T11FLAG = false;
    T12FLAG = false;
    T13FLAG = false;
    V14FLAG = false;
    V16CALLS = 0;
    V18OUT = "";
    V23COUNT = 0;
    V27FLAG = false;
    V28A = false;
    V28B = false;

    long runT0 = System.currentTimeMillis();
    long t;
    log("[SELFTEST] ====== 开始 RBSH 0.2.4 自检 ======");
    t = System.currentTimeMillis(); test1(); log("[TIMING] T1=" + (System.currentTimeMillis() - t) + "ms");
    t = System.currentTimeMillis(); test2(); log("[TIMING] T2=" + (System.currentTimeMillis() - t) + "ms");
    t = System.currentTimeMillis(); test3(); log("[TIMING] T3=" + (System.currentTimeMillis() - t) + "ms");
    t = System.currentTimeMillis(); test4(); log("[TIMING] T4=" + (System.currentTimeMillis() - t) + "ms");
    t = System.currentTimeMillis(); test5(); log("[TIMING] T5=" + (System.currentTimeMillis() - t) + "ms");
    t = System.currentTimeMillis(); test6(); log("[TIMING] T6=" + (System.currentTimeMillis() - t) + "ms");
    t = System.currentTimeMillis(); test7(); log("[TIMING] T7=" + (System.currentTimeMillis() - t) + "ms");
    t = System.currentTimeMillis(); test8(); log("[TIMING] T8=" + (System.currentTimeMillis() - t) + "ms");
    t = System.currentTimeMillis(); test9(); log("[TIMING] T9=" + (System.currentTimeMillis() - t) + "ms");
    t = System.currentTimeMillis(); test10(); log("[TIMING] T10=" + (System.currentTimeMillis() - t) + "ms");
    t = System.currentTimeMillis(); test11(); log("[TIMING] T11=" + (System.currentTimeMillis() - t) + "ms");
    t = System.currentTimeMillis(); test12(); log("[TIMING] T12=" + (System.currentTimeMillis() - t) + "ms");
    t = System.currentTimeMillis(); test13(); log("[TIMING] T13=" + (System.currentTimeMillis() - t) + "ms");
    t = System.currentTimeMillis(); test14(); log("[TIMING] T14=" + (System.currentTimeMillis() - t) + "ms");
    t = System.currentTimeMillis(); test15(); log("[TIMING] T15=" + (System.currentTimeMillis() - t) + "ms");
    t = System.currentTimeMillis(); test16(); log("[TIMING] T16=" + (System.currentTimeMillis() - t) + "ms");
    t = System.currentTimeMillis(); test17(); log("[TIMING] T17=" + (System.currentTimeMillis() - t) + "ms");
    t = System.currentTimeMillis(); test18(); log("[TIMING] T18=" + (System.currentTimeMillis() - t) + "ms");
    t = System.currentTimeMillis(); test19(); log("[TIMING] T19=" + (System.currentTimeMillis() - t) + "ms");
    t = System.currentTimeMillis(); test20(); log("[TIMING] T20=" + (System.currentTimeMillis() - t) + "ms");
    t = System.currentTimeMillis(); test21(); log("[TIMING] T21=" + (System.currentTimeMillis() - t) + "ms");
    t = System.currentTimeMillis(); test22(); log("[TIMING] T22=" + (System.currentTimeMillis() - t) + "ms");
    t = System.currentTimeMillis(); test23(); log("[TIMING] T23=" + (System.currentTimeMillis() - t) + "ms");
    t = System.currentTimeMillis(); test24(); log("[TIMING] T24=" + (System.currentTimeMillis() - t) + "ms");
    t = System.currentTimeMillis(); test25(); log("[TIMING] T25=" + (System.currentTimeMillis() - t) + "ms");
    t = System.currentTimeMillis(); test26(); log("[TIMING] T26=" + (System.currentTimeMillis() - t) + "ms");
    t = System.currentTimeMillis(); test27(); log("[TIMING] T27=" + (System.currentTimeMillis() - t) + "ms");
    t = System.currentTimeMillis(); test28(); log("[TIMING] T28=" + (System.currentTimeMillis() - t) + "ms");
    t = System.currentTimeMillis(); test29(); log("[TIMING] T29=" + (System.currentTimeMillis() - t) + "ms");
    t = System.currentTimeMillis(); test30(); log("[TIMING] T30=" + (System.currentTimeMillis() - t) + "ms");
    t = System.currentTimeMillis(); test31(); log("[TIMING] T31=" + (System.currentTimeMillis() - t) + "ms");
    t = System.currentTimeMillis(); test32(); log("[TIMING] T32=" + (System.currentTimeMillis() - t) + "ms");
    t = System.currentTimeMillis(); test33(); log("[TIMING] T33=" + (System.currentTimeMillis() - t) + "ms");
    log("[TIMING] runAll=" + (System.currentTimeMillis() - runT0) + "ms");

    int pass = 0;
    int fail = 0;
    for (int i = 1; i <= 33; i++) {
        if (R[i] == 1) pass++;
        if (R[i] == 2) fail++;
    }
    String summary = "RBSH自检 0.2.4 PASS=" + pass + " FAIL=" + fail;
    log("[SELFTEST] ====== " + summary + " ======");
    toast(summary);
}

void selfTestMenu(int chatType, String peerUin, String peerName) {
    runAll();
}

// ---------- 发送拦截慢脚本回归（P1-1，手动）----------
// 输入框发 SLOWTEST：界面不应冻结，消息最多 200ms 后按原文发出
String getMsg(String content) {
    if (content != null && content.indexOf("SLOWTEST") >= 0) {
        log("[SELFTEST] getMsg 收到 SLOWTEST，故意 sleep(3000)");
        sleep(3000);
        return content + " [slow]";
    }
    return content;
}

addItem("RBSH自检 重跑", "selfTestMenu");
runAll();
log("[TIMING] script-load=" + (System.currentTimeMillis() - __T_SCRIPT_BEGIN) + "ms");
