package me.lengyu.qedge.utils;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import me.lengyu.qedge.utils.LogUtils;
/**
 * @Author 冷雨
 * @Description Http工具类
 */
public class HttpUtils {

    /** 下载进度回调（已下载字节数、总字节数；总大小未知时 total 为 -1） */
    public interface ProgressListener {
        void onProgress(long downloaded, long total);
    }

    /** 下载失败最多尝试次数（每次从已下载字节处续传） */
    private static final int DOWNLOAD_MAX_ATTEMPTS = 4;

    public static boolean downloadSync(String urlStr, String savePath) {
        return downloadSync(urlStr, savePath, -1L, null);
    }

    /**
     * 支持断点续传的同步下载：
     * 失败后从已有文件长度处带 Range 头重试；服务端不支持 Range（返回 200）时从头重下。
     * expectedSize > 0 时以此为准校验完整性（直链常常没有 Content-Length）。
     */
    public static boolean downloadSync(String urlStr, String savePath, ProgressListener listener) {
        return downloadSync(urlStr, savePath, -1L, listener);
    }

    public static boolean downloadSync(
            String urlStr, String savePath, long expectedSize, ProgressListener listener) {
        // 清掉线程池里可能残留的中断标记，避免影响本次下载
        Thread.interrupted();
        for (int attempt = 0; attempt < DOWNLOAD_MAX_ATTEMPTS; attempt++) {
            if (downloadOnce(urlStr, savePath, expectedSize, listener)) {
                return true;
            }
            if (Thread.currentThread().isInterrupted()) {
                // 用户取消（进度回调抛 InterruptedIOException）：不再续传重试
                Thread.interrupted();
                return false;
            }
            if (attempt < DOWNLOAD_MAX_ATTEMPTS - 1) {
                try {
                    Thread.sleep(300L * (attempt + 1));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return false;
                }
            }
        }
        return false;
    }

    private static boolean downloadOnce(
            String urlStr, String savePath, long expectedSize, ProgressListener listener) {
        HttpURLConnection connection = null;
        try {
            File saveFile = new File(savePath);
            File parentDir = saveFile.getParentFile();
            if (parentDir != null && !parentDir.exists()) {
                parentDir.mkdirs();
            }
            long offset = saveFile.exists() ? saveFile.length() : 0L;
            if (expectedSize > 0 && offset >= expectedSize) {
                return true;
            }

            URL url = new URL(urlStr);
            connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(30000);
            connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36");
            connection.setRequestProperty("Accept-Encoding", "identity");
            if (offset > 0) {
                connection.setRequestProperty("Range", "bytes=" + offset + "-");
            }

            int responseCode = connection.getResponseCode();
            long total;
            boolean append;
            if (responseCode == HttpURLConnection.HTTP_PARTIAL && offset > 0) {
                long remaining = connection.getContentLength();
                total = remaining >= 0 ? offset + remaining : expectedSize;
                append = true;
            } else if (responseCode == HttpURLConnection.HTTP_OK) {
                long length = connection.getContentLength();
                total = length > 0 ? length : expectedSize;
                offset = 0;
                append = false;
            } else {
                return false;
            }

            long done = offset;
            try (InputStream is = connection.getInputStream();
                 FileOutputStream fos = new FileOutputStream(saveFile, append)) {
                byte[] buffer = new byte[8192];
                int len;
                while ((len = is.read(buffer)) != -1) {
                    fos.write(buffer, 0, len);
                    done += len;
                    if (listener != null) {
                        try {
                            listener.onProgress(done, total);
                        } catch (Throwable ignored) {
                        }
                    }
                }
            }
            // 以响应长度或预期大小为准确认下满，否则留给下一次续传
            long need = total > 0 ? total : expectedSize;
            return need <= 0 || saveFile.length() >= need;
        } catch (java.io.InterruptedIOException cancelled) {
            // 用户取消：保留中断标记，让 downloadSync 停止重试
            Thread.currentThread().interrupt();
            return false;
        } catch (IOException ignored) {
            return false;
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }
    
    public static String download(String urlStr, String savePath) {
        HttpURLConnection connection = null;
        try {
            URL url = new URL(urlStr);
            connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(30000);
            connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36");
            
            // 禁止自动处理重定向，我们手动来，以便拿到重定向后的真实文件名
            connection.setInstanceFollowRedirects(false);

            int responseCode = connection.getResponseCode();

            // 1. 处理重定向 (301, 302, 303, 307, 308)
            if (responseCode == HttpURLConnection.HTTP_MOVED_PERM || 
                responseCode == HttpURLConnection.HTTP_MOVED_TEMP || 
                responseCode == HttpURLConnection.HTTP_SEE_OTHER ||
                responseCode == 307 || responseCode == 308) {
                
                String newUrlStr = connection.getHeaderField("Location");
                if (newUrlStr != null && !newUrlStr.isEmpty()) {
                    connection.disconnect();
                    // 递归调用下载重定向后的地址
                    return download(newUrlStr, savePath);
                }
                return null;
            }

            // 2. 处理正常下载 (200)
            if (responseCode == HttpURLConnection.HTTP_OK) {
                String fileName = null;

                // 优先尝试从 Content-Disposition 获取文件名
                String disposition = connection.getHeaderField("Content-Disposition");
                if (disposition != null && disposition.contains("filename=")) {
                    int index = disposition.toLowerCase().indexOf("filename=");
                    if (index > 0) {
                        fileName = disposition.substring(index + 9).replace("\"", "").replace("'", "");
                    }
                }

                // 如果没拿到，根据 URL 和 Content-Type 判断
                if (fileName == null || fileName.isEmpty()) {
                    String currentUrl = connection.getURL().toString();
                    // 去掉 URL 参数 (?xxx=yyy)
                    String cleanUrl = currentUrl.split("\\?")[0];
                    // 去掉路径，只留最后一段作为文件名
                    String urlFileName = cleanUrl.substring(cleanUrl.lastIndexOf('/') + 1);
                    
                    // 解码文件名 (处理 %20 这种空格编码)
                    try {
                        urlFileName = java.net.URLDecoder.decode(urlFileName, "UTF-8");
                    } catch (Exception e) {
                        LogUtils.e(e);
                    }

                    // 检查后缀是否是动态脚本或无效后缀
                    String extension = "";
                    int dotIndex = urlFileName.lastIndexOf('.');
                    if (dotIndex > 0) {
                        extension = urlFileName.substring(dotIndex + 1).toLowerCase();
                    }

                    boolean isBadExtension = extension.matches("php|jsp|asp|aspx|do|action|html|htm|") || extension.isEmpty();

                    if (isBadExtension) {
                        // 如果是不常用后缀，根据 Content-Type 生成后缀
                        String contentType = connection.getContentType();
                        String newExt = getExtensionFromContentType(contentType);
                        // 使用时间戳作为文件名，避免重名
                        fileName = "download_" + System.currentTimeMillis() + newExt;
                    } else {
                        // 如果是常见后缀，直接用他的文件名
                        fileName = urlFileName;
                    }
                }

                // 净化文件名：剥离任何目录成分，防止 ../ 、/ 或绝对路径导致的路径穿越
                fileName = new File(fileName).getName();
                if (fileName.isEmpty() || ".".equals(fileName) || "..".equals(fileName)) {
                    return null;
                }

                // 生成最终保存路径
                File saveFile = new File(savePath, fileName);

                // 校验 canonical 路径必须位于目标目录内，防止符号链接或特殊路径越界写入
                try {
                    String baseDir = new File(savePath).getCanonicalPath();
                    String targetPath = saveFile.getCanonicalPath();
                    if (!targetPath.startsWith(baseDir + File.separator)) {
                        LogUtils.e("HttpUtils", "下载路径越界，已拒绝保存: " + fileName);
                        return null;
                    }
                } catch (IOException e) {
                    LogUtils.e(e);
                    return null;
                }

                File parentDir = saveFile.getParentFile();
                if (parentDir != null && !parentDir.exists()) {
                    parentDir.mkdirs();
                }

                try (InputStream is = connection.getInputStream();
                     FileOutputStream fos = new FileOutputStream(saveFile)) {
                    byte[] buffer = new byte[8192];
                    int len;
                    while ((len = is.read(buffer)) != -1) {
                        fos.write(buffer, 0, len);
                    }
                }
                return saveFile.getAbsolutePath();
            }
        } catch (IOException ignored) {
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
        return null;
    }

    /**
     * 辅助方法：根据 MIME Type 获取文件后缀
     */
    private static String getExtensionFromContentType(String contentType) {
        if (contentType == null) return ".bin";
        
        // 去掉 charset 等参数，如 "audio/mpeg; charset=utf-8" -> "audio/mpeg"
        contentType = contentType.split(";")[0].trim().toLowerCase();
        
        switch (contentType) {
            case "audio/mpeg":
            case "audio/mp3":
                return ".mp3";
            case "image/jpeg":
                return ".jpg";
            case "image/png":
                return ".png";
            case "image/gif":
                return ".gif";
            case "video/mp4":
                return ".mp4";
            case "application/zip":
                return ".zip";
            case "application/json":
                return ".json";
            case "text/plain":
                return ".txt";
            case "application/octet-stream":
                return ".bin"; // 通用二进制流
            // 如果有其他需要，可以继续添加
            default:
                // 尝试从 xxxx/yyy 中提取 yyy 作为后缀
                if (contentType.contains("/")) {
                    return "." + contentType.substring(contentType.lastIndexOf('/') + 1);
                }
                return ".bin";
        }
    }

    public static String get(String urlStr) {
        return get(urlStr, 10000, 30000);
    }

    public static String get(String urlStr, int connectTimeout, int readTimeout) {
        try {
            URL url = new URL(urlStr);
            HttpURLConnection connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(connectTimeout);
            connection.setReadTimeout(readTimeout);
            connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36");

            int responseCode = connection.getResponseCode();
            if (responseCode == HttpURLConnection.HTTP_OK) {
                try (java.io.BufferedReader reader = new java.io.BufferedReader(
                        new java.io.InputStreamReader(connection.getInputStream(), "UTF-8"))) {
                    StringBuilder sb = new StringBuilder();
                    String line;
                    while ((line = reader.readLine()) != null) {
                        sb.append(line);
                    }
                    return sb.toString();
                }
            }
        } catch (IOException ignored) {
        }
        return null;
    }

    public static String get(String urlStr, java.util.HashMap<String, String> headers) {
        return get(urlStr, headers, 10000, 30000);
    }

    public static String get(String urlStr, java.util.HashMap<String, String> headers,
                             int connectTimeout, int readTimeout) {
        try {
            URL url = new URL(urlStr);
            HttpURLConnection connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(connectTimeout);
            connection.setReadTimeout(readTimeout);

            if (headers != null) {
                for (java.util.Map.Entry<String, String> entry : headers.entrySet()) {
                    connection.setRequestProperty(entry.getKey(), entry.getValue());
                }
            }
            if (headers == null || !headers.containsKey("User-Agent")) {
                connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36");
            }

            int responseCode = connection.getResponseCode();
            if (responseCode == HttpURLConnection.HTTP_OK) {
                try (java.io.BufferedReader reader = new java.io.BufferedReader(
                        new java.io.InputStreamReader(connection.getInputStream(), "UTF-8"))) {
                    StringBuilder sb = new StringBuilder();
                    String line;
                    while ((line = reader.readLine()) != null) {
                        sb.append(line);
                    }
                    return sb.toString();
                }
            }
        } catch (IOException ignored) {
        }
        return null;
    }

    /**
     * GET 并按「响应头 charset → HTML meta charset → UTF-8 校验 → GB18030」的顺序判定编码，
     * 用于抓取可能使用 GBK/GB2312 的网页。
     */
    public static String getDecoded(String urlStr, java.util.HashMap<String, String> headers,
                                    int connectTimeout, int readTimeout) {
        HttpURLConnection connection = null;
        try {
            URL url = new URL(urlStr);
            connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(connectTimeout);
            connection.setReadTimeout(readTimeout);
            if (headers != null) {
                for (java.util.Map.Entry<String, String> entry : headers.entrySet()) {
                    connection.setRequestProperty(entry.getKey(), entry.getValue());
                }
            }
            if (headers == null || !headers.containsKey("User-Agent")) {
                connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36");
            }

            int responseCode = connection.getResponseCode();
            if (responseCode != HttpURLConnection.HTTP_OK) {
                return null;
            }

            String charset = normalizeCharset(parseCharset(connection.getContentType()));

            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            try (InputStream is = connection.getInputStream()) {
                byte[] buffer = new byte[8192];
                int len;
                while ((len = is.read(buffer)) != -1) {
                    bos.write(buffer, 0, len);
                }
            }
            byte[] data = bos.toByteArray();

            if (charset == null) {
                charset = normalizeCharset(sniffHtmlCharset(data));
            }
            if (charset == null) {
                charset = isValidUtf8(data) ? "UTF-8" : "GB18030";
            }
            return new String(data, charset);
        } catch (Throwable e) {
            LogUtils.e(e);
            return null;
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private static final Pattern CHARSET_PATTERN =
            Pattern.compile("charset\\s*=\\s*[\"']?([A-Za-z0-9_\\-]+)", Pattern.CASE_INSENSITIVE);

    private static String parseCharset(String contentType) {
        if (contentType == null) return null;
        Matcher m = CHARSET_PATTERN.matcher(contentType);
        return m.find() ? m.group(1) : null;
    }

    /** 在前 64KB 里找 <meta charset> 或 http-equiv 里的 charset */
    private static String sniffHtmlCharset(byte[] data) {
        int len = Math.min(data.length, 64 * 1024);
        String head = new String(data, 0, len, Charset.forName("ISO-8859-1"));
        Matcher m = CHARSET_PATTERN.matcher(head);
        return m.find() ? m.group(1) : null;
    }

    /** GB2312/GBK 统一用 GB18030 解码（超集，不会更差） */
    private static String normalizeCharset(String charset) {
        if (charset == null || charset.isEmpty()) return null;
        String lower = charset.toLowerCase();
        if (lower.equals("gb2312") || lower.equals("gbk")) return "GB18030";
        try {
            return Charset.isSupported(charset) ? charset : null;
        } catch (Throwable e) {
            return null;
        }
    }

    /** 严格按 UTF-8 解前 64KB，失败说明不是 UTF-8 */
    private static boolean isValidUtf8(byte[] data) {
        CharsetDecoder decoder = Charset.forName("UTF-8").newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
        int len = Math.min(data.length, 64 * 1024);
        // endOfInput=false：末尾被 64KB 截断的半个字符不算编码错误
        java.nio.charset.CoderResult result = decoder.decode(
                ByteBuffer.wrap(data, 0, len), java.nio.CharBuffer.allocate(len), false);
        return !result.isError();
    }

    public static String post(String urlStr, String body) {
        return post(urlStr, body, "application/json");
    }

    public static String post(String urlStr, String body, String contentType) {
        try {
            URL url = new URL(urlStr);
            HttpURLConnection connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("POST");
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(30000);
            connection.setRequestProperty("Content-Type", contentType);
            connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36");
            connection.setDoOutput(true);

            try (java.io.OutputStream os = connection.getOutputStream()) {
                os.write(body.getBytes("UTF-8"));
                os.flush();
            }

            int responseCode = connection.getResponseCode();
            if (responseCode == HttpURLConnection.HTTP_OK) {
                try (java.io.BufferedReader reader = new java.io.BufferedReader(
                        new java.io.InputStreamReader(connection.getInputStream(), "UTF-8"))) {
                    StringBuilder sb = new StringBuilder();
                    String line;
                    while ((line = reader.readLine()) != null) {
                        sb.append(line);
                    }
                    return sb.toString();
                }
            }
        } catch (IOException ignored) {
        }
        return null;
    }

    public static String postWithCookie(String urlStr, String body, String cookie) {
        return postWithCookie(urlStr, body, cookie, "application/x-www-form-urlencoded");
    }

    public static String postWithCookie(String urlStr, String body, String cookie, String contentType) {
        try {
            URL url = new URL(urlStr);
            HttpURLConnection connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("POST");
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(30000);
            connection.setRequestProperty("Content-Type", contentType);
            connection.setRequestProperty("Cookie", cookie);
            connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36");
            connection.setDoOutput(true);

            try (java.io.OutputStream os = connection.getOutputStream()) {
                os.write(body.getBytes("UTF-8"));
                os.flush();
            }

            int responseCode = connection.getResponseCode();
            if (responseCode == HttpURLConnection.HTTP_OK) {
                try (java.io.BufferedReader reader = new java.io.BufferedReader(
                        new java.io.InputStreamReader(connection.getInputStream(), "UTF-8"))) {
                    StringBuilder sb = new StringBuilder();
                    String line;
                    while ((line = reader.readLine()) != null) {
                        sb.append(line);
                    }
                    return sb.toString();
                }
            }
        } catch (IOException ignored) {
        }
        return null;
    }

    public static String post(String urlStr, String body, java.util.HashMap<String, String> headers) {
        try {
            URL url = new URL(urlStr);
            HttpURLConnection connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("POST");
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(30000);
            connection.setDoOutput(true);

            if (headers != null) {
                for (java.util.Map.Entry<String, String> entry : headers.entrySet()) {
                    connection.setRequestProperty(entry.getKey(), entry.getValue());
                }
            }

            try (java.io.OutputStream os = connection.getOutputStream()) {
                os.write(body.getBytes("UTF-8"));
                os.flush();
            }

            int responseCode = connection.getResponseCode();
            if (responseCode == HttpURLConnection.HTTP_OK) {
                try (java.io.BufferedReader reader = new java.io.BufferedReader(
                        new java.io.InputStreamReader(connection.getInputStream(), "UTF-8"))) {
                    StringBuilder sb = new StringBuilder();
                    String line;
                    while ((line = reader.readLine()) != null) {
                        sb.append(line);
                    }
                    return sb.toString();
                }
            }
        } catch (IOException ignored) {
        }
        return null;
    }
}