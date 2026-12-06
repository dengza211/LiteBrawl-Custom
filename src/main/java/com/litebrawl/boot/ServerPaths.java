package com.litebrawl.boot;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * 服务端根目录的推导。
 *
 * <p>{@code libraries/} 与 {@code versions/} 都在服务端根目录下，编译核心时要用。原来的做法是从
 * 插件数据目录往上数两层（{@code plugins/<插件名>} → {@code plugins/} → 根），在「自定义
 * plugins-dir」或「目录是软链」时会指到错误的目录，classpath 里就会混进一堆无关的 jar。</p>
 *
 * <p>现在按候选顺序找：世界容器的父目录 → {@code user.dir} → 数据目录的上级目录；每个候选都要
 * 「像服务端根目录」（含 server.properties / libraries / versions / world / plugins 之一）才算数。
 * 都不像就返回 {@code null}——宁可不加 {@code libraries/}，也不能指向错误的目录。</p>
 */
final class ServerPaths {

    /** 服务端根目录的标志物：命中任意一个就认为这个目录确实是服务端根目录。 */
    private static final List<String> ROOT_MARKERS = List.of(
            "server.properties", "libraries", "versions", "world", "plugins");

    private ServerPaths() {
    }

    /**
     * 推导服务端根目录；推导不出来返回 {@code null}（调用方据此不加 {@code libraries/}）。
     *
     * @param dataFolder     插件数据目录（通常是 {@code plugins/<插件名>}）
     * @param userDir        {@code System.getProperty("user.dir")}，可为 {@code null}
     * @param worldContainer Bukkit 的世界容器目录（通常是 {@code <根>/world}），可为 {@code null}
     */
    static File deriveServerRoot(File dataFolder, String userDir, File worldContainer) {
        for (File candidate : candidates(dataFolder, userDir, worldContainer)) {
            if (looksLikeServerRoot(candidate)) {
                return canonical(candidate);
            }
        }
        return null;
    }

    /** 候选顺序：世界容器的父目录 → {@code user.dir} → 数据目录的上级目录。 */
    static List<File> candidates(File dataFolder, String userDir, File worldContainer) {
        List<File> candidates = new ArrayList<>();
        if (worldContainer != null) {
            addParent(candidates, worldContainer);
        }
        if (userDir != null && !userDir.isBlank()) {
            candidates.add(new File(userDir));
        }
        if (dataFolder != null) {
            File pluginsDir = dataFolder.getParentFile();
            if (pluginsDir != null) {
                addParent(candidates, pluginsDir);
            }
        }
        return candidates;
    }

    /** 这个目录像不像服务端根目录。 */
    static boolean looksLikeServerRoot(File dir) {
        File real = canonical(dir);
        if (real == null || !real.isDirectory()) {
            return false;
        }
        for (String marker : ROOT_MARKERS) {
            if (new File(real, marker).exists()) {
                return true;
            }
        }
        return false;
    }

    /** 取父目录当候选：世界容器的父目录、plugins 目录的父目录。 */
    private static void addParent(List<File> candidates, File dir) {
        File absolute = dir.getAbsoluteFile();
        File parent = absolute.getParentFile();
        if (parent != null) {
            candidates.add(parent);
        }
    }

    /** 解析软链：服务端目录本身是软链时，真实路径才是真正在用的那个。 */
    private static File canonical(File file) {
        if (file == null) {
            return null;
        }
        try {
            return file.getCanonicalFile();
        } catch (IOException ex) {
            return file.getAbsoluteFile();
        }
    }
}
