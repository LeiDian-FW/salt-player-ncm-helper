package io.github.spwncm.ncmhelper;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

/** 按文件内容哈希识别真正的重复音频（同音频不同文件名也能识别） */
public final class HashDedupe {

    private static final java.util.Set<String> AUDIO_EXT = java.util.Set.of(
            "flac", "mp3", "m4a", "wav", "ogg", "ape", "wv", "aac", "opus", "wma", "dsf", "dff");
    private static final int CHUNK = 64 * 1024;

    private HashDedupe() {
    }

    /** 快速哈希：文件大小 + 头/中/尾各 64KB（用于同尺寸候选的初筛） */
    private static String quickHash(Path p, long size) throws IOException {
        MessageDigest md;
        try {
            md = MessageDigest.getInstance("SHA-256");
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IOException("SHA-256 不可用", e);
        }
        md.update((byte) (size >>> 56));
        md.update((byte) (size >>> 48));
        md.update((byte) (size >>> 40));
        md.update((byte) (size >>> 32));
        md.update((byte) (size >>> 24));
        md.update((byte) (size >>> 16));
        md.update((byte) (size >>> 8));
        md.update((byte) size);
        long[] offsets = {0, Math.max(0, size / 2 - CHUNK / 2), Math.max(0, size - CHUNK)};
        for (long off : offsets) {
            try (java.io.RandomAccessFile raf = new java.io.RandomAccessFile(p.toFile(), "r")) {
                raf.seek(off);
                byte[] buf = new byte[(int) Math.min(CHUNK, size)];
                int read = raf.read(buf);
                if (read > 0) md.update(buf, 0, read);
            }
        }
        return toHex(md.digest());
    }

    /** 完整文件 SHA-256 */
    private static String fullHash(Path p) throws IOException {
        MessageDigest md;
        try {
            md = MessageDigest.getInstance("SHA-256");
        } catch (Exception e) {
            return quickHash(p, Files.size(p));
        }
        try (InputStream in = Files.newInputStream(p)) {
            byte[] buf = new byte[1 << 20];
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
        }
        return toHex(md.digest());
    }

    private static String toHex(byte[] b) {
        StringBuilder sb = new StringBuilder(b.length * 2);
        for (byte x : b) sb.append(String.format("%02x", x));
        return sb.toString();
    }

    /** 按内容哈希扫描重复组：保留 FLAC/更大/更新的一份 */
    public static List<DedupeLibrary.Group> scan(Path root) throws IOException {
        Map<Long, List<Path>> bySize = new HashMap<>();
        if (root != null && Files.isDirectory(root)) {
            try (Stream<Path> stream = Files.walk(root, 8)) {
                for (Path p : stream.limit(120_000).toList()) {
                    if (!Files.isRegularFile(p)) continue;
                    if (p.toString().contains(".ncm-helper-trash")) continue;
                    String name = p.getFileName().toString();
                    int dot = name.lastIndexOf('.');
                    if (dot <= 0) continue;
                    if (!AUDIO_EXT.contains(name.substring(dot + 1).toLowerCase(Locale.ROOT))) continue;
                    long size;
                    try {
                        size = Files.size(p);
                    } catch (IOException e) {
                        continue;
                    }
                    if (size <= 0) continue;
                    bySize.computeIfAbsent(size, k -> new ArrayList<>()).add(p);
                }
            }
        }
        Map<String, List<Path>> byHash = new HashMap<>();
        for (Map.Entry<Long, List<Path>> e : bySize.entrySet()) {
            if (e.getValue().size() < 2) continue;
            Map<String, List<Path>> quick = new HashMap<>();
            for (Path p : e.getValue()) {
                try {
                    quick.computeIfAbsent(quickHash(p, e.getKey()), k -> new ArrayList<>()).add(p);
                } catch (IOException ignored) {
                }
            }
            for (List<Path> candidates : quick.values()) {
                if (candidates.size() < 2) continue;
                for (Path p : candidates) {
                    try {
                        byHash.computeIfAbsent(fullHash(p), k -> new ArrayList<>()).add(p);
                    } catch (IOException ignored) {
                    }
                }
            }
        }
        Comparator<Path> keepFirst = (a, b) -> {
            int ea = rank(a);
            int eb = rank(b);
            if (ea != eb) return Integer.compare(eb, ea);
            try {
                long sa = Files.size(a);
                long sb = Files.size(b);
                if (sa != sb) return Long.compare(sb, sa);
                return Long.compare(Files.getLastModifiedTime(b).toMillis(),
                        Files.getLastModifiedTime(a).toMillis());
            } catch (IOException e) {
                return 0;
            }
        };
        List<DedupeLibrary.Group> out = new ArrayList<>();
        for (Map.Entry<String, List<Path>> e : byHash.entrySet()) {
            if (e.getValue().size() < 2) continue;
            List<Path> files = new ArrayList<>(e.getValue());
            files.sort(keepFirst);
            out.add(new DedupeLibrary.Group(e.getKey(), files));
        }
        return out;
    }

    private static int rank(Path p) {
        String n = p.getFileName().toString().toLowerCase(Locale.ROOT);
        if (n.endsWith(".flac")) return 3;
        if (n.endsWith(".mp3")) return 2;
        return 1;
    }
}
