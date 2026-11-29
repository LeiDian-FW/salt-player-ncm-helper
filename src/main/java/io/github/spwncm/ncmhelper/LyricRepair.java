package io.github.spwncm.ncmhelper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.stream.Stream;

/** 修复曲库中损坏的 .lrc（网易云富文本 JSON 被原样写入） */
public final class LyricRepair {

    private LyricRepair() {
    }

    /** 扫描并修复；返回结果描述 */
    public static String repairAll(Path root, NeteaseLyrics lyrics) {
        if (root == null || !Files.isDirectory(root)) return "曲库目录不存在";
        int scanned = 0;
        int fixed = 0;
        int removed = 0;
        int failed = 0;
        try (Stream<Path> stream = Files.walk(root, 8)) {
            for (Path p : stream.limit(120_000).toList()) {
                if (!Files.isRegularFile(p)) continue;
                String name = p.getFileName().toString();
                if (!name.toLowerCase(Locale.ROOT).endsWith(".lrc")) continue;
                if (p.toString().contains(".ncm-helper-trash")) continue;
                String text;
                try {
                    text = Files.readString(p, StandardCharsets.UTF_8);
                } catch (IOException e) {
                    continue;
                }
                scanned++;
                if (!text.contains("\"tx\"")) continue;
                String baseName = name.substring(0, name.length() - 4);
                String title = baseName;
                String artist = "";
                int sep = baseName.indexOf(" - ");
                if (sep > 0) {
                    artist = baseName.substring(0, sep).trim();
                    title = baseName.substring(sep + 3).trim();
                }
                String fixedLrc = null;
                try {
                    fixedLrc = lyrics.getLyrics(title, artist, "");
                } catch (Exception ignored) {
                }
                try {
                    if (fixedLrc == null || fixedLrc.isBlank()) {
                        Files.deleteIfExists(p);
                        removed++;
                    } else {
                        Files.writeString(p, fixedLrc, StandardCharsets.UTF_8);
                        fixed++;
                    }
                } catch (IOException e) {
                    failed++;
                }
            }
        } catch (IOException e) {
            return "修复失败: " + e;
        }
        Log.info("歌词修复: 扫描 " + scanned + "，修复 " + fixed + "，删除 " + removed + "，失败 " + failed);
        return "扫描 " + scanned + " 个歌词，修复 " + fixed + " 个，删除无歌词 " + removed + " 个，失败 " + failed + " 个";
    }
}
