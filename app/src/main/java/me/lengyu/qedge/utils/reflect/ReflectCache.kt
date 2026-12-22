package me.lengyu.qedge.utils.reflect

import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap

/**
 * @Author 冷雨
 * @Description 反射缓存工具类
 */
internal object ReflectCache {

    private val NOT_FOUND = Any()
    private val methodCache = ConcurrentHashMap<String, Any>()
    private val fieldCache = ConcurrentHashMap<String, Any>()
    private val constructorCache = ConcurrentHashMap<String, Any>()

    fun getMethod(key: String, finder: () -> Method?): Method? {
        val result = methodCache.computeIfAbsent(key) {
            finder() ?: NOT_FOUND
        }
        return if (result === NOT_FOUND) null else result as Method
    }

    fun getField(key: String, finder: () -> Field?): Field? {
        val result = fieldCache.computeIfAbsent(key) {
            finder() ?: NOT_FOUND
        }
        return if (result === NOT_FOUND) null else result as Field
    }

    fun getConstructor(key: String, finder: () -> Constructor<*>?): Constructor<*>? {
        val result = constructorCache.computeIfAbsent(key) {
            finder() ?: NOT_FOUND
        }
        return if (result === NOT_FOUND) null else result as Constructor<*>
    }

    fun generateMethodKey(
        clazz: Class<*>,
        methodName: String?,
        paramTypes: Array<out Class<*>?>?
    ): String {
        return buildString {
            append(typeKey(clazz)).append("#")
            append(methodName ?: "*").append("(")
            if (paramTypes != null) {
                paramTypes.joinTo(this, ",") { if (it == null) "?" else typeKey(it) }
            } else {
                append("*")
            }
            append(")")
        }
    }

    /**
     * 类型缓存键：类名 + ClassLoader 身份。
     *
     * 同名类可能来自不同 ClassLoader（宿主、模块、插件 loadDex 各一份），只按类名做键
     * 会把 A 的 Method/Constructor 命中给 B 的同名类，调用时报
     * "Expected receiver of type X, but got X"。类名在同一 ClassLoader 内唯一，
     * 所以「类名 + loader 身份」足以唯一定位一个 Class。
     */
    private fun typeKey(type: Class<*>): String =
        type.name + "@" + System.identityHashCode(type.classLoader)
}