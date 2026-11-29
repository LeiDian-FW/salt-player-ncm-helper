package io.github.spwncm.ncmhelper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/** 回收目录：恢复/彻底删除「清理已下载」移出的文件 */
public final class TrashBin {

    private static final String TRASH_DIR = ".ncm-helper-trash";

    private TrashBin() {
    }

    public static Path root(Path library) {
        return library.resolve(TRASH_DIR);
    }

    /** 最近一次清理的批次目录（按时间戳目录名倒序） */
    public static Path latest(Path library) throws IOException {
        Path root = root(library);
        if (!Files.isDirectory(root)) return null;
        try (Stream<Path> stream = Files.list(root)) {
            return stream.filter(Files::isDirectory)
                    .max(Comparator.comparing(p -> p.getFileName().toString()))
                    .orElse(null);
        }
    }

    /** 回收目录概况：批次数量、文件数、体积 */
    public static String summary(Path library) {
        Path root = root(library);
        if (!Files.isDirectory(root)) return "回收目录为空";
        int batches = 0;
        long files = 0;
        long bytes = 0;
        try (Stream<Path> stream = Files.walk(root)) {
            List<Path> all = stream.toList();
            for (Path p : all) {
                if (Files.isDirectory(p) && p.getParent() != null && p.getParent().equals(root)) batches++;
                if (Files.isRegularFile(p)) {
                    files++;
                    try {
                        bytes += Files.size(p);
                    } catch (IOException ignored) {
                    }
                }
            }
        } catch (IOException e) {
            return "回收目录读取失败: " + e;
        }
        return "回收目录：" + batches + " 个批次，" + files + " 个文件，" + (bytes / 1024 / 1024) + " MB";
    }

    /** 恢复最近一次清理（不覆盖已存在文件） */
    public static String restoreLast(Path library) {
        try {
            Path batch = latest(library);
            if (batch == null) return "没有可恢复的清理记录";
            int restored = 0;
            int skipped = 0;
            List<Path> emptyDirs = new ArrayList<>();
            try (Stream<Path> stream = Files.walk(batch)) {
                for (Path p : stream.toList()) {
                    if (Files.isDirectory(p)) {
                        emptyDirs.add(p);
                        continue;
                    }
                    String name = p.getFileName().toString();
                    if (name.equals("_manifest.json")) continue;
                    Path rel = batch.relativize(p);
                    Path dest = library.resolve(rel);
                    if (Files.exists(dest)) {
                        // 目标已存在：删除回收目录里的重复副本，避免批次残留
                        skipped++;
                        Files.deleteIfExists(p);
                        continue;
                    }
                    Files.createDirectories(dest.getParent());
                    Files.move(p, dest);
                    restored++;
                }
            }
            for (Path p : new java.util.ArrayList<>(emptyDirs)) {
                try {
                    if (Files.isDirectory(p)) {
                        try (Stream<Path> s = Files.list(p)) {
                            if (s.findAny().isEmpty()) Files.deleteIfExists(p);
                        }
                    }
                } catch (IOException ignored) {
                }
            }
            try {
                Files.deleteIfExists(batch.resolve("_manifest.json"));
                Files.deleteIfExists(batch);
            } catch (IOException ignored) {
            }
            Log.info("恢复清理: 恢复 " + restored + "，跳过 " + skipped + "（已存在）");
            return "已恢复 " + restored + " 个文件" + (skipped > 0 ? "，跳过 " + skipped + " 个已存在文件" : "");
        } catch (IOException e) {
            return "恢复失败: " + e;
        }
    }

    /** 彻底删除回收目录（不可恢复） */
    public static String purge(Path library) {
        Path root = root(library);
        if (!Files.isDirectory(root)) return "回收目录为空";
        long files = 0;
        long bytes = 0;
        try (Stream<Path> stream = Files.walk(root)) {
            for (Path p : stream.toList()) {
                if (Files.isRegularFile(p)) {
                    files++;
                    try {
                        bytes += Files.size(p);
                    } catch (IOException ignored) {
                    }
                }
            }
        } catch (IOException ignored) {
        }
        try (Stream<Path> stream = Files.walk(root)) {
            for (Path p : stream.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(p);
            }
        } catch (IOException e) {
            return "删除失败: " + e;
        }
        Log.info("彻底删除回收目录: " + files + " 个文件，" + (bytes / 1024 / 1024) + " MB");
        return "已彻底删除 " + files + " 个文件，释放 " + (bytes / 1024 / 1024) + " MB";
    }
}
