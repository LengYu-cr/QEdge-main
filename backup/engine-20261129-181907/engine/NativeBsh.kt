package me.lengyu.rbsh.engine

import android.os.Looper
import android.util.Log
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.locks.LockSupport
import java.util.concurrent.locks.ReentrantLock

/**
 * JNI 入口，库名 librbsh.so（后续由 rust2so 构建）。
 *
 * Rust 侧需要实现以下实例方法（Kotlin object 会生成 INSTANCE 单例）：
 *
 * ```
 * Java_me_lengyu_rbsh_engine_NativeBsh_nativeCreate(JNIEnv*, jobject, jobject host): jlong
 * Java_me_lengyu_rbsh_engine_NativeBsh_nativeEval  (JNIEnv*, jobject, jlong handle, jstring script): jint
 * Java_me_lengyu_rbsh_engine_NativeBsh_nativeDestroy(JNIEnv*, jobject, jlong handle): void
 * Java_me_lengyu_rbsh_engine_NativeBsh_nativeLambdaCall(JNIEnv*, jobject,
 *     jlong handle, jlong lambdaId, jstring method, jobjectArray args): jobject
 * ```
 *
 * 约定：
 * - nativeCreate 返回解释器句柄，失败返回 0；
 * - nativeEval 返回 0 表示执行成功，非 0 表示失败（具体错误已通过 host.onError 回调）；
 * - 输出通过 host 回调，引擎不直接持有 Android UI 引用。
 */
internal object NativeBsh {
    private const val LIB_NAME = "rbsh"
    private const val TAG = "rbsh"

    val loadError: String? = try {
        System.loadLibrary(LIB_NAME)
        null
    } catch (t: Throwable) {
        t.message ?: t.javaClass.simpleName
    }

    val isLoaded: Boolean
        get() = loadError == null

    /**
     * 会话闸门：解释器状态（作用域栈、类表、全局变量）只允许一个线程进入。
     *
     * 脚本 lambda 被 Java 回调时可能落在任意线程（UI 事件通常是主线程），
     * 若与 eval 线程同时执行会并发改写同一份状态，实测在 `memcpy` 处 SIGSEGV。
     * 锁是可重入的：同一线程内的嵌套调用（脚本 → Java → 脚本）不受影响。
     */
    private val gate = ReentrantLock()

    /** 正在等闸门的主线程数量；脚本线程看到它就主动退让。 */
    private val mainWaiting = AtomicInteger(0)

    private fun onMainThread(): Boolean = Looper.myLooper() === Looper.getMainLooper()

    /**
     * 仍存活的会话句柄。
     *
     * 会话销毁后，脚本留下的引用（hook 回调、Handler 投递的 Runnable、各种监听器）
     * 仍可能被触发。这些回调带着的是旧指针，直接进 nativeLambdaCall 会踩已释放的
     * Session，进程没有任何 Java 异常可抓，表现为几秒后闪退。所有回调入口先查这里。
     */
    private val liveSessions: MutableSet<Long> =
        java.util.concurrent.ConcurrentHashMap.newKeySet<Long>()

    /** 创建会话并登记存活状态。 */
    fun create(host: BshHost): Long {
        val handle = nativeCreate(host)
        if (handle != 0L) liveSessions.add(handle)
        return handle
    }

    /** 句柄对应的会话是否仍然存活（已销毁的会话回调一律按空操作处理）。 */
    internal fun isSessionAlive(handle: Long): Boolean =
        handle != 0L && liveSessions.contains(handle)

    /** 当前线程正在执行的脚本会话；0 表示不是脚本代码（例如模块自身的 hook 初始化）。 */
    private val currentSession = ThreadLocal<Long>()

    /** 脚本在会话里创建的 hook 等资源，按会话归属，卸载时统一释放。 */
    private val sessionHooks = HashMap<Long, MutableList<() -> Unit>>()

    /**
     * 把一段资源释放动作登记到当前脚本会话上。
     *
     * 脚本用 `HookExtensionsKt.hookBefore/hookAfter` 直接建的 hook 拿不到插件实例，
     * 只能靠这里兜住：否则脚本卸载后 hook 还挂在宿主方法上，回调会打进已销毁的会话。
     */
    fun registerSessionHook(release: () -> Unit) {
        val session = currentSession.get() ?: 0L
        if (session == 0L) return
        synchronized(sessionHooks) {
            sessionHooks.getOrPut(session) { mutableListOf() }.add(release)
        }
    }

    private fun releaseSessionHooks(session: Long) {
        val hooks = synchronized(sessionHooks) { sessionHooks.remove(session) } ?: return
        for (release in hooks) {
            try {
                release()
            } catch (_: Throwable) {
            }
        }
    }

    /** 脚本入口统一标记当前会话，供 [registerSessionHook] 判断归属。 */
    private inline fun <T> asSession(handle: Long, block: () -> T): T {
        val prev = currentSession.get()
        currentSession.set(handle)
        return try {
            block()
        } finally {
            if (prev == null || prev == 0L) currentSession.remove() else currentSession.set(prev)
        }
    }

    /**
     * 抢闸门。
     *
     * 一百多个脚本线程同时排队时，闸门在释放的瞬间就会被下一个线程接走，
     * 几乎不存在「空闲窗口」，主线程隔几毫秒来碰一次运气基本碰不到，
     * 于是界面回调（图片渲染、点击）要等整批下载线程跑完才轮到。
     * 所以主线程来抢之前先挂个号，脚本线程看到挂号就短暂让一让，
     * 主线程拿回锁后立刻取消挂号。
     */
    private fun acquireGate() {
        if (onMainThread()) {
            mainWaiting.incrementAndGet()
            val t0 = System.nanoTime()
            try {
                // 不能用无超时的 lock()：那样主线程会排到一长串脚本线程的队尾，
                // 只能按 FIFO 依次等它们各自跑完一段，界面上就是几十秒不动。
                // 改成每 1ms 重新抢一次（tryLock 会先插队尝试），脚本线程看到挂号会让路。
                var spins = 0
                while (!gate.tryLock(1L, TimeUnit.MILLISECONDS)) {
                    spins++
                    if (spins == 2000) RbshPerf.log("gate-main-stuck", "主线程等闸门已超过 2s")
                }
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                gate.lock()
            } finally {
                mainWaiting.decrementAndGet()
            }
            val waitMs = (System.nanoTime() - t0) / 1_000_000L
            if (waitMs > 300L) {
                RbshPerf.log("gate-main", "主线程等闸门 ${waitMs}ms")
            }
            return
        }
        val t0 = System.nanoTime()
        var waited = 0L
        while (mainWaiting.get() > 0 && waited < MAIN_YIELD_NANOS) {
            LockSupport.parkNanos(100_000L)
            waited += 100_000L
        }
        gate.lock()
        val waitMs = (System.nanoTime() - t0) / 1_000_000L
        if (waitMs > 300L) {
            RbshPerf.log("gate-bg", "脚本线程等闸门 ${waitMs}ms 线程=${Thread.currentThread().name}")
        }
    }

    /** 主线程让出的最长退让时间（毫秒）。超过这个时间脚本线程不再理会挂号，避免被饿死。 */
    private const val MAIN_YIELD_NANOS = 2_000_000L

    /**
     * 串行执行一次 eval。
     *
     * [path] 是当前脚本文件路径、[root] 是脚本根目录：脚本声明 `package a.b;`
     * 时按 `<root>/a/b/Xxx.java` 布局解析并可按需加载同包类型。
     */
    fun eval(handle: Long, script: String, path: String? = null, root: String? = null): Int =
        gate.locked {
            if (!isSessionAlive(handle)) -1
            else {
                // 新一轮 eval 与 run_file 里的 clear_script_objects 对齐：
                // 上一轮的脚本对象 id 已失效，代理缓存必须一并作废。
                JavaBridge.clearScriptProxies()
                asSession(handle) { nativeEval(handle, script, path, root) }
            }
        }

    /** 串行执行一次脚本 lambda 回调。 */
    fun lambdaCall(handle: Long, lambdaId: Long, method: String, args: Array<Any?>?): Any? =
        gate.locked {
            if (!isSessionAlive(handle)) null
            else asSession(handle) { nativeLambdaCall(handle, lambdaId, method, args) }
        }

    /** 串行执行一次脚本对象回调。 */
    fun scriptCall(handle: Long, scriptId: Long, method: String, args: Array<Any?>?): Any? =
        gate.locked {
            if (!isSessionAlive(handle)) null
            else asSession(handle) { nativeScriptCall(handle, scriptId, method, args) }
        }

    /** 串行执行一次生成子类的方法回调。 */
    fun subclassCall(
        handle: Long,
        token: Long,
        method: String,
        self: Any?,
        args: Array<Any?>?
    ): Any? = gate.locked {
        if (!isSessionAlive(handle)) null
        else asSession(handle) { nativeSubclassCall(handle, token, method, self, args) }
    }

    /** 注入顶层变量：脚本里直接按名字读，等价于 BeanShell 的 `interpreter.set`。 */
    fun setGlobal(handle: Long, name: String, value: Any?): Int =
        gate.locked { nativeSetGlobal(handle, name, value) }

    /** 注入顶层函数：脚本里直接按名字调，等价于 BeanShell 的 `nameSpace.setMethod`。 */
    fun defineFunction(handle: Long, name: String, receiver: Any, method: String): Int =
        gate.locked { nativeDefineFunction(handle, name, receiver, method) }

    /** 顶层是否有同名函数（脚本函数或宿主注入的）。 */
    fun hasFunction(handle: Long, name: String): Boolean =
        gate.locked { nativeHasFunction(handle, name) }

    /** 串行执行一次按名字的顶层函数回调。 */
    fun callFunction(handle: Long, name: String, args: Array<Any?>?): Any? =
        gate.locked {
            if (!isSessionAlive(handle)) null
            else asSession(handle) { nativeCallFunction(handle, name, args) }
        }

    /**
     * 完全让出闸门（含重入层数），返回之后恢复需要的次数。
     *
     * 给 `JavaBridge` 的两处「等待别的线程执行脚本」用：
     * `ui(...)` 等主线程跑完动作，以及 `Thread.sleep` 这类阻塞调用等外部事件；
     * 若调用方仍握着闸门，被等的脚本回调就进不来，两边互等到超时。
     *
     * 解锁前必须先 [nativeSuspend] 把本线程的调用帧（作用域栈、`this` 栈、
     * 类栈）从会话里摘走：解锁之后别的线程随时会进入同一会话，
     * 若两边的帧留在同一个 `scopes` 里交错 push/pop，
     * 恢复后局部变量会「消失」并报未定义变量。
     */
    fun releaseGate(): Int {
        if (!gate.isHeldByCurrentThread) return 0
        val hold = gate.holdCount
        if (!nativeSuspend()) {
            // 帧没摘干净就解锁，别的线程进入同一会话后两边帧会交错，
            // 恢复后局部变量「消失」并报未定义变量（缺陷 #1 的原症状）。
            // 宁可本次不让出闸门（等的一方会走到超时），也不进入半挂起状态。
            Log.e(TAG, "nativeSuspend failed: call frames not taken, gate stays locked")
            return 0
        }
        repeat(hold) { gate.unlock() }
        return hold
    }

    /**
     * 恢复 [releaseGate] 让出的层数；拿到闸门后把挂起时摘走的帧接回来。
     *
     * 只有 `hold > 0`（即 [releaseGate] 里 `nativeSuspend` 成功）才会走到 [nativeResume]，
     * 失败的那次调用原地返回 0，两侧保持一致。
     */
    fun reacquireGate(hold: Int) {
        if (hold == 0) return
        repeat(hold) { reenterGate() }
        nativeResume()
    }

    /**
     * 阻塞调用返回后重新进闸门。
     *
     * 不能直接排到队尾：一张图有六七个阻塞点，一百多张图并发时队尾有上千个等待者，
     * 先开始的线程每次阻塞返回都要重新穿越一遍整条队伍，首图就被拖成几十秒。
     * 非公平锁的 `tryLock()` 会先插队尝试，正常能立刻续上；拿不到再退回排队。
     * 主线程已经挂号等锁时不插队，否则脚本线程会把主线程挤在后面。
     */
    private fun reenterGate() {
        if (mainWaiting.get() == 0 && gate.tryLock()) return
        acquireGate()
    }

    /**
     * 不阻塞地抢闸门：抢到返回 true，调用方用完必须 [exitGate]；抢不到返回 false。
     *
     * 给主线程的脚本回调（点击、`runOnUiThread` 投递的 Runnable）用：
     * 主线程不能为了等闸门而挂起，否则脚本线程在下载图片期间整个界面都会冻住。
     * [timeoutMs] 大于 0 时最多等这么久（期间脚本线程会让路），用于等一小会儿就能拿到的场景。
     */
    fun tryEnterGate(timeoutMs: Long = 0L): Boolean {
        if (!onMainThread()) return gate.tryLock()
        mainWaiting.incrementAndGet()
        try {
            return if (timeoutMs <= 0L) gate.tryLock()
            else gate.tryLock(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            return false
        } finally {
            mainWaiting.decrementAndGet()
        }
    }

    /** 释放 [tryEnterGate] 抢到的闸门。 */
    fun exitGate() {
        gate.unlock()
    }

    /** 已经持有闸门时的 lambda 回调（不再重复加锁）。 */
    fun lambdaCallEntered(handle: Long, lambdaId: Long, method: String, args: Array<Any?>?): Any? =
        if (!isSessionAlive(handle)) null
        else asSession(handle) { nativeLambdaCall(handle, lambdaId, method, args) }

    /** 已经持有闸门时的生成子类回调（不再重复加锁）。 */
    fun subclassCallEntered(
        handle: Long,
        token: Long,
        method: String,
        self: Any?,
        args: Array<Any?>?
    ): Any? =
        if (!isSessionAlive(handle)) null
        else asSession(handle) { nativeSubclassCall(handle, token, method, self, args) }

    /**
     * 销毁会话，必须经闸门。
     *
     * [setGlobal] / [defineFunction] / [hasFunction] 等入口是在调用方线程直接进 native 访问
     * `Session` 的，销毁若绕过闸门，就会和仍在进行中的调用撞车（use-after-free）。
     */
    fun destroy(handle: Long) {
        if (handle == 0L) return
        gate.locked {
            // 先摘牌再释放：摘牌之后任何回调都进不了原生侧，不会踩到已释放的会话
            liveSessions.remove(handle)
            // 脚本自己注册的 hook 挂在宿主方法上，必须随会话一起撤掉
            releaseSessionHooks(handle)
            nativeDestroy(handle)
        }
    }

    private inline fun <T> ReentrantLock.locked(block: () -> T): T {
        acquireGate()
        try {
            return block()
        } finally {
            unlock()
        }
    }

    external fun nativeCreate(host: BshHost): Long

    external fun nativeEval(handle: Long, script: String, path: String?, root: String?): Int

    external fun nativeDestroy(handle: Long)

    /** Java 函数式接口代理回调：按注册 id 调用脚本 lambda。 */
    external fun nativeLambdaCall(
        handle: Long,
        lambdaId: Long,
        method: String,
        args: Array<Any?>?
    ): Any?

    /** 脚本对象代理回调：按注册 id 调用脚本实例方法。 */
    external fun nativeScriptCall(
        handle: Long,
        scriptId: Long,
        method: String,
        args: Array<Any?>?
    ): Any?

    /** 生成子类的方法回调：按 token 找回脚本闭包。 */
    external fun nativeSubclassCall(
        handle: Long,
        token: Long,
        method: String,
        self: Any?,
        args: Array<Any?>?
    ): Any?

    external fun nativeSetGlobal(handle: Long, name: String, value: Any?): Int

    external fun nativeDefineFunction(
        handle: Long,
        name: String,
        receiver: Any,
        method: String
    ): Int

    external fun nativeHasFunction(handle: Long, name: String): Boolean

    external fun nativeCallFunction(handle: Long, name: String, args: Array<Any?>?): Any?

    /**
     * 把本线程的调用帧从会话里摘出来，由 [releaseGate] 在解锁前调用。
     *
     * 与 [nativeResume] 在同一线程成对出现；Rust 侧按线程栈配对，
     * 支持同一线程多层挂起（嵌套的 `ui(...)` / 阻塞调用）。
     *
     * 返回 `false` 表示 native 侧摘帧时 panic（帧可能只摘了一半），
     * 调用方必须据此保持闸门不放行，并且**不能**再调 [nativeResume]。
     */
    external fun nativeSuspend(): Boolean

    /** 把 [nativeSuspend] 摘走的调用帧接回会话，由 [reacquireGate] 在加锁后调用。 */
    external fun nativeResume()
}

/** Rust 侧脚本 lambda 在 Java 中的标记对象。 */
internal class LambdaHandle(val session: Long, val id: Long)

/**
 * Rust 侧脚本实例对象在 Java 中的标记对象，回到解释器时还原为原实例。
 *
 * Java 容器（List/Map/Set）会对元素调用 equals/hashCode/toString，
 * 因此这里转交给脚本方法，避免「同一个脚本对象」在 Java 侧退化成引用比较。
 */
internal class ScriptHandle(val session: Long, val id: Long) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        // id 只在所属会话内唯一，跨会话可能撞车；也不能把别的会话的句柄丢给解释器查。
        if (other is ScriptHandle && other.session != session) return false
        return try {
            NativeBsh.scriptCall(session, id, "equals", arrayOf(other)) as? Boolean ?: false
        } catch (t: Throwable) {
            false
        }
    }

    override fun hashCode(): Int = try {
        NativeBsh.scriptCall(session, id, "hashCode", emptyArray()) as? Int ?: id.hashCode()
    } catch (t: Throwable) {
        id.hashCode()
    }

    override fun toString(): String = try {
        NativeBsh.scriptCall(session, id, "toString", emptyArray()) as? String ?: "ScriptObj"
    } catch (t: Throwable) {
        "ScriptObj"
    }
}

/**
 * 临时性能埋点，logcat 用 `adb logcat -s RbshPerf` 看。
 *
 * 同一个 key 每秒最多打一条，避免高频路径把日志刷爆。
 */
internal object RbshPerf {
    private const val TAG = "RbshPerf"
    private val lastAt = java.util.concurrent.ConcurrentHashMap<String, Long>()

    fun log(key: String, message: String) {
        val now = System.nanoTime()
        val prev = lastAt.put(key, now) ?: 0L
        if (prev != 0L && now - prev < 1_000_000_000L) return
        Log.w(TAG, message)
    }
}
