package me.lengyu.rbsh.engine

import android.app.Activity
import android.os.Handler
import android.os.Looper
import java.lang.invoke.MethodHandles
import java.lang.ref.WeakReference
import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.GenericArrayType
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.lang.reflect.ParameterizedType
import java.lang.reflect.Type
import java.lang.reflect.TypeVariable
import java.lang.reflect.WildcardType
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Rust 解释器与 Java 反射之间的唯一通道。
 *
 * Rust 侧只会调用这里的固定静态方法，方法名/重载/装箱都由 Kotlin 处理。
 */
internal object JavaBridge {

    private val NONE = Any()
    private val classCache = ConcurrentHashMap<String, Any>()

    /**
     * 宿主提供的 ClassLoader 链（可选）。
     *
     * 脚本默认只能看见引擎自身 loader 上的类（framework 类 + 模块类）。宿主类
     * （`com.tencent.*`）、插件自己 `loadDex` 进来的类都不在这条链上，脚本里
     * `new Xxx()`、`getInterface(Xxx.class)` 会直接报「找不到类」。
     * 宿主在启动时调一次 [installHostClassLoader]，之后类名解析和子类生成的
     * parent 都会先经过它。
     */
    @Volatile
    private var hostLoader: ClassLoader? = null

    /**
     * 安装宿主 ClassLoader 链。传 null 表示回到「只用引擎 loader」的默认行为。
     *
     * 必须在 `BshEngine.create()` 之后、`eval()` 之前调用。
     */
    @JvmStatic
    fun installHostClassLoader(loader: ClassLoader?) {
        hostLoader = loader
        // 名字→Class 的解析结果与 loader 绑定，必须重建（含「找不到」的负缓存）。
        classCache.clear()
        fieldTypeCache.clear()
        // 以 Class 为键的反射表与 loader 无关：Class 是 identity 键，换了 loader 只会
        // 多出新键，不会串类。重跑时保留它们，省掉每个宿主类重新走
        // getMethods()/declaredMethods() 建候选表的开销；只做上限淘汰控制滞留。
        trimReflectCaches()
    }

    /** 以 Class 为键的反射表上限；超过后淘汰约 1/4，避免跨插件/loader 无限滞留。 */
    private const val MAX_REFLECT_ENTRIES = 4096

    private fun trimReflectCaches() {
        trim(methodCache)
        trim(methodTableCache)
        trim(ctorTableCache)
        trim(ctorCache)
        trim(blockingCache)
    }

    private fun trim(map: ConcurrentHashMap<*, *>) {
        if (map.size <= MAX_REFLECT_ENTRIES) return
        var n = map.size / 4
        val it = map.keys.iterator()
        while (n-- > 0 && it.hasNext()) {
            it.next()
            it.remove()
        }
    }

    /** 供 [SubclassGen] 取宿主 loader，生成子类时拼进 parent 链。 */
    internal fun hostClassLoader(): ClassLoader? = hostLoader

    /**
     * 清掉类名解析与方法缓存（含「找不到」的负缓存）。
     *
     * 宿主 `loadDex` / `loadJar` 追加了新的 ClassLoader 之后必须调一次：`resolveClass` 会把
     * 解析失败永久记成负缓存，而脚本在 `loadDex` 之前往往已经查过一次同名类。
     */
    @JvmStatic
    fun clearClassCache() {
        classCache.clear()
        methodCache.clear()
        methodTableCache.clear()
        ctorTableCache.clear()
        fieldTypeCache.clear()
    }

    /** 已确认在全部兜底包里都不存在的简单名；跨 loader 有效，理由见 [resolveClass]。 */
    private val fallbackMiss = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /**
     * 简单类名的兜底搜索包，按顺序尝试。
     *
     * 依次试完这些包都找不到才报 Class not found。JDK 部分覆盖日常最常用的包；
     * Android 部分让 `Toast`、`Handler`、`Log` 这类名字不用写全称。
     */
    private val fallbackPackages = arrayOf(
        "java.lang",
        "java.util",
        "java.io",
        "java.text",
        "java.math",
        "java.lang.reflect",
        "java.util.regex",
        "java.util.concurrent",
        "java.util.concurrent.atomic",
        "java.util.concurrent.locks",
        "java.util.function",
        "java.util.stream",
        "java.time",
        "java.time.format",
        "java.nio",
        "java.nio.charset",
        "java.nio.file",
        "java.util.zip",
        "java.net",
        "java.security",
        "javax.crypto",
        "android.os",
        "android.util",
        "android.content",
        "android.text",
        "android.view",
        "android.widget",
        "android.graphics",
        "android.net",
        "android.database",
        "android.database.sqlite",
    )
    private val methodCache = ConcurrentHashMap<MethodKey, CandidateList>()

    /**
     * 每个 Class 的完整方法表（本类 + 父类 + 接口的 public 方法）。
     *
     * 泛型签名查询和运行期按名查找都要遍历方法表。ART 上 `declaredMethods` /
     * `methods` 反射本身很贵（大脚本一次加载要遍历上百次，实测约 5ms/次），
     * 而类的方法集合不会变，按 Class 缓存即可。
     */
    private val methodTableCache = ConcurrentHashMap<Class<*>, List<Method>>()

    /** 每个 Class 的构造器表，理由同 [methodTableCache]。 */
    private val ctorTableCache = ConcurrentHashMap<Class<*>, Array<Constructor<*>>>()

    /** 字段泛型签名的编码结果，键是「类名#字段名」；值为 [NONE] 表示查不到。 */
    private val fieldTypeCache = ConcurrentHashMap<String, Any>()

    // typeTag 的返回值标签，必须与 Rust 侧 java.rs 的 Kind 保持一致。
    private const val TAG_NULL = 0
    private const val TAG_ARRAY = 1
    private const val TAG_STRING = 2
    private const val TAG_INT = 3
    private const val TAG_LONG = 4
    private const val TAG_DOUBLE = 5
    private const val TAG_FLOAT = 6
    private const val TAG_BOOLEAN = 7
    private const val TAG_CHAR = 8
    private const val TAG_SCRIPT = 9
    private const val TAG_OTHER = 10
    private const val TAG_BYTE = 11
    private const val TAG_SHORT = 12
    private const val TAG_LAMBDA = 13

    @JvmStatic
    fun newInstance(className: String, args: Array<Any?>): Any {
        val cls = resolveClass(className) ?: throw IllegalArgumentException("Class or variable not found: $className")
        val cand = findCtor(cls, args)
            ?: throw IllegalArgumentException("No matching constructor for $className/${args.size}")
        val real = if (!cand.varargs && strictArgs(cand.boxes, false, args)) args
        else prepareArgs(cand.types, cand.varargs, args)
        try {
            return cand.ctor.newInstance(*real)
        } catch (e: InvocationTargetException) {
            throw e.targetException
        }
    }

    private var activityRef: WeakReference<Activity>? = null

    /** 由宿主 Activity 安装上下文，供脚本通过 `JavaBridge.activity()` 获取。 */
    fun attach(activity: Activity) {
        activityRef = WeakReference(activity)
    }

    @JvmStatic
    fun activity(): Any? = activityRef?.get()

    /** 把脚本回调切到 UI 线程执行（脚本本身跑在 IO 线程），同步等待结果。 */
    @JvmStatic
    fun ui(action: Runnable) {
        val main = Looper.getMainLooper()
        if (Looper.myLooper() === main) {
            runInline(action)
            return
        }
        // 等待期间必须让出解释器闸门：主线程执行 action 里的脚本代码时要重新进入解释器，
        // 当前线程若仍握着闸门，两边就会互等直到超时（主线程 ANR）。
        val hold = NativeBsh.releaseGate()
        try {
            val latch = CountDownLatch(1)
            var failure: Throwable? = null
            Handler(main).post {
                try {
                    runInline(action)
                } catch (t: Throwable) {
                    failure = t
                } finally {
                    latch.countDown()
                }
            }
            if (!latch.await(10, TimeUnit.SECONDS)) {
                throw IllegalStateException("Timed out waiting for the UI thread")
            }
            failure?.let { throw it }
        } finally {
            NativeBsh.reacquireGate(hold)
        }
    }

    /** 立即执行并等它跑完，不允许被 [scheduleLambda] 推迟（调用方在等结果）。 */
    private fun runInline(action: Runnable) {
        inlineCallback.set(true)
        try {
            action.run()
        } finally {
            inlineCallback.remove()
        }
    }

    @JvmStatic
    fun invoke(target: Any, name: String, args: Array<Any?>): Any? {
        // `Method.invoke(obj, ...)` / `Constructor.newInstance(...)`：脚本里的数组统一装箱成
        // Object[]，若按 `Object...` 直接摊开，`char[]`、`int[]` 这类基本类型数组会被拆成
        // 多个实参。这里改用被反射成员自身的形参类型做匹配，语义与直接调用一致。
        if (name == "invoke" && target is Method) return invokeReflected(target, args)
        if (name == "newInstance" && target is Constructor<*>) {
            return newInstanceReflected(target, args)
        }
        // ART 会裁掉 JDK / 框架类的内部字段（`Integer.value` 等），原生异常只有一句
        // 「No field value in class Ljava/lang/Integer;」，这里换成可操作的提示。
        if (target is Class<*> && (name == "getDeclaredField" || name == "getField")) {
            val candidate = findMethod(Class::class.java, name, args)
                ?: throw IllegalArgumentException(methodNotFound("java.lang.Class", name, args))
            try {
                return call(target, candidate, args)
            } catch (t: NoSuchFieldException) {
                throw fieldLookupError(target, args.firstOrNull() as? String ?: "?", t)
            }
        }
        val candidate = findMethod(target.javaClass, name, args)
            ?: throw IllegalArgumentException(methodNotFound(target.javaClass.name, name, args))
        return call(target, candidate, args)
    }

    /** ART 隐藏了内部字段的类：反射取不到时告诉脚本该用什么公开方法。 */
    private val ART_FIELD_HINTS = mapOf(
        "java.lang.Integer" to "intValue()",
        "java.lang.Long" to "longValue()",
        "java.lang.Short" to "shortValue()",
        "java.lang.Byte" to "byteValue()",
        "java.lang.Float" to "floatValue()",
        "java.lang.Double" to "doubleValue()",
        "java.lang.Boolean" to "booleanValue()",
        "java.lang.Character" to "charValue()",
        "java.lang.String" to "toString()",
    )

    private fun fieldLookupError(
        cls: Class<*>,
        fieldName: String,
        cause: NoSuchFieldException
    ): NoSuchFieldException {
        val hint = ART_FIELD_HINTS[cls.name]?.let {
            "Field \"$fieldName\" of ${cls.name} was refactored by Android ART and is no longer exposed; use $it instead"
        } ?: "${cls.name} has no reflectively accessible field \"$fieldName\" (it may have been stripped by ART; use getDeclaredFields() to inspect the actual field names)"
        return NoSuchFieldException(hint).apply { initCause(cause) }
    }

    /** 反射调用 `Method.invoke`：第一个实参是接收者，其余按被反射方法的形参整理。 */
    private fun invokeReflected(m: Method, args: Array<Any?>): Any? {
        val receiver = args.getOrNull(0)
        val actual = if (args.size > 1) args.copyOfRange(1, args.size) else emptyArray()
        try {
            m.isAccessible = true
            val real = prepareArgs(m.parameterTypes, m.isVarArgs, actual)
            return m.invoke(receiver, *real)
        } catch (e: InvocationTargetException) {
            throw e.targetException
        }
    }

    /** 反射调用 `Constructor.newInstance`：实参按构造器形参整理。 */
    private fun newInstanceReflected(ctor: Constructor<*>, args: Array<Any?>): Any {
        try {
            ctor.isAccessible = true
            val real = prepareArgs(ctor.parameterTypes, ctor.isVarArgs, args)
            return ctor.newInstance(*real)
        } catch (e: InvocationTargetException) {
            throw e.targetException
        }
    }

    @JvmStatic
    fun callStatic(className: String, name: String, args: Array<Any?>): Any? {
        // `Class.forName(String)` 是 @CallerSensitive：通过 Method.invoke 反射调用时，
        // 调用者帧全部来自 JDK 反射，解析出的 classloader 为 null（BootClassLoader），
        // 于是 App 自身的类会抛 ClassNotFoundException。这里直接按脚本语义查找。
        if (name == "forName" && args.size == 1 && resolveClass(className) === Class::class.java) {
            val n = args[0] as? String ?: throw IllegalArgumentException("Class name must be a string")
            return forName(n)
        }
        val cls = resolveClass(className) ?: throw IllegalArgumentException("Class or variable not found: $className")
        val candidate = findMethod(cls, name, args)
            ?: throw IllegalArgumentException(methodNotFound(className, name, args, static = true))
        return call(null, candidate, args)
    }

    @JvmStatic
    fun getStaticField(className: String, name: String): Any? {
        val cls = resolveClass(className) ?: throw IllegalArgumentException("Class or variable not found: $className")
        val field = findField(cls, name)
            ?: throw IllegalArgumentException("No such field: $name for class: $className")
        field.isAccessible = true
        return field.get(null)
    }

    @JvmStatic
    fun getField(target: Any, name: String): Any? {
        val field = findField(target.javaClass, name)
            ?: throw IllegalArgumentException("No such field: $name for class: ${target.javaClass.name}")
        field.isAccessible = true
        return field.get(target)
    }

    // ---------------------------------------------------------------- 句柄表
    //
    // Rust 侧脚本持有的 Java 对象不再逐个建全局引用，而是登记到按会话的句柄表：
    // 每个对象占一个槽位，Rust 只记（会话, 槽位），用到时从表里读（局部引用）。
    // 表按固定大小的块分配，块数组一经创建不再替换，Rust 可以按块缓存表引用。

    /** 每块的槽位数，必须是 2 的幂（Rust 侧用移位算块号和块内下标）。 */
    private const val HANDLE_CHUNK = 1024

    /** 弱化的槽位：只弱持有对象；`ref` 为 null 表示对象已被回收（槽位仍占着，直到 Rust 归还）。 */
    private class WeakSlot(val id: Long, var ref: WeakReference<Any?>?)

    /** 按会话的句柄表：`chunks` 的块数组不替换，`free` 是空闲槽位栈。 */
    private class HandleTable {
        val chunks = ArrayList<Array<Any?>>()
        /** 已分配过的槽位区间是 [0, high)。 */
        var high = 0
        var free = IntArray(64)
        var freeN = 0
        /** 弱化过的槽位下标；可能含已复用的陈旧项，扫描时顺带剔除。 */
        val weakSlots = ArrayList<Int>()

        fun alloc(obj: Any?): Int {
            val i = if (freeN > 0) free[--freeN] else {
                if (high == chunks.size * HANDLE_CHUNK) chunks.add(arrayOfNulls(HANDLE_CHUNK))
                val n = high
                high += 1
                n
            }
            chunks[i / HANDLE_CHUNK][i % HANDLE_CHUNK] = obj
            return i
        }

        fun release(i: Int) {
            chunks[i / HANDLE_CHUNK][i % HANDLE_CHUNK] = null
            if (freeN == free.size) free = free.copyOf(free.size * 2)
            free[freeN++] = i
        }

        /** 第 `i` 个槽位的对象：强持有的直接返回，弱化的看引用是否还在，已回收返回 null。 */
        fun get(i: Int): Any? {
            val v = chunks[i / HANDLE_CHUNK][i % HANDLE_CHUNK]
            return if (v is WeakSlot) v.ref?.get() else v
        }
    }

    private val handleTables = java.util.concurrent.ConcurrentHashMap<Long, HandleTable>()

    /** 句柄表已销毁的会话。之后的分配一律拒绝：再建一张新表也没有人负责清。 */
    private val destroyedSessions = java.util.concurrent.ConcurrentHashMap.newKeySet<Long>()

    /** 登记一个对象，返回槽位；会话已销毁返回 -1。 */
    @JvmStatic
    fun handleAlloc(session: Long, obj: Any?): Int {
        if (session in destroyedSessions) return -1
        val t = handleTables.getOrPut(session) { HandleTable() }
        // 与 handleDestroy 竞争时可能刚建出一张没人清的表：撤掉并拒绝。
        if (session in destroyedSessions) {
            handleTables.remove(session)
            return -1
        }
        return t.alloc(obj)
    }

    /** 归还槽位；会话表已销毁时忽略。 */
    @JvmStatic
    fun handleRelease(session: Long, slot: Int) {
        handleTables[session]?.release(slot)
    }

    /** 取第 `n` 块的数组；会话或块不存在时返回 null。 */
    @JvmStatic
    fun handleChunk(session: Long, n: Int): Any? =
        handleTables[session]?.chunks?.getOrNull(n)

    /** 把槽位改成弱持有；槽位已被弱化或已空时什么也不做。 */
    @JvmStatic
    fun handleWeaken(session: Long, slot: Int, id: Long) {
        val t = handleTables[session] ?: return
        val v = t.chunks.getOrNull(slot / HANDLE_CHUNK)?.get(slot % HANDLE_CHUNK) ?: return
        if (v is WeakSlot) return
        t.chunks[slot / HANDLE_CHUNK][slot % HANDLE_CHUNK] = WeakSlot(id, WeakReference(v))
        t.weakSlots.add(slot)
    }

    /** 弱化槽位的对象；Java 仍持有就返回它，已被回收返回 null。 */
    @JvmStatic
    fun handleGet(session: Long, slot: Int): Any? =
        handleTables[session]?.get(slot)

    /** 弱化槽位被回收后 Rust 重建了代理：改回强持有。 */
    @JvmStatic
    fun handleSet(session: Long, slot: Int, obj: Any?) {
        val t = handleTables[session] ?: return
        t.chunks.getOrNull(slot / HANDLE_CHUNK)?.set(slot % HANDLE_CHUNK, obj)
    }

    /**
     * 收割已回收的弱化槽位：记下「已清」、从弱位表移除，返回 (lambda id, 槽位) 对。
     * 槽位本身不释放，等 Rust 归还，避免 Rust 仍持有的下标被别的对象复用。
     */
    @JvmStatic
    fun handleCollectWeak(session: Long): LongArray {
        val t = handleTables[session] ?: return LongArray(0)
        val out = ArrayList<Long>()
        var w = 0
        for (i in t.weakSlots) {
            val v = t.chunks.getOrNull(i / HANDLE_CHUNK)?.get(i % HANDLE_CHUNK)
            if (v !is WeakSlot) continue  // 槽位已复用
            if (v.ref?.get() == null) {
                v.ref = null
                out.add(v.id)
                out.add(i.toLong())
            } else {
                t.weakSlots[w++] = i
            }
        }
        while (t.weakSlots.size > w) t.weakSlots.removeAt(t.weakSlots.size - 1)
        val arr = LongArray(out.size)
        for (k in out.indices) arr[k] = out[k]
        return arr
    }

    /** 会话销毁：清空所有槽位后丢弃表。 */
    @JvmStatic
    fun handleDestroy(session: Long) {
        destroyedSessions.add(session)
        handleTables.remove(session)?.chunks?.forEach { a -> java.util.Arrays.fill(a, null) }
    }

    @JvmStatic
    fun toStringValue(value: Any?): String = value?.toString() ?: "null"

    @JvmStatic
    fun isClass(name: String): Boolean = resolveClass(name) != null

    /** Java 数组装箱成 Object[]（基本类型数组也适用）；非数组返回 null。 */
    @JvmStatic
    fun boxArray(value: Any?): Array<Any?>? {
        if (value == null || !value.javaClass.isArray) return null
        val len = java.lang.reflect.Array.getLength(value)
        return Array(len) { i -> java.lang.reflect.Array.get(value, i) }
    }

    /**
     * 返回值分类标签。
     *
     * Rust 侧原先要逐个 `IsInstanceOf`（String/Integer/.../ScriptHandle）才能决定
     * 怎么转换，一次返回值就是十几次 JNI 调用；改成由 Java 侧一次判完后返回标签，
     * Rust 只做一次静态调用。
     */
    @JvmStatic
    fun typeTag(value: Any?): Int = tagOf(value)

    private fun tagOf(value: Any?): Int {
        if (value == null) return TAG_NULL
        if (value.javaClass.isArray) return TAG_ARRAY
        return when (value) {
            is String -> TAG_STRING
            is Int -> TAG_INT
            is Long -> TAG_LONG
            is Byte -> TAG_BYTE
            is Short -> TAG_SHORT
            is Double -> TAG_DOUBLE
            is Float -> TAG_FLOAT
            is Boolean -> TAG_BOOLEAN
            is Char -> TAG_CHAR
            is ScriptHandle -> TAG_SCRIPT
            // lambda / 方法引用标记对象回到脚本时要还原成原闭包，不能当普通 Java 对象
            is LambdaHandle -> TAG_LAMBDA
            else -> TAG_OTHER
        }
    }

    /** 每个线程一个，Rust 取走 tag 和 value 之后内容即失效。 */
    private val retHolder = ThreadLocal<RetHolder>()

    /** 把返回值连同分类标签交给 Rust，省掉 Rust 再调一次 `typeTag` 的 JNI 往返。 */
    private fun ret(value: Any?): RetHolder {
        val h = retHolder.get() ?: RetHolder().also { retHolder.set(it) }
        h.tag = tagOf(value)
        h.value = value
        return h
    }

    @JvmStatic
    fun invokeRet(target: Any, name: String, args: Array<Any?>): RetHolder = ret(invoke(target, name, args))

    @JvmStatic
    fun superInvokeRet(self: Any, superName: String, name: String, args: Array<Any?>): RetHolder =
        ret(superInvoke(self, superName, name, args))

    /**
     * `super.m()`：脚本类继承 Java 类时，按父类的方法做非虚调用，不经过子类的重写。
     * 普通反射的 `Method.invoke` 是虚调用，会再次回到脚本重写的方法上。
     */
    private fun superInvoke(self: Any, superName: String, name: String, args: Array<Any?>): Any? {
        val cls = resolveClass(superName) ?: throw IllegalArgumentException("class not found: $superName")
        val c = findMethod(cls, name, args)
            ?: throw IllegalArgumentException(methodNotFound(superName, name, args))
        val m = c.method
        val handle = trustedLookup(m.declaringClass).unreflectSpecial(m, m.declaringClass).bindTo(self)
        val real = prepareArgs(c.types, c.varargs, args)
        return handle.invokeWithArguments(*real)
    }

    @JvmStatic
    fun callStaticRet(className: String, name: String, args: Array<Any?>): RetHolder =
        ret(callStatic(className, name, args))

    @JvmStatic
    fun newInstanceRet(className: String, args: Array<Any?>): RetHolder = ret(newInstance(className, args))

    @JvmStatic
    fun getFieldRet(target: Any, name: String): RetHolder = ret(getField(target, name))

    @JvmStatic
    fun getStaticFieldRet(className: String, name: String): RetHolder = ret(getStaticField(className, name))

    @JvmStatic
    fun isInstance(value: Any?, className: String): Boolean {
        val cls = resolveClass(className) ?: return false
        return cls.isInstance(value)
    }

    /** Rust 侧脚本 lambda 的标记对象工厂。 */
    @JvmStatic
    fun lambdaHandle(session: Long, id: Long): Any = LambdaHandle(session, id)

    /** Rust 侧脚本实例的标记对象工厂。 */
    @JvmStatic
    fun scriptHandle(session: Long, id: Long): Any = ScriptHandle(session, id)

    /** 脚本对象按 id 生成的接口代理缓存：同一对象每次传入都应是同一个代理。 */
    private val scriptProxies = HashMap<Long, HashMap<Class<*>, Any>>()
    private var proxySession = 0L

    /**
     * 每次脚本执行前清空代理缓存。
     *
     * id 取自脚本实例指针低 48 位，跨 eval 会被复用（见 [scriptProxy] 的注释），
     * 只在会话切换时清空会让同一会话内每轮 eval 产生的代理永久累积。
     */
    @JvmStatic
    fun clearScriptProxies() {
        scriptProxies.clear()
        proxySession = 0L
    }

    /**
     * bsh 的文案：`Method name(t1, t2) not found in class'X'`（`StringUtil.methodString`）。
     *
     * 参数类型取运行期实参的类名，与 bsh 的 `Types.getTypes(args)` 同一来源。
     */
    private fun methodNotFound(
        owner: String,
        name: String,
        args: Array<Any?>,
        static: Boolean = false,
    ): String {
        val types = args.joinToString(", ") { it?.javaClass?.name ?: "null" }
        return (if (static) "Static method " else "Method ") +
            "$name($types) not found in class'$owner'"
    }

    /** 把脚本对象包装成指定 Java 接口的代理。 */
    @JvmStatic
    fun scriptProxy(session: Long, id: Long, className: String): Any {
        val type = resolveClass(className) ?: throw IllegalArgumentException("Class or variable not found: $className")
        return scriptProxyOf(session, id, type)
    }

    /**
     * 用真实 `Class` 建代理：类名解析会把 Class 降级成字符串，丢掉它自己的
     * ClassLoader；插件 dex / DexClassLoader 里的接口随后按名字再解析必然失败。
     */
    @JvmStatic
    fun scriptProxyForClass(session: Long, id: Long, type: Class<*>): Any =
        scriptProxyOf(session, id, type)

    private fun scriptProxyOf(session: Long, id: Long, type: Class<*>): Any {
        // 会话切换后旧 id 可能被复用，缓存必须整体失效。
        if (session != proxySession) {
            scriptProxies.clear()
            proxySession = session
        }
        val perClass = scriptProxies.getOrPut(id) { HashMap() }
        perClass[type]?.let { return it }
        val loader = type.classLoader ?: JavaBridge::class.java.classLoader
        val proxy = java.lang.reflect.Proxy.newProxyInstance(loader, arrayOf(type)) { p, method, args ->
            val real = args ?: emptyArray()
            when {
                // Object 方法不能落到脚本里查：脚本对象通常没有定义 hashCode，
                // 查不到会抛异常 / 返回 null，调用方（HashMap/HashSet）直接 NPE。
                method.name == "equals" && real.size == 1 -> {
                    val o = real[0]
                    when {
                        // 必须用引用比较：Kotlin 的 `==` 会调 o.equals(p)，代理自比较时
                        // 又绕回本 handler，直接栈溢出。
                        o === p -> true
                        o == null -> false
                        // id 只在单个会话内唯一，跨会话可能重复，必须连会话一起比。
                        o is ScriptHandle -> o.session == session && o.id == id
                        // 脚本没定义 equals 时按引用比较，不能把异常抛给 HashMap/List。
                        else -> try {
                            NativeBsh.scriptCall(session, id, "equals", real) as? Boolean ?: false
                        } catch (t: Throwable) {
                            false
                        }
                    }
                }
                method.name == "hashCode" && real.isEmpty() -> proxyHash(session, id)
                method.name == "toString" && real.isEmpty() -> try {
                    (NativeBsh.scriptCall(session, id, "toString", real) as? String) ?: "ScriptObj"
                } catch (t: Throwable) {
                    "ScriptObj"
                }
                // 接口 default 方法（Predicate.and、Iterator.forEachRemaining）：
                // 脚本里没有对应实现，必须回落接口自己的默认实现。
                isDefaultMethod(method) -> defaultOrScript(p, method, real) {
                    coerce(NativeBsh.scriptCall(session, id, method.name, real), method.returnType)
                }
                else -> topLevelCallback(method) {
                    coerce(NativeBsh.scriptCall(session, id, method.name, real), method.returnType)
                }
            }
        }
        perClass[type] = proxy
        return proxy
    }

    /** 某个类是否存在匹配实参的静态方法。 */
    @JvmStatic
    fun hasStaticMethod(className: String, name: String, args: Array<Any?>): Boolean {
        val cls = resolveClass(className) ?: return false
        val method = findMethod(cls, name, args) ?: return false
        return java.lang.reflect.Modifier.isStatic(method.method.modifiers)
    }

    /** 某个类是否存在指定名字的方法。 */
    @JvmStatic
    fun hasMethod(className: String, name: String): Boolean {
        val cls = resolveClass(className) ?: return false
        return cls.methods.any { it.name == name } || cls.declaredMethods.any { it.name == name }
    }

    /** 某个类型是否是接口。 */
    @JvmStatic
    fun isInterface(className: String): Boolean = resolveClass(className)?.isInterface == true

    /**
     * 函数式接口唯一抽象方法的形参个数；不是函数式接口返回 -1。
     *
     * 脚本 lambda 的参数没有真实签名，`cast` / `instanceof` 只能按 arity 判断兼容性
     * （对应 bsh 的 `BshLambda.isAssignable`）。Object 的三个方法不计入。
     */
    @JvmStatic
    fun functionalArity(className: String): Int = samOf(className)?.second ?: -1

    /** 函数式接口 SAM 的 `(方法名, 形参个数)`；不是函数式接口返回 null。 */
    private fun samOf(className: String): Pair<String, Int>? {
        val cls = resolveClass(className) ?: return null
        if (!cls.isInterface) return null
        val sigs = HashMap<String, Int>()
        for (m in cls.methods) {
            if (!java.lang.reflect.Modifier.isAbstract(m.modifiers)) continue
            if (m.isBridge || m.isSynthetic) continue
            when (m.name) {
                "equals", "hashCode", "toString" -> continue
            }
            sigs[m.name] = m.parameterTypes.size
        }
        if (sigs.size != 1) return null
        return sigs.entries.first().let { it.key to it.value }
    }

    /** 脚本里没有声明类型时，按方法名和参数个数猜测 lambda 要适配的常见函数式接口。 */
    private val KNOWN_SAM_INTERFACES = listOf(
        "java.lang.Runnable", "java.util.concurrent.Callable", "java.util.Comparator",
        "java.util.function.Supplier", "java.util.function.IntSupplier",
        "java.util.function.LongSupplier", "java.util.function.DoubleSupplier",
        "java.util.function.Consumer", "java.util.function.IntConsumer",
        "java.util.function.BiConsumer",
        "java.util.function.Function", "java.util.function.IntFunction",
        "java.util.function.UnaryOperator", "java.util.function.BiFunction",
        "java.util.function.BinaryOperator",
        "java.util.function.IntUnaryOperator", "java.util.function.IntBinaryOperator",
        "java.util.function.Predicate", "java.util.function.IntPredicate",
        "java.util.function.BiPredicate",
        "java.util.function.ToIntFunction", "java.util.function.ToIntBiFunction",
    )

    /** 在 [KNOWN_SAM_INTERFACES] 里找 SAM 方法名和形参个数都匹配的接口；找不到返回 null。 */
    @JvmStatic
    fun samInterfaceFor(methodName: String, arity: Int): String? =
        KNOWN_SAM_INTERFACES.firstOrNull { samOf(it) == (methodName to arity) }

    /** 类是否是 final（final 类不能作为匿名类的父类）。 */
    @JvmStatic
    fun isFinalClass(className: String): Boolean =
        resolveClass(className)?.let { java.lang.reflect.Modifier.isFinal(it.modifiers) } == true

    /** 取一个类对应的 Class 对象。 */
    @JvmStatic
    fun classObject(className: String): Any =
        resolveClass(className) ?: throw IllegalArgumentException("Class or variable not found: $className")

    /** 类元数据：[修饰符, 父类全名(无则空串), 接口全名...]。 */
    @JvmStatic
    fun classMeta(className: String): Array<String>? {
        val cls = resolveClass(className) ?: return null
        val out = ArrayList<String>()
        out.add(cls.modifiers.toString())
        out.add(cls.superclass?.name ?: "")
        for (i in cls.interfaces) out.add(i.name)
        return out.toTypedArray()
    }

    /** 方法元数据：[修饰符, 返回类型, 形参类型...]。 */
    @JvmStatic
    fun methodMeta(className: String, methodName: String): Array<String>? {
        val cls = resolveClass(className) ?: return null
        val m = collectMethods(cls).firstOrNull { it.name == methodName } ?: return null
        val out = ArrayList<String>()
        out.add(m.modifiers.toString())
        out.add(typeName(m.returnType))
        for (p in m.parameterTypes) out.add(typeName(p))
        return out.toTypedArray()
    }

    private fun typeName(t: Class<*>): String =
        if (t.isArray) typeName(t.componentType!!) + "[]" else t.name

    /** 用脚本方法闭包生成某个 Java 接口的代理对象。 */
    @JvmStatic
    fun makeProxy(session: Long, id: Long, className: String): Any {
        val type = resolveClass(className) ?: throw IllegalArgumentException("Class or variable not found: $className")
        return proxyLambda(LambdaHandle(session, id), type)
    }

    /** 把脚本 lambda 包装成 Java 函数式接口代理。 */
    private fun proxyLambda(handle: LambdaHandle, type: Class<*>): Any {
        val loader = type.classLoader ?: JavaBridge::class.java.classLoader
        return java.lang.reflect.Proxy.newProxyInstance(loader, arrayOf(type)) { p, method, args ->
            val real = args ?: emptyArray()
            when {
                method.name == "equals" && real.size == 1 -> handle === real[0]
                method.name == "hashCode" && real.isEmpty() -> handle.id.hashCode()
                method.name == "toString" && real.isEmpty() -> "lambda"
                // 函数式接口的 default 方法（Predicate.and 等）同样要回落默认实现，
                // 否则会被当成脚本 lambda 的方法名去查，报「方法不存在」。
                isDefaultMethod(method) -> defaultOrScript(p, method, real) {
                    lambdaInvoke(handle, method, real)
                }
                else -> lambdaInvoke(handle, method, real)
            }
        }
    }

    /**
     * 代理对象 hashCode 的稳定实现（会话 + 脚本对象 id）。
     *
     * 不能交给脚本：脚本对象一般没定义 hashCode，查不到会抛异常，
     * 放进 HashMap/HashSet 直接 NPE。
     */
    private fun proxyHash(session: Long, id: Long): Int = (session * 31 + id).toInt()

    /**
     * 是否为接口的 default 方法。
     *
     * 不直接用 [Method.isDefault]：部分 ART 版本对 Proxy 收到的接口方法返回 false，
     * 导致 default 方法被当成脚本方法名去查。按「接口 + 非抽象 + 非静态」判断更稳。
     */
    private fun isDefaultMethod(method: Method): Boolean =
        method.declaringClass.isInterface &&
            !java.lang.reflect.Modifier.isAbstract(method.modifiers) &&
            !java.lang.reflect.Modifier.isStatic(method.modifiers)

    /**
     * 以 `target` 为 lookup class 取一个带 private 访问的 [MethodHandles.Lookup]。
     *
     * ART 上 `Lookup.in()` 把访问级别降成 public、`privateLookupIn` 拒绝非模块 lookup、
     * `IMPL_LOOKUP` 字段被裁掉（真机证据见 RBSH_ENGINE_FIXLIST.md C-3），
     * 三条常规路径都过不了 `unreflectSpecial` 的 private 检查。
     * 唯一可行的是反射构造 `Lookup(Class, int)` 并传 `allowedModes = -1`（TRUSTED）。
     */
    private fun trustedLookup(target: Class<*>): MethodHandles.Lookup {
        val ctor = MethodHandles.Lookup::class.java
            .getDeclaredConstructor(Class::class.java, java.lang.Integer.TYPE)
        ctor.isAccessible = true
        return ctor.newInstance(target, -1) as MethodHandles.Lookup
    }

    /**
     * 接口 default 方法：用 MethodHandle 调接口自己的默认实现。
     *
     * `Method.invoke` 调不到默认实现（会再回到代理 handler 形成递归），必须走
     * `unreflectSpecial`。参数要先按形参类型收口，否则脚本 lambda 实参以
     * `LambdaHandle` 原样传入，调用默认实现时 ClassCastException。
     * 取不到 trusted lookup 时退回脚本方法查找。
     */
    private inline fun defaultOrScript(
        proxy: Any,
        method: Method,
        args: Array<Any?>,
        fallback: () -> Any?,
    ): Any? {
        try {
            val params = method.parameterTypes
            val real = if (params.size == args.size) {
                Array(args.size) { coerce(args[it], params[it]) }
            } else {
                args
            }
            val handle = trustedLookup(method.declaringClass)
                .unreflectSpecial(method, method.declaringClass)
                .bindTo(proxy)
            return handle.invokeWithArguments(*real)
        } catch (t: Throwable) {
            android.util.Log.w(
                "rbsh",
                "default method ${method.declaringClass.name}.${method.name} failed: ${t.message}"
            )
            return fallback()
        }
    }

    /** `ui(...)` 内部执行动作时置位，表示这次回调必须当场跑完。 */
    private val inlineCallback = ThreadLocal<Boolean>()

    /**
     * 生成（或复用）Java 类的真实子类并实例化。
     *
     * `methods` 是交给脚本闭包接管的方法名；`superSlots` 属 P2，目前必须是空数组。
     * 生成类为父类每个可见构造器发了同签名转发，这里按 `ctorDesc`（非空时）或
     * 实参类型挑一个。
     */
    @JvmStatic
    fun makeSubclass(
        session: Long,
        parent: String,
        ctorDesc: String,
        methods: Array<String>,
        superSlots: Array<String>,
        token: Long,
        args: Array<Any?>,
    ): Any {
        if (superSlots.isNotEmpty()) {
            throw UnsupportedOperationException("super slots are not supported yet (P2)")
        }
        val cls = SubclassGen.resolve(parent, methods.toList())
        val ctor = if (ctorDesc.isNotEmpty()) {
            cls.declaredConstructors.firstOrNull { descriptorOf(it) == ctorDesc }
                ?: throw IllegalArgumentException("$parent has no constructor $ctorDesc")
        } else {
            findCtor(cls, args)?.ctor
                ?: throw IllegalArgumentException("No matching constructor for $parent/${args.size}")
        }
        ctor.isAccessible = true
        val inst = try {
            ctor.newInstance(*prepareArgs(ctor.parameterTypes, ctor.isVarArgs, args))
        } catch (e: InvocationTargetException) {
            throw e.targetException
        }
        cls.getField("__rbshToken").setLong(inst, token)
        cls.getField("__rbshSession").setLong(inst, session)
        return inst
    }

    /** 构造器的 JNI 描述符，供 Rust 侧显式指定重载（如 `(I)V`）。 */
    private fun descriptorOf(ctor: Constructor<*>): String =
        ctor.parameterTypes.joinToString("", prefix = "(", postfix = ")V") { descriptorOf(it) }

    private fun descriptorOf(type: Class<*>): String = when (type) {
        java.lang.Boolean.TYPE -> "Z"
        java.lang.Byte.TYPE -> "B"
        java.lang.Character.TYPE -> "C"
        java.lang.Short.TYPE -> "S"
        java.lang.Integer.TYPE -> "I"
        java.lang.Long.TYPE -> "J"
        java.lang.Float.TYPE -> "F"
        java.lang.Double.TYPE -> "D"
        java.lang.Void.TYPE -> "V"
        else -> if (type.isArray) "[" + descriptorOf(type.componentType!!)
        else "L" + type.name.replace('.', '/') + ";"
    }

    /**
     * 生成类的方法体统一转到这里，按 token 找回脚本闭包。
     *
     * 与 [lambdaInvoke] 同样的闸门规则：主线程上拿不到闸门就推迟重试，
     * 绝不阻塞 UI 线程。
     */
    @JvmStatic
    fun subclassInvoke(token: Long, session: Long, name: String, self: Any?, args: Array<Any?>?): Any? {
        val real = args ?: emptyArray()
        val main = Looper.getMainLooper()
        if (Looper.myLooper() === main && inlineCallback.get() != true) {
            if (NativeBsh.tryEnterGate()) {
                try {
                    return NativeBsh.subclassCallEntered(session, token, name, self, real)
                } catch (t: Throwable) {
                    reportCallbackError(t)
                    return null
                } finally {
                    NativeBsh.exitGate()
                }
            }
            scheduleSubclass(session, token, name, self, real, 0)
            return null
        }
        return topLevelCallback(null) {
            try {
                NativeBsh.subclassCall(session, token, name, self, real)
            } catch (t: Throwable) {
                if (NativeBsh.insideScript()) throw t
                reportCallbackError(t)
                returnTypeOf(self, name, real.size)?.let { defaultValue(it) }
            }
        }
    }

    private fun scheduleSubclass(
        session: Long,
        token: Long,
        name: String,
        self: Any?,
        args: Array<Any?>,
        attempt: Int,
    ) {
        val delay = if (attempt < 40) 8L else 32L
        Handler(Looper.getMainLooper()).postDelayed({
            if (NativeBsh.tryEnterGate()) {
                try {
                    NativeBsh.subclassCallEntered(session, token, name, self, args)
                } catch (t: Throwable) {
                    reportCallbackError(t)
                } finally {
                    NativeBsh.exitGate()
                }
            } else {
                scheduleSubclass(session, token, name, self, args, attempt + 1)
            }
        }, delay)
    }

    /**
     * 主线程上的脚本回调没有调用方可以接住异常，抛出去会被 Looper 当成未捕获异常直接杀进程。
     * 这里只记录，不中断 UI 线程。
     */
    private fun reportCallbackError(t: Throwable) {
        android.util.Log.e("rbsh", "script callback failed: ${t.message}", t)
    }

    /**
     * 非 UI 线程上的顶层回调（`new Thread(r).start()` 的 run、定时器、线程池任务）：
     * 调用链上没有任何脚本代码能接住异常，抛出去就是该线程的未捕获异常，直接杀进程。
     * 这里与主线程回调同样处理：只记录日志，并返回 [method] 返回类型的默认值
     * （引用类型为 null）。脚本错误本身已由 native 侧回报宿主 `onError`，不会丢信息。
     *
     * 处在脚本调用链上的回调（如 `list.sort(cmp)` 触发的 `compare`）照常抛出，
     * 交给脚本自己的 `try/catch`。
     */
    @Suppress("UNCHECKED_CAST")
    private fun <T> topLevelCallback(method: Method?, block: () -> T): T {
        if (NativeBsh.insideScript()) return block()
        return try {
            block()
        } catch (t: Throwable) {
            reportCallbackError(t)
            (method?.let { defaultValue(it.returnType) }) as T
        }
    }

    /** 生成子类的方法没有现成的 `Method`，按名字和实参个数到实例的类里找，只为取返回类型。 */
    private fun returnTypeOf(self: Any?, name: String, argc: Int): Class<*>? =
        self?.javaClass?.methods?.firstOrNull { it.name == name && it.parameterCount == argc }
            ?.returnType

    /**
     * 代理方法的具体执行。
     *
     * 主线程上的回调（`runOnUiThread` 投递的 Runnable、点击事件）若直接等闸门，
     * 脚本线程下载图片期间整个界面都会被冻住（划不动、点不动）。void 方法没有返回值，
     * 拿不到闸门时改成「排到主线程稍后重试」，本次调用立刻返回，主线程继续处理其它消息。
     *
     * 非 void 方法（`Comparator.compare`、`Supplier.get`）的调用方在同步等结果，不能推迟；
     * 同样只等一小会儿，拿不到就返回该返回类型的默认值（并记日志），避免主线程
     * 无限等闸门导致 ANR。
     */
    private fun lambdaInvoke(handle: LambdaHandle, method: Method, args: Array<Any?>): Any? {
        val main = Looper.getMainLooper()
        if (Looper.myLooper() === main && inlineCallback.get() != true) {
            val isVoid = method.returnType == Void.TYPE
            if (NativeBsh.tryEnterGate(MAIN_CALLBACK_WAIT_MS)) {
                try {
                    return NativeBsh.lambdaCallEntered(handle.session, handle.id, method.name, args)
                } catch (t: Throwable) {
                    reportCallbackError(t)
                    return if (isVoid) null else defaultValue(method.returnType)
                } finally {
                    NativeBsh.exitGate()
                }
            }
            if (isVoid) {
                scheduleLambda(handle, method.name, args, 0)
                return null
            }
            RbshPerf.log("callback-timeout", "${method.declaringClass.name}.${method.name}")
            return defaultValue(method.returnType)
        }
        return topLevelCallback(method) { NativeBsh.lambdaCall(handle.session, handle.id, method.name, args) }
    }

    /** 主线程等脚本回调的闸门预算（毫秒）：超时即返回默认值，不拖住 UI。 */
    private const val MAIN_CALLBACK_WAIT_MS = 200L

    /** 基本类型返回值的默认值；引用类型返回 null。 */
    private fun defaultValue(type: Class<*>): Any? = when (type) {
        java.lang.Boolean.TYPE -> false
        java.lang.Byte.TYPE -> 0.toByte()
        java.lang.Character.TYPE -> '\u0000'
        java.lang.Short.TYPE -> 0.toShort()
        java.lang.Integer.TYPE -> 0
        java.lang.Long.TYPE -> 0L
        java.lang.Float.TYPE -> 0f
        java.lang.Double.TYPE -> 0.0
        else -> null
    }

    /**
     * 把一次被推迟的脚本回调排到主线程重试。
     *
     * 每次尝试都只做 `tryLock`：闸门空出来就立刻执行，否则隔几毫秒再试，
     * 期间主线程照常处理其它消息。闸门一直不空就无限重试——主线程绝不能
     * 同步等闸门，否则脚本线程一阻塞（网络、sleep）界面就冻死。
     */
    private fun scheduleLambda(handle: LambdaHandle, name: String, args: Array<Any?>, attempt: Int) {
        val delay = if (attempt < 40) 8L else 32L
        Handler(Looper.getMainLooper()).postDelayed({
            if (NativeBsh.tryEnterGate()) {
                try {
                    NativeBsh.lambdaCallEntered(handle.session, handle.id, name, args)
                } catch (t: Throwable) {
                    reportCallbackError(t)
                } finally {
                    NativeBsh.exitGate()
                }
            } else {
                scheduleLambda(handle, name, args, attempt + 1)
            }
        }, delay)
    }

    /** 把可迭代对象（数组 / Iterable / Iterator / Enumeration / Map）展开成 Object[]。 */
    @JvmStatic
    fun iterate(value: Any?): Array<Any?>? {
        if (value == null) return null
        if (value.javaClass.isArray) return boxArray(value)
        val out = ArrayList<Any?>()
        when (value) {
            is Iterable<*> -> for (e in value) out.add(e)
            is Iterator<*> -> while (value.hasNext()) out.add(value.next())
            is java.util.Enumeration<*> -> while (value.hasMoreElements()) out.add(value.nextElement())
            is Map<*, *> -> for (e in value.entries) out.add(e)
            else -> return null
        }
        return out.toTypedArray()
    }

    @JvmStatic
    fun setField(target: Any, name: String, value: Any?): Any? {
        val field = findField(target.javaClass, name)
            ?: throw IllegalArgumentException("No such field: $name for class: ${target.javaClass.name}")
        field.isAccessible = true
        field.set(target, coerce(value, field.type))
        return value
    }

    @JvmStatic
    fun setStaticField(className: String, name: String, value: Any?): Any? {
        val cls = resolveClass(className) ?: throw IllegalArgumentException("Class or variable not found: $className")
        val field = findField(cls, name) ?: throw IllegalArgumentException("No such field: $name for class: $className")
        field.isAccessible = true
        field.set(null, coerce(value, field.type))
        return value
    }

    // ------------------------------------------------------------ 泛型签名

    /** 类的类型参数，编码为 `t:名字|上界1&上界2`。 */
    @JvmStatic
    fun typeParams(className: String): Array<String> {
        val cls = resolveType(className) ?: return emptyArray()
        return cls.typeParameters.map { encodeTypeParam(it) }.toTypedArray()
    }

    /** 方法的泛型签名；argTypes 中的空串表示该实参类型未知。 */
    @JvmStatic
    fun genericMethod(
        className: String,
        methodName: String,
        argTypes: Array<String>
    ): Array<String> {
        val cls = resolveType(className) ?: return emptyArray()
        val target = if (cls.isArray) Any::class.java else cls
        val m = findGenericMethod(target, methodName, argTypes) ?: return emptyArray()
        val out = ArrayList<String>()
        out.add("r:" + encodeType(m.genericReturnType))
        for (p in m.genericParameterTypes) out.add("p:" + encodeType(p))
        for (tp in m.typeParameters) out.add(encodeTypeParam(tp))
        return out.toTypedArray()
    }

    /** 构造器的泛型签名。 */
    @JvmStatic
    fun genericConstructor(className: String, argTypes: Array<String>): Array<String> {
        val cls = resolveType(className) ?: return emptyArray()
        val ctors = ctorTableCache[cls]
            ?: cls.declaredConstructors.also { ctorTableCache[cls] = it }
        val best = ctors
            .map { it to scoreParams(it.parameterTypes, it.isVarArgs, argTypes) }
            .filter { it.second != Int.MIN_VALUE }
            .maxByOrNull { it.second }
            ?.first
            ?: return emptyArray()
        val out = ArrayList<String>()
        for (p in best.genericParameterTypes) out.add("p:" + encodeType(p))
        for (tp in best.typeParameters) out.add(encodeTypeParam(tp))
        return out.toTypedArray()
    }

    /** 字段的泛型类型。 */
    @JvmStatic
    fun genericField(className: String, fieldName: String): String? {
        val key = "$className#$fieldName"
        fieldTypeCache[key]?.let { return if (it === NONE) null else it as String }
        val cls = resolveType(className)
        if (cls == null) {
            fieldTypeCache[key] = NONE
            return null
        }
        var c: Class<*>? = cls
        while (c != null) {
            try {
                val enc = encodeType(c.getDeclaredField(fieldName).genericType)
                fieldTypeCache[key] = enc
                return enc
            } catch (_: NoSuchFieldException) {
                c = c.superclass
            }
        }
        val enc = try {
            encodeType(cls.getField(fieldName).genericType)
        } catch (_: Throwable) {
            null
        }
        fieldTypeCache[key] = enc ?: NONE
        return enc
    }

    /** `to.isAssignableFrom(from)`，按擦除类型判断。 */
    @JvmStatic
    fun isAssignable(from: String, to: String): Boolean {
        val a = resolveType(from) ?: return false
        val b = resolveType(to) ?: return false
        return box(b).isAssignableFrom(box(a))
    }

    /** `from` 作为 `target` 的超类型时的完整泛型形式。 */
    @JvmStatic
    fun supertypeOf(className: String, target: String): String? {
        val start = resolveType(className) ?: return null
        val tgt = resolveType(target) ?: return null
        if (start == tgt) return encodeType(start)
        return findSuper(start, tgt, emptyMap(), HashSet())
    }

    private fun findSuper(
        c: Class<*>,
        target: Class<*>,
        map: Map<TypeVariable<*>, String>,
        seen: MutableSet<Class<*>>
    ): String? {
        if (!seen.add(c)) return null
        val sup = c.genericSuperclass
        if (sup != null) {
            val raw = rawOf(sup)
            if (raw != null) {
                if (raw == target) return encodeSub(sup, map)
                findSuper(raw, target, varMap(sup, map), seen)?.let { return it }
            }
        }
        for (i in c.genericInterfaces) {
            val raw = rawOf(i) ?: continue
            if (raw == target) return encodeSub(i, map)
            findSuper(raw, target, varMap(i, map), seen)?.let { return it }
        }
        return null
    }

    private fun rawOf(t: Type): Class<*>? = when (t) {
        is Class<*> -> t
        is ParameterizedType -> t.rawType as? Class<*>
        else -> null
    }

    /** 把 `t` 的类型参数映射到它在外层上下文中的实际类型（已编码）。 */
    private fun varMap(
        t: Type,
        outer: Map<TypeVariable<*>, String>
    ): Map<TypeVariable<*>, String> {
        if (t !is ParameterizedType) return outer
        val raw = t.rawType as? Class<*> ?: return outer
        val vars = raw.typeParameters
        val args = t.actualTypeArguments
        val m = HashMap<TypeVariable<*>, String>(outer)
        for (i in vars.indices) {
            val a = args.getOrNull(i) ?: continue
            m[vars[i]] = encodeSub(a, outer)
        }
        return m
    }

    private fun encodeTypeParam(tp: TypeVariable<*>): String =
        "t:" + tp.name + "|" + tp.bounds.joinToString("&") { encodeType(it) }

    private fun encodeType(t: Type): String = encodeSub(t, emptyMap())

    private fun encodeSub(t: Type, map: Map<TypeVariable<*>, String>): String = when (t) {
        is TypeVariable<*> -> map[t] ?: t.name
        is Class<*> -> {
            val comp = t.componentType
            if (comp != null) encodeSub(comp, map) + "[]" else t.name
        }
        is ParameterizedType -> encodeSub(t.rawType, map) +
            "<" + t.actualTypeArguments.joinToString(",") { encodeSub(it, map) } + ">"
        is WildcardType -> {
            val lower = t.lowerBounds.firstOrNull()
            val upper = t.upperBounds.firstOrNull()
            when {
                lower != null -> "? super " + encodeSub(lower, map)
                upper != null && upper != Any::class.java -> "? extends " + encodeSub(upper, map)
                else -> "?"
            }
        }
        is GenericArrayType -> encodeSub(t.genericComponentType, map) + "[]"
        else -> t.typeName
    }

    private fun resolveType(name: String): Class<*>? {
        val n = name.trim()
        if (n.isEmpty()) return null
        if (n.endsWith("[]")) {
            val comp = resolveType(n.substring(0, n.length - 2)) ?: return null
            return java.lang.reflect.Array.newInstance(comp, 0).javaClass
        }
        return when (n) {
            "boolean" -> Boolean::class.javaPrimitiveType
            "byte" -> Byte::class.javaPrimitiveType
            "char" -> Char::class.javaPrimitiveType
            "short" -> Short::class.javaPrimitiveType
            "int" -> Int::class.javaPrimitiveType
            "long" -> Long::class.javaPrimitiveType
            "float" -> Float::class.javaPrimitiveType
            "double" -> Double::class.javaPrimitiveType
            "void" -> Void.TYPE
            else -> resolveClass(n)
        }
    }

    private fun collectMethods(cls: Class<*>): List<Method> {
        methodTableCache[cls]?.let { return it }
        val out = LinkedHashMap<String, Method>()
        var c: Class<*>? = cls
        while (c != null) {
            for (m in c.declaredMethods) out.putIfAbsent(methodKey(m), m)
            c = c.superclass
        }
        for (m in cls.methods) out.putIfAbsent(methodKey(m), m)
        val list = out.values.toList()
        methodTableCache[cls] = list
        return list
    }

    private fun methodKey(m: Method): String =
        m.name + "(" + m.parameterTypes.joinToString(",") { it.name } + ")"

    private fun findGenericMethod(cls: Class<*>, name: String, argTypes: Array<String>): Method? =
        collectMethods(cls)
            .filter { it.name == name }
            .map { it to scoreParams(it.parameterTypes, it.isVarArgs, argTypes) }
            .filter { it.second != Int.MIN_VALUE }
            .maxByOrNull { it.second }
            ?.first

    private fun scoreParams(types: Array<Class<*>>, varargs: Boolean, args: Array<String>): Int {
        if (!varargs) {
            if (types.size != args.size) return Int.MIN_VALUE
            var total = 0
            for (i in types.indices) total += scoreArgType(types[i], args[i])
            return total
        }
        val fixed = types.size - 1
        if (args.size < fixed) return Int.MIN_VALUE
        var total = 0
        for (i in 0 until fixed) total += scoreArgType(types[i], args[i])
        val comp = types[fixed].componentType ?: return Int.MIN_VALUE
        // 整个数组作为可变参数传入（String.join("-", new String[]{...})）时优先命中。
        if (args.size == types.size && args[fixed].isNotEmpty()) {
            val last = resolveType(args[fixed])
            if (last != null && types[fixed].isAssignableFrom(box(last))) {
                return total + 6
            }
        }
        for (i in fixed until args.size) total += scoreArgType(comp, args[i])
        return total - 1
    }

    private fun scoreArgType(param: Class<*>, arg: String): Int {
        // 实参类型未知或为 null：null 配给不了基本类型形参，排在引用形参之后。
        // 不直接排除，没有别的候选时仍交给后续的赋值检查报错。
        if (arg.isEmpty()) return if (param.isPrimitive) -1 else 0
        val a = resolveType(arg) ?: return if (param.isPrimitive) -1 else 0
        if (param == a) return 6
        val p = box(param)
        if (p.isAssignableFrom(box(a))) return 4
        if (param == Any::class.java) return 1
        return -40
    }

    private fun call(target: Any?, c: Candidate, args: Array<Any?>): Any? {
        val method = c.method
        // 实参类型与形参严格一致时可以直接复用原数组，省掉一次拷贝与逐项 coerce。
        val real = if (!c.varargs && strictArgs(c.boxes, false, args)) args
        else prepareArgs(c.types, c.varargs, args)
        // 阻塞调用期间脚本线程不碰解释器状态，先让出闸门，
        // 其他线程的脚本回调（如 Handler 投递的 Runnable）才能执行。
        val hold = if (c.blocking) NativeBsh.releaseGate() else 0
        try {
            return method.invoke(target, *real)
        } catch (e: InvocationTargetException) {
            throw e.targetException
        } finally {
            if (hold != 0) NativeBsh.reacquireGate(hold)
            if (c.hasArrayParam) syncArraysBack(c.types, args, real)
        }
    }    /** 会让调用线程挂起的 Java 方法；其余方法执行期间一直握着会话闸门。 */
    private val BLOCKING_METHODS = setOf(
        "java.lang.Thread.sleep",
        "java.lang.Thread.join",
        "java.lang.Object.wait",
        "java.lang.Process.waitFor",
        "java.util.concurrent.Future.get",
        "java.util.concurrent.CountDownLatch.await",
        "java.util.concurrent.Semaphore.acquire",
        "java.util.concurrent.BlockingQueue.take",
        "java.util.concurrent.BlockingQueue.put",
        "java.util.concurrent.locks.Lock.lock",
        "java.util.concurrent.locks.Lock.lockInterruptibly",
        "java.util.concurrent.locks.Condition.await",
        "java.util.concurrent.locks.LockSupport.park",
        "java.util.concurrent.locks.LockSupport.parkNanos",
        "java.util.concurrent.locks.LockSupport.parkUntil",
    )

    /** 名称预筛：绝大多数 Java 调用在这里就返回，不必走类层级遍历。 */
    private val BLOCKING_NAMES = HashSet<String>(32).apply {
        for (key in BLOCKING_METHODS) add(key.substringAfterLast('.'))
    }

    private val blockingCache = ConcurrentHashMap<Method, Boolean>()

    private fun isBlocking(method: Method): Boolean {
        if (method.name !in BLOCKING_NAMES) return false
        return blockingCache.getOrPut(method) { computeBlocking(method) }
    }

    private fun computeBlocking(method: Method): Boolean {
        val key = method.name
        val pending = ArrayDeque<Class<*>>()
        pending.addLast(method.declaringClass)
        val seen = HashSet<Class<*>>()
        while (pending.isNotEmpty()) {
            val c = pending.removeLast()
            if (!seen.add(c)) continue
            if ("${c.name}.$key" in BLOCKING_METHODS) return true
            c.superclass?.let { pending.addLast(it) }
            for (i in c.interfaces) pending.addLast(i)
        }
        return false
    }

    /** 把 Java 侧原地修改过的数组（如 SecureRandom.nextBytes）写回脚本传入的数组。 */
    private fun syncArraysBack(types: Array<Class<*>>, args: Array<Any?>, real: Array<Any?>) {
        for (i in types.indices) {
            if (!types[i].isArray) continue
            val src = real.getOrNull(i) ?: continue
            val dst = args.getOrNull(i) ?: continue
            // 不转成 Array<Any?>：Java 基本类型数组（byte[] 等）也会走到这里，用反射统一读写
            if (dst === src || !dst.javaClass.isArray) continue
            val len = minOf(
                java.lang.reflect.Array.getLength(src),
                java.lang.reflect.Array.getLength(dst)
            )
            runCatching {
                for (j in 0 until len) {
                    java.lang.reflect.Array.set(dst, j, java.lang.reflect.Array.get(src, j))
                }
            }
        }
    }

    private fun findMethod(cls: Class<*>, name: String, args: Array<Any?>): Candidate? {
        // 热循环里几乎总是同一个调用点：直接比对最近一次命中，省掉 Map 查找与
        // MethodKey 分配（两者在几十万次调用下都会产生可观开销）。
        val hit = lastHit
        if (hit != null && hit.cls === cls && hit.argc == args.size && hit.name == name &&
            strictArgs(hit.candidate.boxes, hit.candidate.varargs, args)
        ) {
            return hit.candidate
        }
        // 候选方法按（类, 方法名, 实参个数）缓存：`cls.methods` / `declaredMethods`
        // 每次都会重建数组，循环里调用几十万次时开销极高，是 Java 互操作的主要瓶颈。
        val cached = methodCache.getOrPut(MethodKey(cls, name, args.size)) {
            val all = ArrayList<Method>(cls.methods.size + 8)
            all.addAll(cls.methods)
            all.addAll(cls.declaredMethods)
            CandidateList(
                all.asSequence()
                    .filter {
                        it.name == name &&
                            (it.isVarArgs && args.size >= it.parameterCount - 1 ||
                                it.parameterCount == args.size)
                    }
                    .map { Candidate(it, it.parameterTypes, it.isVarArgs) }
                    .toList()
            )
        }
        // 热循环里几乎总是命中同一个重载（如 `StringBuilder.append` 有 11 个候选）：
        // 先只验证上次选中的那个，匹配就直接返回，避免每次都把所有候选打分一遍。
        // 必须要求实参类型与形参**完全**一致：像 f(int)/f(long) 这类共存重载，
        // 放宽成“可转换”会把 long 实参交给缓存的 int 版本（反之亦然）。
        cached.last?.let { c ->
            if (strictArgs(c.boxes, c.varargs, args)) {
                lastHit = LastHit(cls, name, args.size, c)
                return c
            }
        }
        var best: Candidate? = null
        var bestScore = -1
        for (c in cached.items) {
            val s = scoreArgs(c.types, c.varargs, args)
            if (s >= 0 && s > bestScore) {
                bestScore = s
                best = c
            }
        }
        best?.let {
            cached.last = it
            lastHit = LastHit(cls, name, args.size, it)
        }
        return best
    }

    /** 最近一次命中的调用点，供热循环快速路径使用。 */
    @Volatile
    private var lastHit: LastHit? = null

    private class LastHit(
        val cls: Class<*>,
        val name: String,
        val argc: Int,
        val candidate: Candidate
    )

    /** 快速命中条件：实参的运行时装箱类型与形参一一严格对应（不做拓宽/截断）。 */
    private fun strictArgs(boxes: Array<Class<*>>, varargs: Boolean, args: Array<Any?>): Boolean {
        if (varargs || boxes.size != args.size) return false
        for (i in boxes.indices) {
            val a = args[i] ?: return false
            if (a.javaClass != boxes[i]) return false
        }
        return true
    }

    // ------------------------------------------------------------ 构造器解析
    //
    // 与 findMethod 同样的思路：`declaredConstructors` 每次都会重建数组并逐个打分，
    // 循环里 `new Foo(...)` 的开销比普通方法调用还高，这里按（类, 实参个数）缓存。

    private val ctorCache = ConcurrentHashMap<CtorKey, CtorList>()

    @Volatile
    private var lastCtor: CtorHit? = null

    private fun findCtor(cls: Class<*>, args: Array<Any?>): CtorCand? {
        val hit = lastCtor
        if (hit != null && hit.cls === cls && hit.argc == args.size &&
            strictArgs(hit.cand.boxes, hit.cand.varargs, args)
        ) {
            return hit.cand
        }
        val list = ctorCache.getOrPut(CtorKey(cls, args.size)) {
            CtorList(
                cls.declaredConstructors
                    .filter {
                        it.isVarArgs && args.size >= it.parameterCount - 1 ||
                            it.parameterCount == args.size
                    }
                    .map { CtorCand(it, it.parameterTypes, it.isVarArgs) }
            )
        }
        list.last?.let { c ->
            if (strictArgs(c.boxes, c.varargs, args)) {
                lastCtor = CtorHit(cls, args.size, c)
                return c
            }
        }
        var best: CtorCand? = null
        var bestScore = -1
        for (c in list.items) {
            val s = scoreArgs(c.types, c.varargs, args)
            if (s >= 0 && s > bestScore) {
                bestScore = s
                best = c
            }
        }
        best?.let {
            list.last = it
            lastCtor = CtorHit(cls, args.size, it)
        }
        return best
    }

    private data class CtorKey(val owner: Class<*>, val argc: Int)

    private class CtorList(val items: List<CtorCand>) {
        @Volatile
        var last: CtorCand? = null
    }

    private class CtorCand(
        val ctor: Constructor<*>,
        val types: Array<Class<*>>,
        val varargs: Boolean
    ) {
        val boxes: Array<Class<*>> = Array(types.size) { box(types[it]) }

        init {
            if (!ctor.isAccessible) ctor.isAccessible = true
        }
    }

    private class CtorHit(
        val cls: Class<*>,
        val argc: Int,
        val cand: CtorCand
    )

    private data class MethodKey(val owner: Class<*>, val name: String, val argc: Int)

    private class CandidateList(val items: List<Candidate>) {
        /** 上次匹配成功的重载，供热循环快速命中。 */
        @Volatile
        var last: Candidate? = null
    }

    private class Candidate(
        val method: Method,
        val types: Array<Class<*>>,
        val varargs: Boolean
    ) {
        /** 是否会让调用线程挂起（需要在调用期间让出会话闸门）。 */
        val blocking: Boolean = isBlocking(method)

        /** 是否有数组形参（只有这种情况才需要把 Java 侧改动写回脚本数组）。 */
        val hasArrayParam: Boolean = types.any { it.isArray }

        /** 形参对应的装箱类型，严格匹配时逐项比对，避免每次调用重复映射。 */
        val boxes: Array<Class<*>> = Array(types.size) { box(types[it]) }

        init {
            // 每个候选只设置一次，避免每次调用都重复赋值。
            if (!method.isAccessible) method.isAccessible = true
        }
    }

    /** 把实参按目标形参（含可变参数）整理成可直接 invoke 的数组。 */
    private fun prepareArgs(
        types: Array<Class<*>>,
        varargs: Boolean,
        args: Array<Any?>
    ): Array<Any?> {
        if (!varargs) {
            return Array(types.size) { i -> coerce(args.getOrNull(i), types[i]) }
        }
        val fixed = types.size - 1
        val out = arrayOfNulls<Any?>(types.size)
        for (i in 0 until fixed) {
            out[i] = coerce(args.getOrNull(i), types[i])
        }
        val comp = requireNotNull(types[fixed].componentType) { "Varargs parameter type is not an array" }
        if (args.size == types.size) {
            val last = args[fixed]
            if (last != null && types[fixed].isInstance(last)) {
                out[fixed] = last
                return out
            }
            // 脚本数组可以摊开成可变参数
            if (last is Array<*>) {
                val arr = java.lang.reflect.Array.newInstance(comp, last.size)
                var ok = true
                for (i in last.indices) {
                    val v = last[i]
                    if (v != null && scoreOne(comp, v) < 0) {
                        ok = false
                        break
                    }
                    java.lang.reflect.Array.set(arr, i, coerce(v, comp))
                }
                if (ok) {
                    out[fixed] = arr
                    return out
                }
            }
        }
        val rest = (args.size - fixed).coerceAtLeast(0)
        val arr = java.lang.reflect.Array.newInstance(comp, rest)
        for (i in 0 until rest) {
            java.lang.reflect.Array.set(arr, i, coerce(args[fixed + i], comp))
        }
        out[fixed] = arr
        return out
    }

    private fun findField(cls: Class<*>, name: String): Field? {
        var c: Class<*>? = cls
        while (c != null) {
            try {
                return c.getDeclaredField(name)
            } catch (_: NoSuchFieldException) {
                c = c.superclass
            }
        }
        return try {
            cls.getField(name)
        } catch (_: NoSuchFieldException) {
            null
        }
    }

    /** 参数匹配打分，-1 表示不兼容。 */
    private fun scoreArgs(types: Array<Class<*>>, varargs: Boolean, args: Array<Any?>): Int {
        if (!varargs) {
            if (types.size != args.size) return -1
            var total = 0
            for (i in types.indices) {
                val s = scoreOne(types[i], args[i])
                if (s < 0) return -1
                total += s
            }
            return total
        }
        val fixed = types.size - 1
        if (args.size < fixed) return -1
        var total = 0
        for (i in 0 until fixed) {
            val s = scoreOne(types[i], args[i])
            if (s < 0) return -1
            total += s
        }
        val comp = types[fixed].componentType ?: return -1
        if (args.size == types.size && types[fixed].isInstance(args[fixed])) {
            return total + 2
        }
        // 脚本数组整体作为可变参数传入（如 String.join("-", parts)）：
        // 按元素逐项打分，与 prepareArgs 的摊开逻辑保持一致。
        if (args.size == types.size) {
            val last = args[fixed]
            if (last is Array<*>) {
                var spread = total
                var ok = true
                for (v in last) {
                    val s = scoreOne(comp, v)
                    if (s < 0) {
                        ok = false
                        break
                    }
                    spread += s
                }
                if (ok) return spread
            }
        }
        for (i in fixed until args.size) {
            val s = scoreOne(comp, args[i])
            if (s < 0) return -1
            total += s
        }
        return total
    }

    private fun scoreOne(type: Class<*>, arg: Any?): Int {
        if (arg == null) return if (type.isPrimitive) -1 else 1
        // 脚本 lambda：只对函数式接口（任意接口）有较高匹配度
        if (arg is LambdaHandle) {
            return when {
                type.isInterface -> 2
                type == Any::class.java -> 1
                else -> -1
            }
        }
        // 脚本对象：接口形参交给 coerce 包成动态代理
        if (arg is ScriptHandle) {
            return when {
                type.isInterface -> 3
                type == Any::class.java -> 1
                else -> -1
            }
        }
        if (type.isArray) {
            // 解释器的数组值可能是原生基本类型数组（byte[]/int[]/…），不满足 `arg is Array<*>`，
            // 这里统一按数组 Class 判断，避免 read(byte[],int,int) 之类的重载被误判为不匹配。
            if (!arg.javaClass.isArray) return -1
            val comp = type.componentType ?: return -1
            if (arg !is Array<*> && arg.javaClass == type) return 8
            // 只有对象数组能逐元素判断；基本类型数组（byte[]/int[]/…）给中等匹配即可。
            if (arg !is Array<*>) return 3
            // 组件类型与元素精确对应时给更高分，否则 byte[]/int[]/Object[] 会全部并列，
            // 重载解析可能随意选中 byte[]（如 Arrays.sort(int[]) 被误选成 sort(byte[])）。
            var exact = arg.isNotEmpty()
            for (e in arg) {
                if (e == null) {
                    exact = false
                    continue
                }
                if (scoreOne(comp, e) < 0) return -1
                val precise = if (comp.isPrimitive) {
                    box(comp).isInstance(e)
                } else {
                    comp != Any::class.java && comp.isInstance(e)
                }
                if (!precise) exact = false
            }
            return if (exact) 6 else 3
        }
        val boxed = box(type)
        if (type.isPrimitive) {
            // 基本类型形参按 Java 重载三阶段打分：精确类型 > 数值拓宽 > 不可用。
            if (boxed == arg.javaClass) return 8
            val from = when (arg) {
                is Char -> Character::class.javaObjectType
                is Number -> arg.javaClass
                else -> null
            }
            val widening = from?.let { numericWidening[it] }
            if (widening != null) {
                // 只允许 JLS 5.1.2 的拓宽：double 实参不能进 int/long 形参。
                // 距离越近分越高（int→long 高于 int→double），同分时不会随反射顺序漂移。
                val d = widening.indexOf(boxed)
                return if (d >= 0) 5 - d else -1
            }
            // BigDecimal/BigInteger/AtomicInteger 等 Number 子类不在基本类型拓宽表里，
            // 保持旧的宽松匹配，交给 coerce 做数值转换。
            if (arg is Number) return 3
            return -1
        }
        // Object 形参需要装箱，优先级最低，避免抢走 long/int 等精确匹配。
        if (type == Any::class.java) return 1
        if (arg.javaClass == type) return 7
        if (type.isInstance(arg)) return 5
        if (arg is Char && type == String::class.java) return 3
        return -1
    }

    /**
     * JLS 5.1.2 数值拓宽表：源装箱类型 → 可接受的目标装箱类型（按距离由近到远）。
     *
     * 不在此表里的转换（收窄）一律拒绝，避免 `f(double)` 静默截断成 `f(int)`。
     */
    private val numericWidening: Map<Class<*>, List<Class<*>>> = mapOf(
        Byte::class.javaObjectType to listOf(
            Short::class.javaObjectType,
            Int::class.javaObjectType,
            Long::class.javaObjectType,
            Float::class.javaObjectType,
            Double::class.javaObjectType,
        ),
        Short::class.javaObjectType to listOf(
            Int::class.javaObjectType,
            Long::class.javaObjectType,
            Float::class.javaObjectType,
            Double::class.javaObjectType,
        ),
        Character::class.javaObjectType to listOf(
            Int::class.javaObjectType,
            Long::class.javaObjectType,
            Float::class.javaObjectType,
            Double::class.javaObjectType,
        ),
        Int::class.javaObjectType to listOf(
            Long::class.javaObjectType,
            Float::class.javaObjectType,
            Double::class.javaObjectType,
        ),
        Long::class.javaObjectType to listOf(
            Float::class.javaObjectType,
            Double::class.javaObjectType,
        ),
        Float::class.javaObjectType to listOf(Double::class.javaObjectType),
        // double 不能拓宽成任何基本类型（收窄一律拒绝，见 scoreOne）。
        Double::class.javaObjectType to emptyList(),
    )

    private fun box(type: Class<*>): Class<*> = when (type) {
        Int::class.javaPrimitiveType -> Int::class.javaObjectType
        Long::class.javaPrimitiveType -> Long::class.javaObjectType
        Double::class.javaPrimitiveType -> Double::class.javaObjectType
        Float::class.javaPrimitiveType -> Float::class.javaObjectType
        Short::class.javaPrimitiveType -> Short::class.javaObjectType
        Byte::class.javaPrimitiveType -> Byte::class.javaObjectType
        Boolean::class.javaPrimitiveType -> Boolean::class.javaObjectType
        Char::class.javaPrimitiveType -> Char::class.javaObjectType
        else -> type
    }

    /**
     * 把解释器返回的多行错误转成带脚本栈帧的异常。
     * 消息形如 `原因\n    at 类.方法()`，`at` 行会被解析成 [StackTraceElement]，
     * 这样 logcat 的栈顶就是脚本函数，而不是底层的 JNI / newInstance0 帧。
     */
    @JvmStatic
    fun scriptException(message: String): RuntimeException {
        val exc = RuntimeException(message)
        val frames = ArrayList<StackTraceElement>()
        for (line in message.split('\n')) {
            val text = line.trim()
            if (!text.startsWith("at ")) continue
            val name = text.substring(3).trim().substringBefore('(')
            if (name.isEmpty()) continue
            val cls = name.substringBefore('.')
            val method = name.substringAfter('.', "<unknown>")
            frames.add(StackTraceElement(cls, method, null, -1))
        }
        if (frames.isNotEmpty()) exc.stackTrace = frames.toTypedArray()
        return exc
    }

    private fun coerce(value: Any?, type: Class<*>): Any? {
        if (value == null) return null
        // 脚本 lambda → 接口代理
        if (value is LambdaHandle) {
            return if (type.isInterface && !type.isInstance(value)) {
                proxyLambda(value, type)
            } else {
                value
            }
        }
        // 脚本对象 → 接口代理
        if (value is ScriptHandle) {
            return if (type.isInterface && !type.isInstance(value)) {
                // 传 Class 本体而不是类名：接口可能在插件 dex 的 loader 里，
                // 按名字再解析会丢 ClassLoader（scriptProxy 的老毛病）。
                scriptProxyForClass(value.session, value.id, type)
            } else {
                value
            }
        }
        if (type.isInstance(value)) return value
        // Object[] → 目标数组（含基本类型数组）逐元素转换
        if (type.isArray && value is Array<*>) {
            val comp = type.componentType ?: return value
            val arr = java.lang.reflect.Array.newInstance(comp, value.size)
            for (i in value.indices) {
                java.lang.reflect.Array.set(arr, i, coerce(value[i], comp))
            }
            return arr
        }
        if (value is Number) {
            return when (type) {
                Long::class.javaPrimitiveType, Long::class.javaObjectType -> value.toLong()
                Int::class.javaPrimitiveType, Int::class.javaObjectType -> value.toInt()
                Double::class.javaPrimitiveType, Double::class.javaObjectType -> value.toDouble()
                Float::class.javaPrimitiveType, Float::class.javaObjectType -> value.toFloat()
                Short::class.javaPrimitiveType, Short::class.javaObjectType -> value.toShort()
                Byte::class.javaPrimitiveType, Byte::class.javaObjectType -> value.toByte()
                Char::class.javaPrimitiveType, Char::class.javaObjectType -> value.toInt().toChar()
                else -> value
            }
        }
        // char 实参拓宽成数值形参（`Math.abs('A')`）。
        if (value is Char) {
            return when (type) {
                Int::class.javaPrimitiveType, Int::class.javaObjectType -> value.code
                Long::class.javaPrimitiveType, Long::class.javaObjectType -> value.code.toLong()
                Float::class.javaPrimitiveType, Float::class.javaObjectType -> value.code.toFloat()
                Double::class.javaPrimitiveType, Double::class.javaObjectType -> value.code.toDouble()
                Short::class.javaPrimitiveType, Short::class.javaObjectType -> value.code.toShort()
                Byte::class.javaPrimitiveType, Byte::class.javaObjectType -> value.code.toByte()
                else -> value
            }
        }
        if (value is Char && type == String::class.java) return value.toString()
        return value
    }

    /**
     * 先引擎 loader、再宿主 loader 尝试加载，两边都没有返回 null。
     *
     * 顺序不能反：引擎自身的类只在引擎 loader 上；宿主类（`com.tencent.*`）和插件
     * `loadDex` 进来的类只在宿主链上。宿主 loader 未安装时行为与原先一致。
     */
    private fun loadClassOrNull(name: String): Class<*>? {
        try {
            return Class.forName(name, true, JavaBridge::class.java.classLoader)
        } catch (_: Throwable) {
        }
        val host = hostLoader ?: return null
        return try {
            Class.forName(name, true, host)
        } catch (_: Throwable) {
            null
        }
    }

    private fun forName(name: String): Class<*> =
        loadClassOrNull(name)
            // 兜底：嵌套类 / 基本类型 / 常见包前缀。
            ?: resolveClass(name)
            ?: throw ClassNotFoundException(name)

    private fun resolveClass(name: String): Class<*>? {
        val cached = classCache[name]
        if (cached != null) return if (cached === NONE) null else cached as Class<*>
        // 数组类型：`char[]`、`String[][]`、`Map.Entry[]`，逐维解析组件类型再构造数组 Class。
        if (name.endsWith("[]")) {
            var base = name
            var dims = 0
            while (base.endsWith("[]")) {
                base = base.dropLast(2)
                dims++
            }
            var cls = resolveClass(base)
            if (cls != null) {
                repeat(dims) { cls = java.lang.reflect.Array.newInstance(cls!!, 0).javaClass }
            }
            classCache[name] = cls ?: NONE
            return cls
        }
        val primitive = when (name) {
            "boolean" -> Boolean::class.javaPrimitiveType
            "byte" -> Byte::class.javaPrimitiveType
            "char" -> Char::class.javaPrimitiveType
            "short" -> Short::class.javaPrimitiveType
            "int" -> Int::class.javaPrimitiveType
            "long" -> Long::class.javaPrimitiveType
            "float" -> Float::class.javaPrimitiveType
            "double" -> Double::class.javaPrimitiveType
            "void" -> Void.TYPE
            else -> null
        }
        val found = primitive ?: if (name.indexOf('.') < 0) {
            // 简单名：先按原样找，再试常见包前缀（`List` → `java.util.List`）。
            // 局部变量/包名（小写开头）不可能命中这些包，跳过整轮扫描。
            forNameOrNull(name) ?: if (
                name.isEmpty() || name[0].isLowerCase() || fallbackMiss.contains(name)
            ) {
                null
            } else {
                run {
                    for (pkg in fallbackPackages) {
                        forNameOrNull("$pkg.$name")?.let { return@run it }
                    }
                    null
                }.also {
                    // 兜底包是 JDK / Android framework 的固定包，与插件 loader 无关：
                    // 整轮扫完都不存在，换 loader 也不会凭空出现在这些包里。记住后
                    // 重跑只需再验一次裸名，省掉 60 多次 Class.forName（每个约 50ms）。
                    if (it == null) {
                        if (fallbackMiss.size > MAX_REFLECT_ENTRIES) fallbackMiss.clear()
                        fallbackMiss.add(name)
                    }
                }
            }
        } else {
            // 点分名：整体（含嵌套类 `$` 转换）找不到时，按「外层类 + 嵌套类」解析。
            // 不做逐包前缀重试：`com.tencent.*`、`qedge.bridge.System` 这类全限定名
            // 加任何前缀都必然落空，却要空跑几十次 Class.forName（实测单名 130ms）。
            forNameOrNull(name) ?: splitNested(name)
        }
        classCache[name] = found ?: NONE
        return found
    }

    /** `Map.Entry` → 外层 `Map` 解析成功后取它的嵌套类 `Entry`。 */
    private fun splitNested(name: String): Class<*>? {
        val dot = name.lastIndexOf('.')
        if (dot <= 0 || dot == name.length - 1) return null
        val outer = resolveClass(name.substring(0, dot)) ?: return null
        val simple = name.substring(dot + 1)
        return try {
            Class.forName("${outer.name}\$$simple", false, outer.classLoader)
        } catch (_: Throwable) {
            try {
                outer.declaredClasses.firstOrNull { it.simpleName == simple }
            } catch (_: Throwable) {
                null
            }
        }
    }

    private fun forNameOrNull(name: String): Class<*>? {
        loadClassOrNull(name)?.let { return it }
        // 嵌套类：java.util.Map.Entry -> java.util.Map$Entry
        val sb = StringBuilder(name)
        var idx = name.lastIndexOf('.')
        while (idx > 0) {
            sb.setCharAt(idx, '$')
            loadClassOrNull(sb.toString())?.let { return it }
            idx = name.lastIndexOf('.', idx - 1)
        }
        return null
    }

    /** 解析 `[L...;` 形式的数组描述符：先解析组件类型，再逐维构造数组 Class。 */
    private fun arrayClassOrNull(desc: String): Class<*>? {
        val dims = desc.takeWhile { it == '[' }.length
        val rest = desc.substring(dims)
        val component = if (rest.length > 2 && rest.startsWith("L") && rest.endsWith(";")) {
            rest.substring(1, rest.length - 1)
        } else {
            return null
        }
        var cls = forNameOrNull(component) ?: return null
        repeat(dims) { cls = java.lang.reflect.Array.newInstance(cls, 0).javaClass }
        return cls
    }
}

/** `JavaBridge` 的返回值容器：Rust 直接读这两个字段，不必再调 `typeTag`。 */
class RetHolder {
    @JvmField var tag: Int = 0
    @JvmField var value: Any? = null
}
