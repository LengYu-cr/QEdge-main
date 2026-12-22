package me.lengyu.qedge.hook.item

import de.robv.android.xposed.XposedHelpers
import me.lengyu.qedge.hook.annotation.HookItemAnnotation
import me.lengyu.qedge.hook.base.BaseApiHookItem
import me.lengyu.qedge.hook.base.Listener
import me.lengyu.qedge.utils.LogUtils
import me.lengyu.qedge.utils.ReflectUtils
import me.lengyu.qedge.utils.dexkit.DexKitCache
import me.lengyu.qedge.utils.dexkit.DexKitTask
import me.lengyu.qedge.utils.hook.hookBefore
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.query.base.BaseFinder
import java.io.File
import java.lang.reflect.Method

/**
 * @Author 冷雨
 * @Description 拦截 Root / 环境检测（Java 层）：
 * 1. PandoraEx 的 RuntimeMonitor.exec 执行 su 探测命令（类名稳定，直接反射）；
 * 2. TuringFD / TuringCAM / Bugly / GathererGA / CameraSDK 等 SDK 的
 *    /proc 读取、TracerPid、adb_enabled、xposed installer、su 路径等检测。
 *
 * 不硬编码混淆类名和方法名，统一用 DexKit 按字符串/参数特征匹配方法；
 * 同一特征可能命中多个 SDK 的多个方法，因此全部使用多结果 key 覆盖全部命中。
 * 无开关始终生效，所有 hook 回调与查找逻辑均有 try/catch 保护。
 */
@HookItemAnnotation(value = "拦截 Root 检测", category = "item", desc = "拦截 PandoraEx 及各类 SDK 的 Root/环境检测，避免 QQ 判定设备异常")
object BlockRootDetect : BaseApiHookItem<Listener>(), DexKitTask {

    private const val TAG = "BlockRootDetect"
    private const val MONITOR_CLASS = "com.tencent.qmethod.pandoraex.monitor.RuntimeMonitor"

    private const val MULTI = DexKitCache.MULTI_SUFFIX

    // ---- DexKit 多结果查找 key ----
    private const val KEY_TRACERPID_STATUS = "tracerpid_status$MULTI"
    private const val KEY_PROC_CMDLINE = "proc_cmdline$MULTI"
    private const val KEY_ADB_ENABLED = "adb_enabled$MULTI"
    private const val KEY_DEBUG_INFO = "debug_info$MULTI"
    private const val KEY_XPOSED_INSTALLER = "xposed_installer$MULTI"
    private const val KEY_SU_PATH = "su_path$MULTI"
    private const val KEY_ENV_DETECT = "env_detect$MULTI"

    private const val PROC_SELF_STATUS = "/proc/self/status"
    private const val TRACER_PID = "TracerPid"
    private const val PROC_CMDLINE_FMT = "/proc/%d/cmdline"
    private const val ADB_ENABLED = "adb_enabled"
    private const val DEV_SETTINGS_ENABLED = "development_settings_enabled"
    private const val RO_DEBUGGABLE = "ro.debuggable"
    private const val RO_SECURE = "ro.secure"
    private const val XPOSED_INSTALLER_PKG = "de.robv.android.xposed.installer"
    private const val ENV_DETECT = "env_detect"

    /**
     * 用 DexKit 按字符串特征定位检测方法，避免硬编码混淆后的类名/方法名。
     * key 均带 #MULTI 后缀，查找时保存全部命中方法。
     */
    override fun getQueryMap(): Map<String, BaseFinder> = mapOf(
        // 读 /proc/self/status 查 TracerPid 的方法（TuringCAM oqKCa / TuringFD Norma 等）
        KEY_TRACERPID_STATUS to FindMethod().apply {
            matcher {
                usingStrings(PROC_SELF_STATUS, TRACER_PID)
            }
        },
        // 读 /proc/<pid>/cmdline 的方法（TuringFD Pineapple 等）
        KEY_PROC_CMDLINE to FindMethod().apply {
            matcher {
                usingStrings(PROC_CMDLINE_FMT)
            }
        },
        // 查 adb_enabled / 开发者选项的方法
        KEY_ADB_ENABLED to FindMethod().apply {
            matcher {
                usingStrings(ADB_ENABLED, DEV_SETTINGS_ENABLED)
            }
        },
        // CameraSDK 设备调试信息（ro.secure / ro.debuggable）
        KEY_DEBUG_INFO to FindMethod().apply {
            matcher {
                usingStrings(RO_DEBUGGABLE, RO_SECURE)
            }
        },
        // 检测 Xposed installer 是否安装
        KEY_XPOSED_INSTALLER to FindMethod().apply {
            matcher {
                usingStrings(XPOSED_INSTALLER_PKG)
            }
        },
        // 各类 su 路径检测（wlogin / Bugly / GathererGA / LightDevice 等）
        KEY_SU_PATH to FindMethod().apply {
            matcher {
                usingStrings("/system/bin/su", "/system/xbin/su")
            }
        },
        // O3Report 环境检测上报
        KEY_ENV_DETECT to FindMethod().apply {
            matcher {
                usingStrings(ENV_DETECT)
            }
        }
    )

    override fun loadHook() {
        hookRuntimeMonitor()
        hookTracerPidStatus()
        hookProcCmdline()
        hookAdbEnabled()
        hookDebugInfo()
        hookXposedInstaller()
        hookSuPath()
        hookEnvDetect()
    }

    // ---- 1. PandoraEx RuntimeMonitor.exec su 探测 ----
    private fun hookRuntimeMonitor() {
        try {
            val classLoader = ReflectUtils.hostClassLoader ?: return
            val clazz = try {
                XposedHelpers.findClass(MONITOR_CLASS, classLoader)
            } catch (t: Throwable) {
                LogUtils.e(TAG, "未找到 RuntimeMonitor: ${t.message}")
                return
            }

            val target: Method? = clazz.declaredMethods.firstOrNull {
                it.name == "exec" && it.parameterTypes.size == 4 &&
                    it.parameterTypes[0] == Runtime::class.java &&
                    it.parameterTypes[1] == Array<String>::class.java &&
                    it.parameterTypes[3] == File::class.java
            }
            if (target == null) {
                LogUtils.e(TAG, "未找到 exec(Runtime, String[], String[], File)")
                return
            }

            target.isAccessible = true
            target.hookBefore { param ->
                try {
                    val cmd = param.args.getOrNull(1) as? Array<*> ?: return@hookBefore
                    if (!isSuProbe(cmd)) return@hookBefore
                    param.args[1] = arrayOf("echo")
                } catch (t: Throwable) {
                    LogUtils.e(TAG, "RuntimeMonitor hook error: ${t.message}")
                }
            }
        } catch (t: Throwable) {
            LogUtils.e(TAG, "hookRuntimeMonitor error: ${t.message}")
        }
    }

    private fun isSuProbe(cmd: Array<*>): Boolean {
        for (arg in cmd) {
            val text = arg as? String ?: continue
            if (text.split(' ', '\t').any { it == "su" || it.endsWith("/su") }) {
                return true
            }
        }
        return false
    }

    // ---- 2. /proc/self/status 解析 TracerPid ----
    private fun hookTracerPidStatus() {
        hookAllMatches(KEY_TRACERPID_STATUS, forced = false)
    }

    // ---- 3. /proc/<pid>/cmdline 读取 ----
    private fun hookProcCmdline() {
        hookAllMatches(KEY_PROC_CMDLINE, forced = false)
    }

    // ---- 4. adb_enabled / development_settings_enabled ----
    private fun hookAdbEnabled() {
        hookAllMatches(KEY_ADB_ENABLED, forced = false)
    }

    // ---- 5. CameraSDK DeviceInfo 调试信息 ----
    private fun hookDebugInfo() {
        hookAllMatches(KEY_DEBUG_INFO, forced = true)
    }

    // ---- 6. Xposed installer 检测 ----
    private fun hookXposedInstaller() {
        hookAllMatches(KEY_XPOSED_INSTALLER, forced = false)
    }

    // ---- 7. su 路径检测 ----
    private fun hookSuPath() {
        hookAllMatches(KEY_SU_PATH, forced = false)
    }

    // ---- 8. O3Report env_detect 上报 ----
    private fun hookEnvDetect() {
        hookAllMatches(KEY_ENV_DETECT, forced = true)
    }

    /**
     * 取出该特征命中的全部方法并逐个 hook。
     * void 方法与找不到的方法跳过（void 无法 setResult，跳过不影响其它方法）。
     */
    private fun hookAllMatches(key: String, forced: Boolean) {
        try {
            val methods = requireMethods(key)
            if (methods.isEmpty()) {
                LogUtils.e(TAG, "未命中方法: $key")
                return
            }
            var hooked = 0
            for (method in methods) {
                try {
                    if (method.returnType == Void.TYPE) continue
                    method.isAccessible = true
                    method.hookBefore { param ->
                        try {
                            param.setResult(defaultResult(method.returnType, forced))
                        } catch (t: Throwable) {
                            LogUtils.e(TAG, "$key hook error: ${t.message}")
                        }
                    }
                    hooked++
                } catch (t: Throwable) {
                    LogUtils.e(TAG, "$key hook failed: ${t.message}")
                }
            }
            LogUtils.d(TAG, "$key 命中=${methods.size} 已hook=$hooked")
        } catch (t: Throwable) {
            LogUtils.e(TAG, "hookAllMatches($key) error: ${t.message}")
        }
    }

    /**
     * 按返回类型生成"安全"结果：
     * - boolean -> false
     * - int/long/short/byte/float/double/char -> 0
     * - String -> null（forced 时为 ""）
     * - 对象 -> null
     */
    private fun defaultResult(returnType: Class<*>, forced: Boolean): Any? {
        return when (returnType) {
            java.lang.Boolean.TYPE -> false
            java.lang.Integer.TYPE -> 0
            java.lang.Long.TYPE -> 0L
            java.lang.Short.TYPE -> 0.toShort()
            java.lang.Byte.TYPE -> 0.toByte()
            java.lang.Float.TYPE -> 0f
            java.lang.Double.TYPE -> 0.0
            java.lang.Character.TYPE -> '\u0000'
            String::class.java -> if (forced) "" else null
            else -> null
        }
    }
}
