package me.lengyu.rbsh.engine

/**
 * Rust 解释器回调到 Android 端的宿主接口。
 *
 * JNI 侧可能在任意线程回调，实现方需自行保证线程安全。
 * 对应的 Rust 侧签名（Java_me_lengyu_rbsh_engine_NativeBsh_nativeCreate）会持有该接口的全局引用。
 */
interface BshHost {
    /** print / println 等标准输出，原样透传 */
    fun onOutput(text: String)

    /** 语法错误、运行时异常等错误信息 */
    fun onError(text: String)

    /** 脚本表达式的求值结果（非必需，可为空） */
    fun onResult(text: String)
}
