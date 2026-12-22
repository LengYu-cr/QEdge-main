package me.lengyu.qedge.utils.apng

import android.graphics.Bitmap
import android.graphics.Matrix
import android.media.Image
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.floor
import kotlin.math.min

/** 居中裁出正方形；本来就是正方形时原样返回，否则裁完回收自身 */
internal fun Bitmap.centerSquare(): Bitmap {
    val side = minOf(width, height)
    if (width == side && height == side) return this
    val out = Bitmap.createBitmap(this, (width - side) / 2, (height - side) / 2, side, side)
    if (out !== this) recycle()
    return out
}

/**
 * 视频 → APNG 转码，供动态头像直投链路（transfile fileType 22）使用。
 *
 * 用 MediaCodec 顺序解码整段视频，按固定时间间隔取真实帧（默认 10fps，最多 5 秒 / 50 帧），
 * 处理视频旋转元数据后交给 [ApngEncoder] 编码。头像展示尺寸有限，最长边压到 [MAX_SIDE]，
 * 避免生成几 MB 的 APNG 被服务端拒绝。
 */
internal object VideoToApng {

    private const val MAX_SIDE = 240
    private const val FPS = 10
    private const val FRAME_INTERVAL_MS = 1000 / FPS
    private const val MAX_DURATION_MS = 5000L
    private const val MAX_FRAMES = 50

    fun isVideo(file: File): Boolean {
        if (file.length() < 12) return false
        val head = ByteArray(12)
        file.inputStream().use { stream ->
            if (stream.read(head) != 12) return false
        }
        // MP4 / MOV / 3GP：偏移 4 起是 ftyp
        if (head[4] == 'f'.code.toByte() && head[5] == 't'.code.toByte() &&
            head[6] == 'y'.code.toByte() && head[7] == 'p'.code.toByte()
        ) return true
        // Matroska / WebM：1A 45 DF A3
        if (head[0] == 0x1A.toByte() && head[1] == 0x45.toByte() &&
            head[2] == 0xDF.toByte() && head[3] == 0xA3.toByte()
        ) return true
        // AVI：RIFF....AVI（RIFF 还可能是 WAV 等，必须校验 AVI 标记）
        if (head[0] == 'R'.code.toByte() && head[1] == 'I'.code.toByte() &&
            head[2] == 'F'.code.toByte() && head[3] == 'F'.code.toByte() &&
            head[8] == 'A'.code.toByte() && head[9] == 'V'.code.toByte() &&
            head[10] == 'I'.code.toByte()
        ) return true
        return false
    }

    /**
     * @param squareCrop true = 等比放大到短边撑满后居中裁成正方形；false = 保持原比例（QQ 端拉伸显示）
     */
    fun convert(video: File, apng: File, squareCrop: Boolean = false) {
        val frames = extractFrames(video, squareCrop)
        ApngEncoder.encode(apng, frames.width, frames.height, frames.delays) { frames.bitmaps[it] }
        frames.recycleAll()
    }

    internal class Extracted(val width: Int, val height: Int, val bitmaps: List<Bitmap>, val delays: IntArray) {
        fun recycleAll() = bitmaps.forEach { it.recycle() }
    }

    /**
     * 抽帧结果（缩放后的位图列表 + 每帧延时），供预览弹窗与 convert 共用。
     *
     * 用 MediaMetadataRetriever 一次性按比例取帧（OPTION_CLOSEST_SYNC 会跳到关键帧，
     * 这里用 OPTION_CLOSEST 且 setFrameAtTime 每次都会解码整段 GOP，逐帧解码开销很大）：
     * 实际做法是 getFramesAtIndex 批量取帧（API 28+），否则退回逐帧抽。
     * 失败（如视频本身只有 1 个关键帧/短片段）时退化为只取首帧。
     */
    /**
     * 抽帧结果（缩放后的位图列表 + 每帧延时），供预览弹窗与 convert 共用。
     *
     * 首选 [extractFramesWithCodec]：整段视频只解码一次，每个 100ms 刻度取一帧真实画面，
     * 不插值、不补帧。编解码器不支持时退回 [extractFramesWithRetriever]。
     */
    internal fun extractFrames(video: File, squareCrop: Boolean = false): Extracted {
        val byCodec = runCatching { extractFramesWithCodec(video, squareCrop) }
        if (byCodec.isSuccess) return byCodec.getOrThrow()
        return extractFramesWithRetriever(video, squareCrop)
    }

    /**
     * MediaExtractor + MediaCodec 顺序解码：每帧只解一次，不像 getFrameAtTime(OPTION_CLOSEST)
     * 那样每取一帧都要从关键帧重解整段 GOP。解码输出是 YUV_420_888，按目标尺寸最近邻采样
     * 直接转成 RGB 小图，再做旋转。
     */
    private fun extractFramesWithCodec(video: File, squareCrop: Boolean): Extracted {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(video.absolutePath)
            var trackIndex = -1
            var trackFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                if (f.getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true) {
                    trackIndex = i
                    trackFormat = f
                    break
                }
            }
            val format = trackFormat ?: throw IllegalStateException("没有视频轨道")
            val mime = format.getString(MediaFormat.KEY_MIME)!!
            if (!format.containsKey(MediaFormat.KEY_DURATION)) throw IllegalStateException("读取视频时长失败")
            val durationMs = format.getLong(MediaFormat.KEY_DURATION) / 1000
            if (durationMs <= 0) throw IllegalStateException("读取视频时长失败")
            // MediaFormat.KEY_ROTATE 是隐藏常量，轨道格式里的旋转元数据键名就是 "rotate"
            val rotation = if (format.containsKey("rotate")) format.getInteger("rotate") else 0

            val srcWidth = format.getInteger(MediaFormat.KEY_WIDTH)
            val srcHeight = format.getInteger(MediaFormat.KEY_HEIGHT)
            if (srcWidth <= 0 || srcHeight <= 0) throw IllegalStateException("视频尺寸异常")
            // 裁剪模式按短边定缩放（短边撑到 MAX_SIDE 后直接只采样中间正方形），拉伸模式按长边
            val refSide = if (squareCrop) minOf(srcWidth, srcHeight) else maxOf(srcWidth, srcHeight)
            val scale = minOf(1f, MAX_SIDE.toFloat() / refSide)
            val outWidth = (refSide * scale).toInt().coerceAtLeast(1)
            val outHeight = if (squareCrop) outWidth else (srcHeight * scale).toInt().coerceAtLeast(1)

            // 色彩元数据：决定范围展开与 601/709 矩阵；没有元数据时按最常见的有限范围 + BT.601
            val fullRange = format.containsKey(MediaFormat.KEY_COLOR_RANGE) &&
                format.getInteger(MediaFormat.KEY_COLOR_RANGE) == MediaFormat.COLOR_RANGE_FULL
            val bt709 = format.containsKey(MediaFormat.KEY_COLOR_STANDARD) &&
                format.getInteger(MediaFormat.KEY_COLOR_STANDARD) == MediaFormat.COLOR_STANDARD_BT709

            extractor.selectTrack(trackIndex)
            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            val totalMs = minOf(durationMs, MAX_DURATION_MS)
            val frameCount = (totalMs / FRAME_INTERVAL_MS).toInt().coerceIn(1, MAX_FRAMES)
            val delays = IntArray(frameCount) { FRAME_INTERVAL_MS }
            val intervalUs = FRAME_INTERVAL_MS * 1000L
            val bitmaps = ArrayList<Bitmap>(frameCount)
            var targetIdx = 0

            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            while (!outputDone && targetIdx < frameCount) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(10_000)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx) ?: throw IllegalStateException("输入缓冲区为空")
                        val size = extractor.readSampleData(inBuf, 0)
                        if (size < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(inIdx, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(info, 10_000)
                if (outIdx < 0) continue
                try {
                    val isConfigFrame = info.size == 0
                    if (!isConfigFrame) {
                        val pts = info.presentationTimeUs
                        // 取「时间点 >= 目标刻度」的第一帧作为该刻度的画面；低帧率视频同一帧
                        // 会覆盖多个刻度，必须 copy，ApngEncoder 用完会 recycle
                        var frame: Bitmap? = null
                        while (targetIdx < frameCount && pts >= targetIdx * intervalUs) {
                            if (frame == null) {
                                val image = codec.getOutputImage(outIdx)
                                    ?: throw IllegalStateException("视频帧格式不支持")
                                frame = applyRotation(
                                    yuvToScaledBitmap(image, outWidth, outHeight, fullRange, bt709, squareCrop),
                                    rotation
                                )
                            }
                            bitmaps.add(frame.copy(Bitmap.Config.ARGB_8888, false))
                            targetIdx++
                        }
                    }
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                } finally {
                    codec.releaseOutputBuffer(outIdx, false)
                }
            }
            if (bitmaps.isEmpty()) throw IllegalStateException("没有解出任何视频帧")
            // 视频提前结束（时长元数据偏大）时用最后一帧补齐，保持时间轴
            while (bitmaps.size < frameCount) bitmaps.add(bitmaps.last().copy(Bitmap.Config.ARGB_8888, false))
            // 正方形旋转后尺寸不变，不用交换
            val finalW = if (rotation % 180 != 0 && !squareCrop) outHeight else outWidth
            val finalH = if (rotation % 180 != 0 && !squareCrop) outWidth else outHeight
            return Extracted(finalW, finalH, bitmaps, delays)
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            extractor.release()
        }
    }

    /**
     * YUV_420_888 → RGB，并缩放到 outWidth×outHeight。
     *
     * - 双线性插值；缩小超过 2 倍时再加 2×2 超采样抗锯齿（单次双线性在 4 倍以上缩小时锯齿明显）
     * - 有限范围（16-235 / 16-240）按视频元数据展开到全范围，否则黑位发灰
     * - 色彩矩阵按视频是 BT.601 还是 BT.709 选择，用错会偏色
     * 只算目标像素数，开销与源分辨率无关。
     */
    private fun yuvToScaledBitmap(
        image: Image,
        outWidth: Int,
        outHeight: Int,
        fullRange: Boolean,
        bt709: Boolean,
        squareCrop: Boolean = false
    ): Bitmap {
        val planes = image.planes
        if (planes.size < 3) throw IllegalStateException("视频帧平面不足")
        val yBuf = planes[0].buffer
        val yRow = planes[0].rowStride
        val yPix = planes[0].pixelStride
        val uBuf = planes[1].buffer
        val uRow = planes[1].rowStride
        val uPix = planes[1].pixelStride
        val vBuf = planes[2].buffer
        val vRow = planes[2].rowStride
        val vPix = planes[2].pixelStride
        val srcWidth = image.width
        val srcHeight = image.height
        val cW = (srcWidth + 1) / 2
        val cH = (srcHeight + 1) / 2
        // 裁剪模式只采样中间正方形：把映射范围缩到短边，再居中偏移
        val mapW = if (squareCrop) minOf(srcWidth, srcHeight) else srcWidth
        val mapH = if (squareCrop) mapW else srcHeight
        val offX = (srcWidth - mapW) / 2f
        val offY = (srcHeight - mapH) / 2f

        fun sample(
            buf: ByteBuffer, row: Int, pix: Int,
            x0: Int, x1: Int, y0: Int, y1: Int, wx: Float, wy: Float
        ): Float {
            val a = (buf.get(y0 * row + x0 * pix).toInt() and 0xFF).toFloat()
            val b = (buf.get(y0 * row + x1 * pix).toInt() and 0xFF).toFloat()
            val c = (buf.get(y1 * row + x0 * pix).toInt() and 0xFF).toFloat()
            val d = (buf.get(y1 * row + x1 * pix).toInt() and 0xFF).toFloat()
            return (a + (b - a) * wx) * (1f - wy) + (c + (d - c) * wx) * wy
        }

        val factor = maxOf(mapW.toFloat() / outWidth, mapH.toFloat() / outHeight)
        val ss = if (factor > 2f) 2 else 1
        val ssOff = factor / 4f
        val yScale = if (fullRange) 1f else 255f / 219f
        val yOffset = if (fullRange) 0f else -16f * yScale
        val cScale = if (fullRange) 1f else 255f / 224f
        val kr = if (bt709) 1.5748f else 1.402f
        val kgU = if (bt709) 0.1873f else 0.344136f
        val kgV = if (bt709) 0.4681f else 0.714136f
        val kb = if (bt709) 1.8556f else 1.772f

        val bitmap = Bitmap.createBitmap(outWidth, outHeight, Bitmap.Config.ARGB_8888)
        val row = IntArray(outWidth)
        val fyList = FloatArray(ss)
        for (y in 0 until outHeight) {
            for (j in 0 until ss) {
                fyList[j] = (y + 0.5f) * mapH / outHeight - 0.5f + offY + (if (ss == 2) (if (j == 0) -ssOff else ssOff) else 0f)
            }
            for (x in 0 until outWidth) {
                var ySum = 0f
                var uSum = 0f
                var vSum = 0f
                var n = 0
                for (j in 0 until ss) {
                    val fy = fyList[j]
                    val sy0 = floor(fy).coerceIn(0f, (srcHeight - 1).toFloat()).toInt()
                    val sy1 = min(sy0 + 1, srcHeight - 1)
                    val wy = (fy - sy0).coerceIn(0f, 1f)
                    val cfy = fy / 2f
                    val cy0 = floor(cfy).coerceIn(0f, (cH - 1).toFloat()).toInt()
                    val cy1 = min(cy0 + 1, cH - 1)
                    val cwy = (cfy - cy0).coerceIn(0f, 1f)
                    for (i in 0 until ss) {
                        val fx = (x + 0.5f) * mapW / outWidth - 0.5f + offX + (if (ss == 2) (if (i == 0) -ssOff else ssOff) else 0f)
                        val sx0 = floor(fx).coerceIn(0f, (srcWidth - 1).toFloat()).toInt()
                        val sx1 = min(sx0 + 1, srcWidth - 1)
                        val wx = (fx - sx0).coerceIn(0f, 1f)
                        val cfx = fx / 2f
                        val cx0 = floor(cfx).coerceIn(0f, (cW - 1).toFloat()).toInt()
                        val cx1 = min(cx0 + 1, cW - 1)
                        val cwx = (cfx - cx0).coerceIn(0f, 1f)
                        ySum += sample(yBuf, yRow, yPix, sx0, sx1, sy0, sy1, wx, wy)
                        uSum += sample(uBuf, uRow, uPix, cx0, cx1, cy0, cy1, cwx, cwy)
                        vSum += sample(vBuf, vRow, vPix, cx0, cx1, cy0, cy1, cwx, cwy)
                        n++
                    }
                }
                val yv = ySum / n * yScale + yOffset
                val u = (uSum / n - 128f) * cScale
                val v = (vSum / n - 128f) * cScale
                val r = (yv + kr * v).toInt().coerceIn(0, 255)
                val g = (yv - kgU * u - kgV * v).toInt().coerceIn(0, 255)
                val b = (yv + kb * u).toInt().coerceIn(0, 255)
                row[x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
            bitmap.setPixels(row, 0, outWidth, 0, y, outWidth, 1)
        }
        return bitmap
    }

    /** 备用：MediaCodec 不可用时按关键帧采样 + 插值补帧（会有拖影，仅作兜底） */
    private fun extractFramesWithRetriever(video: File, squareCrop: Boolean): Extracted {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(video.absolutePath)
            val durationMs = retriever.extractMetadata(
                MediaMetadataRetriever.METADATA_KEY_DURATION
            )?.toLongOrNull() ?: 0L
            if (durationMs <= 0) throw IllegalStateException("读取视频时长失败")

            val rotation = retriever.extractMetadata(
                MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION
            )?.toIntOrNull() ?: 0

            val first = frameAt(retriever, 0L)
                ?: throw IllegalStateException("视频首帧解码失败")
            val firstFrame = applyRotation(first, rotation)
            val srcWidth = firstFrame.width
            val srcHeight = firstFrame.height
            if (srcWidth <= 0 || srcHeight <= 0) throw IllegalStateException("视频尺寸异常")

            // 裁剪模式按短边定缩放，缩完再居中裁正方形；拉伸模式按长边
            val refSide = if (squareCrop) minOf(srcWidth, srcHeight) else maxOf(srcWidth, srcHeight)
            val scale = minOf(1f, MAX_SIDE.toFloat() / refSide)
            val outWidth = (srcWidth * scale).toInt().coerceAtLeast(1)
            val outHeight = (srcHeight * scale).toInt().coerceAtLeast(1)

            val totalMs = minOf(durationMs, MAX_DURATION_MS)
            val frameCount = (totalMs / FRAME_INTERVAL_MS).toInt().coerceIn(1, MAX_FRAMES)
            val delays = IntArray(frameCount) { FRAME_INTERVAL_MS }

            val bitmaps = ArrayList<Bitmap>(frameCount)
            // 首帧缩放到统一尺寸（原来直接 copy 全尺寸首帧，和其他帧尺寸不一致）
            val firstScaled = scaleTo(firstFrame, outWidth, outHeight).let { if (squareCrop) it.centerSquare() else it }
            bitmaps.add(firstScaled.copy(Bitmap.Config.ARGB_8888, false))
            firstScaled.recycle()
            // 原有逻辑是逐帧 CLOSEST（每帧都从最近关键帧重解整段 GOP），50 帧要解 50 次 GOP，
            // 几百 KB 的视频也能跑几十秒。改成：先只取关键帧（OPTION_CLOSEST_SYNC 只解关键帧，
            // 快一个数量级），关键帧之间用前一帧复制/线性混合补足到 frameCount，避免再逐帧解码。
            val keyFrames = ArrayList<Bitmap>()
            runCatching {
                // 关键帧间隔未知，按 500ms 采样足够覆盖常见 GOP
                var t = 0L
                while (t < totalMs) {
                    val kf = retriever.getFrameAtTime(t * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    if (kf != null) {
                        val scaled = scaleTo(applyRotation(kf, rotation), outWidth, outHeight)
                            .let { if (squareCrop) it.centerSquare() else it }
                        // 重复的关键帧（采样点落在同一 GOP）跳过，减少后续插值重复
                        if (keyFrames.isEmpty() || !sameBitmap(keyFrames.last(), scaled)) keyFrames.add(scaled) else scaled.recycle()
                    }
                    t += 500L
                }
            }
            if (keyFrames.size <= 1) {
                // 只有 1 个关键帧（极短视频/单帧）：重复首帧补足，不耗时
                for (i in 1 until frameCount) bitmaps.add(bitmaps[0].copy(Bitmap.Config.ARGB_8888, false))
            } else {
                for (index in 1 until frameCount) {
                    val pos = index.toFloat() / (frameCount - 1) * (keyFrames.size - 1)
                    val lo = pos.toInt().coerceIn(0, keyFrames.size - 1)
                    val hi = (lo + 1).coerceAtMost(keyFrames.size - 1)
                    val frac = pos - lo
                    val a = keyFrames[lo]
                    val b = keyFrames[hi]
                    bitmaps.add(
                        if (lo == hi || frac < 0.001f) {
                            a.copy(Bitmap.Config.ARGB_8888, false)
                        } else {
                            val blend = Bitmap.createBitmap(a.width, a.height, Bitmap.Config.ARGB_8888)
                            val canvas = android.graphics.Canvas(blend)
                            val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
                            paint.alpha = 255
                            canvas.drawBitmap(a, 0f, 0f, paint)
                            paint.alpha = (frac * 255).toInt().coerceIn(0, 255)
                            canvas.drawBitmap(b, 0f, 0f, paint)
                            blend
                        }
                    )
                }
                keyFrames.forEach { runCatching { it.recycle() } }
            }
            val finalW = if (squareCrop) bitmaps[0].width else outWidth
            val finalH = if (squareCrop) bitmaps[0].height else outHeight
            return Extracted(finalW, finalH, bitmaps, delays)
        } finally {
            retriever.release()
        }
    }

    /** 粗略判断两张位图是否相同（关键帧去重用，抽样 64 个像素即可） */
    private fun sameBitmap(a: Bitmap, b: Bitmap): Boolean {
        if (a.width != b.width || a.height != b.height) return false
        val stepX = (a.width / 8).coerceAtLeast(1)
        val stepY = (a.height / 8).coerceAtLeast(1)
        for (y in 0 until a.height step stepY) {
            for (x in 0 until a.width step stepX) {
                if (a.getPixel(x, y) != b.getPixel(x, y)) return false
            }
        }
        return true
    }

    private fun scaleTo(frame: Bitmap, outWidth: Int, outHeight: Int): Bitmap =
        if (frame.width == outWidth && frame.height == outHeight) {
            frame
        } else {
            val scaled = Bitmap.createScaledBitmap(frame, outWidth, outHeight, true)
            if (scaled !== frame) frame.recycle()
            scaled
        }

    // 视频抽帧用 CLOSEST：每帧都从最近的关键帧解码，慢且每次都重新解 GOP；
    // 关键帧足够密时 CLOSEST_SYNC 快得多但会丢帧，这里保留 CLOSEST 的准确度，
    // 真正的提速靠减少帧数（见 MAX_FRAMES）。
    private fun frameAt(retriever: MediaMetadataRetriever, timeMs: Long): Bitmap? =
        retriever.getFrameAtTime(timeMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST)

    private fun applyRotation(bitmap: Bitmap, rotation: Int): Bitmap {
        val degrees = ((rotation % 360) + 360) % 360
        if (degrees == 0) return bitmap
        val matrix = Matrix()
        matrix.postRotate(degrees.toFloat())
        val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (rotated !== bitmap) bitmap.recycle()
        return rotated
    }
}
