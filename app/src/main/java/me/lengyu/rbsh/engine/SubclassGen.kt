package me.lengyu.rbsh.engine

import android.util.Log
import com.android.dx.DexMaker
import com.android.dx.Local
import com.android.dx.TypeId
import dalvik.system.DexClassLoader
import dalvik.system.InMemoryDexClassLoader
import java.io.File
import java.io.FileOutputStream
import java.lang.reflect.Constructor
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import me.lengyu.qedge.utils.HostInfo

/**
 * 生成类的静态入口：父类回调经 dex 硬编码的 `invokestatic` 到这里。
 *
 * 类与 `invoke` 的名字/签名被生成的方法体直接引用，混淆时必须 keep
 * （见 `RBSH_SUBCLASS_BRIDGE.md` 5.5）。
 */
object ScriptDispatcher {
    @JvmStatic
    fun invoke(token: Long, session: Long, name: String, self: Any?, args: Array<Any?>?): Any? {
        // token 已 detach（归零）时直接给默认值，绝不进 native。
        if (token == 0L || session == 0L) return null
        return JavaBridge.subclassInvoke(token, session, name, self, args)
    }

    // ---- P1 返回值拆箱助手 ----
    //
    // 脚本返回值在 Java 侧一律是装箱对象（native 的 `to_java`），而生成方法要的是
    // 基本类型。放在这里而不是 dex 内联，是因为脚本可能返回 null，而 DexMaker 的
    // `Code` 没有可用的 null 常量与 if-null 分支；Java 里一行 `?: 默认值` 就够。

    @JvmStatic
    fun toBoolean(v: Any?): Boolean = v as? Boolean ?: false

    @JvmStatic
    fun toByte(v: Any?): Byte = (v as? Number)?.toByte() ?: 0

    @JvmStatic
    fun toChar(v: Any?): Char = when (v) {
        is Char -> v
        is Number -> v.toInt().toChar()
        else -> '\u0000'
    }

    @JvmStatic
    fun toShort(v: Any?): Short = (v as? Number)?.toShort() ?: 0

    @JvmStatic
    fun toInt(v: Any?): Int = (v as? Number)?.toInt() ?: 0

    @JvmStatic
    fun toLong(v: Any?): Long = (v as? Number)?.toLong() ?: 0L

    @JvmStatic
    fun toFloat(v: Any?): Float = (v as? Number)?.toFloat() ?: 0f

    @JvmStatic
    fun toDouble(v: Any?): Double = (v as? Number)?.toDouble() ?: 0.0
}

/**
 * 用 DexMaker 生成「继承脚本指定的 Java 类」的真实子类。
 *
 * P1 边界：任意返回值（含装箱/拆箱）、父类全部可见构造器转发、多条被重写方法。
 * super 槽留 P2。生成类按「父类 + 方法签名集 + 构造器签名集」缓存，全进程常驻。
 */
internal object SubclassGen {

    /** 生成类缓存上限：按插入顺序淘汰，避免长期强引用旧插件的 loader。 */
    private const val MAX_CACHE = 32
    private val cache = ConcurrentHashMap<String, Class<*>>()
    /** 键的插入顺序，超出 [MAX_CACHE] 时从队头淘汰。 */
    private val cacheOrder = java.util.concurrent.ConcurrentLinkedQueue<String>()
    private val ctorCache = ConcurrentHashMap<Class<*>, List<Constructor<*>>>()
    private val OBJECT_ARRAY: TypeId<Array<Any?>> = TypeId.get(emptyArray<Any?>().javaClass)

    /** `TypeId.get(Class)` 的泛型只是编译期占位，dex 里只认 Class 的 descriptor。 */
    @Suppress("UNCHECKED_CAST")
    private fun typeId(type: Class<*>): TypeId<Any> = TypeId.get(type as Class<Any>)

    /** `TypeId.get(String)` 收的是 descriptor（`Lpkg/Name;`），不是点分全名。 */
    private fun classTypeId(name: String): TypeId<Any> =
        TypeId.get("L" + name.replace('.', '/') + ";")

    /** 取（或生成）父类的子类。 */
    fun resolve(parentName: String, methods: List<String>): Class<*> {
        val parent = JavaBridge.classObject(parentName) as? Class<*>
            ?: throw IllegalArgumentException("Class not found: $parentName")
        val overrides = collectOverrides(parent, methods)
        val ctors = collectConstructors(parent)
        val key = cacheKey(parent, overrides.map { sigKey(it) }, ctors.map { ctorKey(it) })
        cache[key]?.let { return it }
        var generated = false
        val cls = cache.computeIfAbsent(key) {
            generated = true
            generate(parent, overrides, ctors, key)
        }
        if (generated) {
            cacheOrder.add(key)
            while (cache.size > MAX_CACHE) {
                val oldest = cacheOrder.poll() ?: break
                cache.remove(oldest)
            }
        }
        return cls
    }

    /**
     * 父类**仍然需要实现**的 abstract 方法 ∪ 脚本声明的方法（按擦除签名去重，跳过 final/static/private）。
     *
     * 关键点：判断「是否 abstract」必须按**最派生的那份声明**算，不能按整条继承链逐层收集。
     * 逐层收集会把 `OutputStream.write(int)` 这类「祖先抽象、后代已实现」的签名也带进来：
     * 生成类多覆盖一个 `write`，脚本又没定义它，`out.write(65)` 就会走进
     * `ScriptDispatcher` 并报 "anonymous class instance is no longer attached"。
     */
    private fun collectOverrides(parent: Class<*>, names: List<String>): List<Method> {
        val result = LinkedHashMap<String, Method>()
        // sigKey -> 最派生那份声明（先到先得，所以从 parent 往上走）。
        val nearest = LinkedHashMap<String, Method>()
        // `getMethods` 含「声明在父类实现的接口里」的抽象方法（宿主
        // `BaseMessageObserver#onUpdate` 就是这样，类本身没有 declaredMethod），
        // 漏掉它生成类就带不出实现，调用时直接 AbstractMethodError。
        // 它返回的又是最派生那份声明，已实现的方法不是 abstract，
        // 不会像逐层 declaredMethods 那样把「祖先抽象、后代已实现」的签名误收进来。
        for (m in parent.methods) {
            if (Modifier.isStatic(m.modifiers)) continue
            nearest.putIfAbsent(sigKey(m), m)
        }
        var c: Class<*>? = parent
        // 走到链尾（含 java.lang.Object）：否则脚本重写 toString/equals/hashCode 时
        // 两段循环都收不到 Object 的声明，既不生成 override 也不报错。
        while (c != null) {
            for (m in c.declaredMethods) {
                if (Modifier.isStatic(m.modifiers)) continue
                if (Modifier.isPrivate(m.modifiers)) continue
                nearest.putIfAbsent(sigKey(m), m)
            }
            c = c.superclass
        }
        for ((key, m) in nearest) {
            if (!Modifier.isAbstract(m.modifiers)) continue
            if (!Modifier.isPublic(m.modifiers) && !Modifier.isProtected(m.modifiers)) {
                // 包私有抽象方法不被其它包的子类继承，生成类（rbsh.gen）无法实现它。
                // 与其实例化后抛 AbstractMethodError，不如在生成期说清楚。
                throw UnsupportedOperationException(
                    "${parent.name} has a package-private abstract method " +
                        "${m.name}(${m.parameterTypes.joinToString(",") { it.name }}) " +
                        "which a subclass outside its package cannot implement; " +
                        "construct it in a host adapter instead"
                )
            }
            result[key] = m
        }
        for (name in names) {
            c = parent
            while (c != null) {
                for (m in c.declaredMethods) {
                    if (m.name != name) continue
                    if (Modifier.isStatic(m.modifiers)) continue
                    if (Modifier.isPrivate(m.modifiers)) continue
                    if (Modifier.isFinal(m.modifiers)) continue
                    if (!Modifier.isPublic(m.modifiers) && !Modifier.isProtected(m.modifiers)) continue
                    result.putIfAbsent(sigKey(m), m)
                }
                c = c.superclass
            }
        }
        return result.values.toList()
    }

    /**
     * 生成类要转发的构造器：父类全部 public/protected 构造器。
     *
     * 生成类在 `rbsh.gen` 包下，包私有构造器不可见，因此不参与转发。
     * 接口没有构造器，统一转发 `Object()`。
     */
    private fun collectConstructors(parent: Class<*>): List<Constructor<*>> =
        ctorCache.getOrPut(parent) {
            if (parent.isInterface) {
                listOf(Any::class.java.getDeclaredConstructor())
            } else {
                val visible = parent.declaredConstructors.filter {
                    val mod = it.modifiers
                    !Modifier.isPrivate(mod) &&
                        (Modifier.isPublic(mod) || Modifier.isProtected(mod))
                }
                if (visible.isEmpty()) {
                    throw UnsupportedOperationException(
                        "${parent.name} has no public/protected constructor visible to the generated subclass"
                    )
                }
                visible
            }
        }

    private fun sigKey(m: Method): String =
        m.name + "|" + m.parameterTypes.joinToString(",") { it.name } + "|" + m.returnType.name

    private fun ctorKey(c: Constructor<*>): String =
        "(" + c.parameterTypes.joinToString(",") { it.name } + ")V"

    private fun generate(
        parent: Class<*>,
        overrides: List<Method>,
        ctors: List<Constructor<*>>,
        key: String,
    ): Class<*> {
        val name = "rbsh.gen.S" + sha1(key).take(12)
        val gen = classTypeId(name)
        val parentId = typeId(parent)

        val dm = DexMaker()
        if (parent.isInterface) {
            dm.declare(gen, "Sub.java", Modifier.PUBLIC, TypeId.OBJECT, parentId)
        } else {
            dm.declare(gen, "Sub.java", Modifier.PUBLIC, parentId)
        }

        val tokenField = gen.getField(TypeId.LONG, "__rbshToken")
        val sessionField = gen.getField(TypeId.LONG, "__rbshSession")
        dm.declare(tokenField, Modifier.PUBLIC, null)
        dm.declare(sessionField, Modifier.PUBLIC, null)

        for (ctor in ctors) {
            emitConstructor(dm, gen, parent, parentId, ctor, tokenField, sessionField)
        }
        for (method in overrides) {
            emitOverride(dm, gen, method, tokenField, sessionField)
        }

        val dex = dm.generate()
        // 生成类要同时看见两拨类：`ScriptDispatcher` 在引擎 loader 上，父类可能在
        // 宿主 loader 上（`com.tencent.*`）或插件自己的 dex 里，单个 parent 覆盖不了，
        // 所以串成一条链。宿主 loader 未安装时退化成单个引擎 loader。
        val appLoader = SubclassGen::class.java.classLoader
            ?: throw IllegalStateException("SubclassGen has no classloader")
        val parent = chainOf(appLoader, JavaBridge.hostClassLoader())
        val dexFile = writeDex(dex, name.substringAfterLast('.'))
        val loader = if (dexFile != null) {
            DexClassLoader(dexFile.absolutePath, null, null, parent)
        } else {
            // 宿主私有目录不可用时功能优先，退回内存加载。
            InMemoryDexClassLoader(ByteBuffer.wrap(dex), parent)
        }
        return Class.forName(name, true, loader)
    }

    /**
     * 把生成的 dex 落到宿主私有目录，供 [DexClassLoader] 按文件加载。
     *
     * 不直接用 [InMemoryDexClassLoader]：它会在进程 maps 里留下 `anon:dalvik-DEX` 匿名映射，
     * 按文件加载则只出现宿主自己的路径。
     *
     * 写入经临时文件加原子重命名：[clearCaches] 之后同一个键会重新生成，
     * 就地覆盖仍被旧 loader 映射的文件会触发 SIGBUS。目录不可用时返回 null。
     */
    private fun writeDex(dex: ByteArray, simpleName: String): File? {
        val dir = HostInfo.getHostContext()?.codeCacheDir ?: return null
        val dst = File(dir, "$simpleName.dex")
        val tmp = File(dir, "$simpleName.${android.os.Process.myPid()}.tmp")
        try {
            dir.mkdirs()
            FileOutputStream(tmp).use { it.write(dex) }
            // 系统不允许动态加载可写的 dex（宿主 targetSdk 34 起），只读必须在 rename 之前设好
            if (!tmp.setReadOnly()) {
                Log.w("SubclassGen", "chmod ${dst.name} failed, fallback to in-memory dex")
                return null
            }
            if (tmp.renameTo(dst)) return dst
            // 旧的只读同名文件没被替换掉时，删除后重试
            if ((dst.delete() || !dst.exists()) && tmp.renameTo(dst)) return dst
            Log.w("SubclassGen", "rename ${dst.name} failed, fallback to in-memory dex")
            return null
        } catch (e: Exception) {
            Log.w("SubclassGen", "write ${dst.name} failed, fallback to in-memory dex: $e")
            return null
        } finally {
            tmp.delete()
        }
    }

    /**
     * 把多个 ClassLoader 串成一条链：按顺序尝试，全都抛 `ClassNotFoundException` 才失败。
     *
     * 宿主 loader 排前面（父类优先取宿主那份），引擎 loader 兜底（framework / boot 类
     * 和 `ScriptDispatcher` 都要靠它解析）。
     */
    private fun chainOf(engine: ClassLoader, host: ClassLoader?): ClassLoader =
        if (host == null) engine else ChainLoader(listOf(host, engine))

    private class ChainLoader(private val chain: List<ClassLoader>) : ClassLoader(chain.last()) {
        override fun loadClass(name: String, resolve: Boolean): Class<*> {
            for (loader in chain) {
                try {
                    return loader.loadClass(name)
                } catch (_: ClassNotFoundException) {
                }
            }
            return super.loadClass(name, resolve)
        }
    }

    /** 构造器转发：invoke-direct Parent.<init>(同签名)，再把两个 token 字段清零。 */
    private fun emitConstructor(
        dm: DexMaker,
        gen: TypeId<Any>,
        parent: Class<*>,
        parentId: TypeId<Any>,
        ctor: Constructor<*>,
        tokenField: com.android.dx.FieldId<Any, Long>,
        sessionField: com.android.dx.FieldId<Any, Long>,
    ) {
        val paramIds = ctor.parameterTypes.map { typeId(it) }.toTypedArray()
        val code = dm.declare(gen.getConstructor(*paramIds), Modifier.PUBLIC)
        // DexMaker 硬约束：newLocal / getThis / getParameter 必须在第一条指令之前完成，
        // 否则抛 "Cannot allocate locals after adding instructions"。
        val self = code.getThis(gen)
        val zero = code.newLocal(TypeId.LONG)
        val params = Array(paramIds.size) { i -> code.getParameter(i, paramIds[i]) }
        val superCtor = if (parent.isInterface) {
            TypeId.OBJECT.getConstructor()
        } else {
            parentId.getConstructor(*paramIds)
        }
        code.invokeDirect(superCtor, null, self, *params)
        code.loadConstant(zero, 0L)
        code.iput(tokenField, self, zero)
        code.iput(sessionField, self, zero)
        code.returnVoid()
    }

    /**
     * 方法体固定模板：
     * 读 token/session → 参数装箱进 Object[] → `ScriptDispatcher.invoke` → 按返回类型出口。
     *
     * 构造期父类回调时脚本闭包表为空，native 侧返回错误 → invoke 返回 null →
     * void 直接返回，引用类型返回 null，基本类型给默认值（由 toXxx 助手兜底）。
     */
    private fun emitOverride(
        dm: DexMaker,
        gen: TypeId<Any>,
        method: Method,
        tokenField: com.android.dx.FieldId<Any, Long>,
        sessionField: com.android.dx.FieldId<Any, Long>,
    ) {
        val paramIds = method.parameterTypes.map { typeId(it) }.toTypedArray()
        val returnType = method.returnType
        val code = if (returnType == Void.TYPE) {
            dm.declare(gen.getMethod(TypeId.VOID, method.name, *paramIds), Modifier.PUBLIC)
        } else {
            dm.declare(gen.getMethod(typeId(returnType), method.name, *paramIds), Modifier.PUBLIC)
        }

        // DexMaker 硬约束：以下所有 Local 必须在第一条指令之前分配完毕
        // （newLocal / getThis / getParameter 都不允许出现在指令之后）。
        val self = code.getThis(gen)
        val token = code.newLocal(TypeId.LONG)
        val session = code.newLocal(TypeId.LONG)
        val name = code.newLocal(TypeId.STRING)
        val size = code.newLocal(TypeId.INT)
        val args = code.newLocal(OBJECT_ARRAY)
        // invoke 的返回类型是 Object，先落在这个局部里，再按方法声明的类型转换。
        val raw = code.newLocal(TypeId.OBJECT)
        val out = if (returnType == Void.TYPE) null else code.newLocal(typeId(returnType))
        val indexes = Array(paramIds.size) { code.newLocal(TypeId.INT) }
        val params = Array(paramIds.size) { i -> code.getParameter(i, paramIds[i]) }
        val boxedSlots = Array<Local<Any>?>(paramIds.size) { i ->
            if (method.parameterTypes[i].isPrimitive) code.newLocal(TypeId.OBJECT) else null
        }

        code.iget(tokenField, token, self)
        code.iget(sessionField, session, self)
        // 键带参数个数：与 Rust 侧 new_java_subclass 的建表键一致，同名重载才分得开。
        code.loadConstant(name, method.name + "#" + method.parameterTypes.size)
        code.loadConstant(size, paramIds.size)
        code.newArray(args, size)
        for (i in paramIds.indices) {
            val index = indexes[i]
            code.loadConstant(index, i)
            val value: Local<Any> = boxedSlots[i]?.let { slot ->
                val wrapperId = typeId(wrapperOf(method.parameterTypes[i]))
                val valueOf = wrapperId.getMethod(wrapperId, "valueOf", paramIds[i])
                code.invokeStatic(valueOf, slot, params[i])
                slot
            } ?: params[i]
            code.aput(args, index, value)
        }

        val dispatcher = classTypeId(ScriptDispatcher::class.java.name)
        val invoke = dispatcher.getMethod(
            TypeId.OBJECT,
            "invoke",
            TypeId.LONG,
            TypeId.LONG,
            TypeId.STRING,
            TypeId.OBJECT,
            OBJECT_ARRAY,
        )
        code.invokeStatic(invoke, raw, token, session, name, self, args)

        when {
            returnType == Void.TYPE -> code.returnVoid()
            returnType.isPrimitive -> {
                val target = out!!
                val helper = dispatcher.getMethod(typeId(returnType), unboxName(returnType), TypeId.OBJECT)
                code.invokeStatic(helper, target, raw)
                code.returnValue(target)
            }
            else -> {
                // 引用类型：CastException 直接抛给父类调用方，与 Java 里写错类型的表现一致。
                val target = out!!
                code.cast(target, raw)
                code.returnValue(target)
            }
        }
    }

    /** 基本类型对应的包装类，供 `valueOf` 装箱。 */
    private fun wrapperOf(primitive: Class<*>): Class<*> = when (primitive) {
        java.lang.Boolean.TYPE -> java.lang.Boolean::class.java
        java.lang.Byte.TYPE -> java.lang.Byte::class.java
        java.lang.Character.TYPE -> java.lang.Character::class.java
        java.lang.Short.TYPE -> java.lang.Short::class.java
        java.lang.Integer.TYPE -> java.lang.Integer::class.java
        java.lang.Long.TYPE -> java.lang.Long::class.java
        java.lang.Float.TYPE -> java.lang.Float::class.java
        java.lang.Double.TYPE -> java.lang.Double::class.java
        else -> throw IllegalArgumentException("not a primitive: ${primitive.name}")
    }

    /** 基本类型对应的 [ScriptDispatcher] 拆箱助手名。 */
    private fun unboxName(primitive: Class<*>): String = when (primitive) {
        java.lang.Boolean.TYPE -> "toBoolean"
        java.lang.Byte.TYPE -> "toByte"
        java.lang.Character.TYPE -> "toChar"
        java.lang.Short.TYPE -> "toShort"
        java.lang.Integer.TYPE -> "toInt"
        java.lang.Long.TYPE -> "toLong"
        java.lang.Float.TYPE -> "toFloat"
        java.lang.Double.TYPE -> "toDouble"
        else -> throw IllegalArgumentException("not a primitive: ${primitive.name}")
    }

    private fun cacheKey(parent: Class<*>, sigs: List<String>, ctors: List<String>): String =
        // 键必须带 parent 的 ClassLoader 身份：插件重载后同名类是另一份 Class，
        // 只按类名做键会命中上一个插件时代的生成类（super 指向旧 loader，会炸
        // ClassCastException，且旧 loader 被缓存永久强引用）。与 ReflectCache.typeKey 同思路。
        parent.name + "@" + System.identityHashCode(parent.classLoader) +
            "#" + sigs.sorted().joinToString(";") + "#" + ctors.sorted().joinToString(";")

    /** 清空生成类缓存（loadDex / 会话全部销毁时调用，释放对旧 loader 的强引用）。 */
    @JvmStatic
    fun clearCaches() {
        cache.clear()
        ctorCache.clear()
    }

    private fun sha1(text: String): String {
        val bytes = MessageDigest.getInstance("SHA-1").digest(text.toByteArray())
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) sb.append(String.format("%02x", b))
        return sb.toString()
    }
}
