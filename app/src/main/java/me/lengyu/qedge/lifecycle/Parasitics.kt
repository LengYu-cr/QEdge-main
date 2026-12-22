package me.lengyu.qedge.lifecycle

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Instrumentation
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.AssetManager
import android.content.res.Resources
import android.content.res.loader.ResourcesLoader
import android.content.res.loader.ResourcesProvider
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.PersistableBundle
import de.robv.android.xposed.XposedBridge
import me.lengyu.qedge.BuildConfig
import me.lengyu.qedge.R
import me.lengyu.qedge.activity.SettingActivity
import me.lengyu.qedge.utils.HostInfo
import me.lengyu.qedge.utils.LogUtils
import me.lengyu.qedge.utils.reflect.ClassUtils
import me.lengyu.qedge.utils.reflect.callMethod
import me.lengyu.qedge.utils.reflect.callStaticMethod
import me.lengyu.qedge.utils.reflect.findMethod
import me.lengyu.qedge.utils.reflect.getObject
import me.lengyu.qedge.utils.reflect.getObjectByTypeOrNull
import me.lengyu.qedge.utils.reflect.getStaticObject
import me.lengyu.qedge.utils.reflect.setObject
import me.lengyu.qedge.utils.reflect.toClass
import java.io.File
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.lang.reflect.Proxy
/**
 * @Author 冷雨
 * @Description 活动寄生类
 */
@SuppressLint("DiscouragedPrivateApi", "PrivateApi")
@Suppress("DEPRECATION")
object Parasitics {
    private const val STUB_DEFAULT_ACTIVITY =
        "com.tencent.mobileqq.activity.photo.CameraPreviewActivity"
    private const val ACTIVITY_PROXY_INTENT = "ACTIVITY_PROXY_INTENT"

    private val moduleLoader by lazy { ClassUtils.moduleClassLoader }
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    private object ModulePathHolder {
        @JvmStatic
        var modulePath: String? = null
    }

    private object ResourcesLoaderHolderApi30 {
        var sResourcesLoader: ResourcesLoader? = null
    }

    private var initialized = false

    /** addLoaders 已经失败过的宿主 Resources，不再对它们重试 */
    private val failedResources = java.util.Collections.newSetFromMap(java.util.WeakHashMap<Resources, Boolean>())

    /** IPC 代理是否已装好：装好后不必再包，重复包会让代理链越来越长 */
    @Volatile
    private var atmHooked = false
    @Volatile
    private var pmHooked = false

    private fun isTargetActivity(className: String?): Boolean {
        if (className == null) return false
        if (DynamicActivityRegistry.contains(className)) return true
        if (!className.startsWith(BuildConfig.APPLICATION_ID)) return false

        return runCatching {
            val targetClass = moduleLoader.loadClass(className)
            SettingActivity::class.java.isAssignableFrom(targetClass)
        }.getOrElse { false }
    }

    fun setModulePath(path: String?) {
        ModulePathHolder.modulePath = path
    }

    /**
     * 取模块 APK 路径。
     *
     * 模块 APK 一旦被覆盖安装（adb install -r / 商店更新），安装会话目录
     * （/data/app/~~xxx/...）就会换成新的，旧路径会被系统删除。而 QQ 主进程常常长时间存活
     * （杀后台只清任务栈，不一定杀死进程），进程里缓存的旧路径已经失效，继续用它注入资源必然失败：
     * 模块页面里所有 R.drawable 都取不到，第一个 painterResource 就抛
     * Resources$NotFoundException 闪退 —— 这就是「有时杀后台再进来找不到资源」的来源。
     *
     * 所以这里每次都用 PackageManager 实时解析当前安装路径，而不是信任进程启动时缓存的值。
     */
    private fun getModulePath(): String? {
        val live = runCatching {
            val pm = android.app.AndroidAppHelper.currentApplication()?.packageManager
                ?: return@runCatching null
            pm.getApplicationInfo(BuildConfig.APPLICATION_ID, 0).sourceDir
        }.getOrNull()
        if (live != null && File(live).exists()) {
            if (live != ModulePathHolder.modulePath) {
                LogUtils.i("Parasitics", "模块路径更新为: $live")
                ModulePathHolder.modulePath = live
            }
            return live
        }
        // PackageManager 拿不到（宿主 Application 还没 attach）时才回退到缓存值
        return ModulePathHolder.modulePath
    }

    /** 模块 APK 路径，供宿主进程里需要读模块资源的地方使用 */
    fun moduleApkPath(): String? = getModulePath()
    @JvmStatic
    fun initForStubActivity(ctx: Context) {
        runCatching {
            val activityThreadClass = "android.app.ActivityThread".toClass
            val currentActivityThread =
                activityThreadClass.callStaticMethod("currentActivityThread") ?: return

            val instrumentation =
                currentActivityThread.getObject("mInstrumentation") as Instrumentation
            if (instrumentation !is ProxyInstrumentation) {
                currentActivityThread.setObject(
                    "mInstrumentation",
                    ProxyInstrumentation(instrumentation)
                )
            }

            val mH = currentActivityThread.getObject("mH") as Handler
            val originalCallback = mH.getObjectByTypeOrNull<Handler.Callback>(Handler::class.java)

            mH.setObject("mCallback", Handler.Callback { msg ->
                val handledObj = when (msg.what) {
                    100 -> msg.obj
                    159 -> msg.obj
                    else -> null
                }
                handledObj?.let { handleLaunchMessage(it, msg.what) }
                originalCallback?.handleMessage(msg) ?: false
            }, Handler::class.java)

            hookIActivityManager()
            hookIPackageManager(ctx, currentActivityThread)

            // 不在进程早期向 QQ 全局 Resources 注入模块资源：addLoaders 会扰动启动期
            // 渲染时序，实测触发 QQ 9.3.75 内置浏览器标题栏的渲染竞态（顶部乱码）。
            // 资源注入改由 ProxyInstrumentation.callActivityOnCreate 按需执行，
            // 各功能注入点（QQSettingInject/ChatSettingLoader 等）也均有按需调用兜底。

            initialized = true
        }
    }

    fun ensureInitialized(ctx: Context) {
        if (!initialized) {
            initForStubActivity(ctx)
            return
        }
        // 正常情况下 initForStubActivity 已经把 Instrumentation / IPC 代理都装好了，
        // 这里是纯粹的重复调用（各功能弹窗前都会调一次），直接返回。
        // 之前每次都会重新给 IActivityTaskManager / IPackageManager 包一层动态代理，
        // 代理链随打开次数不断变长，宿主之后每次 IPC 都要穿过整条链，越用越卡。
        if (atmHooked && pmHooked) return
        runCatching {
            val activityThreadClass = "android.app.ActivityThread".toClass
            val currentActivityThread =
                activityThreadClass.callStaticMethod("currentActivityThread") ?: return

            val instrumentation =
                currentActivityThread.getObject("mInstrumentation") as Instrumentation
            if (instrumentation !is ProxyInstrumentation) {
                currentActivityThread.setObject(
                    "mInstrumentation",
                    ProxyInstrumentation(instrumentation)
                )
            }

            hookIActivityManager()
            hookIPackageManager(ctx, currentActivityThread)
        }
    }

    private fun hookIActivityManager() {
        if (atmHooked) return
        val singletonInstance = resolveActivityManagerSingleton() ?: return
        val mInstance = singletonInstance.getObject("mInstance", "android.util.Singleton".toClass)

        val iamInterface = if (Build.VERSION.SDK_INT >= 29) {
            "android.app.IActivityTaskManager".toClass
        } else {
            "android.app.IActivityManager".toClass
        }

        val proxy = Proxy.newProxyInstance(moduleLoader, arrayOf(iamInterface)) { _, method, args ->
            if ("asBinder" == method.name) {
                return@newProxyInstance (mInstance as android.os.IInterface).asBinder()
            }
            
            if ("startActivity" == method.name) {
                args?.indexOfFirst { it is Intent }?.takeIf { it != -1 }?.let { index ->
                    val raw = args[index] as Intent
                    val component = raw.component
                    if (component != null && HostInfo.packageName == component.packageName &&
                        isTargetActivity(component.className)
                    ) {
                        args[index] = Intent().apply {
                            setClassName(component.packageName, STUB_DEFAULT_ACTIVITY)
                            putExtra(ACTIVITY_PROXY_INTENT, raw)
                            flags = raw.flags
                        }
                    }
                }
            }
            invokeOriginal(mInstance, method, args)
        }

        singletonInstance.setObject("mInstance", proxy, "android.util.Singleton".toClass)
        atmHooked = true
    }

    private fun hookIPackageManager(ctx: Context, currentActivityThread: Any) {
        if (pmHooked) return
        val sPackageManager = currentActivityThread.getObject("sPackageManager")
        val ipmInterface = "android.content.pm.IPackageManager".toClass

        val proxy = Proxy.newProxyInstance(
            ipmInterface.classLoader,
            arrayOf(ipmInterface)
        ) { _, method, args ->
            if ("getActivityInfo" == method.name && args?.isNotEmpty() == true) {
                val component = args[0] as? ComponentName
                if (component != null && HostInfo.packageName == component.packageName &&
                    isTargetActivity(component.className)
                ) {
                    val flags = (args[1] as? Number)?.toLong() ?: 0L
                    val forged = CounterfeitActivityInfoFactory.makeProxyActivityInfo(
                        component.className,
                        flags
                    )
                    // 伪造失败时回退真实结果，避免 null 或异常穿透 Binder 代理崩宿主
                    if (forged != null) {
                        return@newProxyInstance forged
                    }
                }
            }
            invokeOriginal(sPackageManager, method, args)
        }

        currentActivityThread.setObject("sPackageManager", proxy)
        ctx.packageManager.setObject("mPM", proxy)
        pmHooked = true
    }

    private fun invokeOriginal(target: Any, method: Method, args: Array<Any?>?): Any? {
        return try {
            method.invoke(target, *args.orEmpty())
        } catch (e: InvocationTargetException) {
            throw e.targetException
        }
    }

    private fun resolveActivityManagerSingleton(): Any? {
        return runCatching {
            val atmClass = "android.app.ActivityTaskManager".toClass
            val singleton = atmClass.getStaticObject("IActivityTaskManagerSingleton")
            "android.util.Singleton".toClass.findMethod { name = "get" }.invoke(singleton)
            singleton
        }.recoverCatching {
            "android.app.ActivityManager".toClass.getStaticObject("IActivityManagerSingleton")
        }.recoverCatching {
            "android.app.ActivityManagerNative".toClass.getStaticObject("gDefault")
        }.getOrNull()
    }

    private fun handleLaunchMessage(obj: Any, what: Int) {
        if (what == 100) {
            val intent = obj.getObject("intent") as? Intent ?: return
            unwrapIntent(intent)?.let { obj.setObject("intent", it) }
        } else if (what == 159) {
            val callbacks =
                runCatching { obj.callMethod("getCallbacks") as? List<*> }.getOrNull() ?: return
            callbacks.forEach { item ->
                if (item != null && item.javaClass.name.contains("LaunchActivityItem")) {
                    val intent = item.getObject("mIntent") as? Intent ?: return
                    val original = unwrapIntent(intent) ?: return
                    
                    item.setObject("mIntent", original)

                    if (Build.VERSION.SDK_INT >= 31) {
                        fixActivityClientRecordForApi31(obj, original)
                    }
                }
            }
        }
    }

    private fun fixActivityClientRecordForApi31(transaction: Any, originalIntent: Intent) {
        runCatching {
            val token = transaction.callMethod("getActivityToken") as? IBinder ?: return
            val activityThread =
                "android.app.ActivityThread".toClass.callStaticMethod("currentActivityThread")
            val acr = activityThread?.callMethod("getLaunchingActivity", token) ?: return
            acr.setObject("intent", originalIntent)
        }
    }

    private fun unwrapIntent(intent: Intent): Intent? {
        return runCatching {
            val clone = intent.clone() as Intent
            clone.extras?.classLoader = ClassUtils.hostClassLoader
            if (clone.hasExtra(ACTIVITY_PROXY_INTENT)) {
                clone.getParcelableExtra<Intent>(ACTIVITY_PROXY_INTENT)?.apply {
                    extras?.classLoader = moduleLoader
                }
            } else {
                null
            }
        }.getOrNull()
    }

    fun injectModuleResources(res: Resources?) {
        if (res == null) return
        synchronized(failedResources) { if (failedResources.contains(res)) return }
        if (runCatching { res.getString(R.string.app_name) }.isSuccess) {
            return
        }
        val path = getModulePath()
        if (path == null) {
            LogUtils.e("Parasitics", "injectModuleResources: 模块路径为空，跳过注入")
            return
        }

        if (Build.VERSION.SDK_INT >= 30) {
            val loader = ResourcesLoaderHolderApi30.sResourcesLoader ?: run {
                runCatching {
                    val pfd =
                        ParcelFileDescriptor.open(File(path), ParcelFileDescriptor.MODE_READ_ONLY)
                    val provider = ResourcesProvider.loadFromApk(pfd)
                    ResourcesLoader().apply { addProvider(provider) }
                }.getOrNull()?.also { ResourcesLoaderHolderApi30.sResourcesLoader = it }
            }
            if (loader == null) {
                LogUtils.e("Parasitics", "injectModuleResources: 创建 ResourcesLoader 失败: $path")
                return
            }

            val task = Runnable {
                try {
                    res.addLoaders(loader)
                } catch (e: IllegalArgumentException) {
                    LogUtils.e("Parasitics", "addLoaders 被拒绝: ${e.message}")
                    if (e.message?.contains("Cannot modify resource loaders") == true) injectResourcesBelowApi30(
                        res,
                        path
                    )
                } catch (e: Throwable) {
                    // 宿主 base.apk 资源重载失败时（ApkAssets.nativeLoad 抛 IOException），
                    // ResourcesManager 会把空的 ResourcesImpl 回传，MIUI 的 setImpl 直接 NPE；
                    // 本 Runnable 在主线程执行，异常漏出去就是宿主闪退，这里必须全部兜住。
                    // 同一份 Resources 上重试也只会再失败一次，记下来不再重复触发资源重载
                    synchronized(failedResources) { failedResources.add(res) }
                    LogUtils.e("Parasitics", "addLoaders 失败: ${e}")
                }
            }
            if (Looper.myLooper() == Looper.getMainLooper()) task.run() else mainHandler.post(task)
        } else {
            injectResourcesBelowApi30(res, path)
        }
    }

    /**
     * 模块页面专用：给 Activity 换一份只含 框架 + 模块 资源的 Resources（与宿主彻底隔离）。
     *
     * Android 11+ 给已经在用的 app Resources 追加 ResourcesLoader 会被拒绝
     * （IllegalArgumentException: Cannot modify resource loaders），addAssetPath 兜底也已经失效，
     * 结果是模块页面里所有 R.drawable 都找不到，一渲染就抛 Resources$NotFoundException 闪退。
     * 这里单独构造一份 Resources 换给模块 Activity，只影响模块页面，不动宿主 QQ 自己的资源。
     *
     * 宿主 APK 不再加进这张资源表：宿主和模块都经过资源压缩混淆，文件名都是 res/xx.xml 这种短名，
     * 同表时 Android 16 + NPatch 上按 id 取资源会落到宿主的同名文件，
     * painterResource 解析出非 vector 的内容就抛
     * IllegalArgumentException: Only VectorDrawables and rasterized asset types are supported。
     * 隔离后 id/路径只可能解析到模块自己的资源。
     */
    fun installModuleResources(activity: Activity) {
        val base = activity.resources ?: return
        if (runCatching { base.getString(R.string.app_name) }.isSuccess) return
        val path = getModulePath()
        if (path == null) {
            LogUtils.e("Parasitics", "installModuleResources: 模块路径为空")
            return
        }
        runCatching {
            // 隔离模式：只有 framework + 模块自己
            var newRes = buildIsolatedResources(base, path, hostDirs = emptyList())
            if (newRes == null) {
                // 极端兜底：个别 ROM 上框架/模块资源解析不出 app_name 时，退回旧的三合一资源表
                LogUtils.e("Parasitics", "installModuleResources: 隔离资源失败，回退为 框架+宿主+模块")
                val appInfo = activity.applicationInfo
                newRes = buildIsolatedResources(
                    base,
                    path,
                    hostDirs = listOfNotNull(appInfo.sourceDir, *appInfo.splitSourceDirs.orEmpty())
                )
            }
            if (newRes == null) {
                LogUtils.e("Parasitics", "installModuleResources: 新 Resources 里仍没有模块资源")
                return@runCatching
            }
            val field = android.view.ContextThemeWrapper::class.java
                .getDeclaredField("mResources")
            field.isAccessible = true
            field.set(activity, newRes)
        }.onFailure { e ->
            LogUtils.e("Parasitics", "installModuleResources failed: ${e.message}")
        }
    }

    /** 按给定 APK 顺序构造一份全新 Resources；模块资源缺失时返回 null */
    private fun buildIsolatedResources(
        base: Resources,
        modulePath: String,
        hostDirs: List<String>
    ): Resources? {
        val assets = AssetManager::class.java
            .getDeclaredConstructor()
            .apply { isAccessible = true }
            .newInstance()
        val addAssetPath = AssetManager::class.java
            .getDeclaredMethod("addAssetPath", String::class.java)
            .apply { isAccessible = true }

        // 框架资源：主题、系统属性都依赖它
        addAssetPath.invoke(assets, "/system/framework/framework-res.apk")
        hostDirs.forEach { addAssetPath.invoke(assets, it) }
        // addAssetPath 返回 0 表示添加失败（路径不存在 / 不可读 / 不是合法 APK）
        val moduleCookie = runCatching { addAssetPath.invoke(assets, modulePath) as? Int ?: 0 }
            .getOrDefault(0)

        val res = Resources(assets, base.displayMetrics, base.configuration)
        val ok = runCatching { res.getString(R.string.app_name) }.isSuccess
        if (!ok) {
            // 失败原因定位：路径是否还存在、addAssetPath 是否成功，便于下次排查
            LogUtils.w(
                "Parasitics",
                "buildIsolatedResources 失败: path=$modulePath cookie=$moduleCookie " +
                    "exists=${File(modulePath).exists()} hostDirs=${hostDirs.size}"
            )
        }
        return if (ok) res else null
    }

    /** 模块页面换独立资源，宿主普通页面走原来的注入逻辑 */
    private fun applyModuleResources(activity: Activity) {
        if (isTargetActivity(activity.javaClass.name)) {
            installModuleResources(activity)
        } else {
            injectModuleResources(activity.resources)
        }
    }

    private fun injectResourcesBelowApi30(res: Resources, path: String) {
        runCatching {
            AssetManager::class.java.findMethod {
                name = "addAssetPath"; paramTypes(String::class.java)
            }
                .invoke(res.assets, path)
        }
    }

    private class ProxyInstrumentation(private val mBase: Instrumentation) : Instrumentation() {
        override fun newActivity(cl: ClassLoader, className: String, intent: Intent): Activity {
            if (DynamicActivityRegistry.contains(className)) {
                DynamicActivityRegistry.getActivityClass(className)?.let { return it.newInstance() }
            }
            return try {
                mBase.newActivity(cl, className, intent)
            } catch (e: ClassNotFoundException) {
                Parasitics::class.java.classLoader!!.loadClass(className).newInstance() as Activity
            }
        }

        override fun callActivityOnCreate(activity: Activity, icicle: Bundle?) {
            applyModuleResources(activity)
            if (icicle != null && isTargetActivity(activity.javaClass.name)) icicle.classLoader =
                moduleLoader
            mBase.callActivityOnCreate(activity, icicle)
        }

        override fun callActivityOnCreate(
            activity: Activity,
            icicle: Bundle?,
            persistentState: PersistableBundle?
        ) {
            applyModuleResources(activity)
            if (icicle != null && isTargetActivity(activity.javaClass.name)) icicle.classLoader =
                moduleLoader
            mBase.callActivityOnCreate(activity, icicle, persistentState)
        }
    }
}
