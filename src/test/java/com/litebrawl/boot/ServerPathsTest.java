package com.litebrawl.boot;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * R6：服务端根目录的推导。
 *
 * <p>早先是从插件数据目录往上数两层（{@code plugins/<插件名>} → {@code plugins/} → 根），
 * 自定义 plugins-dir 或目录是软链时会指到错的目录，classpath 里混进一堆无关 jar。
 * 现在改成按候选找（世界容器的父目录 → {@code user.dir} → 数据目录的上级目录），
 * 而且每个候选都得「像服务端根目录」；都不像就返回 {@code null}，宁可不加 {@code libraries/}。</p>
 */
class ServerPathsTest {

    @TempDir
    Path temp;

    private File mkdir(String relative) throws IOException {
        File dir = new File(temp.toFile(), relative);
        assertTrue(dir.mkdirs() || dir.isDirectory(), "建目录失败: " + dir);
        return dir;
    }

    private File marker(File dir, String name) throws IOException {
        File file = new File(dir, name);
        assertTrue(file.createNewFile() || file.isFile(), "建文件失败: " + file);
        return file;
    }

    private static String canonical(File file) throws IOException {
        return file.getCanonicalFile().getPath();
    }

    @Test
    @DisplayName("自定义 plugins-dir：认 user.dir，不认数据目录的祖先")
    void customPluginsDirUsesUserDir() throws IOException {
        File serverRoot = mkdir("server");
        marker(serverRoot, "server.properties");
        File customPlugins = mkdir("custom-plugins");
        File dataFolder = new File(customPlugins, "LiteBrawl-Custom");
        assertTrue(dataFolder.mkdirs() || dataFolder.isDirectory());

        File derived = ServerPaths.deriveServerRoot(dataFolder, serverRoot.getAbsolutePath(), null);
        assertEquals(canonical(serverRoot), canonical(derived),
                "自定义 plugins-dir 时必须认服务端根目录，而不是数据目录的祖先");
    }

    @Test
    @DisplayName("user.dir 不像服务端目录时，退回数据目录的上级目录")
    void fallsBackToDataFolderAncestor() throws IOException {
        File serverRoot = mkdir("server");
        marker(serverRoot, "server.properties");
        File pluginsDir = new File(serverRoot, "plugins");
        assertTrue(pluginsDir.mkdirs() || pluginsDir.isDirectory());
        File dataFolder = new File(pluginsDir, "LiteBrawl-Custom");
        assertTrue(dataFolder.mkdirs() || dataFolder.isDirectory());

        File notServer = mkdir("elsewhere");
        File derived = ServerPaths.deriveServerRoot(dataFolder, notServer.getAbsolutePath(), null);
        assertEquals(canonical(serverRoot), canonical(derived));
    }

    @Test
    @DisplayName("推不出来就返回 null（不加入 libraries/），不指向随便一个目录")
    void returnsNullWhenNothingLooksLikeServerRoot() throws IOException {
        File customPlugins = mkdir("custom-plugins");
        File dataFolder = new File(customPlugins, "LiteBrawl-Custom");
        assertTrue(dataFolder.mkdirs() || dataFolder.isDirectory());
        File nowhere = mkdir("nowhere");

        assertNull(ServerPaths.deriveServerRoot(dataFolder, nowhere.getAbsolutePath(), null),
                "都不像服务端目录就该放弃，不能瞎指一个");
    }

    @Test
    @DisplayName("世界容器的父目录优先于 user.dir")
    void worldContainerWins() throws IOException {
        File serverRoot = mkdir("server");
        marker(serverRoot, "server.properties");
        File world = new File(serverRoot, "world");
        assertTrue(world.mkdirs() || world.isDirectory());

        File other = mkdir("other");
        marker(other, "server.properties");

        File derived = ServerPaths.deriveServerRoot(null, other.getAbsolutePath(), world);
        assertEquals(canonical(serverRoot), canonical(derived));
    }

    @Test
    @DisplayName("候选顺序：世界容器的父目录 → user.dir → 数据目录的上级目录")
    void candidateOrder() throws IOException {
        File world = new File(mkdir("worldroot"), "world");
        File userDir = mkdir("elsewhere");
        File dataFolder = new File(mkdir("dataplugins"), "LiteBrawl-Custom");
        assertTrue(dataFolder.mkdirs() || dataFolder.isDirectory());

        var candidates = ServerPaths.candidates(dataFolder, userDir.getPath(), world);
        assertEquals(3, candidates.size());
        assertEquals(canonical(world.getParentFile()), canonical(candidates.get(0)));
        assertEquals(canonical(userDir), canonical(candidates.get(1)));
        assertEquals(canonical(dataFolder.getParentFile().getParentFile()),
                canonical(candidates.get(2)));
    }

    @Test
    @DisplayName("服务端目录是软链时，解析成真实路径")
    void resolvesSymlink() throws IOException {
        File real = mkdir("real-server");
        marker(real, "server.properties");
        Path link = temp.resolve("link-server");
        try {
            Files.createSymbolicLink(link, real.toPath());
        } catch (IOException | UnsupportedOperationException | SecurityException ex) {
            Assumptions.assumeTrue(false, "当前环境不能建软链，跳过：" + ex);
            return;
        }

        File derived = ServerPaths.deriveServerRoot(null, link.toString(), null);
        assertEquals(canonical(real), canonical(derived));
    }

    @Test
    @DisplayName("像不像服务端根目录：命中标志物才算")
    void rootDetection() throws IOException {
        File server = mkdir("server2");
        assertTrue(!ServerPaths.looksLikeServerRoot(server), "光秃秃的目录不算服务端根目录");
        marker(server, "libraries");
        assertTrue(ServerPaths.looksLikeServerRoot(server));
        assertTrue(!ServerPaths.looksLikeServerRoot(new File(temp.toFile(), "nope")),
                "不存在的目录不算");
        assertTrue(!ServerPaths.looksLikeServerRoot(null));
    }
}
