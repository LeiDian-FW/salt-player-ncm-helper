package io.github.spwncm.ncmhelper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Stream;

/** 本地曲库索引：扫描音频文件，按「标题|歌手」做归一化匹配 */
public final class LocalLibrary {

    private static final Set<String> AUDIO_EXT = Set.of(
            "flac", "mp3", "m4a", "wav", "ogg", "ape", "wv", "aac", "opus", "wma", "dsf", "dff");

    private static volatile Set<String> cachedKeys = Set.of();
    private static volatile long cachedAt = 0L;
    private static volatile String cachedRoot = "";

    private LocalLibrary() {
    }

    /** 归一化：小写、去掉空白与标点，仅保留字母/数字/汉字 */
    public static String normalize(String text) {
        if (text == null) return "";
        StringBuilder sb = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (Character.isLetterOrDigit(c)) {
                sb.append(Character.toLowerCase(c));
            }
        }
        return sb.toString();
    }

    /** 从文件名解析「歌手 - 标题」 */
    private static void addFromFileName(String name, Set<String> keys) {
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        String title = base;
        String artist = "";
        int sep = base.indexOf(" - ");
        if (sep > 0) {
            artist = base.substring(0, sep).trim();
            title = base.substring(sep + 3).trim();
        }
        String nt = normalize(title);
        if (nt.isEmpty()) return;
        keys.add(nt + "|" + normalize(artist));
        keys.add(nt + "|");
    }

    /** 扫描曲库根目录（结果缓存 60 秒） */
    public static Set<String> keys(Path root) {
        String rootText = root == null ? "" : root.toString();
        long now = System.currentTimeMillis();
        Set<String> current = cachedKeys;
        if (!current.isEmpty() && rootText.equals(cachedRoot) && now - cachedAt < 60_000L) {
            return current;
        }
        Set<String> keys = new HashSet<>();
        if (root != null && Files.isDirectory(root)) {
            try (Stream<Path> stream = Files.walk(root, 8)) {
                stream.limit(60_000).forEach(p -> {
                    if (!Files.isRegularFile(p)) return;
                    String name = p.getFileName().toString();
                    int dot = name.lastIndexOf('.');
                    if (dot <= 0) return;
                    String ext = name.substring(dot + 1).toLowerCase(Locale.ROOT);
                    if (!AUDIO_EXT.contains(ext)) return;
                    addFromFileName(name, keys);
                });
            } catch (IOException ignored) {
            }
        }
        cachedKeys = keys;
        cachedAt = now;
        cachedRoot = rootText;
        return keys;
    }

    /** 判断歌曲是否已在本地曲库（标题+歌手，或仅标题匹配） */
    public static boolean contains(Set<String> keys, String title, String artist) {
        String nt = normalize(title);
        if (nt.isEmpty()) return false;
        String na = normalize(artist);
        if (!na.isEmpty() && keys.contains(nt + "|" + na)) return true;
        return keys.contains(nt + "|");
    }
}
