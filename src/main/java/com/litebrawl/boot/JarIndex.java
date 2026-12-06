package com.litebrawl.boot;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

/**
 * {@code libraries/} 与 {@code versions/} 下的 jar 列表（带缓存）。
 *
 * <p>Paper 服务端的 {@code libraries/} 动辄几百个 jar，每次启动都递归走一遍纯属白费 IO，
 * 而这些 jar 几乎只有升级服务端时才动。所以这里按「走过的目录 mtime + 每个 jar 的 mtime/大小」
 * 做缓存：都没变就直接复用上次的结果，连目录都不用再走一遍。</p>
 *
 * <p>缓存默认落在磁盘（{@code <数据目录>/build/cache/}），跨次启动也省；缓存文件读不懂或对不上
 * 就当没有，重新走一遍目录（最坏情况只是慢一点，不会出错）。</p>
 */
final class JarIndex {

    /** 缓存文件后缀。 */
    private static final String CACHE_SUFFIX = ".jars";

    /** 一个目录 + 扫描时的 mtime。 */
    private record DirMark(File file, long modified) {
    }

    /** 一个 jar + 扫描时的 mtime 与大小。 */
    private record JarMark(File file, long modified, long size) {
    }

    /** 一次扫描的结果：走过的目录 + 找到的 jar。 */
    private record Snapshot(List<DirMark> dirs, List<JarMark> jars) {

        /** 目录与 jar 都没被动过 → 这份结果还能用。 */
        boolean stillValid() {
            for (DirMark dir : dirs) {
                File file = dir.file();
                if (!file.isDirectory() || file.lastModified() != dir.modified()) {
                    return false;
                }
            }
            for (JarMark jar : jars) {
                File file = jar.file();
                if (!file.isFile()) {
                    return false;
                }
                if (file.lastModified() != jar.modified() || file.length() != jar.size()) {
                    return false;
                }
            }
            return true;
        }

        /** 缓存是不是这份目录的（防止读到别的目录的缓存或坏文件）。 */
        boolean covers(File root) {
            String path = root.getPath();
            for (DirMark dir : dirs) {
                if (dir.file().getPath().equals(path)) {
                    return true;
                }
            }
            return false;
        }

        List<File> jarFiles() {
            List<File> files = new ArrayList<>(jars.size());
            for (JarMark jar : jars) {
                files.add(jar.file());
            }
            return files;
        }
    }

    /** 缓存目录；为 {@code null} 时只做进程内缓存（不落盘）。 */
    private final File cacheDir;

    /** 进程内缓存：目录路径 → 扫描结果。 */
    private final Map<String, Snapshot> memory = new ConcurrentHashMap<>();

    /** 真正递归走过目录的次数（缓存命中时不会增加）。 */
    private final AtomicInteger scans = new AtomicInteger();

    JarIndex(File cacheDir) {
        this.cacheDir = cacheDir;
    }

    /** 真正递归走过目录的次数。 */
    int scanCount() {
        return scans.get();
    }

    /**
     * 目录下的所有 jar（递归，路径排序）；结果按 mtime 缓存，没变就不重复走目录。
     *
     * <p>目录不存在时返回空列表（不是错误）：编译期少几个依赖，javac 会给出明确的缺包报错。</p>
     */
    List<File> jarsUnder(File dir) {
        if (dir == null) {
            return List.of();
        }
        File root = dir.getAbsoluteFile();
        if (!root.isDirectory()) {
            return List.of();
        }
        String key = root.getPath();
        Snapshot cached = memory.get(key);
        if (cached == null) {
            cached = readCache(root);
        }
        if (cached != null && cached.covers(root) && cached.stillValid()) {
            memory.put(key, cached);
            return cached.jarFiles();
        }
        Snapshot fresh = scan(root);
        memory.put(key, fresh);
        writeCache(root, fresh);
        return fresh.jarFiles();
    }

    // ------------------------------------------------------------------ 扫描

    private Snapshot scan(File root) {
        List<DirMark> dirs = new ArrayList<>();
        List<JarMark> jars = new ArrayList<>();
        try (Stream<Path> stream = Files.walk(root.toPath())) {
            stream.forEach(path -> {
                File file = path.toFile();
                if (file.isDirectory()) {
                    dirs.add(new DirMark(file, file.lastModified()));
                } else if (file.isFile() && path.toString().endsWith(".jar")) {
                    jars.add(new JarMark(file, file.lastModified(), file.length()));
                }
            });
        } catch (IOException ignored) {
            // 目录读不了就少几个依赖，javac 会给出明确缺包错误
        }
        scans.incrementAndGet();
        jars.sort(Comparator.comparing(jar -> jar.file().getPath()));
        return new Snapshot(dirs, jars);
    }

    // ------------------------------------------------------------------ 落盘缓存

    private File cacheFile(File root) {
        if (cacheDir == null) {
            return null;
        }
        String digest = UUID.nameUUIDFromBytes(
                root.getPath().getBytes(StandardCharsets.UTF_8)).toString();
        String name = root.getName() + "-" + digest.substring(0, 8) + CACHE_SUFFIX;
        return new File(cacheDir, name);
    }

    private Snapshot readCache(File root) {
        File file = cacheFile(root);
        if (file == null || !file.isFile()) {
            return null;
        }
        List<DirMark> dirs = new ArrayList<>();
        List<JarMark> jars = new ArrayList<>();
        try {
            for (String raw : Files.readAllLines(file.toPath(), StandardCharsets.UTF_8)) {
                String line = raw.trim();
                if (line.isEmpty() || line.startsWith("#")) {
                    continue;
                }
                if (line.startsWith("D ")) {
                    String[] parts = line.split(" ", 3);
                    if (parts.length < 3) {
                        continue;
                    }
                    dirs.add(new DirMark(new File(parts[2]), Long.parseLong(parts[1])));
                } else if (line.startsWith("J ")) {
                    String[] parts = line.split(" ", 4);
                    if (parts.length < 4) {
                        continue;
                    }
                    jars.add(new JarMark(new File(parts[3]), Long.parseLong(parts[1]),
                            Long.parseLong(parts[2])));
                }
            }
        } catch (IOException | RuntimeException ex) {
            // 缓存读不懂就当没有，重新走一遍目录
            return null;
        }
        return new Snapshot(dirs, jars);
    }

    private void writeCache(File root, Snapshot snapshot) {
        File file = cacheFile(root);
        if (file == null) {
            return;
        }
        List<String> lines = new ArrayList<>();
        lines.add("# LiteBrawl-Custom 编译依赖缓存（自动生成，删掉会自动重建）");
        for (DirMark dir : snapshot.dirs()) {
            lines.add("D " + dir.modified() + " " + dir.file().getPath());
        }
        for (JarMark jar : snapshot.jars()) {
            lines.add("J " + jar.modified() + " " + jar.size() + " " + jar.file().getPath());
        }
        try {
            File parent = file.getParentFile();
            if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
                return;
            }
            Files.write(file.toPath(), lines, StandardCharsets.UTF_8);
        } catch (IOException ignored) {
            // 缓存写不了只是下次多走一遍目录，不影响编译
        }
    }
}
