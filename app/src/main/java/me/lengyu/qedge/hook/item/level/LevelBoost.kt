package me.lengyu.qedge.hook.item.level

import me.lengyu.qedge.hook.annotation.HookCategory
import me.lengyu.qedge.hook.annotation.HookItemAnnotation
import me.lengyu.qedge.hook.base.BaseApiHookItem
import me.lengyu.qedge.hook.item.qzone.QZoneLikeTool
import me.lengyu.qedge.utils.HostInfo
import me.lengyu.qedge.utils.HttpUtils
import me.lengyu.qedge.utils.JsonConfigUtils
import me.lengyu.qedge.utils.LogUtils
import me.lengyu.qedge.utils.ModuleConfig
import me.lengyu.qedge.utils.ReflectUtils
import me.lengyu.qedge.utils.Toasts
import me.lengyu.qedge.utils.qq.QQCurrentEnv
import me.lengyu.qedge.utils.proto.PacketHelper
import me.lengyu.qedge.utils.proto.packetListener
import me.lengyu.qedge.utils.qq.CookieTool
import me.lengyu.qedge.utils.qq.ExtraTool
import me.lengyu.qedge.utils.qq.FriendTool
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.Timer
import java.util.TimerTask
import java.util.concurrent.atomic.AtomicBoolean
import java.util.regex.Pattern
/**
 * @Author 冷雨
 * @Description QZone 定时任务 + 等级加速类每日签到
 * 【等级加速·凌晨 00:00 触发】
 *  ① 空间等级签到（qzoneClockIn）
 *  ② QQ 日签打卡（dailySign，ti.qq.com）
 *  ③ 大会员签到（bigVipClockIn，QQ大会员中心）
 * 【定时说说·用户自定义 HH:mm 触发】
 *  ④ 用户自定义时间发一条说说（publishMood）
 *
 * 三重去重保证只执行一次：
 *  ① 仅主进程启动 Timer（HostInfo.processName == HostInfo.packageName）
 *  ② SP 跨进程幂等标记（key 按今天日期命名，boolean）
 *  ③ 标记改为"发布成功后才写"
 */
@HookItemAnnotation(value = "QZone 定时任务", category = "item")
object LevelBoost : BaseApiHookItem<LevelBoost.Listener>() {

    const val TAG = "LevelBoost"

    /** 空间等级签到开关 */
    const val SP_CHECKIN_ENABLED = "qzone_daily_checkin_enabled"
    /** QQ 日签打卡开关（等级加速） */
    const val SP_DAILY_SIGN_ENABLED = "qq_daily_sign_enabled"
    /** 大会员签到开关（等级加速） */
    const val SP_BIGVIP_CHECKIN_ENABLED = "qq_bigvip_checkin_enabled"
    /** QQ 福利签到开关（等级加速） */
    const val SP_WELFARE_CHECKIN_ENABLED = "qq_welfare_checkin_enabled"
    /** 每日登录经典农场开关（等级加速） */
    const val SP_FARM_LOGIN_ENABLED = "qq_farm_login_enabled"
    /** 定时说说开关 */
    const val SP_MOOD_ENABLED = "qzone_schedule_mood_enabled"
    /** 定时说说发送时间 HH:mm SP key，默认 08:30 */
    const val SP_MOOD_TIME = "qzone_schedule_mood_time"
    /** 定时说说内容 SP key */
    const val SP_MOOD_TEXT = "qzone_schedule_mood_text"
    /** 等级加速·加好友开关 */
    const val SP_LEVEL_BOOST_ENABLED = "level_boost_enabled"
    /** 等级加速·空间浏览开关 */
    const val SP_SPACE_BROWSE_ENABLED = "space_browse_enabled"
    /** 空间签到发布成功后删除说说开关（默认关闭） */
    const val SP_CHECKIN_DELETE_AFTER = "qzone_checkin_delete_after"
    /** 空间签到配图直链，空则用默认图片 */
    const val SP_CHECKIN_IMAGE = "qzone_checkin_image"
    /** 定时说说发布成功后删除开关（默认关闭） */
    const val SP_MOOD_DELETE_AFTER = "qzone_mood_delete_after"
    /** 发布后删除说说的延迟（毫秒） */
    private const val DELETE_DELAY_MS = 5000L
    /** 所有等级加速类签到默认触发时间：凌晨 00:00 */
    const val CHECKIN_TRIGGER_TIME = "00:00"

    /** SP 幂等 key 前缀：某一天空间签到已完成 */
    private const val SP_PREFIX_CHECKIN_DONE = "qzone_schedule_checkin_done_"
    /** SP 幂等 key 前缀：某一天日签打卡已完成 */
    private const val SP_PREFIX_DAILY_SIGN_DONE = "qq_daily_sign_done_"
    /** SP 幂等 key 前缀：某一天大会员签到已完成 */
    private const val SP_PREFIX_BIGVIP_DONE = "qq_bigvip_checkin_done_"
    /** SP 幂等 key 前缀：某一天 QQ 福利签到已完成 */
    private const val SP_PREFIX_WELFARE_DONE = "qq_welfare_checkin_done_"
    /** SP 幂等 key 前缀：某一天定时说说已发 */
    private const val SP_PREFIX_MOOD_DONE = "qzone_schedule_mood_done_"
    /** SP 幂等 key 前缀：某一天等级加速加好友已完成 */
    private const val SP_PREFIX_LEVEL_BOOST_DONE = "level_boost_done_"
    /** SP 幂等 key 前缀：某一天空间浏览已完成 */
    private const val SP_PREFIX_SPACE_BROWSE_DONE = "space_browse_done_"
    /** SP 记录上次等级加速开关状态，用于检测关→开变化 */
    private const val SP_LEVEL_BOOST_LAST_SWITCH = "level_boost_last_switch"
    /** SP 记录上次空间浏览开关状态，用于检测关→开变化 */
    private const val SP_SPACE_BROWSE_LAST_SWITCH = "space_browse_last_switch"
    /** SP 记录上次空间签到开关状态，用于检测关→开变化 */
    private const val SP_CHECKIN_LAST_SWITCH = "qzone_checkin_last_switch"
    /** SP 记录上次日签打卡开关状态，用于检测关→开变化 */
    private const val SP_DAILY_SIGN_LAST_SWITCH = "qq_daily_sign_last_switch"
    /** SP 记录上次大会员签到开关状态，用于检测关→开变化 */
    private const val SP_BIGVIP_LAST_SWITCH = "qq_bigvip_last_switch"
    /** SP 记录上次 QQ 福利签到开关状态，用于检测关→开变化 */
    private const val SP_WELFARE_LAST_SWITCH = "qq_welfare_last_switch"
    /** SP 记录上次每日登录经典农场开关状态，用于检测关→开变化 */
    private const val SP_FARM_LAST_SWITCH = "qq_farm_last_switch"
    /** SP 幂等 key 前缀：某一天经典农场登录已完成（v2：旧的错误状态不再生效） */
    private const val SP_PREFIX_FARM_DONE = "qq_farm_login_v2_done_"
    /** SP key 前缀：某一天某个等级加速任务已完成（界面显示用，按任务 id 记录） */
    private const val SP_PREFIX_TASK_DONE = "qq_level_task_done_"

    /** 等级加速任务 id（0x9172 回包 4.5.1.11） */
    const val TASK_ID_QZONE_CHECKIN = 7
    const val TASK_ID_DAILY_SIGN = 9
    const val TASK_ID_BIG_VIP = 1001
    const val TASK_ID_WELFARE = 1002
    const val TASK_ID_FARM_LOGIN = 11
    const val TASK_ID_ADD_FRIEND = 6
    const val TASK_ID_SPACE_BROWSE = 51

    /** 等级加速目标机器人 QQ 列表 */
    private val BOT_UINS = arrayOf(
        "66600000", "2854213893", "2854205672", "2854196306",
        "3889697341", "3889699650", "3889233115", "3889239358",
        "3889006667", "3889005595", "3889047008", "4014803937",
        "4015811614", "4018195174", "3889559736", "3889045760"
    )

    interface Listener : me.lengyu.qedge.hook.base.Listener {
        fun onScheduleMoodResult(result: Boolean, text: String, trigger: String)
        fun onScheduleCheckinResult(result: Boolean)
        fun onDailySignResult(result: Boolean, msg: String)
        fun onBigVipCheckinResult(result: Boolean)
    }

    private val started = AtomicBoolean(false)
    private var timer: Timer? = null

    /** 单条 HH:mm 格式校验正则（00-23 小时，00-59 分） */
    val HH_MM_REGEX = "^([01]\\d|2[0-3]):([0-5]\\d)$".toRegex()

    fun isCheckinEnabled(): Boolean = ModuleConfig.getBoolean(SP_CHECKIN_ENABLED, false)
    fun isDailySignEnabled(): Boolean = ModuleConfig.getBoolean(SP_DAILY_SIGN_ENABLED, false)
    fun isBigVipCheckinEnabled(): Boolean = ModuleConfig.getBoolean(SP_BIGVIP_CHECKIN_ENABLED, false)
    fun isWelfareCheckinEnabled(): Boolean = ModuleConfig.getBoolean(SP_WELFARE_CHECKIN_ENABLED, false)
    fun isFarmLoginEnabled(): Boolean = ModuleConfig.getBoolean(SP_FARM_LOGIN_ENABLED, false)
    fun isLevelBoostEnabled(): Boolean = ModuleConfig.getBoolean(SP_LEVEL_BOOST_ENABLED, false)
    fun isSpaceBrowseEnabled(): Boolean = ModuleConfig.getBoolean(SP_SPACE_BROWSE_ENABLED, false)
    fun isMoodEnabled(): Boolean = ModuleConfig.getBoolean(SP_MOOD_ENABLED, false)
    fun isCheckinDeleteAfter(): Boolean = ModuleConfig.getBoolean(SP_CHECKIN_DELETE_AFTER, false)
    fun isMoodDeleteAfter(): Boolean = ModuleConfig.getBoolean(SP_MOOD_DELETE_AFTER, false)
    fun getMoodTime(): String = ModuleConfig.getString(SP_MOOD_TIME, "08:30").trim()
        .takeIf { HH_MM_REGEX.matches(it) } ?: "08:30"
    fun getMoodText(): String = ModuleConfig.getString(SP_MOOD_TEXT, "").trim()
        .ifEmpty { "今天也要加油哦~" }
    /** 空间签到配图直链，空字符串表示使用内置默认图片 */
    fun getCheckinImage(): String = ModuleConfig.getString(SP_CHECKIN_IMAGE, "").trim()

    /** SP 跨进程幂等：今天是否已做完某个任务 */
    private fun isDoneToday(prefix: String, today: String): Boolean =
        ModuleConfig.getBoolean("$prefix$today", false)

    /** SP 跨进程幂等：标记今天的任务已完成 */
    private fun markDoneToday(prefix: String, today: String) {
        runCatching {
            ModuleConfig.putBoolean("$prefix$today", true)
            // 同步给首页卡片：模块自己跑完的任务直接标成已完成
            val taskId = when (prefix) {
                SP_PREFIX_CHECKIN_DONE -> TASK_ID_QZONE_CHECKIN
                SP_PREFIX_DAILY_SIGN_DONE -> TASK_ID_DAILY_SIGN
                SP_PREFIX_FARM_DONE -> TASK_ID_FARM_LOGIN
                SP_PREFIX_LEVEL_BOOST_DONE -> TASK_ID_ADD_FRIEND
                SP_PREFIX_SPACE_BROWSE_DONE -> TASK_ID_SPACE_BROWSE
                SP_PREFIX_BIGVIP_DONE -> TASK_ID_BIG_VIP
                SP_PREFIX_WELFARE_DONE -> TASK_ID_WELFARE
                else -> 0
            }
            if (taskId > 0) {
                ModuleConfig.putBoolean("$SP_PREFIX_TASK_DONE${taskId}_$today", true)
            }
            val y = today.toIntOrNull() ?: return
            for (i in -7..-4) {
                val oldKey = "$prefix${y + i}"
                if (ModuleConfig.contains(oldKey)) {
                    ModuleConfig.remove(oldKey)
                }
            }
        }
    }

    private fun isMainProcess(): Boolean {
        return runCatching {
            val pn = HostInfo.packageName.trim().orEmpty()
            val proc = HostInfo.processName.trim().orEmpty()
            pn.isNotEmpty() && proc.isNotEmpty() && proc == pn
        }.getOrDefault(false)
    }

    override fun loadHook() {
        if (!isMainProcess()) return
        if (!started.compareAndSet(false, true)) return
        val t = Timer("QZone_Schedule", true)
        timer = t
        val delayMs = 5000L
        val periodMs = 60L * 1000L
        t.schedule(object : TimerTask() {
            override fun run() = tick()
        }, delayMs, periodMs)
        // 启动时补执行：等级加速若开启且今日未执行（覆盖0点手机不在线场景）
        Thread {
            runCatching {
                val today = SimpleDateFormat("yyyyMMdd", Locale.getDefault()).format(Date())
                // 加好友
                val on = isLevelBoostEnabled()
                ModuleConfig.putBoolean(SP_LEVEL_BOOST_LAST_SWITCH, on)
                if (on && !isDoneToday(SP_PREFIX_LEVEL_BOOST_DONE, today)) {
                    runLevelBoost(today)
                }
                // 空间浏览
                val sbOn = isSpaceBrowseEnabled()
                ModuleConfig.putBoolean(SP_SPACE_BROWSE_LAST_SWITCH, sbOn)
                if (sbOn && !isDoneToday(SP_PREFIX_SPACE_BROWSE_DONE, today)) {
                    runSpaceBrowse(today)
                }
                // 空间签到
                val ckOn = isCheckinEnabled()
                ModuleConfig.putBoolean(SP_CHECKIN_LAST_SWITCH, ckOn)
                if (ckOn && !isDoneToday(SP_PREFIX_CHECKIN_DONE, today)) {
                    runCheckin(today)
                }
                // 日签打卡
                val dsOn = isDailySignEnabled()
                ModuleConfig.putBoolean(SP_DAILY_SIGN_LAST_SWITCH, dsOn)
                if (dsOn && !isDoneToday(SP_PREFIX_DAILY_SIGN_DONE, today)) {
                    runDailySign(today)
                }
                // 大会员签到
                val bvOn = isBigVipCheckinEnabled()
                ModuleConfig.putBoolean(SP_BIGVIP_LAST_SWITCH, bvOn)
                if (bvOn && !isDoneToday(SP_PREFIX_BIGVIP_DONE, today)) {
                    runBigVipCheckin(today)
                }
                // QQ 福利签到
                val wfOn = isWelfareCheckinEnabled()
                ModuleConfig.putBoolean(SP_WELFARE_LAST_SWITCH, wfOn)
                if (wfOn && !isDoneToday(SP_PREFIX_WELFARE_DONE, today)) {
                    runWelfareCheckin(today)
                }
                // 每日登录经典农场
                val farmOn = isFarmLoginEnabled()
                ModuleConfig.putBoolean(SP_FARM_LAST_SWITCH, farmOn)
                if (farmOn && !isDoneToday(SP_PREFIX_FARM_DONE, today)) {
                    runFarmLogin(today)
                }
            }.onFailure { LogUtils.e(TAG, "boot level boost error: ${it.message}") }
        }.start()
    }

    fun shutdown() {
        timer?.cancel()
        timer = null
        started.set(false)
    }

    /** 命中判断：允许目标分钟或下一分钟（1 分钟抖动容错，SP 幂等保证不会重复） */
    private fun hitTime(hm: String, target: String): Boolean {
        if (hm == target) return true
        val hp = target.split(':')
        if (hp.size != 2) return false
        val h = hp[0].toIntOrNull() ?: return false
        val m = hp[1].toIntOrNull() ?: return false
        var h2 = h; var m2 = m + 1
        if (m2 >= 60) { m2 = 0; h2 = (h2 + 1) % 24 }
        val next = "%02d:%02d".format(h2, m2)
        return hm == next
    }

    private fun tick() {
        runCatching {
            val now = Date()
            val hm = SimpleDateFormat("HH:mm", Locale.getDefault()).format(now)
            val today = SimpleDateFormat("yyyyMMdd", Locale.getDefault()).format(now)
            val uin = QQCurrentEnv.getCurrentUin().orEmpty()

            // =============== 【等级加速·加好友：开关关→开时立即执行一次（非0点开启场景）】 ===============
            if (uin.isNotEmpty()) {
                val levelBoostOn = isLevelBoostEnabled()
                val lastSwitch = ModuleConfig.getBoolean(SP_LEVEL_BOOST_LAST_SWITCH, false)
                if (levelBoostOn && !lastSwitch && !isDoneToday(SP_PREFIX_LEVEL_BOOST_DONE, today)) {
                    runLevelBoost(today)
                }
                if (levelBoostOn != lastSwitch) {
                    ModuleConfig.putBoolean(SP_LEVEL_BOOST_LAST_SWITCH, levelBoostOn)
                }
            }

            // =============== 【等级加速·空间浏览：开关关→开时立即执行一次（非0点开启场景）】 ===============
            if (uin.isNotEmpty()) {
                val sbOn = isSpaceBrowseEnabled()
                val lastSwitchSb = ModuleConfig.getBoolean(SP_SPACE_BROWSE_LAST_SWITCH, false)
                if (sbOn && !lastSwitchSb && !isDoneToday(SP_PREFIX_SPACE_BROWSE_DONE, today)) {
                    runSpaceBrowse(today)
                }
                if (sbOn != lastSwitchSb) {
                    ModuleConfig.putBoolean(SP_SPACE_BROWSE_LAST_SWITCH, sbOn)
                }
            }

            // =============== 【等级加速·空间签到：开关关→开时立即执行一次】 ===============
            if (uin.isNotEmpty()) {
                val on = isCheckinEnabled()
                val last = ModuleConfig.getBoolean(SP_CHECKIN_LAST_SWITCH, false)
                if (on && !last && !isDoneToday(SP_PREFIX_CHECKIN_DONE, today)) {
                    runCheckin(today)
                }
                if (on != last) {
                    ModuleConfig.putBoolean(SP_CHECKIN_LAST_SWITCH, on)
                }
            }

            // =============== 【等级加速·日签打卡：开关关→开时立即执行一次】 ===============
            if (uin.isNotEmpty()) {
                val on = isDailySignEnabled()
                val last = ModuleConfig.getBoolean(SP_DAILY_SIGN_LAST_SWITCH, false)
                if (on && !last && !isDoneToday(SP_PREFIX_DAILY_SIGN_DONE, today)) {
                    runDailySign(today)
                }
                if (on != last) {
                    ModuleConfig.putBoolean(SP_DAILY_SIGN_LAST_SWITCH, on)
                }
            }

            // =============== 【等级加速·大会员签到：开关关→开时立即执行一次】 ===============
            if (uin.isNotEmpty()) {
                val on = isBigVipCheckinEnabled()
                val last = ModuleConfig.getBoolean(SP_BIGVIP_LAST_SWITCH, false)
                if (on && !last && !isDoneToday(SP_PREFIX_BIGVIP_DONE, today)) {
                    runBigVipCheckin(today)
                }
                if (on != last) {
                    ModuleConfig.putBoolean(SP_BIGVIP_LAST_SWITCH, on)
                }
            }

            // =============== 【等级加速·QQ 福利签到：开关关→开时立即执行一次】 ===============
            if (uin.isNotEmpty()) {
                val on = isWelfareCheckinEnabled()
                val last = ModuleConfig.getBoolean(SP_WELFARE_LAST_SWITCH, false)
                if (on && !last && !isDoneToday(SP_PREFIX_WELFARE_DONE, today)) {
                    runWelfareCheckin(today)
                }
                if (on != last) {
                    ModuleConfig.putBoolean(SP_WELFARE_LAST_SWITCH, on)
                }
            }

            // =============== 【等级加速·每日登录经典农场：开关关→开时立即执行一次】 ===============
            if (uin.isNotEmpty()) {
                val on = isFarmLoginEnabled()
                val last = ModuleConfig.getBoolean(SP_FARM_LAST_SWITCH, false)
                if (on && !last) {
                    // 用户手动重新打开开关：清掉今天的完成标记，允许立刻再执行一次
                    ModuleConfig.remove("$SP_PREFIX_FARM_DONE$today")
                    runFarmLogin(today)
                }
                if (on != last) {
                    ModuleConfig.putBoolean(SP_FARM_LAST_SWITCH, on)
                }
            }

            // =============== 【等级加速：凌晨 00:00 所有任务触发】 ===============
            val triggerTime = hitTime(hm, CHECKIN_TRIGGER_TIME)
            if (triggerTime && uin.isNotEmpty()) {
                // ① 空间等级签到
                if (isCheckinEnabled() && !isDoneToday(SP_PREFIX_CHECKIN_DONE, today)) {
                    runCheckin(today)
                }
                // ② QQ 日签打卡
                if (isDailySignEnabled() && !isDoneToday(SP_PREFIX_DAILY_SIGN_DONE, today)) {
                    runDailySign(today)
                }
                // ③ 大会员签到
                if (isBigVipCheckinEnabled() && !isDoneToday(SP_PREFIX_BIGVIP_DONE, today)) {
                    runBigVipCheckin(today)
                }
                // ④ 等级加速·加好友
                if (isLevelBoostEnabled() && !isDoneToday(SP_PREFIX_LEVEL_BOOST_DONE, today)) {
                    runLevelBoost(today)
                }
                // ⑤ 等级加速·空间浏览
                if (isSpaceBrowseEnabled() && !isDoneToday(SP_PREFIX_SPACE_BROWSE_DONE, today)) {
                    runSpaceBrowse(today)
                }
                // ⑥ QQ 福利签到
                if (isWelfareCheckinEnabled() && !isDoneToday(SP_PREFIX_WELFARE_DONE, today)) {
                    runWelfareCheckin(today)
                }
                // ⑦ 每日登录经典农场
                if (isFarmLoginEnabled() && !isDoneToday(SP_PREFIX_FARM_DONE, today)) {
                    runFarmLogin(today)
                }
            }

            // =============== 【定时说说：用户自定义 HH:mm 触发】 ===============
            val tgt = getMoodTime()
            val text = getMoodText()
            val needMood = isMoodEnabled()
                && text.isNotEmpty()
                && hitTime(hm, tgt)
                && !isDoneToday(SP_PREFIX_MOOD_DONE, today)
                && uin.isNotEmpty()
            if (needMood) {
                Thread {
                    runCatching {
                        val (ok, tid) = QZoneLikeTool.publishMood(text)
                        if (ok) {
                            markDoneToday(SP_PREFIX_MOOD_DONE, today)
                            deleteAfterPublish(isMoodDeleteAfter(), tid)
                        }
                        forEachChecked { it.onScheduleMoodResult(ok, text, tgt) }
                    }.onFailure { LogUtils.e(TAG, "tick mood error: ${it.message}") }
                }.start()
            }
        }.onFailure { LogUtils.e(TAG, "tick error: ${it.message}") }
    }

    // ====================================== 等级加速·签到类 ======================================

    private val checkinRunning = AtomicBoolean(false)
    private val dailySignRunning = AtomicBoolean(false)
    private val bigVipRunning = AtomicBoolean(false)

    /** 等级加速·空间签到 */
    private fun runCheckin(today: String) {
        if (!checkinRunning.compareAndSet(false, true)) return
        Thread {
            runCatching {
                val (ok, tid) = QZoneLikeTool.qzoneClockIn(imageUrl = getCheckinImage())
                if (ok) {
                    markDoneToday(SP_PREFIX_CHECKIN_DONE, today)
                    deleteAfterPublish(isCheckinDeleteAfter(), tid)
                }
                forEachChecked { it.onScheduleCheckinResult(ok) }
            }.onFailure { LogUtils.e(TAG, "runCheckin error: ${it.message}") }
            checkinRunning.set(false)
        }.start()
    }

    /** 发布成功后按配置延迟删除该条说说（默认不删） */
    private fun deleteAfterPublish(enabled: Boolean, tid: String) {
        if (!enabled || tid.isEmpty()) return
        Thread {
            runCatching {
                Thread.sleep(DELETE_DELAY_MS)
                val ok = QZoneLikeTool.deleteMood(tid)
                // LogUtils.d(TAG, "deleteAfterPublish tid=$tid ok=$ok")
            }.onFailure { LogUtils.e(TAG, "deleteAfterPublish error: ${it.message}") }
        }.start()
    }

    /** 等级加速·QQ日签打卡 */
    private fun runDailySign(today: String) {
        if (!dailySignRunning.compareAndSet(false, true)) return
        Thread {
            runCatching {
                val (ok, msg) = QZoneLikeTool.dailySign()
                if (ok) markDoneToday(SP_PREFIX_DAILY_SIGN_DONE, today)
                // 原有的日签保留，额外顺带打卡：收集卡 + 心事罐
                otherDailyCheckin()
                forEachChecked { it.onDailySignResult(ok, msg) }
            }.onFailure { LogUtils.e(TAG, "runDailySign error: ${it.message}") }
            dailySignRunning.set(false)
        }.start()
    }

    /**
     * 收集卡 / 心事罐打卡（0x97d8），跟着日签打卡一起执行，回包不处理。
     * 收集卡：card_type=4, task_id="", sub_type=219968
     * 心事罐：card_type=11, task_id="DEFAULT", sub_type="0"
     *
     * 注意：0x97d8 的 PB 字段 3 是一段 JSON 字符串，不是裸 JSON，
     * 必须包成 {"3":"{...}"} 才能被服务端识别。
     */
    private fun otherDailyCheckin() {
        val cmd = "MQUpdateSvc_com_qq_vip.web.OidbSvcTrpcJsapiTcp.0x97d8_0"
        val bodies = arrayOf(
            """{"card_type":4,"task_id":"","sub_type":"219968"}""",
            """{"card_type":11,"task_id":"DEFAULT","sub_type":"0"}"""
        )
        for (body in bodies) {
            runCatching {
                val packet = JSONObject().apply { put("3", body) }
                ExtraTool.sendPacket(cmd, packet.toString())
            }.onFailure { LogUtils.e(TAG, "$cmd checkin error: ${it.message}") }
        }
    }

    /** 等级加速·大会员签到 */
    private fun runBigVipCheckin(today: String) {
        if (!bigVipRunning.compareAndSet(false, true)) return
        Thread {
            runCatching {
                val ok = QZoneLikeTool.bigVipClockIn()
                if (ok) markDoneToday(SP_PREFIX_BIGVIP_DONE, today)
                forEachChecked { it.onBigVipCheckinResult(ok) }
            }.onFailure { LogUtils.e(TAG, "runBigVipCheckin error: ${it.message}") }
            bigVipRunning.set(false)
        }.start()
    }

    /** 等级加速任务列表：0x9172_0（回包 4.5.1） */
    private const val CMD_LEVEL_TASK_LIST = "OidbSvcTrpcTcp.0x9172_0"

    // ====================================== 等级加速·QQ 福利签到 ======================================

    private val welfareRunning = AtomicBoolean(false)

    /** 福利签到：0x9e9a 签到，0x9e99 查询今日奖励 */
    private const val CMD_WELFARE_SIGN = "OidbSvcTrpcTcp.0x9e9a_0"
    private const val CMD_WELFARE_QUERY = "OidbSvcTrpcTcp.0x9e99_0"
    /** 业务号：40601 查询，40602 签到 */
    private const val WELFARE_ID_QUERY = 40601L
    private const val WELFARE_ID_SIGN = 40602L

    /** 宿主 QQ 版本名，取不到时回退脚本里的 9.3.75 */
    private val hostVersion: String by lazy {
        runCatching {
            val app = QQCurrentEnv.getQQAppInterface()!!.app
            app.packageManager.getPackageInfo(app.packageName, 0).versionName
        }.getOrNull().takeUnless { it.isNullOrEmpty() } ?: "9.3.75"
    }

    /**
     * 等级加速·QQ 福利签到，协议来自官方 9.3.95 抓包：
     *  0x9e99 内层 {"1":2} 查状态与 14 天日历；
     *  0x9e9a 内层 {"1":2,"2":0} 只查状态，{"1":2,"2":2} 才是执行签到，成功回包 4.2=1；
     *  0x9e99 回包 4.3=最后签到日，4.6 每天条目 3=状态（1=已领/3=漏签/4=待签）、4=奖励文案；
     * 签到成功后当天条目的奖励文案会被服务端清空，所以文案必须在签到前查。
     */
    private fun runWelfareCheckin(today: String) {
        if (!welfareRunning.compareAndSet(false, true)) return
        Thread {
            runCatching {
                val (ok, msg) = welfareSign()
                if (ok) {
                    markDoneToday(SP_PREFIX_WELFARE_DONE, today)
                } else {
                    LogUtils.e(TAG, "welfare checkin: $msg")
                }
            }.onFailure { LogUtils.e(TAG, "runWelfareCheckin error: ${it.message}") }
            welfareRunning.set(false)
        }.start()
    }

    /** 福利签到包体：1=业务号，2/3=固定 0，4=内层，6=版本号 */
    private fun welfareBody(id: Long, inner: JSONObject): JSONObject = JSONObject().apply {
        put("1", id)
        put("2", 0)
        put("3", 0)
        put("4", inner)
        put("6", "android $hostVersion")
    }

    private fun welfareSign(): Pair<Boolean, String> {
        val before = welfareQueryState()
        if (before.todayStatus == 1) return true to before.todayReward.ifEmpty { "今日已签到" }

        val body = welfareBody(WELFARE_ID_SIGN, JSONObject().put("1", 2).put("2", 2)).toString()
        val raw = ExtraTool.fetchPacket(CMD_WELFARE_SIGN, body)
        val json = parseJson(raw)
            ?: return false to "请求失败"
        val reply = json.optJSONObject("4")
        val declared = reply?.optInt("2", 0) == 1

        val success = declared || run {
            val after = welfareQueryState()
            after.lastSignDate == welfareToday() || after.todayStatus == 1
        }
        val reward = before.todayReward.ifEmpty { welfareRewards(reply) }
        return when {
            success -> true to reward.ifEmpty { "签到成功" }
            else -> false to json.optString("5", "")
                .ifEmpty { reply?.optString("5", "") ?: "" }
                .ifEmpty { "签到未生效，last=${before.lastSignDate}" }
        }
    }

    /** 0x9e99 回包 4：3=最后签到日(yyyyMMdd)，6=按天的列表（2=日期，3=状态 1=已领/3=漏签/4=待签，4=奖励） */
    private class WelfareQueryState(
        val lastSignDate: String,
        val todayReward: String,
        val todayStatus: Int
    )

    private fun welfareQueryState(): WelfareQueryState {
        val body = welfareBody(WELFARE_ID_QUERY, JSONObject().put("1", 2)).toString()
        val raw = ExtraTool.fetchPacket(CMD_WELFARE_QUERY, body)
        val reply = parseJson(raw)?.optJSONObject("4")
            ?: return WelfareQueryState("", "", 0)

        val today = welfareToday()
        var todayReward = ""
        var todayStatus = 0

        fun readItem(item: JSONObject?) {
            if (item == null || todayReward.isNotEmpty()) return
            if (item.optString("2") != today) return
            todayStatus = item.optInt("3", 0)
            todayReward = collectText(item.opt("4"))
        }

        // 单元素时 ProtoData 解出来是对象而不是数组，两种形态都兼容
        val days = reply.optJSONArray("6")
        if (days != null) {
            for (i in 0 until days.length()) readItem(days.optJSONObject(i))
        } else {
            readItem(reply.optJSONObject("6"))
        }
        return WelfareQueryState(reply.optString("3", ""), todayReward, todayStatus)
    }

    private fun welfareToday(): String =
        SimpleDateFormat("yyyyMMdd", Locale.getDefault()).format(Date())

    /** 奖励文案：字段 3 可能是字符串/数组/对象，统一递归收集 */
    private fun welfareRewards(reply: JSONObject?): String {
        if (reply == null) return ""
        return collectText(reply.opt("3")).ifEmpty { collectText(reply) }
    }

    /** 递归收集 JSON 里的非空字符串，用 · 连接（对齐脚本 qaRewards 的处理） */
    private fun collectText(value: Any?): String {
        val out = ArrayList<String>()
        fun walk(v: Any?) {
            when (v) {
                is JSONObject -> {
                    val keys = v.keys()
                    while (keys.hasNext()) walk(v.opt(keys.next()))
                }
                is JSONArray -> for (i in 0 until v.length()) walk(v.opt(i))
                is String -> if (v.isNotEmpty()) out.add(v)
            }
        }
        walk(value)
        return out.joinToString(" · ")
    }

    private fun parseJson(raw: String?): JSONObject? {
        if (raw.isNullOrEmpty()) return null
        return runCatching { JSONObject(raw) }.getOrNull()
    }


    /**
     * 实时拉取等级加速任务完成状态：任务 id → 是否已完成。
     * 回包结构（抓包实测）：4.5.1 是每日任务数组（24 条），每条 11=任务 id、
     * 6/19=完成标记（1=已完成）、4=按钮文案（已完成/去完成）。
     */
    fun queryTaskDone(): Map<Int, Boolean> = runCatching {
        val body = oidbBody(37234, 0, JSONObject().put("1", 0).put("3", 1))
            .let { JSONObject(it).put("6", "android $hostVersion") }
        val root = parseJson(ExtraTool.fetchPacket(CMD_LEVEL_TASK_LIST, body.toString()))
            ?.optJSONObject("4") ?: return emptyMap()
        val tasks = root.optJSONObject("5")?.optLenientArray("1") ?: return emptyMap()
        val done = HashMap<Int, Boolean>()
        for (i in 0 until tasks.length()) {
            val task = tasks.optJSONObject(i) ?: continue
            val id = task.optInt("11", 0)
            if (id > 0) {
                done[id] = task.optInt("6", 0) == 1 || task.optInt("19", 0) == 1 ||
                    task.optString("4", "") == "已完成"
            }
        }
        done
    }.getOrDefault(emptyMap())

    /** 兼容优化解码：单元素列表可能被解成对象而不是数组 */
    private fun JSONObject.optLenientArray(key: String): JSONArray? {
        optJSONArray(key)?.let { return it }
        optJSONObject(key)?.let { return JSONArray().put(it) }
        return null
    }

    /**
     * 界面用：模块本机当天跑完的任务（任务 id → 已完成），只含 true 项。
     * 不依赖网络，界面轮询这个保证「任务执行了马上显示已完成」。
     */
    fun localTaskStatus(): Map<Int, Boolean> {
        val today = SimpleDateFormat("yyyyMMdd", Locale.getDefault()).format(Date())
        val out = HashMap<Int, Boolean>()
        val local = mapOf(
            TASK_ID_QZONE_CHECKIN to SP_PREFIX_CHECKIN_DONE,
            TASK_ID_DAILY_SIGN to SP_PREFIX_DAILY_SIGN_DONE,
            TASK_ID_BIG_VIP to SP_PREFIX_BIGVIP_DONE,
            TASK_ID_WELFARE to SP_PREFIX_WELFARE_DONE,
            TASK_ID_FARM_LOGIN to SP_PREFIX_FARM_DONE,
            TASK_ID_ADD_FRIEND to SP_PREFIX_LEVEL_BOOST_DONE,
            TASK_ID_SPACE_BROWSE to SP_PREFIX_SPACE_BROWSE_DONE
        )
        for ((id, prefix) in local) {
            if (isDoneToday(prefix, today) ||
                ModuleConfig.getBoolean("$SP_PREFIX_TASK_DONE${id}_$today", false)
            ) {
                out[id] = true
            }
        }
        return out
    }

    /** OIDB 包体：1=命令号，2=子命令，3=固定 0，4=内层 */
    private fun oidbBody(cmd: Int, type: Int, inner: JSONObject): String = JSONObject().apply {
        put("1", cmd)
        put("2", type)
        put("3", 0)
        put("4", inner)
    }.toString()

    // ====================================== 等级加速·加好友 ======================================

    private val levelBoostRunning = java.util.concurrent.atomic.AtomicBoolean(false)

    /** 等级加速·自动加机器人好友：已是好友则跳过，不是好友才加，每次间隔数秒 */
    private fun runLevelBoost(today: String) {
        if (!levelBoostRunning.compareAndSet(false, true)) return
        Thread {
            runCatching {
                var addedCount = 0
                // 每次从全部机器人里随机打乱后取前 3 个来加，避免每次都固定加最前面几个
                val selectedBots = BOT_UINS.toList().shuffled().take(3)
                for (botUin in selectedBots) {
                    try {
                        if (FriendTool.isFriend(botUin)) {
                            FriendTool.deleteFriend(botUin)
                            Thread.sleep(2000)
                        }
                        ExtraTool.addFriend(botUin, "", "")
                        addedCount++
                        Thread.sleep(5000)
                    } catch (e: Throwable) {
                        LogUtils.e(TAG, "level boost add $botUin error: ${e.message}")
                    }
                }
                // 不管加了多少个都标记完成，避免反复触发
                markDoneToday(SP_PREFIX_LEVEL_BOOST_DONE, today)
            }.onFailure { LogUtils.e(TAG, "runLevelBoost error: ${it.message}") }
            levelBoostRunning.set(false)
        }.start()
    }

    // ====================================== 空间浏览 ======================================

    private val spaceBrowseRunning = AtomicBoolean(false)
    private val MOOD_URL_PATTERN: Pattern =
        Pattern.compile("https?:\\\\?/\\\\?/user\\.qzone\\.qq\\.com\\\\?/\\d+\\\\?/mood\\\\?/[A-Za-z0-9]+")

    /** 等级加速·空间浏览：请求好友说说列表 → 提取15条mood链接 → 带cookie访问 */
    private fun runSpaceBrowse(today: String) {
        if (!spaceBrowseRunning.compareAndSet(false, true)) return
        Thread {
            runCatching {
                val uin = QQCurrentEnv.getCurrentUin()
                if (uin.isNullOrEmpty()) {
                    LogUtils.e(TAG, "space browse: uin empty")
                    return@Thread
                }
                // 构造 GetFriendFeeds 请求
                val req = JSONObject()
                req.put("1", 20)
                req.put("2", 0)
                val req2 = JSONObject()
                req2.put("1", uin)
                req.put("3", req2)

                var links: List<String>? = null
                val cmd = "QzoneV4Service.trpc.qzone.feeds_reader.FeedsReader.GetFriendFeeds"

                val latch = java.util.concurrent.CountDownLatch(1)
                PacketHelper.sendPacket(cmd, req, object : packetListener {
                    override fun onResult(success: Boolean, json: JSONObject) {
                        try {
                            if (success) {
                                links = extractMoodLinks(json).take(15)
                                // LogUtils.i(TAG, "space browse: got ${links!!.size} mood links")
                            } else {
                                LogUtils.e(TAG, "space browse: sendPacket failed: ${json.optString("2")}")
                            }
                        } finally {
                            latch.countDown()
                        }
                    }
                })
                runCatching { latch.await(15, java.util.concurrent.TimeUnit.SECONDS) }

                val urls = links
                if (urls.isNullOrEmpty()) {
                    LogUtils.e(TAG, "space browse: no mood links extracted, mark done anyway")
                    markDoneToday(SP_PREFIX_SPACE_BROWSE_DONE, today)
                    return@Thread
                }

                val p_skey = CookieTool.getCookie("p_skey").orEmpty()
                val skey = CookieTool.getCookie("skey").orEmpty()
                val uin10 = QQCurrentEnv.getCookieUin()
                val cookie = buildString {
                    append("uin=$uin10; ")
                    if (p_skey.isNotEmpty()) append("p_skey=$p_skey; ")
                    if (skey.isNotEmpty()) append("skey=$skey; ")
                }
                var successCount = 0
                for (url in urls) {
                    runCatching {
                        val headers = HashMap<String, String>()
                        headers["Cookie"] = cookie
                        headers["User-Agent"] = "Mozilla/5.0 (Linux; Android 13; V2166BA Build/TP1A.220624.014; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/120.0.6099.193 Mobile Safari/537.36"
                        headers["Referer"] = "https://user.qzone.qq.com/"
                        HttpUtils.get(url, headers, 10000, 15000)
                        successCount++
                    }.onFailure { LogUtils.e(TAG, "space browse visit $url error: ${it.message}") }
                    try { Thread.sleep(800) } catch (_: Throwable) {}
                }
                markDoneToday(SP_PREFIX_SPACE_BROWSE_DONE, today)
                // LogUtils.i(TAG, "space browse done: visited $successCount/${urls.size}")
            }.onFailure { LogUtils.e(TAG, "runSpaceBrowse error: ${it.message}") }
            spaceBrowseRunning.set(false)
        }.start()
    }

    /** 从JSONObject的全文字符串中提取 mood 链接，去重保持顺序 */
    private fun extractMoodLinks(json: JSONObject): List<String> {
        val result = ArrayList<String>()
        val seen = HashSet<String>()
        try {
            val matcher = MOOD_URL_PATTERN.matcher(json.toString())
            while (matcher.find()) {
                val url = matcher.group().replace("\\/", "/").replace("http://", "https://")
                if (seen.add(url)) result.add(url)
            }
        } catch (t: Throwable) {
            LogUtils.e(TAG, "extractMoodLinks error: ${t.message}")
        }
        return result
    }

    // ====================================== 每日登录经典农场（静默） ======================================

    /** 经典农场小程序 appid（抓包 GetAppInfoByLink 回包 2:"QQ经典农场"） */
    const val FARM_APPID = "1112386029"

    /** 主进程写、:miniapp 进程读：本次拉起农场的时间戳 */
    const val SP_FARM_PENDING_AT = "qq_farm_pending_at"

    /**
     * :miniapp 进程写、主进程读：窗口已被接管的时间戳。
     * 单独放到一份配置文件里，因为配置工具按「整份内存快照覆盖写盘」，
     * 小程序进程若是写 userdata.dat 会把主进程刚写的其它数据一起冲掉。
     */
    const val FARM_CONFIRM_FILE = "farmconfirm"
    const val FARM_CONFIRM_KEY = "window_taken_at"

    /** 与 ModuleConfig 使用同一个数据目录 */
    private fun farmConfirmDir(): String = "${HostInfo.getModuleDataPath()}data/"

    private fun readFarmConfirmAt(): Long = runCatching {
        JsonConfigUtils.getLong(farmConfirmDir(), FARM_CONFIRM_FILE, FARM_CONFIRM_KEY, 0L)
    }.getOrDefault(0L)

    /** 拉起后等 :miniapp 进程回报的最长时间 */
    const val FARM_PENDING_WINDOW_MS = 120_000L

    /** 农场在小程序进程里跑多久后自动关闭（加载页过完、登录已上报即可退出） */
    const val FARM_PLAY_MS = 40_000L

    /** 拉起失败时重试的间隔 */
    private const val FARM_LAUNCH_RETRY_GAP_MS = 10_000L

    /** 拉起的总等待上限：覆盖 QQ 冷启动停在闪屏页的整段时间 */
    private const val FARM_LAUNCH_DEADLINE_MS = 180_000L

    private val farmRunning = AtomicBoolean(false)

    private val FARM_BLOCKED_ACTIVITIES = arrayOf(
        "Video", "AVActivity", "Call", "Camera", "SplashActivity"
    )

    /**
     * 等级加速·每日登录经典农场。
     *
     * 农场是小游戏，必须真实跑起小游戏运行时（Activity + GL surface）才会向游戏服务端上报每日登录，
     * 所以这里只负责「静默拉起」：用官方 MiniAppLauncher 打开农场，
     * 由 :miniapp 进程的 MiniAppFarmLogin 把窗口压成 1px、静音、到点自动关闭。
     *
     * 拉起用当前最上层的 Activity 作为 context；如果那个页面带窗口焦点且是视频、通话、
     * 相机、闪屏这类会打扰用户的页面，则这一次跳过。不额外做冷却，便于手动重试。
     */
    private fun runFarmLogin(today: String) {
        if (!farmRunning.compareAndSet(false, true)) return
        Thread {
            runCatching {
                LogUtils.w(TAG, "farm login: start")
                var launchedAt = 0L
                val failReason = launchFarmAppWithRetry { launchedAt = it }
                if (launchedAt <= 0L) {
                    LogUtils.e(TAG, "farm login: launch failed ($failReason)")
                    return@runCatching
                }
                // 标记与真正拉起在同一时刻写入：小程序进程的 Activity 可能比 launch 调用返回得更早，
                // 而配置落盘有 300ms 去抖；同时保证停留时长从「真正拉起」开始算
                val pendingAt = launchedAt
                LogUtils.w(TAG, "farm login: launched, waiting confirm")
                Toasts.toast("正在后台登录经典农场")

                // 等 :miniapp 进程回报窗口已经被接管，回报到了才算今天完成
                val deadline = pendingAt + FARM_PENDING_WINDOW_MS
                while (System.currentTimeMillis() < deadline) {
                    Thread.sleep(3000L)
                    if (readFarmConfirmAt() >= pendingAt) {
                        LogUtils.w(TAG, "farm login: confirmed")
                        markDoneToday(SP_PREFIX_FARM_DONE, today)
                        Toasts.toast("经典农场登录完成")
                        return@runCatching
                    }
                }
                LogUtils.e(TAG, "farm login: no confirm from :miniapp")
            }.onFailure { LogUtils.e(TAG, "runFarmLogin error: ${it.message}") }
            farmRunning.set(false)
        }.start()
    }

    /**
     * 取真正在前台的 Activity。
     * 不能用 QQCurrentEnv.getActivity()：它是 mActivities 里第一个「未暂停」的记录，
     * Map 顺序不定，而且闪屏页这类记录可能残留，会把前台误判成 SplashActivity。
     * 这里优先取有窗口焦点的，其次才取既没暂停也没停止的。
     */
    private fun currentTopActivity(): android.app.Activity? {
        return runCatching {
            val activityThread = Class.forName("android.app.ActivityThread")
                .getMethod("currentActivityThread")
                .invoke(null)
            val records = ReflectUtils.getFieldValue(activityThread, "mActivities") as? Map<*, *>
                ?: return null
            var fallback: android.app.Activity? = null
            for (record in records.values) {
                if (record == null) continue
                if (ReflectUtils.getFieldValue(record, "paused") as? Boolean == true) continue
                if (ReflectUtils.getFieldValue(record, "stopped") as? Boolean == true) continue
                val activity = ReflectUtils.getFieldValue(record, "activity") as? android.app.Activity
                    ?: continue
                if (activity.isFinishing || activity.isDestroyed) continue
                if (activity.hasWindowFocus()) return activity
                if (fallback == null) fallback = activity
            }
            fallback
        }.getOrNull()
    }

    /**
     * 拉起农场并返回标记时间。
     *
     * QQ 冷启动会长时间停在 SplashActivity，这段时间它确实在前台、也确实不该在这里拉起，
     * 但「跳过」不能等于「今天失败」，所以按 {FARM_LAUNCH_DEADLINE_MS} 慢慢重试：
     * 每次重试前重写 {SP_FARM_PENDING_AT}，保证小程序进程读到的标记足够新，
     * 停留时长也从真正拉起的那一刻开始算。
     */
    private fun launchFarmAppWithRetry(onLaunched: (Long) -> Unit): String? {
        val deadline = System.currentTimeMillis() + FARM_LAUNCH_DEADLINE_MS
        var reason: String? = null
        while (System.currentTimeMillis() < deadline) {
            val marker = System.currentTimeMillis()
            ModuleConfig.putLong(SP_FARM_PENDING_AT, marker)
            reason = launchFarmApp()
            if (reason == null) {
                onLaunched(marker)
                return null
            }
            Thread.sleep(FARM_LAUNCH_RETRY_GAP_MS)
        }
        ModuleConfig.putLong(SP_FARM_PENDING_AT, 0L)
        return reason
    }

    /**
     * 拉起农场。
     *
     * 不能用 MiniAppLauncher.launchMiniAppById：它内部 new 一个 LaunchParam 却不设 scene，
     * 默认 0，QQ 启动入口校验「场景非法」直接弹原生 Toast 拒绝，农场根本不会起来。
     * 这里自己构造 LaunchParam 并给 scene（取 LAUNCH_SCENE_MAIN_ENTRY=1001），
     * 再走同级入口 MiniAppController.startAppByAppid。
     * 必须回主线程执行；返回 null 表示成功，否则是失败原因。
     */
    private fun launchFarmApp(): String? {
        val activity = currentTopActivity() ?: return "no resumed activity"
        // 只有用户「看得见」的那个页面才做拦截；QQ 在后台时不得因为残留记录被跳过
        if (activity.hasWindowFocus() && !isFarmSafeForeground(activity)) {
            return "unsafe foreground: ${activity.javaClass.name}"
        }
        val latch = java.util.concurrent.CountDownLatch(1)
        var reason: String? = "main thread blocked"
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            runCatching {
                val loader = activity.classLoader
                val paramClass = de.robv.android.xposed.XposedHelpers.findClass(
                    "com.tencent.mobileqq.mini.sdk.LaunchParam", loader
                )
                val controller = de.robv.android.xposed.XposedHelpers.findClass(
                    "com.tencent.mobileqq.mini.sdk.MiniAppController", loader
                )
                val scene = runCatching {
                    de.robv.android.xposed.XposedHelpers.getStaticIntField(
                        paramClass, "LAUNCH_SCENE_MAIN_ENTRY"
                    )
                }.getOrDefault(1001)
                val param = de.robv.android.xposed.XposedHelpers.newInstance(paramClass)
                de.robv.android.xposed.XposedHelpers.setObjectField(param, "miniAppId", FARM_APPID)
                de.robv.android.xposed.XposedHelpers.setBooleanField(param, "isPreviewMode", false)
                de.robv.android.xposed.XposedHelpers.setIntField(param, "scene", scene)
                de.robv.android.xposed.XposedHelpers.callStaticMethod(
                    controller, "startAppByAppid",
                    activity, FARM_APPID, "", "", param, null
                )
                reason = null
            }.onFailure { reason = it.message ?: it.javaClass.simpleName }
            latch.countDown()
        }
        val completed = runCatching {
            latch.await(6, java.util.concurrent.TimeUnit.SECONDS)
        }.getOrDefault(false)
        if (!completed) return "call timeout"
        return reason
    }

    /** 通话、视频、相机等场景不拉起，避免把用户当前页面顶掉 */
    private fun isFarmSafeForeground(activity: android.app.Activity): Boolean {
        val name = activity.javaClass.name
        return FARM_BLOCKED_ACTIVITIES.none { name.contains(it, ignoreCase = true) }
    }
}
