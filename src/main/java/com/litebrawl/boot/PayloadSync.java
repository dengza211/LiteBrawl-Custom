package com.litebrawl.boot;

import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.logging.Logger;

/**
 * {@code bin/} 载荷的落地与差分同步。
 *
 * <p>载荷以「Java 源码」的形式放在 jar 的 {@code lbc/payload/} 下，
 * 启动时同步到 {@code plugins/<插件名>/bin/}：</p>
 *
 * <ul>
 *   <li>本地文件缺失 → 按随包内容补回；</li>
 *   <li>本地内容 == 上次随包下发的哈希 → 判定没改过 → 新版本内容覆盖；</li>
 *   <li>本地内容 != 上次随包下发的哈希 → 判定服主改过 → 保留，并写日志说明跳过了哪个文件。</li>
 * </ul>
 *
 * <p>「清单滚动」的关键是：每次启动后把<b>本次</b> jar 的哈希表写成新的同步基准
 * （{@code bin-state.txt}）。这样下一版升级时比较的仍然是「上一次随包下发的哈希」，
 * 不会把「被保留下来的旧文件」误当成「没改过的新版本文件」。</p>
 */
final class PayloadSync {

    /** jar 内载荷前缀，对应 {@code plugins/<插件名>/bin/}。 */
    static final String JAR_PREFIX = "lbc/payload/";

    /** 同步基准（上一次随包下发的哈希）。 */
    private static final String STATE_FILE = "bin-state.txt";
    /** 本次随 jar 下发的哈希清单，写出来给人看/核对。 */
    private static final String MANIFEST_FILE = "bin-manifest.txt";

    private static final int MAX_FILES = 4000;
    private static final long MAX_BYTES = 48L * 1024L * 1024L;

    private PayloadSync() {
    }

    /** 一次同步的结果，用于启动日志和 {@code /lbc bin}。 */
    record Result(File binDir, String jarName, int shipped, int written, int upgraded,
                  int restored, int kept, int unchanged, List<String> keptFiles,
                  List<String> removedUpstream, String error, String stateDigest) {

        boolean ok() {
            return error == null;
        }

        String summary() {
            if (error != null) {
                return "bin/ 同步失败: " + error;
            }
            return "bin/ 同步完成（随包 " + shipped + " 个文件）：写入 " + written
                    + "，升级覆盖 " + upgraded
                    + "，缺失补回 " + restored
                    + "，保留本地修改 " + kept
                    + "，无变化 " + unchanged;
        }
    }

    // ------------------------------------------------------------------ 定位 jar

    /**
     * 找到「这次的」插件 jar。
     *
     * <p>优先用 {@code plugins/} 里同名同版本的 jar，而不是 {@code CodeSource}：
     * Paper 会把插件重新映射到 {@code plugins/.paper-remapped/} 下，那份副本可能
     * 落后于刚替换的 jar，用它会读到旧载荷。</p>
     */
    static File resolveJar(JavaPlugin plugin) {
        String version = plugin.getPluginMeta().getVersion();
        String name = plugin.getPluginMeta().getName();
        File pluginsDir = plugin.getDataFolder().getParentFile();

        List<File> candidates = new ArrayList<>();
        File[] jars = pluginsDir == null ? null : pluginsDir.listFiles(
                (dir, fileName) -> fileName.toLowerCase(Locale.ROOT).endsWith(".jar"));
        if (jars != null) {
            for (File jar : jars) {
                if (jar.getName().startsWith(name)) {
                    candidates.add(jar);
                }
            }
        }
        File best = null;
        for (File jar : candidates) {
            if (jar.getName().contains(version)) {
                if (best == null || jar.lastModified() > best.lastModified()) {
                    best = jar;
                }
            }
        }
        if (best == null) {
            for (File jar : candidates) {
                if (best == null || jar.lastModified() > best.lastModified()) {
                    best = jar;
                }
            }
        }
        if (best != null) {
            return best;
        }
        // 兜底：类是从哪儿加载的就用哪儿（可能是 .paper-remapped 里的副本）
        try {
            var source = BootPlugin.class.getProtectionDomain().getCodeSource();
            if (source != null && source.getLocation() != null) {
                File file = new File(source.getLocation().toURI());
                if (file.isFile()) {
                    return file;
                }
            }
        } catch (Exception ignored) {
            // 拿不到就返回 null，调用方会跳过同步
        }
        return null;
    }

    // ------------------------------------------------------------------ 同步

    static Result sync(JavaPlugin plugin, File jarFile) {
        Logger log = plugin.getLogger();
        File binDir = new File(plugin.getDataFolder(), "bin");
        File stateFile = new File(plugin.getDataFolder(), STATE_FILE);
        File manifestFile = new File(plugin.getDataFolder(), MANIFEST_FILE);

        Map<String, byte[]> payload = new LinkedHashMap<>();
        String error = null;
        try {
            payload = readPayload(jarFile, log);
        } catch (IOException ex) {
            error = "读取 " + jarFile.getName() + " 失败: " + ex.getMessage();
        }
        if (error == null && payload.isEmpty()) {
            error = jarFile.getName() + " 里没有 " + JAR_PREFIX + " 载荷";
        }
        if (error != null) {
            return new Result(binDir, jarFile.getName(), 0, 0, 0, 0, 0, 0,
                    List.of(), List.of(), error, null);
        }

        Map<String, String> shipped = new TreeMap<>();
        for (Map.Entry<String, byte[]> entry : payload.entrySet()) {
            shipped.put(entry.getKey(), sha256(entry.getValue()));
        }
        String digest = sha256(String.join("\n", manifestLines(shipped)).getBytes(StandardCharsets.UTF_8));

        State previous = readState(stateFile, log);
        boolean firstRun = previous == null;

        int written = 0;
        int upgraded = 0;
        int restored = 0;
        int kept = 0;
        int unchanged = 0;
        List<String> keptFiles = new ArrayList<>();

        for (Map.Entry<String, byte[]> entry : payload.entrySet()) {
            String rel = entry.getKey();
            byte[] bytes = entry.getValue();
            String shippedHash = shipped.get(rel);
            Path target = binDir.toPath().resolve(rel);
            String localHash = hashFile(target);
            String previousHash = previous == null ? null : previous.shipped.get(rel);

            if (localHash == null) {
                writeFile(target, bytes);
                if (previousHash != null) {
                    restored++;
                    log.warning("[bin] 文件缺失，已按随包版本补回: " + rel);
                } else {
                    written++;
                }
                continue;
            }
            if (localHash.equals(shippedHash)) {
                unchanged++;
                continue;
            }
            if (previousHash == null) {
                // 上一次没有这个文件的记录：可能是服主自己放的，也可能是首次运行前就存在的目录
                kept++;
                keptFiles.add(rel);
                log.warning("[bin] " + rel + " 已存在且与随包版本不同，保留不动（不是本插件下发的）");
                continue;
            }
            if (localHash.equals(previousHash)) {
                writeFile(target, bytes);
                upgraded++;
                log.info("[bin] 升级覆盖: " + rel);
                continue;
            }
            // 本地被改过：绝不动它
            kept++;
            keptFiles.add(rel);
            boolean firstTimeSeen = previous.kept.get(rel) == null
                    || !previous.kept.get(rel).equals(localHash);
            if (firstTimeSeen || !previousHash.equals(shippedHash)) {
                log.warning("[bin] 跳过（本地已修改，保留你的版本）: " + rel);
            }
        }

        // 上游删掉的文件：不删本地，只提示一次
        List<String> removedUpstream = new ArrayList<>();
        if (previous != null) {
            for (String rel : previous.shipped.keySet()) {
                if (!shipped.containsKey(rel)) {
                    removedUpstream.add(rel);
                }
            }
            for (String rel : removedUpstream) {
                log.info("[bin] 新版本不再包含 " + rel + "，本地文件已保留（需要的话自行删除）");
            }
        }

        try {
            writeManifest(manifestFile, shipped);
        } catch (IOException ex) {
            log.warning("[bin] 写 " + MANIFEST_FILE + " 失败: " + ex.getMessage());
        }
        State next = new State();
        next.version = plugin.getPluginMeta().getVersion();
        next.digest = digest;
        next.shipped = shipped;
        for (String rel : keptFiles) {
            next.kept.put(rel, hashFile(binDir.toPath().resolve(rel)));
        }
        try {
            writeState(stateFile, next);
        } catch (IOException ex) {
            log.warning("[bin] 写 " + STATE_FILE + " 失败: " + ex.getMessage()
                    + "（下次启动会把保留的文件当成未修改）");
        }

        if (firstRun) {
            log.info("[bin] 首次解压 " + written + " 个文件到 " + binDir.getAbsolutePath());
        }
        Result result = new Result(binDir, jarFile.getName(), payload.size(), written, upgraded,
                restored, kept, unchanged, keptFiles, removedUpstream, null, digest);
        log.info("[bin] " + result.summary());
        if (!keptFiles.isEmpty()) {
            log.info("[bin] 以下文件保留了你的修改，升级不会覆盖: " + String.join(", ", keptFiles));
        }
        return result;
    }

    // ------------------------------------------------------------------ 载荷读取

    /** jar 里到底有没有 bin 载荷：标准版没有，启动层要据此跳过同步与编译。 */
    static boolean hasPayload(File jarFile) {
        try (JarFile jar = new JarFile(jarFile)) {
            Enumeration<JarEntry> entries = jar.entries();
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                if (!entry.isDirectory() && entry.getName().startsWith(JAR_PREFIX)) {
                    return true;
                }
            }
        } catch (IOException ignored) {
            // 读不了就当没有，走 jar 内置 class
        }
        return false;
    }

    private static Map<String, byte[]> readPayload(File jarFile, Logger log) throws IOException {
        Map<String, byte[]> payload = new LinkedHashMap<>();
        long total = 0;
        try (JarFile jar = new JarFile(jarFile)) {
            Enumeration<JarEntry> entries = jar.entries();
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                if (entry.isDirectory() || !entry.getName().startsWith(JAR_PREFIX)) {
                    continue;
                }
                String rel = entry.getName().substring(JAR_PREFIX.length());
                if (rel.isEmpty() || !isSafeRelative(rel)) {
                    log.warning("[bin] 拒绝可疑路径: " + entry.getName());
                    continue;
                }
                if (payload.size() >= MAX_FILES) {
                    throw new IOException("载荷文件数超过上限 " + MAX_FILES);
                }
                byte[] bytes;
                try (InputStream in = jar.getInputStream(entry)) {
                    bytes = in.readAllBytes();
                }
                total += bytes.length;
                if (total > MAX_BYTES) {
                    throw new IOException("载荷总大小超过上限 " + (MAX_BYTES / 1024 / 1024) + " MB");
                }
                payload.put(rel.replace('\\', '/'), bytes);
            }
        }
        return payload;
    }

    private static boolean isSafeRelative(String rel) {
        if (rel.indexOf('\0') >= 0) {
            return false;
        }
        for (String part : rel.replace('\\', '/').split("/")) {
            if (part.equals("..")) {
                return false;
            }
        }
        return true;
    }

    // ------------------------------------------------------------------ 状态文件

    private static final class State {
        String version = "";
        String digest = "";
        Map<String, String> shipped = new LinkedHashMap<>();
        Map<String, String> kept = new LinkedHashMap<>();
    }

    private static State readState(File file, Logger log) {
        if (!file.isFile()) {
            return null;
        }
        State state = new State();
        try {
            for (String raw : Files.readAllLines(file.toPath(), StandardCharsets.UTF_8)) {
                String line = raw.trim();
                if (line.isEmpty() || line.startsWith("#")) {
                    continue;
                }
                String[] parts = line.split("\\s+", 3);
                if (parts.length < 2) {
                    continue;
                }
                switch (parts[0]) {
                    case "version" -> state.version = parts.length > 1 ? parts[1] : "";
                    case "digest" -> state.digest = parts.length > 1 ? parts[1] : "";
                    case "shipped" -> {
                        if (parts.length == 3) {
                            state.shipped.put(parts[2], parts[1]);
                        }
                    }
                    case "kept" -> {
                        if (parts.length == 3) {
                            state.kept.put(parts[2], parts[1]);
                        }
                    }
                    default -> {
                    }
                }
            }
        } catch (IOException ex) {
            log.warning("[bin] 读取 " + STATE_FILE + " 失败，按首次运行处理: " + ex.getMessage());
            return null;
        }
        return state;
    }

    private static void writeState(File file, State state) throws IOException {
        List<String> lines = new ArrayList<>();
        lines.add("# LiteBrawl-Custom bin 同步基准（自动生成，不用手改）");
        lines.add("# shipped = 上一次随 jar 下发的哈希；kept = 被保留下来的本地修改");
        lines.add("version " + state.version);
        lines.add("digest " + state.digest);
        for (Map.Entry<String, String> entry : state.shipped.entrySet()) {
            lines.add("shipped " + entry.getValue() + " " + entry.getKey());
        }
        for (Map.Entry<String, String> entry : state.kept.entrySet()) {
            lines.add("kept " + entry.getValue() + " " + entry.getKey());
        }
        writeAtomically(file.toPath(), lines);
    }

    private static List<String> manifestLines(Map<String, String> shipped) {
        List<String> lines = new ArrayList<>(shipped.size());
        for (Map.Entry<String, String> entry : shipped.entrySet()) {
            lines.add(entry.getValue() + "  " + entry.getKey());
        }
        return lines;
    }

    private static void writeManifest(File file, Map<String, String> shipped) throws IOException {
        List<String> lines = new ArrayList<>();
        lines.add("# 本次随 jar 下发的 bin 载荷哈希（sha256），可以用来核对本地是否被改过");
        lines.addAll(manifestLines(shipped));
        writeAtomically(file.toPath(), lines);
    }

    private static void writeAtomically(Path target, List<String> lines) throws IOException {
        Path parent = target.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Path tmp = target.resolveSibling(target.getFileName() + ".tmp");
        Files.write(tmp, lines, StandardCharsets.UTF_8);
        Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
    }

    // ------------------------------------------------------------------ 杂项

    private static void writeFile(Path target, byte[] bytes) {
        try {
            Path parent = target.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Files.write(target, bytes);
        } catch (IOException ex) {
            throw new IllegalStateException("写 " + target + " 失败: " + ex.getMessage(), ex);
        }
    }

    private static String hashFile(Path path) {
        try {
            if (!Files.isRegularFile(path)) {
                return null;
            }
            return sha256(Files.readAllBytes(path));
        } catch (IOException ex) {
            return null;
        }
    }

    static String sha256(byte[] bytes) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(bytes);
            StringBuilder sb = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16));
                sb.append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("JVM 缺少 SHA-256", ex);
        }
    }
}
