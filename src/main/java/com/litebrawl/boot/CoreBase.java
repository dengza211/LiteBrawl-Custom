package com.litebrawl.boot;

import io.papermc.paper.plugin.configuration.PluginMeta;
import io.papermc.paper.plugin.lifecycle.event.LifecycleEventManager;
import org.bukkit.Server;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabExecutor;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.generator.BiomeProvider;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginDescriptionFile;
import org.bukkit.plugin.PluginLoader;

import java.io.File;
import java.io.InputStream;
import java.util.logging.Logger;

/**
 * 核心（{@code bin/} 里那棵树）的基类：把「插件实例」该有的能力转交给真正的
 * {@link org.bukkit.plugin.java.JavaPlugin}——也就是 jar 里的 {@link BootPlugin}。
 *
 * <p>为什么需要这一层：Bukkit 在 {@code onEnable} 之前就已经用 jar 里的主类
 * 创建并注册了插件实例，而且同一个插件名不可能注册两次。所以「整份代码可改」
 * 只能做成「薄启动器（真插件） + 从 bin 编译出来的核心（普通对象）」。
 * 但核心里的服务全都是 {@code new XxxService(plugin)} 这种写法，并且把
 * {@code plugin} 当 {@code Plugin} 传给调度器（{@code runTaskTimer(plugin, ...)}），
 * 所以核心这一侧必须仍然满足 {@link Plugin} 接口——这里用全量委托实现。</p>
 *
 * <p>宿主通过静态绑定传入（一个 JVM 里同名插件只可能有一个实例），
 * 这样核心类可以保留 {@code public LiteBrawlPlugin()} 无参构造，
 * 不必为了拿宿主而改构造签名。</p>
 */
public abstract class CoreBase implements Plugin {

    private static volatile BootPlugin host;

    public static void bind(BootPlugin plugin) {
        host = plugin;
    }

    private static BootPlugin require() {
        BootPlugin current = host;
        if (current == null) {
            throw new IllegalStateException("CoreBase 还没有绑定宿主插件（BootPlugin）");
        }
        return current;
    }

    /** 给核心内部用：真正的插件实例（需要注册监听器/取消任务时用它）。 */
    protected final BootPlugin host() {
        return require();
    }

    /**
     * 根命令执行器（{@code RootCommand}）。启动器用它把 {@code /lbc <子命令>}
     * 转发给核心；核心没起来时返回 null。
     */
    public TabExecutor rootCommand() {
        return null;
    }

    @Override
    public void onLoad() {
        // 核心没有 onLoad 阶段：Bukkit 的加载期只属于启动器。
    }

    @Override
    public File getDataFolder() {
        return require().getDataFolder();
    }

    @Override
    public PluginDescriptionFile getDescription() {
        return require().getDescription();
    }

    @Override
    public PluginMeta getPluginMeta() {
        return require().getPluginMeta();
    }

    @Override
    public FileConfiguration getConfig() {
        return require().getConfig();
    }

    @Override
    public InputStream getResource(String filename) {
        return require().getResource(filename);
    }

    @Override
    public void saveConfig() {
        require().saveConfig();
    }

    @Override
    public void saveDefaultConfig() {
        require().saveDefaultConfig();
    }

    @Override
    public void saveResource(String resourcePath, boolean replace) {
        require().saveResource(resourcePath, replace);
    }

    @Override
    public void reloadConfig() {
        require().reloadConfig();
    }

    @Override
    public PluginLoader getPluginLoader() {
        return require().getPluginLoader();
    }

    @Override
    public Server getServer() {
        return require().getServer();
    }

    @Override
    public boolean isEnabled() {
        return require().isEnabled();
    }

    @Override
    public boolean isNaggable() {
        return require().isNaggable();
    }

    @Override
    public void setNaggable(boolean canNag) {
        require().setNaggable(canNag);
    }

    @Override
    public ChunkGenerator getDefaultWorldGenerator(String worldName, String id) {
        return require().getDefaultWorldGenerator(worldName, id);
    }

    @Override
    public BiomeProvider getDefaultBiomeProvider(String worldName, String id) {
        return require().getDefaultBiomeProvider(worldName, id);
    }

    @Override
    public Logger getLogger() {
        return require().getLogger();
    }

    @Override
    public String getName() {
        return require().getName();
    }

    @Override
    public LifecycleEventManager<Plugin> getLifecycleManager() {
        return require().getLifecycleManager();
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        // 核心自己不是命令执行器：命令都挂在 plugin.yml 上，由 RootCommand 处理。
        return false;
    }

    @Override
    public java.util.List<String> onTabComplete(CommandSender sender, Command command,
                                                String alias, String[] args) {
        return java.util.List.of();
    }

    /** {@code JavaPlugin#getCommand}：plugin.yml 里声明的命令。 */
    public PluginCommand getCommand(String name) {
        return require().getCommand(name);
    }
}
