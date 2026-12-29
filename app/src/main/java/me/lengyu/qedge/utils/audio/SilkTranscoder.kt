package me.lengyu.qedge.utils.audio

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import me.lengyu.qedge.utils.LogUtils
import me.lengyu.qedge.utils.ReflectUtils
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * 本地音频 → SILK 转码（mp3/m4a/aac/wav 等系统解码器支持的格式），不依赖外网接口：
 * 1. MediaExtractor + MediaCodec 解码出 PCM（framework 自带，零依赖）
 * 2. 声道混合 + 线性插值重采样到 16kHz mono 16bit（QQ SilkEncoder 的固定输入参数 init(16000,16000,1)）
 * 3. 反射 QQ 自带的 guild feed pipeline SilkEncoder 编码：构造时内部 new SilkCodecWrapper
 *    自动加载 codecsilk so（UnsatisfiedLinkError 的解法），三个方法按签名匹配——
 *    该类方法名是混淆的（b/c/d），一个名字都不硬编码，只依赖未混淆的类名和签名
 * 4. 拼 silk v3 文件头 #!SILK_V3 + 0xFF 0xFF 结束符（输出已带头则不重复拼）
 */
object SilkTranscoder {
    private const val TAG = "SilkTranscoder"
    private const val TARGET_RATE = 16000
    /** silk codec（可读类名，稳定）：init(i,i2,i3) → SilkEncoderNew(i,i2) 按参数建编码器 */
    private const val WRAPPER_CLASS = "com.tencent.mobileqq.utils.SilkCodecWrapper"
    private val MAGIC = "#!SILK_V3".toByteArray(Charsets.US_ASCII)
    private val TERMINATOR = byteArrayOf(0xFF.toByte(), 0xFF.toByte())
    /**
     * QQ 播放器校验文件头时从 offset 1 读魔数（QLog: isSilkFileHead headString=!SILK_V3），
     * 要求开头有 0x02 前缀——裸 #!SILK_V3 会被判 fsType=-1 走 amr 播放器秒停。
     * 这个前缀就是 MsgTool.isSilkFile 认的第二种格式。
     */
    private val QQ_PREFIX = byteArrayOf(0x02)

    private class PcmData(val data: ByteArray, val rate: Int, val channels: Int, val encoding: Int)

    /** 转码一个音频文件为同目录同名 .silk，成功返回输出文件，失败 null。targetRate：8000/16000/24000 */
    @JvmStatic
    @JvmOverloads
    fun transcode(src: File, targetRate: Int = TARGET_RATE): File? {
        if (!src.exists() || src.length() == 0L) return null
        val pcm = decodeToPcm(src) ?: return null
        val resampled = toTargetPcm(pcm, targetRate)
        if (resampled.isEmpty()) return null
        val raw = encodeSilk(resampled, targetRate) ?: return null
        if (raw.isEmpty()) return null
        // 腾讯格式实锤（good.silk 108 帧走完全文件验证）：0x02 + #!SILK_V3 之后每帧是
        // [u16le 长度][帧负载]，无裸帧。encodeSilk 已按帧加好长度头。
        // 首帧 TOC 在 2 字节长度头之后（bit7-6=采样率枚举），只做健全性检查，异常也照发并告警。
        val frames = raw
        if (frames.size < 3 || (frames[2].toInt() and 0xC0) !in intArrayOf(0x00, 0x40, 0x80, 0xC0)) {
            LogUtils.e(TAG, "首帧 TOC 异常（head=${hexOf(raw, 16)}），仍按原样输出")
        }
        // 输出已带 #!SILK_V3（上游封装过）就不重复拼；否则拼 QQ 认的 0x02 前缀完整头
        val headed = frames.size >= MAGIC.size && MAGIC.indices.all { frames[it] == MAGIC[it] }
        val body = if (headed) frames else QQ_PREFIX + MAGIC + frames + TERMINATOR
        val out = File(src.parentFile, src.nameWithoutExtension + ".silk")
        return try {
            out.writeBytes(body)
            out
        } catch (t: Throwable) {
            LogUtils.e(TAG, "transcode write failed: $t")
            null
        }
    }

    private fun hexOf(data: ByteArray, max: Int): String {
        val n = minOf(max, data.size)
        val sb = StringBuilder(n * 2)
        for (i in 0 until n) sb.append(String.format("%02X", data[i]))
        return sb.toString()
    }

    /** MediaCodec 解码任意系统支持的音频格式 → PCM */
    private fun decodeToPcm(src: File): PcmData? {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(src.absolutePath)
            var trackIndex = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                if (f.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) {
                    trackIndex = i
                    format = f
                    break
                }
            }
            if (trackIndex < 0 || format == null) {
                LogUtils.e(TAG, "decode: no audio track in ${src.name}")
                return null
            }
            extractor.selectTrack(trackIndex)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: return null
            val codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()
            try {
                val rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                val channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                val encoding = if (format.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                    format.getInteger(MediaFormat.KEY_PCM_ENCODING)
                } else {
                    AudioFormat.ENCODING_PCM_16BIT
                }
                val out = ByteArrayOutputStream()
                val info = MediaCodec.BufferInfo()
                var inputDone = false
                var outputDone = false
                while (!outputDone) {
                    if (!inputDone) {
                        val inIndex = codec.dequeueInputBuffer(10_000)
                        if (inIndex >= 0) {
                            val inBuf = codec.getInputBuffer(inIndex)!!
                            val sampleSize = extractor.readSampleData(inBuf, 0)
                            if (sampleSize < 0) {
                                codec.queueInputBuffer(inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                codec.queueInputBuffer(inIndex, 0, sampleSize, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }
                    val outIndex = codec.dequeueOutputBuffer(info, 10_000)
                    when {
                        outIndex >= 0 -> {
                            if (info.size > 0) {
                                val buf = codec.getOutputBuffer(outIndex)!!
                                buf.position(info.offset)
                                buf.limit(info.offset + info.size)
                                val bytes = ByteArray(info.size)
                                buf.get(bytes)
                                out.write(bytes)
                            }
                            codec.releaseOutputBuffer(outIndex, false)
                            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                        }
                        outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> Unit
                    }
                }
                PcmData(out.toByteArray(), rate, channels, encoding)
            } finally {
                runCatching { codec.stop() }
                codec.release()
            }
        } catch (t: Throwable) {
            LogUtils.e(TAG, "decode failed: $t")
            null
        } finally {
            extractor.release()
        }
    }

    /** 声道混合成单声道 + 线性插值重采样到 targetRate，输出 16bit little-endian */
    private fun toTargetPcm(pcm: PcmData, targetRate: Int): ByteArray {
        val samples = when (pcm.encoding) {
            AudioFormat.ENCODING_PCM_FLOAT -> {
                val floats = FloatArray(pcm.data.size / 4)
                ByteBuffer.wrap(pcm.data).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(floats)
                monoOf(floats, pcm.channels).map {
                    (it.coerceIn(-1f, 1f) * 32767f).toInt()
                }.toIntArray()
            }
            else -> {
                val shorts = ShortArray(pcm.data.size / 2)
                ByteBuffer.wrap(pcm.data).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(shorts)
                val ints = IntArray(shorts.size) { shorts[it].toInt() }
                monoOf(ints, pcm.channels)
            }
        }
        if (samples.isEmpty()) return ByteArray(0)
        val target = if (pcm.rate == targetRate) samples else resample(samples, pcm.rate, targetRate)
        val bb = ByteBuffer.allocate(target.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        target.forEach { bb.putShort(it.coerceIn(-32768, 32767).toShort()) }
        return bb.array()
    }

    /** 多声道按帧平均成单声道（Int 累加避免 short 相加溢出） */
    private fun monoOf(data: IntArray, channels: Int): IntArray {
        if (channels <= 1) return data
        val frames = data.size / channels
        return IntArray(frames) { f ->
            var sum = 0
            for (c in 0 until channels) sum += data[f * channels + c]
            sum / channels
        }
    }

    private fun monoOf(data: FloatArray, channels: Int): FloatArray {
        if (channels <= 1) return data
        val frames = data.size / channels
        return FloatArray(frames) { f ->
            var sum = 0f
            for (c in 0 until channels) sum += data[f * channels + c]
            sum / channels
        }
    }

    /** 线性插值重采样（srcRate → dstRate），输入 16bit 样本 */
    private fun resample(samples: IntArray, srcRate: Int, dstRate: Int): IntArray {
        if (srcRate <= 0 || dstRate <= 0 || samples.isEmpty()) return samples
        val ratio = srcRate.toDouble() / dstRate
        // 只用比例公式：另一个上限项 samples.size * dstRate 会 Int 溢出（长音频），溢出成负后整个重采样被跳过
        val outLen = (samples.size / ratio).toInt() + 1
        if (outLen <= 0) return samples
        val out = IntArray(outLen)
        val last = samples.size - 1
        for (i in 0 until outLen) {
            val pos = i * ratio
            val i0 = pos.toInt().coerceIn(0, last)
            val i1 = if (i0 >= last) last else i0 + 1
            val frac = pos - i0
            out[i] = (samples[i0] * (1.0 - frac) + samples[i1] * frac).toInt()
        }
        return out
    }

    /**
     * 直接调 SilkCodecWrapper.encode(handle, in, out, len) 做 native 同步编码：
     *   构造 wrapper → init(rate, rate, 1)（SilkEncoderNew(rate, rate) 按参数建编码器）
     *   → 按 perFrameSize 整帧喂 → release。
     *
     * 不走 QQ 的 b 处理链 + PipedInputStream process 流程：那条路 8k 要 7.7s、16k 要 17s
     * （1600+ 次 process × 管道锁开销），全程占脚本闸门直接把 QQ 卡死；encode 直调无管道无锁。
     * 每帧输出按腾讯文件格式补 [u16le 长度] 前缀——QQ silk 文件就是
     * 0x02 + #!SILK_V3 + 重复的 [u16le][帧]（good.silk 108 帧遍历实证），裸帧会被播放器
     * 当长度解析直接崩。
     * 尾部不足一帧（<20ms）的残样与 QQ 的 pipe 行为一致，直接丢弃；无 native flush。
     */
    private fun encodeSilk(pcm: ByteArray, targetRate: Int): ByteArray? {
        return try {
            val loader = ReflectUtils.hostClassLoader
            val wrapperCls = loader.loadClass(WRAPPER_CLASS)
            val context = me.lengyu.qedge.utils.HostInfo.getContext()
                ?: error("host context unavailable")

            val wrapper = wrapperCls
                .getDeclaredConstructor(android.content.Context::class.java)
                .newInstance(context)
            val init = wrapperCls.getMethod(
                "init", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType
            )
            val release = wrapperCls.getMethod("release")
            // encode(handle, in, out, inLen) → 输出裸帧字节数（未混淆方法名，反编译确认）
            val encode = wrapperCls.getMethod(
                "encode", ByteArray::class.java, ByteArray::class.java, Int::class.javaPrimitiveType
            )
            init.invoke(wrapper, targetRate, targetRate, 1)
            try {
                // perFrameSize：每帧 PCM 字节数（8k→320 实测），protected 字段在基类链上、
                // 名字未混淆，沿父类找
                var cls: Class<*>? = wrapperCls
                var pfField: java.lang.reflect.Field? = null
                while (cls != null && pfField == null) {
                    pfField = cls.declaredFields.firstOrNull { it.name == "perFrameSize" }
                    cls = cls.superclass
                }
                pfField ?: error("perFrameSize field not found")
                pfField.isAccessible = true
                val perFrame = pfField.getInt(wrapper)
                if (perFrame <= 0) error("bad perFrameSize=$perFrame")

                val inBuf = ByteArray(perFrame)
                val outBuf = ByteArray(perFrame)
                val out = ByteArrayOutputStream()
                var off = 0
                while (off + perFrame <= pcm.size) {
                    System.arraycopy(pcm, off, inBuf, 0, perFrame)
                    val n = encode.invoke(wrapper, inBuf, outBuf, perFrame) as Int
                    if (n > 0 && n <= outBuf.size) {
                        // 腾讯文件格式：每帧前加 u16le 长度（good.silk 实证，播放器按此遍历帧）
                        out.write(n and 0xFF)
                        out.write((n shr 8) and 0xFF)
                        out.write(outBuf, 0, n)
                    }
                    off += perFrame
                }
                out.toByteArray()
            } finally {
                runCatching { release.invoke(wrapper) }
            }
        } catch (t: Throwable) {
            // InvocationTargetException 包了一层，真实原因（UnsatisfiedLinkError 等）在 cause 里
            val cause = (t as? java.lang.reflect.InvocationTargetException)?.cause ?: t
            LogUtils.e(TAG, "encode failed: $cause")
            null
        }
    }
}
