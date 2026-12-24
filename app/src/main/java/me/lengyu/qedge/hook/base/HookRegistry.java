package me.lengyu.qedge.hook.base;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
/**
 * @Author 冷雨
 * @Description 钩子注册器
 */
public class HookRegistry {

    private static final List<BaseHookItem> hookItems = new ArrayList<>();
    private static final Set<Class<? extends BaseHookItem>> registeredClasses = new HashSet<>();
    private static volatile boolean allDisabled = false;

    public static synchronized void register(BaseHookItem item) {
        if (item == null) return;
        Class<? extends BaseHookItem> cls = item.getClass();
        if (registeredClasses.contains(cls)) {
            return;
        }
        registeredClasses.add(cls);
        hookItems.add(item);
    }

    public static synchronized List<BaseHookItem> getHookItems() {
        return new ArrayList<>(hookItems);
    }

    /**
     * 全局禁用所有已注册的 Hook 项（如账号被拉黑时）：
     * 标记禁用并真正卸载已安装的 Hook，避免已挂载的 Hook 继续执行。
     */
    public static synchronized void disableAllHooks() {
        allDisabled = true;
        for (BaseHookItem item : hookItems) {
            item.setEnable(false);
        }
        me.lengyu.qedge.utils.HookUtils.unhookAll();
    }

    public static boolean isAllDisabled() {
        return allDisabled;
    }

    public static synchronized <T extends BaseHookItem> List<T> getHookItemsByClass(Class<T> clazz) {
        List<T> result = new ArrayList<>();
        for (BaseHookItem item : hookItems) {
            if (clazz.isInstance(item)) {
                result.add(clazz.cast(item));
            }
        }
        return result;
    }
}