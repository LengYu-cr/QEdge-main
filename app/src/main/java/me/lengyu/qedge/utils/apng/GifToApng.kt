// android.graphics.Movie 已被标记废弃，但没有能逐帧取延时且不重采样的替代品，继续沿用
@file:Suppress("DEPRECATION")

package me.lengyu.qedge.utils.apng

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Movie
import java.io.File

/**
 * GIF → APNG 转码，供动态头像直投链路（transfile fileType 22）使用。
 *
 * GIF 帧由 [Movie] 逐帧渲染到透明画布，帧延时直接解析 GIF 的 GCE 块（不依赖 Movie 的时间轴），
 * 再由 [ApngEncoder] 编码成 APNG。不做有损重采样，避免丢动画帧。
 */
internal object GifToApng {

    // 防止超大 GIF 把宿主撑爆；超过上限时截帧/等比缩小
    private const val MAX_FRAMES = 120
    private const val MAX_SIDE = 1024

    fun isGif(file: File): Boolean {
        if (file.length() < 6) return false
        val head = ByteArray(6)
        file.inputStream().use { stream ->
            if (stream.read(head) != 6) return false
        }
        return head[0] == 'G'.code.toByte() && head[1] == 'I'.code.toByte() &&
            head[2] == 'F'.code.toByte() && head[3] == '8'.code.toByte() &&
            (head[4] == '7'.code.toByte() || head[4] == '9'.code.toByte()) &&
            head[5] == 'a'.code.toByte()
    }

    /** @param squareCrop true = 短边撑满后居中裁成正方形；false = 保持原比例 */
    fun convert(gif: File, apng: File, squareCrop: Boolean = false) {
        val bytes = gif.readBytes()
        val movie = Movie.decodeByteArray(bytes, 0, bytes.size)
            ?: throw IllegalStateException("GIF 解码失败")
        val srcWidth = movie.width()
        val srcHeight = movie.height()
        if (srcWidth <= 0 || srcHeight <= 0) throw IllegalStateException("GIF 尺寸异常")

        // 裁剪模式按短边定缩放（短边撑到 MAX_SIDE），缩完居中裁正方形；拉伸模式按长边
        val refSide = if (squareCrop) minOf(srcWidth, srcHeight) else maxOf(srcWidth, srcHeight)
        val scale = minOf(1f, MAX_SIDE.toFloat() / refSide)
        val fullWidth = (srcWidth * scale).toInt().coerceAtLeast(1)
        val fullHeight = (srcHeight * scale).toInt().coerceAtLeast(1)
        val outWidth = if (squareCrop) minOf(fullWidth, fullHeight) else fullWidth
        val outHeight = if (squareCrop) outWidth else fullHeight

        val duration = movie.duration()
        val parsed = readGifDelays(bytes)
        val delays = when {
            parsed.isNotEmpty() -> parsed
            duration > 0 -> IntArray((duration / 100).coerceAtLeast(1)) { 100 }
            else -> intArrayOf(100)
        }
        val frameCount = minOf(delays.size, MAX_FRAMES)
        if (frameCount <= 0) throw IllegalStateException("GIF 没有可用帧")

        val frameDelays = delays.copyOf(frameCount)
        var totalDelay = 0
        for (delay in frameDelays) totalDelay += delay
        if (totalDelay <= 0) totalDelay = frameCount * 100

        var elapsed = 0
        ApngEncoder.encode(apng, outWidth, outHeight, frameDelays) { index ->
            // GCE 累计时间按比例映射到 Movie 的时间轴，防止延时解析和帧时间轴不完全一致
            val time = if (duration > 0) {
                ((elapsed.toLong() * duration) / totalDelay).toInt().coerceIn(0, duration - 1)
            } else 0
            elapsed += frameDelays[index]
            renderFrame(movie, time, srcWidth, srcHeight, fullWidth, fullHeight)
                .let { if (squareCrop) it.centerSquare() else it }
        }
    }

    private fun renderFrame(
        movie: Movie,
        time: Int,
        srcWidth: Int,
        srcHeight: Int,
        outWidth: Int,
        outHeight: Int
    ): Bitmap {
        movie.setTime(time)
        val source = Bitmap.createBitmap(srcWidth, srcHeight, Bitmap.Config.ARGB_8888)
        movie.draw(Canvas(source), 0f, 0f)
        if (outWidth == srcWidth && outHeight == srcHeight) return source
        val scaled = Bitmap.createScaledBitmap(source, outWidth, outHeight, true)
        source.recycle()
        return scaled
    }

    /** 只走 GIF 块结构，取每帧 GCE 延时（毫秒），不做 LZW 解码 */
    private fun readGifDelays(data: ByteArray): IntArray {
        if (data.size < 13) return IntArray(0)
        fun u8(p: Int): Int = data[p].toInt() and 0xFF
        fun u16(p: Int): Int = u8(p) or (u8(p + 1) shl 8)
        fun skipSubBlocks(start: Int): Int {
            var p = start
            while (p < data.size) {
                val len = u8(p)
                p++
                if (len == 0) return p
                p += len
            }
            return p
        }

        val delays = ArrayList<Int>()
        var pendingDelay = -1
        var i = 13
        val packed = u8(10)
        if (packed and 0x80 != 0) i += 3 shl ((packed and 0x07) + 1)

        while (i + 1 < data.size) {
            when (u8(i)) {
                0x21 -> {
                    if (u8(i + 1) == 0xF9 && i + 7 < data.size) {
                        pendingDelay = u16(i + 4) * 10
                        i += 8
                    } else {
                        i = skipSubBlocks(i + 2)
                    }
                }

                0x2C -> {
                    if (i + 9 >= data.size) break
                    delays.add(if (pendingDelay > 0) pendingDelay else 100)
                    pendingDelay = -1
                    val localPacked = u8(i + 9)
                    i += 10
                    if (localPacked and 0x80 != 0) i += 3 shl ((localPacked and 0x07) + 1)
                    i += 1 // LZW minimum code size
                    i = skipSubBlocks(i)
                }

                0x3B -> break

                else -> i++
            }
        }
        return delays.toIntArray()
    }
}

/** 判断文件是否是 PNG 中的 APNG（含 acTL 块）：acTL 必须出现在第一个 IDAT 之前 */
internal fun isApngFile(file: File): Boolean {
    return runCatching {
        val bytes = file.readBytes()
        if (bytes.size < 33) return@runCatching false
        val sig = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        if (!bytes.copyOfRange(0, 8).contentEquals(sig)) return@runCatching false
        var off = 8
        while (off + 8 <= bytes.size) {
            val len = ((bytes[off].toInt() and 0xFF) shl 24) or
                ((bytes[off + 1].toInt() and 0xFF) shl 16) or
                ((bytes[off + 2].toInt() and 0xFF) shl 8) or
                (bytes[off + 3].toInt() and 0xFF)
            val type = String(bytes, off + 4, 4, Charsets.ISO_8859_1)
            if (type == "acTL") return@runCatching true
            if (type == "IDAT") return@runCatching false
            off += 12 + len
        }
        false
    }.getOrDefault(false)
}
