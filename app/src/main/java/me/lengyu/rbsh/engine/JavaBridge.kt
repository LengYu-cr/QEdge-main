package me.lengyu.rbsh.engine

import android.app.Activity
import android.os.Handler
import android.os.Looper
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
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Rust 解释器与 Java 反射之间的唯一通道。
 *
 * Rust 侧只会调用这里的固定静态方法，方法名/重载/装箱都由 Kotlin 处理。
 */
internal object JavaBridge {

    private val NONE = Any()
    private val classCache = ConcurrentHashMap<String, Any>()
    private val methodCache = ConcurrentHashMap<MethodKey, CandidateList>()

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

    @JvmStatic
    fun newInstance(className: String, args: Array<Any?>): Any {
        val cls = resolveClass(className) ?: throw IllegalArgumentException("找不到类: $className")
        val cand = findCtor(cls, args)
            ?: throw IllegalArgumentException("找不到 $className/${args.size} 的构造函数")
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
                throw IllegalStateException("等待 UI 线程超时")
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
                ?: throw IllegalArgumentException("Class 没有可匹配的 $name/${args.size}")
            try {
                return call(target, candidate, args)
            } catch (t: NoSuchFieldException) {
                throw fieldLookupError(target, args.firstOrNull() as? String ?: "?", t)
            }
        }
        val candidate = findMethod(target.javaClass, name, args)
            ?: throw IllegalArgumentException("${target.javaClass.name} 没有可匹配的 $name/${args.size}")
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
            "${cls.name} 的内部字段 \"$fieldName\" 已被 Android ART 重构、不再对外暴露，取值请用 $it"
        } ?: "${cls.name} 没有可反射到的字段 \"$fieldName\"（可能被 ART 裁剪，可先用 getDeclaredFields() 确认真实字段名）"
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
            val n = args[0] as? String ?: throw IllegalArgumentException("类名必须是字符串")
            return forName(n)
        }
        val cls = resolveClass(className) ?: throw IllegalArgumentException("找不到类: $className")
        val candidate = findMethod(cls, name, args)
            ?: throw IllegalArgumentException("$className 没有可匹配的静态方法 $name/${args.size}")
        return call(null, candidate, args)
    }

    @JvmStatic
    fun getStaticField(className: String, name: String): Any? {
        val cls = resolveClass(className) ?: throw IllegalArgumentException("找不到类: $className")
        val field = findField(cls, name)
            ?: throw IllegalArgumentException("$className 没有字段 $name")
        field.isAccessible = true
        return field.get(null)
    }

    @JvmStatic
    fun getField(target: Any, name: String): Any? {
        val field = findField(target.javaClass, name)
            ?: throw IllegalArgumentException("${target.javaClass.name} 没有字段 $name")
        field.isAccessible = true
        return field.get(target)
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
    fun typeTag(value: Any?): Int {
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
            else -> TAG_OTHER
        }
    }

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

    /** 把脚本对象包装成指定 Java 接口的代理。 */
    @JvmStatic
    fun scriptProxy(session: Long, id: Long, className: String): Any {
        // 会话切换后旧 id 可能被复用，缓存必须整体失效。
        if (session != proxySession) {
            scriptProxies.clear()
            proxySession = session
        }
        val type = resolveClass(className) ?: throw IllegalArgumentException("找不到类: $className")
        val perClass = scriptProxies.getOrPut(id) { HashMap() }
        perClass[type]?.let { return it }
        val loader = type.classLoader ?: JavaBridge::class.java.classLoader
        val proxy = java.lang.reflect.Proxy.newProxyInstance(loader, arrayOf(type)) { p, method, args ->
            when (method.name) {
                "equals" -> when (val o = args?.getOrNull(0)) {
                    null -> false
                    p -> true
                    // id 只在单个会话内唯一，跨会话可能重复，必须连会话一起比。
                    is ScriptHandle -> o.session == session && o.id == id
                    else -> try {
                        NativeBsh.scriptCall(session, id, "equals", arrayOf(o)) as? Boolean ?: false
                    } catch (e: RuntimeException) {
                        if (staleScriptObject(e)) false else throw e
                    }
                }
                else -> if (!NativeBsh.isSessionAlive(session)) {
                    // 脚本已卸载：会话释放后回调只能当空操作
                    deadValue(method.returnType)
                } else {
                    try {
                        coerce(
                            NativeBsh.scriptCall(session, id, method.name, args ?: emptyArray()),
                            method.returnType
                        )
                    } catch (e: RuntimeException) {
                        // 脚本重载后旧的脚本对象已从注册表里清掉，Host 还留着的 Handler/线程
                        // 再调 run() 时原生侧会抛「script object is no longer valid」。
                        // 这种回调已经没有任何意义，不能让它从代理里抛出去把宿主线程打崩。
                        if (staleScriptObject(e)) deadValue(method.returnType) else throw e
                    }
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

    /** 取一个类对应的 Class 对象。 */
    @JvmStatic
    fun classObject(className: String): Any =
        resolveClass(className) ?: throw IllegalArgumentException("找不到类: $className")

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
        val type = resolveClass(className) ?: throw IllegalArgumentException("找不到类: $className")
        return proxyLambda(LambdaHandle(session, id), type)
    }

    /** 把脚本 lambda 包装成 Java 函数式接口代理。 */
    private fun proxyLambda(handle: LambdaHandle, type: Class<*>): Any {
        val loader = type.classLoader ?: JavaBridge::class.java.classLoader
        return java.lang.reflect.Proxy.newProxyInstance(loader, arrayOf(type)) { _, method, args ->
            when (method.name) {
                "equals" -> handle === args?.getOrNull(0)
                "hashCode" -> handle.id.hashCode()
                "toString" -> "lambda"
                else -> lambdaInvoke(handle, method, args ?: emptyArray())
            }
        }
    }

    /** `ui(...)` 内部执行动作时置位，表示这次回调必须当场跑完。 */
    private val inlineCallback = ThreadLocal<Boolean>()

    /**
     * 代理方法的具体执行。
     *
     * 主线程上的回调（`runOnUiThread` 投递的 Runnable、点击事件）若直接等闸门，
     * 脚本线程下载图片期间整个界面都会被冻住（划不动、点不动）。void 方法没有返回值，
     * 拿不到闸门时改成「排到主线程稍后重试」，本次调用立刻返回，主线程继续处理其它消息。
     */
    private fun lambdaInvoke(handle: LambdaHandle, method: Method, args: Array<Any?>): Any? {
        // 脚本已卸载：会话已释放，残留的回调（hook、Handler、监听器）只能当空操作，
        // 否则会带着旧指针进 nativeLambdaCall，踩空闪退。
        if (!NativeBsh.isSessionAlive(handle.session)) return deadValue(method.returnType)
        return try {
            invokeLambda(handle, method, args)
        } catch (e: RuntimeException) {
            // 脚本重载后旧 lambda 已被回收，宿主线程里挂着的回调再来一次只会抛
            // 「lambda is no longer valid」。这属于过期回调，吞掉即可，不能打崩宿主线程。
            if (staleScriptObject(e)) deadValue(method.returnType) else throw e
        }
    }

    private fun invokeLambda(handle: LambdaHandle, method: Method, args: Array<Any?>): Any? {
        val main = Looper.getMainLooper()
        if (method.returnType == Void.TYPE &&
            Looper.myLooper() === main &&
            inlineCallback.get() != true
        ) {
            if (NativeBsh.tryEnterGate()) {
                val t0 = System.nanoTime()
                try {
                    return NativeBsh.lambdaCallEntered(handle.session, handle.id, method.name, args)
                } finally {
                    NativeBsh.exitGate()
                    val ms = (System.nanoTime() - t0) / 1_000_000L
                    if (ms > 200L) {
                        RbshPerf.log("inline-run", "主线程内联回调 ${method.name} 执行 ${ms}ms")
                    }
                }
            }
            scheduleLambda(handle, method.name, args)
            return null
        }
        return NativeBsh.lambdaCall(handle.session, handle.id, method.name, args)
    }

    /** 一个等待在闸门空出来后执行的脚本回调。 */
    private class PendingLambda(
        val handle: LambdaHandle,
        val name: String,
        val args: Array<Any?>,
        val queuedAt: Long = System.nanoTime()
    )

    private val pendingLambdas = ConcurrentLinkedQueue<PendingLambda>()
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }
    private val pumpScheduled = AtomicBoolean(false)
    private var pumpAttempt = 0

    /**
     * 把一次被推迟的脚本回调排进主线程队列。
     *
     * 回调统一由 [pump] 按先来后到执行：只有队首能拿到闸门才往下走，
     * 拿不到就整条队列一起等几毫秒。以前每个回调各自起一条重试链，
     * 一百多个图片回调同时重试时主线程被消息淹没，滑动直接卡住。
     */
    private fun scheduleLambda(handle: LambdaHandle, name: String, args: Array<Any?>) {
        pendingLambdas.add(PendingLambda(handle, name, args))
        if (pumpScheduled.compareAndSet(false, true)) mainHandler.post(pump)
    }

    /**
     * 主线程上的回调泵：闸门空出来就连续跑队列里的回调，否则退避后再试。
     *
     * 回调一直留在队列里等，不会因为等太久被丢掉，也不会同步阻塞主线程。
     */
    private val pump = object : Runnable {
        override fun run() {
            pumpScheduled.set(false)
            while (true) {
                val p = pendingLambdas.peek() ?: return
                // 主线程优先：最多等 2ms，期间脚本线程会让路。
                if (!NativeBsh.tryEnterGate(2L)) {
                    pumpAttempt++
                    if (pumpAttempt == 40) {
                        RbshPerf.log("pump-wait", "回调泵连续抢不到闸门，队列=${pendingLambdas.size}")
                    }
                    if (pumpScheduled.compareAndSet(false, true)) {
                        mainHandler.postDelayed(this, if (pumpAttempt < 40) 8L else 32L)
                    }
                    return
                }
                pendingLambdas.poll()
                val waitMs = (System.nanoTime() - p.queuedAt) / 1_000_000L
                val runStart = System.nanoTime()
                try {
                    NativeBsh.lambdaCallEntered(p.handle.session, p.handle.id, p.name, p.args)
                } catch (t: Throwable) {
                    // 单个回调出错不能带死整条泵：否则后面的图片回调全部滞留，界面一闪退就丢光。
                    RbshPerf.log("pump-error", "回调 ${p.name} 异常: $t")
                } finally {
                    NativeBsh.exitGate()
                }
                val runMs = (System.nanoTime() - runStart) / 1_000_000L
                if (waitMs > 500L || runMs > 200L) {
                    RbshPerf.log(
                        "pump-run",
                        "回调 ${p.name} 排队 ${waitMs}ms 执行 ${runMs}ms 队列=${pendingLambdas.size}"
                    )
                }
                pumpAttempt = 0
            }
        }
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
            ?: throw IllegalArgumentException("${target.javaClass.name} 没有字段 $name")
        field.isAccessible = true
        field.set(target, coerce(value, field.type))
        return value
    }

    @JvmStatic
    fun setStaticField(className: String, name: String, value: Any?): Any? {
        val cls = resolveClass(className) ?: throw IllegalArgumentException("找不到类: $className")
        val field = findField(cls, name) ?: throw IllegalArgumentException("$className 没有字段 $name")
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
        val ctors = cls.declaredConstructors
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
        val cls = resolveType(className) ?: return null
        var c: Class<*>? = cls
        while (c != null) {
            try {
                return encodeType(c.getDeclaredField(fieldName).genericType)
            } catch (_: NoSuchFieldException) {
                c = c.superclass
            }
        }
        return try {
            encodeType(cls.getField(fieldName).genericType)
        } catch (_: Throwable) {
            null
        }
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
        val out = LinkedHashMap<String, Method>()
        var c: Class<*>? = cls
        while (c != null) {
            for (m in c.declaredMethods) out.putIfAbsent(methodKey(m), m)
            c = c.superclass
        }
        for (m in cls.methods) out.putIfAbsent(methodKey(m), m)
        return out.values.toList()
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
        if (arg.isEmpty()) return 0
        val a = resolveType(arg) ?: return 0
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
        val t0 = if (c.blocking) System.nanoTime() else 0L
        val hold = if (c.blocking) NativeBsh.releaseGate() else 0
        try {
            return method.invoke(target, *real)
        } catch (e: InvocationTargetException) {
            throw e.targetException
        } finally {
            if (hold != 0) NativeBsh.reacquireGate(hold)
            if (c.hasArrayParam) syncArraysBack(c.types, args, real)
            if (t0 != 0L) {
                val ms = (System.nanoTime() - t0) / 1_000_000L
                if (ms > 300L) {
                    RbshPerf.log(
                        "block:${method.name}",
                        "阻塞调用 ${method.declaringClass.simpleName}.${method.name} ${ms}ms " +
                            "线程=${Thread.currentThread().name}"
                    )
                }
            }
        }
    }

    /** 会让调用线程挂起的 Java 方法；其余方法执行期间一直握着会话闸门。 */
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
        // 网络与流读写：这些调用在脚本线程上会阻塞数秒，
        // 期间必须让出闸门，否则其他脚本线程只能排队干等。
        "java.net.URLConnection.connect",
        "java.net.URLConnection.getInputStream",
        "java.net.URLConnection.getContent",
        "java.net.URLConnection.getContentLength",
        "java.net.URLConnection.getContentLengthLong",
        "java.net.URLConnection.getHeaderField",
        "java.net.URLConnection.getHeaderFields",
        // getResponseCode/getHeaderField 会顺带完成握手并等首包，
        // 不标记的话一个慢请求会握着闸门一直等到超时，把主线程一起拖死。
        "java.net.HttpURLConnection.connect",
        "java.net.HttpURLConnection.getInputStream",
        "java.net.HttpURLConnection.getOutputStream",
        "java.net.HttpURLConnection.getResponseCode",
        "java.net.HttpURLConnection.getResponseMessage",
        "java.net.HttpURLConnection.getErrorStream",
        "java.net.HttpURLConnection.getHeaderField",
        "java.net.HttpURLConnection.getHeaderFields",
        "java.net.HttpURLConnection.getContentLength",
        "java.net.HttpURLConnection.getContentLengthLong",
        "java.net.Socket.connect",
        "java.io.InputStream.read",
        "java.io.OutputStream.write",
        "java.io.Reader.read",
        "java.io.Writer.write",
        // 图片解码：纯 CPU 的 native 调用，不会回调脚本。
        // 全尺寸解一张要几十毫秒，握着闸门做会把主线程的界面回调饿死。
        "android.graphics.BitmapFactory.decodeByteArray",
        "android.graphics.BitmapFactory.decodeStream",
        "android.graphics.BitmapFactory.decodeFile",
        "android.graphics.BitmapFactory.decodeFileDescriptor",
        "android.graphics.BitmapFactory.decodeResource",
        "android.graphics.BitmapFactory.decodeResourceStream",
        "android.graphics.ImageDecoder.decodeBitmap",
        "android.graphics.Bitmap.createScaledBitmap",
        "android.graphics.Bitmap.createBitmap",
        "android.graphics.Bitmap.compress",
        "android.graphics.Bitmap.copy",
    )

    /** 名称预筛：绝大多数 Java 调用在这里就返回，不必走类层级遍历。 */
    private val BLOCKING_NAMES = HashSet<String>(32).apply {
        for (key in BLOCKING_METHODS) add(key.substringAfterLast('.'))
    }

    private val blockingCache = ConcurrentHashMap<Method, Boolean>()

    /**
     * 纯内存流：读写只是数组拷贝，不会挂起线程。
     *
     * 它们继承自 `InputStream`/`OutputStream`，会被下面的类层级匹配误判成阻塞，
     * 结果每张图白让出两次闸门（多两轮排队），在一百多个线程并发时是实打实的延迟。
     */
    private val MEMORY_ONLY_STREAMS = setOf(
        "java.io.ByteArrayInputStream",
        "java.io.ByteArrayOutputStream",
        "java.io.CharArrayReader",
        "java.io.CharArrayWriter",
        "java.io.StringReader",
        "java.io.StringWriter"
    )

    private fun isBlocking(method: Method): Boolean {
        if (method.name !in BLOCKING_NAMES) return false
        if (method.declaringClass.name in MEMORY_ONLY_STREAMS) return false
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

    /** 回调引用的脚本对象/lambda 已被回收（脚本重载、会话销毁后宿主仍持有代理）。 */
    private fun staleScriptObject(e: Throwable): Boolean =
        e.message?.contains("no longer valid", ignoreCase = true) == true

    /** 会话已销毁时的占位返回值：不能把 null 交给返回基本类型的接口（拆箱 NPE）。 */
    private fun deadValue(type: Class<*>): Any? = when (type) {
        Void.TYPE -> null
        java.lang.Boolean.TYPE -> false
        java.lang.Character.TYPE -> '\u0000'
        java.lang.Byte.TYPE -> 0.toByte()
        java.lang.Short.TYPE -> 0.toShort()
        Integer.TYPE -> 0
        java.lang.Long.TYPE -> 0L
        java.lang.Float.TYPE -> 0f
        java.lang.Double.TYPE -> 0.0
        else -> null
    }

    /** 把 Java 侧原地修改过的数组（如 SecureRandom.nextBytes）写回脚本传入的数组。 */
    private fun syncArraysBack(types: Array<Class<*>>, args: Array<Any?>, real: Array<Any?>) {
        for (i in types.indices) {
            if (!types[i].isArray) continue
            val src = real.getOrNull(i) ?: continue
            // 只有引用数组（Object[]/String[]…）能按槽位回写；基本类型数组保持原行为跳过
            val raw = args.getOrNull(i)
            if (raw !is Array<*> || raw === src) continue
            val len = minOf(java.lang.reflect.Array.getLength(src), raw.size)
            @Suppress("UNCHECKED_CAST")
            val dst = raw as Array<Any?>
            for (j in 0 until len) dst[j] = java.lang.reflect.Array.get(src, j)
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
        val comp = requireNotNull(types[fixed].componentType) { "可变参数类型不是数组" }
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
            // 这里按数组 Class 判断，避免 read(byte[],int,int) 之类的重载被误判为不匹配。
            if (arg !is Array<*>) {
                if (!arg.javaClass.isArray) return -1
                return when {
                    arg.javaClass == type -> 8
                    type.componentType == Any::class.java -> 5
                    else -> -1
                }
            }
            val comp = type.componentType ?: return -1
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
            if (arg is Number) {
                return when (boxed) {
                    Long::class.javaObjectType,
                    Double::class.javaObjectType,
                    Float::class.javaObjectType,
                    Int::class.javaObjectType,
                    Short::class.javaObjectType,
                    Byte::class.javaObjectType,
                    Char::class.javaObjectType -> 3
                    else -> -1
                }
            }
            // char 实参可以拓宽成 int / long / float / double 形参（JLS 5.1.2）。
            if (arg is Char) {
                return when (boxed) {
                    Long::class.javaObjectType,
                    Double::class.javaObjectType,
                    Float::class.javaObjectType,
                    Int::class.javaObjectType -> 3
                    else -> -1
                }
            }
            return -1
        }
        // Object 形参需要装箱，优先级最低，避免抢走 long/int 等精确匹配。
        if (type == Any::class.java) return 1
        if (arg.javaClass == type) return 7
        if (type.isInstance(arg)) return 5
        if (arg is Char && type == String::class.java) return 3
        return -1
    }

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
                scriptProxy(value.session, value.id, type.name)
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

    private fun forName(name: String): Class<*> {
        try {
            return Class.forName(name, true, JavaBridge::class.java.classLoader)
        } catch (_: Throwable) {
        }
        // 兜底：嵌套类 / 基本类型 / 常见包前缀。
        return resolveClass(name) ?: throw ClassNotFoundException(name)
    }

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
        val found = primitive
            ?: forNameOrNull(name)
            ?: forNameOrNull("java.lang.$name")
            ?: forNameOrNull("java.util.$name")
            ?: forNameOrNull("java.io.$name")
        classCache[name] = found ?: NONE
        return found
    }

    private fun forNameOrNull(name: String): Class<*>? {
        try {
            return Class.forName(name)
        } catch (_: Throwable) {
        }
        // 嵌套类：java.util.Map.Entry -> java.util.Map$Entry
        val sb = StringBuilder(name)
        var idx = name.lastIndexOf('.')
        while (idx > 0) {
            sb.setCharAt(idx, '$')
            try {
                return Class.forName(sb.toString())
            } catch (_: Throwable) {
            }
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
