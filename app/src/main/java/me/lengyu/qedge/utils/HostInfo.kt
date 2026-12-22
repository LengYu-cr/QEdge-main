package me.lengyu.qedge.utils

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.Environment

@Suppress("DEPRECATION")
@SuppressLint("StaticFieldLeak")
/**
 * @Author 冷雨
 * @Description 主进程信息工具类
 */
object HostInfo {
    const val PACKAGE_NAME_QQ = "com.tencent.mobileqq"
    const val PACKAGE_NAME_TIM = "com.tencent.tim"

    private var _hostContext: Context? = null
    private var _moduleDataPath: String = ""

    @JvmField
    var packageName: String = ""

    @JvmField
    var moduleVersionName: String = ""

    @JvmField
    var moduleVersionCode: Long = 0

    @JvmField
    var processName: String = ""

    var hostName: String = "Host App"
        private set

    val isQQ: Boolean
        get() = packageName == PACKAGE_NAME_QQ
    val isTIM: Boolean
        get() = packageName == PACKAGE_NAME_TIM

    val isInHostProcess: Boolean
        get() = isQQ || isTIM

    @JvmField
    var versionCode: Long = 0
    @JvmField
    var versionName: String = ""

    /** 宿主当前 QUA（如 V1_AND_SQ_9.3.95_17090_YYB_D）；取不到宿主常量时按版本拼接兜底 */
    @JvmStatic
    fun qua(): String {
        val fromHost = runCatching {
            val clazz = ReflectUtils.findClassIfExists("cooperation.qzone.QUA")
            clazz?.getMethod("getQUA3")?.invoke(null)?.toString().orEmpty()
        }.getOrDefault("")
        if (fromHost.isNotEmpty()) return fromHost
        return "V1_AND_SQ_${versionName.ifEmpty { "0" }}_${versionCode}_YYB_D"
    }

    /** 模块自身 APK 的 native 库目录，用于用绝对路径加载 so（寄生 ClassLoader 下无法 loadLibrary）。 */
    @JvmField
    var moduleNativeLibraryDir: String = ""

    @JvmStatic
    fun init(context: Context) {
        _hostContext = context

        // 模块自身版本单独读，放在下面 QQ 信息读取之前：
        // 那边任何一处抛异常都不会影响这里，保证模块版本始终可用
        loadModuleVersion()

        runCatching {
            val pm = context.packageManager
            val info = pm.getPackageInfo(context.packageName, 0)
            versionCode =
                if (Build.VERSION.SDK_INT > 28)
                    info.longVersionCode
                else
                    info.versionCode.toLong()
            versionName = info.versionName.orEmpty()
            val appInfo = pm.getApplicationInfo(packageName, 0)
            hostName = pm.getApplicationLabel(appInfo).toString()

            // 记录模块 APK 的 native 库目录，供 DexKitManager 用绝对路径加载 libdexkit.so
            moduleNativeLibraryDir =
                pm.getApplicationInfo("me.lengyu.qedge", 0).nativeLibraryDir.orEmpty()
        }

        val externalDir = context.getExternalFilesDir(null)?.parentFile
        _moduleDataPath = externalDir?.let { "${it.absolutePath}/QEdge/" }
            ?: "${Environment.getExternalStorageDirectory().absolutePath}/Android/data/${context.packageName}/QEdge/"
        
        //android.util.Log.i("QEdge", "HostInfo.init: moduleDataPath = $_moduleDataPath")
    }

    /**
     * 读取模块 APK 里的 META-INF/xposed/xposed_module 作为模块版本。
     *
     * 发布时只改这份文件即可，不再依赖 PackageManager 跨包查询
     * （分身、Android 11+ 包可见性、没安装独立包等情况都可能查不到）。
     */
    private fun loadModuleVersion() {
        val parsed = runCatching { readXposedModuleInfo() }.getOrNull()
        if (parsed != null && parsed.first.isNotEmpty()) {
            moduleVersionName = parsed.first
            moduleVersionCode = parsed.second
            return
        }
        // 兜底：模块被合并进宿主（LSPatch 内置等）读不到文件时，用构建期写入的值
        moduleVersionName = me.lengyu.qedge.BuildConfig.VERSION_NAME
        moduleVersionCode = me.lengyu.qedge.BuildConfig.VERSION_CODE.toLong()
    }

    /** 解析模块 APK 内的 META-INF/xposed/xposed_module，返回 (versionName, versionCode) */
    private fun readXposedModuleInfo(): Pair<String, Long>? {
        val apkPath = moduleApkPath() ?: return null
        java.util.zip.ZipFile(apkPath).use { zip ->
            val entry = zip.getEntry("META-INF/xposed/xposed_module") ?: return null
            var name = ""
            var code = 0L
            zip.getInputStream(entry).bufferedReader().useLines { lines ->
                for (line in lines) {
                    val text = line.trim()
                    if (text.isEmpty() || text.startsWith("#")) continue
                    val idx = text.indexOf('=')
                    if (idx <= 0) continue
                    val key = text.substring(0, idx).trim()
                    val value = text.substring(idx + 1).trim()
                    when (key) {
                        "version" -> name = value
                        "versionCode" -> code = value.toLongOrNull() ?: 0L
                    }
                }
            }
            return if (name.isEmpty()) null else Pair(name, code)
        }
    }

    /** 模块自身 APK 路径：从类来源取，避免 PackageManager 查询失败 */
    private fun moduleApkPath(): String? {
        return try {
            val location = HostInfo::class.java.protectionDomain?.codeSource?.location ?: return null
            val file = java.io.File(location.toURI())
            if (file.isFile) file.absolutePath else null
        } catch (_: Throwable) {
            null
        }
    }


    @JvmStatic
    fun getHostContext(): Context? = _hostContext

    @JvmStatic
    fun getContext(): Context? = _hostContext

    @JvmStatic
    fun setHostContext(context: Context) {
        _hostContext = context
    }

    @JvmStatic
    fun getModuleDataPath(): String = _moduleDataPath

    /**
     * 判断系统是否处于暗色模式（DarkModeManager.k() 同款逻辑）
     * Android 10 (API 29) 及以上才支持暗色模式
     */
    @JvmStatic
    fun isSystemDarkModeSupported(): Boolean = Build.VERSION.SDK_INT >= 29

    /**
     * 判断系统当前是否为暗色模式（DarkModeManager.l() 同款逻辑）
     * 对应 (uiMode & UI_MODE_NIGHT_MASK) == UI_MODE_NIGHT_YES
     */
    @JvmStatic
    fun isSystemDarkMode(): Boolean {
        val context = _hostContext ?: return false
        val uiMode = context.resources.configuration.uiMode
        return (uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    }

    /**
     * 判断 QQ 当前主题是否为夜间模式（DarkModeManager.l() 同款逻辑）
     * 通过反射调用 ThemeUtil.isNowThemeIsNight()
     */
    @JvmStatic
    fun isHostNightTheme(): Boolean {
        return try {
            val themeUtil = Class.forName("com.tencent.mobileqq.vas.theme.api.ThemeUtil")
            val method = themeUtil.getDeclaredMethod("isNowThemeIsNight",
                Class.forName("mqq.app.AppRuntime"),
                java.lang.Boolean.TYPE,
                String::class.java
            )
            method.invoke(null, null, false, null) as Boolean
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * 综合判断当前是否为暗色主题
     * 优先跟随QQ主题，ThemeUtil调用失败时回退到系统暗色模式
     */
    @JvmStatic
    fun isDarkTheme(): Boolean {
        if (!isSystemDarkModeSupported()) return false
        return try {
            val themeUtil = Class.forName("com.tencent.mobileqq.vas.theme.api.ThemeUtil")
            val method = themeUtil.getDeclaredMethod("isNowThemeIsNight",
                Class.forName("mqq.app.AppRuntime"),
                java.lang.Boolean.TYPE,
                String::class.java
            )
            method.invoke(null, null, false, null) as Boolean
        } catch (_: Throwable) {
            isSystemDarkMode()
        }
    }
}