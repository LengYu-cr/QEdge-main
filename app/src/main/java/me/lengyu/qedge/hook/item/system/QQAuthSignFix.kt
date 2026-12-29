package me.lengyu.qedge.hook.item.system

import android.os.Bundle
import me.lengyu.qedge.common.ModuleScope
import me.lengyu.qedge.hook.annotation.HookItemAnnotation
import me.lengyu.qedge.hook.base.BaseApiHookItem
import me.lengyu.qedge.hook.base.Listener
import me.lengyu.qedge.utils.HostInfo
import me.lengyu.qedge.utils.LogUtils
import me.lengyu.qedge.utils.ModuleConfig
import me.lengyu.qedge.utils.dexkit.DexKitTask
import me.lengyu.qedge.utils.hook.hookAfter
import me.lengyu.qedge.utils.hook.hookBefore
import me.lengyu.qedge.utils.qq.HostReady
import org.luckypray.dexkit.query.enums.StringMatchType
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.query.base.BaseFinder
import java.security.MessageDigest

/**
 * 重签名 App 拉起 QQ 登录授权报 100044（应用签名不一致）的修复。
 *
 * QQ 侧不自己算签名：授权请求的 sign/time/passData 全部取自第三方 App 传入的 Bundle，
 * Bundle 缺 sign 时才由 OpenSdkVirtualUtil.g(pkg) 兜底现算。
 * App 被重签名后这些值都基于新签名计算，与 QQ 后台登记的官方签名不符 → 100044。
 *
 * 实际发包点（抓包 field70 硬编码吻合实锤）：NewAuthDataSourceImpl.i(Bundle,...)——
 * sign/time 从该 Bundle 读、passData=b.c(Bundle) 拼装、pkg 缺 sign 时 g() 兜底，
 * 最后 cmd=ConnAuthSvr.sdk_auth_api 发出。第三方 SDK 递参数进 QQ 后走的就是这条组装线，
 * 拦截 i() 即拦截所有经 QQ 发出的授权请求（授权时才执行，日常零开销）。
 *
 * 签名来源为「包名 → 正版签名MD5」映射（模块设置中配置，每行「包名=md5」），
 * 模块预设酷我音乐一条，其余由用户自行添加（签名 MD5 可用 MT 管理器查看正版 APK 获取）。
 * 拦截到映射内的包名时自动填入对应签名：
 *   1. 发包点 i() 前把首参 Bundle 的 sign/time/packagesign 重算覆盖（passData 同源）；
 *   2. 拦截 b.c(Bundle) 返回值，把 passData 里的 packagesign=xxx 替换为映射值；
 *   3. 兜底替换 OpenSdkVirtualUtil.g() 的返回数组 [packagesign, sign, time]。
 *
 * sign = MD5Upper(包名 + "_" + 签名MD5(小写) + "_" + 秒级时间戳)，必须随 time 一起重算。
 * 全链路有日志（logcat 过滤 [QEdge]，或看模块数据目录 log/日期.log）：
 *   loadHook → hooked <点位> → <source>: patched/skip 原因。
 * 授权组装跑在 QQ 的 :openSdk 子进程（SSOSdkAuthApiPresenter/PermissionAuthSubmitter 日志实锤），
 * 故本项必须在全部进程加载；子进程内不等 HostReady（授权在进程启动后很快发出，15秒窗口会错过）。
 */
@HookItemAnnotation(
    value = "解除登录显示非官方应用",
    category = "item",
    process = "All",
    desc = "重签名App拉起QQ授权报100044时按包名映射填入正版签名MD5，预设酷我音乐，可在设置中自行添加"
)
object QQAuthSignFix : BaseApiHookItem<Listener>(), DexKitTask {

    const val TAG = "QQAuthSignFix"

    /** 模块设置「授权签名映射」配置 key：每行一条「包名=正版签名MD5」 */
    const val CONFIG_KEY = "auth_sign_pkg_map"

    /** 功能总开关（设置卡片上的 Switch），关闭后拦截到也不再改签名 */
    const val CONFIG_KEY_ENABLED = "auth_sign_enabled"

    /** 预设映射：仅酷我音乐官方签名，用户可在设置里自行增删 */
    const val DEFAULT_MAP = "cn.kuwo.player=bf9ff4ffb4c558a34ee3fd52c223ebf5"

    private const val KEY_DATA_SOURCE = "data_source"
    private const val KEY_PASS_DATA = "pass_data"
    private const val KEY_VIRTUAL_SIGN = "virtual_sign"

    /**
     * 定位原则：类只用未混淆的语义名或稳定包前缀，方法绝不写混淆名——
     * 混淆名（b/c/g/i/r 这类）跨 QQ 版本必变，全部改用
     * 「完整签名 + 方法体内固定的业务字符串」定位（特征串已在9.5.0验证类内唯一）
     */
    private const val DATA_SOURCE = "com.tencent.open.agent.auth.model.NewAuthDataSourceImpl"
    private const val PASS_DATA_PKG = "com.tencent.open.agent.util"
    private const val VIRTUAL_UTIL = "com.tencent.open.virtual.OpenSdkVirtualUtil"

    private val PACKAGESIGN_REGEX = Regex("packagesign=[0-9a-fA-F]{32}", RegexOption.IGNORE_CASE)
    private const val HEX_UPPER = "0123456789ABCDEF"

    /**
     * 归一化用户粘贴的签名：MT 管理器复制的是冒号分隔大写（CB:D2:7C:...），
     * 统一转小写 → 去冒号 → 校验 32 位 hex；不合法返回 null。
     */
    fun normalizeSignMd5(raw: String): String? {
        var s = raw.trim().lowercase()
        if (s.contains(':')) s = s.replace(":", "")
        return if (s.length == 32 && s.all { it in '0'..'9' || it in 'a'..'f' }) s else null
    }

    override fun getQueryMap(): Map<String, BaseFinder> = mapOf(
        // NewAuthDataSourceImpl 发包组装点（抓包 field70 硬编码吻合）。
        // 不写参数签名：其中 com.tencent.open.model.a / appcommon.d 的 a、d 是混淆名，
        // 跨版本会变；仅用语义类名 + 方法内固定业务串 support_110537 定位（类内唯一）
        KEY_DATA_SOURCE to FindMethod().apply {
            matcher {
                declaredClass(DATA_SOURCE, StringMatchType.Equals)
                returnType("void", StringMatchType.Equals)
                usingStrings(listOf("support_110537=1&login_type=0"), StringMatchType.Contains)
            }
        },
        // passData 拼装（含 packagesign=xxx）：方法名 c、类名 b 都是混淆名不写死——
        // 稳定包前缀 + (Bundle)->String 签名 + 方法内固定串 sdkp 定位（包内唯一）
        KEY_PASS_DATA to FindMethod().apply {
            matcher {
                declaredClass(PASS_DATA_PKG, StringMatchType.Contains)
                paramTypes("android.os.Bundle")
                returnType("java.lang.String", StringMatchType.Equals)
                usingStrings(listOf("sdkp"), StringMatchType.Contains)
            }
        },
        // Bundle 缺 sign 时的兜底签名计算，返回 [packagesign小写, sign大写, time]；
        // 方法名 g 是混淆名不写死，用类内固定日志串 OpenSdkVirtualUtil + 单String参数定位（唯一）
        KEY_VIRTUAL_SIGN to FindMethod().apply {
            matcher {
                declaredClass(VIRTUAL_UTIL, StringMatchType.Equals)
                paramTypes("java.lang.String")
                usingStrings(listOf("OpenSdkVirtualUtil"), StringMatchType.Contains)
            }
        }
    )

    override fun loadHook() {
        ModuleScope.launchIO(TAG) {
            if (HostReady.isMainProcess()) {
                // 主进程：等宿主就绪（授权流程必然发生在登录就绪之后，延后安装不影响功能）
                if (!HostReady.awaitReadyRetry(TAG, HostReady.DEFAULT_TIMEOUT_MS)) {
                    LogUtils.e(TAG, "interrupted, skip hook install")
                    return@launchIO
                }
            }
            hookDataSourceBundle()
            hookPassData()
            hookVirtualSign()
        }
    }

    /** 实际发包点：sign/time/passData 全部源自首参 Bundle，请求发出前在此一并覆盖 */
    private fun hookDataSourceBundle() {
        runCatching {
            requireMethod(KEY_DATA_SOURCE).hookBefore(this) { param ->
                patchBundle(param.args.getOrNull(0) as? Bundle, "doAuthorize(i)")
            }
        }.onFailure { LogUtils.e(TAG, "resolve data_source failed: $it") }
    }

    private fun hookPassData() {
        runCatching {
            requireMethod(KEY_PASS_DATA).hookAfter(this) { param ->
                val bundle = param.args.getOrNull(0) as? Bundle
                if (bundle == null) {
                    LogUtils.e(TAG, "passData: bundle arg missing")
                    return@hookAfter
                }
                val target = resolveTarget(bundle)
                if (target == null) {
                    LogUtils.e(TAG, "passData skip: ${describeMiss(bundle)}")
                    return@hookAfter
                }
                val (pkg, md5) = target
                val data = param.result as? String
                if (data == null) {
                    LogUtils.e(TAG, "passData: result not String")
                    return@hookAfter
                }
                val patched = PACKAGESIGN_REGEX.replace(data, "packagesign=$md5")
                if (patched != data) {
                    param.result = patched
                }
            }
        }.onFailure { LogUtils.e(TAG, "resolve pass_data failed: $it") }
    }

    private fun hookVirtualSign() {
        runCatching {
            requireMethod(KEY_VIRTUAL_SIGN).hookAfter(this) { param ->
                val pkg = param.args.getOrNull(0) as? String
                if (pkg == null) {
                    return@hookAfter
                }
                val md5 = loadSignMap()[pkg]
                if (md5 == null) {
                    LogUtils.e(TAG, "virtualSign skip: pkg=$pkg not in map")
                    return@hookAfter
                }
                val time = (System.currentTimeMillis() / 1000).toString()
                param.result = arrayOf(md5, md5Upper("${pkg}_${md5}_$time"), time)
            }
        }.onFailure { LogUtils.e(TAG, "resolve virtual_sign failed: $it") }
    }

    /** 用映射签名重算并覆盖 Bundle 的 sign/time；命中与否都留日志，便于定位断点 */
    private fun patchBundle(bundle: Bundle?, source: String) {
        if (bundle == null) {
            LogUtils.e(TAG, "$source: bundle null")
            return
        }
        val target = resolveTarget(bundle)
        if (target == null) {
            LogUtils.e(TAG, "$source skip: ${describeMiss(bundle)}")
            return
        }
        val (pkg, md5) = target
        val time = System.currentTimeMillis() / 1000
        bundle.putString("sign", md5Upper("${pkg}_${md5}_$time"))
        bundle.putString("time", time.toString())
        // 新链路 h.A0 直接读 Bundle 的 packagesign 交给 PermissionAuthSubmitter，必须一并覆盖
        bundle.putString("packagesign", md5)
    }

    /** 未命中映射时的诊断描述 */
    private fun describeMiss(bundle: Bundle): String {
        val pkg = bundle.getString("packagename")
        return "packagename=$pkg not in map(size=${loadSignMap().size})"
    }

    /** 现读配置解析「包名→签名MD5」映射，配置改动即时生效；非法行跳过并记录 */
    private fun loadSignMap(): Map<String, String> {
        val raw = ModuleConfig.getString(CONFIG_KEY, DEFAULT_MAP)
        val map = HashMap<String, String>()
        for (line in raw.lines()) {
            val entry = line.trim()
            if (entry.isEmpty() || entry.startsWith("#")) continue
            val sep = entry.indexOf('=')
            val pkg = if (sep > 0) entry.substring(0, sep).trim() else ""
            val md5 = if (sep > 0) normalizeSignMd5(entry.substring(sep + 1)) else null
            if (pkg.isEmpty() || md5 == null) {
                LogUtils.e(TAG, "invalid map line, skipped: $entry")
                continue
            }
            map[pkg] = md5
        }
        return map
    }

    /** 定位请求对应的「包名→签名MD5」；packagename key 缺失时按值兜底扫描映射表 */
    private fun resolveTarget(bundle: Bundle): Pair<String, String>? {
        if (!ModuleConfig.getBoolean(CONFIG_KEY_ENABLED, true)) return null
        val map = loadSignMap()
        if (map.isEmpty()) return null
        if (bundle.containsKey("packagename")) {
            val pkg = bundle.getString("packagename") ?: return null
            return map[pkg]?.let { pkg to it }
        }
        for (key in bundle.keySet()) {
            val pkg = bundle.getString(key) ?: continue
            map[pkg]?.let { return pkg to it }
        }
        return null
    }

    private fun md5Upper(input: String): String {
        val digest = MessageDigest.getInstance("MD5").digest(input.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(digest.size * 2)
        for (b in digest) {
            val v = b.toInt() and 0xFF
            sb.append(HEX_UPPER[v ushr 4]).append(HEX_UPPER[v and 0xF])
        }
        return sb.toString()
    }
}
