package me.lengyu.qedge.hook.item

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import de.robv.android.xposed.XposedHelpers
import kotlinx.coroutines.delay
import me.lengyu.qedge.activity.SettingActivity
import me.lengyu.qedge.common.ModuleScope
import me.lengyu.qedge.hook.annotation.HookItemAnnotation
import me.lengyu.qedge.hook.base.BaseSwitchHookItem
import me.lengyu.qedge.lifecycle.Parasitics
import me.lengyu.qedge.utils.HostInfo
import me.lengyu.qedge.utils.LogUtils
import me.lengyu.qedge.utils.ModuleConfig
import me.lengyu.qedge.utils.dexkit.DexKitTask
import me.lengyu.qedge.utils.hook.hookAfter
import me.lengyu.qedge.utils.hook.hookBefore
import me.lengyu.qedge.utils.qq.FriendTool
import org.json.JSONArray
import org.json.JSONObject
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.query.base.BaseFinder
import java.io.File
import java.lang.reflect.Method

/**
 * @Author 冷雨
 * @Description 删除好友通知：任何一方删除好友（触发 onDelFriend 回调）时弹出 QQ 通知，并记录删除好友列表。
 *
 * BeancurdManager 的 onDelFriend(String uin) 在类名/方法名混淆后仍带有固定日志串
 * " onDelFriend = %s"，用 DexKit 按「包名 + 方法体引用该字符串 + 签名」唯一定位。
 * 每次启动用 FriendTool 拉取好友列表与上次快照对比：
 * - 快照里有、当前列表没有的好友：标记为「未知」（离线期间被删，收不到 onDelFriend）；
 * - onDelFriend 收到的好友：标记为「已确认删除」并弹出通知（无法区分是哪一方删除）；
 * - 只有 onDelFriend 才会通知，启动对比只记录不通知。
 */
@HookItemAnnotation(
    value = "删除好友通知",
    category = "item",
    tag = "删除好友通知",
    desc = "收到删除好友回调时弹出 QQ 通知，点击可查看所有删除好友记录",
    process = "Main"
)
object DeleteFriendNotify : BaseSwitchHookItem(), DexKitTask {

    private const val TAG = "DeleteFriendNotify"

    const val KEY_ENABLE = "delete_friend_notify"

    const val EXTRA_SHOW_DELETED_FRIENDS = "qedge_show_deleted_friends"

    private const val KEY_DEL_FRIEND_METHOD = "del_friend_method"

    private const val SPLASH_ACTIVITY = "com.tencent.mobileqq.activity.SplashActivity"

    /** BeancurdManager 所在包（包名不混淆，类名/方法名会混淆） */
    private const val AIO_PACKAGE = "com.tencent.mobileqq.activity.aio"

    /** onDelFriend 方法体内写死的日志格式串，混淆不会改动字符串常量 */
    private const val ON_DEL_FRIEND_TAG = " onDelFriend = %s"

    private const val STORE_FILE = "friend_delete_notify.json"

    const val SOURCE_UNKNOWN = 0
    const val SOURCE_ON_DEL_FRIEND = 1

    private const val CHANNEL_ID = "qedge_delete_friend"
    private const val NOTIF_ID_BASE = 0x7E01_0000

    private const val FIRST_SYNC_DELAY_MS = 10_000L
    private const val RETRY_SYNC_INTERVAL_MS = 15_000L
    private const val MAX_SYNC_ATTEMPTS = 12

    private val storeFile by lazy {
        File(File(HostInfo.getModuleDataPath(), "data"), STORE_FILE)
    }

    data class DeletedFriend(
        val uin: String,
        val name: String,
        val time: Long,
        val source: Int
    ) {
        fun isOnDelFriend(): Boolean = source == SOURCE_ON_DEL_FRIEND
    }

    private class StoreData(
        val snapshot: MutableMap<String, String> = LinkedHashMap(),
        val deleted: MutableList<DeletedFriend> = ArrayList()
    )

    private fun isEnabled(): Boolean = ModuleConfig.getBoolean(KEY_ENABLE, false)

    override fun isApplicable(): Boolean = HostInfo.isQQ

    override fun onInit(): Boolean = HostInfo.isQQ

    override fun getQueryMap(): Map<String, BaseFinder> = mapOf(
        KEY_DEL_FRIEND_METHOD to FindMethod().apply {
            searchPackages(AIO_PACKAGE)
            matcher {
                returnType("void")
                paramTypes("java.lang.String")
                usingStrings(ON_DEL_FRIEND_TAG)
            }
        }
    )

    override fun onHook() {
        val delFriendMethod = try {
            requireMethod(KEY_DEL_FRIEND_METHOD)
        } catch (e: Throwable) {
            LogUtils.e(TAG, "DexKit resolve error: ${e.message}")
            return
        }

        delFriendMethod.hookBefore { param ->
            if (!isEnabled()) return@hookBefore
            val uin = param.args?.getOrNull(0) as? String ?: return@hookBefore
            if (uin.isEmpty()) return@hookBefore
            ModuleScope.launchIO(TAG) {
                runCatching { handleDelFriend(uin) }
                    .onFailure { LogUtils.e(TAG, "handleDelFriend failed: ${it.message}") }
            }
        }

        scheduleStartupSync()
    }

    /** 每次启动拉取好友列表对比上次快照，登录未就绪时自动重试 */
    private fun scheduleStartupSync() {
        ModuleScope.launchIO(TAG) {
            var attempt = 0
            while (attempt < MAX_SYNC_ATTEMPTS) {
                if (!isEnabled()) return@launchIO
                delay(if (attempt == 0) FIRST_SYNC_DELAY_MS else RETRY_SYNC_INTERVAL_MS)
                attempt++
                val ok = runCatching { syncFriends() }
                    .onFailure { LogUtils.e(TAG, "syncFriends failed: ${it.message}") }
                    .getOrDefault(false)
                if (ok) return@launchIO
            }
        }
    }

    /**
     * 拉取当前好友列表与快照对比。
     * 返回 true 表示本次拉取成功（含首次建立快照），false 表示好友列表暂时为空、需要重试。
     */
    private fun syncFriends(): Boolean {
        if (!isEnabled()) return true
        val friends = FriendTool.getAllFriend()
        if (friends.isEmpty()) return false

        val current = LinkedHashMap<String, String>()
        for (friend in friends) {
            val uin = friend.uin
            if (uin.isNullOrEmpty()) continue
            val name = friend.remark?.takeIf { it.isNotBlank() }
                ?: friend.name?.takeIf { it.isNotBlank() }
                ?: uin
            current[uin] = name
        }
        if (current.isEmpty()) return false

        synchronized(this) {
            val data = loadStore()
            val now = System.currentTimeMillis()
            if (data.snapshot.isNotEmpty()) {
                for ((uin, name) in data.snapshot) {
                    if (current.containsKey(uin)) continue
                    if (data.deleted.any { it.uin == uin }) continue
                    data.deleted.add(DeletedFriend(uin, name, now, SOURCE_UNKNOWN))
                }
            }
            data.snapshot.clear()
            data.snapshot.putAll(current)
            saveStore(data)
        }
        return true
    }

    /** onDelFriend 回调：标记为已确认删除，并弹出通知 */
    private fun handleDelFriend(uin: String) {
        var name = uin
        synchronized(this) {
            val data = loadStore()
            name = data.snapshot.remove(uin)
                ?: data.deleted.firstOrNull { it.uin == uin }?.name
                ?: uin
            val record = DeletedFriend(uin, name, System.currentTimeMillis(), SOURCE_ON_DEL_FRIEND)
            val index = data.deleted.indexOfFirst { it.uin == uin }
            if (index >= 0) data.deleted[index] = record else data.deleted.add(record)
            saveStore(data)
        }
        LogUtils.i(TAG, "onDelFriend: $uin")
        showNotification(uin, name)
    }

    /** 设置页弹窗读取全部删除好友记录（按时间倒序） */
    @Synchronized
    fun getDeletedFriends(): List<DeletedFriend> =
        loadStore().deleted.sortedByDescending { it.time }

    /** 删除单条记录，同时撤掉对应的通知 */
    @Synchronized
    fun deleteDeletedFriend(uin: String) {
        val data = loadStore()
        if (data.deleted.removeAll { it.uin == uin }) {
            saveStore(data)
        }
        cancelNotification(uin)
    }

    /** 清空全部删除好友记录，同时撤掉所有通知 */
    @Synchronized
    fun clearDeletedFriends() {
        val data = loadStore()
        val uins = data.deleted.map { it.uin }
        data.deleted.clear()
        saveStore(data)
        uins.forEach { cancelNotification(it) }
    }

    private fun loadStore(): StoreData {
        val data = StoreData()
        try {
            if (!storeFile.exists()) return data
            val root = JSONObject(storeFile.readText())
            val snapshot = root.optJSONObject("snapshot")
            if (snapshot != null) {
                val keys = snapshot.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    if (key.isNotEmpty()) data.snapshot[key] = snapshot.optString(key, key)
                }
            }
            val deleted = root.optJSONArray("deleted")
            if (deleted != null) {
                for (i in 0 until deleted.length()) {
                    val item = deleted.optJSONObject(i) ?: continue
                    val uin = item.optString("uin", "")
                    if (uin.isEmpty()) continue
                    data.deleted.add(
                        DeletedFriend(
                            uin = uin,
                            name = item.optString("name", uin),
                            time = item.optLong("time", 0L),
                            source = item.optInt("source", SOURCE_UNKNOWN)
                        )
                    )
                }
            }
        } catch (t: Throwable) {
            LogUtils.e(TAG, "load store failed: ${t.message}")
        }
        return data
    }

    private fun saveStore(data: StoreData) {
        try {
            val parent = storeFile.parentFile
            if (parent != null && !parent.exists()) parent.mkdirs()
            val root = JSONObject()
            root.put("version", 1)
            val snapshot = JSONObject()
            data.snapshot.forEach { (uin, name) -> snapshot.put(uin, name) }
            root.put("snapshot", snapshot)
            val deleted = JSONArray()
            data.deleted.forEach { item ->
                deleted.put(
                    JSONObject()
                        .put("uin", item.uin)
                        .put("name", item.name)
                        .put("time", item.time)
                        .put("source", item.source)
                )
            }
            root.put("deleted", deleted)
            val content = root.toString(2)
            val tmp = File(parent, storeFile.name + ".tmp")
            tmp.writeText(content)
            if (!tmp.renameTo(storeFile)) {
                storeFile.writeText(content)
                tmp.delete()
            }
        } catch (t: Throwable) {
            LogUtils.e(TAG, "save store failed: ${t.message}")
        }
    }

    private fun showNotification(uin: String, name: String) {
        try {
            val ctx = HostInfo.getHostContext() ?: return
            val manager = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            ensureChannel(manager)
            val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Notification.Builder(ctx, CHANNEL_ID)
            } else {
                @Suppress("DEPRECATION")
                Notification.Builder(ctx)
            }
            val launchIntent = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName) ?: Intent().apply {
                setClassName(ctx.packageName, SPLASH_ACTIVITY)
            }
            launchIntent.putExtra(EXTRA_SHOW_DELETED_FRIENDS, true)
            launchIntent.addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            )
            val pendingFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
            val contentIntent = PendingIntent.getActivity(
                ctx,
                uin.hashCode(),
                launchIntent,
                pendingFlags
            )
            val iconRes = ctx.applicationInfo?.icon ?: android.R.drawable.ic_dialog_info
            builder.setSmallIcon(iconRes)
                .setContentTitle("删除好友通知")
                .setContentText("与 ${name}（${uin}）的好友关系已解除")
                .setAutoCancel(true)
                .setShowWhen(true)
                .setWhen(System.currentTimeMillis())
                .setContentIntent(contentIntent)
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
                @Suppress("DEPRECATION")
                builder.setPriority(Notification.PRIORITY_HIGH)
            }
            manager.notify(NOTIF_ID_BASE xor uin.hashCode(), builder.build())
        } catch (t: Throwable) {
            LogUtils.e(TAG, "show notification failed: ${t.message}")
        }
    }

    /**
     * 提前挂到 QQ 启动页的 onCreate / onNewIntent：
     * 点击通知会把带 EXTRA_SHOW_DELETED_FRIENDS 的启动 Intent 带进来，
     * 在这里转去打开设置页并自动弹出删除好友列表弹窗。
     */
    @JvmStatic
    fun hookLaunchEntry(classLoader: ClassLoader) {
        if (!HostInfo.isQQ) return
        try {
            val splash = XposedHelpers.findClass(SPLASH_ACTIVITY, classLoader)
            findDeclaredMethod(splash, "onCreate", Bundle::class.java)?.hookAfter { param ->
                val activity = param.thisObject as? Activity
                handleLaunchIntent(activity, activity?.intent)
            }
            findDeclaredMethod(splash, "onNewIntent", Intent::class.java)?.hookAfter { param ->
                val activity = param.thisObject as? Activity
                val intent = param.args?.getOrNull(0) as? Intent ?: activity?.intent
                handleLaunchIntent(activity, intent)
            }
        } catch (t: Throwable) {
            LogUtils.e(TAG, "hook launch entry failed: ${t.message}")
        }
    }

    private fun findDeclaredMethod(clazz: Class<*>, name: String, vararg params: Class<*>): Method? {
        var current: Class<*>? = clazz
        while (current != null && current != Any::class.java) {
            current.declaredMethods.firstOrNull {
                it.name == name && it.parameterTypes.size == params.size &&
                    it.parameterTypes.contentEquals(params)
            }?.let { return it }
            current = current.superclass
        }
        return null
    }

    private fun handleLaunchIntent(activity: Activity?, intent: Intent?) {
        if (activity == null || intent == null) return
        if (!intent.getBooleanExtra(EXTRA_SHOW_DELETED_FRIENDS, false)) return
        intent.removeExtra(EXTRA_SHOW_DELETED_FRIENDS)
        val appContext = activity.applicationContext
        Handler(Looper.getMainLooper()).postDelayed({
            try {
                Parasitics.ensureInitialized(activity)
                Parasitics.injectModuleResources(activity.resources)
                val settingIntent = Intent(appContext, SettingActivity::class.java).apply {
                    putExtra("page", "plugin")
                    putExtra("home_tab", 0)
                    putExtra(EXTRA_SHOW_DELETED_FRIENDS, true)
                    addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_CLEAR_TOP or
                            Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
                    )
                }
                appContext.startActivity(settingIntent)
            } catch (t: Throwable) {
                LogUtils.e(TAG, "open deleted friends dialog failed: ${t.message}")
            }
        }, 300L)
    }

    private fun cancelNotification(uin: String) {
        try {
            val ctx = HostInfo.getHostContext() ?: return
            val manager = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            manager.cancel(NOTIF_ID_BASE xor uin.hashCode())
        } catch (t: Throwable) {
            LogUtils.e(TAG, "cancel notification failed: ${t.message}")
        }
    }

    private fun ensureChannel(manager: NotificationManager) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "删除好友通知", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "好友关系解除时的提醒"
            }
        )
    }
}
