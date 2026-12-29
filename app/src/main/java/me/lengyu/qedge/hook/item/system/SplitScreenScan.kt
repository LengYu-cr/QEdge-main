package me.lengyu.qedge.hook.item.system

import me.lengyu.qedge.common.ModuleScope
import me.lengyu.qedge.hook.annotation.HookItemAnnotation
import me.lengyu.qedge.hook.base.BaseApiHookItem
import me.lengyu.qedge.hook.base.Listener
import me.lengyu.qedge.utils.hook.*
import me.lengyu.qedge.utils.LogUtils
import me.lengyu.qedge.utils.ModuleConfig
import me.lengyu.qedge.utils.ReflectUtils
import me.lengyu.qedge.utils.dexkit.DexKitTask
import me.lengyu.qedge.utils.qq.QQCurrentEnv
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.query.base.BaseFinder
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * @Author 冷雨
 * @Description 分屏允许扫码。
 *
 * 扫描入口（消息列表"+"面板的扫一扫）打开前会先调用一个静态方法判断是否处于分屏：
 * 非分屏返回 true 放行；分屏则弹 Toast 拦截并返回 false。该判定方法的类名/方法名均被混淆
 * （反编译原型为 com.tencent.mobileqq.activity.recent.q#g(QBaseActivity)），因此不硬编码：
 *   1. DexKit 用扫描路由字符串 "/qrscan/scanner" + k 的特征签名定位到发起扫码的类（q）；
 *   2. 反射在该类中取唯一的静态 boolean 单参方法，即分屏判定方法 g；
 *   3. hook 后强制返回 true，使分屏/小窗下也能打开扫一扫。
 *
 * 另外扫一扫 Activity（com.tencent.mobileqq.olympic.activity.QQScanActivity，Manifest 声明类名稳定）
 * 使用的 isInMultiWindow() 继承自父类，分屏下会走到另一套逻辑导致扫不出，因此沿继承链定位到
 * 真正声明该方法的类一并 hook，强制对扫一扫 Activity 返回 false。
 *
 * 仅在主进程、开关开启且宿主初始化完成后安装钩子，开关在回调里每次读取，改动即时生效。
 */
@HookItemAnnotation(value = "分屏允许扫码", category = "item", process = "Main")
object SplitScreenScan : BaseApiHookItem<Listener>(), DexKitTask {

    const val TAG = "SplitScreenScan"

    private const val KEY_SCAN_LAUNCH_METHOD = "scan_launch_method"

    /** 等待宿主初始化完成的超时与轮询间隔 */
    private const val HOST_READY_TIMEOUT_MS = 60_000L
    private const val HOST_READY_POLL_MS = 500L

    /** 目标所在包（QQ 包名稳定，用于缩小 DexKit 检索范围） */
    private const val QQ_PACKAGE = "com.tencent.mobileqq.activity.recent"



    /** 判定方法唯一参数类型：QQ 的 QBaseActivity（类名未被混淆） */
    private const val Q_BASE_ACTIVITY = "com.tencent.mobileqq.app.QBaseActivity"

    /** 扫码路由（QQ 源码中 k() 里的字面量，稳定） */
    private const val SCAN_ROUTE = "/qrscan/scanner"

    /** 扫一扫 Activity（QQ / TIM 的 Manifest 声明类名不同） */
    private val SCAN_ACTIVITIES = listOf(
        "com.tencent.mobileqq.olympic.activity.QQScanActivity",
        "com.tencent.mobileqq.qrscan.activity.ScannerActivity"
    )

    private fun isEnabled() = ModuleConfig.getBoolean("split_screen_scan", false)

    override fun getQueryMap(): Map<String, BaseFinder> = mapOf(
        KEY_SCAN_LAUNCH_METHOD to FindMethod().apply {
            searchPackages(QQ_PACKAGE)
            matcher {
                // k(QBaseActivity, long, long, int) 中调起了扫一扫路由
                usingStrings(SCAN_ROUTE)
                returnType("void")
                paramTypes(Q_BASE_ACTIVITY, "long", "long", "int")
            }
        }
    )

    @Volatile
    private var installStarted = false

    /**
     * 不在启动早期直接安装：
     * 扫码入口类（activity.recent.r）的 <clinit> 会读取主题（依赖 QMMKV），启动早期 QMMKV 尚未初始化，
     * 此时挂钩会提前触发该类初始化并因 mmkvHandler 为 null 抛 NPE，变成 ExceptionInInitializerError，
     * 该类在本进程内被标记为 Erroneous 永久不可用，进而导致 QQ 卡启动页/扫一扫报错。
     * 因此：仅主进程加载、开关关闭不安装、等宿主（QQAppInterface/QMMKV）就绪后再安装。
     */
    override fun loadHook() {
        if (!isEnabled()) return
        installWhenHostReady()
    }

    /** 开关开启时由设置页调用，确保钩子已安装（幂等；宿主未就绪时会等就绪后再装） */
    @JvmStatic
    fun ensureHookInstalled() {
        if (!isEnabled()) return
        installWhenHostReady()
    }

    private fun installWhenHostReady() {
        if (!isInTargetProcess()) return
        synchronized(this) {
            if (installStarted) return
            installStarted = true
        }
        ModuleScope.launchIO(TAG) {
            if (!awaitHostReady()) {
                LogUtils.e(TAG, "host not ready, skip hook install")
                synchronized(this@SplitScreenScan) { installStarted = false }
                return@launchIO
            }
            if (!isEnabled()) {
                synchronized(this@SplitScreenScan) { installStarted = false }
                return@launchIO
            }
            try {
                hookScanLaunchCheck()
                hookScanActivityMultiWindow()
            } catch (t: Throwable) {
                LogUtils.e(TAG, t)
                synchronized(this@SplitScreenScan) { installStarted = false }
            }
        }
    }

    /**
     * 等宿主初始化完成：QQAppInterface 已创建，且主题读取（QMMKV）不再因 mmkvHandler 为 null 抛 NPE。
     * 宿主中不存在探针方法时直接放行，避免版本差异导致功能失效。
     */
    private fun awaitHostReady(): Boolean {
        val deadline = System.currentTimeMillis() + HOST_READY_TIMEOUT_MS
        while (System.currentTimeMillis() < deadline) {
            if (!isEnabled()) return false
            if (QQCurrentEnv.getQQAppInterface() != null && isThemeReadable()) return true
            try {
                Thread.sleep(HOST_READY_POLL_MS)
            } catch (_: InterruptedException) {
                return false
            }
        }
        return false
    }

    /** 探针：主题偏好依赖 QMMKV，mmkvHandler 未注入时读取会 NPE，此时说明宿主尚未就绪 */
    private fun isThemeReadable(): Boolean {
        return try {
            val themeClass = ReflectUtils.findClassIfExists("com.tencent.mobileqq.utils.QQTheme") ?: return true
            val method = themeClass.declaredMethods.firstOrNull {
                it.name == "isNowThemeIsSuperTheme" && it.parameterCount == 0 && Modifier.isStatic(it.modifiers)
            } ?: return true
            method.isAccessible = true
            method.invoke(null)
            true
        } catch (e: InvocationTargetException) {
            e.cause !is NullPointerException
        } catch (_: Throwable) {
            true
        }
    }

    /** 发起扫码前的分屏判定方法（q#g）→ 强制返回 true */
    private fun hookScanLaunchCheck() {
        val launchMethod: Method = try {
            requireMethod(KEY_SCAN_LAUNCH_METHOD)
        } catch (e: Throwable) {
            LogUtils.e(TAG, "DexKit resolve error: ${e.message}")
            return
        }

        val checkMethod = findSplitScreenCheckMethod(launchMethod.declaringClass) ?: return

        checkMethod.hookBefore { param ->
            if (!isEnabled()) return@hookBefore
            param.setResult(true)
        }
    }

    /** 扫一扫 Activity 继承来的 isInMultiWindow() → 对扫一扫 Activity 强制返回 false */
    private fun hookScanActivityMultiWindow() {
        val classLoader = ReflectUtils.hostClassLoader ?: javaClass.classLoader
        var hooked = false
        for (className in SCAN_ACTIVITIES) {
            val scanActivity = try {
                classLoader.loadClass(className)
            } catch (_: Throwable) {
                continue
            }
            // 该方法继承自父类，需沿继承链向上找到真正声明它的类
            val method = findMethodUpwards(scanActivity, "isInMultiWindow", 0) ?: continue
            method.isAccessible = true
            method.hookBefore { param ->
                if (!isEnabled()) return@hookBefore
                // 声明类可能是公共父类，必须限定只对扫一扫 Activity 生效
                val self = param.thisObject
                if (self == null || !scanActivity.isInstance(self)) return@hookBefore
                param.setResult(false)
            }
            hooked = true
        }
        if (!hooked) LogUtils.e(TAG, "no scan activity isInMultiWindow() found")
    }

    /** 沿继承链向上查找声明指定签名方法的类（含本类，最先命中即声明类） */
    private fun findMethodUpwards(clazz: Class<*>, name: String, paramCount: Int): Method? {
        var current: Class<*>? = clazz
        while (current != null) {
            current.declaredMethods.firstOrNull {
                it.name == name && it.parameterCount == paramCount
            }?.let { return it }
            current = current.superclass
        }
        return null
    }

    /**
     * 在发起扫码的类中反射取唯一的「静态 + boolean + 单参(QBaseActivity)」方法（即 g）。
     * 出现 0 个或多个候选时放弃，避免误伤同类其它方法。
     */
    private fun findSplitScreenCheckMethod(clazz: Class<*>): Method? {
        val candidates = clazz.declaredMethods.filter { m ->
            Modifier.isStatic(m.modifiers) &&
                !m.isSynthetic &&
                m.returnType == Boolean::class.javaPrimitiveType &&
                m.parameterCount == 1 &&
                m.parameterTypes[0].name == Q_BASE_ACTIVITY
        }
        if (candidates.size != 1) {
            LogUtils.e(TAG, "expect 1 candidate in ${clazz.name}, but got ${candidates.size}")
            return null
        }
        candidates[0].isAccessible = true
        return candidates[0]
    }
}
