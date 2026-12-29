package me.lengyu.qedge.plugin;

import android.os.Looper;

import me.lengyu.rbsh.engine.BshEngine;
import me.lengyu.qedge.hook.api.OnFriendRequest;
import me.lengyu.qedge.hook.api.OnPaiYiPai;
import me.lengyu.qedge.hook.api.OnReceiveMsg;
import me.lengyu.qedge.hook.api.OnSendMsg;
import me.lengyu.qedge.hook.api.OnTroopJoin;
import me.lengyu.qedge.hook.api.OnTroopQuit;
import me.lengyu.qedge.hook.api.OnTroopJoinRequest;
import me.lengyu.qedge.hook.api.OnTroopShutUp;
import me.lengyu.qedge.hook.item.chat.ImageSummary;
import me.lengyu.qedge.plugin.bean.MsgData;
import me.lengyu.qedge.plugin.bean.PluginInfo;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * @Author 冷雨
 * @Description 插件回调
 */
public class PluginCallback {
    /**
     * 主线程等待发送拦截脚本的上限：脚本慢就放弃本次改写，保证输入框最多卡这么久。
     * 注意这只是一个兜底，脚本里调 ui(...) 互等的场景仍会走到这里超时。
     */
    private static final long MAIN_THREAD_BUDGET_MS = 200L;

    /**
     * 脚本 getMsg/getSummary 注册情况的探测缓存：null=未探测。
     * 之前每次发送都同步抢解释器闸门探测，脚本没注册也照样排队等，闸门一忙就把
     * 发送堵满 200ms 预算（超时后任务还占着单线程，后续发送连锁全卡）。缓存后
     * 未注册的脚本发送路径零等待，只在脚本热加载时失效重探。
     */
    private static volatile Boolean cachedHasGetMsg;
    private static volatile Boolean cachedHasGetSummary;
    /** 补探测线程门闩：闸门忙时探测线程会挂着等，不能重复堆线程 */
    private static final java.util.concurrent.atomic.AtomicBoolean probePending =
            new java.util.concurrent.atomic.AtomicBoolean(false);

    /** 脚本热加载（loadJava 等）后调用，清探测缓存让下条消息重新探测 */
    public static void invalidateMsgHookCache() {
        cachedHasGetMsg = null;
        cachedHasGetSummary = null;
    }

    /**
     * 后台 daemon 线程补探测：不占任何线程池、不阻塞发送路径。
     * 闸门被脚本长任务占着时线程挂着等，空闲后填上缓存，之后的发送全部零开销。
     */
    private static void startMsgHookProbe(BshEngine engine) {
        if (!probePending.compareAndSet(false, true)) return;
        Thread t = new Thread(() -> {
            try {
                cachedHasGetMsg = engine.hasFunction("getMsg");
                cachedHasGetSummary = engine.hasFunction("getSummary");
            } catch (Throwable ignored) {
            } finally {
                probePending.set(false);
            }
        }, "msg-hook-probe");
        t.setDaemon(true);
        t.start();
    }

    private final PluginCompiler compiler;
    private final PluginInfo info;

    private OnReceiveMsg.ReceiveMsgListener receiveMsgListener;
    private OnSendMsg.SendMsgListener sendMsgListener;
    private OnTroopJoin.TroopJoinListener troopJoinListener;
    private OnTroopQuit.TroopQuitListener troopQuitListener;
    private OnTroopJoinRequest.TroopJoinRequestListener troopJoinRequestListener;
    private OnFriendRequest.FriendRequestListener friendRequestListener;
    private OnTroopShutUp.TroopShutUpListener troopShutUpListener;
    private OnPaiYiPai.PaiYiPaiListener paiYiPaiListener;

    public PluginCallback(PluginCompiler compiler) {
        this.compiler = compiler;
        this.info = compiler.info;
        initListeners();
    }

    private void initListeners() {
        receiveMsgListener = msgRecord -> runOnBackground(
                "onMsg",
                new Object[]{new MsgData(msgRecord)}
        );

        troopJoinListener = (data) -> runOnBackground(
                "joinGroup",
                new Object[]{data}
        );

        troopQuitListener = (data) -> runOnBackground(
                "quitGroup",
                new Object[]{data}
        );

        troopJoinRequestListener = (data) -> runOnBackground(
                "joinGroupRequest",
                new Object[]{data}
        );

        friendRequestListener = (data) -> runOnBackground(
                "friendRequest",
                new Object[]{data}
        );

        troopShutUpListener = (troopUin, memberUin, time, opUin) -> runOnBackground(
                "shutUpGroup",
                new Object[]{troopUin, memberUin, time, opUin}
        );

        paiYiPaiListener = (peerUin, chatType, fromUin) -> runOnBackground(
                "onPaiYiPai",
                new Object[]{peerUin, chatType, fromUin}
        );

        sendMsgListener = (contact, elements) -> {
            if (info.isJs()) {
                handleSendMsgJs(elements);
                return;
            }
            BshEngine engine = info.getCompiler().getEngine();
            if (engine == null) return;

            // 探测/注册判断在发送线程同步完成（微秒级），不进任务池——否则 javaExecutor
            // 被插件回调（onMsg → 脚本转码，可占几秒）占着时，发送 task 排队导致
            // task.get 必超时，每条消息都卡 200ms。未探测→后台补探后放行；
            // 已探测且未注册 getMsg/getSummary→直接放行，与 javaExecutor 是否空闲无关。
            Boolean hasGetMsg = cachedHasGetMsg;
            Boolean hasGetSummary = cachedHasGetSummary;
            if (hasGetMsg == null || hasGetSummary == null) {
                startMsgHookProbe(engine);
                return;
            }
            if (!hasGetMsg && !hasGetSummary) return;

            // 只有注册了 getMsg/getSummary 的脚本才需要改写：进单线程池抢闸门执行，
            // 固定预算，超时就放弃本次改写、原消息照常发出
            AtomicBoolean abandon = new AtomicBoolean(false);
            Future<?> task;
            try {
                task = javaExecutor().submit(() -> interceptSend(engine, elements, abandon));
            } catch (Exception e) {
                PluginError.callError(e, info);
                return;
            }
            try {
                task.get(MAIN_THREAD_BUDGET_MS, TimeUnit.MILLISECONDS);
            } catch (TimeoutException e) {
                // 超时 = 脚本正占着解释器闸门，静默放弃、消息照发
                abandon.set(true);
            } catch (InterruptedException e) {
                abandon.set(true);
                Thread.currentThread().interrupt();
            } catch (Exception e) {
                // ExecutionException：脚本异常已在 interceptSend 内部回报
            }
        };
    }

    /**
     * 执行脚本的 getMsg / getSummary 并把结果写回消息元素。
     *
     * [abandon] 非空表示调用方（主线程）只等一段固定预算：超时后置位，本方法在每次写回前检查，
     * 避免消息已经发出之后再回头改内容。
     */
    private void interceptSend(BshEngine engine, Object elements, AtomicBoolean abandon) {
        try {
            if (abandon != null && abandon.get()) return;
            // 注册判断已在 sendMsgListener 同步完成（只有注册了才进到这里），这里只读缓存
            Boolean hasGetMsg = cachedHasGetMsg;
            Boolean hasGetSummary = cachedHasGetSummary;
            if (!(elements instanceof Iterable)) return;

            for (Object element : (Iterable<?>) elements) {
                if (abandon != null && abandon.get()) return;
                if (Boolean.TRUE.equals(hasGetMsg)) {
                    Object textElement = me.lengyu.qedge.utils.ReflectUtils.getFieldValue(element, "textElement");
                    if (textElement != null) {
                        String content = (String) me.lengyu.qedge.utils.ReflectUtils.getFieldValue(textElement, "content");
                        Object result = engine.callFunction("getMsg", content);
                        if (abandon != null && abandon.get()) return;
                        if (result instanceof String) {
                            me.lengyu.qedge.utils.ReflectUtils.setFieldValue(textElement, "content", result);
                        }
                    }
                }

                if (Boolean.TRUE.equals(hasGetSummary) && !ImageSummary.isModuleEnabled()) {
                    Object picElement = me.lengyu.qedge.utils.ReflectUtils.getFieldValue(element, "picElement");
                    if (picElement != null) {
                        String summary = (String) me.lengyu.qedge.utils.ReflectUtils.getFieldValue(picElement, "summary");
                        if (summary == null) summary = "";
                        Object result = engine.callFunction("getSummary", summary);
                        if (abandon != null && abandon.get()) return;
                        if (result instanceof String) {
                            me.lengyu.qedge.utils.ReflectUtils.setFieldValue(picElement, "summary", result);
                        }
                    }
                }
            }
        } catch (Exception e) {
            PluginError.callError(e, info);
        }
    }

    /** JS 插件的发送消息拦截：调用脚本里定义的 getMsg/getSummary 修改文本/图片摘要 */
    private void handleSendMsgJs(Object elements) {
        JsRuntime rt = info.getCompiler().getJsRuntime();
        if (rt == null) return;
        boolean hasGetMsg = rt.hasFunction("getMsg");
        boolean hasGetSummary = rt.hasFunction("getSummary");
        if (!hasGetMsg && !hasGetSummary) return;
        try {
            if (elements instanceof Iterable) {
                for (Object element : (Iterable<?>) elements) {
                    if (hasGetMsg) {
                        Object textElement = me.lengyu.qedge.utils.ReflectUtils.getFieldValue(element, "textElement");
                        if (textElement != null) {
                            String content = (String) me.lengyu.qedge.utils.ReflectUtils.getFieldValue(textElement, "content");
                            Object result = rt.callFunctionSync("getMsg", content);
                            if (result instanceof String) {
                                me.lengyu.qedge.utils.ReflectUtils.setFieldValue(textElement, "content", result);
                            }
                        }
                    }
                    if (hasGetSummary && !ImageSummary.isModuleEnabled()) {
                        Object picElement = me.lengyu.qedge.utils.ReflectUtils.getFieldValue(element, "picElement");
                        if (picElement != null) {
                            String summary = (String) me.lengyu.qedge.utils.ReflectUtils.getFieldValue(picElement, "summary");
                            if (summary == null) summary = "";
                            Object result = rt.callFunctionSync("getSummary", summary);
                            if (result instanceof String) {
                                me.lengyu.qedge.utils.ReflectUtils.setFieldValue(picElement, "summary", result);
                            }
                        }
                    }
                }
            }
        } catch (Exception e) {
            PluginError.callError(e, info);
        }
    }

    public void unLoadPlugin() {
        invokeMethodExists("unLoadPlugin", new Object[]{});
    }

    public void chatInterface(int chatType, String peerUin, String peerName) {
        runOnBackground(
                "chatInterface",
                new Object[]{chatType, peerUin, peerName}
        );
    }

    public void invokeMsgMenuItem(String methodName, MsgData msgData) {
        runOnBackground(methodName, new Object[]{msgData});
    }

    public void invokeMenuItem(String methodName, int chatType, String peerUin, String peerName) {
        runOnBackground(
                methodName,
                new Object[]{chatType, peerUin, peerName}
        );
    }

    /** Java 插件专属单线程：解释器会话非线程安全，串行后天然互斥；同时避免每条消息 new Thread 造成线程无界增长 */
    private volatile ExecutorService javaExecutor;

    private ExecutorService javaExecutor() {
        ExecutorService e = javaExecutor;
        if (e == null || e.isShutdown()) {
            synchronized (this) {
                if (javaExecutor == null || javaExecutor.isShutdown()) {
                    javaExecutor = Executors.newSingleThreadExecutor(r -> {
                        Thread t = new Thread(r, "Plugin-Java-" + info.getId());
                        t.setDaemon(true);
                        return t;
                    });
                }
                e = javaExecutor;
            }
        }
        return e;
    }

    /** 插件停止时释放专属线程；下次 start 会按需重建 */
    public void shutdown() {
        ExecutorService e = javaExecutor;
        if (e != null) {
            e.shutdownNow();
        }
    }

    private void runOnBackground(String methodName, Object[] args) {
        if (info.isJs()) {
            // JS 插件走自己的专用单线程 Executor，不能再包 new Thread(跨线程碰 Rhino scope 会崩)
            JsRuntime rt = info.getCompiler().getJsRuntime();
            if (rt != null) {
                rt.callFunctionAsync(methodName, args);
            }
            return;
        }
        // Java 插件同样串行到专属单线程：既保证解释器会话不被并发访问，也避免线程无界增长
        javaExecutor().execute(() -> invokeMethodExists(methodName, args));
    }

    private void invokeMethodExists(String methodName, Object[] args) {
        try {
            if (info.isJs()) {
                JsRuntime rt = info.getCompiler().getJsRuntime();
                if (rt != null && rt.hasFunction(methodName)) {
                    rt.callFunctionSync(methodName, args);
                }
                return;
            }
            BshEngine engine = info.getCompiler().getEngine();
            if (engine == null) return;
            if (engine.hasFunction(methodName)) {
                engine.callFunction(methodName, args);
            }
        } catch (Exception e) {
            PluginError.callError(e, info);
        }
    }

    public OnReceiveMsg.ReceiveMsgListener getReceiveMsgListener() { return receiveMsgListener; }
    public OnSendMsg.SendMsgListener getSendMsgListener() { return sendMsgListener; }
    public OnTroopJoin.TroopJoinListener getTroopJoinListener() { return troopJoinListener; }
    public OnTroopQuit.TroopQuitListener getTroopQuitListener() { return troopQuitListener; }
    public OnTroopJoinRequest.TroopJoinRequestListener getTroopJoinRequestListener() { return troopJoinRequestListener; }
    public OnFriendRequest.FriendRequestListener getFriendRequestListener() { return friendRequestListener; }
    public OnTroopShutUp.TroopShutUpListener getTroopShutUpListener() { return troopShutUpListener; }
    public OnPaiYiPai.PaiYiPaiListener getPaiYiPaiListener() { return paiYiPaiListener; }
}