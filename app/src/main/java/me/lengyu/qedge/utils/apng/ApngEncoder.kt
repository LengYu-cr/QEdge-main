package me.lengyu.qedge.utils.apng

import android.graphics.Bitmap
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.util.zip.CRC32
import java.util.zip.Deflater

/**
 * 极简 APNG 编码器：每帧都是整幅画面，blend=SOURCE、dispose=NONE。
 *
 * APNG 结构：IHDR → acTL → (fcTL + IDAT) → (fcTL + fdAT)* → IEND
 * 帧数据为 PNG 扫描线（filter=0 + 非预乘 RGBA），经 zlib 压缩后写入。
 */
internal object ApngEncoder {

    private val PNG_SIGNATURE = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
    )

    /**
     * 逐帧流式写出，避免把所有帧同时留在内存里。
     * [frameProvider] 返回的 Bitmap 会被回收，调用方不要复用。
     */
    fun encode(
        target: File,
        width: Int,
        height: Int,
        delaysMs: IntArray,
        frameProvider: (index: Int) -> Bitmap?
    ) {
        if (width <= 0 || height <= 0) throw IllegalStateException("APNG 尺寸异常")
        if (delaysMs.isEmpty()) throw IllegalStateException("APNG 没有可用帧")

        FileOutputStream(target).use { out ->
            out.write(PNG_SIGNATURE)
            writeChunk(out, "IHDR", u32(width) + u32(height) + byteArrayOf(8, 6, 0, 0, 0))
            writeChunk(out, "acTL", u32(delaysMs.size) + u32(0))

            var sequence = 0
            for (i in delaysMs.indices) {
                val frame = frameProvider(i)
                    ?: throw IllegalStateException("第 ${i + 1} 帧解码失败")
                val compressed = try {
                    deflate(scanlines(frame, width, height))
                } finally {
                    frame.recycle()
                }

                writeChunk(out, "fcTL", fctl(sequence++, width, height, delaysMs[i], 0, 0))
                if (i == 0) {
                    writeChunk(out, "IDAT", compressed)
                } else {
                    writeChunk(out, "fdAT", u32(sequence++) + compressed)
                }
            }
            writeChunk(out, "IEND", ByteArray(0))
        }
    }

    /** PNG 每行 = 1 字节 filter(0) + 非预乘 RGBA */
    private fun scanlines(bitmap: Bitmap, width: Int, height: Int): ByteArray {
        if (bitmap.width != width || bitmap.height != height) {
            throw IllegalStateException("帧尺寸与 APNG 画布不一致")
        }
        val rowSize = 1 + width * 4
        val out = ByteArray(rowSize * height)
        val pixels = IntArray(width)
        var pos = 0
        for (y in 0 until height) {
            out[pos++] = 0
            bitmap.getPixels(pixels, 0, width, 0, y, width, 1)
            for (x in 0 until width) {
                val color = pixels[x]
                val alpha = color ushr 24
                var r = (color shr 16) and 0xFF
                var g = (color shr 8) and 0xFF
                var b = color and 0xFF
                if (alpha == 0) {
                    r = 0
                    g = 0
                    b = 0
                } else if (alpha != 255) {
                    val k = 255f / alpha
                    r = (r * k).toInt().coerceAtMost(255)
                    g = (g * k).toInt().coerceAtMost(255)
                    b = (b * k).toInt().coerceAtMost(255)
                }
                out[pos++] = r.toByte()
                out[pos++] = g.toByte()
                out[pos++] = b.toByte()
                out[pos++] = alpha.toByte()
            }
        }
        return out
    }

    private fun deflate(data: ByteArray): ByteArray {
        val deflater = Deflater(Deflater.BEST_COMPRESSION)
        try {
            deflater.setInput(data)
            deflater.finish()
            val out = ByteArrayOutputStream(data.size / 3 + 64)
            val buffer = ByteArray(16 * 1024)
            while (!deflater.finished()) {
                out.write(buffer, 0, deflater.deflate(buffer))
            }
            return out.toByteArray()
        } finally {
            deflater.end()
        }
    }

    private fun writeChunk(out: OutputStream, type: String, data: ByteArray) {
        val typeBytes = type.toByteArray(Charsets.US_ASCII)
        out.write(u32(data.size))
        out.write(typeBytes)
        out.write(data)
        val crc = CRC32()
        crc.update(typeBytes)
        crc.update(data)
        out.write(u32(crc.value.toInt()))
    }

    private fun u32(value: Int): ByteArray = byteArrayOf(
        (value ushr 24).toByte(),
        (value ushr 16).toByte(),
        (value ushr 8).toByte(),
        value.toByte()
    )

    /** fcTL：序列号 + 尺寸 + 偏移 + 延时 + dispose/blend 操作 */
    private fun fctl(
        sequence: Int,
        width: Int,
        height: Int,
        delayMs: Int,
        dispose: Int,
        blend: Int
    ): ByteArray {
        val out = ByteArray(26)
        fun put32(offset: Int, value: Int) {
            out[offset] = (value ushr 24).toByte()
            out[offset + 1] = (value ushr 16).toByte()
            out[offset + 2] = (value ushr 8).toByte()
            out[offset + 3] = value.toByte()
        }

        fun put16(offset: Int, value: Int) {
            out[offset] = (value ushr 8).toByte()
            out[offset + 1] = value.toByte()
        }

        put32(0, sequence)
        put32(4, width)
        put32(8, height)
        put32(12, 0)
        put32(16, 0)
        put16(20, delayMs.coerceIn(1, 65535))
        put16(22, 1000)
        out[24] = dispose.toByte()
        out[25] = blend.toByte()
        return out
    }
}
