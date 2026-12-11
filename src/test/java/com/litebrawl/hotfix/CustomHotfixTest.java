package com.litebrawl.hotfix;

import com.litebrawl.command.RootCommand;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * LiteBrawl-Custom 版的专属约束：L2 代码补丁强制禁用。
 *
 * <p>覆盖本轮移植必须做到的四件事（每条都有专门用例）：</p>
 * <ol>
 *   <li><b>判定 Custom 版不靠 config</b>：{@code custom-bin.enabled: true} 不影响判定，
 *       反过来关掉它也不影响判定 —— 判定只看类加载器与父类链。</li>
 *   <li><b>含 .class 的补丁包被拒</b>：且档位开到 permissive、配置也写 true，照样拒。</li>
 *   <li><b>{@code /lbc hotfix} 走 litebrawl.hotfix 权限节点</b>。</li>
 *   <li><b>热更新目录落在 Custom 数据目录下</b>，不与 bin/、build/ 冲突。</li>
 * </ol>
 */
class CustomHotfixTest {

    /** 假宿主：配置改动只落在内存里，不依赖服务端。 */
    static final class FakeHost implements HotfixLoader.Host {
        private final Path dataFolder;
        private final FileConfiguration config = new YamlConfiguration();
        final List<String> logs = new ArrayList<>();
        final List<String> warnings = new ArrayList<>();

        FakeHost(Path dataFolder) throws IOException {
            this.dataFolder = dataFolder;
            Files.createDirectories(dataFolder);
        }

        @Override
        public Path dataFolder() {
            return dataFolder;
        }

        @Override
        public FileConfiguration config() {
            return config;
        }

        @Override
        public void applyOverrides(Map<String, Object> overrides) {
            if (overrides == null) {
                return;
            }
            for (Map.Entry<String, Object> entry : overrides.entrySet()) {
                config.set(entry.getKey(), entry.getValue());
            }
        }

        @Override
        public void reloadRuntime() {
            // 测试里不重建运行时
        }

        @Override
        public void log(String message) {
            logs.add(message);
        }

        @Override
        public void warn(String message) {
            warnings.add(message);
        }

        @Override
        public com.litebrawl.LiteBrawlPlugin plugin() {
            return null;
        }

        @Override
        public String pluginVersion() {
            return "1.1.1";
        }
    }

    private static YamlConfiguration configWith(String level, boolean allowCodePatches) {
        YamlConfiguration config = new YamlConfiguration();
        config.set("hotfix.enabled", true);
        config.set("hotfix.level", level);
        config.set("hotfix.allow-code-patches", allowCodePatches);
        return config;
    }

    // ---------------- 判定：靠类加载器，不靠 config ----------------

    @Test
    @DisplayName("判定 Custom 版靠类加载器名，不靠 custom-bin.enabled")
    void detectionUsesClassLoaderNotConfig() {
        // 类加载器链里有 CoreClassLoader → Custom
        assertTrue(CustomBuild.isCustomBuildByName(
                List.of("com.litebrawl.boot.CoreClassLoader",
                        "org.bukkit.plugin.java.PluginClassLoader"),
                List.of("com.litebrawl.LiteBrawlPlugin")));
        // 只有父类链命中（bin 编译失败降级到 jar 内置 class 的那条路径）→ 仍然是 Custom
        assertTrue(CustomBuild.isCustomBuildByName(
                List.of("org.bukkit.plugin.java.PluginClassLoader"),
                List.of("com.litebrawl.LiteBrawlPlugin", "com.litebrawl.boot.CoreBase")));
        // 两样都没有 → 标准版
        assertFalse(CustomBuild.isCustomBuildByName(
                List.of("org.bukkit.plugin.java.PluginClassLoader"),
                List.of("com.litebrawl.LiteBrawlPlugin",
                        "org.bukkit.plugin.java.JavaPlugin")));
    }

    @Test
    @DisplayName("config 里的 custom-bin.enabled 无论开关都不影响判定")
    void customBinConfigDoesNotDriveDetection() {
        YamlConfiguration enabled = new YamlConfiguration();
        enabled.set("custom-bin.enabled", true);
        YamlConfiguration disabled = new YamlConfiguration();
        disabled.set("custom-bin.enabled", false);

        // 两个配置读出来的策略，customBuild 的取值都不由 custom-bin.* 决定：
        // 判定入口是 HotfixPolicy.from(config, folder, customBuild, reason)，
        // 那里 customBuild 由 CustomBuild 的类结构判定给出。
        HotfixPolicy asCustom = HotfixPolicy.from(enabled, Path.of("build", "custom-hotfix"),
                true, "测试构造的 Custom 判定");
        HotfixPolicy alsoCustom = HotfixPolicy.from(disabled, Path.of("build", "custom-hotfix"),
                true, "测试构造的 Custom 判定");
        assertTrue(asCustom.customBuild());
        assertTrue(alsoCustom.customBuild());

        // 反向：标准版即使 config 里留着 custom-bin.enabled: true（从 Custom 升级上来的服主
        // 磁盘上就是这样），也仍然是标准版判定，不会误关 L2。
        HotfixPolicy asStandard = HotfixPolicy.from(enabled, Path.of("build", "custom-hotfix"),
                false, null);
        assertFalse(asStandard.customBuild());
    }

    @Test
    @DisplayName("Custom 版的判定依据会被记录下来（供 /lbc hotfix policy 展示）")
    void customReasonIsRecorded() {
        HotfixPolicy policy = HotfixPolicy.from(configWith("balanced", true),
                Path.of("build", "custom-hotfix"), true, "核心类由 CoreClassLoader 装载");
        assertEquals("核心类由 CoreClassLoader 装载", policy.customReason());
    }

    // ---------------- L2 强制禁用 ----------------

    @Test
    @DisplayName("Custom 版：代码补丁被强制禁用，配置与档位都盖不住")
    void codePatchesAreForceDisabledInCustom() {
        for (String level : List.of("strict", "balanced", "permissive")) {
            for (boolean configValue : List.of(true, false)) {
                HotfixPolicy policy = HotfixPolicy.from(configWith(level, configValue),
                        Path.of("build", "custom-hotfix"), true, "Custom 判定");
                assertFalse(policy.allowCodePatches(),
                        "Custom 版在 level=" + level + " / 配置=" + configValue + " 时也必须禁用代码补丁");
            }
        }
    }

    @Test
    @DisplayName("Custom 版：cmd-as 也被强制禁用")
    void playerCommandsAreForceDisabledInCustom() {
        for (String level : List.of("strict", "balanced", "permissive")) {
            HotfixPolicy policy = HotfixPolicy.from(configWith(level, true),
                    Path.of("build", "custom-hotfix"), true, "Custom 判定");
            assertFalse(policy.allowPlayerCommands(),
                    "Custom 版在 level=" + level + " 时必须禁用 cmd-as");
            assertFalse(policy.playerCommandAllowed("lb status"),
                    "Custom 版不该放行任何 cmd-as 命令");
        }
    }

    @Test
    @DisplayName("标准版不受影响：balanced 档仍允许代码补丁（对比用例）")
    void standardBuildKeepsCodePatches() {
        HotfixPolicy policy = HotfixPolicy.from(configWith("balanced", true),
                Path.of("build", "custom-hotfix"), false, null);
        assertTrue(policy.allowCodePatches(), "标准版的 balanced 档必须仍然允许代码补丁");
        assertFalse(policy.customBuild());
    }

    @Test
    @DisplayName("Custom 版：含 .class 的补丁包被拒绝，且理由写明是 Custom 版不支持")
    void classPatchIsRejectedInCustom(@TempDir Path temp) throws IOException {
        FakeHost host = new FakeHost(temp);
        HotfixPolicy policy = HotfixPolicy.from(configWith("permissive", true),
                temp, true, "Custom 判定");
        HotfixLoader loader = new HotfixLoader(host, policy);

        writePatch(host.dataFolder().resolve(HotfixLoader.FOLDER_NAME).resolve("code.hotfix"),
                "code-patch", true);

        String error = loader.apply("code.hotfix");
        assertNotNull(error, "含 .class 的补丁包必须被拒绝");
        assertTrue(error.contains("Custom"), "拒绝理由必须说明是 Custom 版不支持代码补丁，实际：" + error);
        assertTrue(error.contains("bin/"), "拒绝理由要指向正确的改代码路径（bin/），实际：" + error);
        assertTrue(loader.loadedIds().isEmpty(), "被拒的补丁不得留下任何加载记录");
    }

    @Test
    @DisplayName("Custom 版：闸门在加载器这一层——策略被改成允许代码补丁也仍然拒绝")
    void loaderGateDoesNotDependOnPolicyFlag(@TempDir Path temp) throws IOException {
        FakeHost host = new FakeHost(temp);
        // 伪造一个「允许代码补丁」的策略：模拟将来有人改坏了策略构造（让配置真能翻开开关），
        // 或者有人直接拿一个别的策略对象构造加载器。加载器这一层必须仍然拦得住。
        HotfixPolicy policy = HotfixPolicy.from(configWith("permissive", true),
                temp, true, "Custom 判定").withCodePatchesAllowed(true);
        assertTrue(policy.allowCodePatches(), "前置：这个伪装出来的策略确实写着允许");
        HotfixLoader loader = new HotfixLoader(host, policy);

        writePatch(host.dataFolder().resolve(HotfixLoader.FOLDER_NAME).resolve("forged.hotfix"),
                "forged-code", true);

        String error = loader.apply("forged.hotfix");
        assertNotNull(error, "策略写着允许，但 Custom 版的加载器仍然必须拒绝 .class");
        assertTrue(error.contains("Custom"), "理由要说明是版本限制，实际：" + error);
        assertTrue(loader.loadedIds().isEmpty());
    }

    @Test
    @DisplayName("Custom 版：manifest 声明 module 但包里没有 .class 也被拒绝（不留第三个 class 来源）")
    void declaredModuleIsRejectedInCustom(@TempDir Path temp) throws IOException {
        FakeHost host = new FakeHost(temp);
        HotfixPolicy policy = HotfixPolicy.from(configWith("permissive", true),
                temp, true, "Custom 判定");
        HotfixLoader loader = new HotfixLoader(host, policy);

        // 包里没有 .class，但 manifest 声明了 module —— 这条路径在标准版会走去解压 + 建
        // URLClassLoader，Custom 版必须在这里就拒掉。
        Path file = host.dataFolder().resolve(HotfixLoader.FOLDER_NAME).resolve("module.hotfix");
        Files.createDirectories(file.getParent());
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(file))) {
            zip.putNextEntry(new ZipEntry("hotfix.yml"));
            zip.write(("id: module-only\napi: 2\nmodule: com.example.Patch\n"
                    + "enabled: true\n").getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }

        String error = loader.apply("module.hotfix");
        assertNotNull(error, "声明了 module 的包必须被拒绝");
        assertTrue(error.contains("Custom"), "拒绝理由必须说明是 Custom 版，实际：" + error);
        // 关键：不能解压出 .cache 目录（那说明走过了解压 → 建类加载器的老路）
        Path cache = host.dataFolder().resolve(HotfixLoader.FOLDER_NAME).resolve(".cache");
        assertFalse(Files.exists(cache), "Custom 版不得为补丁解压 class（会形成第三个 class 来源）");
    }

    @Test
    @DisplayName("Custom 版：纯声明式补丁（L1）正常加载")
    void declarativePatchStillLoadsInCustom(@TempDir Path temp) throws IOException {
        FakeHost host = new FakeHost(temp);
        HotfixPolicy policy = HotfixPolicy.from(configWith("balanced", true),
                temp, true, "Custom 判定");
        HotfixLoader loader = new HotfixLoader(host, policy);

        writePatch(host.dataFolder().resolve(HotfixLoader.FOLDER_NAME).resolve("rules.hotfix"),
                "rules-only", false);

        // balanced 档要签名，没签名的包会被验签拦下 —— 这里只看它不是「因为含 .class 被拒」。
        String error = loader.apply("rules.hotfix");
        assertNotNull(error, "无签名的补丁在 balanced 档应当被验签拦下");
        assertFalse(error.contains("Custom"), "拒绝理由不该是 Custom 版禁用（那说明误判成代码补丁了），实际：" + error);
    }

    // ---------------- 目录隔离 ----------------

    @Test
    @DisplayName("热更新目录落在数据目录下的 HotFix/，不与 bin/、build/ 冲突")
    void hotfixFolderIsIsolatedFromBin(@TempDir Path temp) throws IOException {
        FakeHost host = new FakeHost(temp);
        HotfixPolicy policy = HotfixPolicy.from(configWith("balanced", true),
                temp, true, "Custom 判定");
        HotfixLoader loader = new HotfixLoader(host, policy);

        File folder = loader.folder();
        assertEquals(temp.resolve("HotFix").toAbsolutePath().normalize(),
                folder.toPath().toAbsolutePath().normalize(),
                "热更新目录必须是 <数据目录>/HotFix/");

        // 与 Custom 的 bin/ 机制目录互不重叠
        Path bin = temp.resolve("bin");
        Path build = temp.resolve("build");
        Path manifest = temp.resolve("bin-manifest.txt");
        Path state = temp.resolve("bin-state.txt");
        for (Path other : List.of(bin, build, manifest, state)) {
            assertFalse(folder.toPath().toAbsolutePath().normalize()
                            .startsWith(other.toAbsolutePath().normalize()),
                    "热更新目录不能落在 " + other + " 里面");
        }
    }

    // ---------------- 命令与权限 ----------------

    @Test
    @DisplayName("/lbc hotfix 走 litebrawl.hotfix 权限节点")
    void hotfixSubcommandUsesDedicatedPermission() {
        assertEquals("litebrawl.hotfix", RootCommand.PERMISSION_HOTFIX);
        assertEquals("litebrawl.hotfix", RootCommand.requiredPermission("hotfix"));
        assertEquals("litebrawl.hotfix", RootCommand.requiredPermission("HOTFIX"));
        // 其余管理类子命令仍然是 litebrawl.admin
        assertEquals("litebrawl.admin", RootCommand.requiredPermission("reload"));
        assertEquals("litebrawl.admin", RootCommand.requiredPermission("coins"));
        assertEquals("litebrawl.admin", RootCommand.requiredPermission("backup"));
    }

    @Test
    @DisplayName("Custom 版的 plugin.yml 声明了 litebrawl.hotfix 权限节点")
    void customPluginYmlDeclaresHotfixPermission() throws IOException {
        Path pluginYml = Path.of("src", "custom", "resources", "plugin.yml");
        assertTrue(Files.isRegularFile(pluginYml), "Custom 版的 plugin.yml 必须存在：" + pluginYml);
        String text = Files.readString(pluginYml, StandardCharsets.UTF_8);
        assertTrue(text.contains("litebrawl.hotfix:"),
                "Custom 版 plugin.yml 必须声明 litebrawl.hotfix 权限节点");
        assertTrue(text.contains("name: LiteBrawl-Custom"), "插件名必须是 LiteBrawl-Custom");
        assertTrue(text.contains("main: com.litebrawl.boot.BootPlugin"),
                "main 必须是 com.litebrawl.boot.BootPlugin");
        // 根命令只注册 lbc
        assertTrue(text.contains("  lbc:"), "必须注册 lbc 根命令");
        assertFalse(text.contains("  litebrawl:"), "Custom 版不得注册 /lb（会与上游抢命令）");
        assertFalse(text.contains("aliases: [ lb"), "Custom 版不得给 lbc 起 lb 别名");
    }

    @Test
    @DisplayName("Custom 版根命令不写命令级 permission（否则 litebrawl.hotfix 轮不到）")
    void customRootCommandHasNoCommandLevelPermission() throws IOException {
        Path pluginYml = Path.of("src", "custom", "resources", "plugin.yml");
        String text = Files.readString(pluginYml, StandardCharsets.UTF_8);
        // lbc 段里不能出现 permission:
        int start = text.indexOf("  lbc:");
        assertTrue(start >= 0, "必须注册 lbc 根命令");
        int end = text.indexOf("  maps:", start);
        String lbcSection = text.substring(start, end < 0 ? text.length() : end);
        assertFalse(lbcSection.contains("permission:"),
                "lbc 段不能写命令级 permission：命令级权限是整条命令级别的，"
                        + "会先于 RootCommand 的逐子命令校验生效，把 litebrawl.hotfix 挡掉。实际：\n"
                        + lbcSection);
    }

    // ---------------- 工具 ----------------

    /** 写一个补丁包；{@code withClass} 决定是否带 .class 条目。 */
    private static void writePatch(Path file, String id, boolean withClass) throws IOException {
        Files.createDirectories(file.getParent());
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(file))) {
            zip.putNextEntry(new ZipEntry("hotfix.yml"));
            StringBuilder manifest = new StringBuilder();
            manifest.append("id: ").append(id).append('\n');
            manifest.append("api: 2\n");
            manifest.append("enabled: true\n");
            manifest.append("kind: ").append(withClass ? "code" : "rules").append('\n');
            if (withClass) {
                manifest.append("module: com.example.CustomPatch\n");
            }
            manifest.append("rules:\n");
            manifest.append("  bounty.base: \"+5\"\n");
            zip.write(manifest.toString().getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
            if (withClass) {
                zip.putNextEntry(new ZipEntry("classes/com/example/CustomPatch.class"));
                // 故意写成无效字节：Custom 版根本不该走到加载它的那一步，
                // 若真走到，Class.forName 会失败，测试就能发现闸门被绕过了。
                zip.write(new byte[]{0x00, 0x01, 0x02, 0x03});
                zip.closeEntry();
            }
        }
    }

    /** 供其它测试复用的最小覆盖映射。 */
    static Map<String, Object> sampleOverrides() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("bounty.base", 15);
        return map;
    }

    /** 让 OutputStream 引用不被「未使用」警告盯上（写补丁时用不到，保留便于扩展）。 */
    @SuppressWarnings("unused")
    private static void drain(OutputStream out) {
        // no-op
    }
}
