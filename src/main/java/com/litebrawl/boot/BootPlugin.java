package com.litebrawl.boot;

import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabExecutor;
import org.bukkit.event.HandlerList;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.util.List;
import java.util.Locale;
import java.util.logging.Level;

/**
 * LiteBrawl-Custom 的薄启动器：唯一真实的 {@link JavaPlugin}，也是 {@code plugin.yml} 的
 * {@code main}。
 *
 * <p>它只做四件事：</p>
 * <ol>
 *   <li>把 jar 里的 {@code bin/} 载荷同步到 {@code plugins/LiteBrawl-Custom/bin/}；</li>
 *   <li>用 {@code javac} 从该目录编译出 class；</li>
 *   <li>用子优先的类加载器装载核心 {@code com.litebrawl.LiteBrawlPlugin}，
 *       让它以为自己是这个插件（{@link CoreBase} 全量委托）；</li>
 *   <li>任何一步失败都降级到 jar 内置 class，再失败就带着诊断继续跑，
 *       不让整个服务器起不来。</li>
 * </ol>
 */
public final class BootPlugin extends JavaPlugin {

    /** 核心入口类：bin 编译产物与 jar 内置 class 用的是同一个名字。 */
    private static final String CORE_CLASS = "com.litebrawl.LiteBrawlPlugin";

    private CoreBase core;
    private CoreClassLoader coreLoader;
    private LbcCommand router;
    private BinOptions options = BinOptions.defaults();
    private String rootCommand = "litebrawl";
    private String coreSource = "未加载";
    private String failure;
    private PayloadSync.Result sync;
    private SourceCompiler.Result compile;

    // ------------------------------------------------------------------ 生命周期

    @Override
    public void onEnable() {
        long started = System.currentTimeMillis();
        CoreBase.bind(this);
        this.options = BinOptions.read(this);
        this.rootCommand = getCommand("lbc") != null ? "lbc" : "litebrawl";
        this.router = new LbcCommand(this);
        claimRootCommand();

        try {
            startCore();
        } catch (Throwable t) {
            failure = describe(t);
            getLogger().severe("[boot] 核心启动失败，插件保持启用但玩法不可用（服务器继续运行）");
            getLogger().log(Level.SEVERE, "[boot] 失败原因", t);
            shutdownCore();
        }

        if (core != null) {
            claimRootCommand();
            getLogger().info(getPluginMeta().getName() + " 已启用 · 核心来源=" + coreSource
                    + " · 用时 " + (System.currentTimeMillis() - started) + " ms");
        } else {
            getLogger().severe("[boot] 没有可用的核心。用 /" + rootCommand
                    + " bin 查看诊断；修好后重启服务器。");
        }
    }

    @Override
    public void onDisable() {
        shutdownCore();
    }

    /**
     * 启动器 jar 本身。
     *
     * <p>核心要枚举 jar 里的语言资源（{@code lang/*.yml}），而
     * {@link JavaPlugin#getFile()} 是 protected 的、核心又拿不到 JavaPlugin 实例，
     * 所以由这一层（唯一真正的 JavaPlugin）代为暴露。</p>
     */
    public File pluginJar() {
        return getFile();
    }

    /** 同步 → 编译 → 装载核心；能降级就降级，降不了才抛给 {@link #onEnable()}。 */
    private void startCore() {
        File dataFolder = getDataFolder();
        if (!dataFolder.isDirectory() && !dataFolder.mkdirs()) {
            getLogger().warning("[boot] 无法创建数据目录: " + dataFolder.getAbsolutePath());
        }

        File jar = PayloadSync.resolveJar(this);
        if (jar == null) {
            getLogger().warning("[boot] 找不到插件 jar，无法读取 bin/ 载荷");
        }
        boolean hasPayload = jar != null && PayloadSync.hasPayload(jar);
        if (!hasPayload) {
            getLogger().info("[bin] 本 jar 不含 bin/ 载荷（标准版），直接使用 jar 内置 class");
        } else if (options.enabled()) {
            getLogger().info("[boot] 载荷来源 jar: " + jar.getName());
            try {
                sync = PayloadSync.sync(this, jar);
                if (!sync.ok()) {
                    getLogger().warning("[boot] " + sync.summary() + "（将继续尝试 jar 内置 class）");
                }
            } catch (RuntimeException ex) {
                getLogger().severe("[bin] 同步 bin/ 时出错，按现有目录继续: " + ex);
            }
        }

        if (hasPayload && options.enabled() && options.compile()) {
            File binDir = new File(dataFolder, "bin");
            File outDir = new File(dataFolder, "build/classes");
            File cacheDir = new File(dataFolder, "build/cache");
            File serverRoot = ServerPaths.deriveServerRoot(dataFolder,
                    System.getProperty("user.dir"), worldContainer());
            if (serverRoot == null) {
                getLogger().warning("[bin] 推导不出服务端根目录，本次编译不加入 libraries/"
                        + "（只依赖运行时 classpath 与插件 jar；改代码前先确认 bin/ 用到的类都在这两处）");
            } else {
                getLogger().info("[bin] 服务端根目录: " + serverRoot.getAbsolutePath());
            }
            compile = SourceCompiler.compile(getLogger(), binDir, outDir, serverRoot, jar,
                    options.release(), cacheDir);
            Level level = compile.compiled() ? Level.INFO : Level.SEVERE;
            for (String line : compile.lines()) {
                getLogger().log(level, "[bin] " + line);
            }
            if (!compile.javacAvailable()) {
                getLogger().severe("[bin] 提示：服务器上改 bin/ 需要 JDK 21（不是 JRE）。"
                        + "本次启动使用 jar 内置 class，服务器照常运行。");
            } else if (!compile.compiled()) {
                getLogger().severe("[bin] bin/ 编译失败 → 本次启动使用 jar 内置 class。"
                        + "按上面列出的「文件:行号」改好 bin/ 里的源码，重启即可。");
            }
            if (compile.compiled() && tryBinCore(outDir)) {
                return;
            }
        } else if (hasPayload && options.enabled()) {
            getLogger().info("[bin] 已按配置跳过 bin 编译（custom-bin.compile=false）");
        } else if (hasPayload) {
            getLogger().info("[bin] 已按配置关闭 bin（custom-bin.enabled=false），按标准模式运行");
        }

        loadJarCore(hasPayload);
    }

    /** 用 bin 编译产物起核心；失败返回 false 并做好清理，交回调用方降级。 */
    private boolean tryBinCore(File outDir) {
        try {
            URL[] urls = {outDir.toURI().toURL()};
            coreLoader = new CoreClassLoader(urls, getClass().getClassLoader());
            CoreBase candidate = instantiate(coreLoader);
            coreSource = "bin/ 编译产物（" + compile.sourceCount() + " 源文件 / "
                    + compile.classCount() + " class）";
            try {
                candidate.onEnable();
            } catch (Throwable t) {
                getLogger().severe("[bin] " + fallbackReason("bin 版核心在 onEnable 阶段抛异常", t));
                getLogger().log(Level.SEVERE, "[bin] onEnable 异常", t);
                discard(candidate);
                return false;
            }
            core = candidate;
            return true;
        } catch (Throwable t) {
            getLogger().severe("[bin] " + fallbackReason("加载 bin 编译产物失败", t));
            getLogger().log(Level.SEVERE, "[bin] 加载异常", t);
            closeLoader();
            return false;
        }
    }

    /**
     * 降级原因。
     *
     * <p>bin 产物缺类时要说清是缺哪个类、已经整体回退：类加载器不会回退到 jar 内置旧核心，
     * 所以缺类一定表现为整份产物起不来，绝不会出现半新半旧的混版。</p>
     */
    private String fallbackReason(String stage, Throwable error) {
        String message = BinFallback.missingClassMessage(
                coreLoader == null ? null : coreLoader.missingCoreClass(), error);
        if (message != null) {
            return message;
        }
        return stage + " → 回退到 jar 内置 class";
    }

    /** 用 jar 里那份编译好的 class：标准版走这里，bin 版编译失败时也走这里。 */
    private void loadJarCore(boolean degraded) {
        String previousSource = coreSource;
        coreSource = degraded ? "jar 内置 class（降级）" : "jar 内置 class（标准版）";
        try {
            CoreBase fallback = instantiate(getClass().getClassLoader());
            fallback.onEnable();
            core = fallback;
        } catch (Throwable t) {
            coreSource = previousSource;
            throw new IllegalStateException("jar 内置 class 也起不来", t);
        }
    }

    private CoreBase instantiate(ClassLoader loader) throws Exception {
        Class<?> type = Class.forName(CORE_CLASS, true, loader);
        Object instance = type.getDeclaredConstructor().newInstance();
        if (instance instanceof CoreBase base) {
            return base;
        }
        throw new IllegalStateException(CORE_CLASS + " 不是 CoreBase 的子类，无法作为核心装载");
    }

    /**
     * Bukkit 的世界容器目录（通常在服务端根目录下）。
     *
     * <p>推导服务端根目录时它是候选之一；拿不到就少一个候选，不影响其它推导。</p>
     */
    private File worldContainer() {
        try {
            return getServer().getWorldContainer();
        } catch (Throwable ignored) {
            // 服务端还没起来或目录不可读：少一个候选而已
            return null;
        }
    }

    /** 半初始化的核心：撤销事件与任务，再尽力让它自己收尾。 */
    private void discard(CoreBase candidate) {
        try {
            candidate.onDisable();
        } catch (Throwable t) {
            getLogger().log(Level.FINE, "[bin] 半初始化核心 onDisable 也失败了", t);
        }
        unregister(candidate);
        closeLoader();
    }

    private void shutdownCore() {
        CoreBase running = core;
        core = null;
        if (running != null) {
            try {
                running.onDisable();
            } catch (Throwable t) {
                getLogger().log(Level.SEVERE, "[boot] 核心 onDisable 抛异常", t);
            }
            unregister(running);
        }
        closeLoader();
    }

    private void unregister(CoreBase target) {
        try {
            HandlerList.unregisterAll(target);
        } catch (Throwable ignored) {
            // 没有注册过监听器时无害
        }
        try {
            com.litebrawl.compat.PlatformScheduler.cancelTasks(target);
        } catch (Throwable ignored) {
            // 启停阶段调度器已关也一样无害
        }
    }

    private void closeLoader() {
        CoreClassLoader loader = coreLoader;
        coreLoader = null;
        if (loader != null) {
            try {
                loader.close();
            } catch (IOException ignored) {
                // Windows 上句柄释放失败不影响运行，下次启动会重编译
            }
        }
    }

    // ------------------------------------------------------------------ /lbc

    TabExecutor coreRootCommand() {
        CoreBase running = core;
        if (running == null) {
            return null;
        }
        try {
            return running.rootCommand();
        } catch (Throwable t) {
            getLogger().log(Level.SEVERE, "[boot] 取核心根命令失败", t);
            return null;
        }
    }

    private void claimRootCommand() {
        PluginCommand command = getCommand(rootCommand);
        if (command == null || router == null) {
            return;
        }
        command.setExecutor(router);
        command.setTabCompleter(router);
    }

    boolean handleBinCommand(CommandSender sender, String[] args) {
        String sub = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "status";
        switch (sub) {
            case "sync" -> {
                File jar = PayloadSync.resolveJar(this);
                if (jar == null) {
                    sender.sendMessage("[bin] 找不到插件 jar，无法重新同步");
                    return true;
                }
                sync = PayloadSync.sync(this, jar);
                sender.sendMessage("[bin] " + sync.summary());
                sender.sendMessage("[bin] 注意：bin/ 只在启动时编译，改完必须重启服务器才生效");
                printDiagnosis(sender);
            }
            case "path" -> {
                sender.sendMessage("[bin] 数据目录: " + getDataFolder().getAbsolutePath());
                sender.sendMessage("[bin] 源码目录: " + new File(getDataFolder(), "bin").getAbsolutePath());
                sender.sendMessage("[bin] 编译产物: " + new File(getDataFolder(), "build/classes").getAbsolutePath());
                sender.sendMessage("[bin] 同步基准: " + new File(getDataFolder(), "bin-state.txt").getAbsolutePath());
            }
            default -> printDiagnosis(sender);
        }
        return true;
    }

    void printDiagnosis(CommandSender sender) {
        sender.sendMessage("[bin] 插件: " + getPluginMeta().getName() + " " + getPluginMeta().getVersion()
                + " · 根命令 /" + rootCommand);
        sender.sendMessage("[bin] 核心来源: " + coreSource);
        if (failure != null) {
            sender.sendMessage("[bin] 失败: " + failure);
        }
        if (sync != null) {
            sender.sendMessage("[bin] " + sync.summary());
            if (!sync.keptFiles().isEmpty()) {
                sender.sendMessage("[bin] 保留修改（升级不覆盖）: " + String.join(", ", sync.keptFiles()));
            }
            if (sync.error() != null) {
                sender.sendMessage("[bin] 同步错误: " + sync.error());
            }
        } else {
            sender.sendMessage("[bin] 同步: 未执行（custom-bin.enabled=" + options.enabled() + "）");
        }
        if (compile != null) {
            List<String> lines = compile.lines();
            sender.sendMessage("[bin] 编译: " + (compile.compiled() ? "成功" : "失败/跳过")
                    + " · javac=" + (compile.javacAvailable() ? "可用" : "不可用")
                    + " · " + compile.sourceCount() + " 源文件 / " + compile.classCount()
                    + " class · " + compile.millis() + " ms");
            for (String line : lines) {
                sender.sendMessage("[bin]   " + line);
            }
        } else {
            sender.sendMessage("[bin] 编译: 未执行（custom-bin.enabled=" + options.enabled()
                    + ", compile=" + options.compile() + "）");
        }
        sender.sendMessage("[bin] 改代码: 编辑 " + new File(getDataFolder(), "bin").getAbsolutePath()
                + " 下的 .java → 重启服务器");
    }

    private static String describe(Throwable t) {
        String message = t.getMessage();
        return t.getClass().getSimpleName() + (message == null ? "" : ": " + message);
    }
}
