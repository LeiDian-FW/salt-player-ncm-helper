package io.github.spwncm.ncmhelper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

/** 曲库去重：同一「标题+歌手」只保留一份，其余移入回收目录 */
public final class DedupeLibrary {

    private static final java.util.Set<String> AUDIO_EXT = java.util.Set.of(
            "flac", "mp3", "m4a", "wav", "ogg", "ape", "wv", "aac", "opus", "wma", "dsf", "dff");

    private DedupeLibrary() {
    }

    /** 一组重复文件（第一个为保留项） */
    public static final class Group {
        public final String key;
        public final List<Path> files;

        public Group(String key, List<Path> files) {
            this.key = key;
            this.files = files;
        }
    }

    private static String keyOf(Path p) {
        String name = p.getFileName().toString();
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        String title = base;
        String artist = "";
        int sep = base.indexOf(" - ");
        if (sep > 0) {
            artist = base.substring(0, sep).trim();
            title = base.substring(sep + 3).trim();
        }
        // 去掉常见的 "(1)"/" (2)" 副本后缀，避免同一首歌被当成不同曲目
        title = title.replaceAll("\\s*\\(\\d+\\)\\s*$", "");
        return LocalLibrary.normalize(title) + "|" + LocalLibrary.normalize(artist);
    }

    /** 扫描重复组（保留优先级：FLAC > 320k/mp3 > 其它，其次文件更大，再次更新） */
    public static List<Group> scan(Path root) throws IOException {
        Map<String, List<Path>> map = new LinkedHashMap<>();
        if (root != null && Files.isDirectory(root)) {
            try (Stream<Path> stream = Files.walk(root, 8)) {
                stream.limit(120_000).forEach(p -> {
                    if (!Files.isRegularFile(p)) return;
                    if (p.toString().contains(".ncm-helper-trash")) return;
                    String name = p.getFileName().toString();
                    int dot = name.lastIndexOf('.');
                    if (dot <= 0) return;
                    String ext = name.substring(dot + 1).toLowerCase(Locale.ROOT);
                    if (!AUDIO_EXT.contains(ext)) return;
                    map.computeIfAbsent(keyOf(p), k -> new ArrayList<>()).add(p);
                });
            }
        }
        Comparator<Path> keepFirst = (a, b) -> {
            int ea = rank(a), eb = rank(b);
            if (ea != eb) return Integer.compare(eb, ea);
            try {
                long sa = Files.size(a), sb = Files.size(b);
                if (sa != sb) return Long.compare(sb, sa);
                return Long.compare(Files.getLastModifiedTime(b).toMillis(), Files.getLastModifiedTime(a).toMillis());
            } catch (IOException e) {
                return 0;
            }
        };
        List<Group> out = new ArrayList<>();
        for (Map.Entry<String, List<Path>> e : map.entrySet()) {
            if (e.getValue().size() < 2) continue;
            List<Path> files = new ArrayList<>(e.getValue());
            files.sort(keepFirst);
            out.add(new Group(e.getKey(), files));
        }
        return out;
    }

    private static int rank(Path p) {
        String n = p.getFileName().toString().toLowerCase(Locale.ROOT);
        if (n.endsWith(".flac")) return 3;
        if (n.endsWith(".mp3")) return 2;
        return 1;
    }

    /** 统计多余文件数与体积 */
    public static long[] stats(List<Group> groups) {
        long files = 0;
        long bytes = 0;
        for (Group g : groups) {
            for (int i = 1; i < g.files.size(); i++) {
                files++;
                try {
                    bytes += Files.size(g.files.get(i));
                } catch (IOException ignored) {
                }
            }
        }
        return new long[]{files, bytes};
    }

    /** 把重复项（每组保留第一份）移入回收目录，返回结果描述 */
    public static String removeDuplicates(Path root, List<Group> groups) {
        if (groups.isEmpty()) return "没有发现重复歌曲";
        String stamp = new java.text.SimpleDateFormat("yyyyMMdd_HHmmss").format(new java.util.Date());
        Path trash = TrashBin.root(root).resolve(stamp + "-dedupe");
        int moved = 0;
        long bytes = 0;
        StringBuilder manifest = new StringBuilder("{\"time\":\"" + stamp + "\",\"files\":[");
        try {
            for (Group g : groups) {
                for (int i = 1; i < g.files.size(); i++) {
                    Path f = g.files.get(i);
                    if (!Files.isRegularFile(f)) continue;
                    Path rel = root.relativize(f);
                    Path dest = trash.resolve(rel);
                    Files.createDirectories(dest.getParent());
                    bytes += Files.size(f);
                    Files.move(f, dest, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                    if (moved > 0) manifest.append(',');
                    manifest.append('"').append(rel.toString().replace("\\", "\\\\").replace("\"", "\\\"")).append('"');
                    moved++;
                }
            }
            Files.createDirectories(trash);
            manifest.append("]}");
            Files.writeString(trash.resolve("_manifest.json"), manifest.toString());
        } catch (IOException e) {
            return "去重失败: " + e;
        }
        Log.info("曲库去重: 重复组 " + groups.size() + "，移出 " + moved + " 个文件，" + (bytes / 1024 / 1024) + " MB");
        return "已移出 " + moved + " 个重复文件（" + (bytes / 1024 / 1024) + " MB）到回收目录";
    }
}
