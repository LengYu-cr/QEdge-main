package me.lengyu.qedge.hook.item.profile

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Handler
import android.os.Looper
import me.lengyu.qedge.utils.LogUtils
import me.lengyu.qedge.utils.ReflectUtils
import me.lengyu.qedge.utils.Toasts
import me.lengyu.qedge.utils.apng.GifToApng
import me.lengyu.qedge.utils.apng.VideoToApng
import me.lengyu.qedge.utils.apng.centerSquare
import me.lengyu.qedge.utils.apng.isApngFile
import me.lengyu.qedge.utils.qq.QQCurrentEnv
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.File
import java.io.FileInputStream
import java.lang.reflect.Method

/**
 * 头像上传（QQ 端）三条管线，全部在后台线程执行，失败时 toast 提示：
 *  - [uploadDynamic]     APNG 原样直投 transfile（fileType 22），服务端绑定动态头像
 *  - [uploadZplan]       旧 ZPlan 管线，原样上传所选文件 + 640 方形封面
 *  - [uploadBigShield]   ZPlan 管线 + clipPercent 50，外显「上方形 + 下圆弧」的盾牌形
 *  - [uploadCircle]      ZPlan 管线 + clipPercent 99 + 方形画布，外显完整大圆
 */
internal object ZplanAvatarUpload {

    /** 头像上传大小上限：超过直接拒绝，不浪费转码时间（服务端传不上去） */
    const val MAX_UPLOAD_BYTES: Long = 5L * 1024 * 1024

    /** 超过这个大小只提醒不拦截：服务端可能拒绝 */
    const val WARN_UPLOAD_BYTES: Long = 2L * 1024 * 1024

    /** 文件超过 [MAX_UPLOAD_BYTES] 就删掉并抛异常，异常信息直接进 toast */
    private fun checkUploadSize(file: File, label: String) {
        val size = file.length()
        if (size > MAX_UPLOAD_BYTES) {
            file.delete()
            throw IllegalStateException(
                String.format("%s %.1f MB，超过 5MB 上限，无法上传", label, size / 1024f / 1024f)
            )
        }
        if (size > WARN_UPLOAD_BYTES) {
            Toasts.toast(
                String.format("%s %.1f MB，文件较大，可能上传失败或被服务器拒绝", label, size / 1024f / 1024f)
            )
        }
    }

    /**
     * 动态头像上传：APNG 原样直投 transfile（fileType 22），服务端绑定动态头像。
     * 成功链路：TransferRequest(mIsUp=true, mUniseq=0, mFileType=22,
     * mExtentionInfo=0005 00000000 001a + {"isFromXSJ":1,"NoPush":1}) →
     * ITransFileController.transferAsync → NearbyPeoplePhotoUploadProcessor
     * → handleTransFileZPlanImageOnSuccess（fileType 22=0x16 → c() 分支）。
     * 注意：APNG 文件必须原样上传，任何重编码都会丢动画帧。
     * file类分发只认 fileType 22/69-72 等，原生 DynamicUtils.g 的 36 落 OtherCondition
     * 分支被服务端拒（9001），勿改回。
     *
     * 预览窗用户确认后调用：把 uri 的字节暂存到缓存目录，避免 onConfirm 里 uri 授权过期，
     * 再转给 [uploadDynamicFile] 走原上传链路。
     */
    /** 非 1:1 素材的适配方式：STRETCH = 宽高各自拉伸铺满（QQ 官方做法），CROP = 等比放大后居中裁成正方形 */
    enum class AvatarFit { STRETCH, CROP }

    /** Zplan 头像的目标外显形状（边长均为普通头像直径 ÷ 0.85）：NORMAL = 上半方形、下半为普通头像大小的圆弧；SHIELD = 上方形下为边长的最大圆弧；CIRCLE = 完整大圆 */
    enum class ZplanAvatarShape { NORMAL, SHIELD, CIRCLE, SQUARE }

    fun uploadDynamic(uri: Uri, fit: AvatarFit = AvatarFit.STRETCH) {
        val app = resolveQQRuntime()
            ?: throw IllegalStateException("拿不到QQ运行时，请确认已在QQ内打开模块界面")
        val ctx = ReflectUtils.callMethod(app, "getApplication") as android.content.Context
        Thread {
            runCatching {
                val srcFile = File(ctx.cacheDir, "qedge_avatar_src_${System.currentTimeMillis()}")
                ctx.contentResolver.openInputStream(uri)?.use { input ->
                    srcFile.outputStream().use { input.copyTo(it) }
                } ?: throw IllegalStateException("读取所选文件失败")
                if (srcFile.length() == 0L) throw IllegalStateException("所选文件为空")
                uploadDynamicFile(ctx, app, srcFile, runCatching { ctx.contentResolver.getType(uri) }.getOrNull(), fit)
            }.onFailure {
                LogUtils.e("QuickActions", "directUpload failed: ${it.message}")
                Handler(Looper.getMainLooper()).post {
                    Toasts.toast("上传失败：" + (it.message ?: "未知错误"))
                }
            }
        }.start()
    }

    /** 已暂存到本地的动态头像文件 → APNG 转码/原样 → transfile 直投。失败抛异常。 */
    fun uploadDynamicFile(
        ctx: android.content.Context,
        app: Any,
        srcFile: File,
        mime: String?,
        fit: AvatarFit = AvatarFit.STRETCH
    ) {
        val loader = app.javaClass.classLoader!!
        val crop = fit == AvatarFit.CROP
        Toasts.toast("正在处理动态头像…")
        val apngFile = File(ctx.cacheDir, "qedge_avatar_dyn_${System.currentTimeMillis()}.png")
        when {
            GifToApng.isGif(srcFile) -> {
                Toasts.toast("检测到 GIF，开始转码为 APNG，完成后上传…")
                GifToApng.convert(srcFile, apngFile, crop)
                srcFile.delete()
            }

            mime?.startsWith("video/") == true || VideoToApng.isVideo(srcFile) -> {
                Toasts.toast("检测到视频，正在抽帧转为 APNG…")
                VideoToApng.convert(srcFile, apngFile, crop)
                srcFile.delete()
            }

            else -> {
                // 原样上传的文件在上传前就按大小拒绝
                checkUploadSize(srcFile, "所选文件")
                if (isAnimatedWebp(srcFile)) {
                    Toasts.toast("动态 WebP 在动态头像里不会动，建议改用 GIF 或 APNG（本次仍会原样上传）")
                }
                // 静态图裁剪模式：居中裁成正方形再存；APNG/动态 WebP 没法逐帧重编码，只能原样上传
                val cropped = if (crop && !isApngFile(srcFile) && !isAnimatedWebp(srcFile)) {
                    BitmapFactory.decodeFile(srcFile.absolutePath)?.centerSquare()
                } else null
                if (cropped != null) {
                    apngFile.outputStream().use { cropped.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    cropped.recycle()
                    srcFile.delete()
                } else if (!srcFile.renameTo(apngFile)) {
                    srcFile.copyTo(apngFile, overwrite = true)
                    srcFile.delete()
                }
            }
        }
        // GIF/视频转码后的 APNG 也可能超限
        checkUploadSize(apngFile, "转码后的 APNG")
        transfileZplanImage(loader, app, apngFile)
    }

    /** 判断 WebP 是否为动图：RIFF/WEBP 容器里出现 ANIM 块，或 VP8X 的 animation 标志位 */
    private fun isAnimatedWebp(file: File): Boolean {
        if (file.length() < 12) return false
        val head = ByteArray(minOf(file.length(), 4096L).toInt())
        file.inputStream().use { stream ->
            if (stream.read(head) < 12) return false
        }
        fun tagAt(offset: Int, tag: String): Boolean {
            if (offset + tag.length > head.size) return false
            for (i in tag.indices) {
                if (head[offset + i] != tag[i].code.toByte()) return false
            }
            return true
        }

        if (!tagAt(0, "RIFF") || !tagAt(8, "WEBP")) return false
        for (offset in 12..head.size - 4) {
            if (tagAt(offset, "ANIM")) return true
        }
        for (offset in 12..head.size - 9) {
            if (tagAt(offset, "VP8X") && (head[offset + 8].toInt() and 0x02) != 0) return true
        }
        return false
    }

    /** fileType 22 直投 transfile：文件原样上传并服务端绑定动态头像（链路说明见 [uploadDynamic] 注释） */
    private fun transfileZplanImage(loader: ClassLoader, app: Any, apngFile: File) {
        val reqCls = loader.loadClass("com.tencent.mobileqq.transfile.TransferRequest")
        val req = reqCls.getDeclaredConstructor().newInstance()
        fun setReq(name: String, v: Any) {
            // TransferRequest 的字段是 public 但可能被 R8 改名：依次试 原名 / declared / 去掉 m 前缀，
            // 全失败就抛出带字段名的错误，避免静默传一个没设值的请求上去
            val field = runCatching { reqCls.getField(name) }.getOrNull()
                ?: runCatching { reqCls.getDeclaredField(name) }.getOrNull()
                ?: runCatching {
                    val camel = name.removePrefix("m").replaceFirstChar { it.lowercaseChar() }
                    reqCls.getDeclaredField(camel)
                }.getOrNull()
                ?: throw IllegalStateException("TransferRequest 字段 $name 不存在（可能已被混淆）")
            field.isAccessible = true
            field.set(req, v)
        }
        setReq("mIsUp", true)
        setReq("mLocalPath", apngFile.absolutePath)
        setReq("mUniseq", 0L)
        setReq("mFileType", 22)
        val json = "{\"isFromXSJ\":1,\"NoPush\":1}".toByteArray(Charsets.UTF_8)
        val ext = byteArrayOf(0x00, 0x05, 0x00, 0x00, 0x00, 0x00, 0x00, 0x1a.toByte()) + json
        setReq("mExtentionInfo", ext)
        val itcCls = loader.loadClass("com.tencent.mobileqq.transfile.api.ITransFileController")
        val itc = app.javaClass.getMethod(
            "getRuntimeService", Class::class.java, String::class.java
        ).invoke(app, itcCls, "")
        itcCls.getMethod("transferAsync", reqCls).invoke(itc, req)
    }

    /**
     * 旧 ZPlan 专用管线：requestUploadAvatar 走
     * IZPlanAvatarUploadService（IRuntimeService，key="all"）：
     *   requestUploadAvatar(coverPath, apngPath, bgId, bgUrl, clipPercent, configId, callback)
     * 内部自动：① 传静态封面(filetype 0x16) ② 传 APNG(extinfo 携带类型2/bgId/clipPercent)
     * ③ 两次上传完成后 FaceUtil.setUploadZplanFinish + CardHandler.N4 通知服务端绑定头像。
     * 该管线本地全部成功，但服务端 dynamic 注册按账号灰度拒绝（Setting zplan fields
     * dynamic=0），仅灰度内账号可用；fileType 22 直投方案不受此限。
     */
    fun uploadZplan(uri: Uri) {
        val app = resolveQQRuntime()
            ?: throw IllegalStateException("拿不到QQ运行时，请确认已在QQ内打开模块界面")
        val loader = app.javaClass.classLoader!!
        Toasts.toast("正在上传Zplan头像…")
        Thread {
            runCatching {
                val ctx = ReflectUtils.callMethod(app, "getApplication") as android.content.Context
                val apngFile = File(ctx.cacheDir, "qedge_avatar_zplan_${System.currentTimeMillis()}.png")
                ctx.contentResolver.openInputStream(uri)?.use { input ->
                    apngFile.outputStream().use { input.copyTo(it) }
                } ?: throw IllegalStateException("读取所选文件失败")
                if (apngFile.length() == 0L) throw IllegalStateException("所选文件为空")
                checkUploadSize(apngFile, "所选文件")
                // 静态封面：640x640 PNG，保留透明通道
                val cover = decodeSquareSource(ctx, uri)
                val coverFile = File(ctx.cacheDir, "qedge_avatar_cover_${System.currentTimeMillis()}.png")
                coverFile.outputStream().use { cover.compress(Bitmap.CompressFormat.PNG, 100, it) }
                submitZplanUpload(
                    loader, app, coverFile, apngFile, clipPercent = 25,
                    tag = "zplan", label = "Zplan头像", notifySuccess = false
                )
            }.onFailure {
                LogUtils.e("QuickActions", "directUploadZplan failed: ${it.message}")
                Handler(Looper.getMainLooper()).post {
                    Toasts.toast("Zplan上传失败：" + (it.message ?: "未知错误"))
                }
            }
        }.start()
    }

    /**
     * Zplan 大盾牌头像：选图中心裁剪成方形后再放大 1.3 倍（只取中心约 77% 区域）作封面，
     * clipPercent = 50。此时显示端的 rect 高度正好是 H/2，与外显圆的直径对齐，
     * 外显就是「上半方形 + 下半圆弧」的盾牌形状。
     */
    fun uploadBigShield(uri: Uri) =
        uploadZplanCoverAvatar(uri, zoom = 1.3f, clipPercent = 50, tag = "big", label = "Zplan大盾牌头像")

    /**
     * Zplan 圆形头像：外显为完整大圆。
     *
     * QQ 端裁剪在 com.tencent.mobileqq.proavatar.transform.b（ZPlanOutBoundTransform）里，算法是
     * clipPath(rect ∪ circle)，两个参数都由图片尺寸和 clipPercent 决定：
     *   W/H = 第一张位图宽高，canvas = max(W,H) 的正方形，位图 1:1 画在 (0,0)
     *   圆 = 直径 (2H - W) 的圆，居中于 canvas
     *   rect = (0, 0, W, H * (1 - clipPercent/100))
     * 所以 clipPercent 越小，rect 越高 —— 上方就一直保持方形（盾牌形状就是这个 rect）。
     * 要让底部不被裁、只剩圆：clipPercent 取上限 99（100 会被判非法回落成 25），并且让 W == H，
     * 此时 rect 宽 = 圆直径 = canvas 宽，圆内切铺满整块画布，矩形只剩顶部 1% 的一条窄边。
     * 因此这里不做任何画布补偿，封面和底图都用正方形图。
     */
    fun uploadCircle(uri: Uri) =
        uploadZplanCoverAvatar(uri, zoom = 1.0f, clipPercent = 99, tag = "circle", label = "Zplan圆头像")

    /**
     * Zplan 正方形头像：clipPercent = 1（实测，0 会被显示端判非法回落）。
     * rect 高 = H×99%，视觉上即满正方形。
     */
    fun uploadSquare(uri: Uri) =
        uploadZplanCoverAvatar(uri, zoom = 1.0f, clipPercent = 1, tag = "square", label = "Zplan方形头像")

    /**
     * 自定义参数头像：clipPercent / zoom 由用户填写，用于排查显示端裁剪行为。
     * 实测 clipPercent=1 出正方形、50=盾牌、99=圆；参数语义见 [uploadCircle] 注释。
     */
    fun uploadCustom(uri: Uri, zoom: Float, clipPercent: Int) =
        uploadZplanCoverAvatar(uri, zoom, clipPercent, tag = "custom", label = "Zplan自定义头像")

    /**
     * Zplan 封面头像上传公共实现：640 方形 PNG 封面 → requestUploadAvatar(coverPath, apngPath,
     * bgId, bgUrl, clipPercent, configId, callback)。zoom > 1 时中心裁剪范围更小（圆内内容更大）。
     * apngPath 传所选文件：PNG 就是 PNG、APNG 就是 APNG，不做格式转换；
     * 只有当选中的图不是正方形时才按中心裁成正方形（[prepareZplanImage]，全分辨率），
     * 因为显示端要求 W == H 才能裁出铺满的大圆。
     */
    private fun uploadZplanCoverAvatar(
        uri: Uri,
        zoom: Float,
        clipPercent: Int,
        tag: String,
        label: String
    ) {
        val app = resolveQQRuntime()
            ?: throw IllegalStateException("拿不到QQ运行时，请确认已在QQ内打开模块界面")
        val loader = app.javaClass.classLoader!!
        Toasts.toast("正在上传${label}…")
        Thread {
            runCatching {
                val ctx = ReflectUtils.callMethod(app, "getApplication") as android.content.Context
                // 裁剪 + 640x640，PNG 保留透明通道
                val square = decodeCenterSquare640(ctx, uri, zoom)
                val coverFile = File(ctx.cacheDir, "qedge_avatar_${tag}_${System.currentTimeMillis()}.png")
                coverFile.outputStream().use {
                    square.compress(Bitmap.CompressFormat.PNG, 100, it)
                }
                // 所选文件原样拷贝（不转码），非正方形时中心裁成正方形
                val srcFile = File(
                    ctx.cacheDir,
                    "qedge_avatar_${tag}_src_${System.currentTimeMillis()}.${detectFormat(uri, ctx).ext}"
                )
                ctx.contentResolver.openInputStream(uri)?.use { input ->
                    srcFile.outputStream().use { input.copyTo(it) }
                } ?: throw IllegalStateException("读取所选文件失败")
                if (srcFile.length() == 0L) throw IllegalStateException("所选文件为空")
                checkUploadSize(srcFile, "所选文件")
                val apngFile = prepareZplanImage(srcFile, clipPercent, ctx, tag)
                submitZplanUpload(loader, app, coverFile, apngFile, clipPercent, tag, label)
            }.onFailure {
                LogUtils.e("QuickActions", "uploadZplanCoverAvatar($tag) failed: ${it.message}")
                Handler(Looper.getMainLooper()).post {
                    Toasts.toast("${label}上传失败：" + (it.message ?: "未知错误"))
                }
            }
        }.start()
    }

    /**
     * Zplan 上传服务的候选类名。QQ 在版本之间搬过包（`zplan.protocol.api` → `zplan.avatar.api`，
     * 9.3.95 之前用前者会 NoClassDefFoundError），按顺序尝试，全部失败时报出尝试过的名字。
     */
    private val zplanUploadServiceNames = listOf(
        "com.tencent.mobileqq.zplan.avatar.api.IZPlanAvatarUploadService",
        "com.tencent.mobileqq.zplan.protocol.api.IZPlanAvatarUploadService",
        "com.tencent.mobileqq.zplan.api.IZPlanAvatarUploadService"
    )

    /**
     * 提交 Zplan 头像上传：
     * requestUploadAvatar(coverPath, apngPath, bgId, bgUrl, clipPercent, configId, callback)。
     * 类名走候选列表、方法走签名匹配，QQ 混淆或搬包时不至于直接失效。
     */
    private fun submitZplanUpload(
        loader: ClassLoader,
        app: Any,
        coverFile: File,
        apngFile: File,
        clipPercent: Int,
        tag: String,
        label: String,
        notifySuccess: Boolean = true
    ) {
        val svcCls = zplanUploadServiceNames.firstNotNullOfOrNull {
            runCatching { loader.loadClass(it) }.getOrNull()
        } ?: throw IllegalStateException(
            "找不到 ZplanAvatarUploadService，已尝试：${zplanUploadServiceNames.joinToString()}"
        )
        val svc = app.javaClass.getMethod("getRuntimeService", Class::class.java, String::class.java)
            .invoke(app, svcCls, "all")
            ?: throw IllegalStateException("ZplanAvatarUploadService 未注册（非 IRuntimeService 或未初始化）")
        // callback 是 kotlin Function1<Result<*>, Unit>，模块侧用动态代理桥接
        val f1Cls = loader.loadClass("kotlin.jvm.functions.Function1")
        val callback = java.lang.reflect.Proxy.newProxyInstance(loader, arrayOf(f1Cls)) { _, _, args ->
            val result = args?.getOrNull(0)
            val ok = result != null && !result.toString().contains("Failure", ignoreCase = true)
            if (ok && !notifySuccess) return@newProxyInstance null
            Handler(Looper.getMainLooper()).post {
                if (ok) Toasts.toast("${label}上传完成")
                else Toasts.toast("${label}上传失败：$result")
            }
            null
        }
        val method = findUploadAvatarMethod(svcCls, f1Cls)
        method.invoke(svc, coverFile.absolutePath, apngFile.absolutePath, 0, "", clipPercent, "", callback)
    }

    /**
     * 定位 requestUploadAvatar：先按名字 + 7 参签名，名字对不上时退回「唯一一个 7 参、末位是
     * kotlin Function1 的方法」。这样即使 QQ 把方法名混淆掉，只要签名没变仍然调得通。
     */
    private fun findUploadAvatarMethod(svcCls: Class<*>, f1Cls: Class<*>): Method {
        val bySignature = svcCls.methods.filter { m ->
            m.parameterCount == 7 && m.parameterTypes[6].let {
                it == f1Cls || it.isAssignableFrom(f1Cls) || f1Cls.isAssignableFrom(it)
            }
        }
        bySignature.firstOrNull { it.name == "requestUploadAvatar" }?.let { return it }
        if (bySignature.size == 1) return bySignature[0]
        throw IllegalStateException(
            "找不到 requestUploadAvatar（按签名匹配到 ${bySignature.size} 个：" +
                "${bySignature.joinToString { it.name }}）"
        )
    }

    /** 图片格式：只用于决定处理方式和容器类型，不看 MIME/扩展名（相册给的 MIME 经常不准） */
    private enum class ImageFormat(val ext: String) {
        PNG("png"), JPEG("jpg"), WEBP("webp"), GIF("gif"), OTHER("png")
    }

    /**
     * 准备上传图：一次解码、中心裁成正方形、顶部留透明带遮掉裁剪矩形，只重编码一次。
     *
     * 1) 正方形：显示端圆直径 = 2H - W，只有 W == H 时圆才铺满画布；非正方形按中心裁成正方形，
     *    全分辨率、不缩放。
     * 2) 裁圆（clipPercent ≥ 95 的窄带场景，即圆形头像）：显示端 rect = (0, 0, W, H * (1 - clipPercent/100))
     *    会在圆外画一条全宽横线，参数改不了。改成图片自己先裁成圆形（圆外全透明）再上传——
     *    横线只会落在圆内有内容的区域，圆外全透明 → 没有圆外横线，也不需要顶部留白平移。
     *    圆外透明必须 PNG 容器（JPEG 没 alpha），像素无损（quality 100、尺寸不变）。
     * 3) 非窄带场景（普通/盾牌/方形 cp ≤ 95）：只做中心裁正方形，行为与从前一致。
     * 4) APNG/GIF 是逐帧容器，裁切必须重编码每一帧，做不到无损，原样返回。
     */
    private fun prepareZplanImage(
        src: File,
        clipPercent: Int,
        ctx: android.content.Context,
        tag: String
    ): File {
        val format = detectFormat(src)
        if (format == ImageFormat.PNG && isApngFile(src)) {
            LogUtils.w("QuickActions", "APNG 是逐帧容器，无法无损裁切/加透明带，原样上传")
            return src
        }
        if (format != ImageFormat.PNG && format != ImageFormat.JPEG) {
            LogUtils.w("QuickActions", "格式 ${format.ext} 不支持无损处理，原样上传")
            return src
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(src.absolutePath, bounds)
        val w = bounds.outWidth
        val h = bounds.outHeight
        if (w <= 0 || h <= 0) return src
        val side = minOf(w, h)
        // 窄带场景（cp ≥ 95，圆形头像）才动图；其他形状保持原裁剪行为
        val circleClip = 1f - clipPercent / 100f <= 0.05f
        if (!circleClip && w == h) return src // 不用裁也不用动，一个字节都不动
        // 全分辨率解码：不设 inSampleSize，避免任何缩放
        val bmp = BitmapFactory.decodeFile(
            src.absolutePath,
            BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
        ) ?: return src
        val left = (w - side) / 2
        val top = (h - side) / 2
        val srcRect = Rect(left, top, left + side, top + side)
        val dstRect = Rect(0, 0, side, side)
        val outPng = circleClip || format == ImageFormat.PNG
        val out = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        if (circleClip) {
            // 圆形蒙版：圆内保留原图、圆外透明，抗锯齿边缘
            val cx = side / 2f
            val mask = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF000000.toInt() }
            canvas.drawCircle(cx, cx, cx, mask)
            val xfer = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
            }
            canvas.drawBitmap(bmp, srcRect, dstRect, xfer)
        } else {
            canvas.drawBitmap(bmp, srcRect, dstRect, null)
        }
        bmp.recycle()
        val file = File(
            ctx.cacheDir,
            "qedge_avatar_${tag}_up_${System.currentTimeMillis()}.${if (outPng) "png" else "jpg"}"
        )
        file.outputStream().use {
            out.compress(if (outPng) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 100, it)
        }
        out.recycle()
        src.delete()
        return file
    }

    private val pngSignature = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
    )

    /** 按文件头识别真实格式 */
    private fun detectFormat(src: File): ImageFormat {
        val head = ByteArray(12)
        val n = FileInputStream(src).use { it.read(head) }
        return formatOfHead(head, n)
    }

    private fun formatOfHead(head: ByteArray, n: Int): ImageFormat = when {
        n >= 8 && head.copyOf(8).contentEquals(pngSignature) -> ImageFormat.PNG
        n >= 3 && head[0] == 0xFF.toByte() && head[1] == 0xD8.toByte() && head[2] == 0xFF.toByte() -> ImageFormat.JPEG
        n >= 12 && String(head, 0, 4, Charsets.US_ASCII) == "RIFF" &&
            String(head, 8, 4, Charsets.US_ASCII) == "WEBP" -> ImageFormat.WEBP
        n >= 4 && String(head, 0, 4, Charsets.US_ASCII) == "GIF8" -> ImageFormat.GIF
        else -> ImageFormat.OTHER
    }

    /** 上传文件命名用的格式（PNG/APNG 都写 .png） */
    private fun detectFormat(uri: Uri, ctx: android.content.Context): ImageFormat {
        val head = ByteArray(12)
        val n = ctx.contentResolver.openInputStream(uri)?.use { it.read(head) } ?: return ImageFormat.OTHER
        return formatOfHead(head, n)
    }

    /** PNG 里是否含 acTL 块（即 APNG）。其它格式一律 false。 */
    private fun isApngFile(src: File): Boolean {
        val head = ByteArray(8)
        val matched = FileInputStream(src).use { it.read(head) == 8 && head.contentEquals(pngSignature) }
        if (!matched) return false
        return try {
            DataInputStream(BufferedInputStream(FileInputStream(src))).use { input ->
                input.read(ByteArray(8))
                var apng = false
                while (true) {
                    val len = input.readInt()
                    val type = ByteArray(4)
                    if (input.read(type) != 4) break
                    val name = String(type, Charsets.US_ASCII)
                    if (name == "acTL") {
                        apng = true
                        break
                    }
                    if (name == "IDAT" || name == "IEND") break
                    var skip = len.toLong() + 4 // data + crc
                    while (skip > 0) {
                        val s = input.skip(skip)
                        if (s <= 0) break
                        skip -= s
                    }
                }
                apng
            }
        } catch (t: Throwable) {
            false
        }
    }

    /**
     * 解码选中的图片/视频帧并中心裁剪缩放为 640x640 方形位图。
     * zoom > 1 时只取中心 1/zoom 区域的方形再放大到 640，头像圆内内容比整图铺满更大。
     */
    private fun decodeCenterSquare640(
        ctx: android.content.Context,
        uri: Uri,
        zoom: Float = 1f
    ): Bitmap {
        val mime = ctx.contentResolver.getType(uri) ?: ""
        val src = if (mime.startsWith("video/")) {
            val mmr = MediaMetadataRetriever()
            try {
                mmr.setDataSource(ctx, uri)
                mmr.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: throw IllegalStateException("视频抽帧失败")
            } finally {
                mmr.release()
            }
        } else {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            val sample = maxOf(1, maxOf(bounds.outWidth, bounds.outHeight) / 1280)
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                // 显式 ARGB_8888：带 alpha 的 PNG 解码后透明通道不丢
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            ctx.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, opts)
            } ?: throw IllegalStateException("读取所选文件失败")
        }
        val side = (minOf(src.width, src.height) / zoom).toInt().coerceAtLeast(1)
        val square = Bitmap.createBitmap(
            src, (src.width - side) / 2, (src.height - side) / 2, side, side
        )
        if (square !== src) src.recycle()
        // 缩放到 640 并落到 ARGB_8888 透明画布：透明像素保持全透明，PNG 才会写成 colorType=6
        val out = Bitmap.createBitmap(0x280, 0x280, Bitmap.Config.ARGB_8888)
        Canvas(out).drawBitmap(
            square, null,
            Rect(0, 0, 0x280, 0x280),
            Paint(Paint.FILTER_BITMAP_FLAG)
        )
        square.recycle()
        return out
    }

    /** QQ 运行时解析：QQCurrentEnv 走 MobileQQ 静态初始化会挂，退化为从 ActivityThread 枚举 Activity 拿 */
    private fun resolveQQRuntime(): Any? {
        runCatching { QQCurrentEnv.getQQAppInterface() }.getOrNull()?.let { return it }
        return runCatching {
            val at = Class.forName("android.app.ActivityThread")
                .getDeclaredMethod("currentActivityThread").invoke(null) ?: return null
            val records = ReflectUtils.getFieldValue(at, "mActivities") as? Map<*, *> ?: return null
            for (record in records.values) {
                val activity = record?.let {
                    ReflectUtils.getFieldValue(it, "activity") as? android.app.Activity
                } ?: continue
                // 只要 QQ 自己的 Activity，模块自身的界面跳过
                if (!activity.javaClass.name.startsWith("com.tencent.mobileqq")) continue
                val runtime = runCatching {
                    activity.javaClass.getMethod("getAppRuntime").invoke(activity)
                }.getOrNull()
                if (runtime != null) return runtime
            }
            null
        }.getOrNull()
    }

    /** 图片直接解码；视频用系统 MediaMetadataRetriever 取首帧（纯框架能力，不依赖QQ组件） */
    private fun decodeSquareSource(ctx: android.content.Context, uri: Uri): Bitmap {
        val mime = ctx.contentResolver.getType(uri) ?: ""
        val src = if (mime.startsWith("video/")) {
            val mmr = MediaMetadataRetriever()
            try {
                mmr.setDataSource(ctx, uri)
                mmr.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: throw IllegalStateException("视频抽帧失败")
            } finally {
                mmr.release()
            }
        } else {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            val sample = maxOf(1, maxOf(bounds.outWidth, bounds.outHeight) / 1280)
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            ctx.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, opts)
            } ?: throw IllegalStateException("读取所选文件失败")
        }
        return toSquareCover(src)
    }

    /** 合成 640x640 封面：保留透明通道（PNG），按比例缩放居中，与动画层（宽/高贴满 + 居中）的显示布局一致 */
    private fun toSquareCover(src: Bitmap): Bitmap {
        val size = 0x280
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val scale = size.toFloat() / maxOf(src.width, src.height)
        val matrix = Matrix()
        matrix.setScale(scale, scale)
        matrix.postTranslate((size - src.width * scale) / 2f, (size - src.height * scale) / 2f)
        canvas.drawBitmap(src, matrix, null)
        src.recycle()
        return out
    }
}
