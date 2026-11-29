package io.github.spwncm.ncmhelper;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/** 按歌名/歌手从网易云查找封面并下载 */
public final class NeteaseCover {

    private static final String UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) "
            + "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";

    private final Path cacheDir;

    public NeteaseCover(Path cacheDir) {
        this.cacheDir = cacheDir;
        try {
            Files.createDirectories(cacheDir);
        } catch (IOException ignored) {
        }
    }

    /** 查找并下载封面字节；找不到返回 null */
    public byte[] fetch(String title, String artist) {
        if (title == null || title.isBlank()) return null;
        String key = sha1(title + "|" + artist);
        Path cached = cacheDir.resolve(key + ".cover");
        try {
            if (Files.isRegularFile(cached)) {
                byte[] b = Files.readAllBytes(cached);
                if (b.length > 4) return b;
            }
        } catch (IOException ignored) {
        }
        try {
            String url = lookup(title, artist);
            if (url == null) return null;
            byte[] bytes = download(url);
            if (bytes != null && bytes.length > 4) {
                try {
                    Files.write(cached, bytes);
                } catch (IOException ignored) {
                }
                return bytes;
            }
        } catch (Exception e) {
            Log.warn("封面查找失败: " + title + " -> " + e.getMessage());
        }
        return null;
    }

    private String lookup(String title, String artist) throws IOException {
        String query = title + (artist == null || artist.isBlank() ? "" : " " + artist);
        String url = "https://music.163.com/api/search/get?s="
                + URLEncoder.encode(query.strip(), "UTF-8") + "&type=1&limit=5";
        Map<String, Object> root = Json.asMap(Json.parse(new String(download(url), StandardCharsets.UTF_8)));
        List<Object> songs = Json.asList(Json.asMap(root.get("result")).get("songs"));
        String normTitle = LocalLibrary.normalize(title);
        for (Object o : songs) {
            Map<String, Object> s = Json.asMap(o);
            String name = Json.str(s, "name", "");
            if (!LocalLibrary.normalize(name).equals(normTitle)) continue;
            String pic = picOf(s);
            if (pic != null) return pic;
        }
        // 退而求其次：第一首能拿到封面的
        for (Object o : songs) {
            String pic = picOf(Json.asMap(o));
            if (pic != null) return pic;
        }
        return null;
    }

    /** 搜索结果里的 album 只有 picId，需要再用 song/detail 拿 picUrl */
    private String picOf(Map<String, Object> song) {
        String pic = Json.str(Json.asMap(song.get("album")), "picUrl", "");
        if (!pic.isEmpty()) return pic;
        long id = Json.lng(song, "id", 0);
        if (id <= 0) return null;
        try {
            String url = "https://music.163.com/api/song/detail/?ids=[" + id + "]";
            Map<String, Object> root = Json.asMap(Json.parse(new String(download(url), StandardCharsets.UTF_8)));
            List<Object> list = Json.asList(root.get("songs"));
            if (list.isEmpty()) return null;
            Map<String, Object> first = Json.asMap(list.get(0));
            pic = Json.str(Json.asMap(first.get("album")), "picUrl",
                    Json.str(Json.asMap(first.get("al")), "picUrl", ""));
            return pic.isEmpty() ? null : pic;
        } catch (Exception e) {
            return null;
        }
    }

    private byte[] download(String url) throws IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        try {
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(15000);
            conn.setRequestMethod("GET");
            conn.setRequestProperty("User-Agent", UA);
            conn.setRequestProperty("Referer", "https://music.163.com/");
            conn.setRequestProperty("Accept", "*/*");
            int code = conn.getResponseCode();
            InputStream in = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
            if (in == null) throw new IOException("HTTP " + code);
            try (in) {
                return in.readAllBytes();
            }
        } finally {
            conn.disconnect();
        }
    }

    private static String sha1(String s) {
        try {
            var md = java.security.MessageDigest.getInstance("SHA-1");
            byte[] d = md.digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            return Integer.toHexString(s.hashCode());
        }
    }
}
