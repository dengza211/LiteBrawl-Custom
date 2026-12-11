package com.litebrawl.hotfix;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 标准版第四轮自查的六条修复（{@code 2381078}）在 <b>Custom 版的 L1-only 路径</b>上生效。
 *
 * <p>{@link HotfixRegressionTest} 用的是标准语义的策略（{@code customBuild=false}，
 * 含 L2 模块路径），证明「修复被完整移植过来了」。但 Custom 版真正跑的是另一条路径：
 * {@code customBuild=true}、只有声明式补丁、L2 在加载前就被拒。这个类专门盯那条路径：</p>
 *
 * <table>
 *   <caption>用例与缺陷的对应关系</caption>
 *   <tr><th>用例</th><th>缺陷</th><th>Custom 路径上的判据</th></tr>
 *   <tr><td>{@link #reloadReplaysOverridesInCustom}</td><td>H1</td>
 *       <td>Custom 策略下 reload 之后 L1 覆盖被重放，list/info 与内存一致</td></tr>
 *   <tr><td>{@link #customShutdownNeverRebuildsRuntime}</td><td>H2</td>
 *       <td>Custom 策略下停服路径一次都不重建运行时（bin 版的调度器同样不能重启）</td></tr>
 *   <tr><td>{@link #customUnloadKeepsTheOtherLayer}</td><td>M1</td>
 *       <td>Custom 策略下两个 L1 补丁压同一个键，卸载一个不影响另一个</td></tr>
 *   <tr><td>{@link #customModulePatchIsRejectedBeforeInstantiation}</td><td>M2</td>
 *       <td>Custom 版模块补丁在「实例化 / enable」之前就被拒 → M2 的回滚路径不可达，也不留副作用</td></tr>
 *   <tr><td>{@link #customPatchSizeGateUsesRealBytes}</td><td>M3</td>
 *       <td>Custom 策略下体积闸门同样按真实解压字节算（L1 包也受管）</td></tr>
 * </table>
 *
 * <p>L6（MySQL 备份提示）与版本无关，由 {@code BackupNoteTest} 的 4 例覆盖。</p>
 */
class CustomHotfixRegressionTest {

    /** Custom 版策略：permissive 档（不验签）+ 强制禁用 L2。 */
    private static HotfixPolicy customPolicy(Path data) {
        YamlConfiguration config = new YamlConfiguration();
        config.set("hotfix.enabled", true);
        config.set("hotfix.level", "permissive");
        config.set("hotfix.load-on-start", false);
        config.set("hotfix.allow-code-patches", true);
        HotfixPolicy policy = HotfixPolicy.from(config, data, true, "用例：构造的 Custom 判定");
        assertTrue(policy.customBuild(), "前置：这条用例必须跑在 Custom 策略上");
        assertFalse(policy.allowCodePatches(), "前置：Custom 策略下代码补丁必须是关的");
        return policy;
    }

    @Test
    @DisplayName("H1（Custom 路径）：reload 之后 L1 覆盖被重放，list/info 与内存一致")
    void reloadReplaysOverridesInCustom(@TempDir Path temp) throws Exception {
        HotfixTestSupport.FakeHost host = new HotfixTestSupport.FakeHost(temp);
        host.config().set("bounty.base", 100);
        HotfixPolicy policy = customPolicy(temp);
        HotfixLoader loader = new HotfixLoader(host, policy);

        HotfixTestSupport.install(host, "a.hotfix",
                rulesOnly("custom-a", "bounty.base: 200"));
        assertNull(loader.apply("a.hotfix"), "前置：L1 补丁在 Custom 版必须能加载");
        assertEquals(200, host.config().getInt("bounty.base"));

        // 模拟 /lbc reload 的第一句 reloadConfig()：配置对象被换成磁盘重读的新实例
        YamlConfiguration disk = new YamlConfiguration();
        disk.set("bounty.base", 100);
        host.swapConfig(disk);
        assertEquals(100, host.config().getInt("bounty.base"), "前置：覆盖确实丢了（H1 的成因）");

        int replayed = loader.reapplyAfterConfigReload();

        assertEquals(1, replayed, "Custom 版也要重放 L1 覆盖");
        assertEquals(200, host.config().getInt("bounty.base"),
                "H1：reload 之后补丁仍然生效，否则界面说生效、实际没生效");
        assertEquals(List.of("custom-a"), loader.loadedIds());
        assertEquals(200, ((Number) loader.detail("custom-a").rules().get("bounty.base")).intValue());
    }

    @Test
    @DisplayName("H2（Custom 路径）：停服时只还原配置，绝不重建运行时")
    void customShutdownNeverRebuildsRuntime(@TempDir Path temp) throws Exception {
        HotfixTestSupport.FakeHost host = new HotfixTestSupport.FakeHost(temp);
        host.config().set("bounty.base", 100);
        HotfixLoader loader = new HotfixLoader(host, customPolicy(temp));

        HotfixTestSupport.install(host, "a.hotfix", rulesOnly("custom-a", "bounty.base: 200"));
        assertNull(loader.apply("a.hotfix"));
        int afterApply = host.runtimeReloads;
        assertEquals(1, afterApply, "前置：加载时重建一次运行时是正常的");

        loader.shutdown();

        assertEquals(afterApply, host.runtimeReloads,
                "H2：停服路径一次都不能重建运行时（Custom 的 sidebar/tab/boost… 同样已 stop）");
        assertEquals(100, host.config().getInt("bounty.base"), "内存配置要还原");
        assertTrue(loader.loadedIds().isEmpty(), "补丁要全部撤掉");
    }

    @Test
    @DisplayName("M1（Custom 路径）：两个 L1 补丁压同一个键，卸载一个不影响另一个")
    void customUnloadKeepsTheOtherLayer(@TempDir Path temp) throws Exception {
        HotfixTestSupport.FakeHost host = new HotfixTestSupport.FakeHost(temp);
        host.config().set("bounty.base", 100);
        HotfixLoader loader = new HotfixLoader(host, customPolicy(temp));

        HotfixTestSupport.install(host, "a.hotfix", rulesOnly("custom-a", "bounty.base: 200"));
        HotfixTestSupport.install(host, "b.hotfix", rulesOnly("custom-b", "bounty.base: 300"));
        assertNull(loader.apply("a.hotfix"));
        assertNull(loader.apply("b.hotfix"));
        assertEquals(300, host.config().getInt("bounty.base"));

        assertNull(loader.unload("custom-a"));

        assertEquals(300, host.config().getInt("bounty.base"),
                "M1：卸载 a 不能把 b 的 300 顶掉（原来是回退成 100）");
        assertEquals(List.of("custom-b"), loader.loadedIds());

        assertNull(loader.unload("custom-b"));
        assertEquals(100, host.config().getInt("bounty.base"), "最后一个覆盖者走了才还原");
    }

    @Test
    @DisplayName("M2（Custom 路径）：模块补丁在实例化之前就被拒 → 回滚路径不可达、无副作用")
    void customModulePatchIsRejectedBeforeInstantiation(@TempDir Path temp) throws Exception {
        HotfixTestSupport.FakeHost host = new HotfixTestSupport.FakeHost(temp);
        host.config().set("bounty.base", 100);
        // 如果闸门漏了，加载器会去「实例化」这个模块；这里只要它被 enable 过就算失败
        RecordingModule module = new RecordingModule();
        host.forcedModule = module;
        HotfixLoader loader = new HotfixLoader(host, customPolicy(temp));

        LinkedHashMap<String, byte[]> entries = new LinkedHashMap<>();
        entries.put("hotfix.yml", HotfixTestSupport.utf8(
                "id: custom-mod\napi: 2\nmodule: demo.CustomModule\n"
                        + "rules:\n  bounty.base: 200\n"));
        entries.put("demo/CustomModule.class", new byte[]{1, 2, 3, 4});
        HotfixTestSupport.install(host, "mod.hotfix", entries);

        String error = loader.apply("mod.hotfix");

        assertNotNull(error, "Custom 版必须拒绝模块补丁");
        assertTrue(error.contains("Custom"), "理由要点名 Custom 版，实际: " + error);
        assertFalse(module.enabled,
                "M2 的前置：模块连 enable() 都不该被调用，否则就得靠回滚兜底（不带这个兜底的习惯）");
        assertEquals(100, host.config().getInt("bounty.base"), "配置不能被动过");
        assertFalse(Files.exists(temp.resolve(HotfixLoader.FOLDER_NAME).resolve(".cache")),
                "不得为补丁解压 class（那正是第三个 class 来源）");
        assertTrue(loader.loadedIds().isEmpty());
    }

    @Test
    @DisplayName("M3（Custom 路径）：体积闸门按真实解压字节算，声明尺寸撒谎没用")
    void customPatchSizeGateUsesRealBytes(@TempDir Path temp) throws Exception {
        HotfixTestSupport.FakeHost host = new HotfixTestSupport.FakeHost(temp);
        HotfixLoader loader = new HotfixLoader(host,
                customPolicy(temp).withMaxPatchBytes(1024 * 1024));

        LinkedHashMap<String, byte[]> entries = new LinkedHashMap<>();
        entries.put("hotfix.yml", HotfixTestSupport.utf8(
                "id: custom-fat\napi: 2\nrules:\n  bounty.base: 200\n"));
        // 4MB 零填充：deflate 之后只有几 KB，包本身远小于上限
        entries.put("filler.bin", new byte[4 * 1024 * 1024]);
        Path patch = HotfixTestSupport.install(host, "fat.hotfix", entries);
        HotfixTestSupport.forgeUncompressedSize(patch, 64);

        String error = loader.apply("fat.hotfix");

        assertNotNull(error, "M3：声明尺寸撒谎不能绕过体积闸门（L1 包同样受管）");
        assertTrue(error.contains("实际解压后"), "拒绝原因要说明是真实字节超限，实际: " + error);
        assertTrue(loader.loadedIds().isEmpty());
    }

    // ---------------- 工具 ----------------

    /** 只有 rules、没有任何 module/class 的补丁包（Custom 版允许的唯一形态）。 */
    private static LinkedHashMap<String, byte[]> rulesOnly(String id, String rules) {
        LinkedHashMap<String, byte[]> entries = new LinkedHashMap<>();
        entries.put("hotfix.yml", HotfixTestSupport.utf8(
                "id: " + id + "\napi: 2\ndescription: Custom 回归用例\nrules:\n"
                        + rules.replace("\n", "\n  ").replaceFirst("^", "  ") + "\n"));
        return entries;
    }

    /** 被 enable 过就记一笔的模块（用来证明 Custom 版根本没走到那一步）。 */
    static final class RecordingModule implements HotfixModule {
        boolean enabled;

        @Override
        public void enable(com.litebrawl.LiteBrawlPlugin plugin,
                           org.bukkit.configuration.file.FileConfiguration manifest) {
            enabled = true;
        }

        @Override
        public void disable() {
            // 不需要清副作用：它压根没被启用
        }
    }
}
