package io.github.spwncm.ncmhelper;

import java.awt.Toolkit;
import java.awt.datatransfer.Clipboard;
import java.awt.datatransfer.DataFlavor;

/**
 * 原生 Compose 界面（Kotlin）与插件 Java 逻辑之间的桥接层。
 * Kotlin 侧通过本类读取登录状态、发起登录、轮询扫码；本类通过反射控制原生面板的显隐，
 * 避免 Java 与 Kotlin 源码之间的循环编译依赖。
 */
public final class NeteaseUiBridge {

    private static volatile NeteaseClient client;
    private static volatile String nativeUiClass = "io.github.spwncm.ncmhelper.ui.NeteaseNativeUi";

    private NeteaseUiBridge() {
    }

    static void bind(NeteaseClient neteaseClient) {
        client = neteaseClient;
    }

    /** 原生界面是否可用（Hook 安装成功） */
    public static boolean nativeAvailable() {
        return Boolean.TRUE.equals(invokeStatic("isInstalled", new Class<?>[0]));
    }

    /** 打开原生面板 */
    public static void openPanel() {
        invokeStatic("setVisible", new Class<?>[]{boolean.class}, true);
    }

    /** 内嵌打开网易云页面（1.20.0 下走路由导航） */
    public static void openEmbedded() {
        invokeStatic("openFromExternal", new Class<?>[0]);
    }

    /** 关闭原生面板 */
    public static void closePanel() {
        invokeStatic("setVisible", new Class<?>[]{boolean.class}, false);
    }

    /** 注入点未生效时切换下一个候选，返回是否安装成功 */
    public static boolean retryNextCandidate() {
        return Boolean.TRUE.equals(invokeStatic("retryNextCandidate", new Class<?>[0]));
    }

    /** 当前注入点描述 */
    public static String currentTarget() {
        Object v = invokeStatic("currentTarget", new Class<?>[0]);
        return v == null ? "未安装" : String.valueOf(v);
    }

    /** 原生 Hook 实际被调用次数 */
    public static int hookHits() {
        Object v = invokeStatic("hookHits", new Class<?>[0]);
        return v instanceof Integer i ? i : 0;
    }

    /** 侧边栏入口是否已内嵌可用 */
    public static boolean embedded() {
        return Boolean.TRUE.equals(invokeStatic("isEmbedded", new Class<?>[0]));
    }

    /** 侧边栏 Hook 命中次数 */
    public static int sidebarHits() {
        Object v = invokeStatic("sidebarHitCount", new Class<?>[0]);
        return v instanceof Integer i ? i : 0;
    }

    /** 内嵌覆盖层 Hook 命中次数 */
    public static int overlayHits() {
        Object v = invokeStatic("overlayHitCount", new Class<?>[0]);
        return v instanceof Integer i ? i : 0;
    }

    /** 面板显隐状态 */
    public static boolean panelVisible() {
        Object v = invokeStatic("isVisible", new Class<?>[0]);
        return Boolean.TRUE.equals(v);
    }

    /** 插件停用时卸载 Hook */
    public static void uninstall() {
        invokeStatic("uninstall", new Class<?>[0]);
    }

    // ---------------- 供 Kotlin 调用 ----------------
    /** 下载进度回调（由 Kotlin 实现，回调发生在下载线程） */
    public interface ProgressSink {
        void status(String text);

        void song(int index, int total, String name, String artist);

        void progress(float fraction);

        void stats(String text);

        void done(String summary);

        void error(String message);
    }

    private static volatile boolean downloadCancelled;

    /** 搜索（阻塞，调用方需在 IO 线程） */
    public static java.util.List<NeteaseClient.Song> search(String keyword, int limit) throws Exception {
        NeteaseClient c = client;
        if (c == null) throw new IllegalStateException("插件未就绪");
        return c.search(keyword, limit);
    }

    /** 歌单（阻塞） */
    public static java.util.List<NeteaseClient.Song> playlist(long id) throws Exception {
        NeteaseClient c = client;
        if (c == null) throw new IllegalStateException("插件未就绪");
        return c.playlist(id);
    }

    /** 我喜欢的音乐（阻塞） */
    public static java.util.List<NeteaseClient.Song> likes() throws Exception {
        NeteaseClient c = client;
        if (c == null) throw new IllegalStateException("插件未就绪");
        return c.myLikes();
    }

    private static volatile String lastSearchKeyword = "";

    /** 设置搜索关键词（发现页搜索用） */
    public static void setSearchKeyword(String keyword) {
        lastSearchKeyword = keyword == null ? "" : keyword;
    }

    /** 发现页数据：tab = playlist / newsong / mine / daily / roam / search */
    public static java.util.List<NeteaseClient.Card> discovery(String tab) throws Exception {
        NeteaseClient c = client;
        if (c == null) throw new IllegalStateException("插件未就绪");
        return switch (tab) {
            case "playlist" -> c.recommendPlaylists(20);
            case "newsong" -> c.newSongs(20);
            case "mine" -> c.myPlaylists();
            case "daily" -> c.dailySongs();
            case "roam" -> c.hotSongs(10);
            case "search" -> c.searchCards(lastSearchKeyword, 10);
            default -> throw new IllegalArgumentException("未知页签: " + tab);
        };
    }

    /** 封面缓存目录（插件数据目录下 covers/） */
    public static String cacheDir() {
        MainPlugin p = MainPlugin.instance();
        if (p == null) return "";
        java.nio.file.Path dir = p.dataDirRef().resolve("covers2");
        try {
            java.nio.file.Files.createDirectories(dir);
        } catch (Exception ignored) {
        }
        return dir.toString();
    }

    /** 网易云图片缩略图参数（大幅减少下载体积、提升加载速度） */
    private static String withThumb(String url, int size) {
        if (url == null || url.isEmpty()) return url;
        if (url.contains("param=")) return url;
        String sep = url.contains("?") ? "&" : "?";
        return url + sep + "param=" + size + "y" + size;
    }

    /** 下载封面图片字节（取原图 JPEG，避免缩略图接口返回宿主无法解码的 WebP） */
    public static byte[] cover(String url) {
        NeteaseClient c = client;
        if (c == null || url == null || url.isEmpty()) return null;
        try {
            return c.fetchBytes(url);
        } catch (Exception e) {
            return null;
        }
    }

    /** 下载头像字节 */
    public static byte[] avatarImage(String url) {
        return cover(url);
    }

    /** 账号歌单数量（阻塞，调用方需在后台线程） */
    public static int myPlaylistCount() {
        NeteaseClient c = client;
        if (c == null || !c.isLoggedIn()) return 0;
        try {
            return c.myPlaylists().size();
        } catch (Exception e) {
            return 0;
        }
    }

    /** 下载单曲（发现页卡片点击） */
    public static void downloadCard(long id, String name, String artist, String kind, ProgressSink sink) {
        if ("playlist".equals(kind)) {
            downloadAsync("playlist", String.valueOf(id), downloadLimit(), sink);
            return;
        }
        Thread t = new Thread(() -> {
            try {
                MainPlugin p = MainPlugin.instance();
                if (p == null) throw new IllegalStateException("插件未就绪");
                NeteaseClient.Song song = new NeteaseClient.Song();
                song.id = id;
                song.name = name == null ? "" : name;
                if (artist != null && !artist.isBlank()) song.artists.add(artist);
                NeteaseDownloader dl = new NeteaseDownloader(client,
                        java.nio.file.Paths.get(p.neteaseLibraryPath()), p.historyRef());
                dl.download(java.util.List.of(song), 1, true, new NativeDownloadListener(sink));
            } catch (Throwable e) {
                sink.error(String.valueOf(e));
            }
        }, "netease-native-song-download");
        t.setDaemon(true);
        t.start();
    }

    /** 当前下载音质设置：auto / lossless / high / hires */
    public static String quality() {
        MainPlugin p = MainPlugin.instance();
        return p == null ? "auto" : p.neteaseQuality();
    }

    /** 设置下载音质（会持久化到配置） */
    public static void setQuality(String value) {
        MainPlugin p = MainPlugin.instance();
        if (p != null) p.setNeteaseQuality(value);
    }

    /** 本地曲库根目录 */
    public static String libraryRoot() {
        MainPlugin p = MainPlugin.instance();
        return p == null ? "" : p.neteaseLibraryPath();
    }

    /** 标记每首曲目是否已在本地曲库（阻塞，需在后台线程调用） */
    public static boolean[] libraryFlags(java.util.List<NeteaseClient.Song> tracks) {
        boolean[] flags = new boolean[tracks.size()];
        try {
            MainPlugin p = MainPlugin.instance();
            java.nio.file.Path root = java.nio.file.Paths.get(
                    p == null ? "" : p.neteaseLibraryPath());
            java.util.Set<String> keys = LocalLibrary.keys(root);
            for (int i = 0; i < tracks.size(); i++) {
                NeteaseClient.Song song = tracks.get(i);
                flags[i] = LocalLibrary.contains(keys, song.name, song.artistText());
            }
        } catch (Throwable ignored) {
        }
        return flags;
    }

    /** 把歌单里已下载的曲目移入回收目录（可恢复），返回执行结果描述 */
    public static String cleanupPlaylist(long playlistId) {
        MainPlugin p = MainPlugin.instance();
        if (p == null) return "插件未就绪";
        try {
            NeteaseClient c = client;
            if (c == null) return "插件未就绪";
            java.util.List<NeteaseClient.Song> tracks = c.playlist(playlistId);
            java.nio.file.Path root = java.nio.file.Paths.get(p.neteaseLibraryPath());
            java.util.Map<String, java.util.List<java.nio.file.Path>> index = LocalLibrary.filesIndex(root);
            java.util.LinkedHashSet<java.nio.file.Path> files = new java.util.LinkedHashSet<>();
            for (NeteaseClient.Song s : tracks) {
                java.util.List<java.nio.file.Path> hit = index.get(LocalLibrary.normalize(s.name) + "|" + LocalLibrary.normalize(s.artistText()));
                if (hit == null) hit = index.get(LocalLibrary.normalize(s.name) + "|");
                if (hit != null) files.addAll(hit);
            }
            if (files.isEmpty()) return "本歌单没有已下载的曲目";
            String stamp = new java.text.SimpleDateFormat("yyyyMMdd_HHmmss").format(new java.util.Date());
            java.nio.file.Path trash = root.resolve(".ncm-helper-trash").resolve(stamp);
            long bytes = 0;
            int moved = 0;
            int lyrics = 0;
            java.util.List<String> movedRel = new java.util.ArrayList<>();
            for (java.nio.file.Path f : files) {
                if (!java.nio.file.Files.isRegularFile(f)) continue;
                java.nio.file.Path rel = root.relativize(f);
                java.nio.file.Path dest = trash.resolve(rel);
                java.nio.file.Files.createDirectories(dest.getParent());
                bytes += java.nio.file.Files.size(f);
                java.nio.file.Files.move(f, dest, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                movedRel.add(rel.toString());
                moved++;
                for (String ext : new String[]{".lrc", ".LRC"}) {
                    java.nio.file.Path sc = f.resolveSibling(f.getFileName().toString().replaceAll("\\.[^.]+$", "") + ext);
                    if (java.nio.file.Files.isRegularFile(sc)) {
                        java.nio.file.Path sd = trash.resolve(root.relativize(sc));
                        java.nio.file.Files.createDirectories(sd.getParent());
                        java.nio.file.Files.move(sc, sd, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                        lyrics++;
                        break;
                    }
                }
            }
            java.nio.file.Files.createDirectories(trash);
            StringBuilder manifest = new StringBuilder();
            manifest.append("{\"playlistId\":").append(playlistId)
                    .append(",\"time\":\"").append(stamp).append("\",\"files\":[");
            for (int i = 0; i < movedRel.size(); i++) {
                if (i > 0) manifest.append(',');
                manifest.append('"').append(movedRel.get(i).replace("\\", "\\\\").replace("\"", "\\\"")).append('"');
            }
            manifest.append("]}");
            java.nio.file.Files.writeString(trash.resolve("_manifest.json"), manifest.toString());
            String summary = "已移出 " + moved + " 个文件（" + (bytes / 1024 / 1024) + " MB），歌词 " + lyrics + " 个";
            Log.info("清理歌单: " + summary + " -> " + trash);
            return summary + "；回收目录: " + trash;
        } catch (Throwable t) {
            Log.warn("清理歌单失败: " + t);
            return "清理失败: " + t;
        }
    }

    /** 回收目录概况 */
    public static String trashSummary() {
        MainPlugin p = MainPlugin.instance();
        if (p == null) return "插件未就绪";
        return TrashBin.summary(java.nio.file.Paths.get(p.neteaseLibraryPath()));
    }

    /** 恢复最近一次清理 */
    public static String restoreLastCleanup() {
        MainPlugin p = MainPlugin.instance();
        if (p == null) return "插件未就绪";
        return TrashBin.restoreLast(java.nio.file.Paths.get(p.neteaseLibraryPath()));
    }

    /** 彻底删除回收目录 */
    public static String purgeTrash() {
        MainPlugin p = MainPlugin.instance();
        if (p == null) return "插件未就绪";
        return TrashBin.purge(java.nio.file.Paths.get(p.neteaseLibraryPath()));
    }

    /** 歌单曲目列表（阻塞，调用方需在后台线程） */
    public static java.util.List<NeteaseClient.Song> playlistTracks(long playlistId) throws Exception {
        NeteaseClient c = client;
        if (c == null) throw new IllegalStateException("插件未就绪");
        return c.playlist(playlistId);
    }

    /** 下载歌单中用户勾选的曲目（异步，不限数量） */
    public static void downloadPicked(long playlistId, int[] indices, ProgressSink sink) {
        downloadCancelled = false;
        Thread t = new Thread(() -> {
            try {
                MainPlugin p = MainPlugin.instance();
                if (p == null) throw new IllegalStateException("插件未就绪");
                java.util.List<NeteaseClient.Song> all = playlistTracks(playlistId);
                java.util.List<NeteaseClient.Song> picked = new java.util.ArrayList<>();
                for (int index : indices) {
                    if (index >= 0 && index < all.size()) picked.add(all.get(index));
                }
                if (picked.isEmpty()) {
                    sink.error("没有勾选曲目");
                    return;
                }
                NeteaseDownloader dl = new NeteaseDownloader(client,
                        java.nio.file.Paths.get(p.neteaseLibraryPath()), p.historyRef());
                dl.download(picked, picked.size(), true, new NativeDownloadListener(sink));
            } catch (NeteaseClient.DownloadCancelled e) {
                sink.error("已取消");
            } catch (Throwable e) {
                sink.error(String.valueOf(e));
            }
        }, "netease-picked-download");
        t.setDaemon(true);
        t.start();
    }

    /** 下载列表中的歌曲（异步），kind: search / playlist / likes */
    public static void downloadAsync(String kind, String argument, int limit, ProgressSink sink) {
        downloadCancelled = false;
        Thread t = new Thread(() -> {
            try {
                MainPlugin p = MainPlugin.instance();
                if (p == null) throw new IllegalStateException("插件未就绪");
                java.util.List<NeteaseClient.Song> songs;
                switch (kind) {
                    case "playlist" -> songs = playlist(Long.parseLong(argument.strip()));
                    case "likes" -> songs = likes();
                    default -> songs = search(argument.strip(), Math.max(limit * 3, 30));
                }
                if (songs.isEmpty()) {
                    sink.error("没有可下载的歌曲");
                    return;
                }
                NeteaseDownloader dl = new NeteaseDownloader(client, java.nio.file.Paths.get(p.neteaseLibraryPath()), p.historyRef()).quality(p.neteaseQuality());
                dl.download(songs, limit, true, new NativeDownloadListener(sink));
            } catch (NeteaseClient.DownloadCancelled e) {
                sink.error("已取消");
            } catch (Throwable e) {
                sink.error(String.valueOf(e));
            }
        }, "netease-native-download");
        t.setDaemon(true);
        t.start();
    }

    /** 原生界面的下载监听（同时支持取消） */
    private static final class NativeDownloadListener
            implements NeteaseDownloader.Listener, NeteaseDownloader.Cancellable {
        private final ProgressSink sink;

        NativeDownloadListener(ProgressSink sink) {
            this.sink = sink;
        }

        @Override public void onStart(int total) { sink.stats("0 / " + total); }

        @Override public void onSong(int index, int total, NeteaseClient.Song song) {
            sink.song(index, total, song.name, song.artistText());
        }

        @Override public void onBytes(long done, long fileTotal) {
            sink.progress(fileTotal > 0 ? (float) Math.min(1.0, done / (double) fileTotal) : 0f);
        }

        @Override public void onResult(String status, String message) { sink.stats(status + " | " + message); }

        @Override public void onFinish(String summary) { sink.done(summary); }

        @Override public boolean isCancelled() { return downloadCancelled; }
    }

    /** 取消原生界面发起的下载 */
    public static void downloadCancel() {
        downloadCancelled = true;
    }

    public static boolean downloadCancelled() {
        return downloadCancelled;
    }
    public static boolean loggedIn() {
        return client != null && client.isLoggedIn();
    }

    public static String statusText() {
        NeteaseClient c = client;
        if (c == null) return "插件未就绪";
        if (!c.isLoggedIn()) return "未登录";
        String nick = c.nickname();
        return nick.isEmpty() ? "已登录" : "已登录：" + nick;
    }

    /** 刷新账号资料（昵称/头像/uid） */
    public static void refreshProfile() {
        NeteaseClient c = client;
        if (c != null && c.isLoggedIn()) c.refreshProfile();
    }

    /** 账号 uid（未登录为 0） */
    public static long uid() {
        NeteaseClient c = client;
        return c == null ? 0L : c.uid();
    }

    /** 退出登录（清除本地 Cookie） */
    public static void logout() {
        NeteaseClient c = client;
        if (c != null) c.logout();
    }

    /** 已登录账号头像 URL（未登录或未获取到为空串） */
    public static String avatarUrl() {
        NeteaseClient c = client;
        return c == null ? "" : c.avatarUrl();
    }

    public static String nickname() {
        NeteaseClient c = client;
        return c == null ? "" : c.nickname();
    }

    /** 从剪贴板读取 Cookie 登录，返回提示文本 */
    public static String clipboardLogin() {
        NeteaseClient c = client;
        if (c == null) return "插件未就绪";
        String text;
        try {
            Clipboard cb = Toolkit.getDefaultToolkit().getSystemClipboard();
            Object data = cb.getData(DataFlavor.stringFlavor);
            text = data == null ? "" : String.valueOf(data).strip();
        } catch (Exception e) {
            return "读取剪贴板失败: " + e.getMessage();
        }
        if (text.isEmpty()) return "剪贴板为空，请先复制 MUSIC_U";
        text = text.replace("\r", "").replace("\n", " ").replace("\"", "").strip();
        if (!text.contains("MUSIC_U") && !text.contains("=")) return "剪贴板内容不像 Cookie";
        boolean ok = c.loginWithCookie(text);
        if (ok) {
            String nick = c.nickname();
            return "登录成功" + (nick.isEmpty() ? "" : "：" + nick);
        }
        return "Cookie 无效或已过期";
    }

    /** 申请扫码 key（失败抛异常） */
    public static String requestQrKey() throws Exception {
        NeteaseClient c = client;
        if (c == null) throw new IllegalStateException("插件未就绪");
        return c.requestQrKey().key;
    }

    /** 轮询扫码状态：800 过期 / 801 等待 / 802 待确认 / 803 成功；异常返回 -1 */
    public static int pollQr(String key) {
        NeteaseClient c = client;
        if (c == null || key == null || key.isEmpty()) return -1;
        try {
            NeteaseClient.QrSession session = new NeteaseClient.QrSession(key, "api", 1);
            return c.pollQr(session).code;
        } catch (Exception e) {
            Log.warn("原生界面扫码轮询失败: " + e.getMessage());
            return -1;
        }
    }

    public static String libraryPath() {
        MainPlugin p = MainPlugin.instance();
        return p == null ? "D:\\music" : p.neteaseLibraryPath();
    }

    public static int downloadLimit() {
        MainPlugin p = MainPlugin.instance();
        return p == null ? 10 : p.neteaseDownloadLimit();
    }

    public static boolean downloadLimitValid() {
        MainPlugin p = MainPlugin.instance();
        return p == null || p.neteaseDownloadLimitValid();
    }

    /** 开始下载（kind: playlist / search / likes），进度通过配置页已有的转换记录与提示反馈 */
    public static String startDownload(String kind, String argument) {
        MainPlugin p = MainPlugin.instance();
        if (p == null) return "插件未就绪";
        if (!p.neteaseEnabledNow()) return "请先在配置中启用网易云功能";
        if (!loggedIn()) return "请先登录网易云";
        if (!p.neteaseDownloadLimitValid()) return "「每次最多下载数」需填写 1-50 的整数";
        try {
            switch (kind) {
                case "playlist" -> p.startPlaylistDownload(Long.parseLong(argument.strip()));
                case "search" -> p.startSearchDownload(argument.strip());
                case "likes" -> p.startLikesDownload();
                default -> {
                    return "未知下载类型";
                }
            }
            return "已开始下载";
        } catch (NumberFormatException e) {
            return "歌单 ID 需为数字";
        } catch (Exception e) {
            return "下载失败: " + e.getMessage();
        }
    }

    // ---------------- 反射调用 Kotlin ----------------
    private static Object invokeStatic(String method, Class<?>[] types, Object... args) {
        try {
            Class<?> c = Class.forName(nativeUiClass, true, NeteaseUiBridge.class.getClassLoader());
            java.lang.reflect.Method m = c.getMethod(method, types);
            return m.invoke(null, args);
        } catch (ClassNotFoundException e) {
            return null;
        } catch (Exception e) {
            Log.warn("原生界面调用失败(" + method + "): " + e);
            return null;
        }
    }
}
