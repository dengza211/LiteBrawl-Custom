package com.litebrawl.boot;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * R6：{@code libraries/} 与 {@code versions/} 的 jar 列表按 mtime 缓存。
 *
 * <p>Paper 服务端的 {@code libraries/} 动辄几百个 jar，每次启动递归走一遍纯属白费 IO，
 * 而这些 jar 几乎只有升级服务端时才动。所以缓存命中时连目录都不用再走。</p>
 */
class JarIndexTest {

    @TempDir
    Path temp;

    private File mkdir(String relative) throws IOException {
        File dir = new File(temp.toFile(), relative);
        assertTrue(dir.mkdirs() || dir.isDirectory(), "建目录失败: " + dir);
        return dir;
    }

    private File jar(File dir, String name) throws IOException {
        File file = new File(dir, name);
        Files.writeString(file.toPath(), "jar:" + name, StandardCharsets.UTF_8);
        return file;
    }

    private static List<String> names(List<File> files) {
        return files.stream().map(file -> file.getName()).sorted().toList();
    }

    @Test
    @DisplayName("递归找到所有 jar；树没变就不重复走目录")
    void reusesSnapshotWhenNothingChanged() throws IOException {
        File libraries = mkdir("libraries");
        jar(libraries, "a.jar");
        File nested = new File(libraries, "org/bukkit");
        assertTrue(nested.mkdirs() || nested.isDirectory());
        jar(nested, "b.jar");

        JarIndex index = new JarIndex(mkdir("cache"));
        assertEquals(List.of("a.jar", "b.jar"), names(index.jarsUnder(libraries)));
        assertEquals(1, index.scanCount(), "第一次要走一遍目录");

        assertEquals(List.of("a.jar", "b.jar"), names(index.jarsUnder(libraries)));
        assertEquals(1, index.scanCount(), "树没变就不该再走目录");
    }

    @Test
    @DisplayName("新增 jar：缓存作废，重新走目录并把新 jar 收进来")
    void newJarInvalidatesCache() throws IOException {
        File libraries = mkdir("libraries2");
        jar(libraries, "a.jar");

        JarIndex index = new JarIndex(mkdir("cache2"));
        assertEquals(List.of("a.jar"), names(index.jarsUnder(libraries)));
        assertEquals(1, index.scanCount());

        jar(libraries, "b.jar");
        // 目录 mtime 变了才算「树变了」；显式改一下，免得同一毫秒内改动看不出来
        assertTrue(libraries.setLastModified(System.currentTimeMillis() + 5000L), "改目录 mtime 失败");

        assertEquals(List.of("a.jar", "b.jar"), names(index.jarsUnder(libraries)));
        assertEquals(2, index.scanCount(), "jar 变了就得重走目录");
    }

    @Test
    @DisplayName("jar 被换掉（mtime/大小变了）：缓存作废")
    void replacedJarInvalidatesCache() throws IOException {
        File libraries = mkdir("libraries3");
        File first = jar(libraries, "a.jar");

        JarIndex index = new JarIndex(mkdir("cache3"));
        assertEquals(List.of("a.jar"), names(index.jarsUnder(libraries)));

        Files.writeString(first.toPath(), "换了个更长的内容", StandardCharsets.UTF_8);
        assertTrue(first.setLastModified(System.currentTimeMillis() + 5000L), "改 mtime 失败");

        assertEquals(List.of("a.jar"), names(index.jarsUnder(libraries)));
        assertEquals(2, index.scanCount(), "jar 换过就得重走目录");
    }

    @Test
    @DisplayName("跨次启动：新实例直接吃磁盘缓存，不走目录")
    void diskCacheSurvivesRestart() throws IOException {
        File libraries = mkdir("libraries4");
        jar(libraries, "a.jar");
        File cacheDir = mkdir("cache4");

        JarIndex first = new JarIndex(cacheDir);
        assertEquals(List.of("a.jar"), names(first.jarsUnder(libraries)));
        assertEquals(1, first.scanCount());
        assertTrue(cacheDir.listFiles() != null && cacheDir.listFiles().length == 1,
                "缓存文件应该落盘了");

        JarIndex restarted = new JarIndex(cacheDir);
        assertEquals(List.of("a.jar"), names(restarted.jarsUnder(libraries)));
        assertEquals(0, restarted.scanCount(), "重启后不该再递归走 libraries/");
    }

    @Test
    @DisplayName("缓存文件坏了：当没有，重新走一遍目录")
    void brokenCacheFallsBackToScan() throws IOException {
        File libraries = mkdir("libraries5");
        jar(libraries, "a.jar");
        File cacheDir = mkdir("cache5");

        new JarIndex(cacheDir).jarsUnder(libraries);
        File[] files = cacheDir.listFiles();
        assertTrue(files != null && files.length == 1, "缓存文件应该落盘了");
        Files.writeString(files[0].toPath(), "这不是缓存文件", StandardCharsets.UTF_8);

        JarIndex index = new JarIndex(cacheDir);
        assertEquals(List.of("a.jar"), names(index.jarsUnder(libraries)));
        assertEquals(1, index.scanCount(), "缓存坏了就重新走目录");
    }

    @Test
    @DisplayName("目录不存在：返回空列表，不算错误")
    void missingDirectoryIsEmpty() throws IOException {
        JarIndex index = new JarIndex(null);
        assertTrue(index.jarsUnder(new File(temp.toFile(), "nope")).isEmpty());
        assertTrue(index.jarsUnder(null).isEmpty());
        assertEquals(0, index.scanCount(), "目录都不在，不用走");

        jar(temp.toFile(), "root.jar");
        assertEquals(List.of("root.jar"), names(index.jarsUnder(temp.toFile())));
        assertEquals(1, index.scanCount());
    }
}
