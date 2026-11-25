package me.lengyu.qedge.coldrain.features;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * 汽水音乐（qishui）CENC 加密音频解密。
 *
 * 汽水播放接口给出的整曲是 cenc-aes-ctr 加密的 MP4：
 * · 密钥在 data.encrypt.key（32 位 hex），或 data.encrypt.spade_a（需还原）；
 * · 每个 MP4 样本用 AES-128-CTR 单独解密，IV 存在 moov/stbl/senc 里；
 * · 样本表和 IV 表都在文件头，无法边下边播，必须整段下载后一次解密。
 *
 * 解密后会重建 moov（剔除 senc/sinf 等加密 box、enca 改回 mp4a、重算 stco 偏移），
 * 输出标准 m4a；无损音质是 FLAC-in-MP4，直接还原成原生 .flac。
 */
public final class QsCencDecryptor {

    /** 需要在输出里剔除的加密相关 box。 */
    private static final String[] ENCRYPTED_BOXES =
            {"senc", "saio", "saiz", "sinf", "schi", "tenc", "schm", "frma"};

    /** 需要递归处理的容器 box（stsd 单独处理）。 */
    private static final String[] CONTAINER_BOXES =
            {"moov", "trak", "mdia", "minf", "stbl"};

    private QsCencDecryptor() {
    }

    // ───────────────────────── 密钥 ─────────────────────────

    /** 是否是 32 位十六进制 AES-128 密钥。 */
    static boolean isHexKey(String s) {
        if (s == null) return false;
        String t = s.trim();
        if (t.length() != 32) return false;
        for (int i = 0; i < 32; i++) {
            char c = t.charAt(i);
            boolean ok = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
            if (!ok) return false;
        }
        return true;
    }

    /**
     * encrypt.key（通常已是合法 hex）或 encrypt.spade_a（base64，按 spade 算法还原）→ 32 位 hex。
     * 解析失败返回 null。
     */
    public static String resolveKey(String key, String spadeA) {
        if (isHexKey(key)) return key.trim().toLowerCase();
        String k = decryptSpade(spadeA);
        return isHexKey(k) ? k.trim().toLowerCase() : null;
    }

    // ───────────────────────── 解密主流程 ─────────────────────────

    /**
     * 把加密音频解密成普通文件。
     *
     * @return 输出文件的后缀（".m4a" 或 ".flac"）
     */
    public static String decrypt(File in, File out, String hexKey) throws IOException {
        try {
            return decrypt0(in, out, hexKey);
        } catch (IOException e) {
            if (out.exists()) out.delete();
            throw e;
        } catch (Throwable t) {
            if (out.exists()) out.delete();
            throw new IOException("音频解密失败：" + t, t);
        }
    }

    private static String decrypt0(File in, File out, String hexKey) throws IOException {
        if (!isHexKey(hexKey)) throw new IOException("缺少有效的 CENC 解密密钥");

        RandomAccessFile raf = new RandomAccessFile(in, "r");
        FileOutputStream os = null;
        boolean ok = false;
        try {
            long total = raf.length();
            long ftypOff = -1, ftypSize = 0;
            long moovOff = -1, moovSize = 0;
            long mdatOff = -1, mdatSize = 0;
            int mdatHdr = 8;

            // 扫描顶层 box：ftyp / moov / mdat
            long pos = 0;
            while (pos + 8 <= total) {
                raf.seek(pos);
                long size = raf.readInt() & 0xFFFFFFFFL;
                String type = readType(raf);
                int hdr = 8;
                if (size == 1) {
                    size = raf.readLong();
                    hdr = 16;
                } else if (size == 0) {
                    size = total - pos;
                }
                if (size < hdr || pos + size > total) break;
                if ("ftyp".equals(type)) {
                    ftypOff = pos;
                    ftypSize = size;
                } else if ("moov".equals(type)) {
                    moovOff = pos;
                    moovSize = size;
                } else if ("mdat".equals(type)) {
                    mdatOff = pos;
                    mdatSize = size;
                    mdatHdr = hdr;
                }
                pos += size;
            }
            if (moovOff < 0 || moovSize > Integer.MAX_VALUE) throw new IOException("音频容器缺少 moov");
            if (mdatOff < 0) throw new IOException("音频容器缺少 mdat");

            byte[] moov = new byte[(int) moovSize];
            raf.seek(moovOff);
            raf.readFully(moov);

            int trak = requireBox(moov, "trak", 8, moov.length, "trak");
            int mdia = requireBox(moov, "mdia", trak + 8, boxEnd(moov, trak), "mdia");
            int minf = requireBox(moov, "minf", mdia + 8, boxEnd(moov, mdia), "minf");
            int stbl = requireBox(moov, "stbl", minf + 8, boxEnd(moov, minf), "stbl");
            int stblEnd = boxEnd(moov, stbl);
            int stsd = requireBox(moov, "stsd", stbl + 8, stblEnd, "stsd");
            int stsz = requireBox(moov, "stsz", stbl + 8, stblEnd, "stsz");
            int stsc = requireBox(moov, "stsc", stbl + 8, stblEnd, "stsc");
            int stco = findBox(moov, "stco", stbl + 8, stblEnd);
            boolean co64 = false;
            if (stco < 0) {
                stco = findBox(moov, "co64", stbl + 8, stblEnd);
                co64 = stco >= 0;
            }
            if (stco < 0) throw new IOException("音频容器缺少分块表（stco）");

            int senc = findBox(moov, "senc", stbl + 8, stblEnd);
            if (senc < 0) senc = findBox(moov, "senc", 8, moov.length);
            if (senc < 0) throw new IOException("不是 CENC 加密音频（缺少 senc）");

            int[] sampleSizes = parseStsz(moov, stsz);
            Stsc[] stscEntries = parseStsc(moov, stsc);
            int chunkCount = u32(moov, stco + 12);
            if (chunkCount <= 0 || chunkCount > 500000) throw new IOException("音频分块数量异常");
            byte[] ivs = parseSenc(moov, senc, sampleSizes.length);

            long sampleTotal = 0;
            for (int s : sampleSizes) sampleTotal += s;
            if (sampleTotal > mdatSize - mdatHdr) throw new IOException("样本总大小超出 mdat 范围");
            if (sampleTotal + 8 > 0xFFFFFFFFL) throw new IOException("音频数据过大");

            byte[] flacMeta = scanFlacMetadata(moov, stsd);
            os = new FileOutputStream(out);

            if (flacMeta != null) {
                // FLAC in MP4：直接还原成原生 fLaC 文件（dfLa 前 4 字节是版本/标志）
                os.write("fLaC".getBytes(StandardCharsets.ISO_8859_1));
                int skip = flacMeta.length > 4 ? 4 : 0;
                os.write(flacMeta, skip, flacMeta.length - skip);
                writeSamples(raf, os, mdatOff + mdatHdr, sampleSizes, ivs, hexKey);
                ok = true;
                return ".flac";
            }

            Context ctx = new Context(sampleSizes, stscEntries, chunkCount);
            // 先用 0 偏移量算一遍，得到重建后 moov 的固定长度，再据此算真实 chunk 偏移
            byte[] dummy = processTree(moov, 0, moov.length, 0, ctx, co64);
            long newMdatOffset = (ftypOff >= 0 ? ftypSize : 0) + dummy.length + 16;
            byte[] cleanMoov = processTree(moov, 0, moov.length, (int) newMdatOffset, ctx, co64);

            if (ftypOff >= 0) {
                byte[] ftyp = new byte[(int) ftypSize];
                raf.seek(ftypOff);
                raf.readFully(ftyp);
                os.write(ftyp);
            }
            writeBox(os, "moov", cleanMoov);
            writeU32(os, (int) (sampleTotal + 8));
            writeType(os, "mdat");
            writeSamples(raf, os, mdatOff + mdatHdr, sampleSizes, ivs, hexKey);
            ok = true;
            return ".m4a";
        } finally {
            if (os != null) {
                try {
                    os.close();
                } catch (Throwable ignored) {
                }
            }
            try {
                raf.close();
            } catch (Throwable ignored) {
            }
            if (!ok && out.exists()) out.delete();
        }
    }

    // ───────────────────────── 样本解密 ─────────────────────────

    private static void writeSamples(RandomAccessFile raf, FileOutputStream os, long dataOff,
                                     int[] sizes, byte[] ivs, String hexKey) throws IOException {
        SecretKeySpec key = new SecretKeySpec(hexToBytes(hexKey), "AES");
        Cipher cipher;
        try {
            cipher = Cipher.getInstance("AES/CTR/NoPadding");
        } catch (Exception e) {
            throw new IOException("本机不支持 AES-CTR 解密");
        }
        int max = 0;
        for (int s : sizes) if (s > max) max = s;
        byte[] in = new byte[Math.max(1, max)];
        byte[] plain = new byte[Math.max(1, max)];
        byte[] iv = new byte[16];
        raf.seek(dataOff);
        for (int i = 0; i < sizes.length; i++) {
            int n = sizes[i];
            if (n <= 0) continue;
            raf.readFully(in, 0, n);
            // IV = senc 里的 8 字节 + 8 字节 0，作为 CTR 的初始计数器块
            System.arraycopy(ivs, i * 16, iv, 0, 16);
            try {
                cipher.init(Cipher.DECRYPT_MODE, key, new IvParameterSpec(iv));
                int w = cipher.doFinal(in, 0, n, plain, 0);
                os.write(plain, 0, w);
            } catch (Exception e) {
                throw new IOException("音频解密失败：" + e);
            }
        }
    }

    private static byte[] hexToBytes(String hex) {
        byte[] b = new byte[16];
        for (int i = 0; i < 16; i++) {
            b[i] = (byte) Integer.parseInt(hex.substring(i * 2, i * 2 + 2), 16);
        }
        return b;
    }

    // ───────────────────────── 样本表解析 ─────────────────────────

    private static int[] parseStsz(byte[] d, int off) throws IOException {
        int sampleSize = u32(d, off + 12);
        int count = u32(d, off + 16);
        if (count <= 0 || count > 500000) throw new IOException("音频样本数量异常");
        int[] r = new int[count];
        if (sampleSize != 0) {
            for (int i = 0; i < count; i++) r[i] = sampleSize;
            return r;
        }
        if (off + 20 + count * 4 > boxEnd(d, off)) throw new IOException("stsz 数据不完整");
        for (int i = 0; i < count; i++) r[i] = u32(d, off + 20 + i * 4);
        return r;
    }

    /** stsc 的一条映射：从第 firstChunk 个分块起，每块 samplesPerChunk 个样本。 */
    private static final class Stsc {
        int firstChunk;
        int samplesPerChunk;
    }

    private static Stsc[] parseStsc(byte[] d, int off) throws IOException {
        int n = u32(d, off + 12);
        if (n <= 0 || n > 20000) throw new IOException("stsc 数据异常");
        if (off + 16 + n * 12 > boxEnd(d, off)) throw new IOException("stsc 数据不完整");
        Stsc[] r = new Stsc[n];
        for (int i = 0; i < n; i++) {
            Stsc e = new Stsc();
            e.firstChunk = u32(d, off + 16 + i * 12);
            e.samplesPerChunk = u32(d, off + 20 + i * 12);
            r[i] = e;
        }
        return r;
    }

    /** 每个样本 16 字节 IV（senc 里只存前 8 字节，后 8 字节补 0）。 */
    private static byte[] parseSenc(byte[] d, int off, int need) throws IOException {
        int count = u32(d, off + 12);
        if (count < need) throw new IOException("senc 中的 IV 数量少于样本数");
        if (off + 16 + count * 8 > boxEnd(d, off)) throw new IOException("senc 数据不完整");
        byte[] ivs = new byte[count * 16];
        for (int i = 0; i < count; i++) {
            System.arraycopy(d, off + 16 + i * 8, ivs, i * 16, 8);
        }
        return ivs;
    }

    /** 样本表上下文，重建 moov 时算分块偏移要用。 */
    private static final class Context {
        final int[] sampleSizes;
        final Stsc[] stsc;
        final int chunkCount;

        Context(int[] sampleSizes, Stsc[] stsc, int chunkCount) {
            this.sampleSizes = sampleSizes;
            this.stsc = stsc;
            this.chunkCount = chunkCount;
        }
    }

    // ───────────────────────── moov 重建 ─────────────────────────

    /**
     * 递归重建一个 box 的内容（不含 box 头）：剔除 senc/sinf 等加密 box、
     * enca 改名 mp4a、stco 按新文件布局重算。
     */
    private static byte[] processTree(byte[] d, int off, int size, int newMdatOffset,
                                      Context ctx, boolean co64) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(size);
        int end = off + size;
        int p = off + headerLen(d, off);
        while (p < end) {
            if (p + 8 > end) {
                out.write(d, p, end - p);
                break;
            }
            int s = lengthOf(d, p, end);
            if (s < 0) {
                out.write(d, p, end - p);
                break;
            }
            String type = typeAt(d, p + 4);

            if (isEncryptedBox(type)) {
                p += s;
                continue;
            }
            if ("enca".equals(type)) {
                writeBox(out, "mp4a", processTree(d, p, s, newMdatOffset, ctx, co64));
                p += s;
                continue;
            }
            if ("stsd".equals(type)) {
                writeBox(out, "stsd", processStsd(d, p, s));
                p += s;
                continue;
            }
            if ("stco".equals(type) || "co64".equals(type)) {
                writeBox(out, type, buildChunkOffsets(co64, newMdatOffset, ctx));
                p += s;
                continue;
            }
            if (isContainerBox(type)) {
                writeBox(out, type, processTree(d, p, s, newMdatOffset, ctx, co64));
                p += s;
                continue;
            }
            out.write(d, p, s);
            p += s;
        }
        return out.toByteArray();
    }

    /**
     * stsd 里是 sample entry（音频固定头 36 字节）+ 子 box。
     * 加密音频的 entry 类型是 enca，子 box 带 sinf/schm/tenc：
     * 这里改回 mp4a 并剔除这些残留，否则部分播放器会拒绝播放。
     */
    private static byte[] processStsd(byte[] d, int off, int size) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(size);
        int end = off + size;
        int p = off + 8;
        if (p + 8 > end) return new byte[0];
        // version/flags + entry_count
        out.write(d, p, 8);
        p += 8;

        while (p + 8 <= end) {
            int s = lengthOf(d, p, end);
            if (s < 0) {
                out.write(d, p, end - p);
                p = end;
                break;
            }
            String type = typeAt(d, p + 4);
            if (!"enca".equals(type)) {
                out.write(d, p, s);
                p += s;
                continue;
            }
            int ver = u16(d, p + 16);
            int base = 36 + (ver == 1 ? 16 : 0);
            if (base > s) base = 8;
            byte[] entry = new byte[base];
            System.arraycopy(d, p, entry, 0, base);
            entry[4] = 'm';
            entry[5] = 'p';
            entry[6] = '4';
            entry[7] = 'a';

            ByteArrayOutputStream kids = new ByteArrayOutputStream(s);
            int cp = p + base;
            int cend = p + s;
            while (cp + 8 <= cend) {
                int cs = lengthOf(d, cp, cend);
                if (cs < 0) break;
                if (!isEncryptedBox(typeAt(d, cp + 4))) kids.write(d, cp, cs);
                cp += cs;
            }
            if (cp < cend) kids.write(d, cp, cend - cp);

            byte[] kid = kids.toByteArray();
            u32w(entry, 0, entry.length + kid.length);
            out.write(entry, 0, entry.length);
            out.write(kid, 0, kid.length);
            p += s;
        }
        if (p < end) out.write(d, p, end - p);
        return out.toByteArray();
    }

    /** 按样本表重算每个分块在新文件里的绝对偏移。 */
    private static byte[] buildChunkOffsets(boolean co64, int base, Context ctx) {
        int n = ctx.chunkCount;
        byte[] b = new byte[8 + n * (co64 ? 8 : 4)];
        u32w(b, 0, 0);
        u32w(b, 4, n);
        long cursor = base;
        int sample = 0;
        for (int chunk = 1; chunk <= n; chunk++) {
            int per = samplesPerChunk(ctx.stsc, chunk);
            if (co64) {
                u64w(b, 8 + (chunk - 1) * 8, cursor);
            } else {
                u32w(b, 8 + (chunk - 1) * 4, (int) cursor);
            }
            for (int k = 0; k < per; k++) {
                if (sample < ctx.sampleSizes.length) cursor += ctx.sampleSizes[sample];
                sample++;
            }
        }
        return b;
    }

    private static int samplesPerChunk(Stsc[] entries, int chunk) {
        for (int i = 0; i < entries.length; i++) {
            Stsc cur = entries[i];
            Stsc next = i + 1 < entries.length ? entries[i + 1] : null;
            if (chunk >= cur.firstChunk && (next == null || chunk < next.firstChunk)) {
                return cur.samplesPerChunk;
            }
        }
        return 0;
    }

    /** 在 stsd 里找 dfLa（FLAC 元数据）；没有返回 null。 */
    private static byte[] scanFlacMetadata(byte[] d, int stsdOff) {
        int end = boxEnd(d, stsdOff);
        for (int i = stsdOff + 4; i + 8 <= end; i++) {
            if (d[i] == 'd' && d[i + 1] == 'f' && d[i + 2] == 'L' && d[i + 3] == 'a') {
                int size = u32(d, i - 4);
                if (size >= 8 && i - 4 + size <= end) {
                    byte[] m = new byte[size - 8];
                    System.arraycopy(d, i + 4, m, 0, m.length);
                    return m;
                }
            }
        }
        return null;
    }

    // ───────────────────────── box 基础 ─────────────────────────

    private static int findBox(byte[] d, String type, int start, int end) {
        int p = start;
        while (p + 8 <= end) {
            int size = u32(d, p);
            if (size == 0) {
                if (typeAt(d, p + 4).equals(type)) return p;
                break;
            }
            if (size < 8 || p + size > end) break;
            if (typeAt(d, p + 4).equals(type)) return p;
            p += size;
        }
        return -1;
    }

    private static int requireBox(byte[] d, String type, int start, int end, String name)
            throws IOException {
        int p = findBox(d, type, start, end);
        if (p < 0) throw new IOException("音频容器缺少 " + name + " box");
        return p;
    }

    /** box 长度；非法返回 -1。 */
    private static int lengthOf(byte[] d, int p, int end) {
        if (p + 8 > end) return -1;
        long size = u32(d, p);
        if (size == 1) {
            if (p + 16 > end) return -1;
            size = u64(d, p + 8);
            if (size < 16 || p + size > end) return -1;
            return (int) size;
        }
        if (size == 0) return end - p;
        if (size < 8 || p + size > end) return -1;
        return (int) size;
    }

    private static int headerLen(byte[] d, int p) {
        return u32(d, p) == 1 ? 16 : 8;
    }

    private static int boxEnd(byte[] d, int p) {
        int s = lengthOf(d, p, d.length);
        return s < 0 ? d.length : p + s;
    }

    private static boolean isEncryptedBox(String type) {
        for (String s : ENCRYPTED_BOXES) if (s.equals(type)) return true;
        return false;
    }

    private static boolean isContainerBox(String type) {
        for (String s : CONTAINER_BOXES) if (s.equals(type)) return true;
        return false;
    }

    private static String typeAt(byte[] d, int p) {
        return new String(d, p, 4, StandardCharsets.ISO_8859_1);
    }

    private static int u16(byte[] d, int p) {
        return ((d[p] & 0xFF) << 8) | (d[p + 1] & 0xFF);
    }

    private static int u32(byte[] d, int p) {
        return ((d[p] & 0xFF) << 24) | ((d[p + 1] & 0xFF) << 16)
                | ((d[p + 2] & 0xFF) << 8) | (d[p + 3] & 0xFF);
    }

    private static long u64(byte[] d, int p) {
        return ((long) u32(d, p) << 32) | (u32(d, p + 4) & 0xFFFFFFFFL);
    }

    private static void u32w(byte[] b, int p, int v) {
        b[p] = (byte) (v >>> 24);
        b[p + 1] = (byte) (v >>> 16);
        b[p + 2] = (byte) (v >>> 8);
        b[p + 3] = (byte) v;
    }

    private static void u64w(byte[] b, int p, long v) {
        for (int i = 0; i < 8; i++) b[p + i] = (byte) (v >>> (56 - i * 8));
    }

    private static void writeBox(ByteArrayOutputStream out, String type, byte[] payload) {
        byte[] head = new byte[8];
        u32w(head, 0, payload.length + 8);
        byte[] t = type.getBytes(StandardCharsets.ISO_8859_1);
        System.arraycopy(t, 0, head, 4, 4);
        out.write(head, 0, 8);
        out.write(payload, 0, payload.length);
    }

    private static void writeBox(FileOutputStream os, String type, byte[] payload) throws IOException {
        writeU32(os, payload.length + 8);
        writeType(os, type);
        os.write(payload);
    }

    private static void writeU32(FileOutputStream os, int v) throws IOException {
        os.write((v >>> 24) & 0xFF);
        os.write((v >>> 16) & 0xFF);
        os.write((v >>> 8) & 0xFF);
        os.write(v & 0xFF);
    }

    private static void writeType(FileOutputStream os, String type) throws IOException {
        os.write(type.getBytes(StandardCharsets.ISO_8859_1));
    }

    private static String readType(RandomAccessFile raf) throws IOException {
        byte[] b = new byte[4];
        raf.readFully(b);
        return new String(b, StandardCharsets.ISO_8859_1);
    }

    // ───────────────────────── spade_a 还原 ─────────────────────────

    private static String decryptSpade(String spadeA) {
        if (spadeA == null || spadeA.length() == 0) return null;
        byte[] raw = base64(spadeA.trim());
        if (raw == null || raw.length < 3) return null;
        int padding = (raw[0] ^ raw[1] ^ raw[2]) - 48;
        if (raw.length < padding + 2) return null;
        byte[] inner = new byte[raw.length - padding - 1];
        System.arraycopy(raw, 1, inner, 0, inner.length);
        byte[] decoded = spadeInner(inner);
        if (decoded.length == 0) return null;
        int skip = decodeBase36(decoded[0] & 0xFF);
        int msgLen = raw.length - padding - 2;
        int end = 1 + msgLen - skip;
        if (end <= 1 || end > decoded.length) return null;
        return new String(decoded, 1, end - 1, StandardCharsets.UTF_8);
    }

    private static byte[] spadeInner(byte[] in) {
        byte[] result = new byte[in.length];
        byte[] buffer = new byte[in.length + 2];
        buffer[0] = (byte) 0xFA;
        buffer[1] = 0x55;
        System.arraycopy(in, 0, buffer, 2, in.length);
        for (int i = 0; i < in.length; i++) {
            int v = ((in[i] & 0xFF) ^ (buffer[i] & 0xFF)) - Integer.bitCount(i) - 21;
            while (v < 0) v += 0xFF;
            result[i] = (byte) v;
        }
        return result;
    }

    private static int decodeBase36(int c) {
        if (c >= 48 && c <= 57) return c - 48;
        if (c >= 97 && c <= 122) return c - 97 + 10;
        if (c >= 65 && c <= 90) return c - 65 + 10;
        return 0;
    }

    /** 标准 / URL-safe base64 都能解，忽略空白；失败返回 null。 */
    private static byte[] base64(String s) {
        String t = s.replaceAll("\\s", "");
        try {
            return Base64.getDecoder().decode(t);
        } catch (IllegalArgumentException ignored) {
        }
        try {
            return Base64.getUrlDecoder().decode(t);
        } catch (IllegalArgumentException ignored) {
        }
        return null;
    }
}
