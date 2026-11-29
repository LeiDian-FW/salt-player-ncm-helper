package io.github.spwncm.ncmhelper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Stream;

/** 为缺少内嵌封面的音频补全封面（FLAC PICTURE / MP3 APIC） */
public final class CoverRepair {

    private static final Set<String> FLAC_EXT = Set.of("flac");
    private static final Set<String> MP3_EXT = Set.of("mp3");

    private CoverRepair() {
    }

    public static String repairAll(Path root, NeteaseCover cover) {
        if (root == null || !Files.isDirectory(root)) return "曲库目录不存在";
        int scanned = 0;
        int fixed = 0;
        int missing = 0;
        int failed = 0;
        try (Stream<Path> stream = Files.walk(root, 8)) {
            for (Path p : stream.limit(120_000).toList()) {
                if (!Files.isRegularFile(p)) continue;
                if (p.toString().contains(".ncm-helper-trash")) continue;
                String name = p.getFileName().toString();
                int dot = name.lastIndexOf('.');
                if (dot <= 0) continue;
                String ext = name.substring(dot + 1).toLowerCase(Locale.ROOT);
                if (!FLAC_EXT.contains(ext) && !MP3_EXT.contains(ext)) continue;
                scanned++;
                boolean has = ext.equals("flac") ? FlacCover.hasPicture(p) : TagWriter.hasMp3Cover(p);
                if (has) continue;
                String base = name.substring(0, dot);
                String title = base;
                String artist = "";
                int sep = base.indexOf(" - ");
                if (sep > 0) {
                    artist = base.substring(0, sep).trim();
                    title = base.substring(sep + 3).trim();
                }
                byte[] image = cover.fetch(title, artist);
                if (image == null) {
                    missing++;
                    continue;
                }
                try {
                    if (ext.equals("flac")) {
                        Path tmp = p.resolveSibling(p.getFileName() + ".cover");
                        FlacCover.embed(p, tmp, image, "");
                        Files.move(tmp, p, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                    } else {
                        TagWriter.write(p, title, artist, "", image);
                    }
                    fixed++;
                } catch (Exception e) {
                    failed++;
                    Log.warn("写封面失败: " + p.getFileName() + " -> " + e);
                }
            }
        } catch (IOException e) {
            return "封面补全失败: " + e;
        }
        Log.info("封面补全: 扫描 " + scanned + "，补全 " + fixed + "，未找到 " + missing + "，失败 " + failed);
        return "扫描 " + scanned + " 个音频，补全封面 " + fixed + " 个，未找到 " + missing + " 个，失败 " + failed + " 个";
    }
}
