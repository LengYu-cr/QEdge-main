package me.lengyu.qedge.utils

/**
 * @Author 冷雨
 * @Description 模块配置工具类
 *
 * 开关(boolean)与数据(string/int/long)分文件存储，避免单文件损坏时互相影响：
 *  - config.dat   开关配置
 *  - userdata.dat 数据配置
 */
object ModuleConfig {
    private const val SWITCH_CONFIG = "config"
    private const val DATA_CONFIG = "userdata"

    /**
     * 延迟初始化后固定复用，避免每次读配置都拼一次路径字符串。
     * 历史垃圾数据的清扫已移到启动阶段的后台预热任务（MainHook.ConfigWarmup），
     * 这里只做字符串拼接，避免首次读配置的线程上（可能是主线程）读盘解析。
     */
    private val configDir: String by lazy {
        "${HostInfo.getModuleDataPath()}data/"
    }

    /** 由启动阶段后台线程调用：清扫一次历史垃圾数据（可重复调用，幂等） */
    @JvmStatic
    fun pruneStaleConfig() {
        runCatching { pruneStale(configDir) }
    }

    /** 每日幂等标记：<前缀>done_yyyyMMdd 只在当天有效，过期的都是垃圾数据 */
    private val dailyDoneRegex = Regex(".*_done_(\\d{8})$")

    /** 已下线功能遗留的配置键，首次访问时顺手清掉 */
    private val legacyKeys = setOf("skip_ad_counter", "exp_no_glass", "exp_no_ref")

    /**
     * 清扫 config.dat：
     *  - 删除非今天的 <前缀>done_yyyyMMdd 标记（每天签到都会新增一条，不清理会无限堆积）
     *  - 删除已下线功能的残留键
     */
    private fun pruneStale(dir: String) {
        val today = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US)
            .format(java.util.Date())
        JsonConfigUtils.getConfigMap(dir, SWITCH_CONFIG).keys.forEach { key ->
            val expiredDone = dailyDoneRegex.matchEntire(key)
                ?.groupValues?.get(1)?.let { it != today } == true
            if (expiredDone || key in legacyKeys) {
                JsonConfigUtils.remove(dir, SWITCH_CONFIG, key)
            }
        }
    }

    // ---- 开关配置 ----

    @JvmStatic
    fun putBoolean(key: String, value: Boolean) {
        JsonConfigUtils.putBoolean(configDir, SWITCH_CONFIG, key, value)
    }

    @JvmStatic
    fun getBoolean(key: String, defaultValue: Boolean): Boolean {
        return JsonConfigUtils.getBoolean(configDir, SWITCH_CONFIG, key, defaultValue)
    }

    // ---- 数据配置 ----

    @JvmStatic
    fun putString(key: String, value: String) {
        JsonConfigUtils.putString(configDir, DATA_CONFIG, key, value)
    }

    @JvmStatic
    fun putInt(key: String, value: Int) {
        JsonConfigUtils.putInt(configDir, DATA_CONFIG, key, value)
    }

    @JvmStatic
    fun putLong(key: String, value: Long) {
        JsonConfigUtils.putLong(configDir, DATA_CONFIG, key, value)
    }

    @JvmStatic
    fun getString(key: String, defaultValue: String): String {
        return JsonConfigUtils.getString(configDir, DATA_CONFIG, key, defaultValue)
    }

    @JvmStatic
    fun getInt(key: String, defaultValue: Int): Int {
        return JsonConfigUtils.getInt(configDir, DATA_CONFIG, key, defaultValue)
    }

    @JvmStatic
    fun getLong(key: String, defaultValue: Long): Long {
        return JsonConfigUtils.getLong(configDir, DATA_CONFIG, key, defaultValue)
    }

    // ---- 通用：两个文件一起处理，保证语义正确 ----

    @JvmStatic
    fun contains(key: String): Boolean {
        return JsonConfigUtils.contains(configDir, SWITCH_CONFIG, key) ||
                JsonConfigUtils.contains(configDir, DATA_CONFIG, key)
    }

    @JvmStatic
    fun remove(key: String) {
        JsonConfigUtils.remove(configDir, SWITCH_CONFIG, key)
        JsonConfigUtils.remove(configDir, DATA_CONFIG, key)
    }
}