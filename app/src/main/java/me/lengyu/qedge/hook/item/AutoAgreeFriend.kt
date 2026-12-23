package me.lengyu.qedge.hook.item

import me.lengyu.qedge.common.ModuleScope
import me.lengyu.qedge.hook.annotation.HookItemAnnotation
import me.lengyu.qedge.hook.api.OnFriendRequest
import me.lengyu.qedge.hook.base.BaseSwitchHookItem
import me.lengyu.qedge.plugin.bean.FriendRequestData
import me.lengyu.qedge.utils.LogUtils
import me.lengyu.qedge.utils.ModuleConfig

/**
 * 好友自动同意：监听 friendRequest 事件，按配置的条件（关键词 / 等级 / 账号风险 / 来源）
 * 决定是否自动同意。多选条件需同时满足；一个条件都没配置时视为全部同意。
 */
@HookItemAnnotation(value = "好友自动同意", category = "item", tag = "自动同意", desc = "按关键词/等级/账号风险/来源自动同意好友申请")
object AutoAgreeFriend : BaseSwitchHookItem() {

    private const val TAG = "AutoAgreeFriend"

    const val KEY_ENABLE = "friend_auto_agree"
    const val KEY_KEYWORD_ENABLE = "friend_auto_agree_keyword_enable"
    const val KEY_KEYWORDS = "friend_auto_agree_keywords"
    const val KEY_LEVEL_ENABLE = "friend_auto_agree_level_enable"
    const val KEY_MIN_LEVEL = "friend_auto_agree_min_level"
    const val KEY_SUSPICIOUS_ENABLE = "friend_auto_agree_suspicious_enable"
    /** true=仅同意正常账号，false=仅同意可疑账号 */
    const val KEY_SUSPICIOUS_NORMAL = "friend_auto_agree_suspicious_normal"
    const val KEY_SOURCE_ENABLE = "friend_auto_agree_source_enable"
    /** 逗号分隔：推荐联系人 / 会员好友克隆 / QQ号查找 / QQ群 / 其他 */
    const val KEY_SOURCES = "friend_auto_agree_sources"

    /** 已知的来源类别，「其他」= 不含这些字样的来源 */
    val KNOWN_SOURCES = listOf("推荐联系人", "会员好友克隆", "账号查找", "QQ群")

    fun isEnabled(): Boolean = ModuleConfig.getBoolean(KEY_ENABLE, false)

    override fun onHook() {
        OnFriendRequest.registerListener { data -> handle(data) }
    }

    private fun handle(data: FriendRequestData) {
        if (!isEnabled()) return
        val failed = ArrayList<String>()
        var hasCondition = false

        if (ModuleConfig.getBoolean(KEY_KEYWORD_ENABLE, false)) {
            hasCondition = true
            val keywords = splitConfig(KEY_KEYWORDS)
            val message = data.message.orEmpty()
            if (keywords.isNotEmpty() && keywords.none { message.contains(it, ignoreCase = true) }) {
                failed.add("关键词(验证消息:$message)")
            }
        }
        if (ModuleConfig.getBoolean(KEY_LEVEL_ENABLE, false)) {
            hasCondition = true
            val min = ModuleConfig.getInt(KEY_MIN_LEVEL, 0)
            if (data.applicantLevel < min) {
                failed.add("等级(需≥$min 实际${data.applicantLevel})")
            }
        }
        if (ModuleConfig.getBoolean(KEY_SUSPICIOUS_ENABLE, false)) {
            hasCondition = true
            val wantNormal = ModuleConfig.getBoolean(KEY_SUSPICIOUS_NORMAL, true)
            if (wantNormal && data.suspicious) failed.add("账号异常")
            if (!wantNormal && !data.suspicious) failed.add("账号正常")
        }
        if (ModuleConfig.getBoolean(KEY_SOURCE_ENABLE, false)) {
            hasCondition = true
            val selected = splitConfig(KEY_SOURCES)
            val source = data.source.orEmpty()
            if (selected.isNotEmpty()) {
                val matched = selected.any { sel ->
                    if (sel == "其他") KNOWN_SOURCES.none { source.contains(it) } else source.contains(sel)
                }
                if (!matched) failed.add("来源")
            }
        }

        if (failed.isNotEmpty()) {
            LogUtils.i(TAG, "不满足 ${failed.joinToString("、")}，已忽略 ${data.applicantNick}(${data.applicantUin})")
            return
        }
        // 一个条件都没配置 → 全部同意
        ModuleScope.launchIOJava(TAG) {
            val result = OnFriendRequest.agree(data.applicantUin, data.srcId, data.applyTime)
            LogUtils.i(TAG, "auto agree ${data.applicantNick}(${data.applicantUin}): $result")
        }
    }

    private fun splitConfig(key: String): List<String> =
        ModuleConfig.getString(key, "").split(',', '，').map { it.trim() }.filter { it.isNotEmpty() }
}
