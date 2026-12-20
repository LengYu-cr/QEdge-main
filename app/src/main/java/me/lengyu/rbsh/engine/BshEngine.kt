package me.lengyu.rbsh.engine

import android.util.Log
import java.io.Closeable
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

private const val TAG = "rbsh"

/** 脚本执行线程栈大小：需支撑解释器最深 500 层递归。 */
private const val EVAL_STACK_SIZE = 16L * 1024 * 1024

/** close 时等待工作线程退出的时长（秒）：等不到就强停再等一轮。 */
private const val CLOSE_WAIT_SECONDS = 5L

/** 后台清理线程等待工作线程退出的时长（秒）：超时放弃销毁，宁可泄漏。 */
private const val CLEANUP_WAIT_SECONDS = 30L

/**
 * Kotlin 侧的解释器门面。一个实例对应一个长期存活的会话，
 * 多次 eval 之间保留变量与函数；由调用方在需要干净环境时 close。
 */
class BshEngine private constructor(initialHandle: Long) : Closeable {

    /**
     * 会话句柄；0 表示已被 close 认领（所有权转移）。
     *
     * 用 CAS 认领而不是「先销毁再置 0」：重入 close、超时 close、并发 close
     * 都只有一个线程能拿到非 0 的句柄去销毁，其余线程直接返回。
     */
    private val handle = AtomicLong(initialHandle)

    /**
     * 复用一条大栈工作线程：每次 eval 都新建 16MB 栈线程在交互式 REPL 里开销明显。
     * 设为 daemon，避免进程退出时被它挂住。
     */
    private val worker: ExecutorService = Executors.newSingleThreadExecutor { r ->
        Thread(null, r, "rbsh-eval", EVAL_STACK_SIZE).apply { isDaemon = true }
    }

    /** 标记当前线程就是工作线程，用于识别重入，避免单线程池自己等自己。 */
    private val onWorkerThread = ThreadLocal<Boolean>()

    /**
     * @return 0 表示成功；非 0 表示脚本执行失败
     *
     * 脚本递归受解释器 MAX_DEPTH 限制（500 层），每层在原生栈上占用较多空间，
     * 协程默认线程栈（约 1MB）不足以支撑，故放到独立的大栈线程执行。
     */
    fun eval(script: String): Int = eval(script, null, null)

    /** [path] 是当前脚本文件路径、[root] 是脚本根目录，用于解析 `package` 与同包类型。 */
    fun eval(script: String, path: String?, root: String?): Int =
        onWorker { NativeBsh.eval(handle.get(), script, path, root) }

    /** 注入顶层变量：脚本里直接按名字读（对应 BeanShell 的 `interpreter.set`）。 */
    fun setGlobal(name: String, value: Any?): Int =
        NativeBsh.setGlobal(handle.get(), name, value)

    /** 注入顶层函数：脚本里直接按名字调（对应 BeanShell 的 `nameSpace.setMethod`）。 */
    fun defineFunction(name: String, receiver: Any, method: String): Int =
        NativeBsh.defineFunction(handle.get(), name, receiver, method)

    /** 顶层是否有同名函数（脚本函数或宿主注入的）。 */
    fun hasFunction(name: String): Boolean = NativeBsh.hasFunction(handle.get(), name)

    /** 按名字调用顶层函数，返回值原样交回；脚本递归同样需要大栈线程。 */
    fun callFunction(name: String, vararg args: Any?): Any? =
        onWorker { NativeBsh.callFunction(handle.get(), name, arrayOf(*args)) }

    /** 在 16MB 栈的工作线程执行，并把线程里的异常与返回值带回调用方。 */
    private fun <T> onWorker(block: () -> T): T {
        // 已经在工作线程上（脚本 → Java → 宿主桥 → 再次 eval）：直接执行。
        // 单线程池提交后等待会死锁，且栈大小本就满足要求。
        if (onWorkerThread.get() == true) return block()
        val task = Callable {
            onWorkerThread.set(true)
            try {
                block()
            } finally {
                onWorkerThread.remove()
            }
        }
        // 当前线程可能正握着闸门（脚本 lambda 被 Java 回调后又在里面调 loadJava/ui 这类
        // 需要重新求值的宿主 API）。不先让出，worker 抢不到闸门，这里又等它，
        // 两边互锁到主线程 ANR。让出期间本线程的调用帧由 nativeSuspend 摘走。
        val hold = NativeBsh.releaseGate()
        try {
            val future = worker.submit(task)
            return try {
                future.get()
            } catch (e: ExecutionException) {
                throw e.cause ?: e
            }
        } finally {
            NativeBsh.reacquireGate(hold)
        }
    }

    /**
     * 关闭会话。顺序固定为「认领句柄 → 停线程 → 确认线程已终止 → 销毁会话」：
     * 正在执行（或已排队）的 eval 仍在读写 Session，若先销毁就是 use-after-free。
     *
     * 句柄用 CAS 认领（[handle] 从非 0 置 0），并发 close / 重入 close 只有一个线程拿到销毁权。
     * 重入（在脚本回调里 close，当前线程就是工作线程）不能自己等自己：交给后台线程等终止后销毁。
     */
    override fun close() {
        val h = claimHandle()
        if (h == 0L) return
        worker.shutdown()
        if (onWorkerThread.get() == true) {
            // 重入：外层 nativeEval 仍在栈上，必须等它跑完（工作线程退出）后才能销毁。
            startCleanup(h)
            return
        }
        try {
            if (!worker.awaitTermination(CLOSE_WAIT_SECONDS, TimeUnit.SECONDS)) {
                worker.shutdownNow()
                if (!worker.awaitTermination(CLOSE_WAIT_SECONDS, TimeUnit.SECONDS)) {
                    // 线程仍未退出（native 侧阻塞且不响应中断）：宁可泄漏会话也不能 UAF。
                    logDestroySkipped(h, "worker did not terminate")
                    return
                }
            }
            NativeBsh.destroy(h)
        } catch (e: InterruptedException) {
            worker.shutdownNow()
            Thread.currentThread().interrupt()
            // 等不到结果，交给后台线程确认终止后再销毁。
            startCleanup(h)
        }
    }

    /** CAS 认领句柄：返回非 0 表示本次调用获得销毁权，0 表示已被别的 close 认领。 */
    private fun claimHandle(): Long {
        while (true) {
            val cur = handle.get()
            if (cur == 0L) return 0L
            if (handle.compareAndSet(cur, 0L)) return cur
        }
    }

    private fun startCleanup(h: Long) {
        Thread({ destroyWhenTerminated(h) }, "rbsh-cleanup").apply { isDaemon = true }.start()
    }

    /** 只在确认工作线程已退出后销毁会话；等不到就放弃（泄漏优于 use-after-free）。 */
    private fun destroyWhenTerminated(h: Long) {
        try {
            if (worker.awaitTermination(CLEANUP_WAIT_SECONDS, TimeUnit.SECONDS)) {
                NativeBsh.destroy(h)
            } else {
                logDestroySkipped(h, "worker did not terminate within ${CLEANUP_WAIT_SECONDS}s")
            }
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            logDestroySkipped(h, "cleanup interrupted")
        }
    }

    private fun logDestroySkipped(h: Long, reason: String) {
        Log.e(TAG, "session $h not destroyed: $reason (leak preferred over use-after-free)")
    }

    companion object {
        /* Java 侧（PluginCompiler 等）按 `BshEngine.xxx()` 直接调用，需要静态桥接。 */
        @JvmStatic
        fun isAvailable(): Boolean = NativeBsh.isLoaded

        @JvmStatic
        fun loadError(): String? = NativeBsh.loadError

        @JvmStatic
        fun create(host: BshHost): BshEngine? {
            if (!NativeBsh.isLoaded) return null
            // 必须走 NativeBsh.create：会话要登记到 sessionHandles，
            // 销毁后残留回调才能被识别成空操作，而不是踩已释放的 Session。
            val handle = NativeBsh.create(host)
            return if (handle == 0L) null else BshEngine(handle)
        }
    }
}
