package com.litebrawl.boot;

import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;

/**
 * 启动层自己的配置项。
 *
 * <p>它在核心 {@code onEnable} 之前就要读，所以不能走 {@code Settings}（那个类在 bin 里，
 * 而且要到核心启动后才存在）。首次启动时 {@code config.yml} 还没生成，直接用默认值——
 * 核心随后会 {@code saveDefaultConfig()} 写出带注释的默认配置。</p>
 */
record BinOptions(boolean enabled, boolean compile, String release) {

    static BinOptions defaults() {
        return new BinOptions(true, true, "21");
    }

    static BinOptions read(JavaPlugin plugin) {
        File file = new File(plugin.getDataFolder(), "config.yml");
        if (!file.isFile()) {
            return defaults();
        }
        try {
            YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
            return new BinOptions(
                    config.getBoolean("custom-bin.enabled", true),
                    config.getBoolean("custom-bin.compile", true),
                    config.getString("custom-bin.release", "21"));
        } catch (RuntimeException ex) {
            plugin.getLogger().warning("[bin] 读取 config.yml 里的 custom-bin 配置失败，使用默认值: "
                    + ex.getMessage());
            return defaults();
        }
    }
}
