package me.lengyu.qedge.hook.entry

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.view.View
import me.lengyu.qedge.R
import me.lengyu.qedge.activity.SettingActivity
import me.lengyu.qedge.hook.HeartbeatManager
import me.lengyu.qedge.hook.annotation.HookItemAnnotation
import me.lengyu.qedge.hook.base.BaseApiHookItem
import me.lengyu.qedge.hook.base.Listener
import me.lengyu.qedge.lifecycle.Parasitics
import me.lengyu.qedge.utils.hook.*
import me.lengyu.qedge.utils.HostInfo
import me.lengyu.qedge.utils.LogUtils
import me.lengyu.qedge.utils.ReflectUtils
import me.lengyu.qedge.utils.Toasts
import me.lengyu.qedge.utils.dexkit.DexKitTask
import org.luckypray.dexkit.query.FindClass
import org.luckypray.dexkit.query.base.BaseFinder

/**
 * @Author 冷雨
 * @Description 在 TIM「我的」页底部添加 QEdge 模块入口
 *
 * TIM 的「我的」页功能项由 FunctionItemInfo 枚举驱动，列表最终交给
 * com.tencent.mobileqq.activity.tim.mine 包下的适配器（类名已混淆）。
 * 这里不硬编码混淆类名，用 DexKit 按「父类是 RecyclerView.Adapter + 类内字符串特征」定位适配器。
 * 入口复用 GAMECENTER 槽位：列表里没有它时补一个，再把它的图标/名称/描述/红点
 * 全部改写成 QEdge，并在 onBindViewHolder 里覆盖条目点击，跳转模块设置。
 *
 * 注意：不要强转宿主的 RecyclerView.ViewHolder，模块与宿主的 androidx 类可能来自
 * 不同 ClassLoader，强转会失败；这里统一用反射取 itemView。
 */
@HookItemAnnotation(
    category = "entry",
    process = "Main",
    value = "TIM我的页QEdge入口",
    desc = "在TIM「我的」页底部添加 QEdge 入口，点击进入模块设置"
)
object TimSettingMeEntry : BaseApiHookItem<Listener>(), DexKitTask {

    private const val TAG = "TimSettingMeEntry"

    private const val FUNCTION_ITEM_INFO = "com.tencent.tim.function.FunctionItemInfo"
    private const val KEY_MINE_ADAPTER = "mineFunctionAdapter"

    private const val ENTRY_NAME = "QEdge"
    private const val ENTRY_DESC = "模块设置"

    override fun isApplicable(): Boolean = HostInfo.isTIM

    override fun getQueryMap(): Map<String, BaseFinder> = mapOf(
        KEY_MINE_ADAPTER to FindClass().apply {
            searchPackages("com.tencent.mobileqq.activity.tim.mine")
            matcher {
                superClass("androidx.recyclerview.widget.RecyclerView\$Adapter")
                usingStrings("functionItems[position - 1]")
            }
        }
    )

    override fun loadHook() {
        if (!HostInfo.isTIM) return
        try {
            val classLoader = ReflectUtils.hostClassLoader ?: return
            val functionItemInfo = Class.forName(FUNCTION_ITEM_INFO, false, classLoader)
            val entry = resolveConstant(functionItemInfo, "GAMECENTER") ?: run {
                LogUtils.e(TAG, "GAMECENTER not found")
                return
            }

            hookEntryGetters(functionItemInfo, entry)
            hookAdapter(entry, functionItemInfo)
        } catch (e: Throwable) {
            LogUtils.e(TAG, "loadHook error: ${e.message}")
        }
    }

    private fun resolveConstant(functionItemInfo: Class<*>, name: String): Any? =
        functionItemInfo.enumConstants?.firstOrNull { it is Enum<*> && it.name == name }

    /** 把 GAMECENTER 的展示信息整体替换为模块入口 */
    private fun hookEntryGetters(owner: Class<*>, entry: Any) {
        hookConstantGetter(owner, "getIcon", entry) { R.mipmap.ic_launcher }
        hookConstantGetter(owner, "getResName", entry) { ENTRY_NAME }
        hookConstantGetter(owner, "getDesc", entry) { ENTRY_DESC }
        hookConstantGetter(owner, "getShowRedDot", entry) { false }
    }

    private fun hookConstantGetter(
        owner: Class<*>,
        name: String,
        entry: Any,
        value: () -> Any?
    ) {
        val method = runCatching { owner.getDeclaredMethod(name) }.getOrNull() ?: return
        method.isAccessible = true
        method.hookBefore { param ->
            if (param.thisObject !== entry) return@hookBefore
            param.result = value()
        }
    }

    /**
     * 适配器内部用 ArrayList 保存列表（字段名混淆，但类型唯一），
     * onBindViewHolder 是框架重写方法，名字不会被混淆。
     */
    private fun hookAdapter(entry: Any, itemInfoClass: Class<*>) {
        val adapter = runCatching { requireClass(KEY_MINE_ADAPTER) }.getOrNull() ?: run {
            LogUtils.e(TAG, "mine adapter not resolved by DexKit")
            return
        }

        val listField = adapter.declaredFields.firstOrNull {
            List::class.java.isAssignableFrom(it.type)
        } ?: run {
            LogUtils.e(TAG, "list field not found in ${adapter.name}")
            return
        }
        listField.isAccessible = true

        // 适配器接收列表的方法形如 (List) void，内部 copy 后刷新。
        // 屏蔽开关打开时 GAMECENTER 已被剔除，这里补在末尾，保证入口仍能显示。
        adapter.declaredMethods.firstOrNull {
            it.parameterTypes.size == 1 &&
                List::class.java.isAssignableFrom(it.parameterTypes[0]) &&
                it.returnType == Void.TYPE
        }?.let { setter ->
            setter.isAccessible = true
            setter.hookBefore { param ->
                val list = param.args.getOrNull(0) as? List<*> ?: return@hookBefore
                val first = list.firstOrNull { it != null } ?: return@hookBefore
                if (first.javaClass != itemInfoClass) return@hookBefore
                if (list.contains(entry)) return@hookBefore

                val copy = ArrayList<Any?>(list.size + 1)
                copy.addAll(list)
                copy.add(entry)
                param.args[0] = copy
            }
        }

        val bindMethod = adapter.declaredMethods.firstOrNull {
            it.name == "onBindViewHolder" && it.parameterTypes.size == 2
        } ?: run {
            LogUtils.e(TAG, "onBindViewHolder not found in ${adapter.name}")
            return
        }
        bindMethod.isAccessible = true

        bindMethod.hookBefore { param ->
            val itemView = entryItemView(param.thisObject, listField, param.args, entry) ?: return@hookBefore
            injectResources(itemView.context)
        }

        bindMethod.hookAfter { param ->
            val itemView = entryItemView(param.thisObject, listField, param.args, entry) ?: return@hookAfter
            itemView.setOnClickListener { launch(itemView.context) }
            // LogUtils.d(TAG, "QEdge entry click overridden")
        }
    }

    /** onBindViewHolder(holder, position) 时判断当前绑定的条目是不是我们的入口 */
    private fun entryItemView(
        adapter: Any?,
        listField: java.lang.reflect.Field,
        args: Array<Any?>,
        entry: Any
    ): View? {
        val holder = args.getOrNull(0) ?: return null
        val position = args.getOrNull(1) as? Int ?: return null
        if (position <= 0) return null

        val list = runCatching { listField.get(adapter) as? List<*> }.getOrNull() ?: return null
        val item = list.getOrNull(position - 1) ?: return null
        if (item !== entry) return null

        return ReflectUtils.getFieldValue(holder, "itemView") as? View
    }

    private fun injectResources(context: Context?) {
        if (context == null) return
        runCatching {
            Parasitics.ensureInitialized(context)
            Parasitics.injectModuleResources(context.resources)
        }.onFailure {
            LogUtils.e(TAG, "inject module resources failed: ${it.message}")
        }
    }

    private fun launch(context: Context?) {
        if (HeartbeatManager.isBanned()) {
            Toasts.toast(HeartbeatManager.getBannedMessage())
            return
        }
        val activity = context as? Activity ?: HostInfo.getContext() as? Activity ?: return
        runCatching {
            Parasitics.ensureInitialized(activity)
            Parasitics.injectModuleResources(activity.resources)
            val intent = Intent(activity, SettingActivity::class.java)
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
            intent.addFlags(Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            activity.startActivity(intent)
        }.onFailure {
            LogUtils.e(TAG, "launch error: ${it.message}")
        }
    }
}
